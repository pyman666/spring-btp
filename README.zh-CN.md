# spring-btp-scaffold

[English](README.md) | 中文

面向 **SAP BTP（SAP Business Technology Platform）** 的 **Spring Boot 3.5 / Java 21** 生产级脚手架。它把常见 BTP 服务串成一条完整、无具体业务色彩、无任何密钥的文档处理流水线，后续新项目可以直接以此为基线启动，而不必从零复制粘贴各种集成代码。

- **默认 `local` profile**：无需 BTP 账号，H2 + 内存适配器即可跑通完整流水线和测试。
- **`cloud` profile**：从 `VCAP_SERVICES` 解析真实服务绑定，接入全部 BTP 服务并启用 XSUAA JWT 鉴权。
- **无密钥、无业务细节**：凭据只来自服务绑定或 Credential Store；代码中不出现公司或客户名称。

---

## 1. 场景与端到端流程

一条由 Job Scheduler 定时触发的文档处理链路：

```mermaid
flowchart LR
    JS[Job Scheduler] -->|POST /api/job-scheduler/trigger| API[Spring Boot API]
    U[前端 / 调用方] -->|XSUAA JWT| API
    API -->|异步任务| P[DocumentPipelineService]
    P -->|Destination Service| C[客户 API<br/>下载 PDF]
    C --> M[Malware Scanning]
    M --> O[(Object Store<br/>S3-compatible)]
    O --> D[Document AI<br/>解析 PDF]
    D -.失败且已配置.-> AI[AI Core<br/>大模型兜底]
    D --> H[(HANA Schema<br/>DOCUMENT_RECORD)]
    AI --> H
    H --> FE[GET /api/documents<br/>分页/筛选]
    P -->|Destination + Connectivity<br/>Cloud Connector| ERP[SAP ERP Archiving API]
    P -->|Credential Store| CS[Graph 应用凭据]
    CS --> G[Microsoft Graph<br/>Outlook 通知]
```

每个阶段都会落库到 `DOCUMENT_JOB`：`PENDING → FETCHING → SCANNING → STORING → PARSING → ARCHIVING → NOTIFYING → COMPLETED`；任一步骤异常进入 `FAILED` 并记录错误信息，可通过重试接口重新执行。`DOCUMENT_JOB.SOURCE_DOCUMENT_ID` 有唯一约束，重复触发（Job Scheduler 重投、网络重放、重复点击）返回已有任务。解析结果按 `SOURCE_DOCUMENT_ID` 幂等 upsert 到 `DOCUMENT_RECORD`，供前端分页、筛选查询。

---

## 2. 工程结构

```
src/main/java/com/example/btp/scaffold
├── BtpScaffoldApplication.java
├── common
│   ├── error          # ErrorCode / BusinessException / GlobalExceptionHandler (RFC 7807)
│   ├── idempotency    # IdempotencyService / IDEMPOTENCY_RECORD + 定时清理
│   └── jpa            # JpaQuery、PageRequestDTO/PageResponseDTO、@QueryField、LambdaUtils
├── config             # BtpProperties、CloudBindingConfig、RestClientConfig、Security、Async、CORS、OpenAPI
├── business
│   ├── api            # DocumentJobController / DocumentRecordController / ScheduleController / JobSchedulerController
│   ├── entity         # DocumentJobEntity、DocumentRecordEntity、JobStatus
│   ├── model          # 请求/响应 DTO、ExtractionResult、DocumentPageRequest
│   ├── repository     # Spring Data JPA repositories
│   └── service        # DocumentJobService、DocumentPipelineService、DocumentRecordService、JobScheduleService
└── integration
    ├── btp            # BtpBindings(VCAP_SERVICES 解析)、CredentialUtils、OAuthTokenClient
    ├── customer       # CustomerApiClient + DestinationCustomerApiClient
    ├── scan           # MalwareScanner + MalwareScanningClient
    ├── storage        # ObjectStore + S3ObjectStore
    ├── parser         # DocumentParser + CloudDocumentParser / DocumentAiClient / AiCoreClient
    ├── archive        # ErpArchiveClient + DestinationErpArchiveClient
    ├── credential     # CredentialProvider + CredentialStoreClient / CredentialStoreCrypto
    ├── mail           # MailNotifier + GraphMailNotifier
    ├── jobscheduler   # JobSchedulerClient + JobSchedulerRestClient
    └── local          # local profile 的内存实现与 LocalIntegrationConfiguration
```

