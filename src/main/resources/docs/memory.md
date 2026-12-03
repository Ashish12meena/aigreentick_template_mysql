# Template Service — Project Memory

Running log of decisions, changes, fixes and open issues, written so a
developer or an AI assistant picking up this service knows what has already
been done and why. Newest entries first.

**How to maintain:** add an entry for every change that alters behaviour, a
contract, configuration, schema or a rule. Record *what* and *why* in a few
lines, and move items between "Known issues" and the log when they are fixed.
Keep `architecture.md`, `rules.md` and `prd.md` consistent in the same change.

---

## Standing decisions (read first)

| Decision | Detail |
|---|---|
| API JSON is camelCase | No global `property-naming-strategy`. Meta snake_case is handled only at the edge (`JsonHelper.serializeWithSnakeCase`, `FacebookJsonMapper`, `@JsonProperty`). Older comments claiming a snake_case contract were wrong and have been removed. |
| Time is `Instant`, stored in UTC | `DATETIME(6)` UTC; see `rules.md` §6. No `LocalDateTime` anywhere. |
| Entities are the schema source of truth | Hibernate `ddl-auto` manages tables; no Flyway/Liquibase. `db/migration/V1__initial_schema.sql` is a hand-kept reference only. |
| YAML defaults stay as they are | Hardcoded `${ENV:default}` fallbacks in `application.yaml` / `application-dev.yaml` are intentionally kept. |
| No broker (except audit Kafka), no cache, no Spring Security | Integration is synchronous HTTP only; Kafka carries audit events and nothing else (rules.md §14). `/internal/**` guarded by `InternalApiAuthFilter`. |
| Audit Producer Guide is binding | Events via `TemplateAuditEvents` only, published after commit by `AuditEventPublisher`; trace id is backend-only (`traceparent`), `X-Request-Id` stays the only client-facing tracking header. |
| Company API Standard | Headers, wrapper `{success, status, code, message, data, errors, meta}`, status codes, pagination and error format follow the API Standard (adopted 2026-09-24). See rules.md §7. |
| Messaging read contract | `GET /api/v1/templates/{templateId}` and its `/internal` twin are read by the Messaging Service; path and `TemplateDetailResponseDto` must not change without that team. |
| Docs location | `src/main/resources/docs/` — `prd.md`, `architecture.md`, `rules.md`, `memory.md`. |

---

## Change log

### 2026-12-03 — Template sync can no longer get stuck (heap audit F1–F3, F5)
- Audit: `heap-memory-audit-2026-12-03.md`. Was K18 and K19.
- **Sync jobs run on their own pool**, `templateSyncExecutor` (`media-sync.sync-pool-size` 4,
  `sync-queue-capacity` 50). `mediaSyncExecutor` now runs only the downloads. Before, a sync and
  its downloads shared one pool and the sync blocked on them: 15 syncs at once filled the pool
  with syncs waiting for downloads queued behind themselves, and it stayed stuck until restart.
- **Duplicate syncs join the running one.** A second `POST /sync` for the same project and WABA
  while one is queued or running gets the same 202 and starts nothing. The guard is per JVM.
- **Full sync pool → 503 `TEMPLATE_SYNC_BUSY`** (new `ErrorCode`), instead of `CallerRunsPolicy`
  running a minutes-long sync on the request thread.
- **Every media download is bounded:** `media-sync.download-connect-timeout` 10 s,
  `download-read-timeout` 30 s, `download-timeout` 2 min in total, `download-max-bytes` 100 MB.
  It was `URL.openStream()` with no timeout, so a stalled CDN socket held two threads forever.
  A download that fails or exceeds a limit is skipped like any failed download (the template
  keeps its Facebook URL).
- **No temp file is left behind** when a download fails or a header upload's `transferTo` fails.
- `FacebookMediaDownloadService` gets its limits as the application record `MediaDownloadLimits`
  (built in `MediaSyncThreadPoolConfig`), so no new layering exception (K13).
- Tests: `FacebookMediaDownloadServiceTest` (local HTTP server: stalled, trickling, oversized
  and failed responses), `SyncTemplateConcurrencyTest` (duplicate guard, release after failure,
  503 when full, syncs waiting on downloads always finish).

