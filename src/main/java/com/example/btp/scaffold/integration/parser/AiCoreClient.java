package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.business.model.ExtractionResult;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fallback parser that extracts PDF text locally and asks an LLM deployed on SAP AI Core to
 * return structured JSON. Used when Document AI is unavailable or misconfigured.
 */
@Slf4j
@Component
@Profile("!local")
public class AiCoreClient {

    private static final int MAX_PROMPT_CHARS = 60_000;

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public AiCoreClient(BtpBindings bindings,
                        BtpProperties properties,
                        OAuthTokenClient tokenClient,
                        ObjectMapper objectMapper,
                        RestClient.Builder restClientBuilder) {
        this.bindings = bindings;
        this.properties = properties;
        this.tokenClient = tokenClient;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.build();
    }

    public boolean isConfigured() {
        return properties.getAiCore().getDeploymentId() != null
                && !properties.getAiCore().getDeploymentId().isBlank();
    }

    public ExtractionResult parse(byte[] content, String fileName) {
        if (!isConfigured()) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "AI Core fallback is not configured (btp.ai-core.deployment-id is blank)");
        }
        String text = extractPdfText(content, fileName);
        ResolvedAiCore resolved = resolveAiCore();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", properties.getAiCore().getModel());
        payload.put("temperature", 0);
        payload.put("messages", List.of(
                Map.of("role", "system", "content",
                        "You extract business document metadata. Reply with a single JSON object only. "
                                + "Keys: documentNumber, documentType, supplierName, documentDate (yyyy-MM-dd), "
                                + "totalAmount (number), currency (ISO code), summary."),
                Map.of("role", "user", "content", "Extract metadata from this document text:\n"
                        + text.substring(0, Math.min(text.length(), MAX_PROMPT_CHARS)))));
        try {
            String response = restClient.post()
                    .uri(resolved.chatCompletionsUrl())
                    .header("Authorization", "Bearer " + tokenClient.getToken(resolved.oauth()))
                    .header("AI-Resource-Group", properties.getAiCore().getResourceGroup())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(payload))
                    .retrieve()
                    .body(String.class);
            JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
            String modelContent = root.path("choices").path(0).path("message").path("content").asText("");
            String jsonContent = stripCodeFence(modelContent);
            JsonNode parsed = objectMapper.readTree(jsonContent);
            Map<String, Object> raw = ExtractionValues.flattenObject(parsed);
            Map<String, Object> fields = raw;
            Object nested = raw.get("extraction");
            if (nested instanceof Map<?, ?> nestedMap) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typed = (Map<String, Object>) nestedMap;
                fields = typed;
            }
            return ExtractionValues.toResult("ai-core", fields, raw);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("AI Core extraction failed for {}", fileName, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "AI Core extraction failed: " + e.getMessage(), e);
        }
    }

    private String extractPdfText(byte[] content, String fileName) {
        try (PDDocument document = Loader.loadPDF(content)) {
            String text = new PDFTextStripper().getText(document);
            if (text == null || text.isBlank()) {
                throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                        "PDF contains no extractable text: " + fileName);
            }
            return text;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Unable to read PDF for AI Core parsing: " + e.getMessage(), e);
        }
    }

    private ResolvedAiCore resolveAiCore() {
        ServiceBinding binding = bindings.find(properties.getServices().getAiCoreInstanceName(),
                        "aiaicore", "ai-core")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No aiaicore binding found in VCAP_SERVICES"));
        Map<String, Object> credentials = binding.credentials();
        Map<String, Object> serviceUrls = CredentialUtils.nested(credentials, "serviceurls");
        String apiUrl = CredentialUtils.firstNonBlank(properties.getAiCore().getApiUrl(),
                CredentialUtils.text(serviceUrls, "AI_API_URL", "api_url"));
        if (apiUrl == null) {
            apiUrl = CredentialUtils.text(credentials, "AI_API_URL", "api_url", "url");
        }
        if (apiUrl == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "AI Core binding '" + binding.name() + "' has no AI_API_URL");
        }
        String chatUrl = CredentialUtils.joinUrl(apiUrl,
                "/v2/inference/deployments/" + properties.getAiCore().getDeploymentId() + "/chat/completions");
        return new ResolvedAiCore(chatUrl, CredentialUtils.oauthEndpoint(credentials, null));
    }

    private static String stripCodeFence(String content) {
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private record ResolvedAiCore(String chatCompletionsUrl, CredentialUtils.OAuthEndpoint oauth) {
    }
}