所有适配器和服务统一使用 Lombok 构造器注入（`@RequiredArgsConstructor` + `final` 字段），不使用字段注入，也不为简单依赖手写构造函数。`BtpBindings` 是普通类，由 `CloudBindingConfig` 从 `VCAP_SERVICES` 创建。

根目录文件：

| 文件 | 说明 |
|---|---|
| `mta.yaml` | MTA 部署描述符：Java 模块 + 各 BTP 服务实例 + XSUAA |
| `manifest.yml` | 纯 `cf push` 方式的部署清单 |
| `xs-security.json` | XSUAA scopes / role templates / role collections / OAuth2 配置 |
| `pom.xml` | Spring Boot 3.5.13、SAP Cloud SDK 5.10.0、AWS SDK v2、PDFBox、springdoc、ngdbc、H2、Nimbus JOSE |

---

## 3. BTP 服务矩阵

| 能力 | BTP 服务 / 绑定 label | 代码适配器 | 说明 |
|---|---|---|---|
| 鉴权 | XSUAA / IAS，`xsuaa` | `CloudSecurityConfig` + SAP `resourceserver-security-spring-boot-starter` | OAuth2 Resource Server；scope 映射为 authority；方法级 `@PreAuthorize` |
| 目标系统寻址与认证 | Destination Service，`destination`（`lite`） | `DestinationCustomerApiClient`、`DestinationErpArchiveClient` | SAP Cloud SDK `DestinationAccessor` + `HttpClientAccessor`，自动处理目标认证、mTLS、Cloud Connector 代理 |
| 本地系统连通 | Connectivity Service，`connectivity`（`lite`） | 随 Destination 自动使用 | On-Premise 目标由 SDK 经 Connectivity / Cloud Connector 转发 |
| 恶意软件扫描 | Malware Scanning，`malware-scanning`（兼容旧 label `malware-scanner`） | `MalwareScanningClient` | 原始字节 `POST {url}/scan`；兼容 `url` / `api_url` / `scan_url` / `sync_scan_url`；支持 OAuth 或 Basic；响应缺 `malwareDetected` 时 fail-closed |
| 对象存储 | Object Store，`objectstore`（`s3-standard`） | `S3ObjectStore` | AWS SDK v2 S3Client，`forcePathStyle(true)`，确定性 key `documents/{sourceId}/{fileName}` |
| 文档解析 | Document Information Extraction，`sap-document-information-extraction` | `DocumentAiClient` + `CloudDocumentParser` | multipart `file` + `options` 提交任务 → 轮询 → 抽取 headerFields / lineItems |
| 大模型兜底 | AI Core，`aicore`（可选） | `AiCoreClient` | PDFBox 抽取文本 → deployment `/chat/completions`；仅在配置 `btp.ai-core.deployment-id` 且 Document AI 失败时触发 |
| 数据库 | HANA Schema，`hana` | `CloudDataSourceConfig` | 基于绑定创建 HikariCP，驱动 `com.sap.db.jdbc.Driver`，方言 `HANAColumnStoreDialect`；本地用 H2 |
| 凭据管理 | Credential Store，`credstore` | `CredentialStoreClient` | `GET {url}{api-path}?name=...`；JWT client assertion + JWE 解密；可选 `sapcp-credstore-namespace` 头 |
| 定时调度 | Job Scheduling Service，`jobscheduler` | `JobSchedulerRestClient` + `JobSchedulerController` | `PUT /scheduler/jobs/{jobId}` 注册 cron；回调地址默认取 `btp.job-scheduler.callback-base-url`，否则从 `VCAP_APPLICATION.application_uris[0]` 推导 |
| 邮件通知 | Microsoft Graph（外部 API） | `GraphMailNotifier` | 从 Credential Store 读取应用凭据换取 token 后调用 `sendMail` |
| 运维观测 | Actuator + springdoc | `application.yml` / `OpenApiConfig` | `/actuator/health` 探针、`/swagger-ui.html`（cloud 下仅管理员可访问） |