### 2026-09-27 — Hard-coded values centralized (no behaviour change)
- New constant classes in `common/constant`: `AuditConstants` (module, entity
  types, field / metadata names, audit-only error codes and messages, text
  cap), `MetaGraph` (Graph API paths, query params, headers, response
  fields), `ResponseFields` (wrapper JSON names; `ApiEnvelope` property order
  uses them), `ScheduledJobs` (job names). `TemplateConstants` gained
  `ErrorMessages` (all `GlobalExceptionHandler` / `ApiErrorController` texts)
  and `RejectionReasons` (texts stored in `rejectionReason`). All texts are
  byte-for-byte the previous literals.
- New helper `common/util/helper/ExceptionCauses.hasTimeout`, now the single
  timeout check for both the HTTP error mapping and audit errors (the audit
  copy was looser; both now use the handler's rule).
- Contract: `EventEnvironments` holds the allowed environment values;
  `AuditEventValidator` and `AuditProperties` both use it (the property
  regex is gone).
- Config instead of code: `waba-service.max-in-memory-size-bytes`
  (was `1024 * 1024` in `WebClientConfig`), `audit.publisher.thread-name-prefix`.
  `AuditProperties` defaults reference `InternalHeaders.THIS_SERVICE` and
  `EventTopics.DEFAULT_AUDIT_TOPIC`.
- **Fix:** an idempotent replay now reports the replaying request's
  `meta.traceId` (it kept the original request's trace id).
- Removed the unused `ComponentFormat` import in `WhatsappTemplateMapper`.
- rules.md §15 (constants and configuration) and §7.20 updated.

### 2026-09-27 — Root package renamed `com.aigreentick` → `com.apargo`
- Source tree is now `com/apargo/` with two roots: `com.apargo.services.template`
  (this service, was `com.aigreentick.services.template`) and
  `com.apargo.platform.contract` (audit event contract).
- Every `package` / `import`, Javadoc reference, the logger-level keys in
  `application*.yaml` (`logging.level.com.apargo.services.template`) and the
  docs were updated. No behaviour, API, JSON, database or Kafka change.
- **pom.xml (not in the archive):** set `groupId` to `com.apargo.services`
  (was `com.aigreentick.services`) and, if declared, the main class to
  `com.apargo.services.template.TemplateApplication`.
- Component scanning is rooted at `TemplateApplication`, so it still covers
  every bean, entity and repository; the contract holds no Spring beans.

### 2026-09-27 — Audit events and backend trace id (Audit Producer Guide)
Why: the platform audit service needs one event per business action from
every producer, correlated by a backend-generated trace id.
- **Contract:** lives in this codebase under `com.apargo.platform.contract`
  (`src/main/java/com/apargo/platform/contract`, outside the service's
  own `com.apargo.services.template` tree; same package name as the
  Producer Guide, so a future shared module replaces it without import changes): `audit/` (`AuditEventDto` +
  builder, actor/entity/change/error DTOs, enums, `AuditEventValidator`),
  `access/` (`AccessEventDto` — a proposal, unused here), `event/`
  (`EventCategory`, `EventSchemaVersion`, `EventTopics`, `EventIds` = UUIDv7),
  `identity/` (`ActorType`). Plain Java + Jackson annotations, no Spring. The
  guide's `InternalHeaders.TRACEPARENT` and `LogFields.TRACE_ID` are this
  service's `InternalHeaders.TRACEPARENT` and `LogKeys.TRACE_ID`.
- **Trace id:** `TraceContextFilter` (after `RequestIdFilter`) puts a 32-hex
  `traceId` in the MDC: new for every public request (client `traceparent`
  ignored), continued from a valid `traceparent` on `/internal/**`. Kept as a
  request attribute for the `/error` dispatch. New in `meta.traceId` of every
  response (additive; not a header). Outbound waba/storage calls send
  `traceparent` (fresh parent id); Meta never gets it. `ScheduledJobContext`
  gives each scheduled run a new trace id and `jobName` (reconciler:
  `template-reconciler`, purge: `idempotency-purge`). `MdcTaskDecorator` now
  also sets `worker=true`. `RequestIdFilter` records `X-Internal-Caller` in the
  MDC on `/internal/**` only. Log pattern gained `trace=`.
- **Events:** `TemplateAuditEvents` (application) builds and raises; context
  from the new port `AuditContextProvider` (`MdcAuditContextProvider`);
  `AuditEventPublisher` (infrastructure, the only `KafkaTemplate` user) sends
  after commit on `auditPublisherExecutor`. Catalogue and mapping:
  architecture.md §13. `TemplateAuditEventType` reshaped (was unused):
  `TEMPLATE_SYNC_STARTED/COMPLETED/FAILED` → `TEMPLATE_SYNCED` with status;
  added `TEMPLATE_STATUS_CHANGED`, `SYSTEM_TEMPLATE_CREATED/UPDATED`.
- **Behaviour changes beyond the events:**
  - `DELETE /api/v1/templates/{id}` now always reads the row first (to name
    it in the event); a missing row is still 404 `TEMPLATE_NOT_FOUND`.
  - `DeleteTemplateUseCase.deleteAllByProject` takes `organizationId` too
    (recorded on the event, not a filter).
  - `MetaTemplateSubmissionService.submitToMeta` takes the pre-submit
    snapshot (old values for the event).
  - Sync's Meta fetch failure is `ExternalServiceException` (was
    `IllegalStateException`); background only, still just logged.
  - Deleting on Meta with a null access token no longer relies on a caught NPE.
- **Config:** `audit.*` (`AuditProperties`: `enabled`, `source-service`,
  `environment`, `topics.audit`, `publisher.*`) and `spring.kafka.*`
  (acks all, idempotence, `delivery.timeout.ms` 120000, `max.block.ms` 10000).
  Env: `KAFKA_BOOTSTRAP_SERVERS` (required in prod), `AUDIT_ENVIRONMENT`
  (`development` default, `production` default in prod — **set `staging` on
  staging**), `AUDIT_ENABLED` (not honoured in prod), `AUDIT_TOPIC`.
- **Build (pom.xml, not in the archive):** add
  `org.springframework.kafka:spring-kafka` (version from the Boot BOM). The
  contract needs nothing extra (Jackson comes with Spring Boot).
- **Rules:** §1.9 now allows Kafka for audit only; §7.9 clarifies
  `traceparent` is backend-only; new §14. prd.md FR-13.
- **Tests:** `TemplateAuditEventsTest`, `MdcAuditContextProviderTest`,
  `TraceParentTest`, `TraceContextFilterTest` (plain JUnit, no context).
- **Not compiled in the authoring environment** (no `pom.xml`, no Maven
  access). Syntax-checked only; build and run the tests locally.

### 2026-09-26 — Template Library (system templates)
Why: give users predefined, easy-to-approve templates (Marketing / Utility /
Authentication) to start from, independent of any organization or project.
- **Design (agreed):** one table `system_templates`; the whole template is one
  JSON `payload` in the **create-request shape** `{template, variables}`
  (camelCase). Only `name`, `language`, `category` (copied from the payload),
  `description`, `is_active` and timestamps are columns. No component tables,
  no tenant columns, no provenance on `whatsapp_templates`.
- **No "use" endpoint:** `GET /api/v1/template-library/{id}` returns
  `template` + `variables` in the create-request shape; the frontend pre-fills
  its form and calls the existing `POST /api/v1/templates`. Create flow,
  validation, duplicate check and Meta submission are unchanged.
- **API:** public read-only `GET /api/v1/template-library` (list, filters
  `category`, `language`, `search`) and `GET /api/v1/template-library/{systemTemplateId}`;
  maintenance under `/internal/v1/template-library` (`POST` @Idempotent,
  `PUT` full replace incl. `active`). Writes are internal because the public
  API has no roles and trusts gateway headers.
- **Code:** entity `SystemTemplate`; `SystemTemplateQueryRepository` /
  `SystemTemplateCommandRepository`; library methods on `TemplateQueryService`
  / `TemplateCommandService` (rules.md §3.3); ports `GetSystemTemplateUseCase`,
  `CreateSystemTemplateUseCase`, `UpdateSystemTemplateUseCase`;
  `SystemTemplateMapper` (application), `SystemTemplateApiMapper` (api);
  `SystemTemplatePayload` (stored document); `JsonHelper.deserialize` added
  (DEFAULT_MAPPER now ignores unknown properties on read).
  `TemplateQueryServiceImpl` sort building moved to a shared `stableSort` helper
  (same behaviour for the template list).
- **Errors:** `SYSTEM_TEMPLATE_NOT_FOUND` (404; also for inactive entries on
  public reads), `SYSTEM_TEMPLATE_ALREADY_EXISTS` (409).
- **Schema:** `db/migration/2026_09_26_template_library.sql` — **run by hand in
  prod** (`ddl-auto: validate`); also added to `template.sql` and
  `template_reset.sql`.
- Library entries are validated with `TemplateValidationService` on create and
  update, so a broken entry fails for the maintainer, not for every user.
- Media headers: a library template cannot carry a usable Meta handle (handles
  are app-specific); the user uploads their own via `/api/v1/templates/media`.
- **`sample_media_url`** (same day): preview image/video/document URL for the
  library UI, stored on our storage. A Meta handle cannot be displayed and is
  app-specific, so it is unsuitable for preview. Kept as a column, not in
  `payload`, so the payload stays exactly the create-request shape and nothing
  preview-only can reach Meta. One preview per entry (carousel shows one card).
- **Not compiled in the authoring environment** (no `pom.xml` in the archive and
  no Maven access); verify with a local build.

### 2026-09-24 — Aligned with storage-service's API Standard migration
Both services now speak the same standard; these changes make template ↔
storage work in every environment, not just dev.
- **Filter renamed** `RequestContextFilter` → `RequestIdFilter`. A `@Component`
  named `RequestContextFilter` gets the bean name `requestContextFilter`, which
  Spring Boot already registers (`WebMvcAutoConfiguration`), so the context
  would fail to start. Same name as storage-service's filter now.
- **Storage auth header:** storage now authenticates `X-Internal-Api-Key` (it
  read only `X-Api-Key` before, so template's calls worked only with storage
  auth disabled). Ops: storage's `TEMPLATE_SERVICE_API_KEY` must equal this
  service's `INTERNAL_API_KEY`.
- **Batch upload sends `X-Idempotency-Key`** (fresh UUID per call):
  storage requires it on uploads and accepts no other name. storage's
  `data.results[]` shape and per-file codes are unchanged; the batch is now
  HTTP 200 (was 207).
- **Strictly standard, no legacy:** `StorageApiResponse` reads only the
  standard wrapper, and storage accepts only standard header names
  (`X-Internal-Api-Key`, `X-Idempotency-Key`, `X-Request-Id`).
- **New `ErrorCode.IDEMPOTENCY_KEY_REQUIRED`** (400) for a missing/malformed
  `X-Idempotency-Key`, the same code storage returns (was `BAD_REQUEST`).
- **Deploy both services together.** Neither side accepts the other's
  pre-standard shape or headers; a mismatched pair loses media re-hosting during
  sync (templates keep working but get no re-hosted `mediaUrl`).

### 2026-09-24 — API Standard adopted (headers, wrapper, status codes, pagination, errors)
Why: align this service with the company API Standard while the platform is
still in development. **No use-case, domain-rule or Meta logic changed**; the
work is at the HTTP edge (controllers, exception handling, filters, client
filters). Contract changes for consumers:

- **Wrapper:** `ResponseMessage` and `ErrorResponse` removed; every JSON
  response is `ApiEnvelope {success, status, code, message, data, errors,
  meta{requestId, timestamp, path?}}`. `status` is now the numeric HTTP status
  (was the string `"SUCCESS"`/`"ERROR"`); `errorCode`→`code`, `fieldErrors`→
  `errors` (`{field, code, message}`, no `rejectedValue`), `traceId`→
  `meta.requestId`. `domain.enums.ResponseStatus` removed.
  **Messaging Service must read `success`/HTTP status instead of `status == "SUCCESS"`.**
- **Status codes:** create → 201 + `Location` (idempotent replay → 200);
  single delete → 204 no body; bulk delete → 200 `{deletedCount}` (was
  `DeleteResponseDto` with `projectId`/`templateId`); sync → 202
  `{jobId, statusUrl}` (was `-1` counts); `InvalidTemplateStateException` 422 → 409.
- **Meta rejection** on create/submit: was 200 + `status: "ERROR"`; now a
  normal 2xx (`success: true`) with `data.status = FAILED` and
  `data.errorMessage`; the message says Meta did not accept it.
- **Errors:** `ErrorCode` rewritten to the standard vocabulary plus
  `<RESOURCE>_<PROBLEM>` codes, each bound to its HTTP status;
  `BaseApplicationException` now carries an `ErrorCode` instead of an
  `HttpStatus`. Header problems → 400 `BAD_REQUEST`; invalid field values
  (body, query, path, Meta rules) → 422 `VALIDATION_FAILED` with standard field
  codes (Meta rules keep `META_*`). Upstream timeouts → 504 `TIMEOUT`.
  `/error` answered by `ApiErrorController` in the same wrapper.
- **Pagination:** `sortBy`/`sortDir` → `sort`/`order`; default size 10 → 20;
  `sort` whitelisted (closes K3); `id` tie-breaker for stable pages; response
  `data = {items, pagination}` instead of a serialized Spring `Page`.
- **Headers:** `X-Org-Id` now required on every endpoint (was missing on
  get/list/submit/delete and internal reads). `X-User-Id` accepted.
  `CorrelationIdFilter` → `RequestIdFilter`: validates incoming
  `X-Request-Id` (else generates a UUID), also runs on error dispatch. MDC key
  `traceId` → `requestId`, plus `userId`; log pattern `[req= org= project= user=]`.
  Outbound calls to waba/storage now pass on `X-Org-Id`, `X-Project-Id`,
  `X-User-Id` from the MDC (adapter-set values win). `MdcTaskDecorator` on the
  sync pool (closes the MDC half of K9). CORS exposes `Location`, `Retry-After`.
- **Idempotency:** new `X-Idempotency-Key` support (`@Idempotent` on create
  and submit), required by default (`idempotency.required`, env
  `IDEMPOTENCY_REQUIRED`). New table `api_idempotency_keys` (reference DDL
  added; **create it by hand in prod**, which runs `ddl-auto: validate`).
  Hourly purge (`SchedulingConfig`). Same key + different request → 409
  `IDEMPOTENCY_KEY_REUSED`; still running → 409 `IDEMPOTENCY_KEY_IN_PROGRESS`.
- **Storage wrapper:** `StorageApiResponse` reads storage-service's standard
  wrapper (`success`, numeric `status`, `code`); no pre-standard shape.
- **Removed:** `TemplateResponseMapper.toListItem/toPage` (unused, entity-based).
- **Tests:** `ApiStandardContractTest` (WebMvc slice pinning the contract) and
  `ApiEnvelopeTest` (partially addresses K14).

### 2026-09-23 — Reference schema aligned with entities
- `db/migration/V1__initial_schema.sql` checked column-by-column against the
  entities and fixed: added `whatsapp_templates.meta_status_raw VARCHAR(64)`;
  unique key `uk_project_template (project_id, name, language)` →
  `uk_waba_template (waba_id, name, language)`; `status` ENUM gained `'UNKNOWN'`;
  `whatsapp_template_variables.label_value` `VARCHAR(500)` → `VARCHAR(255)`.
- Seeds and `template_reset.sql` verified: UTC timestamps, all columns exist, all 11 tables dropped.
- Closes K10.

### 2026-09-23 — Media upload uses the Meta app id (`X-App-Id`)
- Why: Meta's Resumable Upload API opens sessions on `POST /{APP_ID}/uploads`,
  but the service was sending the WABA id there (the adapter parameter was
  misnamed `wabaAppId`).
- Decision: the client sends the app id in a new header `X-App-Id` on
  `POST /api/v1/templates/media`. `X-Waba-Id` stays: it selects the access
  token from waba-service. Chosen over config / waba-service storage because
  organisations may use different Meta apps and the frontend already knows
  its app id; a wrong value is rejected by Meta and grants nothing.
- Code: `ApiHeaders.APP_ID`; `TemplateController.uploadMedia` (required
  `@NotBlank` header); `WhatsappTemplateMediaUseCase.uploadMedia(..., wabaId, appId)`;
  `FacebookMediaUploadPort.initiateUploadSession(..., appId, ...)`; adapter
  parameter renamed `wabaAppId` → `appId`.
- Frontend must send `X-App-Id` on media upload (missing → 400 `MISSING_PARAMETER`).
- Closes K5.

### 2026-09-23 — Mask Meta access tokens in logs
- Added `common/util/helper/SecretMasker` (`mask`, `maskUri`): keeps first and
  last 4 characters, e.g. `EAAG*****x9Qz`; values shorter than 12 → `*****`.
- `FacebookTemplateAdapter`: the "Initiating upload session" and "Checking
  upload offset" INFO lines now log the URL with `access_token` masked.
- `getUploadOffset`: a `WebClientResponseException` is rebuilt without the
  request URL (its message otherwise embeds `?access_token=...`), so the token
  cannot reach the global handler's stack trace. Same exception type and
  status, so behaviour is unchanged.
- Closes K4.

### 2026-09-23 — Documentation rewrite and comment cleanup
- Rewrote docs from the actual code: new `prd.md`, `memory.md`;
  `ARCHITECTURE.md` replaced by `architecture.md`; `rules.md` rewritten.
  The previous docs claimed a snake_case API and other things the code no longer does.
- Code comments corrected (no behaviour change): removed snake_case-contract
  claims from `TemplateController` (Javadoc + `@Tag`), `OpenApiConfig`,
  `ResponseMessage`, `ErrorResponse`, `ApiPaths`, `WebClientConfig`,
  `WabaCredentialsResponse`, and the Jackson comment in `application.yaml`
  (values untouched; the commented-out `SNAKE_CASE` line removed).
  Fixed references to the non-existent `FacebookJacksonConfig` (→ `FacebookJsonMapper`)
  and to `RULES.md` / `docs/rules.md` paths. Corrected `application/dto/package-info`.
- Removed commented-out code from `WhatsappTemplateMediaUseCaseImpl`,
  `WhatsappTemplateMapper` (old `applyMediaUrls` / `applyCarouselCardMediaUrl`),
  `MetaTemplateSubmissionService`, `MediaSyncService`.
- Removed the "What changed" history list from `TemplateController` Javadoc;
  its content is preserved below under "Earlier refactor".

### 2026-09-23 — `Instant` / UTC everywhere
- Why: timestamps were `LocalDateTime` (server-local, zone-less) in six
  entities and `Instant` in four; responses were ambiguous across time zones.
- Entities: `WhatsappTemplate` (`createdAt`, `updatedAt`, `deletedAt`),
  `WhatsappTemplateCarouselCard`, `WhatsappTemplateCarouselButton`,
  `WhatsappTemplateExample`, `WhatsappTemplateMediaUpload` (`createdAt`,
  `completedAt`), `WhatsappTemplateVariable` → `Instant`.
  `WhatsappTemplateVariable` switched from `@CreationTimestamp` to `@PrePersist`
  for consistency. `WhatsappTemplate.onCreate()` reads the clock once so
  `createdAt == updatedAt` on insert.
- Results/DTOs: `TemplateSummaryResult`, `TemplateDetailResult`,
  `TemplateResult`, `TemplateResponseDto`, `TemplateDetailResponseDto` → `Instant`.
- Soft delete: JPQL bulk updates take `:deletedAt` (`Instant.now()` from
  `TemplateCommandServiceImpl`) instead of DB `CURRENT_TIMESTAMP`;
  `@SQLDelete` uses `UTC_TIMESTAMP(6)`.
- Config (`application.yaml`): `hibernate.jdbc.time_zone: UTC`,
  `hibernate.type.preferred_instant_jdbc_type: TIMESTAMP`, Hikari
  `connectionTimeZone: UTC` + `forceConnectionTimeZoneToSession: true`,
  `spring.jackson.serialization.write-dates-as-timestamps: false`.
- SQL: reference schema timestamp columns → `DATETIME(6)` without DB defaults;
  seeds use `UTC_TIMESTAMP(6)`.
- API impact: detail endpoints (incl. `/internal`, read by the Messaging
  Service) now emit `"...Z"` UTC instead of zone-less local time.
- Dev databases created before this change must be reset
  (`template_reset.sql` → restart → seeds); old rows were written in local time.

### 2026-09-23 — `createdAt` / `updatedAt` on template responses
- `TemplateResponseDto` gained `createdAt`, `updatedAt`, populated for
  `my-templates` (via `TemplateSummaryResult`) and for create, update-draft
  and submit (via `TemplateResult`, including Meta-error responses).
- Added `TemplateCommandService.flush()`; called in `UpdateDraftTemplateUseCaseImpl`
  and `MetaTemplateSubmissionService` after the final status write, because
  `@PreUpdate` otherwise runs only at commit and the response would carry the
  old `updatedAt`. Same SQL statements, issued earlier; no extra writes.

### Earlier refactor (date not recorded — reconstructed from code comments)
- Routes centralised in `ApiPaths` (class mapping previously lacked a leading slash);
  a contradictory `TemplateConstants.Paths` block removed.
- Hand-rolled `GET /api/v1/templates/health` (always `UP`) removed in favour of Actuator.
- Tenancy headers validated (`@Positive`, `@NotBlank`); page size capped at 100;
  unused `X-Org-Id` removed from the list endpoint.
- `/internal/v1/templates` added with `InternalApiAuthFilter`; outbound calls now
  send `X-Internal-Api-Key` centrally (previously no key was sent to waba-service).
- `WebClientConfig` pins explicit camelCase mappers per upstream (previously correct only by accident).
- `FacebookJsonMapper` introduced after Meta parsing through the context mapper
  silently dropped `header_handle`, so sync collected no media.
- Credential DTO field `appId` renamed to `phoneNumberId`.
- `TemplateStatus.UNKNOWN` added so an unrecognised Meta status does not roll back a create.
- Unimplemented `TemplateAuditPort` and its DTOs removed; 18 empty packages removed;
  a duplicate port package and shadowed legacy `@Service` classes removed.
- Stable `ErrorCode` added to `ErrorResponse`; `ResponseMessage` factory methods
  replace hand-built envelopes.
- Sync made asynchronous (202) and split into phases so no DB connection is held
  during HTTP calls.
- **2026-09-25 — create/submit reliability.**
  - waba-service credentials are read from the API Standard envelope
    (`WabaApiEnvelope`); previously the token was always `null`.
  - Entities use `@Getter @Setter @ToString(id only)` instead of `@Data`; the
    generated `hashCode` recursed Component ↔ Example into a `StackOverflowError`.
  - Create / submit-draft are no longer one transaction around the Meta call.
    The row commits as `SUBMITTED` first; Meta is called with no transaction;
    the outcome is written in its own short transaction. A crash after Meta
    accepts can no longer roll the row back.
  - Outcomes: Meta 4xx → `FAILED` (Meta's `error_user_msg` in `rejection_reason`,
    raw JSON in `meta_response`); timeout / 5xx / save error → stays `SUBMITTED`
    and `SubmittedTemplateReconciler` looks it up on Meta by name. The logic is
    in `application/service`; the timer is `infrastructure/scheduling/
    TemplateReconcileScheduler` (an inbound adapter, like a controller), so
    `application` gained no `infrastructure` import (K13).
  - All schedules and tuning values are configuration, not code:
    `template.reconcile.*`, `idempotency.purge-interval` / `purge-initial-delay`
    (was a hard-coded `fixedDelay = 3_600_000L`), and
    `facebook-service.template-page-size` (was `Optional.of(200)` in sync).
  - Unique key is now `uk_waba_template_live (waba_id, name, language, live_flag)`;
    `live_flag` is generated (1 = live, NULL = DRAFT / FAILED / deleted). A failed
    or deleted name can be reused; failed rows stay as history. Migration:
    `db/migration/2026_09_25_live_unique_key.sql`.
  - Sync adopts an unresolved `SUBMITTED` row instead of inserting a duplicate,
    and soft-deletes stale rows before inserting.

---

## Known issues (not fixed — confirm before changing behaviour)

| # | Issue | Where |
|---|---|---|
| K1 | `@Transactional` on `categorizeTemplates` / `persistChanges` has no effect (protected methods, self-invocation). Sync persistence is not atomic; each `saveAll`/soft-delete commits in `TemplateCommandServiceImpl`'s own transaction. **Accepted as-is (2026-09-23 decision): no change planned;** a later sync reconciles partial writes. | `SyncTemplateFromFacebookUseCaseImpl` |
| K2 | Meta rule validation runs only on create; update-draft and submit skip `TemplateValidationService`. | `UpdateDraftTemplateUseCaseImpl`, `SubmitDraftToMetaUseCaseImpl` |
| K6 | On a failed chunk upload the error uses `sessionResponse.getErrorMessage()` instead of the upload response's. | `WhatsappTemplateMediaUseCaseImpl` |
| K8 | `createdBy`, `qualityRating` are never set (quality stays `UNKNOWN`); `NEW_CREATED` is never assigned. (`metaStatusRaw` is now set when Meta accepts.) | `WhatsappTemplate` |
| K9 | Sync result is only logged; there is no job-status endpoint, so the 202 `statusUrl` points at the template list. (MDC is now propagated; the `jobId` is the request id and tags every sync log line.) | sync |
| K16 | API Standard says delete of an already-deleted resource is 204; here it is 404 `TEMPLATE_NOT_FOUND`, because the soft-delete use case throws when no row matches. Left as-is to avoid changing use-case behaviour; decide with the frontend. | `TemplateCommandServiceImpl.softDeleteById` |
| K17 | The list path is `/my-templates`; a standard REST collection read would be `GET /api/v1/templates`. Not required by the API Standard; left unchanged. | `ApiPaths.TEMPLATE_LIST` |
| K11 | The reference SQL sits in `db/migration/` and begins with `drop schema`; if Flyway is ever added it would run automatically. | same |
| K12 | `application-dev.yaml` datasource default points at `apargo_wa_messaging` (another service's schema). Kept as-is by decision. | `application-dev.yaml` |
| K13 | Layering exceptions (do not add more): `application` imports `api.request` DTOs (commands wrap `BaseTemplateRequestDto`; validators, `WhatsappTemplateMapper`, `TemplateSyncMapper` read request DTOs; `SyncTemplateRequest` lives in `api.request`); media use case and `FacebookMediaUploadPort` return `api.response.media` types; `application` imports `infrastructure` (`MediaSyncThreadPoolConfig.MEDIA_SYNC_EXECUTOR` / `TEMPLATE_SYNC_EXECUTOR`, `MediaServiceProperties`); `infrastructure` imports `api` (`ApiEnvelope` in `InternalApiAuthFilter`, media DTOs in `FacebookTemplateAdapter`). Template Library follows the same `application` → `api.request` exception: `SystemTemplatePayload`, `SaveSystemTemplateCommand` and `SystemTemplateDetailResult` reuse `BaseTemplateRequestDto` / `WhatsappTemplateVariablesRequestDto` so the stored and returned shape is exactly the create request. | various |
| K15 | `WhatsappTemplateVariablesRequestDto.labelValue` allows 500 chars (`@Size(max = 500)`) but the column is `length = 255`; a 256–500 char value passes validation and then fails at insert. | `WhatsappTemplateVariablesRequestDto`, `WhatsappTemplateVariable` |
| K14 | Only test is `contextLoads`; no unit or integration tests for use cases, validators or adapters. | `src/test` |

## Unused code (candidates for removal)

- `WhatsappTemplateMediaUpload` entity, `WhatsappTemplateMediaUploadRepository`,
  `WhatsappTemplateMediaServiceImpl`, table `whatsapp_template_media_uploads`
  (the save call in the media use case was removed earlier).
- `MediaUrlMappingRequestDto`, `MediaLocation` enum.

## Gotchas

- `CreateTemplateRequestDto.isDraft` serializes as JSON `"draft"` (Lombok boolean naming).
- `fail-on-unknown-properties: false` everywhere: wrong field names become `null`, not errors.
- `DELETE ...?deleteFromMeta=true` deletes on Meta by **name** (all languages).
- Sync never touches `DRAFT` templates; soft-deletes non-draft templates missing on Meta.
- `ddl-auto: update` does not change existing column types; reset dev DBs after type changes.
- `ddl-auto: update` adds `live_flag` and `uk_waba_template_live` but does **not**
  drop the old `uk_waba_template`; run `2026_09_25_live_unique_key.sql` on every
  existing database, or failed names stay blocked.
- `@Scheduled` values must be property placeholders
  (`fixedDelayString = "${...}"`), never literals; declare the same key on the
  matching `*Properties` class so it is validated and documented.
- `live_flag`'s SQL expression must list exactly `TemplateStatus.NOT_LIVE`
  (DRAFT, FAILED). Change both together, in the entity and in `template.sql`.
- No `pom.xml` was in the source archive received on 2026-09-23; the team's pom
  is Boot 3.5.6 / Java 21 / Spring Cloud 2025.0.0 / springdoc 2.8.13.
