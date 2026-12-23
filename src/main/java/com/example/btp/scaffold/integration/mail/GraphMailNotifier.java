package com.example.btp.scaffold.integration.mail;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.CredentialUtils.OAuthEndpoint;
import com.example.btp.scaffold.integration.btp.OAuthTokenClient;
import com.example.btp.scaffold.integration.credential.CredentialProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Sends the processing notification through Microsoft Graph. Graph client credentials come
 * from SAP Credential Store and are exchanged for an app-only token at runtime.
 */
@Slf4j
@Component
@Profile("!local")
public class GraphMailNotifier implements MailNotifier {

    private final BtpProperties properties;
    private final CredentialProvider credentialProvider;
    private final OAuthTokenClient tokenClient;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;

    public GraphMailNotifier(BtpProperties properties,
                             CredentialProvider credentialProvider,
                             OAuthTokenClient tokenClient,
                             ObjectMapper objectMapper,
                             RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.credentialProvider = credentialProvider;
        this.tokenClient = tokenClient;
        this.objectMapper = objectMapper;
        this.restClient = restClientBuilder.build();
    }

    @Override
    public void send(String recipient, String subject, String body) {
        Map<String, Object> credential = credentialProvider.getCredential(
                properties.getCredentialStore().getGraphCredentialName());
        String tenantId = CredentialUtils.text(credential, "tenantId", "tenant_id", "tenant");
        String clientId = CredentialUtils.text(credential, "clientId", "client_id", "appId");
        String clientSecret = CredentialUtils.text(credential, "clientSecret", "client_secret", "secret");
        String sender = CredentialUtils.firstNonBlank(properties.getGraph().getSender(),
                CredentialUtils.text(credential, "sender", "from", "username", "email"));
        if (tenantId == null || clientId == null || clientSecret == null || sender == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Graph credential '" + properties.getCredentialStore().getGraphCredentialName()
                            + "' must provide tenantId, clientId, clientSecret and sender");
        }
        String encodedTenant = URLEncoder.encode(tenantId, StandardCharsets.UTF_8).replace("+", "%20");
        String tokenUrl = properties.getGraph().getTokenUrl().replace("{tenantId}", encodedTenant);
        OAuthEndpoint endpoint = new OAuthEndpoint(tokenUrl, clientId, clientSecret, properties.getGraph().getScope());
        String accessToken = tokenClient.getToken(endpoint);

        String encodedSender = URLEncoder.encode(sender, StandardCharsets.UTF_8).replace("+", "%20");
        String sendUrl = properties.getGraph().getSendMailUrl().replace("{sender}", encodedSender);
        Map<String, Object> payload = Map.of(
                "message", Map.of(
                        "subject", subject,
                        "body", Map.of("contentType", "Text", "content", body),
                        "toRecipients", List.of(Map.of("emailAddress", Map.of("address", recipient)))),
                "saveToSentItems", true);
        try {
            restClient.post()
                    .uri(sendUrl)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(objectMapper.writeValueAsString(payload))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            log.error("Graph sendMail failed for recipient {}", recipient, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Graph sendMail failed: " + e.getMessage(), e);
        }
    }
}