### 绑定解析规则

`BtpBindings` 启动时解析 `VCAP_SERVICES`（兼容外层包一层 `VCAP_SERVICES` 的 JSON）。所有云适配器都通过同一套规则取绑定：

1. 若配置了实例名（如 `btp.services.object-store-instance-name` / 环境变量 `BTP_OBJECT_STORE_INSTANCE`），**实例名优先**；
2. 否则按服务 label 取第一个绑定，并在存在多个同 label 绑定时打 WARN 日志；
3. 实例名找不到时返回空，不会偷偷回退到其他实例，避免拿错服务。

> 踩坑：子账号里同一服务常有多个实例（例如 dev/qa 两套 Object Store）。永远不要假设 `VCAP_SERVICES` 同一 label 下 `[0]` 就是目标实例——用实例名环境变量显式指定。

### Destination Service 不是凭据库

Destination Service 只负责**目标寻址、认证和 Cloud Connector 代理**，认证应由 SAP Cloud SDK 根据 destination 配置自动应用（`DestinationAccessor.getDestination(name).asHttp()` + `HttpClientAccessor.getHttpClient(destination)`）。不要为了拿 `clientId` / `clientSecret` 手动调用 Destination Service REST API，也不要把应用凭据（例如 Graph 应用凭据）存到 destination 里——凭据应放 Credential Store。本脚手架严格遵循这一点：destination 只用于客户 API 和 ERP 归档。

---

## 4. 配置说明

`application.yml` 中只放**非敏感**开关，所有密钥均来自服务绑定或 Credential Store。

