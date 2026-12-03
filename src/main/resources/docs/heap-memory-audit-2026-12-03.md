# Template Service — memory and retention audit

**Date:** 2026-12-03. **Code:** `template` main at `3640411` (Spring Boot 3.5.6, Java 21).
> **Status (2026-12-03, same day):** F1, F2, F3 and F5 are fixed; see `memory.md`'s change log. F4 is now bounded by the sync pool (4 at once). F6–F10 are unchanged. The text below describes the code as audited.

**Method:** a code-level trace of all 254 main-source files (18k lines): where each object is created, who holds it, and when it becomes unreachable, on the success, failure and timeout paths. **No code was changed.** The service was not run (workspace rule), so every runtime figure below is either derived from the code and config or marked **needs profiling**. §10 says how to measure each one on the deployed JVM.

---

## 1. Executive summary

**There is no unbounded heap growth in this service.** There are no static registries, caches or listener lists that grow, every pool and queue has a bound, every ThreadLocal (the MDC) is cleared in a `finally`, and both upload paths stream files from disk rather than holding them in memory.

There is **one real retention defect**, and it is in background sync:

> **The template sync runs on `mediaSyncExecutor` and then submits its media downloads to the same pool and blocks on them. The downloads use `URL.openStream()` with no timeout.** A hung Meta CDN socket parks two pool threads forever (the download and the sync waiting for it). Fifteen syncs at once (one user clicking Sync repeatedly is enough; nothing de-duplicates them) fill the pool with syncs that wait for downloads queued behind themselves, and the pool deadlocks permanently. Either way, each stuck sync keeps its whole WABA's template list, its entities and its temp files for the life of the JVM, and Sync stops working until a restart.

This is the most likely explanation if the service's memory "steps up" and never returns after a sync, and it is the first thing to fix (F1–F3 below). Everything else is bounded, and a few items are worth tightening (§8).

If heap or RSS rises and plateaus without a sync involved, that is most likely expected JVM behaviour, not a leak: no `-Xmx` is set in the `Dockerfile` (default max heap = ¼ of RAM; G1 rarely gives memory back), plus Netty's pooled direct buffers and ~230 thread stacks outside the heap. §10 separates the two.

| # | Severity | Finding | Status |
|---|---|---|---|
| F1 | **High** | Sync and its downloads share one bounded pool; nested `join()` can deadlock it permanently | Confirmed in code; reproduce per §10.4 |
| F2 | **High** | Media download has no connect/read timeout: a hung socket holds 2 threads and a sync's data forever | Confirmed in code (unless `-Dsun.net.client.*` is set on the server) |
| F3 | **High** | No guard against concurrent syncs of the same WABA | Confirmed in code |
| F4 | Medium | A sync holds the WABA's full template list (Meta pages, parsed DTOs, entities) for its whole run, including the minutes-long media phase | Confirmed; size needs profiling |
| F5 | Medium | Temp files leak on disk when a download, or the header-upload copy, fails | Confirmed (disk, not heap) |
| F6 | Medium | Audit queue of 10,000 events fills during a Kafka outage (~20–40 MB, then rejects) | Bounded by design |
| F7 | Low–Medium | JSON request bodies with an idempotency key are buffered whole, with no size cap | Confirmed; per-request only |
| F8 | Low | Inverse `@OneToOne` on components is always loaded eagerly (one extra query and entity per component) | Confirmed; detail and sync paths only |
| F9 | Low | Seven static `ObjectMapper`s plus three codec mappers, each warming its own serializer caches | Expected startup cost |
| F10 | Low | `IN (:metaIds)` lists of varying length may fill Hibernate's query plan cache | Potential; needs profiling |

---

## 2. Service-wise memory analysis

