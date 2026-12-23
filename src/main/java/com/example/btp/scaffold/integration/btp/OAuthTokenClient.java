package com.example.btp.scaffold.integration.btp;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-credentials token cache for BTP service bindings (XSUAA, Malware Scanning, Document AI, ...).
 * Tokens are cached per endpoint/client/scope and refreshed shortly before expiry.
 */
@Slf4j
@Component
public class OAuthTokenClient {

    private static final long EXPIRY_SAFETY_SECONDS = 60L;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Map<String, CachedToken> cache = new ConcurrentHashMap<>();

    public OAuthTokenClient(RestClient.Builder restClientBuilder, ObjectMapper objectMapper) {
        this.restClient = restClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    public String getToken(OAuthEndpoint endpoint) {
        if (endpoint == null || !endpoint.isComplete()) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Service binding does not contain complete OAuth client credentials");
        }
        String key = endpoint.tokenUrl() + "|" + endpoint.clientId() + "|" + (endpoint.scope() == null ? "" : endpoint.scope());
        CachedToken cached = cache.get(key);
        if (cached != null && cached.isValid()) {
            return cached.accessToken();
        }
        synchronized (cache) {
            cached = cache.get(key);
            if (cached != null && cached.isValid()) {
                return cached.accessToken();
            }
            CachedToken refreshed = requestToken(endpoint);
            cache.put(key, refreshed);
            return refreshed.accessToken();
        }
    }

    public void evict(OAuthEndpoint endpoint) {
        if (endpoint == null || endpoint.tokenUrl() == null) {
            return;
        }
        cache.keySet().removeIf(key -> key.startsWith(endpoint.tokenUrl() + "|"));
    }

    private CachedToken requestToken(OAuthEndpoint endpoint) {
        String body = "grant_type=client_credentials";
        if (endpoint.scope() != null && !endpoint.scope().isBlank()) {
            body += "&scope=" + CredentialUtils.formEncode(endpoint.scope());
        }
        try {
            String response = restClient.post()
                    .uri(endpoint.tokenUrl())
                    .headers(headers -> headers.setBasicAuth(endpoint.clientId(), endpoint.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode json = objectMapper.readTree(response == null ? "{}" : response);
            String token = json.path("access_token").asText("");
            if (token.isBlank()) {
                throw new IllegalStateException("Token response did not contain access_token");
            }
            long expiresIn = json.path("expires_in").asLong(3600L);
            long effectiveLifetime = Math.max(1L, expiresIn - EXPIRY_SAFETY_SECONDS);
            return new CachedToken(token, Instant.now().plusSeconds(effectiveLifetime));
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("OAuth token request failed for {}: {}", endpoint.tokenUrl(), e.getMessage());
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "OAuth token request failed: " + e.getMessage(), e);
        }
    }

    private record CachedToken(String accessToken, Instant expiresAt) {
        boolean isValid() {
            return Instant.now().isBefore(expiresAt);
        }
    }
}