| 配置项 | 环境变量 | 默认值 | 说明 |
|---|---|---|---|
| `spring.profiles.default` | — | `local` | 本地默认 profile |
| — | `SPRING_PROFILES_ACTIVE` | — | 云上设为 `cloud` |
| `btp.destination.customer-api` | `BTP_DESTINATION_CUSTOMER_API` | `CUSTOMER_API` | 下载客户文档的 Destination 名称 |
| `btp.destination.erp-archive` | `BTP_DESTINATION_ERP_ARCHIVE` | `SAP_ERP_ARCHIVE` | ERP 归档 Destination 名称 |
| `btp.services.*-instance-name` | `BTP_*_INSTANCE` | 空 | 多实例时指定绑定实例名 |
| `btp.customer-api.document-path` | — | `/documents/{documentId}/content` | 客户 API 路径，`{documentId}` 会被 URL 编码替换 |
| `btp.malware-scanning.api-path` | — | `/scan` | 恶意软件扫描路径 |
| `btp.document-ai.schema-id` | `BTP_DOCUMENT_AI_SCHEMA_ID` | 空 | 写入 options 的 schemaId |
| `btp.document-ai.poll-interval-millis` / `max-poll-attempts` | — | `2000` / `30` | 轮询间隔与次数上限 |
| `btp.ai-core.deployment-id` | `BTP_AI_CORE_DEPLOYMENT_ID` | 空 | 为空则关闭 AI Core 兜底 |
| `btp.ai-core.resource-group` / `model` | `BTP_AI_CORE_RESOURCE_GROUP` | `default` / `gpt-4o` | AI Core 资源组与模型 |
| `btp.ai-core.api-url` | `BTP_AI_CORE_API_URL` | 空 | 不填则取绑定 `serviceurls.AI_API_URL` |
| `btp.credential-store.api-path` | — | `/password` | Credential Store REST 路径，`name` 作为查询参数 |
| `btp.credential-store.namespace` | `BTP_CREDSTORE_NAMESPACE` | 空 | 可选的 `sapcp-credstore-namespace` 头 |
| `btp.credential-store.graph-credential-name` | `BTP_GRAPH_CREDENTIAL_NAME` | `graph-api` | Graph 凭据名称 |
| `btp.graph.sender` | `BTP_GRAPH_SENDER` | 空 | 发件邮箱，缺省取凭据中的 `sender` |
| `btp.job-scheduler.callback-base-url` | `BTP_CALLBACK_BASE_URL` | 空 | 回调应用公网地址；空则用 `VCAP_APPLICATION` |
| `btp.notification.default-recipient` | `BTP_NOTIFICATION_RECIPIENT` | 空 | 任务未指定邮箱时的默认通知收件人 |
| `btp.cors.allowed-origins` | `BTP_CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | 前端跨域白名单 |
| `btp.datasource.*` | `BTP_HANA_INSTANCE` | 见 yml | HANA 实例名与连接池参数 |
| `btp.http.connect-timeout` / `read-timeout` | — | `5s` / `60s` | 所有 `RestClient` 调用的连接/读取超时 |
| `btp.idempotency.retention-days` | — | `7` | 幂等记录保留天数，`0` 关闭清理 |
| `btp.idempotency.cleanup-cron` | — | `0 17 3 * * *` | 清理任务 cron |

`local` profile（`application-local.yml`）使用内存 H2（`jdbc:h2:mem:btp_scaffold`）并开启 `/h2-console`；`cloud` profile（`application-cloud.yml`）使用 HANA 列存方言。

---

## 5. 本地运行

前置：JDK 21、Maven 3.9+。

```bash
mvn spring-boot:run
```

默认 `local` profile 下所有外部依赖被 `LocalIntegrationConfiguration` 替换成确定性内存实现：

| 接口 | 本地实现 | 行为 |
|---|---|---|
| `CustomerApiClient` | `StubCustomerApiClient` | 生成 `<sourceDocumentId>.pdf` 的占位 PDF 字节 |
| `MalwareScanner` | `StubMalwareScanner` | 文件名包含 `eicar` 或内容包含 EICAR 测试字符串时判定带毒 |
| `ObjectStore` | `InMemoryObjectStore` | 进程内 Map |
| `DocumentParser` | `StubDocumentParser` | 返回固定示例字段，`parserProvider=local-stub` |
| `CredentialProvider` | `StubCredentialProvider` | 返回假的 Graph 凭据 |
| `MailNotifier` | `StubMailNotifier` | 记录已发送邮件并打日志 |
| `ErpArchiveClient` | `StubErpArchiveClient` | 返回 `https://erp.example.local/archive/...`，并统计调用次数 |
| `JobSchedulerClient` | `StubJobSchedulerClient` | 记录注册的定时任务 |

### 体验接口

```bash
# 触发任务（202 + Location 头；带 Idempotency-Key 时同一请求重放返回同一个任务）
curl -i -X POST http://localhost:8080/api/jobs \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-request-0001" \
  -d '{"sourceDocumentId":"INV-1001","fileName":"invoice.pdf","notifyEmail":"ops@example.com"}'

# 查询任务状态（{id} 取自触发响应的 id 或 Location 头）
curl http://localhost:8080/api/jobs/{id}

# 分页/筛选查询解析后的文档
curl "http://localhost:8080/api/documents?documentNumber=INVOICE&current=1&size=10&descs=updatedAt"

# 单个解析文档
curl http://localhost:8080/api/documents/{id}

# 模拟 Job Scheduler 回调（不传 body 时使用当天 scheduled-yyyyMMdd 作为 sourceDocumentId）
curl -X POST http://localhost:8080/api/job-scheduler/trigger \
  -H "Content-Type: application/json" \
  -d '{"sourceDocumentId":"INV-2002","notifyEmail":"ops@example.com"}'

# 注册定时任务（local 下只记录，不真正调度）
curl -X POST http://localhost:8080/api/schedules \
  -H "Content-Type: application/json" \
  -d '{"jobId":"nightly-doc-batch","name":"Nightly batch","cron":"0 0 2 * * *","callbackUrl":"https://app.example.com/api/job-scheduler/trigger"}'
```