| Area | Holds | Lifetime | Bound | Verdict |
|---|---|---|---|---|
| `mediaSyncExecutor` (`MediaSyncThreadPoolConfig:57`) | Sync jobs **and** their downloads | Per sync | 15 threads, queue 100, `CallerRunsPolicy` | **F1–F4** |
| `auditPublisherExecutor` (`AuditPublisherConfig:45`) | Audit DTO + its JSON per queued event | Until sent | 2 threads, queue 10,000, rejects when full | F6 |
| Kafka producer (Spring auto-config) | Record batches | Until acked or `delivery.timeout.ms` 120 s | `buffer.memory` 32 MB default | Expected |
| Kafka consumer `TemplateWebhookListener` | One record at a time | Per record | `max.poll.records` 500 default; retries 6 × 10 s in place | OK |
| 3 WebClients (`WebClientConfig:73–110`) | Shared Reactor Netty pool and event loops | App | Netty defaults; `maxInMemorySize` 16 MB / 1 MB / 2 MB | OK |
| Hikari | 10 idle → 20 (dev) / 30 (prod) connections | App | Configured | Expected |
| Idempotency (`IdempotencyCachingFilter`, `IdempotencyInterceptor`) | Request body `byte[]`, response body copy | Per request | None on JSON size | F7 |
| Idempotency records | MySQL rows, not heap | 24 h TTL, hourly bulk `DELETE` | Purged | OK |
| MDC (ThreadLocal) | ≤ 9 short strings per thread | Per request / task / job / record | Cleared in `finally` everywhere | OK |
| Static collections | Enum sets, language codes, constraint→code map | App | Fixed size | OK |
| Reconcile job | ≤ 50 entities per run | Per run | `batch-size` 50; off by default | OK |
| Template list endpoint | ≤ 100 entities per page, scalars only | Per request | `@Max(100)` | OK |

---

## 3. Startup and first-time allocation

All of this is **expected** and one-off. None of it grows.

- **Spring context, Hibernate metamodel for ~15 entities, springdoc, Eureka client:** class loading and metaspace. Eureka adds a heartbeat and registry-refresh thread and a cached registry.
- **Hikari** opens `minimum-idle: 10` MySQL connections at startup.
- **WebClients:** three beans, one shared Reactor Netty connection provider and event-loop group (created on the first outbound call). Netty's `PooledByteBufAllocator` allocates **direct (off-heap)** arenas as traffic starts. These show up in RSS, not in the heap.
- **ObjectMappers (F9):** `JsonHelper:17,21`, `MetaTemplateJson:22`, `FacebookJsonMapper:72`, `TemplateWebhookListener:42`, `AuditEventPublisher:61`, `MetaTemplateSubmissionService:60`, and one per WebClient (`WebClientConfig:130`), plus Spring's own. Each builds serializer and deserializer caches **on first use of each type**, which is where most of the first-request allocation spike comes from. They are intentionally separate (snake_case vs camelCase vs lenient), so merging them would change behaviour. **No action.**
- **Kafka producer:** created on the first audit send, not at startup (`@DependsOn` only orders bean creation). Its 32 MB `buffer.memory` is a ceiling filled lazily in 16 KB batches.
- **First Hibernate queries** fill the query plan cache (bounded; F10).
- **First `/v3/api-docs` hit** builds and caches the OpenAPI model. In prod the Swagger UI is off but `api-docs` is still served.

**Wrong scopes or duplicate beans:** none found. Every infrastructure object is a singleton bean or a `static final`. Nothing expensive is built per request (no `WebClient.builder()`, `new ObjectMapper()` or `HttpClient.create()` inside a method that runs per call).

---

## 4. Runtime retention findings

### F1 — High — Sync and its downloads share one pool; nested `join()` deadlocks it

- **Where:**
  - `application/usecase/SyncTemplateFromFacebookUseCaseImpl.java:102–107` (`execute`) submits `runSync` to `mediaSyncExecutor`.
  - `runSync` → `MediaSyncService.resolveMediaForTemplates` (`:144`) → `downloadAllParallel` submits each download to **the same** `mediaSyncExecutor` (`application/service/MediaSyncService.java:197–198`) and then blocks: `CompletableFuture.allOf(...).join()` (`:208`), with no timeout.
  - Pool: `MediaSyncThreadPoolConfig.java:59–65`, 15 threads, queue 100 (`application.yaml:183–184`).
- **Root cause:** a pool thread blocks waiting for tasks that need a thread from the same pool.
- **How it accumulates:** with 15 syncs in flight, every thread is a sync blocked in `join()`, and their downloads sit in the queue with no thread to run them. Nothing ever times out, so the 15 threads and everything they reference stay reachable from live thread stacks (GC roots) forever.
  - After that, further syncs queue (up to 100). Past 100, `CallerRunsPolicy` runs `runSync` **on the Tomcat request thread**, so `POST /sync` stops returning 202 promptly and takes as long as a full sync.
