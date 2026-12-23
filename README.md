# spring-btp-scaffold

English | [中文](README.zh-CN.md)

A production-oriented **Spring Boot 3.5 / Java 21** scaffold for **SAP Business Technology Platform (BTP)**. It wires the common BTP services into one realistic, business-neutral document processing pipeline so new projects can start from a working baseline instead of copy-pasting integrations.

- **Default `local` profile**: no BTP account required; H2 + in-memory adapters run the full pipeline and the test suite.
- **`cloud` profile**: resolves real service bindings from `VCAP_SERVICES`, connects every BTP service and enables XSUAA JWT security.
- **No secrets, no business specifics**: credentials come only from service bindings or Credential Store; no company or customer names in code.

---

## 1. Scenario and end-to-end flow

A document pipeline triggered by Job Scheduling Service:

```mermaid
flowchart LR
    JS[Job Scheduler] -->|POST /api/job-scheduler/trigger| API[Spring Boot API]
    U[Frontend / caller] -->|XSUAA JWT| API
    API -->|async worker| P[DocumentPipelineService]
    P -->|Destination Service| C[Customer API<br/>download PDF]
    C --> M[Malware Scanning]
    M --> O[(Object Store<br/>S3-compatible)]
    O --> D[Document AI<br/>parse PDF]
    D -.failed and configured.-> AI[AI Core<br/>LLM fallback]
    D --> H[(HANA Schema<br/>DOCUMENT_RECORD)]
    AI --> H
    H --> FE[GET /api/documents<br/>paging / filters]
    P -->|Destination + Connectivity<br/>Cloud Connector| ERP[SAP ERP Archiving API]
    P -->|Credential Store| CS[Graph app credential]
    CS --> G[Microsoft Graph<br/>Outlook notification]
```

Every stage is persisted on `DOCUMENT_JOB`: `PENDING → FETCHING → SCANNING → STORING → PARSING → ARCHIVING → NOTIFYING → COMPLETED`; any failure moves the job to `FAILED` with the error message and can be retried. `DOCUMENT_JOB.SOURCE_DOCUMENT_ID` is unique, so re-delivered triggers return the existing job. Parsed data is upserted into `DOCUMENT_RECORD` by `SOURCE_DOCUMENT_ID` and exposed through the paging/filter API.

---

## 2. Project structure

```
src/main/java/com/example/btp/scaffold
├── BtpScaffoldApplication.java
├── common
│   ├── error          # ErrorCode / BusinessException / GlobalExceptionHandler (RFC 7807)
│   ├── idempotency    # IdempotencyService / IDEMPOTENCY_RECORD + scheduled cleanup
│   └── jpa            # JpaQuery, PageRequestDTO/PageResponseDTO, @QueryField, LambdaUtils
├── config             # BtpProperties, CloudBindingConfig, RestClientConfig, Security, Async, CORS, OpenAPI
├── business
│   ├── api            # DocumentJobController / DocumentRecordController / ScheduleController / JobSchedulerController
│   ├── entity         # DocumentJobEntity, DocumentRecordEntity, JobStatus
│   ├── model          # request/response DTOs, ExtractionResult, DocumentPageRequest
│   ├── repository     # Spring Data JPA repositories
│   └── service        # DocumentJobService, DocumentPipelineService, DocumentRecordService, JobScheduleService
└── integration
    ├── btp            # BtpBindings (VCAP_SERVICES), CredentialUtils, OAuthTokenClient
    ├── customer       # CustomerApiClient + DestinationCustomerApiClient
    ├── scan           # MalwareScanner + MalwareScanningClient
    ├── storage        # ObjectStore + S3ObjectStore
    ├── parser         # DocumentParser + CloudDocumentParser / DocumentAiClient / AiCoreClient
    ├── archive        # ErpArchiveClient + DestinationErpArchiveClient
    ├── credential     # CredentialProvider + CredentialStoreClient / CredentialStoreCrypto
    ├── mail           # MailNotifier + GraphMailNotifier
    ├── jobscheduler   # JobSchedulerClient + JobSchedulerRestClient
    └── local          # local-profile in-memory adapters + LocalIntegrationConfiguration
```