- Swagger UI：`http://localhost:8080/swagger-ui.html`（local 无需认证）
- H2 Console：`http://localhost:8080/h2-console`，JDBC URL `jdbc:h2:mem:btp_scaffold`，用户名 `sa`，密码为空
- 触发失败示例：`{"sourceDocumentId":"BAD-1","fileName":"eicar.pdf"}` 会被 stub 扫描器拦截，任务进入 `FAILED`。相同 `sourceDocumentId` 再次触发会返回这个 `FAILED` 任务而不是新建；修改 `fileName` 后调用 `POST /api/jobs/{id}/retry` 可重新跑通。

### 测试

```bash
mvn clean test
```

当前 31 个测试全部通过：

- `DocumentPipelineIntegrationTest`（5）：local 全链路、幂等触发、并发触发只创建一个任务、恶意文件失败后重放、归档/通知后重试续跑且不重复调用 ERP 或发信；
- `DocumentApiIntegrationTest`（8）：参数校验、202 + Location、`Idempotency-Key` 重放、超长 key、404/405/415、状态轮询、分页筛选、404/409、调度回调重放、任务注册；
- `JpaQueryIntegrationTest`（4）：`@QueryField` 自动过滤、日期区间、分页排序、`or` 分组、LIKE 转义与大小写不敏感、`listAll`；
- `BtpBindingsTest`（4）/ `BtpBindingsBeanTest`（1）/ `CredentialUtilsTest`（4）：绑定选择、cloud bean 创建、OAuth 端点归一化；
- `CredentialStoreCryptoTest`（2）：client assertion 签名与 JWE 解密；
- `ExtractionValuesTest`（3）：Document AI / AI Core 字段映射、金额与日期解析。

---

## 6. 云端部署

### 6.1 准备

1. 在子账号中具备各服务 entitlement（服务套餐可能因区域/合同而异，按实际可用的 plan 调整 `mta.yaml`）；
2. 修改 `xs-security.json` 的 `xsappname`（同一 provider 子账号下需全局唯一）与 `mta.yaml` 的 `ID`；
3. 准备 Destination：
   - `CUSTOMER_API`：指向客户 API（含认证方式，如 Basic/OAuth2/ClientCertificate/NoAuthentication）；
   - `SAP_ERP_ARCHIVE`：指向 ERP 归档目标；On-Premise 场景配置 Cloud Connector 后由 SDK 自动走 Connectivity。
   Destination 只放目标地址与认证配置，不要把应用凭据存进 destination。
4. 在 Credential Store 中创建名为 `graph-api` 的凭据：

```json
{
  "tenantId": "<entra-tenant-id>",
  "clientId": "<app-registration-client-id>",
  "clientSecret": "<client-secret>",
  "sender": "no-reply@example.com"
}
```

> 以上为占位符，不是任何真实密钥。若使用 `password` 类型凭据（`username` / `password`），通知器同样兼容。生产环境建议最小化 Graph `Mail.Send` 应用权限（仅授权给发件邮箱）并定期轮换密钥。
>
> Credential Store 绑定提供 `username` + `private_key` + `oauth_token_url` 时使用 JWT client assertion 认证，并用 `encryption.client_private_key` 解密 JWE 响应；服务要求 `sapcp-credstore-namespace` 头时设置 `BTP_CREDSTORE_NAMESPACE`。
5. 可选 AI Core 兜底：绑定已有的 `aicore` 实例并设置 `BTP_AI_CORE_DEPLOYMENT_ID`。MTA 不会创建该实例。

### 6.2 部署方式

**方式 A：MTA（推荐）**

```bash
mbt build
cf deploy mta_archives/spring-btp-scaffold_1.0.0.mtar
```

`mta.yaml` 会创建各服务实例并绑定到 `spring-btp-scaffold` 应用（`SPRING_PROFILES_ACTIVE=cloud`）。如子账号已有服务实例，可改为引用 existing service 或使用 `manifest.yml`。

**方式 B：`cf push`**

```bash
mvn clean package
cf push    # 读取 manifest.yml，服务实例需先创建
```

**常见环境变量补充**：`BTP_CALLBACK_BASE_URL`（通常不需要，自动取应用 URL）、`BTP_GRAPH_SENDER`、`BTP_AI_CORE_DEPLOYMENT_ID`、`BTP_DOCUMENT_AI_SCHEMA_ID`、`BTP_CORS_ALLOWED_ORIGINS`、`BTP_CREDSTORE_NAMESPACE`、多实例时的 `BTP_*_INSTANCE`。