- **Retained per stuck sync:** the `List<SyncTemplateRequest>` of every template on the WABA, the categorised entities, the `MediaTask` and future lists, and the temp files on disk.
- **Affects:** long-running execution. Triggered by bursts.
- **Production impact:** background sync stops working until a restart, with a stepped heap increase that never returns. With large WABAs this can reach hundreds of MB (F4 gives the sizing).
- **Fix:**
  - Give the sync job its own small executor (e.g. `templateSyncExecutor`, 2–4 threads, a short queue, `AbortPolicy`), and keep `mediaSyncExecutor` for downloads only.
  - Map a rejected sync to `409`/`429` (or `202 "already queued"`) instead of running it on the caller.
- **Risk:** low. Downloads keep the same pool and parallelism. The visible change is that a burst of syncs beyond capacity is refused instead of slowing request threads.

### F2 — High — Downloads have no timeout

- **Where:** `application/service/FacebookMediaDownloadService.java:47`: `new URL(sourceUrl).openStream()`. `HttpURLConnection` defaults both connect and read timeouts to **0 = wait forever** unless `-Dsun.net.client.defaultConnectTimeout` / `defaultReadTimeout` are set. The `Dockerfile` sets none; the systemd unit on the server must be checked (§10.1).
- **How it accumulates:** one stalled CDN socket permanently parks one download thread **and** the sync thread joined on it (F1). This is a slow leak of pool threads: each incident removes two, and their retained data never becomes unreachable. Enough incidents exhaust the pool with no burst needed.
- **Fix:**
  - Open a `URLConnection`, call `setConnectTimeout` / `setReadTimeout` (reuse `facebook-service.connect-timeout` / `read-timeout`, 10 s / 30 s), and cap the bytes copied.
  - Also bound the wait itself: `.orTimeout(...)` on each future, or `allOf(...).get(timeout)`. Downloads that time out are then skipped like any other failed download, which is the existing behaviour.
- **Risk:** low. A very slow but alive download now fails and the template keeps its Facebook URL, which the code already handles (`MediaSyncService:160–167`).

### F3 — High — No guard on concurrent syncs of the same WABA

- **Where:** `api/v1/TemplateController.java:457` → `execute` (`SyncTemplateFromFacebookUseCaseImpl:98`). Each call starts a new background sync, and nothing checks whether one is already running for that WABA.
- **How it accumulates:** N clicks start N full copies of the same work: N template lists in heap, N downloads of the same media, and N uploads of it to storage-service. This is also the easiest way to hit F1: 15 clicks.
- **Fix:**
  - Keep a per-WABA in-flight set (`ConcurrentHashMap.newKeySet()`): `add(wabaId)` before submitting, and `remove` in a `finally` inside `runSync` and in the rejection path.
  - A second request while one is running returns 202 with "already running". The set holds at most one string per active sync.
- **Risk:**
  - Thread-safe as described.
  - It is per JVM, so with several instances a cluster-wide lock would be needed. Confirm how many instances run.
  - Behaviour change: duplicate clicks coalesce. That is the intended semantics, but tell the frontend.

### F4 — Medium — A sync holds the whole WABA in memory for its whole run

- **Where:** `fetchAllTemplatesPaginated` (`SyncTemplateFromFacebookUseCaseImpl:174–214`) accumulates every Meta page into `allTemplates`. `categorizeTemplates` (`:239–243`) loads every existing synced entity into `existingByMetaId`. Both stay reachable from `runSync`'s frame through phase 3 (media download and upload, which can take minutes) and phase 4.
- **Size:** each Meta page holds up to 200 templates (`template-page-size`). Meta allows up to 250 templates per WABA, or 6,000 for verified businesses. A large WABA could be tens of MB per sync. **Needs profiling** (§10.5) for real numbers.
- **Fix:** F1 and F3 bound how many syncs run at once, which bounds the total. Streaming the sync page by page would bound each sync too, but it is a larger change (stale detection needs the full id set, though that set is only strings).
- **Risk:** none for the concurrency bound; the streaming change would need care around stale detection.

### F5 — Medium (disk) — Temp files leak on failure

- **Download:** `FacebookMediaDownloadService.java:43` creates the file *before* downloading. If `openStream`/`copy` throws, the method exits without deleting it, and `MediaSyncService` only deletes files of **successful** downloads (`:131`, `:171`). Partial files remain in `java.io.tmpdir`.
- **Header upload:** `WhatsappTemplateMediaUseCaseImpl.java:108–110` creates the temp file, then calls `transferTo`. If that throws, the file was never assigned to `fullFile`, so the `finally` does not delete it.
- **Fix:** delete the file in a `catch` before rethrowing, in both places.
- **Risk:** none.

### F6 — Medium — Audit queue during a Kafka outage