All adapters use Lombok constructor injection (`@RequiredArgsConstructor`) with `final` dependencies. `BtpBindings` is a plain class created by `CloudBindingConfig` from `VCAP_SERVICES`.

Root files:

| File | Purpose |
|---|---|
| `mta.yaml` | MTA descriptor: Java module, BTP service instances, XSUAA |
| `manifest.yml` | Plain `cf push` manifest |
| `xs-security.json` | XSUAA scopes / role templates / role collections / OAuth2 config |
| `pom.xml` | Spring Boot 3.5.13, SAP Cloud SDK 5.10.0, AWS SDK v2, PDFBox, springdoc, ngdbc, H2, Nimbus JOSE |

---

## 3. BTP service matrix

| Capability | BTP service / binding label | Adapter | Notes |
|---|---|---|---|
| Authentication | XSUAA / IAS, `xsuaa` | `CloudSecurityConfig` + SAP `resourceserver-security-spring-boot-starter` | OAuth2 resource server; scopes mapped to authorities; method-level `@PreAuthorize` |
| Target addressing & auth | Destination Service, `destination` (`lite`) | `DestinationCustomerApiClient`, `DestinationErpArchiveClient` | SAP Cloud SDK `DestinationAccessor` + `HttpClientAccessor`; handles destination auth, mTLS and Cloud Connector proxy |
| On-premise connectivity | Connectivity Service, `connectivity` (`lite`) | used automatically by Destination | On-premise destinations are proxied through Connectivity / Cloud Connector |
| Malware scanning | Malware Scanning, `malware-scanning` (or legacy `malware-scanner`) | `MalwareScanningClient` | Raw bytes `POST {url}/scan`; accepts `url` / `api_url` / `scan_url` / `sync_scan_url`; OAuth or Basic; fail-closed when `malwareDetected` is missing |
| Object storage | Object Store, `objectstore` (`s3-standard`) | `S3ObjectStore` | AWS SDK v2 S3 client, `forcePathStyle(true)`, deterministic key `documents/{sourceId}/{fileName}` |
| Document parsing | Document Information Extraction, `sap-document-information-extraction` | `DocumentAiClient` + `CloudDocumentParser` | multipart `file` + `options` submit → poll → header fields / line items |
| LLM fallback | AI Core, `aicore` (optional) | `AiCoreClient` | PDFBox text → deployment `/chat/completions`; only when `btp.ai-core.deployment-id` is set and Document AI fails |
| Database | HANA Schema, `hana` | `CloudDataSourceConfig` | HikariCP from the binding, driver `com.sap.db.jdbc.Driver`, `HANAColumnStoreDialect`; H2 locally |
| Credential management | Credential Store, `credstore` | `CredentialStoreClient` | `GET {url}{api-path}?name=...`; JWT client assertion + JWE decryption; optional `sapcp-credstore-namespace` header |
| Scheduling | Job Scheduling Service, `jobscheduler` | `JobSchedulerRestClient` + `JobSchedulerController` | `PUT /scheduler/jobs/{jobId}`; callback URL from `btp.job-scheduler.callback-base-url` or `VCAP_APPLICATION.application_uris[0]` |
| Email notification | Microsoft Graph (external API) | `GraphMailNotifier` | App credential from Credential Store exchanged for a token, then `sendMail` |
| Observability | Actuator + springdoc | `application.yml` / `OpenApiConfig` | `/actuator/health` probes, `/swagger-ui.html` (admin-only in cloud) |

### Binding resolution rules

`BtpBindings` parses `VCAP_SERVICES` once (also accepts a wrapper object). Every cloud adapter resolves bindings the same way:

1. If an instance name is configured (`btp.services.*-instance-name` / `BTP_*_INSTANCE`), it wins.
2. Otherwise the first binding matching the service label is used; multiple matches log a WARN.
3. An unknown instance name returns empty and does **not** silently fall back to another instance.

