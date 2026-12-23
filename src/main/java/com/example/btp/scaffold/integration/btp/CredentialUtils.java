package com.example.btp.scaffold.integration.btp;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Helpers for reading the loosely-typed credential maps found in BTP service bindings.
 */
public final class CredentialUtils {

    private CredentialUtils() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> nested(Map<String, Object> source, String key) {
        Object value = source == null ? null : source.get(key);
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    public static String text(Map<String, Object> source, String... keys) {
        if (source == null) {
            return null;
        }
        for (String key : keys) {
            Object value = source.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString().trim();
            }
        }
        return null;
    }

    public static String firstNonBlank(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    /**
     * Builds an OAuth2 client-credentials endpoint from nested {@code uaa} credentials or flat fields.
     */
    public static OAuthEndpoint oauthEndpoint(Map<String, Object> credentials, String scope) {
        Map<String, Object> uaa = nested(credentials, "uaa");
        Map<String, Object> source = uaa.isEmpty() ? credentials : uaa;
        String authBase = text(source, "url", "oauth_token_url", "token_service_url", "tokenServiceUrl", "auth_url");
        if (authBase == null && uaa.isEmpty()) {
            authBase = text(credentials, "token_service_url");
        }
        String clientId = text(source, "clientid", "client_id", "clientId");
        String clientSecret = text(source, "clientsecret", "client_secret", "clientSecret");
        String tokenUrl = normalizeTokenUrl(authBase);
        return new OAuthEndpoint(tokenUrl, clientId, clientSecret, scope);
    }

    public static String normalizeTokenUrl(String authBase) {
        if (authBase == null || authBase.isBlank()) {
            return null;
        }
        String base = authBase.replaceAll("/+$", "");
        if (base.endsWith("/oauth/token")) {
            return base;
        }
        if (base.endsWith("/oauth")) {
            return base + "/token";
        }
        return base + "/oauth/token";
    }

    public static String stripTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        return url.replaceAll("/+$", "");
    }

    public static String joinUrl(String base, String path) {
        if (base == null) {
            return path;
        }
        if (path == null || path.isEmpty()) {
            return base;
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            return path;
        }
        String cleanBase = stripTrailingSlash(base);
        String cleanPath = path.startsWith("/") ? path : "/" + path;
        return cleanBase + cleanPath;
    }

    public static String formEncode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    public record OAuthEndpoint(String tokenUrl, String clientId, String clientSecret, String scope) {
        public boolean isComplete() {
            return tokenUrl != null && !tokenUrl.isBlank()
                    && clientId != null && !clientId.isBlank()
                    && clientSecret != null && !clientSecret.isBlank();
        }
    }
}