### 6.3 权限模型（`xs-security.json`）

| Scope | 说明 | Role Template / Collection |
|---|---|---|
| `$XSAPPNAME.DocumentRead` | 查询任务状态、分页查看解析文档 | `DocumentViewer` / **Document Viewer** |
| `$XSAPPNAME.DocumentWrite` | 触发任务、重试失败任务、调用调度回调 | `DocumentOperator` / **Document Operator**（含 Read） |
| `$XSAPPNAME.DocumentAdmin` | 注册定时任务、访问 Actuator 与 OpenAPI 文档 | `DocumentAdmin` / **Document Administrator** |
| `$XSAPPNAME.JobScheduler` | Job Scheduler 回调所需技术 scope | `JobScheduler` |

将对应 Role Collection 分配给业务用户。Job Scheduler 调用 `/api/job-scheduler/trigger` 时，需要为 action 配置 OAuth 2.0 认证，并使所用 XSUAA client 具备 `JobScheduler` scope。请按实际的 approuter/前端路由调整 XSUAA `redirect-uris`（默认使用单个 `https://*.hana.ondemand.com` 通配符）。

---

## 7. 安全设计

- **无硬编码密钥**：`application*.yml` 不含任何服务密钥；BTP 凭据只来自 `VCAP_SERVICES` 绑定或 Credential Store；`graph-api` 凭据内容不进日志。
- **无状态 JWT 资源服务器**：cloud 下禁用 Session、表单登录、HTTP Basic 和 CSRF；`CloudSecurityConfig` 将 XSUAA scope（`app!t123.DocumentRead`）映射为 authority（`DocumentRead`），同时兼容 IAS `groups`。
- **方法级鉴权**：控制器使用 `@PreAuthorize`；仅 `health`/`info` 公开，其余 Actuator 端点与 Swagger/OpenAPI 仅 `DocumentAdmin` 可访问；Job Scheduler 回调要求 `JobScheduler`/`DocumentWrite`/`DocumentAdmin` 之一。
- **CORS 白名单**：由 `btp.cors.allowed-origins` 控制，生产经环境变量覆盖。
- **错误信息不泄漏**：`GlobalExceptionHandler` 使用 RFC 7807 `ProblemDetail`，响应只包含稳定 `code`；400/401/403/404/405/415 显式映射，500 不返回堆栈或内部细节；`server.error.include-message/stacktrace: never`。
- **Fail-closed 扫描**：Malware Scanning 返回体中缺少 `malwareDetected` 时按集成失败处理，绝不默认放行。
- **输入防护**：`sourceDocumentId` / `fileName` 在对象 key 中做字符白名单与 `..` 归一化；请求头中的文件名/ID 去除 CR/LF；Document ID 路径参数 URL 编码；排序字段经正则白名单与实体路径解析校验。
- **Profile 保护**：检测到 `VCAP_APPLICATION` 时 `local` profile 拒绝启动，避免 `SPRING_PROFILES_ACTIVE` 拼写错误导致云上静默启用开放的本地鉴权和内存 stub。

---

## 8. 生产经验（来自真实事故的硬约束）

### 8.1 ID 生成方式会拖垮批量 insert

- 现象：批量写入大表时每条 `INSERT` 都明显变慢，`hibernate.jdbc.batch_size` 配了也不生效。
- 根因：实体使用 `GenerationType.IDENTITY`（数据库自增列）。Hibernate 必须逐行插入后立刻回查生成的主键，这会直接**禁用 JDBC batch**，并且每行都多一次数据库往返。
- 做法：改为池化序列 `@GeneratedValue(strategy = GenerationType.SEQUENCE)` + `@SequenceGenerator(allocationSize = 100)`（`DOCUMENT_JOB_SEQ` / `DOCUMENT_RECORD_SEQ`）。Hibernate 一次从序列取 100 个 ID 在内存中分配，插入可以真正批量提交；配合 `hibernate.jdbc.batch_size: 50`、`order_inserts: true`、`order_updates: true`。
- 其他可选方案：应用侧 Snowflake 等分布式 ID（完全去掉取号往返，但需要自己处理机器号、时钟回拨与索引局部性）；无论哪种，都应避免“逐行取主键”的 IDENTITY 方案。
- 落地提醒：生产使用 Flyway/HDI 时记得把序列的 `INCREMENT BY 100` 一并纳入迁移脚本。

