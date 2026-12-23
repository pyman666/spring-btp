package com.example.btp.scaffold.integration.storage;

import com.example.btp.scaffold.common.error.BusinessException;
import com.example.btp.scaffold.common.error.ErrorCode;
import com.example.btp.scaffold.config.BtpProperties;
import com.example.btp.scaffold.integration.btp.BtpBindings;
import com.example.btp.scaffold.integration.btp.CredentialUtils;
import com.example.btp.scaffold.integration.btp.ServiceBinding;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

/**
 * SAP Object Store Service (S3-compatible). The binding supplies access key, secret, bucket and
 * endpoint; path-style access is required for BTP Object Store.
 */
@Slf4j
@Component
@Profile("!local")
public class S3ObjectStore implements ObjectStore {

    private final BtpBindings bindings;
    private final BtpProperties properties;
    private volatile S3Client client;
    private volatile String bucket;

    public S3ObjectStore(BtpBindings bindings, BtpProperties properties) {
        this.bindings = bindings;
        this.properties = properties;
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        try {
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket())
                    .key(key)
                    .contentType(contentType)
                    .contentLength((long) content.length)
                    .build();
            client().putObject(request, RequestBody.fromBytes(content));
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Object store upload failed for key {}", key, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Object store upload failed: " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            byte[] bytes = client().getObjectAsBytes(GetObjectRequest.builder()
                    .bucket(bucket()).key(key).build()).asByteArray();
            return Optional.of(bytes);
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            log.error("Object store download failed for key {}", key, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Object store download failed: " + e.getMessage(), e);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Object store download failed for key {}", key, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Object store download failed: " + e.getMessage(), e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            client().deleteObject(DeleteObjectRequest.builder().bucket(bucket()).key(key).build());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Object store delete failed for key {}", key, e);
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Object store delete failed: " + e.getMessage(), e);
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            client().headObject(HeadObjectRequest.builder().bucket(bucket()).key(key).build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw new BusinessException(ErrorCode.BTP_INTEGRATION_FAILED,
                    "Object store head request failed: " + e.getMessage(), e);
        }
    }

    private S3Client client() {
        S3Client local = client;
        if (local == null) {
            synchronized (this) {
                local = client;
                if (local == null) {
                    local = buildClient();
                    client = local;
                }
            }
        }
        return local;
    }

    private String bucket() {
        String local = bucket;
        if (local == null) {
            synchronized (this) {
                local = bucket;
                if (local == null) {
                    ServiceBinding binding = binding();
                    String resolved = CredentialUtils.text(binding.credentials(), "bucket", "bucket_name");
                    if (resolved == null) {
                        throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                                "Object store binding '" + binding.name() + "' has no bucket");
                    }
                    bucket = resolved;
                    local = resolved;
                }
            }
        }
        return local;
    }

    private S3Client buildClient() {
        ServiceBinding binding = binding();
        Map<String, Object> credentials = binding.credentials();
        String accessKey = CredentialUtils.text(credentials, "access_key_id", "accessKeyId", "accessKey");
        String secretKey = CredentialUtils.text(credentials, "secret_access_key", "secretAccessKey", "secretKey");
        String endpoint = CredentialUtils.text(credentials, "uri", "endpoint", "host");
        if (accessKey == null || secretKey == null || endpoint == null) {
            throw new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                    "Object store binding '" + binding.name() + "' is missing access key, secret or endpoint");
        }
        if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
            endpoint = "https://" + endpoint;
        }
        String region = CredentialUtils.text(credentials, "region");
        if (region == null) {
            region = "eu-central-1";
        }
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                .forcePathStyle(true)
                .httpClientBuilder(UrlConnectionHttpClient.builder())
                .build();
    }

    private ServiceBinding binding() {
        return bindings.find(properties.getServices().getObjectStoreInstanceName(), "objectstore", "object-store")
                .orElseThrow(() -> new BusinessException(ErrorCode.BTP_BINDING_MISSING,
                        "No objectstore binding found in VCAP_SERVICES"));
    }

    @PreDestroy
    void close() {
        S3Client local = client;
        if (local != null) {
            local.close();
        }
    }
}