- **Where:** `AuditPublisherConfig.java:47–55` (2 threads, queue 10,000; `application.yaml:244–245`) and `AuditEventPublisher.java:103`. Each queued task holds the `AuditEventDto` **and** its JSON string. While the broker is unreachable, each `send()` blocks up to `max.block.ms` 10 s, so 2 threads drain about 0.2 events/s and the queue fills.
- **Size:** events are small (`TemplateAuditSnapshot` is scalar fields only; sync events carry counts), about 1–2 KB as DTO plus JSON. A full queue is therefore about **20–40 MB**, after which events are rejected and logged. Accepted messages sitting in the producer buffer are capped separately at 32 MB.
- **Verdict:** bounded by design. Optional: lower `AUDIT_PUBLISHER_QUEUE_CAPACITY` (e.g. 2,000) if heap headroom is small. That is a trade-off with losing more events during long outages, so it's your call, not a fix.

### F7 — Low–Medium — Idempotent JSON bodies buffered with no cap

- **Where:** `IdempotencyCachingFilter.java:41` → `CachedBodyHttpServletRequest.java:27`: `readAllBytes()` for every JSON `POST` carrying `X-Idempotency-Key`.
- **Lifetime:** request-scoped, so this is not a leak. But Tomcat applies no size limit to JSON bodies (`max-request-size` covers multipart only), so one oversized body costs its size in bytes plus Jackson's parsed copy, across up to 200 Tomcat threads.
- **Fix:** if the gateway does not already cap body size, reject `Content-Length` over ~1 MB with 413 in this filter (template JSON is a few KB).
- **Risk:** reject only well above the largest real template. Check the largest carousel payload first.

### F8 — Low — Inverse `@OneToOne` always loaded eagerly

- **Where:** `domain/model/WhatsappTemplateComponent.java:64` and `WhatsappTemplateCarouselCardComponent.java:54`: `@OneToOne(mappedBy = "component")` with no fetch type. The inverse side can't be proxied, so Hibernate loads the example row for every component it loads. That is one extra query and entity per component.
- **Affects:** the detail read and sync/edit paths, not the list (the list maps scalars only: `TemplateResultMapper:20–27`).
- **Fix (if wanted):** `@BatchSize` or a fetch join in `findDetailByIdAndProjectId`, or `hibernate.default_batch_fetch_size`.
- **Risk:** query-shape change only. Low priority.

### F10 — Low (potential) — Query plan cache and `IN` lists

`findAllByMetaTemplateIdInAndProjectId(existingMetaIds, …)` binds a collection whose length differs per WABA. Hibernate may cache one plan per distinct length (cache bounded at 2,048 entries by default). **Needs profiling:** check the histogram (§10.5) for `org.hibernate.query.*` / `SqmInterpretation*` growth. If it grows, set `hibernate.query.in_clause_parameter_padding=true`.

---

## 5. Allocation and GC behaviour

- **Hot paths are allocation-light.** CRUD requests build one DTO graph and one entity graph. There are no loops that rebuild mappers, regexes or clients (patterns are `static final`, e.g. `RequestIdFilter.VALID_REQUEST_ID`).
- **Short-lived bursts, fine for young GC:**
  - sync: Meta page `JsonNode` trees of up to 200 templates each, converted to `SyncTemplateRequest`;
  - audit: one JSON string per event;
  - idempotency: request body, response copy, fingerprint.
- **Most likely to be promoted to old gen:** a sync's lists (F4), because they live for minutes. During F1/F2 they never die: **this is the signature to look for** (old gen rising in steps after syncs, flat otherwise).
- **Negligible:** `FacebookMediaDownloadService.randomHex` uses `String.format` per byte (8 calls per download).
- **GC rates, pauses, promotion and post-Full-GC occupancy can't be stated from code.** Measure them with §10.

## 6. Unbounded collections and caches

**None found.** Every collection is a local or request-scoped variable, a fixed static set or map, or bounded by configuration (the queues in §2). There is **no application cache** (no Caffeine, `@Cacheable` or static maps keyed by request data), which matches the service's "no cache" standing decision. The only collections that live longer than a request are the executor queues (bounded) and the stuck-sync data in F1/F2.

## 7. Kafka, Redis, database and HTTP resources

