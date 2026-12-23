package com.example.btp.scaffold.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * All application-level knob switches. Secrets are intentionally absent:
 * service credentials always come from BTP service bindings (VCAP_SERVICES).
 */
@Data
@ConfigurationProperties(prefix = "btp")
public class BtpProperties {

    private Destination destination = new Destination();
    private Services services = new Services();
    private CustomerApi customerApi = new CustomerApi();
    private MalwareScanning malwareScanning = new MalwareScanning();
    private DocumentAi documentAi = new DocumentAi();
    private AiCore aiCore = new AiCore();
    private CredentialStore credentialStore = new CredentialStore();
    private Graph graph = new Graph();
    private Erp erp = new Erp();
    private JobScheduler jobScheduler = new JobScheduler();
    private Notification notification = new Notification();
    private DataSourceProperties datasource = new DataSourceProperties();
    private Cors cors = new Cors();
    private Http http = new Http();
    private Idempotency idempotency = new Idempotency();

    @Data
    public static class Destination {
        /** Destination Service name pointing to the customer API. */
        private String customerApi = "CUSTOMER_API";
        /** Destination Service name pointing to the SAP ERP archiving API (may use Cloud Connector). */
        private String erpArchive = "SAP_ERP_ARCHIVE";
    }

    @Data
    public static class Services {
        /** Instance names are optional; when blank the first binding matching the service label is used. */
        private String malwareScanningInstanceName = "";
        private String objectStoreInstanceName = "";
        private String documentAiInstanceName = "";
        private String credentialStoreInstanceName = "";
        private String jobSchedulerInstanceName = "";
        private String aiCoreInstanceName = "";
    }

    @Data
    public static class CustomerApi {
        /** Path appended to the Destination base URI; {documentId} is substituted safely. */
        private String documentPath = "/documents/{documentId}/content";
    }

    @Data
    public static class MalwareScanning {
        private String apiPath = "/scan";
    }

    @Data
    public static class DocumentAi {
        private String apiPath = "/document/jobs";
        /** Base options JSON sent as the multipart "options" part. */
        private String options = "{\"clientId\":\"default\",\"documentType\":\"invoice\"}";
        /** When set, added to the options as {@code schemaId} (required for custom document types). */
        private String schemaId = "";
        private long pollIntervalMillis = 2000;
        private int maxPollAttempts = 30;
    }

    @Data
    public static class AiCore {
        /** Blank disables the AI Core fallback parser. */
        private String deploymentId = "";
        private String resourceGroup = "default";
        /** Optional override; otherwise the AI Core binding / AI_API_URL env is used. */
        private String apiUrl = "";
        private String model = "gpt-4o";
    }

    @Data
    public static class CredentialStore {
        /** Credential Store REST path; {@code name} is sent as a query parameter. */
        private String apiPath = "/password";
        /** Optional {@code sapcp-credstore-namespace} header (subaccount id). */
        private String namespace = "";
        private String graphCredentialName = "graph-api";
    }

    @Data
    public static class Graph {
        private String scope = "https://graph.microsoft.com/.default";
        private String tokenUrl = "https://login.microsoftonline.com/{tenantId}/oauth2/v2.0/token";
        private String sendMailUrl = "https://graph.microsoft.com/v1.0/users/{sender}/sendMail";
        /** Sender mailbox; falls back to the "sender" field in the stored credential. */
        private String sender = "";
    }

    @Data
    public static class Erp {
        private String archivePath = "/api/documents/archive";
    }

    @Data
    public static class JobScheduler {
        /** Public application URL used as the callback target, e.g. https://my-app.cfapps.eu10.hana.ondemand.com */
        private String callbackBaseUrl = "";
        private String timeZone = "UTC";
    }

    @Data
    public static class Notification {
        private String defaultRecipient = "";
    }

    @Data
    public static class Cors {
        private java.util.List<String> allowedOrigins = java.util.List.of("http://localhost:5173", "http://localhost:3000");
    }

    @Data
    public static class Http {
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration readTimeout = Duration.ofSeconds(60);
    }

    @Data
    public static class Idempotency {
        /** Records older than this many days are purged; 0 disables the cleanup. */
        private int retentionDays = 7;
        private String cleanupCron = "0 17 3 * * *";
    }

    @Data
    public static class DataSourceProperties {
        private String hanaInstanceName = "";
        private int maximumPoolSize = 30;
        private int minimumIdle = 5;
        private long connectionTimeoutMillis = 30_000;
        private long idleTimeoutMillis = 600_000;
        private long maxLifetimeMillis = 1_800_000;
        private long leakDetectionThresholdMillis = 300_000;
    }
}
