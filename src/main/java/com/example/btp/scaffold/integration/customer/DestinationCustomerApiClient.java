package com.example.btp.scaffold.integration.customer;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.sap.cloud.sdk.cloudplatform.connectivity.DestinationAccessor;
import com.sap.cloud.sdk.cloudplatform.connectivity.HttpClientAccessor;
import com.sap.cloud.sdk.cloudplatform.connectivity.HttpDestination;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.Header;
import org.apache.http.HttpEntity;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads source PDFs through the BTP Destination Service. The SDK resolves authentication,
 * destination certificates, and on-premise Cloud Connector proxying transparently.
 */
@Slf4j
@Component
@Profile("!local")
public class DestinationCustomerApiClient implements CustomerApiClient {

    private static final Pattern FILENAME_PATTERN =
            Pattern.compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE);

    private final BtpProperties properties;

    public DestinationCustomerApiClient(BtpProperties properties) {
        this.properties = properties;
    }

    @Override
    public DownloadedDocument download(String documentId) {
        String destinationName = properties.getDestination().getCustomerApi();
        HttpDestination destination;
        try {
            destination = DestinationAccessor.getDestination(destinationName).asHttp();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Cannot resolve destination '" + destinationName + "': " + e.getMessage(), e);
        }
        String path = properties.getCustomerApi().getDocumentPath()
                .replace("{documentId}", URLEncoder.encode(documentId, StandardCharsets.UTF_8)
                        .replace("+", "%20"));
        URI uri = URI.create(CredentialUtils.joinUrl(destination.getUri().toString(), path));
        HttpGet request = new HttpGet(uri);
        request.setHeader("Accept", "application/pdf, application/octet-stream, */*");
        try {
            CloseableHttpClient client = (CloseableHttpClient) HttpClientAccessor.getHttpClient(destination);
            try (CloseableHttpResponse response = client.execute(request)) {
                int status = response.getStatusLine().getStatusCode();
                HttpEntity entity = response.getEntity();
                byte[] body = entity == null ? new byte[0] : EntityUtils.toByteArray(entity);
                if (status < 200 || status >= 300) {
                    throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                            "Customer API returned HTTP " + status + " for document " + documentId);
                }
                String contentType = entity != null && entity.getContentType() != null
                        ? entity.getContentType().getValue() : "application/pdf";
                String fileName = resolveFileName(response.getFirstHeader("Content-Disposition"), documentId);
                return new DownloadedDocument(fileName, contentType, body);
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Customer API download failed for destination {}", destinationName, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Customer API download failed: " + e.getMessage(), e);
        }
    }

    private String resolveFileName(Header contentDisposition, String documentId) {
        if (contentDisposition != null) {
            Matcher matcher = FILENAME_PATTERN.matcher(contentDisposition.getValue());
            if (matcher.find()) {
                String raw = matcher.group(1).trim();
                try {
                    return URLDecoderHolder.decode(raw);
                } catch (Exception ignored) {
                    return raw;
                }
            }
        }
        return documentId + ".pdf";
    }

    private static final class URLDecoderHolder {
        static String decode(String value) {
            return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
        }
    }
}
