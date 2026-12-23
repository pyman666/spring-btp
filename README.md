# spring-btp-scaffold

A production-oriented **Spring Boot 3.5 / Java 21** scaffold for **SAP Business Technology Platform (BTP)**. It wires the common BTP services into one realistic, business-neutral document processing pipeline so new projects can start from a working baseline instead of copy-pasting integrations.

**中文文档（架构、服务矩阵、部署与踩坑经验）：[README.zh-CN.md](README.zh-CN.md)**

## What is inside

- **Pipeline**: Job Scheduler callback → Destination Service → Customer API (PDF download) → Malware Scanning → Object Store → Document AI (optional AI Core LLM fallback) → HANA → ERP archiving through Destination/Connectivity → Credential Store → Microsoft Graph mail → frontend REST API secured by XSUAA.
- **Profiles**: `local` (default; H2 + in-memory stub adapters, no BTP account required) and `cloud` (`SPRING_PROFILES_ACTIVE=cloud`; real service bindings from `VCAP_SERVICES`).
- **Engineering baseline**: RFC 7807 error responses, Bean Validation, bounded async executor with graceful shutdown, idempotent triggers backed by unique constraints and `Idempotency-Key` (`IDEMPOTENCY_RECORD`), pooled-sequence IDs for batch inserts, persisted per-stage job status, deterministic object keys, cached OAuth tokens, fail-closed malware response handling, springdoc OpenAPI, Actuator health probes.
- **No secrets, no business specifics**: service credentials come exclusively from BTP bindings or Credential Store.

## Quick start

```bash
# Java 21, no BTP setup needed (local profile is the default)
mvn spring-boot:run

# Trigger a document job (reuse the same Idempotency-Key when retrying a request)
curl -X POST http://localhost:8080/api/jobs \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-request-0001" \
  -d '{"sourceDocumentId":"INV-1001","fileName":"invoice.pdf","notifyEmail":"ops@example.com"}'

curl http://localhost:8080/api/jobs/{id}
curl "http://localhost:8080/api/documents?documentNumber=INVOICE"
```

Swagger UI: <http://localhost:8080/swagger-ui.html> · H2 console: <http://localhost:8080/h2-console> (JDBC URL `jdbc:h2:mem:btp_scaffold`, user `sa`).

```bash
mvn test      # unit + integration tests (local profile)
mvn package   # executable boot jar
```

## Cloud deployment in one minute

```bash
mvn package
# Create service instances named as in manifest.yml (adjust plans to your entitlements)
cf push                      # reads manifest.yml, sets SPRING_PROFILES_ACTIVE=cloud
# or build with MTA tooling
mbt build && cf deploy mta_archives/spring-btp-scaffold_1.0.0.mtar
```

Before a real deployment, rename `xsappname` in `xs-security.json` / MTA `ID` and review the service plans, role assignments and XSUAA redirect URIs. See the [Chinese README](README.zh-CN.md) for the full service matrix, security model, configuration reference and production lessons learned.
