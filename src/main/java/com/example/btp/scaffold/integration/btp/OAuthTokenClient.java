package com.example.btp.scaffold.integration.btp;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-credentials token cache for BTP service bindings (XSUAA, Malware Scanning, Document AI, ...).
 * Supports both client-secret (HTTP Basic) and JWT client-assertion flows. Tokens are cached per
 * endpoint/client/scope and refreshed shortly before expiry.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuthTokenClient {

    public static final String CLIENT_ASSERTION_TYPE = "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    private static final long EXPIRY_SAFETY_SECONDS = 60L;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final Map<String, CachedToken> cache = new ConcurrentHashMap<>();

    public String getToken(OAuthEndpoint endpoint) {
        if (endpoint == null || !endpoint.isComplete()) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Service binding does not contain complete OAuth client credentials");
        }
        return token(new TokenRequest(endpoint.tokenUrl(), endpoint.clientId(), endpoint.clientSecret(),
                endpoint.scope(), null));
    }

    /** JWT client-assertion flow, used by Credential Store certificate bindings. */
    public String getTokenWithClientAssertion(String tokenUrl, String clientId, String clientAssertion) {
        if (!StringUtils.hasText(tokenUrl) || !StringUtils.hasText(clientId)
                || !StringUtils.hasText(clientAssertion)) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Service binding does not contain complete client-assertion credentials");
        }
        return token(new TokenRequest(tokenUrl, clientId, null, null, clientAssertion));
    }

    private String token(TokenRequest request) {
        String key = request.cacheKey();
        CachedToken cached = cache.get(key);
        if (cached != null && cached.isValid()) {
            return cached.accessToken();
        }
        synchronized (cache) {
            cached = cache.get(key);
            if (cached != null && cached.isValid()) {
                return cached.accessToken();
            }
            CachedToken refreshed = requestToken(request);
            cache.put(key, refreshed);
            return refreshed.accessToken();
        }
    }

    private CachedToken requestToken(TokenRequest request) {
        String body = "grant_type=client_credentials";
        RestClient.RequestBodySpec spec = restClient.post()
                .uri(request.tokenUrl())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED);
        if (request.clientAssertion() != null) {
            body += "&client_id=" + CredentialUtils.formEncode(request.clientId())
                    + "&client_assertion_type=" + CredentialUtils.formEncode(CLIENT_ASSERTION_TYPE)
                    + "&client_assertion=" + CredentialUtils.formEncode(request.clientAssertion());
        } else {
            spec = spec.headers(headers -> headers.setBasicAuth(request.clientId(), request.clientSecret()));
            if (request.scope() != null && !request.scope().isBlank()) {
                body += "&scope=" + CredentialUtils.formEncode(request.scope());
            }
        }
        try {
            String response = spec.body(body).retrieve().body(String.class);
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
            log.error("OAuth token request failed for {}: {}", request.tokenUrl(), e.getMessage());
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "OAuth token request failed: " + e.getMessage(), e);
        }
    }

    private record TokenRequest(String tokenUrl,
                                String clientId,
                                String clientSecret,
                                String scope,
                                String clientAssertion) {

        String cacheKey() {
            return tokenUrl + "|" + clientId + "|" + (scope == null ? "" : scope)
                    + "|" + (clientAssertion == null ? "secret" : "assertion");
        }
    }

    private record CachedToken(String accessToken, Instant expiresAt) {
        boolean isValid() {
            return Instant.now().isBefore(expiresAt);
        }
    }
}