### 8.2 网络抖动导致同一个 POST 被处理两次

- 事故：网关或 HTTP 客户端在超时后重发同一个 `POST`，服务端两次都完整执行了业务处理，造成重复数据。
- 根因：“先查有没有，再插入”在并发/重放窗口内不是原子的——两个请求都可能查到“不存在”，内存锁也无法跨多个 Cloud Foundry 实例。
- 修复（脚手架已实现）：
  1. **业务自然键唯一约束**：`DOCUMENT_JOB.SOURCE_DOCUMENT_ID` 唯一，重复触发直接返回已有任务；`DOCUMENT_RECORD.SOURCE_DOCUMENT_ID` 也保持唯一。
  2. **数据库幂等键**：`POST /api/jobs`、`POST /api/job-scheduler/trigger` 支持 `Idempotency-Key` 请求头（≤128 字符）；`IDEMPOTENCY_RECORD` 以 key 为主键，资源创建与 key 抢占在同一事务提交。
  3. **条件 UPDATE 做状态机**：重试用 `UPDATE ... SET status='PENDING' WHERE id=? AND status='FAILED'`，影响行数为 0 说明已被别的请求抢占。
  4. **唯一性交给数据库**：应用层只做快速查询与友好返回，多实例同样成立。
  5. **异步任务必须在事务提交后派发**：触发时的“插入任务 + 可选幂等键抢占”用 `TransactionTemplate` 包成一个原子事务，提交后才调用 `processAsync`。
  6. **重试从最后落库的阶段续跑**：已存储的内容从 Object Store 读回，已有解析记录跳过解析，已有归档 URL 跳过 ERP 归档，已通知的任务跳过发信。这样重试不会重复执行非幂等副作用（ERP 归档、邮件）。
- 幂等记录按 `btp.idempotency.*` 定时清理；重放请求会打日志。

---

## 9. 工程化实践与踩过的坑

1. **异步任务与事务不要混用**
   - 流水线**不会**在一个长 `@Transactional` 中远程调用客户 API、扫描、解析、归档。每一步先用短事务落库状态，再做远程调用。
   - 触发/重试先提交任务（及可选幂等键抢占），再投递 `processAsync`，避免“异步线程先启动、读不到新任务”的竞态。

2. **有界线程池与优雅停机**
   - `documentTaskExecutor` 使用有界队列 + `CallerRunsPolicy`：队列满时由提交线程执行形成背压，而不是静默丢弃任务。
   - 开启 `spring.lifecycle.timeout-per-shutdown-phase: 30s` 与 `waitForTasksToCompleteOnShutdown`，避免 Cloud Foundry 滚动重启时任务被硬中断。

3. **幂等与重试**
   - 触发以 `sourceDocumentId` 为自然幂等键；`Idempotency-Key` 提供请求级幂等。
   - 对象 key 由 `sourceDocumentId + fileName` 确定性生成，重复执行覆盖同一对象。
   - `DOCUMENT_RECORD` 以 `SOURCE_DOCUMENT_ID` 唯一约束 upsert。
   - 只有 `FAILED` 任务允许重试；`PENDING` 时重复调用视为重放；其余状态返回 409。
   - 重试从已落库的阶段续跑（Object Store、记录、归档 URL、通知标记）。

4. **正确使用 Destination Service**
   - `DestinationAccessor.getDestination(name).asHttp()` 自动解析目标 URL、认证头、证书，并在目标为 On-Premise 时通过 Connectivity / Cloud Connector 转发。
   - 不要从 destination 属性里读凭据，也不要手动调 Destination REST API；应用凭据放 Credential Store。

