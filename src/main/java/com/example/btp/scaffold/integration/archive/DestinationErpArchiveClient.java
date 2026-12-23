package com.example.btp.scaffold.integration.archive;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sap.cloud.sdk.cloudplatform.connectivity.DestinationAccessor;
import com.sap.cloud.sdk.cloudplatform.connectivity.HttpClientAccessor;
import com.sap.cloud.sdk.cloudplatform.connectivity.HttpDestination;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.entity.ContentType;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Posts the PDF to the SAP ERP archiving endpoint through a Destination. When the destination is
 * on-premise, the SAP Cloud SDK uses the Cloud Connector automatically via Connectivity Service;
 * no manual proxy or CSRF handling is required unless the target OData service demands it.
 */
@Slf4j
@Component
@Profile("!local")
public class DestinationErpArchiveClient implements ErpArchiveClient {

    private final BtpProperties properties;
    private final ObjectMapper objectMapper;

    public DestinationErpArchiveClient(BtpProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String archive(byte[] content, String sourceDocumentId, String fileName) {
        String destinationName = properties.getDestination().getErpArchive();
        HttpDestination destination;
        try {
            destination = DestinationAccessor.getDestination(destinationName).asHttp();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Cannot resolve destination '" + destinationName + "': " + e.getMessage(), e);
        }
        URI uri = URI.create(CredentialUtils.joinUrl(destination.getUri().toString(),
                properties.getErp().getArchivePath()));
        HttpPost request = new HttpPost(uri);
        request.setHeader("Accept", "application/json");
        request.setHeader("Slug", sanitizeHeader(fileName));
        request.setHeader("X-Source-Document-Id", sanitizeHeader(sourceDocumentId));
        request.setEntity(new ByteArrayEntity(content, ContentType.create("application/pdf")));
        try {
            CloseableHttpClient client = (CloseableHttpClient) HttpClientAccessor.getHttpClient(destination);
            try (CloseableHttpResponse response = client.execute(request)) {
                int status = response.getStatusLine().getStatusCode();
                HttpEntity entity = response.getEntity();
                String body = entity == null ? "" : EntityUtils.toString(entity);
                if (status < 200 || status >= 300) {
                    throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                            "ERP archiving returned HTTP " + status + " for document " + sourceDocumentId);
                }
                String location = response.getFirstHeader("Location") == null
                        ? null : response.getFirstHeader("Location").getValue();
                return location != null && !location.isBlank() ? location : extractUrl(body);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("ERP archiving call failed for document {}", sourceDocumentId, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "ERP archiving call failed: " + e.getMessage(), e);
        }
    }

    private String extractUrl(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            if (root.has("d")) {
                root = root.get("d");
            }
            for (String key : new String[]{"archiveUrl", "url", "URL", "location"}) {
                JsonNode node = root.path(key);
                if (node.isTextual() && !node.asText().isBlank()) {
                    return node.asText();
                }
            }
            JsonNode metadata = root.path("__metadata").path("id");
            if (metadata.isTextual() && !metadata.asText().isBlank()) {
                return metadata.asText();
            }
        } catch (Exception e) {
            log.warn("ERP archiving response is not JSON, ignoring body: {}", e.getMessage());
        }
        return null;
    }

    private static String sanitizeHeader(String value) {
        return value == null ? "" : value.replaceAll("[\\r\\n]", "_");
    }
}
