package com.example.btp.scaffold.integration.btp;

import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialUtilsTest {

    @Test
    void prefersNestedUaaCredentials() {
        Map<String, Object> credentials = new LinkedHashMap<>();
        credentials.put("url", "https://api.example.com");
        credentials.put("uaa", Map.of(
                "url", "https://auth.example.com",
                "clientid", "client-id",
                "clientsecret", "client-secret"));

        OAuthEndpoint endpoint = CredentialUtils.oauthEndpoint(credentials, "scope.read");

        assertThat(endpoint.isComplete()).isTrue();
        assertThat(endpoint.tokenUrl()).isEqualTo("https://auth.example.com/oauth/token");
        assertThat(endpoint.clientId()).isEqualTo("client-id");
        assertThat(endpoint.clientSecret()).isEqualTo("client-secret");
        assertThat(endpoint.scope()).isEqualTo("scope.read");
    }

    @Test
    void fallsBackToFlatFieldsAndNormalizesTokenUrlVariants() {
        Map<String, Object> credentials = Map.of(
                "token_service_url", "https://auth.example.com/oauth/token",
                "client_id", "flat-id",
                "client_secret", "flat-secret");

        OAuthEndpoint endpoint = CredentialUtils.oauthEndpoint(credentials, null);

        assertThat(endpoint.tokenUrl()).isEqualTo("https://auth.example.com/oauth/token");
        assertThat(endpoint.clientId()).isEqualTo("flat-id");
        assertThat(endpoint.clientSecret()).isEqualTo("flat-secret");
        assertThat(CredentialUtils.normalizeTokenUrl("https://auth.example.com/oauth/"))
                .isEqualTo("https://auth.example.com/oauth/token");
        assertThat(CredentialUtils.normalizeTokenUrl("https://auth.example.com/")).isEqualTo("https://auth.example.com/oauth/token");
        assertThat(CredentialUtils.normalizeTokenUrl(null)).isNull();
    }

    @Test
    void joinsUrlsSafely() {
        assertThat(CredentialUtils.joinUrl("https://host/", "/path")).isEqualTo("https://host/path");
        assertThat(CredentialUtils.joinUrl("https://host", "path")).isEqualTo("https://host/path");
        assertThat(CredentialUtils.joinUrl("https://host", "https://other/path")).isEqualTo("https://other/path");
        assertThat(CredentialUtils.joinUrl("https://host", "")).isEqualTo("https://host");
        assertThat(CredentialUtils.stripTrailingSlash("https://host///")).isEqualTo("https://host");
    }

    @Test
    void incompleteEndpointIsDetected() {
        assertThat(CredentialUtils.oauthEndpoint(Map.of("url", "https://auth.example.com"), null).isComplete())
                .isFalse();
    }
}
