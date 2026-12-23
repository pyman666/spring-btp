package com.example.btp.scaffold.integration.credential;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * SAP Credential Store REST client. Retrieves a named credential, authenticates with the
 * certificate-based client assertion when the binding provides a private key, and decrypts the
 * JWE payload with the binding's {@code encryption.client_private_key}. Credentials are never
 * persisted in application config.
 */
@Slf4j
@Component
@Profile("!local")
@RequiredArgsConstructor
public class CredentialStoreClient implements CredentialProvider {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    @Override
    public Map<String, Object> getCredential(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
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
        String accessToken = accessToken(credentials);
        String endpoint = CredentialUtils.joinUrl(baseUrl, properties.getCredentialStore().getApiPath());
        URI uri = UriComponentsBuilder.fromUriString(endpoint)
                .queryParam("name", name)
                .build()
                .encode()
                .toUri();
        try {
            RestClient.RequestHeadersSpec<?> request = restClient.get()
                    .uri(uri)
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/json");
            String namespace = properties.getCredentialStore().getNamespace();
            if (StringUtils.hasText(namespace)) {
                request = request.header("sapcp-credstore-namespace", namespace);
            }
            String response = request.retrieve().body(String.class);
            String clientPrivateKey = CredentialUtils.text(
                    CredentialUtils.nested(credentials, "encryption"), "client_private_key");
            return decodeCredential(response, clientPrivateKey);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Credential Store lookup failed for credential '{}'", name, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Credential Store lookup failed: " + e.getMessage(), e);
        }
    }

    private String accessToken(Map<String, Object> credentials) {
        String tokenUrl = CredentialUtils.text(credentials, "oauth_token_url");
        String clientId = CredentialUtils.text(credentials, "username", "clientid", "client_id", "clientId");
        String privateKey = CredentialUtils.text(credentials, "private_key");
        if (tokenUrl != null && clientId != null && privateKey != null) {
            return tokenClient.getTokenWithClientAssertion(tokenUrl, clientId,
                    CredentialStoreCrypto.clientAssertion(clientId, tokenUrl, privateKey));
        }
        return tokenClient.getToken(CredentialUtils.oauthEndpoint(credentials, null));
    }

    private Map<String, Object> decodeCredential(String response, String clientPrivateKey) {
        String payload = response == null ? "" : response.trim();
        if (payload.isEmpty()) {
            return Map.of();
        }
        JsonNode envelope = parse(payload);
        if (envelope != null && envelope.isObject() && envelope.hasNonNull("value")) {
            JsonNode value = envelope.get("value");
            if (value.isTextual()) {
                payload = value.asText().trim();
            } else if (value.isObject()) {
                return toMap(value);
            }
        }
        if (isJwe(payload)) {
            if (!StringUtils.hasText(clientPrivateKey)) {
                throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "Credential Store returned an encrypted payload but the binding has no "
                                + "encryption.client_private_key");
            }
            payload = CredentialStoreCrypto.decrypt(payload, clientPrivateKey).trim();
        }
        JsonNode decoded = parse(payload);
        if (decoded == null) {
            return Map.of("value", payload);
        }
        if (decoded.isTextual()) {
            JsonNode embedded = parse(decoded.asText());
            return embedded != null && embedded.isObject()
                    ? toMap(embedded) : Map.of("value", decoded.asText());
        }
        if (decoded.isObject()) {
            JsonNode nestedValue = decoded.path("value");
            if (nestedValue.isTextual()) {
                JsonNode embedded = parse(nestedValue.asText());
                if (embedded != null && embedded.isObject()) {
                    return toMap(embedded);
                }
            }
            return toMap(decoded);
        }
        return Map.of("value", payload);
    }

    private Map<String, Object> toMap(JsonNode node) {
        Map<String, Object> values = objectMapper.convertValue(node, new TypeReference<Map<String, Object>>() {
        });
        return values == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    private JsonNode parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isJwe(String value) {
        return value != null && value.startsWith("eyJ")
                && value.chars().filter(c -> c == '.').count() == 4;
    }
}
