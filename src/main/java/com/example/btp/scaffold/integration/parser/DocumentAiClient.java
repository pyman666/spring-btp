package com.example.btp.scaffold.integration.parser;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.business.model.ExtractionResult;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SAP Document AI extraction flow: submit a job, poll until DONE, map header fields into the
 * provider-neutral {@link ExtractionResult}. Line items stay available in the raw payload.
 */
@Slf4j
@Component
@Profile("!local")
public class DocumentAiClient {

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public DocumentAiClient(BtpBindings bindings,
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

    public ExtractionResult parse(byte[] content, String fileName) {
        ServiceBinding binding = bindings.find(properties.getServices().getDocumentAiInstanceName(),
                        "sap-document-information-extraction", "document-information-extraction")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No sap-document-information-extraction binding found in VCAP_SERVICES"));
        Map<String, Object> credentials = binding.credentials();
        String baseUrl = CredentialUtils.text(credentials, "url", "api_url");
        if (baseUrl == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Document AI binding '" + binding.name() + "' has no url");
        }
        String swaggerPath = CredentialUtils.text(credentials, "swagger");
        if (swaggerPath != null) {
            baseUrl = CredentialUtils.joinUrl(baseUrl, swaggerPath);
        }
        String jobsUrl = CredentialUtils.joinUrl(baseUrl, properties.getDocumentAi().getApiPath());
        OAuthEndpoint oauth = CredentialUtils.oauthEndpoint(credentials, null);
        String token = tokenClient.getToken(oauth);

        try {
            String jobId = submitJob(jobsUrl, token, content, fileName);
            for (int attempt = 0; attempt < properties.getDocumentAi().getMaxPollAttempts(); attempt++) {
                if (attempt > 0) {
                    Thread.sleep(properties.getDocumentAi().getPollIntervalMillis());
                }
                JsonNode result = pollJob(jobsUrl, token, jobId);
                String status = result.path("status").asText("");
                if ("DONE".equalsIgnoreCase(status) || "CONFIRMED".equalsIgnoreCase(status)) {
                    return toResult(result);
                }
                if ("FAILED".equalsIgnoreCase(status)) {
                    throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                            "Document AI job failed: " + failureMessage(result));
                }
            }
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Document AI job " + jobId + " did not finish within "
                            + properties.getDocumentAi().getMaxPollAttempts() + " polls");
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED, "Document AI polling interrupted", e);
        } catch (Exception e) {
            log.error("Document AI extraction failed for {}", fileName, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Document AI extraction failed: " + e.getMessage(), e);
        }
    }

    private String submitJob(String jobsUrl, String token, byte[] content, String fileName) throws Exception {
        ByteArrayResource fileResource = new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName == null || fileName.isBlank() ? "document.pdf" : fileName;
            }
        };
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("file", fileResource);
        parts.add("options", buildOptions());
        String response = restClient.post()
                .uri(jobsUrl)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .retrieve()
                .body(String.class);
        JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
        String jobId = firstText(root, "id", "jobId");
        if (jobId == null) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED, "Document AI response has no job id");
        }
        return jobId;
    }

    private JsonNode pollJob(String jobsUrl, String token, String jobId) throws Exception {
        String pollUrl = jobsUrl + "/" + URLEncoder.encode(jobId, StandardCharsets.UTF_8)
                + "?returnNullValues=false&extractedValues=true";
        String response = restClient.get()
                .uri(pollUrl)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .retrieve()
                .body(String.class);
        return objectMapper.readTree(response == null ? "{}" : response);
    }

    private String buildOptions() throws Exception {
        JsonNode parsed = objectMapper.readTree(properties.getDocumentAi().getOptions());
        ObjectNode options = parsed instanceof ObjectNode objectNode
                ? objectNode : objectMapper.createObjectNode();
        if (!properties.getDocumentAi().getSchemaId().isBlank()) {
            options.put("schemaId", properties.getDocumentAi().getSchemaId());
        }
        return objectMapper.writeValueAsString(options);
    }

    private ExtractionResult toResult(JsonNode root) {
        Map<String, Object> fields = ExtractionValues.documentAiHeaderFields(root);
        Map<String, Object> raw = new LinkedHashMap<>(ExtractionValues.flattenObject(root.path("extraction")));
        List<Map<String, Object>> lineItems = ExtractionValues.documentAiLineItems(root);
        if (!lineItems.isEmpty()) {
            raw.put("lineItems", lineItems);
        }
        return ExtractionValues.toResult("document-ai", fields, raw);
    }

    private static String firstText(JsonNode node, String... keys) {
        for (String key : keys) {
            String value = node.path(key).asText("");
            if (!value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String failureMessage(JsonNode root) {
        JsonNode messages = root.path("messages");
        if (messages.isArray() && !messages.isEmpty()) {
            JsonNode first = messages.get(0);
            String text = first.path("text").asText(first.path("message").asText(""));
            if (!text.isBlank()) {
                return text;
            }
        }
        return "unknown error";
    }
}