> Pitfall: subaccounts often bind several instances of the same service (dev/qa/prod Object Store). Never assume `[0]` is the right one — set the instance-name environment variable.

### Destination Service is not a credential store

Use Destination Service for **target addressing, authentication and Cloud Connector proxying**, and let the SAP Cloud SDK apply the destination's authentication (`DestinationAccessor.getDestination(name).asHttp()` + `HttpClientAccessor.getHttpClient(destination)`). Do **not** call the Destination Service REST API manually just to read `clientId`/`clientSecret` from destination properties, and do not store application credentials (for example Graph app credentials) in destinations — use Credential Store for that. The scaffold follows this rule: destinations are used only for the customer API and ERP archiving.

---

## 4. Configuration

`application.yml` contains only non-sensitive switches. All secrets come from service bindings or Credential Store.

| Property | Environment variable | Default | Purpose |
|---|---|---|---|
| `spring.profiles.default` | — | `local` | Local profile by default |
| — | `SPRING_PROFILES_ACTIVE` | — | Set to `cloud` on BTP |
| `btp.destination.customer-api` | `BTP_DESTINATION_CUSTOMER_API` | `CUSTOMER_API` | Destination for downloading customer documents |
| `btp.destination.erp-archive` | `BTP_DESTINATION_ERP_ARCHIVE` | `SAP_ERP_ARCHIVE` | Destination for ERP archiving |
| `btp.services.*-instance-name` | `BTP_*_INSTANCE` | empty | Binding instance names when multiple instances exist |
| `btp.customer-api.document-path` | — | `/documents/{documentId}/content` | Customer API path; `{documentId}` is URL-encoded |
| `btp.malware-scanning.api-path` | — | `/scan` | Malware scanning path |
| `btp.document-ai.schema-id` | `BTP_DOCUMENT_AI_SCHEMA_ID` | empty | Added to the `options` JSON as `schemaId` |
| `btp.document-ai.poll-interval-millis` / `max-poll-attempts` | — | `2000` / `30` | Polling interval and limit |
| `btp.ai-core.deployment-id` | `BTP_AI_CORE_DEPLOYMENT_ID` | empty | Empty disables the AI Core fallback |
| `btp.ai-core.resource-group` / `model` | `BTP_AI_CORE_RESOURCE_GROUP` | `default` / `gpt-4o` | AI Core resource group and model |
| `btp.ai-core.api-url` | `BTP_AI_CORE_API_URL` | empty | Overrides `serviceurls.AI_API_URL` from the binding |
| `btp.credential-store.api-path` | — | `/password` | Credential Store REST path; `name` is a query parameter |
| `btp.credential-store.namespace` | `BTP_CREDSTORE_NAMESPACE` | empty | Optional `sapcp-credstore-namespace` header |
| `btp.credential-store.graph-credential-name` | `BTP_GRAPH_CREDENTIAL_NAME` | `graph-api` | Graph credential name |
| `btp.graph.sender` | `BTP_GRAPH_SENDER` | empty | Sender mailbox; falls back to `sender` in the credential |
| `btp.job-scheduler.callback-base-url` | `BTP_CALLBACK_BASE_URL` | empty | Callback base URL; empty uses `VCAP_APPLICATION` |
| `btp.notification.default-recipient` | `BTP_NOTIFICATION_RECIPIENT` | empty | Default recipient when a job has no email |
| `btp.cors.allowed-origins` | `BTP_CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | Frontend CORS allow-list |
| `btp.datasource.*` | `BTP_HANA_INSTANCE` | see yml | HANA instance name and pool settings |
| `btp.http.connect-timeout` / `read-timeout` | — | `5s` / `60s` | Bounded timeouts for all `RestClient` calls |
| `btp.idempotency.retention-days` | — | `7` | Purge idempotency records older than this; `0` disables cleanup |
| `btp.idempotency.cleanup-cron` | — | `0 17 3 * * *` | Cleanup schedule |

`local` (`application-local.yml`) uses in-memory H2 (`jdbc:h2:mem:btp_scaffold`) and enables `/h2-console`. `cloud` (`application-cloud.yml`) uses the HANA column-store dialect.

---

## 5. Local development

Requirements: JDK 21 and Maven 3.9+.

```bash
mvn spring-boot:run
```

`LocalIntegrationConfiguration` replaces every external integration with a deterministic in-memory adapter:

| Interface | Local implementation | Behaviour |
|---|---|---|
| `CustomerApiClient` | `StubCustomerApiClient` | Generates placeholder PDF bytes named `<sourceDocumentId>.pdf` |
| `MalwareScanner` | `StubMalwareScanner` | Flags names containing `eicar` or content containing the EICAR test string |
| `ObjectStore` | `InMemoryObjectStore` | In-process map |
| `DocumentParser` | `StubDocumentParser` | Fixed sample fields, `parserProvider=local-stub` |
| `CredentialProvider` | `StubCredentialProvider` | Fake Graph credential |
| `MailNotifier` | `StubMailNotifier` | Records sent mail and logs it |
| `ErpArchiveClient` | `StubErpArchiveClient` | Returns `https://erp.example.local/archive/...`, counts calls |
| `JobSchedulerClient` | `StubJobSchedulerClient` | Logs registered schedules |