- **Kafka producer:** idempotent, `acks=all`, `max.block.ms` 10 s, `delivery.timeout.ms` 120 s. The `whenComplete` callback holds the JSON only until delivery or timeout. **OK.**
- **Kafka consumer:** record mode, manual ack per record, concurrency 1. `DefaultErrorHandler` retries 6 × 10 s by seeking, so nothing is held between polls, and non-retryable exceptions are skipped. **OK.**
- **Redis:** not used.
- **Database:**
  - `open-in-view: false`, and read use cases are `@Transactional(readOnly = true)`, so the persistence context closes with the method.
  - The idempotency purge is a bulk `DELETE`, not a load-and-delete.
  - Sync's missing transaction is known issue **K1** (accepted); it does not retain memory.
  - Hikari `leak-detection-threshold: 20000` is on in prod.
- **HTTP clients:**
  - All WebClient calls have connect and read timeouts, and responses are bounded by `maxInMemorySize`.
  - Uploads to storage-service (`InternalMediaAdapter:155–201`) and to Meta (`FacebookTemplateAdapter:365–373`) stream `FileSystemResource` from disk, not `byte[]`.
  - **The one client without timeouts is the plain `URL` download (F2).**
- **Cross-service pressure:** a sync burst (F3) multiplies uploads to storage-service (up to 20 files / 80 MB per batch per sync). Bounding concurrent syncs also protects storage-service.

## 8. Critical and high-priority issues

No Critical findings: nothing grows without limit toward `OutOfMemoryError`. The three High findings are one defect seen from three sides, and should be fixed together:

1. **F2:** timeouts on download, and a bounded wait.
2. **F1:** separate executor for the sync job.
3. **F3:** per-WABA in-flight guard.

## 9. Recommended fixes, in order

| Order | Change | Files | Behaviour change |
|---|---|---|---|
| 1 | Connect/read timeout + byte cap on download; `orTimeout` on download futures | `FacebookMediaDownloadService:47`, `MediaSyncService:197–208` | A stalled download is skipped after the timeout (already a handled outcome) |
| 2 | New `templateSyncExecutor` (2–4 threads, small queue, `AbortPolicy`) for `runSync`; `mediaSyncExecutor` for downloads only | `SyncTemplateFromFacebookUseCaseImpl:102`, new config + properties | Over-capacity syncs refused instead of run on request threads |
| 3 | Per-WABA in-flight set, released in `finally` | `SyncTemplateFromFacebookUseCaseImpl:98–172` | Duplicate Sync clicks coalesce |
| 4 | Delete temp file on failure | `FacebookMediaDownloadService:43–49`, `WhatsappTemplateMediaUseCaseImpl:108–110` | None |
| 5 | Optional: body-size cap in the idempotency filter | `IdempotencyCachingFilter:41` | Oversized JSON → 413 |
| 6 | Optional: batch fetch for component examples | `WhatsappTemplateComponent:64`, `…CarouselCardComponent:54` | Fewer queries |

Do **not** "fix" this with `System.gc()`, a smaller `-Xmx` or a bigger pool. A bigger pool only raises the number of stuck syncs needed to hit the deadlock.

## 10. JVM profiling and verification plan

Run these on the deployed JVM (`java-apargo-template.service`), as whoever owns that server. Replace `<pid>` with the service's process id.

### 10.1 Baseline and flags
```bash
jcmd <pid> VM.flags                      # is -Xmx set? any -Dsun.net.client.default*Timeout?
jcmd <pid> VM.system_properties | grep -i sun.net.client
jcmd <pid> GC.heap_info
```
If there is no `-Xmx`, the heap can grow to ¼ of RAM before G1 works hard. Rising RSS is then normal and not a leak. Decide a heap size deliberately; don't shrink it to hide anything.

### 10.2 Turn on evidence (diagnostic flags only; restart required)
```
-Xlog:gc*,safepoint:file=/var/log/template/gc.log:time,uptime,level,tags:filecount=5,filesize=20m
-XX:NativeMemoryTracking=summary
-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/var/log/template/
```

### 10.3 Stage comparison
Record `GC.heap_info`, `jcmd <pid> GC.class_histogram | head -40` and `VM.native_memory summary` at each stage. Force a GC first with `jcmd <pid> GC.run`; this is for measuring only, not a fix.

| Stage | How to reach it | Expect |
|---|---|---|
| 1. JVM up | Right after the process starts | Metaspace climbing |
| 2. Spring ready | `Started TemplateServiceApplication` in the log | Context + Hikari 10 connections |
| 3. First request | `GET /api/v1/templates/my-templates` | Mapper caches, Hibernate plans |
| 4. First of each feature | Create, detail, header upload, sync, one webhook event | Netty arenas (off-heap), Kafka producer |
| 5. Normal traffic | A typical hour | Old gen flat after each GC |
| 6. Sustained / bursts | Include several syncs | Steps during syncs, which return after them |
| 7. Idle | Traffic stops, then `GC.run` | **Heap after full GC back to the stage-5 level.** If not, take a dump (10.5). |