5. **统一处理多服务绑定与 token**
   - `BtpBindings` 按实例名优先、label 回退；支持 `objectstore`、`malware-scanning`/`malware-scanner`、`sap-document-information-extraction`、`credstore`、`jobscheduler`、`aicore`、`hana` 等绑定结构。
   - `OAuthTokenClient` 按 `tokenUrl + clientId + scope`（或 client assertion）缓存 token，并提前 60 秒刷新；同时支持 Basic secret 和 JWT client assertion。
   - `CredentialUtils` 兼容嵌套 `uaa` 凭据和扁平凭据字段，包括 `oauth_token_url`。

6. **解析提供方差异隔离在适配器内**
   - `DocumentParser` 屏蔽 Document AI 与 AI Core 的协议差异；`CloudDocumentParser` 只在配置了 AI Core deployment 时启用 LLM 兜底。
   - `ExtractionValues` 把 Document AI 的 `headerFields` 数组、AI Core 的 JSON 对象统一映射为 `ExtractionResult`，金额兼容 `1.234,50` / `1,234.56`，日期兼容 ISO 与欧洲格式。
   - 原始解析结果以 CLOB 落库（`RAW_JSON`）便于审计；返回给前端的 `DocumentRecordView` 不暴露大字段。

7. **JpaQuery 的实用细节**
   - 泛型 `SFunction` + `LambdaUtils` 解析 getter 字段名，避免魔法字符串；
   - LIKE 输入中的 `%`、`_`、`\` 会被转义，并统一小写比较；
   - 分页排序字段经白名单匹配，未知字段忽略而不是抛 500；count 查询不追加 order by；页大小上限 500。
   - `@QueryField` 让列表查询 DTO 自动生成过滤条件。

8. **HANA / HikariCP**
   - 从 `hana` 绑定读取 `url/user/password`（及可选 `schema`）创建 `HikariDataSource`，使用 JDBC4 `isValid()`，并开启泄漏检测。
   - HANA Cloud 默认列存，使用 `HANAColumnStoreDialect`。
   - 脚手架演示用 `ddl-auto: update`，生产建议改为 HDI / 用户 Schema 或 Flyway/Liquibase 管理 DDL。

9. **Object Store（S3 兼容）**
   - AWS SDK v2 + `forcePathStyle(true)`，兼容 BTP Object Store 绑定中的 `uri`/`host`/`bucket`/`access_key_id`/`secret_access_key`。
   - `NoSuchKeyException`/HTTP 404 统一按不存在处理。

10. **本地与云上一致性**
    - 所有外部集成都抽象为接口；local profile 通过 `LocalIntegrationConfiguration` 注入内存实现，测试不依赖网络。
    - 业务代码不知道当前是本地还是云上；云适配器全部 `@Profile("!local")`，本地适配器全部 `@Profile("local")`。

11. **有界 HTTP 调用**
    - 统一 `RestClient` Bean 应用 `btp.http.connect-timeout` / `read-timeout`，避免下游挂起长期占用异步 worker。

12. **Credential Store 加解密**
    - 证书绑定使用 RS256 JWT client assertion；凭据载荷用绑定私钥解密（JWE，RSA-OAEP-256/A256GCM）。
    - 适配器同时兼容测试或旧绑定的明文 JSON 响应。

13. **构造器注入**
    - 所有适配器和服务使用 Lombok `@RequiredArgsConstructor` + `final` 字段；不使用字段注入，也不为简单依赖手写构造函数。

---

## 10. 可继续扩展的方向

- 前端 + Approuter：接入 HTML5 应用仓库与 XSUAA 登录页，Approuter 负责静态资源与 `/api` 转发；
- 生产级 DDL：接入 Flyway/Liquibase 或 HANA HDI 容器，关闭 `ddl-auto`；
- 可观测性：接入 correlation ID/MDC、OpenTelemetry 或 BTP Alert Notification；
- 弹性处理：任务重试退避、死信状态、失败告警；对大文件考虑分片/流式处理；
- 消息解耦：用 Event Mesh / RabbitMQ 替换或补充 HTTP 异步触发；
- 多环境：结合 Destination 名称与绑定实例名环境变量，把 dev/qa/prod 配置彻底隔离到 BTP 服务实例层。