### API examples

```bash
# Trigger a job (202 + Location; replaying the same Idempotency-Key returns the same job)
curl -i -X POST http://localhost:8080/api/jobs \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-request-0001" \
  -d '{"sourceDocumentId":"INV-1001","fileName":"invoice.pdf","notifyEmail":"ops@example.com"}'

# Job status ({id} from the response or Location header)
curl http://localhost:8080/api/jobs/{id}

# Paged/filtered documents
curl "http://localhost:8080/api/documents?documentNumber=INVOICE&current=1&size=10&descs=updatedAt"

# One parsed document
curl http://localhost:8080/api/documents/{id}

# Simulate a Job Scheduler callback (without a body the daily scheduled-yyyyMMdd id is used)
curl -X POST http://localhost:8080/api/job-scheduler/trigger \
  -H "Content-Type: application/json" \
  -d '{"sourceDocumentId":"INV-2002","notifyEmail":"ops@example.com"}'

# Register a schedule (local only records it)
curl -X POST http://localhost:8080/api/schedules \
  -H "Content-Type: application/json" \
  -d '{"jobId":"nightly-doc-batch","name":"Nightly batch","cron":"0 0 2 * * *","callbackUrl":"https://app.example.com/api/job-scheduler/trigger"}'
```

- Swagger UI: `http://localhost:8080/swagger-ui.html` (no auth locally)
- H2 console: `http://localhost:8080/h2-console`, JDBC URL `jdbc:h2:mem:btp_scaffold`, user `sa`, empty password
- Failure example: `{"sourceDocumentId":"BAD-1","fileName":"eicar.pdf"}` is blocked by the stub scanner and the job becomes `FAILED`. Triggering the same `sourceDocumentId` again returns that failed job; fix `fileName` and call `POST /api/jobs/{id}/retry` to rerun it.

### Tests

```bash
mvn clean test
```

31 tests, all green:

- `DocumentPipelineIntegrationTest` (5): full local pipeline, idempotent triggers, concurrent triggers create one job, malware failure then replay, and retry resuming after archiving/notification without repeating ERP or mail calls.
- `DocumentApiIntegrationTest` (8): validation, 202 + Location, `Idempotency-Key` replay, over-long key, 404/405/415 problem responses, status polling, paging/filtering, 404/409, scheduler replay, schedule registration.
- `JpaQueryIntegrationTest` (4): `@QueryField` filters, date range, paging/sorting, `or` groups, LIKE escaping/case-insensitivity, `listAll`.
- `BtpBindingsTest` (4) / `BtpBindingsBeanTest` (1) / `CredentialUtilsTest` (4): binding selection, cloud bean creation, OAuth endpoint normalization.
- `CredentialStoreCryptoTest` (2): client-assertion signing and JWE decryption.
- `ExtractionValuesTest` (3): Document AI / AI Core field mapping, amount and date parsing.