Live metrics (prod exposes `metrics` and `prometheus`). Spring Boot binds executor metrics for both pools:
`executor.active` / `executor.queued` / `executor.pool.size` with `name=mediaSyncExecutor` or `auditPublisherExecutor`, plus `jvm.memory.used`, `jvm.gc.pause`, `jvm.buffer.memory.used{id=direct}`, `jvm.threads.live` and `hikaricp.connections.active`.
**A `mediaSyncExecutor` whose `executor.active` stays at 15 while the logs show no `[SYNC-DONE]` is F1 in production.**

### 10.4 Reproduce F1/F2 cheaply (dev, not prod)
- **F1:** start a dev instance with `MEDIA_SYNC_POOL_SIZE=2` and fire `POST /sync` 3 times for a WABA that has media templates. Then run `jcmd <pid> Thread.print | grep -A20 media-sync`. Every `media-sync-*` thread parked in `CompletableFuture.join` ← `MediaSyncService.downloadAllParallel` confirms the deadlock.
- **F2:** a thread in `SocketInputStream.read` / `NioSocketImpl.read` ← `FacebookMediaDownloadService.downloadToTempFile` that stays there across dumps confirms the hung download.
- **Logs:** each `[SYNC-START]` without a matching `[SYNC-DONE]` or `[SYNC-ERROR]` for the same `wabaId` is a stuck sync.
- **Disk (F5):** `ls -la ${java.io.tmpdir}/media_sync_* ${java.io.tmpdir}/upload_* | wc -l` should be near 0 when idle.

### 10.5 Heap dump analysis (Eclipse MAT)
```bash
jcmd <pid> GC.heap_dump /var/log/template/template-$(date +%s).hprof
jcmd <pid> JFR.start name=mem settings=profile duration=30m filename=/var/log/template/mem.jfr
```
In MAT:
- **Dominator tree:** look for `media-sync-*` `Thread` objects dominating `ArrayList<SyncTemplateRequest>` / `WhatsappTemplate` graphs.
- **GC roots** of `SyncTemplateRequest`: if any exist while idle, they are retained by a stuck thread.
- **Retained size** of `ThreadPoolTaskExecutor` → `LinkedBlockingQueue` for both pools.
- **Histogram:** `byte[]` / `String` share, and Hibernate `*Interpretation*` (F10).

In JMC (JFR): the allocation-by-class and allocation-by-stack views for the top allocators, the old-gen promotion rate, and whether "Old Object Sample" points at sync classes.

## 11. Expected improvements

- After fixes 1–3, **no sync can stay in memory permanently**. Peak sync memory is bounded by (sync threads × largest WABA), instead of up to 15 stuck syncs plus 100 queued ones held until restart.
- Sync can no longer go dead until a restart, and `POST /sync` can no longer tie up Tomcat threads.
- Fix 4 removes the slow growth of temp files on disk.
- **Steady-state heap for normal CRUD traffic will not change measurably.** It has no leak, and claiming otherwise would be unfounded.

## 12. Needs runtime profiling to confirm

- Real heap size of one large-WABA sync (F4) and how much is promoted to old gen.
- Whether the server's JVM sets `-Xmx` or `sun.net.client` timeouts (F2 severity depends on the latter).
- Whether F1 has already occurred in production: §10.3 executor metrics and the log check in §10.4.
- Query plan cache growth (F10).
- Off-heap use (Netty direct arenas, thread stacks, metaspace) vs heap: `VM.native_memory summary`.
- Whether the gateway caps request bodies (decides F7).

---

## Prioritised remediation checklist

- [ ] Check `VM.flags` and system properties on the server (§10.1)
- [ ] Check `executor.active{name=mediaSyncExecutor}` and the logs for unmatched `[SYNC-START]` (has F1/F2 already happened?)
- [ ] F2: timeouts + byte cap on the media download; bounded wait on the download futures
- [ ] F1: separate executor for the sync job
- [ ] F3: per-WABA in-flight guard; tell the frontend that duplicate clicks coalesce
- [ ] F5: delete temp files on failure
- [ ] Add GC logging and NMT flags; take the stage comparison (§10.3) before and after the fixes
- [ ] F7: confirm the gateway's body cap; add one here if there is none
- [ ] F6 / F8 / F10: decide after profiling
