package com.example.btp.scaffold.integration.credential;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SAP Credential Store REST client. Retrieves a named credential and decodes JSON payloads
 * (for example Graph API client credentials) without ever persisting them in application config.
 */
@Slf4j
@Component
@Profile("!local")
public class CredentialStoreClient implements CredentialProvider {

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public CredentialStoreClient(BtpBindings bindings,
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

    @Override
    public Map<String, Object> getCredential(String name) {
        if (name == null || !name.matches("[A-Za-z0-9._-]+")) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED, "Invalid credential name");
        }
        ServiceBinding binding = bindings.find(properties.getServices().getCredentialStoreInstanceName(),
                        "credstore", "credential-store")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No credstore binding found in VCAP_SERVICES"));
        Map<String, Object> credentials = binding.credentials();
        String baseUrl = CredentialUtils.text(credentials, "url", "api_url");
        if (baseUrl == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Credential store binding '" + binding.name() + "' has no url");
        }
        OAuthEndpoint oauth = CredentialUtils.oauthEndpoint(credentials, null);
        String encodedName = URLEncoder.encode(name, StandardCharsets.UTF_8);
        String endpoint = CredentialUtils.joinUrl(baseUrl,
                properties.getCredentialStore().getApiPath() + "/" + encodedName);
        try {
            String response = restClient.get()
                    .uri(endpoint)
                    .header("Authorization", "Bearer " + tokenClient.getToken(oauth))
                    .header("Accept", "application/json")
                    .retrieve()
                    .body(String.class);
            return decodeCredential(response);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Credential Store lookup failed for credential '{}'", name, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Credential Store lookup failed: " + e.getMessage(), e);
        }
    }

    private Map<String, Object> decodeCredential(String response) throws Exception {
        JsonNode root = objectMapper.readTree(response == null ? "{}" : response);
        Map<String, Object> result = new LinkedHashMap<>();
        if (!root.isObject()) {
            return result;
        }
        JsonNode valueNode = root.path("value");
        if (valueNode.isTextual()) {
            String rawValue = valueNode.asText();
            try {
                JsonNode embedded = objectMapper.readTree(rawValue);
                if (embedded.isObject()) {
                    result.putAll(objectMapper.convertValue(embedded, new TypeReference<Map<String, Object>>() {
                    }));
                } else {
                    result.put("value", rawValue);
                }
            } catch (Exception ignored) {
                result.put("value", rawValue);
            }
        } else if (valueNode.isObject()) {
            result.putAll(objectMapper.convertValue(valueNode, new TypeReference<Map<String, Object>>() {
            }));
        }
        root.fields().forEachRemaining(entry -> {
            if (!"value".equals(entry.getKey()) && entry.getValue().isValueNode()) {
                result.putIfAbsent(entry.getKey(), entry.getValue().asText());
            }
        });
        return Map.copyOf(result);
    }
}