---

## 6. Cloud deployment

### 6.1 Preparation

1. Ensure entitlements for the services used (plans vary by region/contract; adjust `mta.yaml`).
2. Rename `xsappname` in `xs-security.json` (globally unique per provider subaccount) and the MTA `ID`.
3. Create destinations:
   - `CUSTOMER_API`: target URL and authentication for the customer API (Basic/OAuth2/ClientCertificate/NoAuthentication);
   - `SAP_ERP_ARCHIVE`: ERP archiving target; on-premise targets use Cloud Connector through Connectivity.
   Destinations are for target addressing/authentication only — do not put application credentials in them.
4. Create a Credential Store entry named `graph-api`:

```json
{
  "tenantId": "<entra-tenant-id>",
  "clientId": "<app-registration-client-id>",
  "clientSecret": "<client-secret>",
  "sender": "no-reply@example.com"
}
```

> Placeholders only — no real secrets. If your credential is a `password` type (`username`/`password`), the notifier also accepts those keys. Restrict Graph `Mail.Send` application permission to the sender mailbox and rotate secrets.
>
> Credential Store uses a JWT client assertion when the binding provides `username` + `private_key` + `oauth_token_url`, and decrypts the JWE payload with `encryption.client_private_key`. Set `BTP_CREDSTORE_NAMESPACE` when the service requires the `sapcp-credstore-namespace` header.
5. Optional AI Core fallback: bind an existing `aicore` instance and set `BTP_AI_CORE_DEPLOYMENT_ID`. The MTA does not create this instance.

### 6.2 Deployment

**MTA (recommended)**

```bash
mbt build
cf deploy mta_archives/spring-btp-scaffold_1.0.0.mtar
```

The MTA creates the service instances and binds them to the `spring-btp-scaffold` application (`SPRING_PROFILES_ACTIVE=cloud`). To reuse existing instances, switch the resources to existing services or use `manifest.yml`.

**`cf push`**

```bash
mvn clean package
cf push    # reads manifest.yml; service instances must already exist
```

**Extra environment variables**: `BTP_CALLBACK_BASE_URL` (usually unnecessary; derived from the app URL), `BTP_GRAPH_SENDER`, `BTP_AI_CORE_DEPLOYMENT_ID`, `BTP_DOCUMENT_AI_SCHEMA_ID`, `BTP_CORS_ALLOWED_ORIGINS`, `BTP_CREDSTORE_NAMESPACE`, and `BTP_*_INSTANCE` when multiple instances exist.

### 6.3 Permissions (`xs-security.json`)

| Scope | Purpose | Role template / collection |
|---|---|---|
| `$XSAPPNAME.DocumentRead` | Read job status and parsed documents | `DocumentViewer` / **Document Viewer** |
| `$XSAPPNAME.DocumentWrite` | Trigger and retry jobs, call the scheduler callback | `DocumentOperator` / **Document Operator** (includes Read) |
| `$XSAPPNAME.DocumentAdmin` | Register schedules, access Actuator and OpenAPI | `DocumentAdmin` / **Document Administrator** |
| `$XSAPPNAME.JobScheduler` | Technical scope for Job Scheduler callbacks | `JobScheduler` |

Assign the role collections to business users. Configure OAuth 2.0 authentication for the Job Scheduler action and grant the client the `JobScheduler` scope. Adjust the XSUAA `redirect-uris` to your approuter/frontend route (the default uses a single `https://*.hana.ondemand.com` wildcard).

---

## 7. Security model

- **No hard-coded secrets**: `application*.yml` has no service secrets; credentials come from bindings or Credential Store; Graph credentials are not logged.
- **Stateless JWT resource server**: cloud disables sessions, form login, HTTP Basic and CSRF; XSUAA scopes (`app!t123.DocumentRead`) map to `DocumentRead`, and IAS `groups` are supported.
- **Method security**: controllers use `@PreAuthorize`; only `health`/`info` are public, other Actuator endpoints and Swagger/OpenAPI require `DocumentAdmin`; the Job Scheduler callback requires `JobScheduler`/`DocumentWrite`/`DocumentAdmin`.
- **CORS allow-list**: controlled by `btp.cors.allowed-origins`.
- **Problem details without leakage**: RFC 7807 `ProblemDetail` with stable `code`; 400/401/403/404/405/415 are mapped explicitly, 500 responses expose no stack trace; `server.error.include-message/stacktrace: never`.
- **Fail-closed scanning**: a scanner response without `malwareDetected` is treated as an integration failure, never as clean.
- **Input hardening**: `sourceDocumentId` / `fileName` are whitelisted and `..`-normalised in object keys; file names/IDs in request headers are stripped of CR/LF; document IDs are URL-encoded; sort fields are whitelisted by regex and resolved as entity paths.
- **Profile guard**: the `local` profile refuses to start when `VCAP_APPLICATION` is present, so a mistyped `SPRING_PROFILES_ACTIVE` cannot silently enable the open local security chain and in-memory stubs on BTP.

---

## 8. Production lessons

### 8.1 ID generation slows batch inserts

- Symptom: every `INSERT` into a large table is slow and `hibernate.jdbc.batch_size` has no effect.
- Root cause: `GenerationType.IDENTITY` makes Hibernate insert row by row and read the generated key, which disables JDBC batching and adds a round trip per row.
- Fix: pooled sequences `@GeneratedValue(strategy = GenerationType.SEQUENCE)` + `@SequenceGenerator(allocationSize = 100)` (`DOCUMENT_JOB_SEQ`, `DOCUMENT_RECORD_SEQ`) with `hibernate.jdbc.batch_size: 50`, `order_inserts: true`, `order_updates: true`.
- Alternative: application-side distributed IDs (Snowflake) — avoid per-row identity reads either way.
- When replacing `ddl-auto` with Flyway/HDI, include `INCREMENT BY 100` in the migration.

### 8.2 Network jitter processed the same POST twice

- Incident: a gateway or HTTP client re-sent the same `POST` after a timeout; the server processed the business logic twice.
- Root cause: "select then insert" is not atomic under concurrency/replay, and in-memory locks do not span Cloud Foundry instances.
- Fix (implemented):
  1. **Natural-key unique constraints**: `DOCUMENT_JOB.SOURCE_DOCUMENT_ID` and `DOCUMENT_RECORD.SOURCE_DOCUMENT_ID` are unique; a re-delivered trigger returns the existing job.
  2. **Database idempotency keys**: `POST /api/jobs` and `POST /api/job-scheduler/trigger` accept `Idempotency-Key` (≤128 chars); `IDEMPOTENCY_RECORD` uses the key as its primary key, and the resource creation + key claim commit in one transaction.
  3. **Conditional UPDATE state machine**: retry uses `UPDATE ... SET status='PENDING' WHERE id=? AND status='FAILED'`; 0 rows means another request won.
  4. **Uniqueness in the database**: the application only does fast lookups and friendly responses.
  5. **Dispatch after commit**: job creation + key claim run in a `TransactionTemplate`; `processAsync` is called only after commit.
  6. **Retry resumes at the last persisted stage**: stored content is read back from Object Store, an existing record skips parsing, a recorded archive URL skips ERP archiving and a notified job skips the mail. This prevents retries from duplicating non-idempotent side effects (ERP archive, email).
- Idempotency records are purged on a schedule (`btp.idempotency.*`); replayed requests are logged.

---

## 9. Engineering practices

1. **Async work and transactions stay separate**
   - The pipeline never holds a long `@Transactional` across remote calls; each stage persists its status first.
   - Trigger/retry commit the job (and optional idempotency claim) before dispatching the async worker, avoiding the "worker starts before commit" race.

2. **Bounded executor and graceful shutdown**
   - `documentTaskExecutor` uses a bounded queue + `CallerRunsPolicy` for backpressure instead of dropping work.
   - `spring.lifecycle.timeout-per-shutdown-phase: 30s` and `waitForTasksToCompleteOnShutdown` protect jobs during rolling restarts.

3. **Idempotency and retries**
   - `sourceDocumentId` is the natural key; `Idempotency-Key` gives request-level idempotency.
   - Object keys are deterministic, so re-execution overwrites the same object.
   - `DOCUMENT_RECORD` upserts by `SOURCE_DOCUMENT_ID`.
   - Only `FAILED` jobs can be retried; `PENDING` replays return the job; other states return 409.
   - Retries resume from persisted state (Object Store, record, archive URL, notified flag).

4. **Use Destination Service correctly**
   - `DestinationAccessor.getDestination(name).asHttp()` resolves URL, auth, certificates and Cloud Connector proxying.
   - Do not read credentials from destination properties or call the Destination REST API manually; use Credential Store for credentials.

5. **Bindings and tokens**
   - `BtpBindings` resolves by instance name, then label, and warns on ambiguity.
   - `OAuthTokenClient` caches client-credentials tokens by `tokenUrl + clientId + scope` (or client assertion) and refreshes 60 seconds early; it supports both Basic secret and JWT client assertion.
   - `CredentialUtils` handles nested `uaa` and flat credential fields, including `oauth_token_url`.

6. **Parser differences stay in adapters**
   - `DocumentParser` hides Document AI vs AI Core; `CloudDocumentParser` falls back only when a deployment ID is configured.
   - `ExtractionValues` maps `headerFields` arrays and AI Core JSON into one `ExtractionResult`, with European/US amount and date formats.
   - Raw extraction JSON is stored as a CLOB (`RAW_JSON`) for audit; the frontend view omits it.

7. **JpaQuery**
   - Type-safe `SFunction` + `LambdaUtils` avoid magic field names.
   - LIKE input escapes `%`, `_`, `\` and compares case-insensitively; sort fields are whitelisted and unknown fields are ignored; count queries do not append ORDER BY; page size is capped at 500.
   - `@QueryField` turns request DTO fields into filters automatically.

8. **HANA / HikariCP**
   - The `hana` binding provides `url`/`user`/`password` (and optional `schema`); HikariCP uses JDBC4 `isValid()` and leak detection.
   - HANA Cloud defaults to column store (`HANAColumnStoreDialect`).
   - The scaffold uses `ddl-auto: update`; production should switch to HDI/user-schema or Flyway/Liquibase.

9. **Object Store (S3-compatible)**
   - AWS SDK v2 with `forcePathStyle(true)`; reads `uri`/`host`/`bucket`/`access_key_id`/`secret_access_key`.
   - `NoSuchKeyException` / HTTP 404 means "not found".

10. **Local/cloud parity**
    - Every external integration is an interface; `local` injects in-memory adapters, so tests need no network.
    - Business code is unaware of the profile; cloud adapters are `@Profile("!local")`, local adapters `@Profile("local")`.

11. **Bounded HTTP calls**
    - A single `RestClient` bean applies `btp.http.connect-timeout` / `read-timeout` to every REST integration, so a hanging downstream cannot occupy a worker forever.

12. **Credential Store cryptography**
    - Certificate bindings use an RS256 JWT client assertion; credential payloads are decrypted with the binding's private key (JWE, RSA-OAEP-256/A256GCM).
    - The adapter also accepts plaintext JSON for test or legacy bindings.

13. **Constructor injection**
    - All adapters and services use Lombok `@RequiredArgsConstructor` with `final` fields; no field injection and no hand-written constructors for simple dependencies.

---

## 10. Extension directions

- Frontend + Approuter: HTML5 Application Repository and XSUAA login, with Approuter serving static assets and proxying `/api`.
- Production DDL: Flyway/Liquibase or HANA HDI, with `ddl-auto` disabled.
- Observability: correlation ID/MDC, OpenTelemetry or BTP Alert Notification.
- Resilience: retry backoff, dead-letter status, alerting; streaming for large files.
- Decoupling: Event Mesh / RabbitMQ instead of HTTP async triggers.
- Multi-environment: isolate dev/qa/prod through destination names and binding instance-name variables.
