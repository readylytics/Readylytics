# Data Flow & Architecture Blueprint

End-to-end map of how data moves through the app: from **Android Health Connect**
ingestion, into **Room/SQLite** local storage, through the pure-Kotlin **scoring engine**,
and out to the **Jetpack Compose** UI.

> **Reference-level by design.** This document names the calculation models, their defaults,
> and their inputs, and points to the exact source file + function that owns each formula.
> It deliberately does **not** reproduce coefficients or derivations — the mathematical
> "source of truth" stays in `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/**` (pure Kotlin, zero Android dependencies).
> When you change the pipeline, schema, use-cases, or scoring formulas, update this file in
> the same change (see the constraint in `.claude/CLAUDE.md`).

Paths below are rooted at the project root. Module prefixes are explicit, for example
`app/src/main/...`, `core/model/src/main/...`, `core/scoring/src/main/...`,
`core/database/src/main/...`, `core/healthconnect/src/main/...`, and `core/designsystem/src/main/...`.

---

## End-to-End Flow

```
┌──────────────────────────────┐
│  Android Health Connect API  │   sleep · heart rate · HRV · exercise · steps ·
│  (ingestion-only source)     │   weight · body fat · blood pressure · SpO2
└──────────────┬───────────────┘
               │ HealthConnectPagedReader.readAll/readStreaming (pageToken) + permission checks
               ▼
┌──────────────────────────────────────────────────────────────────────────┐
│  core/healthconnect/.../domain/sync/HealthSyncUseCase — thin facade;       │
│  acquires the application-scoped HealthMutationCoordinator                 │
│   • sync(windowDays)        — → DailySyncUseCase: recent window (daily = 1  │
│                               day); ingest reaches 1 day back for cross-     │
│                               midnight sleep; recalc widens to absorb recent │
│                               out-of-window affected days (≤7d) else resync  │
│   • resyncRange(...)        — → ResyncRangeUseCase: full historical, chunked│
│   • HealthMutationCoordinator.withMutation — serializes every health-data  │
│                               mutation against maintenance and each other   │
│  collaborators (core/healthconnect/.../domain/sync/):                      │
│   • DailySyncUseCase / ResyncRangeUseCase — the two flow orchestrators     │
│   • HealthIngestionCoordinator.ingestWindow(...) — read DTOs → map →        │
│                               filter → bounded upsert; shared by both flows  │
│   • StepCountFetcher        — per-device step reads (window + range)        │
│   • DailyRecomputeSupport   — per-day score recompute + auto-MaxHR refresh  │
│   • retryWithBackoff(...)   — bounded exponential backoff on HC/IO faults   │
└──────────────┬─────────────────────────────────────────────────────────────┘
               │ Domain HC DTO → Entity (mappers; deviceName; composite IDs)
               ▼
┌──────────────────────────────┐
│  RoomTransactionRunner       │   parent txn + 500-row HR/HRV transactions
└──────────────┬───────────────┘
               │ HR/HRV: conflict-targeted UPSERT on (sourceRecordRef, timestampMs) — updates mutable
               │   columns in place, near-no-op on identical re-ingest; others: @Upsert on stable id
               ▼
┌──────────────────────────────┐
│  HealthDatabase (SQLite v24) │   26 entities — single source of truth
└──────────────┬───────────────┘
               │ raw DAO reads (local; no further HC calls)
               ▼
┌──────────────────────────────────────────────────────────────────────────┐
│  core/scoring/.../domain/dailysummary/ScoringRepositoryImpl                            │
│  .computeDailySummary(day)                                                │
│   raw metrics → TRIMP/RAS → baselines → sleep/load/readiness → persist    │
│   delegates to pure-Kotlin core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/** (BaselineComputer,           │
│   RasCalculator, strategies/*, sleep/*)                                    │
└──────────────┬─────────────────────────────────────────────────────────────┘
               │ DailySummaryEntity persisted back to Room
               ▼
┌──────────────────────────────┐
│  ViewModels (StateFlow)      │   repo flows → combine() → stateIn()
└──────────────┬───────────────┘
               │ collectAsStateWithLifecycle()
               ▼
┌──────────────────────────────┐
│  Jetpack Compose UI          │   M3ScoreGaugeCard · Vico TrendChart · Canvas charts
└──────────────────────────────┘
```

---

## 1. Ingestion Layer (Health Connect → SQLite)

### 1.1 Health Connect access — authentication, permissions, paginated fetch

| Component                                    | Path                                                | Responsibility                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| :------------------------------------------- | :-------------------------------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `HealthConnectPermissionChecker` (interface) | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/HealthConnectPermissionChecker.kt` | Narrow permission-probe surface for UI/feature modules. Exposes `has*Permission()` methods so feature modules never depend on the ingestion API or raw Health Connect records.                                                                                                                                                                                                                                                                          |
| `HealthConnectRepository` (interface)        | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/HealthConnectRepository.kt`        | Extends `HealthConnectPermissionChecker`. Declares permission sets (critical / required / optional), `checkPermissions() → PermissionStatus` (Granted / Unavailable / Missing), and per-type read methods. Returns app-owned DTOs from `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/HealthConnectRecords.kt`, not Android Health Connect SDK record types, wrapped in `ReadOutcome<T>` (`Available(data)`, `Denied`, `Unsupported`). This strictly distinguishes denied or unsupported reads from genuine empty data without conflation or premature deletion. Feature status for historical and background data is probed explicitly (`isHistoryReadAvailable()`, `isBackgroundReadAvailable()`). Deletion authority is granted strictly to `ReadOutcome.Available` reads; `CancellationException` is preserved and never swallowed. Denied change-sync types are suspended in `HealthChangeTokenStore` (`suspendType`, `isSuspended`) to avoid full-resync loops while preserving existing data. |
| `HealthConnectRepositoryImpl` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectRepositoryImpl.kt` | Thin `HealthConnectRepository` facade: overrides the interface and delegates every call to the focused collaborators below (no logic of its own). Bound by `HealthConnectModule`. |
| `HealthConnectAvailability` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectAvailability.kt` | SDK-status and feature-availability probes (`isAvailable`, `isHistoryReadAvailable`, `isBackgroundReadAvailable`) over the injected `HealthConnectClient`. |
| `HealthConnectPermissionGateway` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectPermissionGateway.kt` | Owns the required/optional/critical permission sets, `checkPermissions()`, per-record `hasReadPermission(...)`, and `hasExerciseRoutesPermission()`. |
| `HealthConnectPagedReader` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectPagedReader.kt` | Paginated fetch infrastructure: `readAll<T>()` (accumulating) and `readStreaming<T>()` (page-by-page, resumable via page token, HC-001). |
| `HealthConnectReadGuard` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectReadGuard.kt` | `guardedRead(...)`: wraps a read in the availability, permission, exception-translation chain and maps failures to `ReadOutcome.Unsupported` / `Denied`. |
| `HealthConnectVitalsReader` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectVitalsReader.kt` | Sleep sessions plus Heart Rate and HRV reads (`readSleepSessions`, `readHeartRateSamples`/`readHeartRateSamplesPaged`, `readHrvSamples`/`readHrvSamplesPaged`), converting native records to domain DTOs. |
| `HealthConnectBodyMetricsReader` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectBodyMetricsReader.kt` | Weight, body fat, blood pressure, SpO2, body temperature, and `readVo2MaxRecords` reads, converting native records to domain DTOs. |
| `HealthConnectExerciseReader` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectExerciseReader.kt` | Exercise sessions (`readExerciseSessions`, `readExerciseSessionsWithCompletion`, `readExerciseSession`) including route enrichment and distance/elevation totals via `IntervalTotalsReader`. |
| `HealthConnectDeviceDiscovery` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectDeviceDiscovery.kt` | `discoverDevices(windowDays)`: concurrently scans every source type in the window and returns the sorted distinct device names for the source picker. |
| `StepRecordReader`                    | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/StepRecordReader.kt`            | Collaborator for reading raw step records, single-range aggregated step counts (`readSteps`), and calendar-day grouped step totals (`readDailyStepTotals`, HC-003) via `aggregateGroupByPeriod` with fallback to per-day aggregation. Receives the singleton `HealthConnectClient` from `HealthConnectModule`; it never calls `getOrCreate` itself. |
| `IntervalTotalsReader`                | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/IntervalTotalsReader.kt`        | Collaborator for bulk-reading interval totals (distance and elevation gain) and resolving cumulative metrics for exercise sessions via `SessionTotalsResolver`. Receives the same injected client as the repository. |

`HealthConnectModule` owns the only production `HealthConnectClient.getOrCreate` call. Hilt supplies
that singleton client to `HealthConnectAvailability`, `HealthConnectPermissionGateway`,
`HealthConnectPagedReader`, `HealthConnectExerciseReader`, `StepRecordReader`, and
`IntervalTotalsReader`; readers do not construct a client locally. Runtime availability and permission
probes still return `ReadOutcome.Unsupported`/`Denied` without making startup depend on Health Connect.


**Permission model** (declared in the interface):

- **Critical:** `READ_SLEEP`, `READ_HEART_RATE`, `READ_HEART_RATE_VARIABILITY`, `READ_EXERCISE`
- **Required:** critical + `READ_HEALTH_DATA_HISTORY`
- **Optional:** `READ_STEPS`, `READ_WEIGHT`, `READ_BODY_FAT`, `READ_BLOOD_PRESSURE`,
  `READ_OXYGEN_SATURATION`, `READ_BODY_TEMPERATURE`, `READ_VO2_MAX`

**Read methods:** `readSleepSessions`, `readHeartRateSamples` / `readHeartRateSamplesPaged`,
`readHrvSamples` / `readHrvSamplesPaged`,
`readExerciseSessions`, `readSteps` / `readDailyStepTotals`, `readStepsRecords` /
`readStepsRecordsPaged`, `readWeightRecords`,
`readBodyFatRecords`, `readBloodPressureRecords`, `readOxygenSaturationRecords`,
`readBodyTemperatureRecords`, `readVo2MaxRecords`, `hasBodyTemperaturePermission()`,
`hasVo2MaxPermission()`, `discoverDevices`.

**Rate-Limit and Transient Fault Protection:**
Each Health Connect read is retried through `HealthConnectRetryPolicy`, which retries transient
failures with bounded exponential backoff and jitter. The data layer decides what is transient at the
SDK call (`retryingRead` in `HealthConnectExceptionUtils.kt`) and translates it to the pure-Kotlin
`TransientHealthConnectException`. On API 34+ the platform error code in the cause chain
(`healthConnectErrorCode`) is authoritative: `INTERNAL`, `IO`, `REMOTE`, `DATA_SYNC_IN_PROGRESS` and
`RATE_LIMIT_EXCEEDED` are transient; `UNKNOWN`, `INVALID_ARGUMENT`, `SECURITY` and
`UNSUPPORTED_OPERATION` are not. The code is needed because the client collapses most of these into a
bare `IllegalStateException`. Without a code, `RemoteException`, `IOException` and rate-limit/quota
message text are transient. Permission failures are never translated. Each retry is logged at WARN with
the attempt number and error code (§3.9). Cancellation is rethrown. Room writes remain outside the read retry loop so ingestion failure boundaries stay
explicit and idempotent.

**HC-005/PERF-001 — one shared retry budget per ingest window:** `HealthIngestionCoordinator.ingestWindow`
creates a single `ReadRetryBudget` (`domain/sync/ReadRetryBudget.kt`) fresh for each window and
threads it through `IngestWindowParams` via the pure-Kotlin `ReadRetryScope` port. The eight bulk
reads and HR/HRV/steps streams pass this scope into the repository; each SDK page call delegates
`retryWithBackoff(budget = retryScope)` to the same budget. Exercise routes, interval totals and
step pages also receive the scope through their delegated readers. There are no whole-repository
retry wrappers, so SDK failure never replays already-consumed pages or page persistence callbacks.
Before an SDK call starts, the budget reserves an in-flight attempt under a mutex; concurrent reads
wait when failures plus reservations reach the default five-attempt limit. Successful calls and nontransient permission failures release
reservations without spending the failure budget; denied types do not poison sibling reads. Cancellation also releases the reservation and
propagates unchanged. Exhaustion rethrows the original provider failure, including for subsequent
reads, rather than converting it into a window timeout. WorkManager owns the outer durable retry.
A null scope retains independent SDK retry. `StepCountFetcher` explicitly owns its standalone
`retryWithBackoff` scope and passes it to aggregate/selected-device repository reads, avoiding a
second retry layer. Changes-token calls retain their independent retry behavior.

**Changes-token path keeps its own, separate budget:** `HealthChangeSynchronizerImpl`'s
`client.getChanges(currentToken)` calls (recent-window and per-interval-type change sync) are a
different read with a different failure meaning than a bulk/paged window read, and are not part of
the window-scoped `ReadRetryBudget` described above -- they are untouched by this change.

**Paginated Fetch, Streaming & Token Resumption:**
High-volume vitals (Heart Rate and HRV) stream page-by-page via `readHeartRateSamplesPaged` and
`readHrvSamplesPaged`. **WP-15:** Steps is also a dense type (a continuously-recorded day can reach
tens of thousands of rows) and streams the same way via `readStepsRecordsPaged`
(`DenseWindowStreamPhase.streamSteps`), but unlike HR/HRV it carries no session relationship and
no page-token checkpoint — `readStepsRecordsPaged` takes no `startPageToken`, so an interrupted
window simply re-streams steps from page one on retry (still idempotent via stable HC ids) rather
than resuming mid-stream. Sleep and exercise sessions are the one exception kept as a single
complete, unfiltered bulk read rather than paged: both HR/HRV page tagging and workout-metrics
recompute need the full session list before any sample page arrives, and session counts stay low
enough that holding them whole is not the HC-001 concern paging addresses. Each streamed HR/HRV page
notifies `onTokenUpdated` with the next page token, which
is checkpointed so interrupted chunk syncs can resume mid-chunk without replaying already-ingested
pages. Scanned record identities are staged directly to `ScanStagingStore` per page (steps included),
preserving deletion reconciliation coverage across chunk restart. A saved token is accepted independently for
HR and HRV only when the exact `(runId, chunkId, recordType)` staging entry exists and contains
staged IDs; a token from a pre-v23 checkpoint with empty staging therefore replays that type from
the beginning. Missing evidence is persisted as a null token before the fresh scan starts. **Scan
completion rule (HC-005), applies identically to HR, HRV, and steps:** a type's scan only reaches
`TypeScanState.COMPLETE` once its *entire* paged read returns `ReadOutcome.Available` — a denied
permission, an SDK failure on any page, or cancellation all leave that type's scan `SCANNING`
(there is no separate "incomplete" state), which keeps `StagedDeletionReconciler` from ever deleting
rows against a partial id set for that type (see 1.1's HC-002 reconciliation gate). If the
Health Connect provider rejects a stored page token (HC-005, e.g. token expired, invalidated, or
provider error), the ingestion coordinator first persists null HR/HRV tokens and then falls back to
replaying the chunk from scratch without tokens (`startPageToken = null`, `resumeHrScan = false`,
`resumeHrvScan = false`). Each of the two paged calls (labels
`hrPages`/`hrvPages`) is retried through the window's shared `ReadRetryBudget` (see below), not an
independent budget of its own.

**Refused reads:** Health Connect answers a read with a `SecurityException` both when the permission
is gone and when it refuses an app that left the foreground without background access.
`translatingDenials` (`HealthConnectExceptionUtils.kt`) re-checks the granted permission: gone →
`ReadOutcome.Denied`; still held → `HealthConnectReadBlockedException`, which ends the run with
`READ_BLOCKED` before anything is recorded as empty. No change token and no `lastSyncTimestamp` is
committed. A resync keeps its checkpoint and WorkManager retries from the refused chunk; a foreground
daily sync waits for the next sync; the periodic worker waits for its next period.

Historical checkpoint resumption is evidence-bound: `HistoricalIngestPhase` checks the exact
staging key and staged-ID count for each token's type before setting its `resume*Scan` flag. If a
checkpoint survives a v22→v23 migration without its operational staging rows, the token is cleared
and that type replays from page one. A provider-rejected token follows the same durable ordering:
null page tokens are checkpointed before `beginTypeScan(resume = false)` can clear staged IDs. A
changed effective chunk size also disables token resumption because the token belongs to the prior
window.

### 1.2 Sync engine — orchestration, chunking, idempotency

| Component                     | Path                                         | Responsibility                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
| :---------------------------- | :------------------------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `HealthSyncUseCase`           | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthSyncUseCase.kt`           | Facade using `HealthMutationCoordinator.withMutation`; its public methods delegate to `DailySyncUseCase` (`sync`), `ResyncRangeUseCase` (`resyncRange`, `recomputeRange`), which carry the behavior described in this row. The first sync has no entry point of its own here: it is a `resyncRange` started by the worker (see `ForegroundSyncController`). `recomputeRange(start, end, onProgress)` (SCORE-007, see 1.2.2) runs under the shared `HealthMutationCoordinator` and delegates to `resyncRangeUseCase.run(..., skipIngestAndPrune = true)` — a Health-Connect-free re-scoring pass for settings changes that alter historical scoring inputs (TRIMP model/params, HR zones, hrMax, RAS scaling factor) without altering ingested data. Its resumable identity includes a versioned canonical scoring-preference fingerprint, so a changed scoring snapshot invalidates the saved checkpoint and restarts at the requested range start; recompute-only checkpoints contain no Changes API tokens. Startup baseline backfill uses the same coordinator boundary, so it never races a sync/resync. `sync(windowDays, onProgress)` recent-window sync — note the **ingestion fetch starts one day earlier than the scored window** (`today − windowDays`), because overnight sleep sessions begin the previous evening; clipping at the scored window's midnight would drop a night's pre-midnight HR/HRV samples (lower HRV mean, higher RHR percentile). After recent-window ingest, `sync()` runs `SessionLinkReconciler.reconcile(...)` over the ingested overlap before scoring so pull-to-refresh preserves the same canonical HR/HRV session links as historical resync. Raw Health Connect reads stay in the sync engine, but Room writes now flow through `HealthIngestionStore.persist(batch)` and frozen-baseline clearing through `HealthIngestionStore.clearFrozenBaselines(start, endExclusive)`, keeping DAO/transaction details in data layer. The recalc loop covers `windowDays`, widened down to the earliest **recent** out-of-window affected day (within `MAX_INLINE_RECOMPUTE_DAYS` = 7 of today, in `DailySyncUseCase`) so last night's sleep (dated yesterday) or backfilled HR/HRV recomputes inline; only changes older than that inline bound escalate to durable historical resync. `resyncRange(start, end, chunkDays = 30, onProgress)` full historical runs **four resumable phases**: chunked ingest + deletion reconciliation → selected-source prune → full-range session-link reconcile → walk-forward recompute. Before first ingest it captures Changes API baseline tokens and stores them with the immutable range, current phase, next date, and device-selection hash in `ResyncCheckpointStore`; retries reuse the same baseline, while legacy/mismatched checkpoints restart cleanly. **Every ingestion chunk of `resyncRange` starts one day early and fetches sleep/exercise sessions one day past the chunk end** so HR/HRV samples at either side of a 30-day boundary can still be assigned to cross-midnight sessions. Metric sample reads remain capped to the chunk. Ingestion phase also executes chunk-scoped deletion reconciliation (R2-HC-001, WP-18): records in Room within the chunk window absent from staged Health Connect scan IDs are deleted in transaction via anti-join queries against `scan_seen_ids`, converging on Health Connect deletions without blanket `deleteAll()`. A scan that is not `COMPLETE` prunes nothing (HC-002). Step totals are rebuilt only for the remaining recompute range on resume, preserving selected-device correctness without re-running completed raw ingest. After all chunks are ingested, a single `SessionLinkReconciler.reconcile(...)` pass starting one day before the start date (i.e. `start - 1 day` to `end`) re-derives HR/HRV session linkage and recomputes affected workout metrics (see 1.2.1) — this makes the result independent of chunk alignment. Historical resync progress reports recomputed calendar days, not internal ingest/prune/reconcile units, but resumed recompute starts with the already-completed day offset. `HealthIngestionCoordinator.ingestWindow(start, end, prefs)` remains the single read→map→filter funnel (shared by both flows); `StepCountFetcher` performs per-device step reads (recent window + historical range); `DailyRecomputeSupport` runs the per-day score recompute and auto-MaxHR refresh; `retryWithBackoff` (shared helper in `RetryWithBackoff.kt`, `HealthConnectRetryPolicy`'s default `maxAttempts = 5`) handles transient HC/IO faults for independent-scope callers (never swallows `CancellationException`) and, for one ingest window's reads, delegates to that window's shared `ReadRetryBudget` (HC-005/PERF-001, see 1.1) instead of retrying independently per read; The coordinator serializes daily sync and resync. |
| `DailySyncUseCase`            | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailySyncUseCase.kt`            | Foreground daily-sync orchestrator (the `sync(windowDays)` body). Delegates to `DailyChangeDrain` (change drain and token continuation), `DailySyncWindow.plan` (day range and ingest bounds), `DailyIngestPhase` (the two ingest segments) and `DailyRecomputePhase` (step fetch, walk-forward contexts, per-day recompute), all in the same package, and owns the final commit-or-escalate decision. Acquires the shared `HealthMutationCoordinator` through the facade. Owns the recent-window ingest → reconcile-over-overlap → frozen-baseline clear → walk-forward recompute, the cross-midnight reach-back, change-token commit, `lastSyncTimestamp` update on completed success (R2-HC-005), and the `REQUIRES_HISTORICAL_RESYNC` decision. Before the walk-forward it builds one `WalkForwardTrimpContext` + `WalkForwardBaselineContext` + `WalkForwardVo2MaxContext` over the widened `[oldestTargetDay, today]` range (`DailyRecomputeSupport.buildWalkForward*`) and passes them to every recomputed day, so the 84-day TRIMP series, 56-day baseline sleep window, and 30-day wearable VO2 Max lookback are fetched once per sync rather than once per synced day — the same PERF-002/WP-20/WP-22 shape `ResyncRangeUseCase` already uses. The frozen-baseline clear runs in an initial `DailyRecomputeSupport.inRecomputeTransaction { }`, followed by per-day recompute transactions (R2-CACHE-002), so cancellation or interruption commits already-calculated days cooperatively without rolling back the entire multi-day window. Health Connect I/O (window ingest, reconcile, step fetch) always completes before those transactions open. The recent-window ingest is split into today's segment `[todayMidnight, windowEnd)` and the overnight back-day reach-back `[ingestStart, todayMidnight)` (B′), each under its own `withTimeout` budget; a segment that times out is retried once with an extended budget, a still-failing today segment returns `DEFERRED_DAILY_SYNC` (no historical-worker escalation), and a still-failing back-day segment is best-effort so today still scores. Cancellation leaves already completed days committed; the next sync redoes the remaining idempotent range. **Back-day ticket absorption:** after ingest (which can journal a dirty ticket whose cursor is the reach-back day, because a changed HR/HRV source that starts before midnight dates its ticket there) and before the walk-forward, `DailyRecomputeSupport.resolveRecomputeStartDay(oldestTargetDay, inlineFloor)` lowers the walk-forward start to the earliest pending ticket cursor in `[today − MAX_INLINE_RECOMPUTE_DAYS, oldestTargetDay)`. `DirtySummaryPublisher` only advances a ticket when its cursor day is published, so without this the ticket never drained and every later process start enqueued a background recompute (`STARTUP_PENDING_DIRTY`). Tickets older than the inline floor stay with the durable worker. A walk-forward longer than `LARGE_INLINE_WINDOW_DAYS` (3) is logged at INFO with the dates that widened it. `REQUIRES_HISTORICAL_RESYNC` failures carry the cause in `Result.Failure.reason` (`HealthChangeSyncOutcome.fullResyncReason` — missing/expired change token — or the out-of-floor affected dates), which the escalating caller forwards as the resync's `triggerDetail`. |
| `ResyncRangeUseCase`          | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/ResyncRangeUseCase.kt`          | Full-historical-resync orchestrator (the `resyncRange(...)` body). Acquires the shared `HealthMutationCoordinator` through the facade. Owns the four resumable phases (chunked ingest + deletion reconciliation → selected-source prune → full-range session-link reconcile → walk-forward recompute), immutable run identity resolution (`HistoricalRunResolver`), checkpoint capture/resume, and baseline-token promotion. Delegates chunked ingestion to `HistoricalIngestPhase` and walk-forward recompute to `HistoricalRecomputePhase`. Operates under protocol version 4 (`HistoricalRunIdentity`): captures immutable run identity with SHA-256 snapshots of preferences and source selections before work begins. On resume, if the saved run identity matches requested inputs (mode, zoneId, algorithmRevision, sourceSelectionId, scoringSnapshotId, startEpochDay) and the requested end date is greater than or equal to the saved run's end date (e.g. crossing midnight or daylight saving time in Europe/Berlin), the saved run is preserved; otherwise the checkpoint restarts cleanly from the requested start date. Stored page tokens (`checkpoint.hrPageToken`/`checkpoint.hrvPageToken`) are forwarded into `ingestWindow` on resume, each independently setting `resumeHrScan = (hrStartPageToken != null)` / `resumeHrvScan = (hrvStartPageToken != null)` (HC-002 remediation) — a chunk whose HR token is present but whose HRV scan already completed (or vice versa) resumes only the type that actually has a pending token, rather than forcing both types to replay together; because `ScanStagingStore` (`scan_seen_ids` in Room / `InMemoryScanStagingStore` in tests) stages scanned record identities per page directly into persistent staging, mid-chunk page token resumption preserves deletion authority across earlier streamed pages of the chunk without holding accumulators on the heap. If the Health Connect provider rejects a stored page token (HC-005), the ingestion phase catches the failure and safely falls back to replaying the entire chunk from scratch (`startPageToken = null`, `resumeHrScan = false`, `resumeHrvScan = false`). Tracks `completedTypes` across all chunks, gated by `completedTypesRecorded`. `run(..., skipIngestAndPrune = false)`: when `true` (see 1.2.2), ingest, prune, and deletion reconciliation are forced off, the checkpoint starts at `RECONCILE`, and the run identity uses `MODE_RECOMPUTE_ONLY`. Matching scoring snapshots resume; changed scoring inputs restart from the requested start date, while operational/UI settings do not invalidate the checkpoint. Recompute-only checkpoints deliberately store no Changes API tokens and never capture/apply/commit tokens or update `lastSyncTimestamp`; full-resync checkpoints retain the mandatory non-empty-token resume guard. |
| `HistoricalIngestPhase`       | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalIngestPhase.kt`       | Chunked ingestion loop extracted from `ResyncRangeUseCase` to enforce line-count bounds (WP-10). Executes chunked Health Connect reads, adaptive chunk shrink on `HealthConnectWindowTimeoutException` (halving effective chunk size down to 1 day, persisted as `chunkDaysOverride`), in-transaction deletion reconciliation via `HealthIngestionStore.reconcileWindow`, and intermediate `INGEST` checkpoints carrying the immutable `runIdentity`. **HC-005/PERF-001:** `runIngestWindow` no longer wraps its `ingestWindow` call in `retryWithBackoff` -- that window-level retry is gone now that every read inside `ingestWindow` shares one bounded `ReadRetryBudget` (see 1.1), so a budget exhaustion propagates straight out of `processChunk` to `ResyncRangeUseCase`/`HealthResyncWorker`, which returns `Result.retry()` and relies on WorkManager's own `EXPONENTIAL` backoff (`WorkerSchedulerImpl`) as the sole remaining outer retry. The chunk-shrink-on-timeout branch above and Task 4's rejected-page-token replay (`runWithTokenFallback`) remain the only in-process recovery in this phase. |
| `HistoricalPrunePhase`        | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalPrunePhase.kt`        | Selected-source prune phase extracted from `ResyncRangeUseCase` (WP-10), the second of the four resumable phases. Builds the current per-type device selection map (`HealthDataType.entries` associated with `prefs.deviceByDataType`) and calls `SelectedSourcePruner.prune(start, endInclusive, selections, zoneId)` to delete any already-ingested record whose device no longer matches the selected source for its type — this recovers from a source-selection change even though `HealthIngestionCoordinator` already filters ingestion to the selected device, since data ingested under a prior selection persists until pruned. Not gated by `completedTypes`: it always prunes the full requested range for every type using the *current* preferences, regardless of which types finished ingestion this run. On completion, saves the checkpoint at phase `RECONCILE` with `nextDate` reset to the run's start date, carrying `runCompletedTypes` and the immutable `runIdentity` forward unchanged. |
| `BulkWindowIngestPhase`       | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/BulkWindowIngestPhase.kt`       | Bulk-read phase extracted from `HealthIngestionCoordinator`. `fetchAndPersist(windowStart, windowEnd, prefs, retryBudget)` runs the 8 concurrent bulk reads (sleep, exercise, weight, body fat, blood pressure, SpO2, body temperature, VO2 Max) through the window's shared `ReadRetryBudget`, maps + device-filters them, and persists them in one `HealthIngestionStore.persist(batch)` transaction. Returns the unfiltered `RawBulkRecords` (used later for scan staging) and the `IngestionSessionContext` (complete session list) that `DenseWindowStreamPhase` tags HR/HRV pages against.                                                                                                                                                                                                                                                                                                                                                                                                                  |
| `DenseWindowStreamPhase`      | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DenseWindowStreamPhase.kt`      | Dense-type streaming phase extracted from `HealthIngestionCoordinator`. `streamAll(params, sessionContext)` streams HR and HRV via `HeartSampleStreamer` and steps via `DenseWindowStreamPhase.streamSteps`, page by page, so at most one Health Connect page is in memory (HC-001). Reports per-page `ResyncPhase.INGEST` progress via `params.onProgress`; a scan only reaches `TypeScanState.COMPLETE` once its whole paged read succeeds (HC-005).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                   |
| `WindowScanReconciler`        | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/WindowScanReconciler.kt`        | Final ingestion phase extracted from `HealthIngestionCoordinator`. `stageBulkScans(params, raw)` stages the scanned id sets of the bulk-read types to `ScanStagingStore`, adds the already-`COMPLETE` paged scans (HR, HRV, steps) and returns the `CompleteTypeScan` list; `reconcileDeletions(params, scans)` runs `HealthIngestionStore.reconcileWindow` for each scan and merges the results into a single `ScoreInvalidation.AffectedRange?`.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                |
| `HistoricalRecomputePhase`    | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRecomputePhase.kt`    | Transactional walk-forward recompute loop extracted from `ResyncRangeUseCase` (WP-10, WP-21). Executes daily recompute across the historical range with publication units bounded to 1-day transactions via `DailyRecomputeSupport.inRecomputeTransaction { }`, checkpointed at 30-day intervals (`RECOMPUTE_CHECKPOINT_INTERVAL_DAYS`). Each day's daily summary, staged workout updates, and dirty tickets are atomically committed in `DirtySummaryPublisher.publishDay`, while checkpoints advance only after committed units. Retains the immutable `runIdentity` across checkpoints. |
| `HistoricalRunIdentity`       | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/HistoricalRunIdentity.kt`                        | Immutable domain model (protocolVersion = 4) binding a historical run to its input environment: `runId`, `mode` (`FULL_INGEST` / `RECOMPUTE_ONLY`), `startEpochDay`, `endEpochDayInclusive`, `zoneId`, `startedAtEpochMs`, `sourceSelectionId` (SHA-256 of sorted device selections), `algorithmRevision`, `scoringSnapshotJson` (full `ScoringRunSnapshot` parts 1-9 including retention settings, omitting redundant resolved max HR), and `scoringSnapshotId` (SHA-256 of snapshot JSON). Stored in `resync_checkpoint.proto` field 12; protocol-3 and older checkpoints restart safely. |
| `HistoricalRunResolver`       | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRunResolver.kt`       | Determines whether an existing persisted resync checkpoint can be safely resumed or must restart cleanly. Preserves existing run if protocol version is 4 and all identity parameters (mode, zoneId, algorithmRevision, sourceSelectionId, scoringSnapshotId, startEpochDay) match, and `requested.endEpochDayInclusive >= existing.endEpochDayInclusive` (allowing runs that span across midnight or DST shifts to safely resume). Returns the new requested identity on any mismatch or older protocol. |
| `HealthIngestionCoordinator`  | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthIngestionCoordinator.kt`  | Single read→map→device-filter→upsert funnel for one HC window (`ingestWindow(windowStart, windowEnd, prefs, scanIdentity, resumeHrScan, resumeHrvScan, windowBudgetMs, onProgress, hrStartPageToken, hrvStartPageToken, onTokenUpdated, reconcileDeletions)`), shared by both flows. `onProgress` (optional, default `null`) fires `(ResyncPhase.INGEST, pagesIngested, 0)` after each HR/HRV page persists — an indeterminate running page count, not a determinate total; `DailySyncUseCase` passes its own `onProgress` through here, `ResyncRangeUseCase` reports chunk-level `INGEST` progress separately and does not thread per-page granularity through this parameter. In `BulkWindowIngestPhase.fetchAndPersist`, sessions and low-cardinality vitals (the 8 bulk `fetchBulkRecords` reads — sleep, exercise, weight, body fat, blood pressure, SpO2, body temperature, VO2 Max — each independent of the others' results, so they run concurrently via `coroutineScope`/`async` rather than sequentially, and each retried through this window's single shared `ReadRetryBudget`, HC-005/PERF-001, see 1.1) are fetched and persisted first, in one `HealthIngestionStore.persist(batch)` transaction, and their scanned record IDs are staged to `ScanStagingStore` (`scan_seen_ids` in Room / `InMemoryScanStagingStore` in tests). **WP-15: steps is deliberately absent from that list** — `RawBulkRecords` carries no steps field; it is a dense type streamed/staged page-by-page alongside HR/HRV instead (see below), never bulk-fetched or held whole in memory (HC-001). Sessions (sleep/exercise) are the one bulk-fetched type kept as a complete, unfiltered list rather than paged, because HR/HRV page tagging and workout-metrics recompute both need the full session list before any sample page arrives. The vitals half of that map+device-filter step (weight, body fat, blood pressure, SpO2, body temperature) lives in `VitalsInputMapper` (`core/healthconnect/.../domain/sync/VitalsInputMapper.kt`) — pure mapping with no coordinator state, extracted so `HealthIngestionCoordinator.kt` stays inside the "extract rather than grow it" size constraint; row ids remain `"${hcId}_${timestampMs}"` with the opaque HC record id carried separately as `sourceId`, so upsert idempotency is unchanged. A debug-only log line reports the max list size among these bulk-fetched lists per chunk, so a vitals type unexpectedly turning dense is visible without re-running a profiler. HR and HRV sample streaming, staging, and per-page persistence (`DenseWindowStreamPhase.streamAll`) is delegated to `HeartSampleStreamer` (HC-001, R2-HC-002), which streams via `readHeartRateSamplesPaged`/`readHrvSamplesPaged`, maps each page to complete-source containers (`SourcePayload<HeartRateInput>`/`SourcePayload<HrvInput>`) tagged against this window's already-known sessions, stages scanned record identities directly to `ScanStagingStore` per page, and persists immediately through `HealthIngestionStore.replaceHeartRateSources`/`replaceHrvSources` (delegating to `SourcePayloadWriter` to authoritatively replace complete source payloads and sub-batch at ≤500 rows per transaction). This eliminates heap `Set<String>` accumulators and ensures at most one HC page of samples is held in memory at once. **Steps streams the same way** via `DenseWindowStreamPhase.streamSteps`/`readStepsRecordsPaged` (no session relationship, so no mapper involved): each page is staged (raw, unfiltered ids), device-filtered, and persisted immediately through a steps-only `HealthIngestionBatch` (`stepRecords` populated, every other field empty) so `HealthIngestionStore.persist`'s existing per-type upserts stay the single write path with no new store interface method. A scan (HR, HRV, or steps) only reaches `TypeScanState.COMPLETE` once its whole paged read succeeds; a denied or failed page leaves it `SCANNING` so `StagedDeletionReconciler` never deletes rows against a partial id set (HC-005). Individual raw HC page fetches are retried via `retryWithBackoff(budget = retryScope)` inside `HealthConnectPagedReader.readStreaming`; the scope is this window's shared `ReadRetryBudget`, and whole-stream wrappers have been removed (WP-11). This bounds concurrent failing SDK calls to five without replaying page consumers, and pages notify `onTokenUpdated` with the next page token so mid-chunk streamed reads can resume -- HR and HRV independently, each type's own `resumeHrScan`/`resumeHrvScan` flag set only when that type's own stored page token is present -- without losing deletion authority across earlier streamed pages of the chunk (R2-HC-002). When `reconcileDeletions` is true (R2-HC-001, WP-06, WP-18), it performs deletion reconciliation (`WindowScanReconciler.stageBulkScans` + `reconcileDeletions`) against Room via `HealthIngestionStore.reconcileWindow`, taking strongly typed `CompleteTypeScan(type, windowStartMs, windowEndExclusiveMs, sourceSelectionId, scan: ScanIdentity)`. Deletion reconciliation delegates to `StagedDeletionReconciler` using Room set-based anti-join queries against `scan_seen_ids` (`boundsOfUnstaged*` to compute aggregate affected bounds, followed by `delete*NotStaged` without bind-variable lists, plus keyset-paged `pageUnstagedAuthoritativeSources` for HR/HRV parents). Under HC-002, reconciliation explicitly verifies `scan_type_state` and returns `null` without pruning or mutating any local records unless the scan state for that type is `COMPLETE`. If the Health Connect provider rejects a stored page token on resumption (HC-005), the ingestion phase catches the rejection and replays the chunk from scratch with clean staging (`startPageToken = null`, `resumeHrScan = false`, `resumeHrvScan = false`). Returns `IngestionWindowResult(affectedRange, completedTypes)`. Workouts are persisted with zero HR-derived metrics at this point (mirroring the changes-path pattern); `SessionLinkReconciler.recomputeWorkouts`, which both sync flows always run immediately after ingestion, fills in the real values once every HR sample in range is stored. The entire window read (sessions, low-volume types, and both streamed passes) runs inside one `withTimeout(windowBudgetMs)`; a `TimeoutCancellationException` from that timeout is caught here and rethrown as `HealthConnectWindowTimeoutException` (HC-002) — deliberately not a `CancellationException` subtype, so callers can never mistake "this window is too dense for its budget" for cooperative cancellation. If interrupted, the checkpoint stays on the current HC window (with active HR/HRV page tokens) and stable-ID upserts make the retry safe without deleting prior valid data. **H3/WP-08:** VO2 Max is device-filtered before persist (`DeviceSourceFilter.filterToDevice` against `deviceByDataType[VO2_MAX]`) exactly like weight/body fat/etc, and contributes its own `CompleteTypeScan(HealthDataType.VO2_MAX, …)` built from the *unfiltered* raw read (so a record still present in HC for a non-selected device is never wrongly reconciled away, matching every other device-selectable type). |
| `StepCountFetcher`            | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/StepCountFetcher.kt`            | Per-device daily step reads. `fetchWindow(...)` for the recent window (semaphore-capped concurrent reads when no device filter); `fetchRange(...)` for the resync recompute range — the "all devices" path issues one grouped `readDailyStepTotals` call per chunk (HC-003) instead of one `readSteps` aggregate call per calendar day; the device-selected path stays raw-record-based, chunked, retry-wrapped, deduplicating IDs across chunk boundaries and clipping published totals to requested days. Cross-midnight intervals retain endpoints in `StepsMapper.StepEntry` and attribute counts to their start day under OD-6 policy. |
| `StepAttribution`             | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/StepAttribution.kt`                             | Canonical step-attribution rule shared across both sync flows (R2-HC-004, OD-2): resolves `(day, stepsMap, stepsDeviceSelected, recomputeOnly)` to `Long?`. Recompute-only passes resolve to `null` (preserve stored); selected device with missing data resolves to `0L` (resync authority corrects stale data); non-device or fetched data resolves to `stepsMap[day]`. |
| `DailyRecomputeSupport`       | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recompute/DailyRecomputeSupport.kt`       | Shared per-day helpers: `recomputeDay(day, steps)` → `ScoringRepository.computeAndPersistDailySummary` (single point of daily score persistence; no math here), and `refreshAutoMaxHr(prefs)`. **PERF-002/WP-20/WP-22:** every multi-day walk-forward (both `DailySyncUseCase.run` and `ResyncRangeUseCase`'s RECOMPUTE phase) instead calls `buildWalkForwardTrimpContext`/`buildWalkForwardBaselineContext`/`buildWalkForwardVo2MaxContext` once up front, then `recomputeDay(day, steps, prefs, contexts)` per day with one shared `WalkForwardContexts` holder (`trimp`/`baseline`/`fatigue`/`vo2Max`, each nullable; a single overload — the old partially-populated variants were a latent per-day-requery trap) — `ScoringRepositoryImpl` slices that shared in-memory state per day instead of each day independently re-querying its own 84-day TRIMP window, 30-/56-day baseline window, or 30-day VO2 Max window; math is unchanged, only the I/O is batched. Also owns `inRecomputeTransaction { }`, the single place either sync path opens a recompute transaction (F7). Reads inside it observe the transaction's own uncommitted writes, which the walk-forward requires (day N sums days N-1..N-6 and reads day N-1). |
| `ForegroundSyncController`    | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/ForegroundSyncController.kt`    | Foreground state + progress bridge. `triggerDailySync()` = pull-to-refresh (current day only, `windowDays = 1`); `triggerImmediateSync()` = first-launch load, a no-op once `lastSyncTimestamp > 0`: it enqueues `HealthResyncWorker` with `RecalcTrigger.FIRST_SYNC` and suspends until `lastSyncTimestamp` is set, or throws when an attempt fails while WorkManager keeps retrying. App open with `lastSyncTimestamp == 0` enqueues the same work without waiting. It never runs inline, because Health Connect refuses reads once the screen turns off unless a foreground service is running; `onBackgroundRecalc{Started,Progress,Finished}()` publish WorkManager job progress into `isSyncing` / `recalcProgress` StateFlows + `syncCompletedEvent`. A `DEFERRED_DAILY_SYNC` failure result (dense daily window that timed out even after its extended-budget retry) or `READ_BLOCKED` (see 1.1, refused reads) is logged and dropped — no `getOrThrow()`, no historical-worker escalation, no completion event. |
| `FullHistoricalResyncUseCase` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/FullHistoricalResyncUseCase.kt` | Snapshots preferences once, resolves one `RetentionBounds.HistoricalWindow` from the current instant in that snapshot's stored scoring timezone, and delegates its inclusive `startDate..endDate` to `HealthSyncUseCase.resyncRange`. The window also carries the exact scoring-zone `startTimeMs` used by cleanup and the startup canonical-TRIMP gate, so date and instant boundaries cannot diverge when the device zone differs. Checkpoint/resume behavior stays in the sync engine; no math. `execute(recomputeOnly = false, rangeOverride = null, onProgress)`: when `recomputeOnly` (see 1.2.2) delegates to `HealthSyncUseCase.recomputeRange(start, end, onProgress)` instead of `resyncRange`; a non-null `rangeOverride` (R2-CACHE-001, e.g. from `ScoreInvalidation.dependencyClosure`) further narrows that recompute-only start/end, each independently clamped into the resolved retention window with `coerceAtLeast`/`coerceAtMost` (retention may have shrunk between worker enqueue and run time). `rangeOverride` is ignored for a full (non-recomputeOnly) resync, which always covers the whole retention window. The clamp lives in `resolveExecutionRange(recomputeOnly, rangeOverride)` (null for an empty range), which `execute` and `HealthResyncWorker`'s recalc diagnostics share. `executeTrainingReadinessProjection(config)` resolves the same retention window under `HealthMutationCoordinator.withMutation` and delegates only to the retained-summary projection use case: no Health Connect, raw DAO, TRIMP, load-EMA, or fatigue work. |
| `HealthResyncWorker`          | `app/src/main/kotlin/app/readylytics/health/workers/HealthResyncWorker.kt`              | Before resolving its lazy `HistoricalRecomputeOrchestrator` or lazy `ForegroundSyncController`, it requires `DatabaseReadiness.Ready`; otherwise it retries without opening Room or constructing the controller graph. Once ready, this `@HiltWorker` durable foreground service (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`) parses its input data into one `HistoricalRecomputeRequest`, runs the orchestrator, emits `WorkInfo` progress (`setProgressAsync`), posts a determinate "day X of Y" notification, and bridges progress to `ForegroundSyncController`. It holds no recompute logic. `COMPLETED` maps to `Result.success()`; `RETRY`, a timeout or an unexpected exception maps to `Result.retry()`; a confirmed permission failure ends with `Result.success()` and reports `onBackgroundRecalcFinished(false)`: retrying would loop, and `Result.failure()` would also cancel the recompute-only requests queued behind it, which need no Health Connect access; cancellation is rethrown. Checkpoints remain available for a new sync after access is restored. Input data: the boolean `KEY_RECOMPUTE_ONLY` flag (default `false`, see 1.2.2); **R2-CACHE-001:** the optional `KEY_RECOMPUTE_START_EPOCH_DAY`/`KEY_RECOMPUTE_END_EPOCH_DAY` range (absent, or a negative start, means full history) or `KEY_PENDING_TICKETS_ONLY` (pending dirty tickets only), on the same unique `RESYNC_WORK_NAME` worker with no new work name or progress channel; `KEY_TRIGGER`/`KEY_TRIGGER_DETAIL`; and `KEY_RECOMPUTE_MODE`, which selects the parameter-only `TRAINING_READINESS` branch (with its immutable S/w input) or the selected-workout repair. |
| `HistoricalRecomputeOrchestrator` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRecomputeOrchestrator.kt` | Decides what a background recompute covers and what is persisted afterwards, with no WorkManager dependency; `HealthResyncWorker` is its only caller. **Recompute:** drops expired dirty ranges, then runs `FullHistoricalResyncUseCase.execute(recomputeOnly, rangeOverride, runId)`. A recompute-only request always states its `RecomputeScope`: `FullHistory` covers every retained day even while dirty tickets are pending (writing each day also completes its tickets), `PendingTickets` loops over the pending tickets' span until none are left or a pass makes no progress and does nothing when none are pending, and `Range` covers the given days. On success **and** full coverage, `persistPostRecomputeState()` records what the run applied, from the preferences read before it started, so a setting changed mid-run is not marked as applied: it bumps a stale `UserPreferences.scoringVersion` and stores the sleep scoring inputs as `last_recalc_*`. Coverage is `coversRetainedHistory(recomputeOnly, rangeOverride, prefs, today)` -- true for a full resync or a full-history recompute-only pass, false for one bounded to a range that does not span the retained window, evaluated with `today` resolved from an injected `Clock` in `prefs.scoringZone()`, see §1.2. `discardExpiredDirtyRanges` and selected-workout repair likewise evaluate scoring-zone dates through the injected clock. **Training Readiness projection:** advances applied S/w only after its single projection transaction commits; failure retries with prior scores and applied preferences intact and does not call `persistPostRecomputeState()`. **Recalc diagnostics:** the normal branch also drops retired aging tickets (`DirtyRangeStore.discardRetiredAgingTickets()`), then — before running, so a killed run is still attributed — hands the request's trigger and detail to the `RecalcDiagnosticRecorder` port (`app` implements it as `RecalcDiagnosticRecorderImpl`), which resolves the exact range via `FullHistoricalResyncUseCase.resolveExecutionRange` only for `RecalcTrigger.isUnexpected` triggers and, when it exceeds `LARGE_RECALC_THRESHOLD_DAYS` (3), appends a `formatRecalcDiagnostic` entry (trigger, detail, mode, range, pending tickets with reasons — dates/counts only, no health values) to `RecalcDiagnosticStore`. Best effort; never fails the run. |
| `DatabaseMigrationWorker` / `DatabaseMigrationController` | `app/src/main/kotlin/app/readylytics/health/workers/DatabaseMigrationWorker.kt`; `app/src/main/kotlin/app/readylytics/health/domain/migration/DatabaseMigrationController.kt` (interface); `app/src/main/kotlin/app/readylytics/health/workers/DatabaseMigrationControllerImpl.kt` | The required external v7 migration runs as its own non-expedited unique one-time foreground work (`database_v7_migration`, `ExistingWorkPolicy.KEEP`, exponential backoff, `FOREGROUND_SERVICE_TYPE_DATA_SYNC`). It publishes phase and copied/total-row `WorkInfo` progress through a migration-specific notification/channel; insufficient-space bytes are terminal failure output, ordinary migration failure retries, and cancellation is rethrown. The controller combines the pre-Room readiness inspection with this unique-work progress in a `StateFlow`; migration progress is deliberately separate from historical health-resync progress. |
| `MainActivity` / `HealthDashboardApplication` startup gate | `app/src/main/kotlin/app/readylytics/health/MainActivity.kt`; `app/src/main/kotlin/app/readylytics/health/HealthDashboardApplication.kt`; `app/src/main/kotlin/app/readylytics/health/DatabaseReadyStartupInitializer.kt` | Both entry points observe the domain-facing `DatabaseMigrationController` before resolving Room-backed graphs. `MainActivity` holds the splash while readiness is `Checking` (bounded by `SPLASH_MAX_WAIT_MS`), then renders a blocking Material 3 migration screen for every non-ready state through the dependency-free `DatabaseReadinessTheme`, starts/resumes required migration once from `LaunchedEffect`, and creates the preference-backed `ThemeViewModel`, `SyncViewModel`, or resolves the lazy `LocalRestoreManager` only in the `Ready` branch. The application injects `BackfillHistoricalBaselinesUseCase`, and the broad `SettingsRepository` as `dagger.Lazy`; the settings graph itself is Room-free (`DevicePreferences` holds the Room-backed `HealthDeviceLookup` as `dagger.Lazy`), so `PreferencesPrewarmer` and worker construction may read preferences before the database is ready; the initializer still resolves all three lazies only after `DatabaseReadiness.Ready`. An `AtomicBoolean`-guarded initializer then runs baseline backfill under `HealthMutationCoordinator.withMutation` and schedules backup, birthday, and cleanup work exactly once per completed process initialization. After the TRIMP defaults preference migration, the initializer independently checks the recompute gates even if that migration throws; its failure is logged but cannot suppress healing. It enqueues at most one durable background recompute (`WorkerScheduler.scheduleResyncWorker(recomputeOnly = true)`) when `storedScoringVersion < CURRENT_SCORING_VERSION`, retained workout data still has unbackfilled canonical TRIMP (`WorkoutTrimpBackfillStatus`), or pending dirty tickets remain, in that trigger priority order. The worker owns convergence and the version bump. Scoring version 4 uses this ordinary retained walk-forward—not the parameter-only projection branch—so existing v17 rows rebuild Residual Fatigue chronologically and receive default projections. Only successful worker completion records version 4/applied defaults. The backfill gate uses the same stored-scoring-zone instant as cleanup and the worker's recompute start, never device/system midnight. Periodic sync is scheduled at the stored interval only when `backgroundSyncEnabled`; otherwise its unique work is cancelled. An ordinary incomplete initialization resets the guard and returns a retryable status; the application coordinator retries at bounded 500 ms / 2 s / 8 s delays while the current readiness remains Ready, without depending on another equal `StateFlow` emission. `collectLatest` cancels that retry chain as soon as readiness changes; cancellation resets the guard and is always rethrown. A v5/v6 database therefore cannot be opened indirectly by normal startup while the external migration owns the file. |
| `WorkerScheduler`             | `core/model/src/main/kotlin/app/readylytics/health/core/model/workers/WorkerScheduler.kt`                 | Enqueues unique work. `scheduleDatabaseMigration()` owns the distinct v7 migration chain described above. `scheduleResyncWorker(recomputeOnly = false, scope = RecomputeScope.FullHistory)` uses the shared `RESYNC_WORK_NAME` chain, expedited execution, and exponential backoff; every full resync picks its policy in `fullResyncPolicy(trigger)`: it appends behind recompute-only work, which reads nothing from Health Connect and so cannot stand in for it, and keeps a full resync that is running or queued (full resyncs carry the tag `full_resync`). When the user asked for it (`FIRST_SYNC`, `USER_RESYNC`), one that waits out a retry delay is replaced and so restarts at once; recompute-only settings requests use `ExistingWorkPolicy.APPEND_OR_REPLACE` to append a durable successor. The request type is passed through as `KEY_RECOMPUTE_ONLY` input data (see 1.2.2). **R2-CACHE-001:** `scope` travels as input data: `PendingTickets` as `KEY_PENDING_TICKETS_ONLY`, `Range` as epoch days (`KEY_RECOMPUTE_START_EPOCH_DAY`/`KEY_RECOMPUTE_END_EPOCH_DAY`), and neither key means `FullHistory`, which is also how work queued by an older version is read. Only the `STARTUP_PENDING_DIRTY` gate requests `PendingTickets`; only `RecomputeTodayUseCase`'s maintenance fallback requests a `Range` (one day). `trigger: RecalcTrigger` (default `SETTINGS_CHANGE`) and optional `triggerDetail` are written as `KEY_TRIGGER`/`KEY_TRIGGER_DETAIL` input data (detail capped at 1,000 chars) for `RecalcDiagnosticRecorder`; callers: startup gate (`STARTUP_SCORING_VERSION`/`STARTUP_TRIMP_BACKFILL`/`STARTUP_PENDING_DIRTY`), `PeriodicHealthSyncWorker` (`PERIODIC_SYNC_ESCALATION`), `ForegroundSyncController` (`FOREGROUND_SYNC_ESCALATION`, `CATCH_UP_CAP`), Settings resync (`USER_RESYNC`), first sync (`FIRST_SYNC`). Multiple rapid settings changes may create redundant local passes, but the newest preferences are eventually captured without adding a second work name or progress channel. `scheduleTrainingReadinessRecompute(config)` captures immutable S/w in a `TRAINING_READINESS` request on the same unique chain with `APPEND_OR_REPLACE`; it adds no new work name or progress channel. Also provides `cancelResyncWorker()`; `schedulePeriodicSync(intervalMinutes)` (`PERIODIC_SYNC_WORK_NAME`, `ExistingPeriodicWorkPolicy.UPDATE`, exponential backoff, requires battery not low but no charging or device-idle constraint) + `cancelPeriodicSync()`; and backup / birthday / data-cleanup workers. |
| `PeriodicHealthSyncWorker`    | `app/src/main/kotlin/app/readylytics/health/workers/PeriodicHealthSyncWorker.kt`        | "Background Sync" toggle in Settings. Before resolving its lazy Room-backed `HealthSyncUseCase` or lazy `ForegroundSyncController`, it requires `DatabaseReadiness.Ready`; otherwise it retries without opening Room or constructing the controller graph. Once ready, this `@HiltWorker` periodic **standard (non-foreground) worker** calls `HealthSyncUseCase.sync(windowDays = 2)` (shares `HealthMutationCoordinator` with the other two flows), bridges progress to `ForegroundSyncController`, shows/dismisses a silent transient notification (`SyncNotifications.BACKGROUND_SYNC_CHANNEL_ID`) via `NotificationManagerCompat` directly — no `setForeground()`, since `READ_HEALTH_DATA_IN_BACKGROUND` already permits background HC reads and starting a foreground service from a periodic background worker risks `ForegroundServiceStartNotAllowedException` on API 34+. Ordinary failures return `Result.retry()`; `REQUIRES_HISTORICAL_RESYNC` enqueues `WorkerScheduler.scheduleResyncWorker()` and finishes successfully so durable catch-up runs once without periodic retry churn. |
| `LocalBackupWorker`           | `app/src/main/kotlin/app/readylytics/health/workers/LocalBackupWorker.kt`                | Before resolving its lazy `BackupService` port (implemented by `LocalBackupServiceImpl` over the Room-backed `LocalBackupManager`), it requires `DatabaseReadiness.Ready`; otherwise it retries without opening Room. Ready runs preserve the existing local encrypted backup result mapping. Backups stage directly into a private encrypted ZIP (`cacheDir/backup-staging/`) under an operation UUID via `BackupSnapshotExporter` while holding the P2 maintenance gate (`HealthMutationCoordinator.withMaintenance`) to freeze a coherent logical generation without intermediate plaintext JSON. `BackupStreamWriter` captures pre-admitted preferences, layouts, and `BackupSnapshotIdentity` and streams `health_source_records` via keyset pagination (`pageAfter`). Publication read-back and inventory validation using `RestoreInventoryValidator` are completed before SAF export and pruning existing archives from the active store, retaining prior recovery points on failure. Orphan staging files are cleared on startup by `CachePrune` / `DatabaseReadyStartupInitializer`. |
| `DataCleanupWorker`           | `app/src/main/kotlin/app/readylytics/health/workers/DataCleanupWorker.kt`               | Daily retention enforcement; before resolving its lazy `RetentionCleaner` port (implemented by `RetentionCleanup`), it requires `DatabaseReadiness.Ready` and retries without opening Room otherwise. Cutoff is `RetentionBounds.resolveHistoricalWindow(prefs).startTimeMs`, exposed via `resolveRetentionCutoffMs`: scoring-zone midnight shared with resync/startup, never device-zone midnight. No-op when retention is disabled. **Aging never invalidates retained summaries:** a non-empty deletion is only logged; it enqueues no recompute (and `RetentionCleanup` journals no dirty work). Each retained day was scored and its baselines frozen while the older data still existed, so recomputing it would only drop inputs — the former R2-CACHE-001 fan-out re-ran an ~84-day recompute every night the cutoff advanced. |
| `DataRollupWorker`            | `app/src/main/kotlin/app/readylytics/health/workers/DataRollupWorker.kt`                | Daily hot→warm rollup; before resolving its lazy `HotTierRollup` port it requires `DatabaseReadiness.Ready` and retries without opening Room otherwise. Resolves the 90-day `RetentionBounds.resolveHotTierCutoffMs()` and delegates to that port (implemented by `DataRollupManager`). `Result.retry()` on transient failure. **Aging never invalidates retained summaries:** a non-empty rollup is only logged; it enqueues no recompute (and `DataRollupManager` journals no dirty work). Retained days were already scored from the full-resolution raw samples; re-deriving them from the warm-tier approximation would only lose accuracy, and the former R2-CACHE-001 fan-out re-ran an ~84-day recompute every night the 90-day boundary advanced. |
| `DataRollupManager`           | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/DataRollupManager.kt`  | Downsamples plausibility-filtered raw `heart_rate_records` older than the cutoff into `hr_minute_buckets` (min/max/avg/count plus a p5/p25/p50/p75/p95 percentile sketch, computed in Kotlin via `MinuteBucketAggregator` since SQLite has no `PERCENTILE_CONT`), then delegates the visibility switch to `MinuteCoveragePublisher` and deletes the consumed raw rows, day-chunked (R2-DB-004, OD-1). **PERF-003 (Task 8):** within a day chunk, `MinuteRollupStreamer` streams `HeartRateDao.pagePlausibleSamplesForRollup` as keyset pages (`SAMPLE_PAGE_SIZE` = 5,000 rows) *outside any transaction*, holding back each page's trailing (possibly incomplete) minute until a later sample proves it closed, and hands the manager bounded groups of at most `GROUP_MINUTE_BUDGET` (60) *complete* minutes at a time — a group boundary can therefore never split a minute (the DB-002 defect class). Percentile/histogram aggregation (`aggregateIntoMinuteBuckets`) runs in Kotlin on that group, outside any writer transaction; only the actual publish + delete for that one group run inside a short transaction. `nextGeneration()` is captured once per GROUP, not once per day: `MinuteCoveragePublisher.publish` re-validates it inside that group's own transaction, so a concurrent source mutation (`SourceGenerationConflictException`) aborts only the group being published, never groups already committed earlier in the pass. The manager catches that exception, logs, and stops the whole pass cleanly (not a crash) — the next scheduled rollup retries the remaining groups idempotently. Because `aggregateIntoMinuteBuckets` sorts each minute's own BPM values before computing avg/percentiles, bucket output depends only on which samples share a minute, never on how many pages/groups a run was split into, so chunked and heavily-paged runs produce byte-identical buckets to a single-pass run. A minute whose only raw rows are implausible never forms a group (filtered by the same predicate the paged query shares with the old single-pass query); a conditional, day-scoped sweep at the end of a day chunk (skipped once nothing remains, so a clean day chunk opens exactly one transaction per group) still removes those stragglers, matching the old single-pass rollup's unconditional whole-day delete. Per complete minute it writes one `minute_coverage` row (`WARM`/`SOURCE_BACKED` at the current `sourceGeneration`) plus one `hr_source_minute_contributions` row per contributing `sourceRecordRef`, carrying that source's `bpmHistogram` (integer BPM frequency table), first/last observed sample timestamps and device. Contributions are **superseded, not immutable**: `generation` is part of their primary key, so the publisher deletes every prior generation's contributions AND bucket slices for exactly the minutes it republishes, inside the same transaction as the insert -- a minute can never be visible with two generations or two qualities. Re-publishing a minute re-derives it from the raw rows still present; the superseded generation's histogram evidence is discarded (same semantics the pre-WP-17 `upsertBuckets` REPLACE already had), so recovering a full minute needs an authorized complete refresh, not a rollup. **OD-1 (recorded decision, see the Phase-0/1 index decision ledger):** legacy warm rows stay approximate/unknown and only a complete authorized interval refresh may replace them -- so a minute whose coverage is still `LEGACY_UNKNOWN` is *quarantined* by an ordinary rollup: its coverage and legacy buckets are left untouched, no contributions are written for it, and its raw rows are deliberately NOT deleted (`HeartRateDao.deleteConsumedSamplesInRange` excludes those minutes) so the evidence survives until an authorized refresh. Consequence: for such a pre-existing overlap the hot tier keeps rows older than the cutoff; readers must prefer the published warm coverage and never concatenate both — enforced by `AuthoritativeHeartRateReader`, the single owner of that predicate (see "One tier and one generation per minute" in §1). The day-chunk cursor therefore advances on `max(dayEnd, nextEarliest)` rather than relying on deletion for progress. Generation is only advanced when a group has publishable minutes. **WP-17:** aligns the cutoff to `completeMinuteCutoff(cutoffMs)` to ensure partial minutes are never downsampled or deleted. `rollupExpiredHotTier` returns the `ScoreInvalidation.AffectedRange?` it actually touched (min/max dates of every rolled-up raw sample, merged across day-chunks and groups), or `null` on a no-op run — informational (logging) only. It writes no `dirty_ranges` ticket (the retired `HOT_TIER_ROLLUP` reason); the per-group generation capture/validation is kept as the concurrent-writer guard. |
| `MinuteCoveragePublisher`     | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/MinuteCoveragePublisher.kt` | WP-17 Step 3/4 visibility switch for one complete minute/coverage unit. **Runs inside the caller's transaction and never opens its own**, so assembling the unit, switching visibility and consuming the raw evidence commit or abort together (proven by `MinuteCoveragePublicationTest`'s throw-before-commit / close-and-reopen case). In order: re-checks the captured `sourceGeneration` (typed `SourceGenerationConflictException` on drift), drops requested minutes whose coverage is still `LEGACY_UNKNOWN` and reports them as quarantined, deletes the superseded contributions and bucket slices of exactly the minutes it republishes (chunked `IN` on the minute keys, bounded to 500 so SQLite's variable limit is never approached), installs the new contributions and bucket projections, switches `minute_coverage`, then appends the P2 dirty range. Production callers are `DataRollupManager` (hot→warm rollup) and `WarmTierRelinker` (WP-17 Step 4 full-range relink, which republishes a re-keyed projection at the minute's existing `visibleGeneration` because the underlying evidence is unchanged). A complete authorized refresh of legacy minutes remains the third intended caller. |
| `AuthoritativeHeartRateReader` | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/AuthoritativeHeartRateReader.kt` | WP-17 Step 3 single owner of the hot-versus-warm tier-visibility predicate. Read-only, opens no transaction of its own. Returns `AuthoritativeHrRange(rawSamples, warmBuckets)` — two collections guaranteed to describe **disjoint minutes**, plus `mergedSamples()`, which is what a consumer wanting "every sample in this window" must call (`rawSamples` alone is empty by design for a warm-covered minute; the merge reconstructs each visible bucket into raw-shaped rows keeping that bucket's own `recordType`/`sessionId`/`deviceName`) — plus session-scoped and minute-projection helpers (`sleepProjectionForSessions`, `sleepSamplesForSession`, `warmSessionSamples`, `minuteBuckets`, `rawByTypeInRange`, `minBpmInRange`) and `legacyApproximateMinutes(start, end)` for reporting how much of a window only an authorized complete refresh can repair. Backed by the mirrored `HeartRateDao.getVisible*` / `MinuteBucketDao.getVisible*` queries. Consumers are `HeartRateRepositoryImpl`, `ScoringHistoryRepositoryImpl`, `ScoringHeartRateDataLoader` and `SessionLinkReconcilerImpl` — public callers keep going through the existing repository interfaces. |
| `WarmTierRelinker`            | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/WarmTierRelinker.kt` | WP-17 Step 4 full-range warm relink, called once per reconcile by `SessionLinkReconcilerImpl`. Walks covered minutes in day-chunks (each chunk one transaction; cursor advances via `MinuteCoverageSelectionDao.nextCoveredMinuteAtOrAfter`, a rowid seek, so uncovered history is skipped rather than walked), re-derives each `SOURCE_BACKED` minute's `(recordType, sessionId, deviceName)` slices from `reconstructEvidence()` + unchanged `SessionLinker`, re-aggregates via `MinuteBucketAggregator`, and republishes only changed minutes through `MinuteCoveragePublisher`. A uniform-minute fast path (whole minute inside one session, stored keys already match, stored sample count still equals the remaining evidence count) skips reconstruction entirely — the count comparison is what makes a *partial* source deletion converge. Retires minutes with no remaining evidence (buckets + coverage + every generation's contributions dropped together, so no orphan rows survive in `hr_source_minute_contributions`). Leaves `LEGACY_UNKNOWN` minutes untouched, and treats an unreadable `bpmHistogram` *or* an empty derivation as unresolved (preserved as-is and counted, never published as a guess; typed `BpmHistogramFormatException` is logged, never fatal to the pass). Returns `WarmRelinkOutcome(inspected, republished, retired, unresolvedLegacy, unresolvedEvidence)`, which `SessionLinkReconcilerImpl` logs once per reconcile. Cooperative (`ensureActive()`/`yield()` per chunk). |
| `HeartRateRefreshStagingStore`| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/HeartRateRefreshStagingStore.kt` | WP-17 Step 4 staging contract for an in-flight authorized refresh, covered by publication and storage-cost tests; no production refresh path currently invokes it. `stage(runId, sourceId, metadata, samples)` replaces that staged parent's rows in one transaction: the metadata row is written with `payloadComplete = false`, the children are inserted, then the metadata row is rewritten with the **caller's own** `payloadComplete` — so a crash mid-insert can never leave a partial payload marked complete, and a payload the caller knows to be partial stays incomplete. Staged rows live in `staged_hr_sources`/`staged_hr_samples`, keyed textually by `(runId, sourceId)` with no FK into `health_source_records` (staging must never mutate live authoritative metadata just to obtain one). An empty complete parent keeps its metadata row. Staged work is durable operational state and grants no prune or visibility authority by itself; it is excluded from exported health data, and dirty work is regenerated on restore. |
| `BpmHistogram`                | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/BpmHistogram.kt` | Versioned (`v1:`) integer-frequency encoding of one source's plausible BPM samples for one minute, stored in `hr_source_minute_contributions.bpmHistogram`. Lossless frequency table, never a merge of percentile sketches: count/sum/average/min/max and percentiles all derive from the bins. `percentile(p)` reuses `PercentileUtils.weightedPercentileR7`, the weighted form of the R-type-7 interpolating `List<Int>.percentile` that `MinuteBucketAggregator` already writes into `p5Bpm..p95Bpm` — so reading a minute's percentiles back out of the histogram reproduces the stored warm-tier numbers instead of shifting a scoring input (equivalence asserted in `BpmHistogramTest`). `decode` raises the typed `BpmHistogramFormatException` for malformed payloads, out-of-domain BPM or negative counts. |
| `RetentionCleanup`            | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/RetentionCleanup.kt`             | Executes deletions of data strictly older than the cutoff across all 13 sensitive tables. **DB-002:** `heart_rate_records` and `hrv_records` (the two high-volume tables) are deleted via `deleteBeforeTimestampBatch`, each call bounded to 10,000 rows and run in its own transaction, looping until a batch returns fewer than 10,000 deletes — so a large first-time cleanup opens many bounded transactions instead of one unbounded delete/WAL growth spike, and a killed worker mid-loop leaves already-deleted rows deleted (idempotent restart: `WHERE timestampMs < cutoff` simply matches fewer rows next time). The remaining 11 low-volume tables (`sleep_sessions`, `hr_minute_buckets`, `workout_records`, `daily_summaries`, `weight_records`, `body_fat_records`, `blood_pressure_records`, `oxygen_saturation_records`, `body_temperature_records`, `step_records`, `vo2_max_records`) are deleted together in one single transaction, as before. `deleteBefore` journals no dirty work and does not bump the source generation (the retired `RETENTION_CLEANUP` reason; it already runs under the `HealthMutationCoordinator` mutation). It returns — for logging only — the `ScoreInvalidation.AffectedRange?` it actually touched — the earliest pre-deletion timestamp across `heart_rate_records`/`hr_minute_buckets` (the two sources that feed the scoring walk-forward and change size with the rolling cutoff) through `cutoffMs`, read before deletion — or `null` when nothing was older than the cutoff. **PERF-003 (Task 9):** after every raw-row batch above has committed for the run — never before, so a source whose only children were deleted this same run is judged against the post-deletion state — calls `SourceMetadataGc.collect(daos.sourceRecordDao)` unconditionally (even on an otherwise no-op run, since orphans can also be left behind by other deletion paths, e.g. `SourceRecordDao.deleteBySourceRecordId`'s WP-17/OD-1 handling). `SourceMetadataGc` (`core/database/.../SourceMetadataGc.kt`) pages `SourceRecordDao.pageUnreferencedSourceIds` (keyset on `id`, `PAGE_SIZE` = 500, well under the 999 SQLite bound variable limit) and deletes each page via `deleteSourcesByRefs`, bounded to `LIMIT_PER_RUN` = 10,000 rows/run and cooperative (`ensureActive()`/`yield()` per page) like the batches above. A `health_source_records` row is deleted only when **both** halves of the safety rule hold. **(1) Eligible record type:** `+recordType IN ('HEART_RATE', 'HRV')` — an allowlist, not a denylist; the unary `+` hints the planner to prefer the `id > :afterRef` rowid keyset scan over `index_health_source_records_recordType_metadataState_recordStartMs`, since on an un-ANALYZE'd production DB SQLite otherwise picks that index for an un-hinted `recordType IN (...)` and loses the keyset page (see `Phase2QueryPlanTest.sourceGcCandidatePageDoesNotScanChildTables`). `health_source_records` stores two semantically different kinds of row: for HR/HRV the row is a *derived index* over raw children in `heart_rate_records`/`hrv_records`, but `RoomHealthChangeIngestionStore.persistIntervalEnrichment` also writes `DISTANCE`/`ELEVATION_GAINED` interval sources here (via `SourceRecordDao.upsertIntervalSourceRecord`, `metadataState = 'AUTHORITATIVE'`) where the row **is** the record — it carries the interval's own `recordStartMs`/`recordEndExclusiveMs`/`originPackage`/`lastModifiedMs` and has no children in any table, so every reference check in (2) would trivially pass for it. Collecting one would permanently erase primary data and break `HealthChangeIngestionStore.getIntervalSource`, which `HealthChangeSynchronizerImpl` and `WorkoutEnrichmentRefresher` use to resolve a distance/elevation record's *previous* range when Health Connect reports an update or delete — losing it means a corrected or deleted workout distance silently never marks its dates dirty. Because it is an allowlist, a future record type defaults to kept, never to collectable. **(2) Unreferenced:** zero rows in `heart_rate_records`, zero in `hrv_records`, zero in `hr_source_minute_contributions`, and named by neither in-flight staging table (`staged_hr_sources`, `scan_seen_ids`) — the same identity a backup export walks, so this predicate is exactly what keeps an export FK-complete. Deliberately conservative (any doubt keeps the row); `heart_rate_records`/`hrv_records` also carry `ON DELETE CASCADE` and `hr_source_minute_contributions` carries `ON DELETE RESTRICT` back to `health_source_records.id` as a schema-level backstop if the predicate were ever wrong. Collected counts are logged (counts only, no identifiers) but never fold into `totalDeleted`/the returned `AffectedRange`. Runs inside the same `HealthMutationCoordinator` mutation the rest of `deleteBefore` holds, which is the same coordinator sync/resync (`HealthSyncUseCase`) and backup export/restore acquire before touching Room — so GC can never observe a staging row or backup read mid-write from those flows. |
| `ScoreInvalidation`           | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/ScoreInvalidation.kt`             | Pure Kotlin, zero Android dependencies. `AffectedRange(start, endInclusive)` plus `dependencyClosure(changed, reason, retentionStart, today)` as the sole exported score dependency horizon, propagating modifications to the entire retained suffix up through today (or bounding to 30 days for `RECOMMENDATION_EXAMPLES`). The former 84-day `affectedRange` horizon was removed (CACHE-103); `MAX_DEPENDENT_WINDOW_DAYS` (84 — the longest scoring lookback: the 84-day TRIMP fetch window) is kept solely as a lookback depth guard to assert no scoring lookback grows past it. A depth-guard test enumerates every scoring lookback constant (`ACUTE_DAYS`, `CHRONIC_DAYS`, `BASELINE_DAYS`, `HRV_SIGMA_WINDOW_DAYS`, `CIRCADIAN_CONSISTENCY_WINDOW_DAYS`, `MATURE_DATA_TENURE_DAYS`, the 84-day TRIMP fetch) and fails the build if any exceeds `MAX_DEPENDENT_WINDOW_DAYS`. **Task 5:** also `exampleFanOutRange(correctionDate, today, retentionStart)` — a second, additive dependency (`EXAMPLE_SELECTION_LOOKBACK_DAYS` = 30, its own depth-guard against `MAX_DEPENDENT_WINDOW_DAYS`) for recommendation-example eligibility (§2.11.3/§1.2's correction-fan-out paragraph), bounding `[correctionDate, correctionDate + 30]` to `[retentionStart, today]`. Wired into `DailySyncWindow.resolveInlineOldestTargetDay`, merged alongside the naive out-of-window-affected-date floor. |
| `RetentionBounds`             | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/RetentionBounds.kt`             | Single source of truth for retention→date/instant math. `resolveHistoricalWindow(prefs, now)` derives `endDate` in `prefs.scoringZone()`, then enabled → `startDate = endDate − retentionDays`, disabled → `endDate − ABSOLUTE_MAX_DAYS` (3650 / 10y), and binds that date to scoring-zone midnight as `startTimeMs`. Inclusion is `workout.startTime >= startTimeMs`; cleanup deletes the complementary `< startTimeMs` set. Also owns the fixed 90-day hot/warm boundary (`HOT_TIER_WINDOW_DAYS`, `resolveHotTierCutoffMs`). |
| `RoomTransactionRunner`       | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/RoomTransactionRunner.kt`        | Wraps `HealthDatabase.withTransaction { … }`. Ingestion commits parent/low-volume records together, then HR and HRV in bounded 500-row transactions with cancellation checks between batches. A failed window may contain partial new upserts, but never deletes prior valid rows; its unchanged checkpoint causes an idempotent replay. Also wraps the sync/resync walk-forward recompute via `DailyRecomputeSupport`. |
| `HealthChangeSynchronizer`    | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthChangeSynchronizer.kt`    | Reconciles differential Health Connect Changes API responses (upsertions and deletions) incrementally during daily/foreground sync. As of R2-ARCH-002, this path shares the same persistence boundary as the bulk/resync path (`HealthIngestionCoordinator`), split across two ports to keep both under detekt's function-count limit — `HealthChangeSynchronizerImpl` holds no DAO reference and no `Context`; it persists via `HealthIngestionStore` (`persist`/`replaceHeartRateSources`/`replaceHrvSources`) and resolves per-page delete/date-lookup via the batched `HealthChangeIngestionStore.affectedDatesForRecords`/`deleteRecords` (Task 5; the earlier per-record singular pair has been removed, having had zero remaining production callers), session linkage via `HealthChangeIngestionStore.sessionSpansOverlapping` (hoisted once per changes page, R2-HC-003), and provisional workout metrics via `HealthChangeIngestionStore.heartRateSamplesForMetrics`. HR/HRV/exercise upserts resolve real overlapping sleep/workout session spans and, for exercise, real stored HR samples, so a changes-path row is link/metric-correct at write time rather than only after the next `DailySyncUseCase` reconcile pass (HC-004). For an upsertion from a non-selected device, it reads the stored record's affected dates before deleting that record for every data type, including `EXERCISE`; this removes an excluded workout and its route rows through Room's delete cascade. A matching `EXERCISE` upsertion instead uses `persistPreparedWorkouts` without pre-delete, preserving `modelTrimp` and the coalesced route, distance, and elevation state. A matching `HEART_RATE`/`HRV` upsertion is likewise not pre-deleted: `replaceHeartRateSources`/`replaceHrvSources` replace the source in place (same contract as the resync path), so an unchanged re-report journals nothing and a real change journals exactly one `AUTHORITATIVE_SOURCE_REPLACEMENT` ticket with closure `[D, today]`. `DeletionChange` continues to delete every type. The synchronizer returns candidate next tokens but never persists them; the daily-sync flow (`DailySyncUseCase`) commits them only after requested-window ingest, reconciliation, step fetch, and scoring all succeed. Changes older than the requested scoring window leave tokens uncommitted and return `REQUIRES_HISTORICAL_RESYNC`, routing correction through the durable worker without widening foreground scoring. **H3/WP-08:** `HealthDataType.VO2_MAX` participates in this same generic per-type loop (`recordClassesFor` maps it to `Vo2MaxRecord::class`, `upsertRecord` dispatches to `upsertVo2Max`) with no special-casing in `applyPendingChanges`/`captureChangesTokens`. Unlike the composite-id-keyed vitals (weight/body fat/blood pressure/SpO2/body temperature, `id = "${hcId}_${timestampMs}"`), VO2 max keeps its raw stable HC id as the Room primary key, so `RoomHealthChangeIngestionStore.affectedDatesForRecords`/`deleteRecords` resolve and delete it via a direct `Vo2MaxRecordDao.getByIds`/`deleteByIds` batch lookup rather than the `getBySourceRecordIds` exact-match pattern the composite-id-keyed vitals above use; the pre-delete timestamp read (before the batch delete) is what feeds the existing P2 dirty-range journal (`deleteRecordsAndJournal`), unchanged. **H4/WP-08 (OD-4 gate):** Tracks distance (`DISTANCE`) and elevation gained (`ELEVATION_GAINED`) interval changes via independent ingestion tokens (`IngestionTokenType`), bootstrapping tokens on first authorized run without resync, carrying candidates through the explicit `CapturedChangeTokens`/`HealthChangeSyncOutcome.nextIntervalTokens` value-object model (Task 8; see the H4/WP-08 OD-4 gate section below for the full token-lifecycle detail -- there is no mutable "staged tokens" collection), and delegating workout enrichment refreshes to `WorkoutEnrichmentRefresher` outside transactions with atomic persistence via `persistIntervalEnrichment`. |
| `HealthChangeTokenStore`      | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/HealthChangeTokenStore.kt`      | Atomically stores differential Changes Tokens per Health Connect data type after derived summaries are durable. Supports token suspension (`suspendType`, `isSuspended`) on permission denial/revocation, which clears the revoked token and flags the type as suspended to avoid full-resync loops while preserving existing records until re-grant. Because a cleared token forces a full historical resync on re-grant, `HealthChangeSynchronizerImpl` suspends a type **only** when its read permission is absent from `getGrantedPermissions()`. A `SecurityException` from `getChanges` for a type that is still listed as granted (e.g. Health Connect refusing a read while the app is backgrounded) skips that type for the run and keeps its token. A failed `getGrantedPermissions()` lookup fails the whole sync (caller retries) instead of reading as "nothing granted", which used to suspend every token and turn the next sync into a full resync. Replayed pages are safe because Room ingestion is idempotent by HC record ID. |
| `ResyncCheckpointStore`       | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/ResyncCheckpointStore.kt`       | Stores the resumable resync checkpoint: fixed range, current phase (`INGEST` / `PRUNE` / `RECONCILE` / `RECOMPUTE`), next date, selection identity, token map, optional `chunkDaysOverride` (HC-002: shrunk ingest chunk size), nullable `hrPageToken`/`hrvPageToken` (R2-HC-002: page tokens for resuming streamed sample reads mid-chunk), `completedTypes` (WP-06: set of health data types that completed ingestion and deletion reconciliation across chunks), `completedTypesRecorded` (H1 review fix), and `runIdentity: HistoricalRunIdentity?` (WP-10: protocolVersion = 4 immutable snapshot binding the run to mode, date range, startedAtEpochMs, scoring zone, retention boundary, source selection, algorithm revision, scoringSnapshotJson, and scoringSnapshotId). Matching scoring snapshots resume; changed scoring inputs, retention settings, or older protocols restart recompute at the requested range start. Full resyncs require pre-ingest baseline Changes Tokens and clear only after recompute succeeds and tokens are promoted; local recomputes intentionally persist an empty token map and clear after successful scoring. |
| `ResyncCheckpointStoreImpl`   | `app/src/main/kotlin/app/readylytics/health/data/preferences/ResyncCheckpointStoreImpl.kt` | Proto DataStore implementation of historical-resync checkpoint persistence. `chunk_days_override` (proto field 7, additive) round-trips as `chunkDaysOverride: Int?` — proto `0` (the proto3 default) decodes to domain `null`/"no override"; `hr_page_token` (proto field 8) and `hrv_page_token` (proto field 9) round-trip as nullable strings (blank/unset decodes to `null`, R2-HC-002); `completed_types` (proto field 10, repeated string) round-trips as `completedTypes: Set<HealthDataType>`; `completed_types_recorded` (proto field 11, bool, H1 review fix) round-trips as `completedTypesRecorded: Boolean`; `run_identity` (proto field 12, WP-10) round-trips as `runIdentity: HistoricalRunIdentity?`, encoding/decoding protocol version, run ID, mode, epoch days, zone ID, start timestamp, source selection ID, algorithm revision, scoring snapshot JSON, and scoring snapshot ID. Legacy checkpoints lacking field 12 decode `runIdentity` as `null` and safely restart. |
| `SelectedSourcePruner`        | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/SelectedSourcePruner.kt`        | Executes transactional, device-scoped deletes of records not matching the selected device within the resync date range, using the stored scoring timezone for deterministic day boundaries. `pruneExcludedWorkouts(start, endInclusive, selectedDevice, zoneId)` (WP-17/HC-102) is the retroactive, bounded-page sibling used only by the one-time startup repair below — see that row for why it exists separately from `prune`. |
| `SelectedSourcePrunerImpl`    | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/SelectedSourcePrunerImpl.kt`     | Concrete implementation of `SelectedSourcePruner`. Deletes non-selected-device records within scoring-zone-derived epoch boundaries; ambient device timezone never changes which edge-day records are pruned. `HealthDataType.VO2_MAX` (H3/WP-08) fetches candidates via `Vo2MaxRecordDao.getByTimeRange`, filters by device name in Kotlin, then deletes non-matching rows individually via `deleteById` in a loop (distinct from sibling single-table vitals types which use bulk `deleteRecordsNotMatchingDevice` SQL deletes; VO2 DAO omits the bulk method); `STEPS` remains the sole no-op (its daily totals live in `daily_summaries`, not a per-record table). `pruneExcludedWorkouts` (WP-17/HC-102) cursor-pages `workout_records` not matching the selected device in `WorkoutDao.pageExcludedByDevice` batches of 200 (startTime/id keyset, not offset — a deleted page must not shift the next page's offset), deletes each page's route points (`WorkoutRoutePointDao.deleteForWorkouts`) then the workouts (`WorkoutDao.deleteByIds`) inside one transaction per page, and returns the `ScoreInvalidation.AffectedRange` spanning every deleted workout's date (or `null` if nothing matched). **Fix-round-3:** that same per-page transaction also calls `journalPrunedPage`, which widens the page's dates through `ScoreInvalidation.dependencyClosure(_, Reason.WORKOUT, start, endInclusive)` and durably journals the result as a `dirty_ranges` ticket via `RoomDirtyRangeStore.append` (bumping `HealthMutationStateDao.incrementGeneration()` first, same convention as `SourcePayloadWriter.recordDirtyRange`/`DeletionJournalContext.deleteRecordsAndJournal`) — so each page's delete and its "these dates still need recompute" record commit together, surviving a crash between pages. |
| **Selected-workout repair (WP-17/HC-102)** | `app/src/main/kotlin/app/readylytics/health/DatabaseReadyStartupInitializer.kt`, `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRecomputeOrchestrator.kt` | One-time startup repair for workouts a now-deselected device recorded and this app already imported *before* de-selection pruning existed — `SelectedSourcePruner.prune` only ever runs forward from a new sync/resync window, so such rows were stranded in Room forever until this repair. Gated by the persisted `UserPreferences.selectedWorkoutRepairCompleted` flag (`user_preferences.proto` field 100, deliberately numbered far past the ~13 other fields this phase adds, to avoid collision with sibling in-flight tasks): `DatabaseReadyStartupInitializer.scheduleSelectedWorkoutRepairIfNeeded` enqueues `WorkerScheduler.scheduleSelectedWorkoutRepair()` (new `HealthResyncWorker.KEY_RECOMPUTE_MODE = MODE_SELECTED_WORKOUT_REPAIR` input, same unique `RESYNC_WORK_NAME` chain, `ExistingWorkPolicy.KEEP` so a second cold start before the first repair finishes never double-enqueues) only while the flag is false. The orchestrator's repair-only pass resolves the selected EXERCISE device (`prefs.deviceByDataType[HealthDataType.EXERCISE.name]`; a user who never excluded a device is a zero-cost no-op), runs `SelectedSourcePruner.pruneExcludedWorkouts` inside `HealthMutationCoordinator.withMutation` over `[RetentionBounds.resolveResyncStartDate(prefs, today), today]`, then calls `drainJournaledRepairTickets` and only on success calls `SettingsRepository.updateSelectedWorkoutRepairCompleted(true)`. **Fix-round-3 (durability correction):** the recompute range is no longer derived from this attempt's own live prune result — a review found that path non-idempotent on retry, since a worker killed after the prune's deletes committed but before recompute succeeded would see a *retry's* prune find nothing left to delete (already gone) and report `null`, setting the completed flag true without ever having recomputed. `pruneExcludedWorkouts` now durably journals a `dirty_ranges` ticket per deleted page, atomically with that page's delete (see the `SelectedSourcePrunerImpl` row above); `drainJournaledRepairTickets` drains `DirtyRangeStore.pending()` exactly like `runNormalRecompute`'s own drain loop (recomputing via `FullHistoricalResyncUseCase.execute(recomputeOnly = true, rangeOverride = range)`, zero Health Connect reads, same path SCORE-007 settings changes use) until nothing is pending, stopping immediately (no recompute at all) if nothing was ever journaled. An exception or a failed recompute leaves the flag false so the next cold start retries — correctly this time, because the ticket survives in Room regardless of what that retry's own prune finds. |

### 1.2.1 Session-link reconciliation — chunk-independent determinism

| Component               | Path                                        | Responsibility                                                                                                                                                                                                                                                                                                                                                                                                              |
| :---------------------- | :------------------------------------------ | :-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SessionLinker`         | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/link/SessionLinker.kt`         | Pure function `resolve(sampleMs, sleepSessions, workoutSessions): SampleLink`. Single source of truth for "which session does this HR/HRV sample belong to?" — sleep > workout > resting precedence, ties on overlapping spans broken by earliest `(startTime, id)`. Mathematically equivalent to the forward-pointer logic in `HeartRateMapper`/`HrvMapper` for ascending-sorted samples. Kept as the single-lookup reference implementation (used where span lists are small, e.g. HC-004 changes-path linking) and as `SessionLinkSweep`'s correctness oracle. |
| `SessionLinkSweep`      | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/link/SessionLinkSweep.kt`      | PERF-001: stateful sweep-line equivalent of `SessionLinker.resolve` for samples visited in non-decreasing `sampleMs` order (exactly the order Room's `getKeysetPage` ascending `(timestampMs, id)` pagination delivers). Each span enters and leaves a small per-type active window at most once across a full sweep, so a full-history reconcile runs in roughly O(samples + sessions) instead of `SessionLinker`'s O(samples × sessions) — the dominant CPU cost of a multi-year resync before this change. |
| `SessionLinkReconciler` | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/link/SessionLinkReconciler.kt` | Domain-side reconcile port. Data implementation (`core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/SessionLinkReconcilerImpl.kt`) runs post-ingestion **once per `resyncRange` call** (not per chunk): loads the complete sleep + workout session spans for `[start - 1 day, end]`, builds one `SessionLinkSweep` per HR/HRV pass, re-tags every row in range via `sweep.resolve(timestampMs)`, and recomputes `trimp`/zone-minutes/`avgHr`/`durationMinutes` for every workout in range via `ZoneThresholds.computeMetrics` (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/heartrate/ZoneThresholds.kt`, extracted from the old `WorkoutMapper` as a pure domain calculator). Processes heart rate and HRV records in keyset-paged chunks of 5000 records, running each batch in a transaction. **WP-17 Step 4:** between the raw HR/HRV passes and the workout recompute it runs `WarmTierRelinker.relink(start, end, sleepSpans, workoutSpans)` once over the same complete range, which re-keys warm minutes whose session assignment changed and retires minutes whose per-source evidence a Health Connect deletion removed (see "Warm links are re-derived, not re-tagged" in §1), then logs the returned `WarmRelinkOutcome`'s five counts at `logI("SessionLinkReconciler")` — the only production observation point for how much history is still legacy/approximate or carries unreadable evidence. It must run before `recomputeWorkouts`, which reads the relinked warm projection through `AuthoritativeHeartRateReader`. Workout recomputation (`recomputeWorkouts`, HC-002) is batched in groups of `WORKOUT_BATCH_SIZE` (20) by `workoutSpans` order (startTime ASC, from `WorkoutDao.getOverlapping`): each batch fetches its own workout rows via `WorkoutDao.getByIds`, fetches EXERCISE-type HR samples spanning the whole batch's time range via `AuthoritativeHeartRateReader.rawByTypeInRange` (DB-001, index-backed, no in-memory type filtering) plus each workout's own visible warm slices via `AuthoritativeHeartRateReader.warmSessionSamples` (WP-17 Step 3 — so a workout straddling the hot/warm cutoff contributes each of its minutes exactly once, and never twice), computes metrics per workout via `ZoneThresholds.computeMetrics` (which internally clips `hrSamples` to each workout's own `[startMs, endMs]`, so sharing the batch's HR list across its workouts is safe), and upserts the whole batch in one transaction — cutting both DB reads and transaction count from O(workouts) to O(workouts / 20). Only changed rows are upserted. |

**Why this exists:** during chunked ingestion, `HeartRateMapper`/`HrvMapper` only see the
sleep/workout sessions present in the _current_ Health Connect fetch window. A sleep
session straddling a chunk boundary can have its samples split across two windows, each
tagging only the subset it saw (the rest fall to `RESTING`). Because chunk boundaries are
anchored to the resync start date — which depends on the user's retention setting — this
made `currentNocturnalRhr`/`currentHrvMean`/workout TRIMP retention-dependent for the same
underlying data. The reconcile pass re-derives tagging from the full session list, making
the result a pure function of the data, independent of chunking.

> **Three sync flows, one engine:** pull-to-refresh (`triggerDailySync`, 1 day), full historical
> resync (`resyncRange`, retention-bounded, foreground service), and periodic background sync
> (`PeriodicHealthSyncWorker`, 2 days, `ExistingPeriodicWorkPolicy.UPDATE`). All three call into
> `HealthSyncUseCase` and share the application-scoped `HealthMutationCoordinator`; ingestion stays upsert-by-HC-id, so overlapping
> windows are idempotent. Health Connect Changes Tokens are used for incremental synchronization:
> daily and periodic sync flows apply differential changes since the last committed token and score
> their requested 1-day/2-day window, widened down to the earliest **recent** out-of-window affected
> day (within `MAX_INLINE_RECOMPUTE_DAYS` = 7 of today) so last night's sleep (dated yesterday) or
> backfilled HR/HRV is recomputed inline and tokens commit normally — no full resync. Candidate
> tokens advance only after that (possibly widened) window succeeds. Only an affected date older than
> that inline bound — or an expired/missing token — keeps tokens replayable and schedules full
> historical resync.
> Full resync captures baseline tokens before its first HC read, stores them in every checkpoint phase,
> and promotes them only after walk-forward recompute succeeds. Changes made during the scan therefore
> remain visible from that baseline on the next sync; killed workers resume with the same baseline.

To bound memory and keep long reconciles cooperative, HR and HRV rows use ordered keyset paging on (timestampMs, id) in 5000-row batches. Each batch commits independently, checks cancellation, and yields before the next page. Settings device selection reads distinct ingested device names from Room only; Health Connect device discovery is not part of Settings or onboarding.

### 1.2.2 Settings-driven scoring recompute (SCORE-007) — recent-window vs. historical

Some Settings changes only affect the *display* of already-correct data (e.g. step goal); others
change an input to the scoring formulas themselves (TRIMP model/params, HR zones, hrMax source,
RAS scaling factor, physiology profile), which means every historical day's persisted
TRIMP/RAS/ATL/CTL was computed under stale coefficients and must be re-scored — without
re-fetching anything from Health Connect. `HealthDataRefresh` (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/FeatureSyncPorts.kt`)
is the port each Settings ViewModel calls after persisting a preference, and it exposes both:

- `refreshAffectedWindow()` — existing recent-window path (`ForegroundSyncController`/`HealthSyncUseCase.sync`), for display-only or narrow-window changes (e.g. `StepGoalChanged`, `SyncPreferenceChanged`).
- `refreshHistorical()` — new historical-scope path for scoring-input changes (e.g. `TrimpModelChanged`, `BanisterMultiplierChanged`, `ChengBetaChanged`, `ItrimBChanged`, `ResetTrimpToProfileDefaults`, `MaxHeartRateChanged`, `ZonePercentagesChanged`, `ZoneBpmsChanged`, `RasScalingFactorChanged`, `ResetRasScalingFactor`, physiology-profile edits).

Flow for `refreshHistorical()`:

`FullHistoricalResyncUseCase` snapshots preferences and resolves one
`RetentionBounds.resolveHistoricalWindow(prefs)` from the current instant. Its `endDate` is today in
`prefs.scoringZone()`; its `startDate` and exact scoring-zone-midnight `startTimeMs` are the shared
recompute/seed, startup-backfill, and cleanup boundary.

**Zone determinism (R2-SCORE-002/003).** Every date key / midnight lookup — scoring
(`BaselineComputer`, `HistoricalSleepDayAssembler`, `ScoringDayDataLoader`), retention/cleanup, and
the feature-ViewModel summary/query date keys — resolves via the stored `prefs.scoringZone()`,
never `ZoneId.systemDefault()`, so scores and day buckets are a pure function of the data plus the
stored zone (identical on recompute, travel, or device-zone change). A Konsist architecture rule in
`app/src/test/kotlin/app/readylytics/health/CleanArchTest.kt` bans `ZoneId.systemDefault()` from
`core:scoring`, `core:database`, and every `feature:*` ViewModel (only display-only string
formatting may use the device zone).

```
ViewModel.onEvent(...)                       (feature/settings/.../*ViewModel.kt)
  → displaySettings.updateXxx(...)           (persist the new preference)
  → healthDataRefresh.refreshHistorical()    (HealthDataRefresh port)
      → HealthDataRefreshAdapter.refreshHistorical()   (app/.../data/sync/HealthDataRefreshAdapter.kt)
          → WorkerScheduler.scheduleResyncWorker(recomputeOnly = true)
              → HealthResyncWorker (KEY_RECOMPUTE_ONLY = true input data)
                  → FullHistoricalResyncUseCase.execute(recomputeOnly = true, onProgress)
                      → HealthSyncUseCase.recomputeRange(start, today, onProgress)
                          → ResyncRangeUseCase.run(..., skipIngestAndPrune = true)
                              → RECONCILE (unchanged) → walk-forward RECOMPUTE only
```

This reuses the durable `HealthResyncWorker` foreground service, its progress notification, and the
same `RESYNC_WORK_NAME` chain rather than adding a parallel worker/notification path. A full resync
is dropped only in favour of another full resync (`fullResyncPolicy`); recompute-only settings requests use
`ExistingWorkPolicy.APPEND_OR_REPLACE` so they become durable successors behind active historical
work. Multiple rapid settings changes may create redundant local passes, but the final queued pass
eventually captures the newest preferences through the existing progress channel. Because
`skipIngestAndPrune = true` skips Health Connect entirely, it
also skips Changes-Token commits and `lastSyncTimestamp` updates (see 1.2's `ResyncRangeUseCase`
row) — a recompute-only pass must never be mistaken for a completed HC sync. `UserUseCase`'s two
auto-maxHR paths (initial calculation and reset-to-default) also call
`scheduleResyncWorker(recomputeOnly = true)` directly, since a changed hrMax is the same
historical-scope input as `MaxHeartRateChanged`.

### 1.3 Mappers — domain HC DTO → ingestion Input

All mappers consume the domain DTOs returned by `HealthConnectRepository`; those DTOs are produced
by the package-level `toDomain()` extension functions in `HealthConnectRecordConverters.kt`
(`core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectRecordConverters.kt`),
the single unified conversion point for every native Health Connect SDK record type (ARCH-002). Native
Health Connect SDK records are intentionally confined to that file plus the focused reader/gateway
collaborators in the same package (`HealthConnectPagedReader`, `HealthConnectVitalsReader`,
`HealthConnectBodyMetricsReader`, `HealthConnectExerciseReader`, `HealthConnectPermissionGateway`,
`HealthConnectReadGuard`); `HealthConnectRepositoryImpl` is a pure facade over them.
`HealthConnectRecordConverters` maps `SleepSessionRecord.STAGE_TYPE_OUT_OF_BED` directly to
`DomainSleepStageType.AWAKE` so out-of-bed intervals contribute to awake/WASO duration rather than being dropped.

The five sync mappers below (ARCH-001) are now pure Kotlin, living in `core/model` and returning
plain `*Input` DTOs (`SleepSessionInput`/`SleepStageInput`/`HeartRateInput`/`HrvInput`/`WorkoutInput`/
`StepRecordInput`, defined in `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/HealthIngestionStore.kt`)
instead of Room entities directly — they carry the stable `deviceName` derived from
`DeviceLabel.from(device, dataOrigin)` and deterministic composite IDs (`${hcRecordId}_${timestampMs}`)
so re-ingestion is idempotent, but entity construction itself happens one layer down across the shared persistence mappers (`core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/HealthIngestionInputMappers.kt`, `HealthIngestionVitalsMappers.kt`, and `HealthIngestionSessionSpanMappers.kt`). Both bulk/resync and incremental Changes API ingestion paths share this unified mapper set and persistence boundary.

| Mapper                       | Path                                        | DTO → Input                                                                                                                                       |
| :--------------------------- | :------------------------------------------ | :------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SleepDataMapper`            | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/SleepDataMapper.kt`     | `DomainSleepSessionRecord` → `SleepSessionInput` + `List<SleepStageInput>` (sums deep/REM/light/awake, computes efficiency). Stage milliseconds are accumulated across all segments for each stage type before applying unbiased rounding (`(ms + 30_000L) / 60_000L`) via `SleepStageAccumulator` to eliminate downward per-segment truncation bias. Persisted `sleep_stages.durationMinutes` rows come from `allocateSegmentMinutes` (each segment gets the delta of its stage type's rounded running total), so per-type row sums equal the session's deep/REM/light/awake minutes; the session `durationMinutes` is capped at time-in-bed. **HC-006/WP-11:** when `stages` is empty (a stage-less HC session), `durationMinutes` falls back to the raw session span (`endTime - startTime`) instead of the stage-minute sum (which would be 0) — see 2.5's note on the Architecture reweight. |
| `HeartRateMapper`            | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/HeartRateMapper.kt`     | `List<DomainHeartRateRecord>` → `List<HeartRateInput>`; assigns `recordType` (SLEEP / EXERCISE / RESTING) and `sessionId` via `SessionLinkSweep`. |
| `HrvMapper`                  | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/HrvMapper.kt`           | RMSSD records → `List<HrvInput>`; links to sleep session or marks RESTING via `SessionLinkSweep`.                                                                        |
| `WorkoutMapper`              | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/WorkoutMapper.kt`               | `DomainExerciseSessionRecord` → `WorkoutInput`; derives elapsed `durationMinutes` only. Zone minutes/avg HR/TRIMP are zero at this stage — populated later by `ZoneThresholds.computeMetrics` during the reconcile pass (see 1.2.1). Workout load/intensity categories are **not** persisted here. Maps the session's route points into `WorkoutInput.routePoints` (→ `workout_route_points` rows, §1.4) and, when Health Connect supplies no direct distance/speed/elevation aggregates, derives fallback `totalDistanceMeters`/`avgSpeedKmh`/`elevationGainMeters` from the route via `RouteDistanceCalculator` (`core/model/.../domain/util/RouteDistanceCalculator.kt`, pure haversine path sum + 3 m ascent-anchored elevation gain). `routeState` (IMPORTED / PERMISSION_REQUIRED / NOT_AVAILABLE) is captured verbatim from `ExerciseRouteResult`. |
| `StepsMapper`                | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/StepsMapper.kt`         | `DomainStepsRecord` or aggregate count → `StepRecordInput`.                                                                                       |
| `HealthChangeVitalsInputMappers` | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthChangeVitalsInputMappers.kt` | `DomainWeightRecord`/`DomainBodyFatRecord`/`DomainBloodPressureRecord`/`DomainOxygenSaturationRecord`/`DomainBodyTemperatureRecord` → their `*Input` types, on the Changes API path (`toWeightInput`, `toBodyFatInput`, `toBloodPressureInput`, `toOxygenSaturationInput`, `toBodyTemperatureInput`). |
| `VitalsInputMapper`          | `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/VitalsInputMapper.kt`          | Pure optional-vitals mapping (weight, body fat, blood pressure, SpO2, body temperature) before shared database persistence mappers apply entity writes. |

**PERF-001 — transform buffer bound (`HeartSampleStreamer`):** `HeartRateMapper.mapToInputs` and
`HrvMapper.mapToInputs` remain pure and page-agnostic, but `HeartSampleStreamer`
(`core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HeartSampleStreamer.kt`)
never hands either mapper a whole Health Connect page. A page bounds parent-record cardinality, not
nested-sample count — one dense parent can carry tens of thousands of beat samples — so each page is
first split via `List<T>.sliceBySampleBudget(TRANSFORM_SAMPLE_BUDGET, sampleCountOf) { slice -> ... }`
into contiguous slices whose total sample count stays at or under
`TRANSFORM_SAMPLE_BUDGET = 5_000` (`SyncConstants.kt`) before the mapper is called: HR slices are
bounded by summed nested `samples.size` across the slice's parents, HRV slices by parent-record
count (each HRV record holds exactly one RMSSD value, so parent count == sample count there). A
single parent whose own payload already exceeds the budget still forms its own oversized slice —
there is no smaller unit to split an HC record into. Each mapper call therefore builds its
distinct-timestamp link table (`SessionLinkSweep`, §1.2.1) over only that slice, so the link table is
slice-bounded rather than page-bounded; one `replaceHeartRateSources`/`replaceHrvSources` write
follows each mapper call. This only changes how many mapper/write calls a dense page takes — staging
(§1.2, per-page `ScanStagingStore.stageIds`) still runs once per page, before any slicing, so
staged-id bookkeeping and `TypeScanState.COMPLETE` timing are unaffected by slice boundaries.

When resuming a historical checkpoint after settings changes, `HistoricalRunResolver` chooses the
earliest invalidated phase. A device-selection change restarts ingestion even when HR zones also
changed; stale paging tokens and chunk overrides are cleared. Unknown snapshot versions likewise
restart ingestion conservatively.

### 1.4 Room storage — `HealthDatabase` (`@Database(version = 23)`)

Defined in `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/HealthDatabase.kt`;
entities in `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/entity/`, DAOs in
`core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/dao/`. All Room DAO interfaces
and entities live in `core:database-schema` (`app.readylytics.health.core.databaseschema.data.local.{dao,entity}`).
`core:database` keeps `HealthDatabase`, `AuditEventDao`/`AuditEventEntity`, `Converters`, migrations,
and the generated DAO impls. `core:healthconnect` mappers import DAOs/entities from
`core:database-schema`. **The database is the single source of truth; the UI never reads Health
Connect directly.**

`DatabaseMigrations` registers only the small Room migrations v1→v2, v2→v3, v3→v4, v4→v5,
and v5→v6. Existing v5/v6 files complete their upgrade before Room opens: after a fail-closed
free-space preflight, a v5 file receives the additive v5→v6 setup in one SQLCipher transaction,
then the external v6→v7 state machine runs. Insufficient space returns the required/available-byte
failure without mutating any legacy table. Room has no v6→v7 migration or one-shot
`MIGRATION_6_7` `INSERT SELECT`: `DatabaseReadinessGate` starts at `Checking` without inspecting
or resolving the lazy key manager. Inspection publishes its result through `readiness`, checking
exactly the first 16 bytes for SQLite magic before any SQLCipher open. A missing file is `Ready`;
plaintext is `EncryptionRequired`; encrypted v5/v6 is `MigrationRequired`, encrypted v7..23 is
`Ready`, and unsupported or unreadable files fail closed. `invalidate()` publishes `Checking`
without IO. `DatabaseModule` guards Room construction with a purely cached readiness assertion (`readiness.value == Ready`), without performing file IO or inspection. Room database provision is IO-free: `getOrCreateFactory()` returns `DeferredSqlCipherOpenHelper`, which defers native library loading, key retrieval, and delegate helper opening until the first readable or writable database access. Constructing the helper, querying databaseName, configuring WAL, and closing an unopened helper perform no disk IO or key operations. Startup, activity injection, blocked migration screens, and worker construction resolve Room and DB-backed dependencies lazily only after readiness reaches `Ready`.
`DatabasePreparationRunner` performs inspection, plaintext read-only version validation, export,
and any external v7 preparation inside the injected IO dispatcher. Plaintext versions outside
5..24 are rejected before export. Before measuring free bytes, preparation reclaims only abandoned
`.cipher_tmp` and its WAL/SHM/journal sidecars through the key manager. Reclamation and the complete plaintext export
share its existing JVM ReentrantLock/cross-process FileLock; a live target cannot be unlinked by
another manager/process. Export takes one acquisition, uses the unlocked key-fetch core internally,
and keeps raw-key zeroing in finally; the post-close cutover callback must not reenter key access.
The lock's export scope is deliberately extended for this serialization. Encryption preflight then
remeasures space, reserving source file plus original WAL bytes, 25% overhead, and 64 MiB;
insufficient space leaves the original database/WAL intact and opens no new target. The key manager
delegates native handles and file cutover to `PlaintextDatabaseExporter`; export reads the source's
committed WAL without changing its journal mode, explicitly copies `user_version`, validates the target, and closes native handles before
checking cancellation and atomically replacing the source. A cancellation or failure before
replacement leaves committed source data usable. Encrypted Room-managed files bypass both export
and the external migrator. Preparation re-inspects and reports complete only for actual `Ready`;
Room still owns migrations from v7 to the current database version 24. Pure readiness, phase, progress, result, and
`DatabaseReadinessInspector` contracts live in
`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/migration/DatabaseMigrationModels.kt`;
the SQLCipher/file-backed `DatabaseReadinessGate` lives in `core:database` and implements that
inspector. The v5→v6 statements are shared through
`DatabaseUpgradeSql.V5_TO_V6`, preventing the Room and external paths from drifting.
`V7DatabaseMigrator` copies HR and HRV into shadow tables in committed 10,000-row keyset pages. A
durable single-row checkpoint stores the current copy/index/validation phase plus both last source
ids and copied/total counts, so cancellation or process death resumes at the next page or phase.
The original v6 tables remain authoritative throughout all copy and index phases; no source table
is deleted or renamed before validation and atomic cutover. Once a checkpoint exists, resume reuses
the already-accepted preflight instead of recalculating against the expanded database and shadow
files. Readiness/open/preflight failures return the migration's typed `Failed` result; cooperative
`CancellationException` is still rethrown. Legacy ids are normalized only when they end with the
exact `_<timestampMs>` suffix.
Secondary indexes are checkpointed one transaction at a time; equal source/target/fixed-start
counts and unique `(sourceRecordId, timestampMs)` groups are required during validation and are
checked again under the final `BEGIN IMMEDIATE` write lock immediately before the destructive
renames. The atomic table swap removes the checkpoint and advances `user_version` to 7.
That cutover also installs Room v7's generated schema identity in `room_master_table`, so the first
Room open accepts the externally migrated schema. A unit drift check keeps the exported schema's
top-level identity, its `room_master_table` setup query, and the migrator-owned identity constant
synchronized; migration instrumentation drops `room_master_table` from its plaintext validation
copy so `MigrationTestHelper` must inspect the physical tables and indexes.
`DatabaseMigrationWorker` runs `DatabasePreparationRunner` as foreground `dataSync` work and publishes
phase plus copied/total-row progress; the migration screen gates normal app content, and
Room-backed startup, sync, backup, and cleanup work remain blocked or retry until
`DatabaseReadinessGate` reports ready — that is, `user_version` has reached the externally
migrated v7 floor and has not passed `HealthDatabase.DATABASE_VERSION`. The gate's upper bound is
the `DATABASE_VERSION` constant itself rather than a hand-copied literal: Room owns every step
from v7 up to the current version, so a gate pinned to one exact version would reject the schema
Room had just migrated to and strand the app on the migration screen after the next bump.
`DatabaseMigrationController` starts at `Checking` and performs initial and WorkInfo-triggered
inspection on its injected IO dispatcher. Actual `Ready` overrides stale terminal WorkInfo,
since WorkManager replays a previous run's terminal record on cold start. `DatabaseReadinessContent`
withholds normal Room-backed content until ready, shows an indeterminate migration screen while
checking without scheduling work (`MainActivity` keeps the system splash up through key validation
and `Checking` via `shouldKeepStartupSplash`, bounded by `SPLASH_MAX_WAIT_MS`, so the normally
sub-100 ms initial probe never flashes that screen on cold start), and schedules the existing
unique worker for encryption or v5/v6 migration. Encryption uses preparation guidance and
indeterminate progress with no new
persisted migration phase; existing notification/progress and space-failure keys remain unchanged.
`V7MigrationResult.Failed` defaults to retryable for existing v7 callers. Plaintext unsupported
versions and key-decryption failures carry typed permanent failure kinds; the worker terminates
with `failureKind` output metadata, and the controller maps them to existing failure/key-recovery
content even while the source still has a plaintext header. Actual Ready overrides stale permanent
failure metadata. Transient failures retain WorkManager's existing 30-second EXPONENTIAL backoff;
no new attempt-count cap is introduced.

**Key recovery.** When the stored database key cannot be decrypted after three attempts (a passing
Keystore fault is retried, a failed authentication tag or an invalidated key is not), `MainActivity`
shows `DatabaseRecoveryScreen`, driven by `DatabaseRecoveryViewModel` and `DatabaseRecoveryManager`:
- **Reset** (after a confirmation) clears the Changes API tokens, the resync checkpoint and
  `lastSyncTimestamp`, then deletes every database file, the stored key and its Keystore key. With
  `lastSyncTimestamp == 0` the next start runs a genuine first sync, so history is imported again.
- **Restore** validates the whole archive first, resets only then, and imports through the normal
  restore path. `LocalRestoreManager` takes its Room-backed dependencies lazily for this reason. A
  missing or wrong password is asked for and costs nothing.
- Both first check the separate Tink keyset (`EncryptionManager`) that protects the saved backup
  password and the restore journal. If the Keystore lost that key too, the keyset is replaced and the
  saved backup password is cleared before the database is deleted. Backups then fail until the user
  sets a password again; they are never written unencrypted.
- Both end in a process restart, because existing singletons still describe the old database.
Version 4 adds
the metadata-only `audit_events` table; it does not change Health Connect
ingestion tables or scoring formulas. Version 5 adds two nullable `daily_summaries` columns,
`supplementalSleepDurationMinutes` and `napCount`, for nap/supplemental-sleep tracking; it does
not change any other table or scoring formula. Version 6 (SCORE-001, HC-005, DB-002): adds a
nullable `workout_records.modelTrimp` column (the user-selected TRIMP model's value, lazily
backfilled by the next walk-forward recompute — see §2.3); adds the `step_records` table (13th
entity) holding raw per-record steps rows purely so a later Health Connect `DeletionChange` for
steps can resolve the deleted record's own date range (§1.2) — it is never read for scoring, daily
step totals still come from `StepCountFetcher`'s aggregate/device-filtered reads; and drops the
`daily_summaries` index on `dateMidnightMs`, redundant with that column already being the primary
key. Version 7 (DB-001) rebuilds `heart_rate_records` and `hrv_records` onto an autoincrement
`rowId` primary key: the previous `id` (the Health Connect record id) is renamed `sourceRecordId`
and is no longer unique on its own — a unique index on `(sourceRecordId, timestampMs)` replaces it,
because re-ingestion can otherwise see the same source id more than once within a resync window.
Version 8 adds the `body_temperature_records` table (14th entity) holding raw skin/body-temperature
samples ingested from Health Connect; it does not change any other table or scoring formula.
Version 9 adds a nullable `daily_summaries.avgSleepingBodyTemp` column: a nightly-average
body-temperature cache that `ScoringRepositoryImpl` computes by averaging `body_temperature_records`
samples within that day's sleep-session window, mirroring exactly how `avgSleepingSpo2` is already
computed there. It is a pure display/insight field, never read by any `domain/scoring/**` formula.
Version 10 (Option F + Option D) normalizes per-row source identity out of the hot tier and opens
the warm tier: it adds the `health_source_records` dimension table (15th entity, base UUID →
autoincrement integer id) and the `hr_minute_buckets` warm-tier aggregate table (16th entity), then
rebuilds `heart_rate_records` and `hrv_records` to reference the dimension id via an integer
`sourceRecordRef` FK (`MIGRATION_9_10`, on-delete cascade) instead of storing the full
`sourceRecordId` TEXT on every row. Idempotency moves to the unique `(sourceRecordRef, timestampMs)`
index; the base UUID is recovered by taking everything up to the first `_` of the legacy
`sourceRecordId` (`<uuid>_<timestampMs>`). See §2.6 and the 3-tier lifecycle note below.
Version 11 adds the `workout_route_points` table (17th entity, `Migration10To11`): normalized route
points per workout (`(workoutId, timestampMs)` index, cascade-deleted with the parent workout). It
adds no new primary scoring input; route points and the route-derived
`workout_records.totalDistanceMeters`/`avgSpeedKmh`/`elevationGainMeters`/`routeState` columns are
display/insight data. Route points are populated by `HealthConnectExerciseReader.readExerciseSessions`
— Health Connect bulk `readRecords` does **not** return exercise routes. Bulk and Changes
reads share `WorkoutRouteReadPolicy`: check route permission before any route SDK read, then
compare the stable ID, start/end milliseconds, exercise type and mapped device name with the
Room `WorkoutRouteLookup` snapshot. Only an exactly unchanged `IMPORTED` route is skipped;
new, changed, `PERMISSION_REQUIRED` and `NOT_AVAILABLE` sessions remain eligible after consent.
`RoomWorkoutRouteLookup` reuses `WorkoutDao.getByIds` in distinct 900-ID chunks, below the oldest
supported SQLite bind limit; there is no schema change. Route reads and snapshot lookups occur
before writer transactions. Skips return preservation semantics (`ReadOutcome.Denied` for
PreparedWorkout; consent-required empty input for the bulk merge, which retains imported points
and state), never an authoritative empty Changes route. Actual consent denial also preserves
stored routes. Transient errors and cancellation propagate for retry; permitted authoritative
NoData retains the existing Changes removal semantics. A fetched route is mapped through
`ExerciseSessionRecord.toDomain(routeResult)` (`core/healthconnect/.../HealthConnectRecordConverters.kt`).
`includeDetails=false` (device discovery) avoids all route enrichment. Distance/elevation totals
still use the paged whole-window attribution and publish only on an Available outcome.
Version 12 (`Migration11To12`) adds the `index_step_records_startTime` index on `step_records` (`startTime`)
for keyset pagination, efficient range queries, and retention cleanup; keyset `pageAfter` methods added to all
13 backup-facing DAOs (`HeartRateDao`, `HrvDao`, `SleepSessionDao`, `WorkoutDao`, `DailySummaryDao`, `WeightRecordDao`,
`BodyFatRecordDao`, `BloodPressureRecordDao`, `OxygenSaturationRecordDao`, `BodyTemperatureRecordDao`, `StepRecordDao`,
`MinuteBucketDao`, `WorkoutRoutePointDao`).
Version 13 (`Migration12To13`) adds the nullable `residualFatigue` REAL column to `daily_summaries`
(`core/database/.../data/local/migration/Migration12To13.kt`); existing rows are `NULL` until the scoring
pipeline populates the value. The Residual Fatigue pipeline (per-workout impulse → exponential decay,
walk-forward accumulator, single-day fallback, always-on calculation) is documented in §2.8.
Version 14 (`Migration13To14`) adds `index_workout_records_endTime_id` on
`workout_records(endTime, id)`. It preserves all workout and daily-summary rows and supports the stable
canonical residual-fatigue impulse order used by exact retained-history reconstruction.
Version 15 (`Migration14To15`, `R2-DB-004`) adds nullable percentile-sketch columns `p5Bpm`..`p95Bpm` to
`hr_minute_buckets` for richer warm-tier reconstruction.
Version 16 (`Migration15To16`, `R2-DB-002`, `R2-ARCH-003`): changes `hr_minute_buckets` primary key to
`(bucketStartMs, recordType, sessionId, deviceName)` to prevent collisions between different devices
recording in the same minute; carries `deviceName` through `MinuteBucketAggregator`; allows
`SelectedSourcePrunerImpl` to prune warm-tier buckets of non-selected devices via
`MinuteBucketDao.deleteBucketsNotMatchingDevice`; includes warm-tier device names in
`HealthDeviceRepository.getAvailableDevices()`; and normalizes empty-string device names (`""` → `NULL`)
across the 5 vitals tables (`weight_records`, `body_fat_records`, `blood_pressure_records`,
`oxygen_saturation_records`, `body_temperature_records`).
Version 17 (`Migration16To17`) adds nullable Training Readiness projection columns to
`daily_summaries`: `acuteLoadRecovery`, source-specific `trainingLoadReadiness`, and source-specific
`trainingReadiness`; existing rows remain null until the deterministic scoring projection is populated.
Version 18 (`Migration17To18`) adds the `vo2_max_records` table and index (`index_vo2_max_records_timestampMs`)
for VO2 max ingestion from Health Connect, and adds nullable `vo2Max` and `vo2MaxSource` columns to
`daily_summaries`; existing rows remain null until populated.
Version 19 (`Migration18To19`) adds one nullable `daily_summaries.workoutRecommendationJson` TEXT column
(`ALTER TABLE daily_summaries ADD COLUMN workoutRecommendationJson TEXT DEFAULT NULL`) holding the
opaque encoded `WorkoutRecommendationSnapshot` for the day (see "Morning workout recommendation
persistence" below); existing rows remain null until a future recompute populates them, and a null
value there means "not calculated yet," distinct from an assembled snapshot whose decision itself is
an unavailable state (e.g. `CALIBRATING`).
Version 20 (`Migration19To20`) bumps the schema for the Work Package 04/05 ingestion and recalculation foundation:
- Adds additive source provenance columns to `health_source_records`: `originPackage TEXT`, `recordStartMs INTEGER`, `recordEndExclusiveMs INTEGER`, `lastModifiedMs INTEGER`, `metadataState TEXT NOT NULL DEFAULT 'UNKNOWN'`, `sourceRevision INTEGER NOT NULL DEFAULT 0`. Adds index `index_health_source_records_recordType_metadataState_recordStartMs` on `(recordType, metadataState, recordStartMs)` to enable fast candidate selection and dirty-range bounding.
- Adds `dirty_ranges` table (`id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sourceGeneration INTEGER NOT NULL, startEpochDay INTEGER NOT NULL, endEpochDayInclusive INTEGER NOT NULL, nextEpochDay INTEGER NOT NULL, reason TEXT NOT NULL, scoringSnapshotId TEXT NOT NULL` with index `index_dirty_ranges_sourceGeneration_id` on `(sourceGeneration, id)`). `RoomDirtyRangeStore.append` validates `startEpochDay <= endEpochDayInclusive` and `startEpochDay <= nextEpochDay <= endEpochDayInclusive + 1` before inserting; the entity can materialize malformed persisted rows without throwing. `DirtyRangeDao.discardBefore` first deletes rows violating those bounds, then deletes expired rows and trims retained prefixes in one transaction. The upper-bound check handles `Long.MAX_VALUE` without overflow. The Room schema version remains 23.
- Adds `health_mutation_state` table (`id INTEGER PRIMARY KEY NOT NULL, sourceGeneration INTEGER NOT NULL DEFAULT 0, maintenanceOperationId TEXT, maintenancePhase TEXT, backfillAfterSourceRef INTEGER NOT NULL DEFAULT 0`), initialized with singleton row `(1, 0, NULL, NULL, 0)` during migration and on initial database creation.
- Introduces `SourceMetadataBackfill` (`core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/SourceMetadataBackfill.kt`): an implemented and tested incremental, resumable backfill that keyset-paginates `health_source_records` after `backfillAfterSourceRef` in 500-item chunks. No production worker currently invokes it. For `HEART_RATE` and `HRV` records whose `metadataState` is `UNKNOWN`, it queries child sample bounds (`minTimestampMs`, `maxTimestampMs + 1` with checked overflow protection) from `heart_rate_records` and `hrv_records`, updating the source record bounds and transitioning `metadataState` to `CHILD_BOUNDS`.
Version 21 (`Migration20To21`) bumps the schema for canonical workout TRIMP inputs and results (WP-15, OD-3 gate):
- Adds 4 nullable provenance and quality metadata columns to `workout_records`: `modelTrimpQuality TEXT`, `modelTrimpSourceRevision INTEGER`, `modelTrimpSnapshotId TEXT`, `modelTrimpAlgorithmRevision INTEGER`.
- Eliminates legacy `COALESCE(modelTrimp, trimp)` fallback across all queries (`getTrimpPoints`, `getCanonicalFatigueInputsThrough`, `getCanonicalFatigueSeed`); `modelTrimp IS NOT NULL` is strictly required.
Version 22 (`Migration21To22`) adds the WP-17 coverage tables (`minute_coverage`,
`hr_source_minute_contributions`) and the refresh-staging tables (`staged_hr_sources`,
`staged_hr_samples`), plus `hr_minute_buckets.generation` (default `0`). Existing warm buckets are
`LEGACY_WARM`/`LEGACY_UNKNOWN` at generation 0; no lineage is invented and no raw
row is deleted (OD-1).
Version 23 (`Migration22To23`) adds additive operational scan-staging tables (`scan_seen_ids`,
`scan_type_state`). Both tables hold local in-flight scan state excluded from backup and scoring.
`scan_seen_ids` is keyed `(runId, chunkId, recordType, sourceId)` with an index on `(runId, chunkId, recordType)`
replacing in-memory Sets and long `NOT IN` binding lists. `scan_type_state` is keyed
`(runId, chunkId, recordType)` tracking `state` (`SCANNING` vs `COMPLETE`), `stagedCount`, and `updatedAtMs`.
Deletion reconciliation obeys the strict invariant: never prune from a scan that is not COMPLETE.
The same still-unreleased `Migration22To23` also carries two Phase 2 Task 10 indexes, added only
after `EXPLAIN QUERY PLAN` on the real production queries proved each necessary
(`Phase2QueryPlanTest`, see `benchmark/BASELINE.md`'s "Phase 2 — query plans and index cost"
section for the before/after plans and measured storage/write cost): `index_scan_seen_ids_sourceId`
on `scan_seen_ids(sourceId)` (the Task 9 GC's `runId`-less existence check, previously a bare table
scan) and `index_hr_v10_timestamp_source` on `heart_rate_records(timestampMs, sourceRecordRef)` (the
Task 8 rollup streamer's keyset page, previously a temp B-tree sort). Both are additive to this
still-unreleased v23, not a new migration version.
Version 24 (`Migration23To24`) separates sleeping HR from resting HR on `daily_summaries`: it adds
`sleepingHeartRate`, `sleeping_hr_baseline_bpm` and `sleeping_hr_sigma` and copies the existing
`restingHeartRate`/`rhr_bpm`/`rhr_sigma` into them, because every value written before v24 was the
sleeping percentile. From v24 on the original three columns hold the wake-up resting HR (§2.2). Until
the scoring-version 9 recompute (§1.4) has rewritten a row, they still hold the old sleeping value.
The current Room schema version = 24.

**Workout distance and elevation come from separate records, not the session.** An
`ExerciseSessionRecord` carries no distance — the recording app writes `DistanceRecord` and
`ElevationGainedRecord` over the same window. Integrating the GPS polyline instead
(`RouteDistanceCalculator.pathDistanceMeters`) systematically under-reads by roughly 1-3% versus the
source app, because chord-summing a sampled track cuts every corner. Under `includeDetails`,
`readExerciseSessions` therefore issues **two paged reads per window** (never per session, and never
materializing the whole range at once — `DistanceRecord`/`ElevationGainedRecord` can be written as
continuously as steps, WP-15/HC-001) via `IntervalTotalsReader.readDistanceTotalsPaged`/
`readElevationTotalsPaged`, folding each page directly into a per-session running-total map
(`IntervalTotalsReader.foldPageIntoSessionTotals`, SDK adapter in `core/healthconnect`, delegates
to Android-free `SessionTotalsResolver.accumulate` in `core/model/.../domain/util/`) instead of ever holding the full totals list: a total counts
only if its `dataOrigin` package matches the session's **and** its
midpoint falls inside the session — midpoint containment keeps a boundary-straddling record in exactly
one session regardless of chunk alignment (or which page it lands on), and same-package matching
prevents double-counting when a phone writes step-derived distance alongside a watch's GPS distance.
`resolveTotal`/`totalFor` (the single-record-set, non-paged pair) remain for the one other caller,
`readExerciseSession`'s single-session-by-id path, where buffering the whole range is not a concern.
The result populates
`DomainExerciseSessionRecord.totalDistanceMeters`/`elevationGainMeters`, with `avgSpeedMps` derived
from the same distance so pace can never disagree with distance. `WorkoutMapper` keeps the
route-derived fallbacks for sources that write no such records. Both permissions
(`READ_DISTANCE`, `READ_ELEVATION_GAINED`) are **optional** — `readIntervalTotals` returns
`Denied` for a permission error, so an ungranted permission silently falls back to the
route-derived value instead of failing the sync pass.
**Delta-synced EXERCISE reads/writes are split across the writer-transaction boundary (H5/WP-09).**
`HealthChangeSynchronizerImpl.applyChangesForType` resolves every Health Connect SDK read one
EXERCISE upsertion needs — route consent and points (via `client.readRecord` when not already populated by `getChanges`) and the two optional interval
totals (`DistanceRecord`/`ElevationGainedRecord`, via the same `SessionTotalsResolver` rule as the
full path) — through `WorkoutReadPreparer.prepare`, called **before** `transactionRunner.runInTransaction`
opens. Each read comes back as a `PreparedWorkout(workout, route, distanceMeters, elevationMeters)`,
where `route`/`distanceMeters`/`elevationMeters` are `ReadOutcome<T>` rather than a bare nullable —
`Available` (including of an empty list/null) is an authoritative observation, `Denied`/`Unsupported`
means the read didn't happen at all. Only once every page's reads are resolved does the transaction
open and call `HealthIngestionStore.persistPreparedWorkouts`, which merges each field against the
already-stored row via `mergeEnrichment(old, read) = read.valueOrPrevious(old)`
(`core/model/.../domain/sync/PreparedWorkout.kt`): `Available` replaces — an authoritatively empty
route or null distance/elevation clears whatever was stored — while `Denied`/`Unsupported` preserves
it untouched (a Denied route read no longer wipes an already-imported polyline). `avgSpeedKmh` is
always re-derived from the *merged* distance and the workout's own duration, never preserved
independently. Because the parent workout row is now committed via `WorkoutDao`'s `@Upsert`
update-in-place rather than a delete-then-reinsert, `processChangesPage` no longer calls
`changeIngestionStore.deleteRecords(EXERCISE, listOf(id))` on the upsertion path — an explicit `DeletionChange`
still deletes the parent (and cascades `workout_route_points` via FK) through the unchanged P2 dirty-range
journal path.
**Independent distance/elevation interval correction and workout enrichment refresh (H4/WP-08, OD-4 gate).**
Distance (`DistanceRecord`) and elevation gain (`ElevationGainedRecord`) interval samples in Health Connect can be updated, moved, or deleted independently of their parent workout sessions.
`IngestionTokenType` defines 13 ingestion-only token types (11 display types + `DISTANCE` + `ELEVATION_GAINED`), decoupling ingestion change-tracking tokens from UI-facing `HealthDataType`.
`HealthChangeSynchronizerImpl.applyPendingChanges` processes changes for `DISTANCE` and `ELEVATION_GAINED` through their own separate changes tokens without forcing full historical resync. On the first authorized run for interval types, tokens are bootstrapped to `ChangesTokenStatus.SUCCESS` with the initial token. Candidate tokens belong to the returned `HealthChangeSyncOutcome.nextIntervalTokens`; the singleton holds no mutable token collection. Daily sync explicitly passes both typed and interval maps into `commitTokens(typed, intervals)`, including budget-continuation commits. Transient interval permission denial discards this run’s candidate for that interval and retains the stored cursor; cancellation publishes no outcome. Commit rechecks interval authorization.

Historical runs capture `CapturedChangeTokens(typed, intervals)` before ingestion and persist both maps in every phase checkpoint. Proto `baseline_interval_tokens = 13` preserves the producing run’s interval baselines; `completed_interval_types = 14` persists the monotonically intersected set of whole-window completed interval reads. Both decode empty in older checkpoints. `readExerciseSessionsWithCompletion` reports distance/elevation completion separately from EXERCISE availability: a denied/unsupported late page discards partial totals and never reports completion, while session data remains available. Detailed ingestion reads perform both bounded paged interval scans even for empty session windows (two additional provider reads for an empty window), so sparse history can complete without inferring permission or scan success. Standalone metadata reads still skip enrichment. Every phase, chunk retry and restart carries these explicit values; only checkpointed interval types completed in every chunk and still authorized are promoted after successful recomputation. Empty or denied completion cannot be repopulated by a later successful chunk.
Each interval change (`IntervalChange`) captures `sourceId`, `kind`, `oldStartMs`, `oldEndExclusiveMs`, `newStartMs`, `newEndExclusiveMs`, and `originPackage`.
Known records track their exact bounds in `health_source_records` via `IntervalSourceRecord`. For deletions of interval records without previously stored bounds (such as legacy records predating interval tracking or unmapped deletions), `WorkoutEnrichmentRefresher` logs a warning and skips unmapped total clearance to avoid wiping unassociated historical workouts, deferring reconciliation to full historical resync.
When changes occur, `WorkoutEnrichmentRefresher` finds overlapping workouts via `HealthChangeIngestionStore.workoutsOverlapping` using half-open intervals (`overlaps(aStart, aEnd, bStart, bEnd) = aStart < bEnd && bStart < aEnd`).
Crucially, all Health Connect SDK reads (`readRecord` for workout session origin attribution, `readRecords` for distance and elevation gained) execute outside database transactions in bounded chunks.
Attribution is preserved: interval samples are filtered to match the workout session's authoritative data origin package (falling back to device name).
Results are merged into `PreparedWorkout` using H5's `mergeEnrichment` rules and atomically committed via `HealthChangeIngestionStore.persistIntervalEnrichment`, which updates `workout_records`, journals one `INTERVAL_CORRECTION` dirty range in `dirty_ranges` (closure through *today* resolved in the stored scoring zone, like every other journaling path) for walk-forward recompute, and updates or removes metadata in `health_source_records` within a single Room transaction.
On-demand single workout route sync is provided by `SyncWorkoutRouteUseCase` (`core/model/.../domain/sync/SyncWorkoutRouteUseCase.kt`):
when route permission is granted or the user opens a workout requiring permission, it reads the session from Health Connect,
maps route points, and updates the local Room database atomically via `HealthIngestionStore.persistSingleWorkoutRoute`.
**Exercise routes are not a normal Health Connect permission.** `android.permission.health.READ_EXERCISE_ROUTES` is
declared in `android.health.connect.HealthPermissions` like any data-type permission, but Health Connect keeps it out of
the bulk permission sheet: it appears only under the app's **"Additional access"** page (beside background and past-data
access) as a tri-state **Always allow / Ask every time / Don't allow**, defaulting to "Ask every time". Requesting it
alongside data types is silently dropped — verified on a clean install, where every requested data-type permission came
back with the `USER_SET` flag while routes came back with no user decision recorded at all. It is therefore **excluded
from `optionalPermissions`** and from the onboarding permission bullets (`PermissionBullets.healthPermissionLabelRes`),
while remaining **declared in `AndroidManifest.xml`** — that declaration is what makes the "Access exercise routes" row
exist at all (guarded by `HealthConnectManifestPermissionsTest`).
Optional paged distance/elevation accumulators are published only after an `Available` outcome. Late denial or unsupported outcomes discard every partial total and preserve route fallback; transient failures and cancellation propagate.

A workout sitting at `routeState = PERMISSION_REQUIRED` therefore has two ways out.
**(a) User set routes to "Always allow"** in Health Connect settings: `WorkoutDetailViewModel.loadWorkout` sees
`hasExerciseRoutesPermission()` return true, re-runs the use case, and the session re-read carries the route — the grant
card never appears.
**(b) Grant card → per-session consent dialog:** tapping the card runs `rememberExerciseRouteRequest`
(`app/.../ui/health/ExerciseRoutePermissionRequest.kt` — the launcher lives in the app module because feature modules may
not import Health Connect types), which launches `ExerciseRouteRequestContract` for this session id, matching the
platform's own "Ask every time" default. That dialog is a one-time grant returning the polyline in its own result;
re-reading the session afterwards still reports `ConsentRequired`. So the app module converts via
`ExerciseRoute.toDomainRoutePoints()` (`core/healthconnect/.../HealthConnectRecordConverters.kt`) and passes the points
through `WorkoutDetailViewModel.onRoutePermissionResult` into `SyncWorkoutRouteUseCase(workoutId, grantedRoutePoints)`,
which substitutes them onto the session (`routeState = IMPORTED`) before `WorkoutMapper` derives
distance/speed/elevation. An empty/absent granted list leaves the session read untouched. If the dialog cannot start, the
helper deep-links to the "Additional access" page via `android.health.connect.action.MANAGE_HEALTH_PERMISSIONS` +
`android.intent.extra.PACKAGE_NAME`, where the user can switch routes to "Always allow" and stop the per-workout prompt.
`workout_route_points` is part of the encrypted local backup: `LocalBackupManager` streams it as the
`workoutRoutePoints` JSON array (written **after** `workouts`, since the FK cascades from
`workout_records`), and `LocalRestoreManager` reloads it in that order. Without this, restore's
`workoutDao.deleteAll()` would cascade every stored route away with no way to recover it short of a
full historical resync. Backups predating the key simply carry no `workoutRoutePoints` array and are
skipped by the restore reader's `else -> skipValue()` branch.

**3-tier health-data lifecycle (hot → warm → cold).**
- **Hot tier (0–90 days):** raw 1-second `heart_rate_records`/`hrv_records` keyed by integer
  `sourceRecordRef`. `RetentionBounds.resolveHotTierCutoffMs()` is the single 90-day boundary.
- **Warm tier (90 days → retention cutoff):** 1-minute `hr_minute_buckets` per
  `(bucketStartMs, recordType, sessionId, deviceName)`. `DataRollupWorker` (daily periodic) drives
  `DataRollupManager.rollupExpiredHotTier(cutoffMs)`, which downsamples raw HR older than the
  boundary into buckets and deletes the raw rows. **PERF-003 (Task 8):** within a day chunk this is
  no longer one read-aggregate-publish-delete transaction — `MinuteRollupStreamer` streams keyset
  pages outside any transaction into bounded groups of complete minutes, aggregates each group in
  Kotlin outside any transaction, then opens one short transaction per group to publish + delete
  exactly that group. A crash can still never drop a sample: either the raw row survives (its group
  never committed) or it is already folded into a published bucket (its group's transaction
  committed both the bucket and the delete atomically) — the granularity moved from one day to one
  bounded group, the guarantee did not. `ScoringRepositoryImpl` merges hot+warm
  minute buckets for the everyday-HR load (weighted avg is bit-identical to the raw AVG) and rebuilds
  workout exercise samples from warm buckets; `ScoringHistoryRepositoryImpl` reconstructs a sleep
  session's sample stream from its warm buckets when raw rows are gone. Hot-path reads are unchanged;
  warm fallbacks fire only when raw data is absent.
  **Plausibility tier-consistency:** the warm rollup (`MinuteBucketDao.rollupIntoBucketsBefore`) and the
  everyday-HR load reads both filter implausible samples (`beatsPerMinute BETWEEN 30 AND 230`); the
  hot-path sleep-RHR reads apply the same predicate (`HeartRateDao.getSleepHrSamplesForSession`,
  `getSleepHrProjectionForSessions`, `getAvgSleepHrForSessions`) so the sleeping HR percentile and avg sleep HR
  are bit-consistent whether read from raw or reconstructed warm samples. `HeartRateDao.observeSleepHrTimelineForSession`
  (raw tier only) intentionally stays unfiltered by plausibility; the repository-level
  `HeartRateRepositoryImpl.observeSleepHrTimelineForSession` (UI chart) merges this with the
  session's visible warm-tier buckets via `AuthoritativeHeartRateReader.observeSleepSession`,
  labelling the result `HeartRateResolution.RECONSTRUCTED` once any warm bucket contributes, so a
  session whose raw rows have fully rolled off past the hot/warm cutoff still renders instead of
  showing empty. `observeSleepHrvTimelineForSession`
  (UI chart, HRV overnight timeline) is likewise unfiltered — it feeds the sleep-tab HRV chart
  via `HeartRateRepository.observeSleepHrvTimelineForSession(sessionId)` → `SleepViewModel` and is never
  used by the scoring pipeline.
- **Cold tier:** the permanent `daily_summaries` (computed cache). `RetentionCleanup` prunes raw
  HR/HRV, warm buckets, minute coverage and source contributions older than the stored-scoring-zone boundary from
  `RetentionBounds.resolveRetentionCutoffMs(prefs)`; retention
  semantics are otherwise unchanged. Coverage and contributions (including superseded generations)
  are deleted in the same cleanup transaction using the buckets' exclusive end-time cutoff.

**Determinism across tiers.** Reconstructing samples from a warm-tier bucket is not bit-identical
to the original raw stream — this is an accepted, measured tradeoff (R2-DB-004), not a bug.
Buckets rolled up after the Room v15 migration store a p5/p25/p50/p75/p95 percentile sketch and
reconstruct via piecewise-linear interpolation across those 7 anchor points; buckets rolled up
before v15 (percentiles are `null` forever — rollup never reprocesses an already-rolled minute)
fall back to a 3-point (min, avg, max) replay. Measured drift on a synthetic fixture day: p25
delta 0 bpm, p75 delta 0 bpm, TRIMP delta ≈2.6; the regression test enforces a looser ceiling
(p25 delta ≤ 2 bpm, p75 delta ≤ 2 bpm, TRIMP delta ≤ 3) so it isn't pinned to the exact
zero-drift result of one fixture (see `WarmTierReconstructionPropertyTest` and
`TierBoundaryCharacterizationTest`'s drift assertion for the enforced bound).

**One tier and one generation per minute (WP-17 Step 3).** Every heart-rate reader selects its
tier through `AuthoritativeHeartRateReader`
(`core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/AuthoritativeHeartRateReader.kt`),
the single owner of the `minute_coverage` visibility predicate. Rules, identical for means,
percentile projections, charts, workout HR and baseline coverage/count checks: a minute with no
coverage row is raw-only; a minute with `HOT` coverage is raw-only and hides its older warm
projections; a minute with `WARM`/`LEGACY_WARM` coverage is warm-only and only the bucket slices at
that row's `visibleGeneration` are visible, so a superseded slice left behind by a crash stays
invisible. An overlap is never summed or concatenated — it resolves to exactly one tier. This
matters because the OD-1 quarantine rule (see `DataRollupManager`, below) deliberately keeps a
legacy minute's raw rows *and* its approximate warm projection; before the predicate every reader
added the two together and inflated that minute's sample count and mean. The raw-side predicate
keys minutes with `((t / 60000) - CASE WHEN t % 60000 < 0 THEN 1 ELSE 0 END) * 60000`, the SQL
equivalent of `completeMinuteCutoff`'s `floorDiv`, so a pre-1970 sample lands in the same bucket as
in the ledger. `minute_coverage.bucketStartMs` is a single-column INTEGER primary key (a rowid
alias), so the join is a rowid seek and needs no added index; the warm-side fallback subquery is
covered by the existing `(bucketStartMs, bucketEndMs)` index. Both claims are asserted against real
SQLite by `AuthoritativeHeartRateReaderEquivalenceTest`'s `EXPLAIN QUERY PLAN` case, which fails on a
table scan. Consumers: `HeartRateRepositoryImpl`, `ScoringHistoryRepositoryImpl`,
`ScoringHeartRateDataLoader` and `SessionLinkReconcilerImpl.recomputeWorkouts`. Enforced by
`AuthoritativeHeartRateReaderEquivalenceTest` (cross-reader count/mean equivalence against a
reference decoded from the stored contribution histograms) and, on real on-device SQLite, by
`AuthoritativeHeartRateReaderTest`.

The two predicates are a **total** partition of the minute space, not merely a disjoint pair. The one
hole — coverage committed as `WARM`/`LEGACY_WARM` at a generation with no bucket slice, reachable only
from a partially applied restore or a future writer that commits coverage without its projection — is
closed on the raw side: `HeartRateDao`'s predicate carries a
`NOT EXISTS (… hr_minute_buckets b2 WHERE b2.bucketStartMs = c.bucketStartMs AND b2.generation =
c.visibleGeneration)` last-resort fallback, so such a minute degrades to showing its raw evidence
rather than vanishing from both readers. It can never double-count: it is reachable only when the
warm side has nothing visible for that minute at all.

**Refreshing source-backed warm minutes.** `SourcePayloadWriter` uses `SourceHeartRateRefresh`
inside the source replacement transaction to replace the refreshed source's contributions and
rebuild each affected warm minute, retaining the other sources' evidence. It publishes buckets,
contributions and coverage at the new source generation before consuming the refreshed raw rows.
Moved or empty source payloads remove that source's previous warm evidence as well. A retry with
identical metadata and measured contributions is a no-op. Legacy unknown minutes retain their
existing quarantine policy: a single-source payload cannot prove complete interval coverage.

**Reading a range means reading both tiers.** `AuthoritativeHrRange.rawSamples` is *empty by design*
for any minute the ledger resolves to the warm tier, so a consumer that wants "every sample in this
window" must use `AuthoritativeHrRange.mergedSamples()` (or, for charts, `toSeries()`), never
`rawSamples` alone. `mergedSamples()` reconstructs each visible warm bucket into raw-shaped rows that
keep **that bucket's own** `recordType`/`sessionId`/`deviceName`
(`List<HrMinuteBucketEntity>.reconstructAsRecords`), so downstream filters such as
`ComputeSleepMetricsUseCase`'s `recordType == SLEEP && sessionId in currentSessionIds` still select
correctly. This is load-bearing on a scoring path: `ScoringHistoryRepositoryImpl
.getHeartRateRecordsByTimeRange` feeds `HrCoverageValidator.isValid` (which caps inter-sample gaps at 15 minutes [`900_000L`] via `IntervalCoverageAccumulator`), which fails an empty list, so a
raw-only read would withhold the sleep score of any night whose minutes have rolled up or been
OD-1-quarantined. `HeartRateRepositoryImpl.getByTimeRange`/`observeByTimeRange` (workout HR via
`GetWorkoutDisplayMetricsUseCase` and `WorkoutHeartRateBatcher`) merge for the same reason.

**Authoritative sample ordering (WP-13 / PERF-103).** Raw DAO rows arrive timestamp-sorted.
Warm reconstruction appends bucket series, whose timestamps can overlap within the same minute;
`mergedSamples()` therefore stably sorts only reconstructed warm rows, then uses `mergeSortedSamples`
to merge both sorted tiers in O(raw + warm) time into one pre-sized list. Equal timestamps retain
raw-first order and original within-tier order, with the same row objects. The empty-warm path
returns the original raw list. Warm sorting still costs O(warm log warm) and a warm-list copy;
the whole-range concatenation and sort are removed.

**Row-Bounded Workout HR Reads (PERF-101).** `HeartRateRepository.getByTimeRangeOfType` and `forEachByTimeRangeOfTypePage` expose type-filtered hot∪warm reads backed by the `index_hr_v10_type_timestamp` index, applying the type predicate to both tiers before reconstructing them. Wide-range UI queries (e.g. the 180-day Workouts tab) use `WorkoutHeartRateBatcher.fetchHeartRateSamplesByWorkout` to cluster workout queries by an outer `MAX_CLUSTER_SAMPLES` bound (50,000). A cluster exceeding this limit is split, and an individually oversized workout switches to `forEachByTimeRangeOfTypePage` sequential paging, feeding `GetWorkoutDisplayMetricsUseCase` iteratively without ever allocating an unbounded contiguous row list in memory.

**Warm links are re-derived, not re-tagged (WP-17 Step 4).** A warm minute stores its session link
*inside* its primary key (`(bucketStartMs, recordType, sessionId, deviceName)`), so when the
authoritative session list changes it must be re-keyed rather than re-tagged. `WarmTierRelinker`
(`core/database/src/main/kotlin/.../data/local/WarmTierRelinker.kt`) runs once over the complete
range from `SessionLinkReconcilerImpl.reconcile`, between the raw HR/HRV passes and the workout
recompute. Per `SOURCE_BACKED` minute it reconstructs each contribution's evidence from its
immutable `bpmHistogram` plus `firstSampleMs`/`lastSampleMs`
(`HrSourceMinuteContributionEntity.reconstructEvidence`), resolves every reconstructed sample
through the unchanged `SessionLinker` (sleep > workout > resting, tiebreak `(startTime, id)`), and
re-aggregates through the rollup's own `MinuteBucketAggregator` — then republishes only the minutes
whose projection actually changed, through `MinuteCoveragePublisher`'s
supersede-then-insert-then-switch transaction. Because the derivation always reads the stored
evidence and never the previous pass's buckets, a repeated pass cannot drift: an unchanged session
list leaves every bucket byte-identical and publishes nothing. The uniform-minute shortcut is
rejected whenever an interior session boundary may change ownership, even if both endpoints are
resting. Selected-source pruning deletes other devices' contributions as well as raw rows and
buckets before reconciliation, so the warm rebuild cannot resurrect discarded devices. The minute keeps its
`visibleGeneration` — a generation identifies the *evidence* set, which a relink does not change.
Two residual approximations are deliberate and measured: (1) warm timestamps are reconstructed, so
a session boundary falling strictly inside a minute can put at most one sample on the wrong side of
it (measured on the `WarmTierRelinkTest` fixture: worst count delta 1 sample, worst weighted-mean
delta 0.50 bpm; totals are conserved exactly); (2) `LEGACY_UNKNOWN` minutes have no per-source
evidence at all, so they are left entirely untouched and only *counted*
(`WarmRelinkOutcome.unresolvedLegacy`, `AuthoritativeHeartRateReader.legacyApproximateMinutes`) —
publishing a "corrected" canonical score on guessed lineage is what OD-1 forbids, and only an
authorized complete interval refresh can repair them. **That refresh is not implemented**: no
production path replaces a `LEGACY_UNKNOWN` minute today (`HeartRateRefreshStagingStore` has no
production caller, and the Settings "Resync Health Connect data" flow re-ingests raw HR but the
rollup quarantines those minutes and this pass skips them), which is why `ABOUT.md`/`docs/about.md`
state the gap rather than promising a repair. `SessionLinkReconcilerImpl` logs the whole
`WarmRelinkOutcome` (`inspected`/`republished`/`retired`/`unresolvedLegacy`/`unresolvedEvidence`) once
per reconcile at `logI("SessionLinkReconciler")`, so how much history is still approximate — and any
corrupt-histogram minute — is observable on a real device run, not only in tests. The same pass is how a Health Connect
deletion of an already-rolled-up source converges: `SourceRecordDao.deleteBySourceRecordId` drops
that source's contributions and cascades its raw rows, and the next reconcile rebuilds each
affected minute from the remaining contributions or retires a minute whose evidence is gone
(deleting its buckets and its coverage row together, in one transaction).

**Warm-tier reconstruction returns primitive arrays (R2-PERF-001).** `WarmTierReconstructor`
exposes the reconstructed stream as primitive arrays instead of boxed `List<Int>`: 
`reconstructSampleValues()` returns an `IntArray`, and `reconstructTimestampedSamples()` returns a
`TimestampedSamples(timestampsMs: LongArray, bpmValues: IntArray)` with `size` and an
`forEachIndexed` accessor, so hot/warm merge loops (everyday-HR load, workout exercise samples,
sleep-session streams) iterate the arrays without per-element allocation. Element ordering and the
per-bucket (min/avg/max or percentile) replay values are unchanged.

| Entity                         | Table                       | Primary key                            | Notable columns                                                                                                                                           |
| :----------------------------- | :-------------------------- | :------------------------------------- | :-------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `SleepSessionEntity`           | `sleep_sessions`            | `id: String` (HC id)                   | start/end time, deep/REM/light/awake min, efficiency, `deviceName`                                                                                        |
| `SleepStageEntity`             | `sleep_stages`              | `id: Long` (auto)                      | `sessionId` (FK), `(sessionId, startTime)` unique — cleared per-session before re-upsert; queried chronologically via `SleepStageDao.getStagesForSession`/the bounded multi-ID `getStagesForSessions(sessionIds)`, exposed via `SleepSessionRepository.getSessionStages` (single-ID and `List<String>` overloads) for fragmentation analysis |
| `HeartRateRecordEntity`        | `heart_rate_records`        | `rowId: Long` (auto)                   | `sourceRecordRef` (FK → `health_source_records.id`), `(sourceRecordRef, timestampMs)` unique; `timestampMs`, `recordType`, `sessionId`, `deviceName` |
| `HrvRecordEntity`              | `hrv_records`               | `rowId: Long` (auto)                   | `sourceRecordRef` (FK → `health_source_records.id`), `(sourceRecordRef, timestampMs)` unique; RMSSD ms, `timestampMs`, `recordType`, `sessionId`     |
| `HealthSourceRecordEntity`     | `health_source_records`     | `id: Long` (auto)                      | `sourceRecordId` (base UUID, unique), `recordType`, `createdAtMs`, `originPackage`, `recordStartMs`, `recordEndExclusiveMs`, `lastModifiedMs`, `metadataState` (UNKNOWN, CHILD_BOUNDS, AUTHORITATIVE), `sourceRevision` — normalized source identity and provenance |
| `DirtyRangeEntity`             | `dirty_ranges`              | `id: Long` (auto)                      | `sourceGeneration`, `startEpochDay`, `endEpochDayInclusive`, `nextEpochDay`, `reason`, `scoringSnapshotId`; indexed by `(sourceGeneration, id)` |
| `HealthMutationStateEntity`    | `health_mutation_state`     | `id: Int` (singleton 1)                | `sourceGeneration`, `maintenanceOperationId`, `maintenancePhase`, `backfillAfterSourceRef`                                                                |
| `MinuteCoverageEntity`         | `minute_coverage`           | `bucketStartMs`                        | `visibleGeneration`, `tier`, `quality`, `sourceSelectionId`                                                                                               |
| `HrSourceMinuteContributionEntity`| `hr_source_minute_contributions` | `(sourceRecordRef, bucketStartMs, generation)` | `firstSampleMs`, `lastSampleMs`, `deviceName`, `bpmHistogram`                                                                                              |
| `StagedSourceMetadataEntity`   | `staged_hr_sources`         | `(runId, sourceId)`                    | `recordType`, `originPackage`, `startMs`, `endExclusiveMs`, `lastModifiedMs`, `payloadComplete`                                                           |
| `StagedHeartRateEntity`        | `staged_hr_samples`         | `(runId, sourceId, timestampMs)`       | `beatsPerMinute`, `recordType`, `sessionId`, `deviceName`                                                                                                 |
| `HrMinuteBucketEntity`         | `hr_minute_buckets`         | `(bucketStartMs, recordType, sessionId, deviceName)` | 1-minute warm-tier aggregates: `minBpm`/`maxBpm`/`avgBpm`/`sampleCount`; `sessionId` is `""` for no-session minutes; `deviceName` (default `""`); plus a p5/p25/p50/p75/p95 percentile sketch (nullable — `null` for buckets rolled up before the v15 migration); `generation` (default `0`) |
| `WorkoutRecordEntity`          | `workout_records`           | `id: String` (HC id)                   | zone1–5 min, TRIMP, avg HR, `startTime`, `deviceName`, `modelTrimp`, `modelTrimpQuality`, `modelTrimpSourceRevision`, `modelTrimpSnapshotId`, `modelTrimpAlgorithmRevision`; route-derived display metrics `totalDistanceMeters`/`avgSpeedKmh`/`elevationGainMeters` (nullable) and `routeState` (IMPORTED/PERMISSION_REQUIRED/NOT_AVAILABLE) — display/insight fields, never scoring inputs |
| `WorkoutRoutePointEntity`      | `workout_route_points`      | `id: Long` (auto)                      | `workoutId` (FK → `workout_records.id`, cascade delete), lat/lon/altitude, `timestampMs`, horizontal/vertical accuracy; `(workoutId, timestampMs)` indexed. Upserted alongside each workout ingest; replaced by `OnConflictStrategy.REPLACE` on identical `(workoutId, timestampMs)` — idempotent under chunked refetch |
| `WeightRecordEntity`           | `weight_records`            | `id: String` (composite)               | kg, `timestampMs`, `deviceName`                                                                                                                           |
| `BodyFatRecordEntity`          | `body_fat_records`          | `id: String` (composite)               | %, `timestampMs`, `deviceName`                                                                                                                            |
| `BloodPressureRecordEntity`    | `blood_pressure_records`    | `id: String` (composite)               | systolic/diastolic, `timestampMs`, `deviceName`                                                                                                           |
| `OxygenSaturationRecordEntity` | `oxygen_saturation_records` | `id: String` (composite)               | %, `timestampMs`, `deviceName`                                                                                                                            |
| `BodyTemperatureRecordEntity`  | `body_temperature_records`  | `id: String` (composite)               | `celsius`, `timestampMs`, `deviceName`                                                                                                                     |
| `DailySummaryEntity`           | `daily_summaries`           | `dateMidnightMs: Long`                 | computed scores (sleep/load/readiness), frozen baselines (`hrv_mu_mssd`, `hrv_sigma_mssd`, `rhr_bpm`, `rhr_sigma` — wake-up RHR; `sleeping_hr_baseline_bpm`, `sleeping_hr_sigma` — sleeping HR; `hr_max`, …), weight/BP/SpO2/body-temp snapshots (`avgSleepingBodyTemp` — nightly average, never a scoring input), VO2 max snapshot (`vo2Max`, `vo2MaxSource`), morning workout guidance (`workoutRecommendationJson` — opaque, encoded/decoded only via `WorkoutRecommendationCodec`, null means "not calculated yet") |
| `Vo2MaxRecordEntity`           | `vo2_max_records`           | `id: String` (HC id)                   | `timestampMs`, `vo2Max` (mL/kg/min), `measurementMethod` (nullable), `deviceName`                                                                         |
| `InsightDismissalEntity`       | `insight_dismissals`        | `(dateMidnightMs: Long, type: String)` | `type: String` (LATE_NADIR, SICK_INDICATOR, STRONG_RECOVERY_SIGNAL, LOAD_SPIKE_RECOVERY_STRAIN, …) — represents dismissed dashboard insights                                                       |
| `AuditEventEntity`             | `audit_events`              | `id: Long` (auto)                      | `type`, `occurredAtEpochMs`, optional coarse `detail` for local backup/restore/key-lifecycle events                                                       |

Backup/restore and key-lifecycle operations append local audit events to `audit_events` through
`AuditTrailRepository`. Audit events are metadata-only: operation type, timestamp, and coarse
result detail. They do not store health samples, backup contents, passwords, encryption keys, or
Health Connect payloads.

**Encrypted Snapshot Export Pipeline (WP-16 / SEC-003/005):**
Local backup generation produces a fully encrypted, point-in-time snapshot with zero intermediate plaintext files:
**Where the code lives.** `core/database/.../data/backup/` owns the backup document: writing it, checking it and loading it into Room. `app/.../data/backup/` owns everything around it: ZIP and AES, storage locations, preferences, layouts, the journal and scheduling. The two meet only at ports in `core/model/.../domain/backup`, bound in `BackupBindingsModule`: `HealthDataSnapshotSource` (`BackupStreamWriter`), `HealthDataSnapshotInspector` (`RestoreInventoryValidator`), `HealthDataSnapshotSink` (`RestoreDatabaseOperations`) and `BackupCoverageInspector` (`RoomBackupCoverageInspector`). `MaintenanceMarkerStore` (`domain/sync`, `RoomMaintenanceMarkerStore`) exposes the persisted maintenance marker. Preferences cross these ports as raw JSON, so the database module never learns their shape.

1. **P2 Maintenance Gate Hold:** `BackupSnapshotExporter.captureEncrypted` acquires and holds the P2 maintenance owner (`HealthMutationCoordinator.withMaintenance(operationId)`) throughout snapshot capture. This freezes the database generation and blocks competing mutations, syncs, cleanups, and rollups from altering health tables mid-stream.
2. **Atomic Admission Identity:** User preferences, active layout configurations (dashboard cards, sleep cards, and workout cards), and `BackupSnapshotIdentity(sourceGeneration, scoringSnapshotId, schemaVersion, exportedAtEpochMs)` are captured once at admission under the coordinator lock before streaming begins.
3. **Direct AES-256 ZIP Streaming:** The database JSON is streamed directly through `BackupStreamWriter.writeSnapshot` into a Zip4j `ZipOutputStream` using AES-256 encryption. Plaintext JSON is never written to disk at any point during staging or export.
4. **Keyset Paging for Source Records:** To avoid loading large source record tables into memory, `BackupStreamWriter.writeCoreTables` streams `health_source_records` in bounded chunks using keyset pagination (`SourceRecordDao.pageAfter(afterRef, limit)`).
5. **WP-17 Coverage Tables (archive schema v22):** `CoverageBackupWriter` streams `minute_coverage` and `hr_source_minute_contributions` alongside the warm buckets, carrying source FKs, `generation` and `quality` so a restored archive keeps the same visible generation per minute. Contributions page on their FULL composite primary key `(bucketStartMs, sourceRecordRef, generation)` — `bucketStartMs` is not unique there, so a single-column cursor would silently drop every remaining row of a group whose page boundary fell inside it and then fail the manifest row-count check. Staged refresh work (`staged_hr_sources`/`staged_hr_samples`) is local operational state and is deliberately NOT exported. Restore order is sources → contributions/coverage/projections; clearing runs contributions before sources because contributions reference `health_source_records` with `ON DELETE RESTRICT`. Archives older than v22 are initialized by `CoverageRestoreLoader` as `LEGACY_WARM`/`LEGACY_UNKNOWN` at generation 0 — the same state migration 21→22 produces — so restored legacy minutes stay pending an authorized refresh and tiers are never mixed by concatenation.
5. **Private Staging & Safe Lifecycle:** The encrypted archive is staged directly into a private app-owned staging directory (`cacheDir/backup-staging/<operationId>.zip`). On any error or cancellation, the incomplete staging file is deleted immediately and database maintenance state is reset (`MaintenanceMarkerStore.clear()`). Once encrypted staging completes successfully, the maintenance gate is released before publishing the encrypted archive to the external SAF destination. Staging orphans from crashed process runs are pruned on startup by `CachePrune` / `DatabaseReadyStartupInitializer`.

**Password Rotation & Verified Archive Publication (WP-16 / SEC-002):**
Password rotation is an atomic, service-owned lifecycle coordinated by `BackupRotationService`:
1. **Service-Owned Lifecycle & Observation:** `BackupService.rotatePassword(newPassword)` owns the complete rotation procedure. The UI (`LocalBackupViewModel`) delegates exclusively to `rotatePassword` and never writes password hashes unconditionally. `BackupService` exposes structured lifecycle progress via `StateFlow<BackupOperationState>` across phases: `IDLE`, `PREPARING`, `STAGED`, `PUBLISHING`, `VERIFIED`, `CREDENTIAL_COMMITTED`, `CLEANUP`, and `COMPLETE`.
2. **Crash-Resilient Encrypted Operation Journal:** Across process death or app termination, rotation is tracked in `BackupOperationJournal` (`filesDir/backup_rotation_journal.enc`), encrypted via `EncryptionManager`. The journal persists protocol version, directory identity, lifecycle phase, encrypted old/new passwords, target password hash, archive rotation entries (`ArchiveRotationEntry`), and generation timestamp. Startup and re-entry passes inspect both journal and saved credential. A `VERIFIED` journal whose target password hash already matches the saved credential is treated as committed, closing the DataStore-to-journal crash window. Uncommitted operations roll back staged and newly published archives; committed operations retain the new archives and finalize by pruning old archives.
3. **Collision-Safe Publication (`publishNew`):** `BackupStore.publishNew(source: File, name: String): BackupLocation` (implemented in both `FileBackupStore` and `SafBackupStore`) publishes each replacement archive to a unique collision-safe location without assuming rename atomicity. In `FileBackupStore`, the file is copied to a `.tmp` file before atomic rename to destination. In `SafBackupStore`, the document is created with a unique timestamped name and streamed directly.
4. **Verified Archive Publication:** `VerifiedArchivePublisher` performs an immediate post-publication read-back from the target store (`store.read(location)`) and validates archive integrity and JSON counts using `RestoreInventoryValidator` under the new password. If validation fails or the archive cannot be decrypted, the published file is deleted immediately and rotation rolls back.
5. **Atomic Credential Commit & Safe Cleanup:** Old archives are never deleted until all replacements are staged, published, and verified. Only after every archive verifies does `BackupSettings.updateBackupPasswordHash(newHash)` commit the new password hash to DataStore. Old archives are then deleted in the `CLEANUP` phase. On any failure prior to credential commit, rollback deletes published and staged files, leaving pre-existing archives intact and decryptable with the original password.

**Staged Restore Design:**
Restore is staged and pre-validated. Before any database modifications occur, `RestoreInventoryValidator` executes a read-only streaming inventory and count validation pass: it verifies the archive JSON structure, rejects duplicate top-level keys, validates that declared row counts are non-negative and exactly match observed decoded record counts, and enforces minimum required tables via `BackupInventoryPolicy.requiredTables(version)` (core tables for v5–9; vitals, sources, and buckets added in v10; workout routes added in v11; VO2 Max added in v19; schema v20 maintains table parity as dirty work is regenerated; schema v21 adds workout TRIMP metadata; schema v22 adds `minuteCoverage` and `hrSourceMinuteContributions`).

Database replacement is atomic within a Room transaction:
1. **Child-Before-Parent Clearing:** All health tables are cleared in strict child-before-parent order: routes (`workout_route_points`), sleep stages (`sleep_stages`), HR/HRV (`heart_rate_records`, `hrv_records`), warm minute buckets (`hr_minute_buckets`), vitals/steps/VO2 (`weight_records`, `body_fat_records`, `blood_pressure_records`, `oxygen_saturation_records`, `body_temperature_records`, `step_records`, `vo2_max_records`), daily summaries (`daily_summaries`), sleep/workout parents (`sleep_sessions`, `workouts`), and health source records (`health_source_records`). Ephemeral dirty ranges (`dirty_ranges`) are wiped and regenerated on restore, and mutation state (`health_mutation_state`) is reset to singleton initial state with `sourceGeneration` loaded from the manifest. Device-local state (`insight_dismissals` and `audit_events`) is retained under documented app ownership and never cleared during restore.
2. **Stable Parent-Before-Child Streaming:** Records stream from the backup archive in stable relational order independently of JSON field ordering via two passes (Pass 1: parent entities `health_source_records`, `workouts`, `sleep_sessions`; Pass 2: child entities `heart_rate_records`, `hrv_records`, `workout_route_points`, and remaining vitals tables).
3. **Transaction Verification:** Before commit, `RestoreDatabaseOperations` verifies that actual inserted database counts match observed counts and executes `PRAGMA foreign_key_check`. Any foreign key or count violation throws and rolls back all database modifications, leaving pre-existing data completely intact.

**Two-Resource Restore Coordination & Startup Recovery (WP-16 / ARCH-001):**
Room SQLite database and DataStore preferences are separate atomic resources. To prevent mixed-generation states (e.g. newly restored database scored against stale pre-restore preferences or premature recommendation backfills running with wrong thresholds), `LocalRestoreManager` delegates execution to `RestoreMaintenanceCoordinator`:
1. **Maintenance Gate & Durable Journal:** `RestoreMaintenanceCoordinator` acquires the P2 maintenance gate (`HealthMutationCoordinator.withMaintenance(operationId)`). Before any database modification occurs, it serializes and encrypts the restore payload identity, restored generation ID, preferences snapshot, and credentials into an external encrypted journal file (`RestoreOperationJournal`, `filesDir/restore_operation_journal.enc`) via `EncryptionManager`, recording phase `VALIDATED`.
2. **Atomic Database Replacement:** In a single Room transaction (`RestoreDatabaseOperations`), all health tables are cleared child-before-parent, populated via stable parent-before-child streaming, verified for row counts and foreign keys (`PRAGMA foreign_key_check`), and committed with `HealthMutationStateEntity` recording `sourceGeneration`, `maintenanceOperationId`, and `maintenancePhase = "DATABASE_COMMITTED"`. Dirty work spanning all restored retained dates is regenerated (`DirtyRangeEntity`). The journal advances to `DATABASE_COMMITTED`.
3. **Preferences & Layout Application:** DataStore preferences (`SettingsRepository`) and layout configurations (`CardConfigurationRepository`, `VitalsLayoutRepository`, `SleepLayoutRepository`, `WorkoutsLayoutRepository`, `WorkoutDetailLayoutRepository`) are applied by `RestorePreferencesApplier`. Legacy archives lacking modern preference keys receive safe defaults. If preference application fails, a `RestorePartialSuccessException` propagates out, keeping `maintenanceOperationId` and `maintenancePhase = "DATABASE_COMMITTED"` active in SQLite, while the journal remains at `DATABASE_COMMITTED`. Crucially, `RestoreRecommendationCoverageChecker` is NOT scheduled prematurely on preference failure.
4. **Caches & Tokens Reset:** Upon successful preference commit (`PREFERENCES_COMMITTED`), the coordinator transitions to `CACHES_RESET`: it resets differential Health Connect Changes API tokens (`HealthChangeTokenStore.clearAll()`), clears any existing resync checkpoint (`ResyncCheckpointStore.clear()`), and schedules recommendation coverage recomputation (`RestoreRecommendationCoverageChecker.scheduleRecomputeIfIncomplete()`).
5. **Completion & Release:** The journal records `COMPLETE`, then the P2 maintenance gate is released in `HealthMutationStateEntity` (`setMaintenance(null, null)`), and only then is the journal deleted. Recovery of `COMPLETE` is idempotent with either a pending or already-cleared marker and does not replay completed preference restoration. Startup checks maintenance after recovery even when recovery returns `false`, remaining retryable until the marker clears.
6. **Startup Recovery:** On application launch, `DatabaseReadyStartupInitializer` runs `RestoreMaintenanceCoordinator.recoverInterruptedRestoreOnStartup()` before historical baseline backfill or background workers are admitted. If an interrupted restore is detected at `DATABASE_COMMITTED` (either in SQLite or journal), preferences and layouts are replayed from the encrypted journal, tokens and checkpoints are reset, recompute is scheduled, and maintenance is released. If an interruption occurred prior to database commit (`VALIDATED`), the orphaned journal and maintenance marker are cleared, leaving the original database and preferences intact. Concurrent mutations enter `HealthMutationCoordinator.withMutation`; the coordinator checks the durable maintenance marker under the same mutex and rejects them while recovery is pending.

For legacy v5/v6 payloads, legacy HR/HRV composite IDs normalize to `(sourceRecordId, timestampMs)` by removing only an exact trailing `_<timestampMs>` suffix. As of v10, backups carry `health_source_records` and `hr_minute_buckets`; HR/HRV rows serialize the integer `sourceRecordRef` directly, and restore re-decodes older schema-7–9 `sourceRecordId`-format rows back into `sourceRecordRef` via `SourceRecordDao.getOrCreateSourceRef`.
In addition, `RestoreDatabaseOperations.regenerateRestoredDirtyWork` regenerates a dirty range spanning all retained dates from the earliest to the latest summary date, ensuring recalculation runs cleanly over restored history.

**Encryption & Key Management:**
Local encryption keys are versioned (e.g., `readylytics_master_key_v1`) and protected via Android Keystore.
On supported devices, keys are StrongBox-backed, with fallback to standard Keystore. Current key version
and StrongBox status are tracked in `KeyMetadataStore` (backed by SharedPreferences). `DatabaseKeyRotator`
implements and tests an in-place SQLCipher rekey operation, but no production caller currently wires that
operation into runtime key management. Keys are hardware-bound and do not support cloud backup.

**Idempotency contract:** every DAO upserts keyed on a stable identity. `HeartRateDao`/`HrvDao`
use a conflict-targeted `INSERT ... ON CONFLICT(sourceRecordRef, timestampMs) DO UPDATE SET
beatsPerMinute=excluded.beatsPerMinute (or rmssdMs=excluded.rmssdMs), recordType=excluded.recordType,
sessionId=excluded.sessionId, deviceName=excluded.deviceName WHERE (mutable columns differ)` (a plain
`@RawQuery` bridge with bound multi-row SQL, at most 100 rows / 600 binds per statement,
inside transactional `upsertAll`; Room's writable transaction wrapper preserves Flow invalidation)
— this updates mutable columns in place with a stable `rowId` and is a near-no-op (SQLite `changes() = 0`)
on an identical re-ingest, unlike the former `@Insert(onConflict = REPLACE)` which deleted+reinserted and rotated
`rowId`. `SourcePayloadWriter` authoritatively replaces complete source payloads (`replaceHeartRateSources`/`replaceHrvSources`)
using `SourceRefResolver` (PERF-001) to bulk-resolve source identities within the same transaction as sample writes.
For each page of sources, `SourceRefResolver.resolveAll` batches lookups and inserts in 250-source chunks using bulk `IN` queries
and `INSERT OR IGNORE` to create missing source records in two statements per chunk instead of one round-trip per parent;
this eliminates the previous quadratic transaction scaling (one per parent) and replaces it with linear scaling per bounded row group (`PAGE_TRANSACTION_MAX_ROWS = 5_000`).
Once all sources in the page are resolved, `SourcePayloadWriter` groups payloads by row budget (`groupedByRowBudget`), opens one transaction per group, resolves all sources in that group in bulk, then upsets each payload's samples
in 500-row materialization chunks, with the HR/HRV DAOs subdividing each into 100-row SQL statements, and deletes only old child timestamps absent from the complete new parent payload.
Before replacing, the writer skips a source whose metadata and rows are unchanged. Row identity compares only
Health Connect-owned fields (timestamp, `beatsPerMinute`/`rmssdMs`, `deviceName`) and deliberately ignores
`recordType`/`sessionId`: those links are owned by `SessionLinkReconciler`, which re-derives them over the complete
sync range after every ingest, whereas the mapper's per-segment links are provisional. Comparing them made every
unchanged overnight source look replaced on each sync (a generation bump plus an `AUTHORITATIVE_SOURCE_REPLACEMENT`
ticket per source, flip-flopping with the reconcile pass; #295/#302).
The `WHERE` predicate ensures numeric updates and the session-link reconciler's post-ingest re-tags still propagate. All other
DAOs use `@Upsert` keyed on the stable primary key, so
re-fetching a record replaces rather than duplicates. Workout bulk ingestion is a raw-record
merge rather than an unconditional replacement of every column. `RoomHealthIngestionStore`
updates Health Connect-owned workout fields for the stable workout `id` while preserving the
existing nullable `modelTrimp`, because that column is scoring-owned derived state. New rows and
rows already invalidated to `modelTrimp = null` remain null until their scoring day is recomputed.
Route points ride the same workout ingest: each `WorkoutInput.routePoints` list is inserted into
`workout_route_points` after deleting prior points for that workout ID via
`WorkoutRoutePointDao.deleteForWorkouts(...)` in the same transaction as the parent workout,
preventing duplicate points across repeated syncs or resync passes. The delete/insert is scoped to
**workouts whose current pass actually produced route points** — a pass that read no route (transient
`RemoteException`/IO error, or revoked route consent, both of which degrade to `NoData`) leaves the
stored points untouched. For the same reason `totalDistanceMeters`/`avgSpeedKmh`/`elevationGainMeters`
fall back to the existing row when the fresh input is null, and a stored `routeState = IMPORTED`
survives a routeless pass. This mirrors `persistSingleWorkoutRoute` and keeps the ingestion
idempotency contract (a failed pass never destroys prior valid data). This null-coalescing
`persist`/`persistWorkouts` path is the bulk resync's own multi-workout commit and is unrelated to
`persistPreparedWorkouts` (H5/WP-09, see above) — the single-workout delta path the Changes API
sync uses, whose `ReadOutcome`-typed merge distinguishes "denied" from "authoritatively absent"
where a bare nullable field cannot.
There is no blanket `deleteAll()` in the sync path — a worker that dies mid-resync leaves prior
valid data intact, and a retry re-runs the same range cleanly. `DailySummaryDao` additionally
exposes `updateBaselines()` and `clearFrozenBaselinesBetween(fromMs, toExclusiveMs)` (the only
up-front baseline mutation during sync/resync, scoped to the recomputed scoring range and rebuilt
in the same walk-forward pass).

**Stable-order scoring contract:** sleep HR/HRV DAO reads used by the scoring pipeline return
deterministic order (`timestampMs`, then stable `sourceRecordRef`, or BPM plus timestamp/ref for
percentile queries). This keeps HRV means, percentile HR picks, frozen-baseline replay, and
near-boundary Sleep/Readiness display rounding stable across app-open recalculation, background
sync, and historical resync. Recent sync and historical resync both run `SessionLinkReconciler`
after ingestion so overlap upserts cannot replace canonical session links with mapper-local links
before scoring.

### 1.4.1 Concurrency, Lock Hierarchy, and Atomic Transaction Boundaries (WP-04)

**Lock Hierarchy & Mutual Exclusion:**
To guarantee safe concurrency between foreground daily sync, background historical resync, data retention cleanup, warm-tier rollup, and backup/restore, the application uses one application-scoped mutation owner with a strict, unidirectional lock hierarchy:
```
HealthMutationCoordinator -> calculationMutex -> Room transaction
```
1. **`HealthMutationCoordinator` (`withMutation`, `withMaintenance`)**: Application-scoped owner backed by a coroutine `Mutex`. All mutation entry points (Health Connect ingestion, retention cleanup, data rollup, startup backfill, restore, and backup snapshot capture) acquire this coordinator. Before admitting any ordinary mutation, it inspects durable state (`stateDao.current().maintenanceOperationId == null`). If a durable maintenance operation is pending or running, ordinary mutations fail fast. `withMaintenance(operationId)` records and validates the operation ID in `health_mutation_state` under the coordinator lock and only clears durable state upon verified completion. Cancellation or failures release in-memory locks while leaving durable recovery state intact. The coordinator supports reentrancy for the owning coroutine (`MutationOwner` marker in coroutine context matching this coordinator instance and current `Job`), enabling nested `withMutation` calls without deadlocking, while non-owning coroutines (including child jobs) serialize against the mutex.
2. **`calculationMutex`**: Guards daily scoring computations in `ScoringRepositoryImpl`, preventing concurrent score derivations for overlapping days.
3. **Room Transactions**: Leaf SQLite transactions executed via `RoomTransactionRunner` or `SupportSQLiteDatabase.runInTransaction`.

**Settings Recompute Serialization & Maintenance Deferral (WP-07):**
Interactive settings adjustments that affect the current day's scoring (`SleepSettingsViewModel`, `ThresholdSettingsViewModel`, `UserUseCase.updateBirthday`) must not run concurrently with active ingestion, historical resync, or maintenance operations. Rather than calling `ScoringRepository.computeAndPersistDailySummary(today)` directly, all settings call sites route through the `RecomputeToday` interface (`RecomputeTodayUseCase` in `core:scoring`, bound in `app`'s `FeaturePortModule`). `RecomputeTodayUseCase` executes within `HealthMutationCoordinator.withMutation`. If maintenance is pending, it catches the maintenance condition, schedules a bounded one-day resync worker via `WorkerScheduler.scheduleResyncWorker(recomputeOnly = true, startDate = day, endDate = day, trigger = RecalcTrigger.SETTINGS_CHANGE)`, and returns `Result.Failure(code = "MAINTENANCE_PENDING")`. Cancellation propagates without scheduling or swallowing. For birthday updates in `UserUseCase`, preferences are written in strict sequence: birthday is persisted, automatic max HR is updated if enabled, today is recomputed via `RecomputeToday.execute(today)`, and finally the durable historical recompute pass is enqueued.

**The Two Atomic Transaction Boundaries:**
The architecture couples health data changes to durable rescoring via two distinct transaction boundaries:

1. **Atomic Mutation Boundary (Ingestion & Maintenance):**
   - Whenever raw records are deleted or upserted by Health Connect ingest, old and new date extents are resolved using the stored scoring timezone. Data *aging* (retention cleanup, hot→warm rollup) is deliberately excluded: it never journals dirty work, because retained summaries are frozen snapshots computed while the aged data still existed. Tickets journaled with the retired `HOT_TIER_ROLLUP`/`RETENTION_CLEANUP` reasons by older builds are dropped by `DirtyRangeStore.discardRetiredAgingTickets()` at startup and in `HistoricalRecomputeOrchestrator`.
   - Inside a single atomic Room transaction, raw data mutations are applied to SQLite, `health_mutation_state.sourceGeneration` is incremented (a data revision counter, not a timestamp; identical replays do not increment it), and dirty date extents (`[earliestAffectedDay, today]`) are appended to `dirty_ranges`. **PERF-003 (Task 8) exception:** `DataRollupManager`'s hot→warm rollup no longer increments the generation and mutates SQLite inside one transaction per day — `MinuteRollupStreamer` streams and groups outside any transaction, `nextGeneration()` is captured once per bounded group, and only that group's own publish + delete run inside a transaction, which re-validates the captured generation before writing. This keeps the same "generation bump and its data mutation commit together" guarantee at group granularity instead of day granularity, while keeping CPU-heavy percentile/histogram aggregation out of the writer transaction entirely (PERF-003).
   - WorkManager enqueue never precedes the database commit. If process death or crash occurs before enqueue, `DatabaseReadyStartupInitializer` queries `dirtyRangeStore.pending(100)` at startup and enqueues a recompute-only pass (`RecalcTrigger.STARTUP_PENDING_DIRTY`, detail listing each ticket's `reason:next..end`), closing the crash gap. The daily sync drains tickets inside its inline reach (see `DailySyncUseCase`), so this gate should only fire for genuinely missed work. The request carries `RecomputeScope.PendingTickets`, so the worker drains only the pending tickets' span (`pendingTicketRange`: earliest `nextDay` .. latest `endInclusive`), not the full retained window.

2. **Atomic Publication Boundary (Scoring & Acknowledgment):**
   - `ScoringRepositoryImpl.computeAndPersistDailySummary` captures the source generation and every
     dirty ticket whose next day matches the target date through `ScoringDayDataLoader.captureDayPublication`
     before reading scoring inputs. This per-day query is not limited to the worker's 100-ticket scheduling batch.
   - Workout canonical updates and their provenance metadata are staged in memory in `ProcessedWorkoutDay`.
   - `ScoringDayDataLoader.persistDayAssembly` rejects `Unavailable` results without writing. For a
     `Computed` or `Absent` result it calls `DirtySummaryPublisher.publishDay` with the captured publication.
   - A single Room transaction checks that source generation is unchanged and maintenance is idle,
     writes the daily summary and canonical workout metadata, advances every captured ticket using
     its original ID/generation/cursor, and deletes completed tickets. A failed cursor check or write
     rolls the entire transaction back. `captureDay`/`publishDay` is the sole publication protocol;
     `dirty_ranges.scoringSnapshotId` remains diagnostic metadata and is not a publication fence.
   - Before selecting work, the resync worker discards wholly expired dirty tickets and trims expired
     prefixes to the shared retention boundary. This prevents aged tickets outside the permitted
     recompute window from occupying the scheduling batch indefinitely.
   - If a concurrent mutation arrived during computation (`liveGeneration != expectedSourceGeneration`), the publisher rejects acknowledgment and rolls back the transaction, returning `false`. The unacknowledged dirty range remains intact in SQLite, guaranteeing that the newer revision is recomputed without losing historical invalidation state.
    - A successful `Absent` publication advances the dirty ticket cursor exactly like `Computed` (both are genuinely complete candidates). A failed publish or an `Unavailable` assembly never advances it. Of the four walk-forward contexts: `WalkForwardContexts.trimp` is mutated per-day by this pipeline (`DailyTrimpComputer.publishTrimpToContext`), and that mutation is applied by the caller only *after* a successful write (`commitWalkForwardContexts()` strictly after `persistDayAssembly` returns `true`). `WalkForwardContexts.fatigue` (WP-22) uses dual-cursor preview/commit semantics (`morningCursor` and `dayEndCursor`): morning residual fatigue evaluates provisional state via `morningCursor.previewThrough(wakeTimeMs)` without committing in-place, and day-end evaluates via `dayEndCursor.previewThrough(nextDayMidnightMs)`; both cursors are committed strictly *after* `persistDayAssembly` succeeds and the 1-day publication transaction commits, preventing failed or `Unavailable` assemblies from contaminating accumulator state. `WalkForwardRasWindow` tracks a rolling 6-day window of prior daily summaries seeded at run start, appending the newly committed summary and evicting the oldest strictly after `persistDayAssembly` succeeds. `baseline` and `vo2Max` are populated once up front per walk-forward run (`fetchWalkForwardBaselineContext`/`fetchWalkForwardVo2MaxContext`), with `baseline` memoizing per-night projections by `NightCacheKey(sessionId, sourceGeneration, scoringSnapshotId)`.

### 1.4.2 Assembly Status Gate — `DayAssembly` and `freshDaySummary` (WP-13)

Before C3/WP-13, recomputing a day (e.g. after a source deletion, or a transient failure partway
through assembly) could publish a `DailySummary` that mixed freshly computed fields with stale
derived fields silently carried over from a previous generation — e.g. a deleted sleep session's
score "ghosting through" because nothing in that pass happened to overwrite it. Two mechanisms
close this gap:

- **`DayAssembly`** (`core/model/.../domain/scoring/DayAssembly.kt`) is the explicit tri-state
  result of assembling one day, threaded through the whole chain —
  `FinalSummaryAssembler.assemble` → `DayAssembler.computeDay`/`finalizeAssembly` →
  `ScoringDayDataLoader.persistDayAssembly` / `DirtySummaryPublisher.publishDay` — replacing the old
  `assemble(...) ?: previous` fallback pattern:
  - `Computed(summary)` — the day's required source input (its sleep session) was present. A full
    derived candidate, safe to publish and to seed the next day's walk-forward state.
  - `Absent(summary)` — the required input was **confirmed missing in Room at the captured
    authoritative generation** (e.g. its only sleep session was deleted). Still a genuinely
    complete, publishable candidate: independent inputs (steps, vitals, load/TRIMP/RAS) are
    computed normally, only the sleep-dependent fields are explicitly nulled and flagged
    no-data (`RecoveryFlag.HRV_MISSING` / `ReadinessResult.diagnostics.hrvMissing`) rather than
    silently left at whatever a prior generation had. A Health Connect permission *denial* is not
    a Room absence and must never itself produce `Absent` — HC read failures do not delete local
    Room rows, so the required-input check is always a Room read (`ScoringDayDataLoader`'s
    session/summary loads), never an HC call outcome.
  - `Unavailable(reason)` — assembly could not complete this pass (a transient failure at the
    base/calibration-gate/readiness/final/recommendation assembler boundary, each converting its
    own exception into a fixed internal reason code — `BASE_ASSEMBLY_FAILED`,
    `CALIBRATION_GATE_FAILED`, `READINESS_ASSEMBLY_FAILED`, `FINAL_ASSEMBLY_FAILED`,
    `RECOMMENDATION_ASSEMBLY_FAILED` — never raw exception text, which
    must never leak into a persisted field or user-facing string). The caller leaves the previous
    complete day, its canonical workout values, and its dirty ticket entirely alone — no partial
    merge, no "new load with old readiness." `CancellationException` always rethrows rather than
    degrading to `Unavailable`.
- **`freshDaySummary(date, previous)`** (`core/scoring/.../domain/scoring/FreshDaySummary.kt`) is
  the single place a fresh candidate is built from. It carries forward **only** the frozen
  baseline/calibration snapshot fields that `ResolveDailyBaselinesUseCase`/`ComputeSleepMetricsUseCase`
  already treat as "this snapshot is still valid, don't recompute it" (guarded by
  `baselineCalculatedAtDate != null`) — `baselineCalculatedAtDate`, `hrMax`, `snapshotProfile`,
  `snapshotCalibrationPhase`, `hrvSigmaPrior`, `rasScalingFactor`, `baselineObservationCount`,
  `hrvMuMssd`, `hrvSigmaMssd`, `rhrBpm`, `rhrSigma` — plus the independent `stepCount` input
  (immediately overwritten by this pass's own step read where available;
  `ScoringRepositoryImpl.withStepCount`). **Every derived output** — `sleepScore`,
  `sleepDurationMinutes`, `nocturnalHrv`, `readinessResult`, `workoutRecommendation`, load/RAS/TRIMP
  totals, VO2 Max, etc. — comes back at its default (`null`/`ReadinessResult.EMPTY`), because the
  assembler chain always recomputes those fields in the same pass; a fresh candidate must never let
  a stale value from a previous generation survive assembly by omission. `BaseSummaryAssembler`
  calls `freshDaySummary(context.targetDate, context.dailySummary)` as its starting point instead of
  copying `context.dailySummary` wholesale. `RoomHealthIngestionStore.clearFrozenBaselines` already
  nulls exactly the copied-field set up front when a mutation invalidates the frozen snapshot, so a
  source deletion correctly forces full baseline recomputation rather than resurrecting stale
  metadata.
- **On absent sleep**, `MorningRecommendationAssembler` independently resolves no candidate morning
  session and returns an explicit no-sleep `WorkoutRecommendationDecision` (`noSleepInput`) rather
  than carrying forward a stale recommendation snapshot; valid independent steps/vitals/load data
  computed earlier in the same pass are left untouched.
- `Resource`-style availability states used to represent `Unavailable` in domain/UI layers must
  carry only the fixed reason codes above — never raw exception text — keeping the "no exception
  text in a persisted field or user-facing string" invariant from §1's ingestion-layer rules
  consistent all the way through the scoring layer.

### 1.5 Body Temperature — 14-day baseline, elevated-deviation threshold, and display surfaces

Raw ingestion, the nightly-average `avgSleepingBodyTemp` cache, and the entity/table shape are
covered above (§1.3, §1.4 version-9 note, entity table). This subsection covers everything built on
top of that cache — all of it deliberately outside `domain/scoring/**` and never read by any scoring
formula:

- **Baseline.** `BodyTemperatureBaselineCalculator`
  (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/BodyTemperatureBaselineCalculator.kt`)
  is a pure-Kotlin plain trailing average over the 14 calendar days immediately before the target
  date (`BASELINE_WINDOW_DAYS = 14`); it returns `null` ("Calibrating") until at least 14 non-null
  `avgSleepingBodyTemp` values exist in that window. `bodyTemperatureStatus(today, baseline, threshold)`
  (in `VitalAssessment.kt`, `core/model/.../domain/model/`) flags a day when `|today − baseline| >= threshold`,
  in either direction. This is intentionally independent
  of the HRV/RHR scoring-baseline machinery (`BaselineComputer`, `ScoringHistoryRepository` — see
  §2.4): a plain average rather than a log-normal EWMA, computed from the already-cached display
  field, and never persisted anywhere the scoring pipeline reads from.
  `BodyTemperatureBaselineProvider`
  (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/BodyTemperatureBaselineProvider.kt`)
  exposes `observeBaseline(date)` for one selected date at a time — mirroring how
  `HrvBaselineProvider` is consumed — by observing `DailySummaryRepository` emissions for the
  14-day window and delegating to the calculator. Room summary emissions (including recalculation)
  recompute this display-only baseline reactively, while scoring-zone preference changes
  independently resubscribe its window.
- **Elevated-deviation threshold.** A user-configurable preference,
  `UserPreferences.bodyTempElevatedThresholdCelsius`
  (`core/model/src/main/kotlin/app/readylytics/health/core/model/data/preferences/UserPreferences.kt`), default
  `1.0f`, clamped to `[0.25, 1.5]` °C
  (`SettingsDefaults.BODY_TEMP_ELEVATED_THRESHOLD_CELSIUS` /
  `MIN_BODY_TEMP_ELEVATED_THRESHOLD_CELSIUS` / `MAX_BODY_TEMP_ELEVATED_THRESHOLD_CELSIUS`,
  `core/model/.../data/preferences/SettingsDefaults.kt`; validated by
  `SettingsValidators.BODY_TEMP_ELEVATED_THRESHOLD_RULE`). `ThresholdPreferences.updateBodyTempElevatedThreshold`
  persists it (coerced) to proto DataStore; `ThresholdSettingsViewModel`/`ThresholdSettings.kt`
  (`feature/settings/`) expose it as a slider (0.25°C step) that survives app restart. This threshold
  only feeds the dashboard-card/Vitals-chart deviation badge below — it is never read by
  `domain/scoring/**`.
- **Dashboard card.** `DashboardMetricPresentationFactory` (§3, `feature/dashboard/.../presentation/`)
  builds `CardId.BODY_TEMPERATURE`'s `UniversalMetricPresentation` from `summary.avgSleepingBodyTemp`,
  the resolved baseline, and `preferences.bodyTempElevatedThresholdCelsius`: `MetricStatus.CALIBRATING`
  when there's no reading yet, `NEUTRAL` while the baseline itself is still calibrating (shows a
  "Calibrating" secondary label), `WARNING` when `bodyTemperatureStatus(...)` (core/model
  `VitalAssessment.kt`) returns `WARNING` — `abs(value − baseline) >= threshold` — else `NEUTRAL`.
  Value/unit display converts through `UnitConverter.celsiusToDisplayTemperature`
  per `preferences.unitSystem` (°C/°F), and the secondary text shows the signed delta from baseline in
  the same display unit. The card is registered in `DashboardCardCatalog` (VALUE/BAR/GAUGE modes) and
  gated end-to-end on the optional `READ_BODY_TEMPERATURE` permission: `CardManagementDelegate`
  (`feature/dashboard/.../domain/dashboard/CardManagementDelegate.kt`) refuses to persist
  `CardId.BODY_TEMPERATURE` as visible — and `DashboardFlowIntermediate`'s card-state flow filters it
  out of the live management sheet — whenever `hasBodyTemperaturePermission()` reports `false`, so a
  revoked permission both hides the card and cannot silently re-enable it later.
- **Vitals trend chart.** `ObserveVitalsOverviewUseCase` (`feature/vitals/.../usecase/`) observes
  the per-day baseline via `BodyTemperatureBaselineProvider.observeBaseline(date)` alongside the existing
  HRV/RHR/SpO2 trend series. Room summary emissions (including recalculation) recalculate the
  display-only baseline stream, while scoring-zone preference changes independently resubscribe its
  window, so the baseline/legend remains aligned with chart summary updates without date navigation.
  `VitalsStateFactory` converts the raw/baseline Celsius values to the display unit and
  derives fixed chart-axis bounds (35.5–39.0 °C, unit-converted). `VitalsTrendSection` renders it as
  a fourth `TrendChart`/`TrendCard` (test tag `BodyTemperatureTrendChart`) with the baseline plotted
  as a reference line, using the same shared Vico chart component as the other Vitals trends — no
   bespoke chart implementation. All four Vitals trends share one point-construction path
   (`VitalsStateFactory.buildVitalsChartSeries`): the range selector renders raw daily points for
   7D/30D, calendar-month averages for 180D, and ISO-week-octad (8-week) averages for 360D,
   bucketed by the pure-Kotlin `bucketBy`/`buildPeriodAverageSummary` in
   `core/ui/.../common/TrendPeriodAggregation.kt`. The RHR/HRV charts additionally
   plot a muted per-bucket *historical baseline* line (`historicalRhrBaseline`/`historicalHrvBaseline`)
   derived from each day's frozen baseline (`DailyMetricsMapper.rhrBaselineRounded`/
   `hrvBaselineRounded`, frozen-only rows; the RHR line honors `rhrBaselineOverride`). The whole-range average
   (`historicalRhrBaselineAverage`/`historicalHrvBaselineAverage`) drives the background zone bands
   (`historicalRhrZoneBands`/`historicalHrvZoneBands`); the "Baseline" legend scalar instead prefers
   the current day's frozen baseline (`VitalsPresentationState.rhr/hrv.baseline`, the same rounded
value the dashboard displays), falling back to the whole-range average only when the current day's
    baseline is unavailable — so the chart's baseline label always agrees with the dashboard.
    This overlay spans all four ranges at range-appropriate granularity:
    7D keeps one point per frozen day (unaveraged), 30D pairs days into non-overlapping 2-day
   buckets via `bucketByFixedSize` (anchored at the window's `startDate`, independent of
   `TrendGranularity`, with each point placed on its bucket's last day so the line ends on the
   window's final day), and 180D/360D keep the existing calendar `bucketBy` path unchanged. The
   whole-range average is always the mean of every frozen per-day baseline — never a mean of
   bucket averages. The flat today-baseline `HorizontalLine` is replaced by this line whenever
   historical baseline data is present, at any range; the legend scalar is labeled "Baseline" at
   every range. The averaged ranges additionally show a
   latest-bucket-vs-previous-bucket summary row (`PeriodAverageSummaryRow`) beneath the baseline
   legend; zone-band and baseline decorations apply unchanged since bucketed points keep the same
   day-offset x-axis.

---

## 2. Processing & Scoring Engine Pipeline (SQLite → Calculations)

**All calculation logic lives in `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/**` and is pure Kotlin (zero Android
dependencies).** Scoring code reads history through the `ScoringHistoryRepository` port in
`core/model`; its methods expose pure `SleepSession`, `HeartRateRecord`, `SleepHrSample`, and
`DailySummary` values rather than Room entities or DAO projections. The data-layer implementation
maps Room rows at that boundary with `SleepSessionMapper`, `HeartRateRecordMapper`, and
`DailySummaryMapper` in `core/database/.../data/mapper/`. The engine returns domain values and the
repository maps them back for persistence; the mapper serializes recovery flags, contributors, and
diagnostics from the domain `ReadinessResult` as one coherent result. This separation is an invariant — keep Room/DAO types
out of `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/**`.

### 2.1 Coordinator

| Component                       | Path                                       | Responsibility                                                                                                                                                                                                                                                                                                                                                                                          |
| :------------------------------ | :----------------------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `ScoringRepository` (interface)   | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/ScoringRepository.kt`   | Contract for daily computation in domain types: `computeDailySummary(day): DailySummary`, `persist(summary)`, `computeAndPersistDailySummary(day, steps?)`, `toReadinessResult(summary)`. Domain callers never depend on Room entity shapes; targetDate is explicit (no ambient `LocalDate.now()` defaults) and date resolution uses injected `Clock`. |
| `ScoringDayDataLoader`            | `core/database/src/main/kotlin/app/readylytics/health/core/database/data/repository/ScoringDayDataLoader.kt` | Single data loader owning all 10 Room DAOs for scoring pipeline data access: loads workouts, exercise HR samples, hot/warm merged minute buckets, sleep sessions, latest body metrics, historical daily summaries, and TRIMP points; handles `workout_records.modelTrimp` write-backs and daily summary persistence. `ScoringRepositoryImpl` (`core/scoring/.../domain/dailysummary`, bound to `ScoringRepository` in `app/di/RepositoryModule`) reaches SQLite only through this loader and its siblings. The scoring loaders return domain types only (`ScoringWorkout`, `SleepSession`, `DomainHeartRateSample`, `DailyRasValues`, `Vo2MaxReading`), never Room entities. `ScoringWorkout` is a partial view of a workout row, so the `modelTrimp` write-back re-reads the stored rows inside the publication transaction and changes only the model-TRIMP columns. The assemblers and computers reach the four loaders through ports in `core/model/.../domain/repository`: `ScoringDayStore` (`ScoringDayDataLoader`), `ScoringSeriesSource` (`ScoringSeriesLoader`), `ScoringHeartRateSource` (`ScoringHeartRateDataLoader`) and `ScoringBodyMetricsSource` (`BodyMetricsDataLoader`), bound in `ScoringInputBindingsModule`. The captured publication crosses `ScoringDayStore` as an opaque `DayPublicationHandle`. |
| `ReadinessSummaryCoordinator`     | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ReadinessSummaryCoordinator.kt` | Coordinates sleep aggregation (`resolveSleepAggregation`) and calibrated/uncalibrated daily summary finalization (`computeUncalibratedSummary`, `computeCalibratedSummary`). It is `suspend` and reads through the `ScoringDayStore`, `ScoringSeriesSource` and `ScoringHistoryRepository` ports; the pure part of the sleep aggregation is `aggregateSleepDay` in `SleepAggregation.kt` next to it; hence the `Coordinator` suffix rather than `*UseCase`. Internal parameter-object decomposition (pure relocation, no new data hop): both compute methods now take a shared `ReadinessBaseInputs` (session, currentSessionIds, baseSummary, avgSpo2, avgBodyTemp); `computeCalibratedSummary` additionally takes `CalibratedScoringContext` (targetDate, zoneId, nextDayMidnightMs, dailyTrimpRaw, trimpEverydayHr, initialBaselines, scoringConfig, prefs, sleepDayPolicy, trimpContext, baselineContext, runContext) and its trimp-bucketing preamble was extracted into the private `resolveTrimpSeries` helper. Formulas unchanged. |
| `LoadSeriesResolver` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/LoadSeriesResolver.kt` | Resolves the 84-day TRIMP history (walk-forward context or `ScoringSeriesSource` query) and tracking start, substitutes the caller's TRIMP for the target day, and runs `BuildLoadSeriesUseCase`. The readiness pass resolves twice: with the day's real TRIMP for the stored ATL / CTL / strain ratio / load score, and with zero TRIMP for the wake-time load score that Readiness reads (§2.5.2). `MorningRecoveryLoader` supplies zero (§2.11.2) |
| `RasTotalsComputer`               | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/RasTotalsComputer.kt` | Internal decomposition of `ScoringRepositoryImpl` (extracted from `computeRas`/`sumRasLastSixDays`): computes daily RAS and total-RAS fields (workout-only and everyday-HR) from raw TRIMP + frozen/session scaling factor, summing the previous six days' summaries via `ScoringSeriesLoader.loadPreviousDaysRas`. Pure relocation — no new data source, no schema change, formulas identical. |
| `ScoringDayContextResolver`       | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringDayContextResolver.kt` | Internal decomposition of `ScoringRepositoryImpl`: resolves the per-day `ScoringDayContext` (scoring zone, midnight boundaries, `SleepDayPolicy`, prior `DailySummary`, frozen `InitialBaselines`, `ScoringConfig`) via `scoringConfigFactory` + `ResolveDailyBaselinesUseCase` + `ScoringHistoryRepository`. Pure relocation. |
| `DayAssembler`                    | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/DayAssembler.kt` | Hilt-injected `@Singleton` decomposition of `ScoringRepositoryImpl`: assembles one scoring day without persisting (`computeDay` → `ScoringDayContextResolver` → `DailyTrimpComputer` → `ReadinessSummaryCoordinator.resolveSleepAggregation` → `RasTotalsComputer` → `FinalSummaryAssembler` → telemetry + `MorningRecommendationAssembler` via `finalizeAssembly`), returning a `ComputedDay` (the `DayAssembly`, staged `modelTrimp` updates, and a `commitWalkForwardContexts` lambda the repository invokes only after a successful persist -- or, on the non-persisting `computeDailySummary` path, after confirming a genuine candidate -- never speculatively). Runs on the injected `@DefaultDispatcher`. Pure relocation. |
| `WalkForwardContextLoader`        | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/WalkForwardContextLoader.kt` | Hilt-injected `@Singleton` decomposition of `ScoringRepositoryImpl`: backs the `ScoringRepository.fetchWalkForward*Context` methods (TRIMP, baseline, fatigue, RAS, VO2 Max), fetching each shared walk-forward context once per range via `ScoringSeriesLoader`/`BodyMetricsDataLoader`/`BaselineComputer`/`ScoringHistoryRepository`/`ResidualFatigueComputer`. Pure relocation. |
| `DailyTrimpComputer`              | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/DailyTrimpComputer.kt` | Internal decomposition of `ScoringRepositoryImpl`: computes workout TRIMP (`processWorkouts`, with `modelTrimp` write-back) and everyday-HR TRIMP (`resolveEverydayTrimp`), and publishes per-day TRIMP into the shared walk-forward `WalkForwardTrimpContext` (`publishTrimpToContext`). Pure relocation. |
| `BaseSummaryAssembler`            | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/BaseSummaryAssembler.kt` | Internal decomposition of `ScoringRepositoryImpl`: builds the base `DailySummary` (TRIMP/RAS/latest-body-metrics/sleep-aggregate fields) via `ScoringDayDataLoader.loadLatestBodyMetrics`. Pure relocation. |
| `CalibrationGate`                 | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/CalibrationGate.kt` | Internal decomposition of `ScoringRepositoryImpl`: hosts the "Calibrating" gate (`isCalibrated`, ≥ `MIN_SESSIONS_FOR_CALIBRATION` valid sessions) over the resolved `ScoringDayContext`. Pure relocation. |
| `ScoringTelemetry`                | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringTelemetry.kt` | Internal decomposition of `ScoringRepositoryImpl`: logs the RAS config telemetry line (`appliedSf`, physiology profile, pre/post RAS totals). Pure relocation. |
| `ScoringHistoryRepository`        | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/ScoringHistoryRepository.kt` | Pure-domain history port used by baseline and sleep scoring. `ScoringHistoryRepositoryImpl` in `core/database` owns DAO access and converts persistence rows/projections to domain models before returning them; date-bearing summary reads require the scoring `ZoneId` so `DailySummaryMapper` preserves deterministic calendar-day identity. |
| `ScoringRepositoryImpl`           | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringRepositoryImpl.kt` | All entry points (`computeDailySummary(day)` and `computeAndPersistDailySummary(day, steps?)`) are serialized by `calculationMutex` because `computeDailySummary` writes `workout_records.modelTrimp` updates back to SQLite via `ScoringDayDataLoader`. `ScoringRepositoryImpl` no longer touches DAOs directly; all scoring data access flows through `ScoringDayDataLoader` (day loads, walk-forward trimp context, modelTrimp write-back, persist). `computeDailySummary(day)` orchestrates: data loader fetch → daily TRIMP/RAS → baseline resolve/freeze → sleep aggregation & finalize via `ReadinessSummaryCoordinator` → return domain `DailySummary`. `computeAndPersistDailySummary(day, steps?)` is the production sync entrypoint: it mutex-locks, snapshots preferences once, computes with that snapshot, optionally applies a fresh step count, then maps back through `DailySummaryMapper` and writes `DailySummaryEntity` using the **same scoring zone snapshot**. The "Calibrating" gate (< 7 sleep sessions in the last 42 days → raw sleep/recovery measurements only; Sleep Score, Load Score, and Readiness remain hidden) is hosted by the `CalibrationGate` collaborator. **Both sync flows recompute exclusively through this repository — formulas are never duplicated in the sync engine.** Day boundaries (`dateMidnightMs`), affected-date attribution, raw fetch windows, TRIMP bucketing, and persisted summary midnight all resolve through the **stored scoring timezone** (`UserPreferences.scoringZoneId` → `scoringZone()`, seeded once from the device zone by a DataStore migration), not `ZoneId.systemDefault()`, so identical SQLite + preferences reproduce identical scores across devices/timezones. Historical workout and everyday-HR TRIMP DAOs return timestamp/value rows; `TrimpDateBucketer` converts each timestamp with that stored zone before ATL/CTL aggregation, and the ATL/CTL history fetch start is derived from `targetDate.minusDays(84).atStartOfDay(zone)` rather than subtracting fixed 24-hour durations, so DST boundaries stay calendar-correct. The same stored zone is threaded through `DailySummaryMapper` when data crosses domain/storage boundary, plus `CircadianConsistencyRepository`, `HrvBaselineProvider`, `RhrBaselineProvider`, and `ComputeHistoricalBaselinesUseCase`. |

### 2.2 Resting HR (around waking) and sleeping HR

Two separate measures with separate baselines. They must never be substituted for each other.

| | Resting HR (RHR) | Sleeping HR |
| :-- | :-- | :-- |
| What it is | Median HR around the end of the core sleep | Low percentile of HR during the core sleep |
| Setting | `restingHrWindow` (default 30 min before to 10 min after waking) | `restingHrPercentile` (default 5th, range 1–15; the stored name predates the split) |
| Stored value | `restingHeartRate`, `restingHrRatio` | `sleepingHeartRate` |
| Stored baseline | `rhr_bpm`, `rhr_sigma` | `sleeping_hr_baseline_bpm`, `sleeping_hr_sigma` |
| Drives | RHR cards, Vitals trend, heart-rate reserve in TRIMP, RAS, VO2 Max | Restoration, Sleep Score, Readiness, recovery flags, insights, morning recommendation |
| User override | `rhrBaselineOverride` | none |

`zRhr`, `rhrDeltaBpm` and `rhrScore` keep their historical names but are all based on **sleeping HR**.

| Component | Path | Model / inputs |
| :-- | :-- | :-- |
| `WakeRestingHrCalculator` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/WakeRestingHrCalculator.kt` | `calculate(core, window, zoneId, cache)` — reads both storage tiers through `getHeartRateRecordsByTimeRange` for `[max(wake − before, coreStart), wake + after)`, clipped to the end of the wake-up day (not the scoring day: a sleep that starts before the evening cutoff is scored on its start date and can end after midnight). Drops `EXERCISE` samples and values outside 30–100 bpm, averages per minute, then takes the median of the minutes, so that dense sampling after waking cannot dominate and raw and rolled-up data agree. Fewer than 3 minutes with data → `null`, with **no fallback to sleeping HR**. Naps never define the wake time. |
| `SleepingHrCalculator` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/SleepingHrCalculator.kt` | `calculate(sessionIds, percentile)` — the configured percentile over all samples of the core sleep's sessions. The scored night and the baseline nights share one rule, `nearestRankPercentile` (`core/model/.../domain/util/PercentileUtils.kt`). In a walk-forward the night comes from the run's night cache (§2.4). |
| `RestingHrBaselineComputer` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RestingHrBaselineComputer.kt` | Builds the nightly populations behind both baselines from the same valid nights (`historicalRhrWindow`). Shared by the live and the backfill path. |
| `BaselineComputer.computeHeartRateBaselinesBetween()` / `computeSleepingHrBaselineBetween()` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BaselineComputer.kt` | Live 30-day medians. The first returns both baselines from one pass over the prior nights and serves the daily scoring; the second returns the sleeping HR only and serves the morning recommendation, whose window ends at wake time. Both exclude the scored night and invalid nights (failed sleep validation). The historical-fallback read (no persisted baseline row yet) is bounded to the requested date's own scoring-zone day end, never `Clock.now()`/the system zone. |
| `historicalRhrWindow()` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/HistoricalRhrWindow.kt` | Pure, internal selector: `days.filter { it.scoreDay >= scoreDay - BASELINE_DAYS && it.scoreDay < scoreDay }`. The single membership rule shared by backfill (`computeDayBackfillBaseline`) and every live path of both baselines — see §2.4's WP-11 note for why the batched backfill needs it. Strictly excludes the current day `D` (half-open window `[scoreDay - BASELINE_DAYS, scoreDay)`), aligning with HRV's `priorSleepDays` contract and eliminating self-inclusion attenuation of the z-scores. |

**Window setting.** `RestingHrWindow` (before 0–60, after 0–30, 5-minute steps, at least 10 minutes in
total; `SettingsValidators.RESTING_HR_WINDOW_RULE`) is part of the scoring snapshot and of the resync
checkpoint identity. Changing it enqueues a recompute-only pass over the retained history, because
recomputing only today would compare a new-window RHR with an old-window baseline.

**Walk-forward cost.** `WalkForwardBaselineContext.wakeRestingHrCache` keeps each night's value (also
`null`) per window, so a resync reads each wake window once instead of once per overlapping baseline day.

### 2.3 Training Impulse (TRIMP) — multi-model engine

| Component                          | Path                                                 | Model / default                                                                                                                                                                                                                              |
| :--------------------------------- | :--------------------------------------------------- | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `TrimpModel` (enum)                | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/scoring/TrimpModel.kt`                       | `BANISTER`, `I_TRIMP`, `CHENG`.                                                                                                                                                                                                              |
| `RasCalculator`                    | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RasCalculator.kt`                    | `calculateDailyTrimp(..., trimpModel = TrimpModel.BANISTER)` switches per model — **BANISTER is the operational default** (default parameter value). Applies the TRIMP dead zone (`ScoringConstants.Trimp.MIN_HR_ABOVE_RHR_BPM` = 5 bpm above RHR baseline). `calculateDailyRas()` converts TRIMP → RAS via a profile scaling factor (capped at 75). |
| `ComputeWorkoutTrimpUseCase`       | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeWorkoutTrimpUseCase.kt`       | Per-workout integration over HR samples; reads the user-selected model from `prefs.trimpModel`. A no-sample workout with `endTime <= startTime` canonicalizes to `0f`: backup-restored Edwards `trimp` is never returned as selected-model output. |
| `ComputeDailyTrimpUseCase`         | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeDailyTrimpUseCase.kt`         | Aggregates workout TRIMP values into daily raw TRIMP and derives model TRIMP updates for workouts.                                                                                                                                            |
| `ComputeWorkoutLoadMetricsUseCase` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeWorkoutLoadMetricsUseCase.kt` | Single per-workout load source for workout history/detail UI: resolves precise TRIMP + gained strain from DB-backed workout samples, then derives `WorkoutLoadClassification` from unrounded workout TRIMP and elapsed `durationMinutes`. **Base load** comes from total TRIMP, **intensity** comes from TRIMP/min, and intensity may promote load by at most one step; numeric TRIMP itself remains unchanged. |
| `GetWorkoutDisplayMetricsUseCase`  | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/GetWorkoutDisplayMetricsUseCase.kt`  | Unified display metrics provider for workouts. Orchestrates 42-day history fetching in the stored scoring timezone and delegates calculations to `ComputeWorkoutLoadMetricsUseCase` to return UI-ready TRIMP/strain values plus derived overall-load and intensity labels. Callers that already hold a preferences snapshot pass it through so history boundaries and calculation inputs cannot drift within one emission. |
| `ScoringConfigFactory`             | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ScoringConfigFactory.kt`             | Threads `userPreferences.trimpModel` into the scoring config.                                                                                                                                                                                |

Workout history and dashboard strain-increase observers use the same stored scoring-zone
snapshot for selected-day boundaries, tenure guards, history fetches, workout date attribution,
and per-workout display metrics. Data tenure (whether the user has at least seven days of
history under the selected `strainLoadSourceMode`) is derived per mode. Under
`EVERYDAY_HEART_RATE` it comes from the daily-summary window each observer already fetches for
its 42-day ATL/CTL lookback (`LoadSourceSelector.selectEarliestDataDate(summaries)`, counting
only rows whose everyday-HR TRIMP has actually been computed) — no extra DB query, and sound
because daily summaries exist densely, one row per ingested calendar day, so a fetch-window
slice is a safe proxy for true earliest history. Under `WORKOUT_ONLY` it comes from
`WorkoutRepository.getEarliestWorkoutTimestamp()`, a small bounded `MIN(startTime)` suspend
query: workout events are sparse, so a fetch-window-bounded derivation would understate tenure
for a user resuming after a break longer than the fetch window and silently hide the strain
delta. Their Room-backed flows remain subscribed while tenure is below the seven-day
minimum, so newly ingested history can unlock a result without a screen restart. The dashboard
observer fetches the selected day plus the preceding six days and the 42-day ATL/CTL lookback,
then delegates the final delta to the pure scoring helper; it does not persist or independently
render that value. Both observers pass their already-fetched daily-summary window into
`GetWorkoutDisplayMetricsUseCase.execute(historicalSummaries = ...)` for per-workout display
metrics, so N displayed workouts cost one 42-day history fetch, not N. That use case re-clamps
any caller-supplied window to the same 42-day span its own fetch would have used, so a wider
pre-fetched list can never shift a workout's gained strain relative to the Workout Detail
screen (which supplies no window and self-fetches).

**History pagination boundary.** Blood-pressure, workout, weight, and body-fat history are read
with Room `LIMIT/OFFSET` pagination rather than unbounded range loads.
`BloodPressureDetailViewModel`, `WeightDetailViewModel`, and `BodyFatDetailViewModel` each
combine the selected range/date with a `_currentPage` flow and read
`*Repository.getByDateRangePaged`/`countByDateRange` (newest-first
`ORDER BY timestampMs DESC, id DESC`, half-open `[fromMs, toMs)`) for the visible page, keeping
the full-range query only for the chart series. `WorkoutsViewModel` scopes the history page to
`[displayFromMs, selectedDayEndMs)` via `WorkoutRepository.getInRangePaged`/`countByTimeRange`
(`WorkoutDao.getPagedInRange`, newest-first `ORDER BY startTime DESC, id DESC`); the full 42-day
daily-summary flows stay subscribed for charts/scoring and are what re-drive the page after a
sync, since workout history is no longer a reactive `observeSince` flow. The `WORKOUT_ONLY`
daily strain delta is derived from every selected-day workout via a separate
`getInRange(selectedMidnightMs, selectedDayEndMs)` read, independent of the paged history view,
so the card total still matches the rounded per-row gains. Weight history keeps the full-range
records for the chart and per-row delta (the first row of a page may delta against a record on a
previous, older page) while rendering only the paged subset. Page size is 10 on all screens.

Daily score display values are projected through `DailyMetricsMapper` /
`DailyMetricsRepository`. UI screens may use raw `DailySummary` floats for chart
geometry and dial progress, but visible Sleep Score, Readiness, Restoration, TRIMP,
RAS, RHR/HRV baselines, SpO2, and Strain Ratio text must use `DailyMetrics`
rounded/display fields or the workout-specific `GetWorkoutDisplayMetricsUseCase`
result.

**Variants (reference only — see `RasCalculator.calculateDailyTrimp` for the implementation):**

- **BANISTER** _(default)_ — classic exponential HR-reserve TRIMP (Banister / Morton), sex-specific weighting.
- **CHENG** — LT-TRIMP, piecewise around the lactate-threshold zone (requires a zone-3 / LT bound).
- **I_TRIMP** — individualized exponential TRIMP (Manzi et al.). Manzi-inspired fixed-exponent variant: `duration × hrR × exp(b × hrR)` with a single fixed exponent `b` (`ScoringConstants.Trimp.ITRIMP_B`, default 2.1, user-adjustable). Unlike the classic Manzi model it applies no sex-specific weighting factor and no RAS calibration multiplier.
- **TRIMP dead zone** — `ScoringConstants.Trimp.MIN_HR_ABOVE_RHR_BPM` (5 bpm): heart rate must exceed RHR baseline by at least this amount before minute-level TRIMP accrues.

**SCORE-001 — one persisted TRIMP series feeds workout-only ATL/CTL, not two.**
`WorkoutRecordEntity` (`core/database-schema/.../core/databaseschema/data/local/entity/WorkoutRecordEntity.kt`) carries two
independent per-workout values that must not be confused:

- `trimp` — zone-minutes ("zone TRIMP"), computed at reconcile time by `ZoneThresholds.computeMetrics`
  from `zone1Minutes..zone5Minutes` (Edwards-style, no HR-reserve/sex/model inputs). This is UI-only
  zone-minutes data (per-workout detail screens) and is never fed into ATL/CTL.
- `modelTrimp` — the user-selected-model TRIMP (Banister/Cheng/iTRIMP per `prefs.trimpModel`),
  written onto the entity by `ScoringRepositoryImpl.computeAndPersistDailySummary`'s publication transaction (the
  same value `CanonicalWorkoutResolver.resolve` / `ComputeWorkoutTrimpUseCase.execute` produced for `dailyTrimpRaw`).
  Alongside `modelTrimp`, schema version 21 records four provenance and quality metadata columns:
  `modelTrimpQuality` (`WorkoutHrQuality`: `RAW`, `WARM_APPROXIMATE`, `VALIDATED_PRIOR`, `UNAVAILABLE`),
  `modelTrimpSourceRevision` (independent fingerprint of current workout and authoritative HR inputs), `modelTrimpSnapshotId` (SHA-256 of scoring settings/hrMax snapshot),
  and `modelTrimpAlgorithmRevision` (`SettingsDefaults.CURRENT_SCORING_VERSION`).
  A row keeps `modelTrimp = null` until the walk-forward recompute touches it. `SessionLinkReconcilerImpl.recomputeWorkouts`
  cannot populate it (no RHR baseline/hrMax/gender available at that call site) and intentionally leaves it null.
- A reading counts until the next one, or until the workout ends, for at most `MAX_ZONE_SEGMENT_MS` (10 minutes, shared
  with the zone-share chart). The time before the first reading has the same limit.
- Zero-duration workouts (`endTime <= startTime`) produce a canonical finite `0f` result under existing formula rules.
- **OD-3 Gate (Missing HR policy):** Missing HR samples with no matching valid prior yields `trimp = null` and
  `WorkoutHrQuality.UNAVAILABLE` (never 0 or legacy zone TRIMP). Such a workout adds nothing to
  `dailyTrimpRaw`; the day is scored from its other inputs and published normally. The stored `UNAVAILABLE` quality is
  what marks the load as incomplete (the workout detail header says the workout is not counted). HR that arrives later
  changes the workout's source revision and marks its day as affected, so the day is scored again. Prior reuse is strictly allowed only when all 3 revision keys match
  (`sourceRevision`, `scoringSnapshotId`, `algorithmRevision`). `scoringSnapshotId` is computed without
  redundant `resolvedHrMax` via `HistoricalRunIdentity.computeSnapshotId(prefs)`. Both daily scoring and display derive
  the current input fingerprint through pure-Kotlin `WorkoutInputRevision` from workout identity,
  time bounds, type, device and sorted in-window HR timestamp/BPM samples; they never validate the
  cached revision against itself. HR deletion and workout edits therefore invalidate old canonical values.
- `WorkoutDao.getTrimpPoints` (which feeds the workout-only ATL/CTL series in
  `ScoringRepositoryImpl.computeDailySummary`), `getCanonicalFatigueInputsThrough`, and `getCanonicalFatigueSeed`
  read `modelTrimp` directly (`WHERE modelTrimp IS NOT NULL`). Legacy `COALESCE(modelTrimp, trimp)` has been removed across all queries:
  untouched rows with null `modelTrimp` never fall back to zone TRIMP. `computeDailySummary` also injects the current day's
  freshly computed `dailyTrimpRaw` directly into that series (mirroring how `trimpEverydayHr` is
  injected into the everyday-HR series), so today's value never depends on the just-issued
  `workoutDao.upsertAll` being visible through the same bucketed read.
- Idempotent overlap refetches must never demote a previously recomputed workout from `modelTrimp`
  back to zone `trimp`. Both the bulk window path (`RoomHealthIngestionStore.persist`/
  `persistWorkouts`) and the incremental changes path (`HealthChangeSynchronizerImpl` via
  `persistPreparedWorkouts`, H5/WP-09) preserve `existing?.modelTrimp` and the 4 metadata columns
  (`modelTrimpQuality`, `modelTrimpSourceRevision`, `modelTrimpSnapshotId`, `modelTrimpAlgorithmRevision`)
  as well as existing route metadata during their stable-ID upsert. When an exercise `UpsertionChange` arrives,
  its scoring date is reported for walk-forward recompute; `DailySyncUseCase` widens and recomputes the contiguous
  affected range if the underlying HR samples or session bounds changed.
- A TRIMP-model or -parameter settings change (see 1.2.2) invalidates every persisted historical day via dirty ranges,
  recomputing them under the new snapshot identity so that differing model values do not mix inside the same ATL/CTL EMA.

**Banister multiplier normalization — profile-independent TRIMP magnitude.** The Banister multiplier is a
pure magnitude scaler on TRIMP output, so profile-dependent defaults made TRIMP values non-comparable
across physiology profiles. `PhysiologyProfile.banisterMultiplier` is therefore **1.0 for every profile**
(`core/model/.../data/preferences/PhysiologyProfile.kt`); `defaultChengBeta`/`defaultItrimB` stay
profile-specific (they shape the model, they do not scale its output). Users can still override the
multiplier in Advanced Settings (`rasCalibration`, range 0.5–2.5). Existing users are migrated by a
one-time DataStore migration: `PhysiologyPreferences.migrateTrimpDefaultsIfNeeded()`
(`app/.../data/preferences/PhysiologyPreferences.kt`) runs at app startup in
`DatabaseReadyStartupInitializer` (before any scoring) and normalizes via
`TrimpMigrationHelper.migrateRasCalibration(storedValue, profile, alreadyMigrated)`, setting the
`trimp_normalization_migrated` proto flag (field 90) to prevent re-running. The migration is
**profile-aware**: it normalizes both an unset `rasCalibration` (proto3 0.0) and a stored value that exactly
equals the legacy per-profile default for the user's *stored* physiology profile
(`LegacyBanisterMultipliers` — ATHLETE 1.00, ACTIVE 1.35, SEDENTARY 1.75). Any other value — including a
legacy default belonging to a *different* profile — is a genuine user override and is preserved verbatim.
Without this, every onboarded user kept the old profile default (`OnboardingViewModel.saveProfile` always
wrote `setRasCalibration(profile.banisterMultiplier)`), so the "1.0 for every profile" claim above would
have reached zero existing users. The multiplier change was a
historical-scope scoring input, bumping `SettingsDefaults.CURRENT_SCORING_VERSION` to 2; the Phase 1 correctness
changes (full-history multi-tier reads, universal heart-rate plausibility filtering, warm percentile-sketch
reconstruction, bounded rollup/cleanup invalidations, and step attribution idempotency) bump
`SettingsDefaults.CURRENT_SCORING_VERSION` to **3**. Training Readiness raises the current scoring
version to **4**: startup enqueues the ordinary full retained recompute-only resync
(`WorkerScheduler.scheduleResyncWorker(recomputeOnly = true)`) whenever `storedScoringVersion < CURRENT_SCORING_VERSION`,
so its normal oldest-first chronology and residual-fatigue accumulator populate the default Training
Readiness projections for existing v17 rows. This is deliberately not the parameter-only projection
branch: v16 rows have no retained projection to update. `HistoricalRecomputeOrchestrator.persistPostRecomputeState()`
bumps the stored version to 4 and initializes the last-applied Training Readiness defaults only after
that ordinary worker succeeds; failure leaves the version stale so startup retries (see §1.2.2 and the
startup-gate row in §1.2).

Wiring `MorningRecommendationAssembler` into every `computeDailySummary` call (§2.11.5) raises the
current scoring version to **5**: the same startup gate enqueues the same recompute-only resync
whenever `storedScoringVersion < CURRENT_SCORING_VERSION`, including for existing users stored at 4,
so their retained history backfills `workoutRecommendationJson` via the ordinary walk-forward — no
separate backfill worker or progress channel. `HistoricalRecomputeOrchestrator.persistPostRecomputeState()` gates
the version bump on `coversRetainedHistory(recomputeOnly, rangeOverride, prefs, today)` (with `today`
resolved via its injected `Clock` in `prefs.scoringZone()`): it is `true` for a full Health Connect resync
(always covers `[retentionStart, today]` regardless of any range override) and for a recompute-only
pass with `RecomputeScope.FullHistory` (also always the full retention window), but `false` for a recompute-only
pass **bounded** to a narrower range — a settings-driven recompute, `DataCleanupWorker`'s
retention-shrink fan-out, or a workout correction's example fan-out (below). This prevents a bounded
pass from falsely marking version 5 (and therefore "every retained day has a recommendation") complete
merely because it happened to run while the stored version was stale; only a run that provably spans
the full retention window through today may advance it. A killed or failed pass of either kind leaves
the version unchanged, so a later full/unbounded run (or another launch's startup gate) still converges
it.

Workout recommendation rule version 2 (§2.11: Readiness input, `MODERATE` tier, stricter `HARDER`)
raises the current scoring version to **10**. No score changes. `WorkoutRecommendationCodec` rejects
snapshots stored under rule version 1, so those days read as "not calculated yet" until the startup
gate's local recompute reaches them. Health Connect is not read again.

Scoring days that contain a workout without HR, and limiting how long one HR reading counts (§2.5), raised the
scoring version to **12**. TRIMP falls for workouts with HR gaps over 10 minutes, and days that had no summary get one,
so the startup gate recomputes the retained history once. Health Connect is not read again.

Reading Readiness from the wake-time load (§2.5.2) raised the scoring version to **11**: Readiness changes
for every day with training load, and Training Readiness is no longer copied from it, so the startup gate
recomputes the retained history once. Health Connect is not read again.

Splitting resting HR from sleeping HR (§2.2) raised the scoring version to **9**: RHR, its
baseline, TRIMP, RAS, load and estimated VO2 Max change for every day, so the startup gate described
below recomputes the retained history once. Health Connect is not read again.

The Phase 2–4 scoring fixes raised the scoring version to **8** (v6: late-nadir penalty compares the nadir offset against the core cluster's clock recovery window, and the deep/REM architecture denominator uses `SleepDayAggregate.architectureDurationMinutes`; v7: RHR baseline window excludes the scored night, RHR σ is floored at 1.5 bpm, and the HRV σ blend reaches 100% at 56 nights; v8: ATL/CTL use the unified zero-initialized calendar-day EWMA with a 28-day history and `CTL >= 5` floor guard, circadian consistency excludes evaluation nights from its baseline, and live/frozen RHR baselines converge on the unrounded nadir median): the late-nadir penalty now compares
the nadir offset against the core cluster's clock recovery window, and the deep/REM architecture
denominator — together with the `validateNight` stage-fraction and duration gates on both the live
(`ComputeSleepMetricsUseCase`) and historical (`HistoricalSleepDayAssembler`) paths — uses
`SleepDayAggregate.architectureDurationMinutes` (core cluster plus architecture-eligible supplemental
blocks). The unchanged startup gate (`storedScoringVersion < CURRENT_SCORING_VERSION`) therefore enqueues the
recompute-only resync so stored historical scores converge with the live pipeline. The habitual bedtime
and wake baselines (`CircadianWakeBaseline`) are both circular medians in `[0, 1440)`
(`CircadianTimeMath.circularMedianMinutes`: the sample minimizing total circular distance is the local
origin, then the median of signed offsets), so they stay correct across midnight and noon.

**Correction/deletion example fan-out.** Correcting or deleting a workout can change which historical
workouts are eligible as recommendation examples (§2.11.3's 30-day lookback) for every day up to 30
days after it. `ScoreInvalidation.exampleFanOutRange(correctionDate, today, retentionStart)`
(`core/model/.../domain/sync/ScoreInvalidation.kt`) models this as a dependency distinct from
general scoring-formula lookbacks (`EXAMPLE_SELECTION_LOOKBACK_DAYS`
= 30, well inside `MAX_DEPENDENT_WINDOW_DAYS` = 84): it bounds the recompute range to
`[correctionDate, correctionDate + 30 days]` intersected with `[retentionStart, today]`, returning
`null` when that intersection is empty (e.g. a correction older than retention). It is purely
additive — callers holding both a general dependency range and this fan-out range must `merge` them
rather than pick one, so neither dependency's horizon is ever silently shrunk.

**Real call site:** `DailySyncWindow.resolveInlineOldestTargetDay` (private,
`core/healthconnect/.../domain/sync/DailySyncWindow.kt`), which computes the earliest day the
foreground daily sync's inline (non-escalated) walk-forward must recompute for an out-of-window
Health Connect change (`HealthChangeSyncOutcome.affectedDates` — a corrected/deleted workout among
them). It `merge`s `exampleFanOutRange` for every such affected date into the naive floor
(`outOfWindowAffected.minOrNull()`) rather than trusting that floor alone, so the dependency is an
explicit, tested call rather than an unwritten property of ad hoc date arithmetic. As of this
writing that merge is a **provable no-op**: `outOfWindowAffected.minOrNull()` is already ≤ every
`exampleFanOutRange(date, ...).start` (since `naiveOldest ≤ date ≤ max(date, retentionStart)` for
every `date` in the same set), and the inline walk-forward already recomputes through `today` —
exactly `exampleFanOutRange`'s own capped upper bound — regardless of this merge. Deleting this
wiring therefore cannot be caught by a *value* regression today (`DailySyncUseCaseExampleFanOutTest`
pins the reachable range, but the identical range is also produced without the merge); it protects
against the wiring being *removed from the call graph entirely* (a compile-time dependency) and
serves as executable documentation of the invariant for whichever future change (e.g. an in-app
workout edit/delete feature, or a change to how far the inline walk-forward widens) could make it
load-bearing for real. Both a full historical resync (always `[retentionStart, today]`) and an
escalated correction (deferred to that same full resync via `REQUIRES_HISTORICAL_RESYNC`) satisfy
the same dependency through an entirely separate mechanism — always ending at `today` — so this
wiring's practical value today is discoverability and future-proofing, not active protection.
Either way, this recompute never triggers a Health Connect fetch merely to repair examples: both
the inline daily-sync walk-forward and the full/escalated resync recompute purely from rows already
in Room (`ScoringRepositoryImpl.computeDailySummary`, §2.11.5) — widening `exampleFanOutRange`
changes which local days get re-evaluated, never whether Health Connect is queried again.

**Restore compatibility.** `LocalRestoreManager` no longer trusts a restored backup's `scoringVersion`
preference to decide whether recommendations need backfilling — a backup can be internally
inconsistent (e.g. it predates a rule-version bump the restored `scoringVersion` doesn't reflect), and
a pre-v19-schema backup carries no `workoutRecommendationJson` column at all. Instead, a dedicated
`RestoreRecommendationCoverageChecker` inspects the restored `daily_summaries` rows directly, bounded
to *retained* rows (`RetentionBounds.resolveRetentionCutoffMs`, reading whatever preferences are in
effect at check time) — a row already outside retention can never be repaired by the retention-bounded
recompute this schedules anyway, so it must never be why a restore triggers one. If **no** retained row
carries a payload that survives `WorkoutRecommendationCodec.decode` (all absent, or all rejected for an
unrecognized `ruleVersion`/invariant violation) — i.e. the restored database predates the feature
entirely — it enqueues the same `scheduleResyncWorker(recomputeOnly = true)` full-retention recompute
used by the ordinary version-gate. The test is deliberately "none covered", not "any row uncovered":
a single uncovered day is not evidence a backup predates the feature, and it is not necessarily
repairable — a day whose morning sleep-metrics pass fails legitimately stores no snapshot (§2.11.2),
deterministically, for the same stored rows — so an "any" test would re-schedule a full recompute on
*every* restore of that database, forever, for a day whose answer can never change. The narrower test
costs the partially-covered-restore case: when the restored `scoringVersion` is stale (an interrupted
backfill), `DatabaseReadyStartupInitializer`'s version gate still re-enqueues the same recompute on the
next launch, so that case converges regardless of this checker. If the restored `scoringVersion`
already reads `CURRENT_SCORING_VERSION` — an internally inconsistent backup, or a source device that
legitimately reached it with a transiently-failing day mixed among successful ones — neither gate
fires, and the affected day stays `null` until the user runs a manual "Resync Health Connect data."
This is the same accepted trade-off as an on-device transient failure (§2.11.2): staleness over a
fabricated explanation, not a new class of gap introduced by restore. This runs **after** preferences
restore succeeds (or from the failure branch, if preferences restore itself fails) — never before —
so the retention-bounded check reads the just-restored preferences (scoring zone, retention window)
rather than risking the worker starting against a pre-restore configuration mid-write. This is a
coverage check over the actual restored data, never a blanket "drop all scoring data and start over,"
so restoring a completely pre-recommendation backup still succeeds immediately and just backfills in
the background afterward — restore never fails on account of it. A backfill triggered this way
converges through the same `CURRENT_SCORING_VERSION` marker as the normal upgrade path once the
worker's recompute actually covers full retained history.

**PERF-002/WP-20 — batched TRIMP series in the walk-forward.** The ATL/CTL/strain-ratio/load-score
assembly for both the workout-only and everyday-HR series is extracted from
`ScoringRepositoryImpl.computeDailySummary` into `BuildLoadSeriesUseCase` (pure; takes the resolved
`dailyTrimpByDate`/`everydayTrimpByDate` maps, runs the unchanged `ScoringCalculator.compute*EmaWithDecay`
math). A multi-day walk-forward (`ResyncRangeUseCase`'s RECOMPUTE phase) fetches
`WorkoutDao.getTrimpPoints`/`DailySummaryDao.getEverydayTrimpPoints` **once** for the whole range
(`HealthSyncUseCase`/`WalkForwardContextLoader.trimp` behind `ScoringRepository.fetchWalkForwardTrimpContext`, extended 84 days back)
into a `WalkForwardTrimpContext` (two `TreeMap<LocalDate, Float>`), instead of every recomputed day
re-querying its own 84-day lookback; each day slices that shared map (`subMap(fromDate, targetDate)`,
reproducing the exact per-day DB-query bound) and publishes its own freshly computed TRIMP value
back into the shared map for subsequent days to see — byte-identical to the per-day DB path by
construction. `ScoringRepositoryImpl.computeAndPersistDailySummary`'s single-day overload (daily
sync, ad-hoc calls) is unaffected — it still queries per day, since there's no walk-forward range to
amortize the fetch across.

**PERF — batched wearable VO2 Max lookups in the walk-forward.** `FinalSummaryAssembler.resolveVo2Max`
resolves the wearable-reported VO2 Max component (`Vo2MaxSourceResolver`'s `AUTO`/`WEARABLE_ONLY`
inputs) by finding the most recent `Vo2MaxRecordEntity` within a 30-day trailing lookback of the
target day. A multi-day walk-forward fetches `Vo2MaxRecordDao.getByTimeRange` **once** for the whole
range (`WalkForwardContextLoader.vo2Max` behind `ScoringRepository.fetchWalkForwardVo2MaxContext`, extended 30 days back) into a
`WalkForwardVo2MaxContext` (`TreeMap<Vo2MaxKey, Float>` keyed by `Vo2MaxKey(timestampMs, id)`), instead of every
recomputed day issuing its own `Vo2MaxRecordDao.getLatestInRange` point query; each day looks up
`lowerEntry(Vo2MaxKey(nextDayMidnightMs, ""))` and checks that entry's timestamp against its own 30-day lookback
floor — reproducing the exact exclusive upper bound `[minTimestampMs, endExclusiveMs)` and deterministic tiebreak
(`ORDER BY timestampMs DESC, id DESC`) semantics the per-day query uses. The single-day
overload (context null) queries `BodyMetricsDataLoader.loadLatestVo2Max(wearableLookbackMs, nextDayMidnightMs)`.

**PERF-006/WP-21 — SQL-bucketed everyday-HR load.** `HeartRateDao.getMinuteBuckets(dayStart, dayEnd)`
performs the 1-minute bucketing and the 30-230 bpm plausibility filter in SQL (`GROUP BY` +
`WHERE...BETWEEN`, `ORDER BY bucketIndex ASC` so `EverydayHeartRateLoadCalculator`'s
floating-point `+=` TRIMP accumulation stays order-identical to the old Kotlin-side bucketing),
returning ≤1,440 `HrMinuteBucketRow` rows/day instead of a full-day `SELECT *` (up to 86k rows at
1 Hz). For rolled-up (warm) days, `ScoringRepositoryImpl.mergedMinuteBuckets` unions
`HeartRateDao.getMinuteBuckets` with `MinuteBucketDao.getMinuteBuckets` (the warm tier) per minute
by weighted average — bit-identical to the raw AVG — so the everyday-HR load sees the same value on
either tier. `EverydayHrLoadInput.hrBuckets` replaces the old raw-sample list; the calculator no
longer buckets or filters — it only excludes sleep/workout-overlapping buckets and runs the
zone/TRIMP formula per pre-averaged bucket. `ComputeWorkoutTrimpUseCase.HeartRateSample` (the
workout-TRIMP path's per-sample type) still consumes timestamped samples; when a workout's raw rows
have been rolled up, `ScoringRepositoryImpl.exerciseSamplesForWorkout` rebuilds a timestamped
sample stream from its warm exercise buckets, so variable-duration integration keeps working. The
fetch+assemble step is extracted into `AssembleEverydayLoadInputUseCase`.

### 2.3.1 Weekly Training Analytics — aggregation, week boundaries, activity breakdown

Pure-Kotlin weekly aggregation layer feeding the Workouts tab's weekly visualizations (weekly totals, this-week-vs-last-week daily cumulative chart, per-activity-type volume, training mix). All components live in `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/workouts/weekly/` and have zero Android dependencies.

| Component                          | Path                                                 | Responsibility |
| :--------------------------------- | :--------------------------------------------------- | :------------- |
| `WeekBounds`                       | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/WeekBounds.kt` | Single source of truth for "this week"/"last week" `DateRange` boundaries given the user's configured `DayOfWeek` week start. Provides `currentWeekToDate`, `currentWeekFull`, `previousWeekFull`, and `previousWeekToDate` — all weekly aggregation must resolve through here so every visualization agrees on the same week definition. Pure Kotlin, no Android dependencies. |
| `ComputeWeeklyTrainingStatsUseCase`| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/workouts/weekly/ComputeWeeklyTrainingStatsUseCase.kt` | Single-pass aggregation over `WorkoutData` producing `WeeklyTrainingStats` — weekly totals (`PeriodTotals`), current-vs-previous comparison (`PeriodComparison`), a 7-entry cumulative daily chart (`DailyTrainingVolume`), per-activity-type volume (`ActivityVolume`), and training mix (`TrainingMixItem`). All four visualizations share one pass so they can never disagree on workout inclusion, duration, activity classification, or week boundaries. Workout dates are resolved via the caller-supplied `ZoneId`. Comparison windows are identical for every anchor date: the current side is the configured week to date (week start through the anchor, inclusive — no fabricated days after it), and the previous side is the ENTIRE previous configured week (`WeekBounds.previousWeekFull`) — last week is finished history and is never truncated. The cumulative daily chart covers both full 7-day windows. Delegates activity-type grouping to `WeeklyActivityBreakdown`. |
| `WeeklyActivityBreakdown`          | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/workouts/weekly/WeeklyActivityBreakdown.kt` | Internal helper: per-`WorkoutLayoutType` volume aggregation (distance or duration, per `ActivityMetricTypeMapper`) and training-mix percentage calculation. Shared by Activity Volume and Training Mix so their groupings never drift apart. |
| `ActivityMetricTypeMapper`         | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/workouts/weekly/ActivityMetricTypeMapper.kt` | Maps each `WorkoutLayoutType` to `ActivityMetricType.DISTANCE` (running, walking, cycling, swimming, hiking) or `ActivityMetricType.DURATION` (strength, yoga, pilates, elliptical, rowing, stairs, HIIT, other). |
| `WeeklyTrainingModels`             | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/workouts/weekly/WeeklyTrainingModels.kt` | Domain models: `WeeklyTrainingStats`, `PeriodTotals`, `PeriodComparison`, `DailyTrainingVolume`, `ActivityVolume`, `TrainingMixItem`, `ActivityMetricType` enum. Pure data classes, no logic. |

The user-configurable week start day is persisted in `UserPreferences.weekStartDay` (proto `WEEK_START_DAY` field, default `MONDAY` via `SettingsDefaults.DEFAULT_WEEK_START_DAY`), serialized/deserialized through `UserPreferencesSerializer`/`UserPreferencesMapperExtensions`, and exposed through `UIPreferences.weekStartDay`. The `WeekStartDayPicker` composable in `core/ui` provides the selection UI.

`cumulativeDailyTraining` is presented by the "Training time comparison" card (`WeeklyVolumeTrendChartCard` in `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/WeeklyVolumeTrendChart.kt`) — a Vico two-line cumulative chart rendered inside `WeeklyTrainingSection`, below the stat-card row, so both are governed by the single `WorkoutChartId.WEEKLY_TRAINING` entry in `WorkoutsChartFactory.kt`. The weekly total and its vs-last-week delta are shown only on the stat cards; the chart itself carries no headline. Both consume the same `WeeklyTrainingStats` instance already held on `WorkoutsUiState.weeklyTraining`, so no additional data fetching was introduced.

`activityVolumes` (joined with `trainingMix` for ranking) is presented by the "Activity volume" section (`ActivityVolumeSection.kt` in `feature/workouts`, chart id `WorkoutChartId.ACTIVITY_VOLUME`, also registered in `WorkoutsChartFactory.kt`): one row per current-week activity type ranked by this week's share of training time (`buildActivityVolumeRows` — pure UI-layer join, top 3 inline, full list behind "View all"), showing the type's metric per `ActivityMetricTypeMapper` with its like-for-like percent change. This is pure presentation of the already-aggregated `WeeklyTrainingStats`; no new computation or data fetching.

`trainingMix` is presented by the "Training mix" section (`TrainingMixSection.kt` in `feature/workouts`, chart id `WorkoutChartId.TRAINING_MIX`, registered in `WorkoutsChartFactory.kt`): a donut chart (Canvas arc segments) displaying the distribution of training time across activity types for the current week to date, with total training time at the donut center and an activity breakdown legend below (activity dot, icon, name, and percentage share). Aggregated via `ComputeWeeklyTrainingStatsUseCase` -> `WeeklyActivityBreakdown.trainingMix` -> `TrainingMixSection`, this is pure presentation of the already-aggregated `WeeklyTrainingStats.trainingMix`; no new computation or data fetching.

> **Not a scoring formula.** This use case performs pure aggregation (sums, counts, percentages) over already-scored `WorkoutData` from Room — it does not compute TRIMP, RAS, or any load/recovery metric. It reads Room via `WorkoutRepository.getInRange` and never touches Health Connect. Week boundaries are the only configurable input; the aggregation math itself is fixed.

### 2.4 Baselines & calibration

**Physiology profiles** are now exactly **Athlete / Active / Sedentary**
(`data/preferences/PhysiologyProfile.kt`); `Active` is the default. The removed
`GENERAL` and `SHIFT_WORKER` profiles map to `ACTIVE` at the proto read boundary
(`UserPreferences.toDomainProfile`) and are canonicalized in storage by a one-time
`DataStoreModule` migration — the proto enumerators `PROFILE_GENERAL`/`PROFILE_SHIFT_WORKER`
stay reserved (never reused) so old payloads/backups still deserialize.

`core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BaselineComputer.kt` computes and snapshots per-day frozen baselines:
`hrMax`, `rhrBpm`/`rhrSigma` (wake-up RHR), `sleepingHrBaselineBpm`/`sleepingHrSigma`, HRV `mu`/`sigma` (with profile-prior blending for new users),
`rasScalingFactor`, and physiology profile. Baselines freeze once
calibrated (≥ 7 valid sessions); before that, `ScoringRepositoryImpl` reports
**"Calibrating"** and emits raw sleep/recovery measurements without Sleep Score,
Load Score, or Readiness.

Once a daily baseline snapshot exists, scoring for that day uses the frozen
`hrvMuMssd`, `hrvSigmaMssd`, `rhrBpm`, `rhrSigma`, `sleepingHrBaselineBpm`, and `sleepingHrSigma` values instead of
recomputing them from whatever historical rows happen to be present later.
Normal sync, 60-day resync, 365-day resync, and unlimited resync must therefore
produce the same `DailySummaryEntity` for a target day when raw records,
preferences, and scoring zone are identical.

**Displayed HRV Baseline (ms)** is the geometric statistic, `exp(mu)` where `mu` is the
frozen `hrvMuMssd` (mean of `ln(nightly RMSSD)`) — this matches the statistic Restoration
z-scores are computed against. `HrvBaselineProvider.getPreciseHrvBaseline`/
`getRoundedHrvBaseline` and `DailyMetricsMapper.hrvBaselineRounded` both resolve
`exp(hrvMuMssd)` first, falling back to `prefs.hrvBaselineOverride`, then to
`BaselineComputer.computeHrvBaselineBetween`'s arithmetic median (ms) only as a last resort when
no geometric `mu` is available yet (e.g. very early calibration). The arithmetic median
stored on `DailySummary.hrvBaseline` is never the primary display source.

**Phase model** (`core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/components/Phase.kt` + `PhaseCalculator.kt`) classifies
a cumulative maturity count (see §2.4.2, WP-12/OD-2) into one of four phases, each carrying a
`ConfidenceLevel`: Calibration 0-6 (Not Ready), Early Baseline 7-20 (Low), Maturing 21-59
(Medium), Mature 60+ (High) — these thresholds are unchanged by WP-12. The result is persisted
per day as `snapshotCalibrationPhase` on `DailySummaryEntity`/`DailySummary` for dashboard +
About display. This is independent of the diagnostic, days-since-install `phaseName` inlined in
`AuditTrailFactory` (debug/audit trail only, not part of `computeConfigHash`).

The historical backfill (`core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BackfillHistoricalBaselinesUseCase` →
`ComputeHistoricalBaselinesUseCase`) runs at app start under `HealthMutationCoordinator.withMutation`
(serialized against daily sync / resync, so it never reads or rewrites a day mid-walk-forward) and
is **incremental, true-freeze**: it only computes baselines for rows whose
`baselineCalculatedAtDate` is still `null` (never-frozen — newly ingested history, or a day the
batched computation couldn't produce a value for yet). A day that already has a frozen baseline is
never wiped or rewritten by this pass, so a second consecutive launch with no new unfrozen days is
a 0-write no-op, and `DataCleanupWorker`/`RetentionCleanup` deleting old raw rows past retention can
no longer silently change an already-frozen day's stored baseline on the next launch. It resolves
all per-day HRV/RHR windows for the unfrozen subset via the **batched**
`BaselineComputer.computeBackfillBaselines()` — a fixed, small number of DB reads for the whole
subset instead of ~11 queries per day — which reproduces the per-day `compute*Between`
window/validity/nadir math exactly. Daily baseline upper bounds are treated as exclusive next-day
midnights before hitting Room's inclusive `getBetween` predicate, so a session ending exactly at
the next midnight belongs to the next day. The same backfill path also carries both heart-rate
histories, used to freeze `rhrSigma` and `sleepingHrSigma` (guarded by equivalence tests). The per-day
UPDATEs are collapsed into a single transaction by the backfill use-case.

**WP-11 (heart-rate window membership & baseline unification):** every heart-rate-window-consuming method above -- the batched
backfill's `computeDayBackfillBaseline`, the live `computeSleepingHrBaselineBetween`/`computeHeartRateBaselinesBetween`, and
`sleepingHrHistoryBetween` -- derives its population from
one pure, internal selector, `historicalRhrWindow(days, scoreDay)` (same package as
`BaselineComputer`): the last `BASELINE_DAYS` (30) days strictly prior to `scoreDay` (`[scoreDay - BASELINE_DAYS, scoreDay)`), strictly excluding `scoreDay` itself.
Because `computeBackfillBaselines` shares one prefetched `HistoricalSleepDay` batch across every
requested day (see PERF-002/WP-22 below), a day's own window must be re-bounded on both ends before
its values are read out of that shared batch -- otherwise a later day's sharply different night
(present only because some *other* requested day pulled it into the shared prefetch) silently
leaks into an earlier day's baselines. `historicalRhrWindow` is that re-bound, applied
identically by every call site so backfill and live never disagree on which nights count.
Both populations (`wakeRhrHistory`, feeding `rhrBpm`, and `sleepingHrHistory`, feeding `sleepingHrBaselineBpm`) are gated by `it.canContributeToBaseline`, eliminating divergence between live and frozen baselines across passes.
HRV's separate `priorSleepDays` follows the same strictly prior-day contract (`< scoreDay`).
Furthermore, `computeBaselineMetrics` preserves historical `hrvSigma` when earlier HRV samples exist even if the current night has no HRV samples; this is a baseline value, not a night measurement -- `zLnHrv` stays null for a night without HRV samples regardless.
In downstream restoration scoring, sleeping HR variability is floored at `RHR_MIN_SIGMA_BPM = 1.5f` (single `flooredRhrSigma()` helper in `RhrSigma.kt`; fallback `max(0.05f * mu, 1.5f)`), preventing false-positive recovery drops when night-to-night variation is very small. The wake-up RHR's stored sigma uses the same floor. The floor is applied **once, where a sigma is computed from a population** (live `computeBaselineMetrics`, backfill `ComputeHistoricalBaselinesUseCase`, the strategy's own history fallback); a persisted/frozen sigma is read back as stored and never re-floored, so a frozen day replays the sigma it was scored against.
**Heart-rate z-score mu and the no-prior-nights case:** the live `zRhr` mu is the *unrounded* sleeping HR baseline (`RhrZScoreParams.liveBaselineRhr`), identical to the unrounded frozen `sleepingHrBaselineBpm`, so a live pass and a frozen replay of the same night agree (the rounded `baselineSleepingHr` is used only for the optimal check and the delta). With no prior eligible nights there is no baseline: the batched backfill stores `rhrBpm = null` and `sleepingHrBaselineBpm = null` (not `DEFAULT_RHR_BPM`), the live pass has an empty history, and `zRhr` stays null (calibrating/neutral). The user's `rhrBaselineOverride` replaces the wake-up RHR baseline only and never reaches `zRhr`. A sigma additionally needs at least two prior nights. Because the scored night is excluded, both baselines come online one night after the HRV-inclusive counts the Calibrating gate uses.
The same task also bounded
the historical-baseline **fallback** reads inside
`computeHeartRateBaselinesBetween`/`computeHrvBaselineBetween` (reached from `RhrBaselineProvider`/
`HrvBaselineProvider` when no persisted baseline row exists yet): these previously read via
`ScoringHistoryRepository.getSleepSessionsSince(fromMs)`, an unbounded-above query, so a fallback
lookup for a past date could read sessions dated after it. They now call the bounded
`getSleepSessionsBetween(fromMs, toMs)` with `toMs` derived from the *requested* date's own
scoring-zone day end -- never `Clock.now()`/the system zone.

**Repair of frozen historical RHR baselines:** if a future app version detects that already-frozen
historical days have RHR baselines computed under the old unbounded-lookback logic (pre-WP-11),
repair must route through the existing `DirtyRangeStore` journaling mechanism (see §1.4.1, Concurrency, Lock Hierarchy, and Atomic Transaction Boundaries), marking affected date ranges dirty so the normal walk-forward recompute picks
them up. Do not blanket-thaw every frozen day on app startup — that would be slow and unnecessarily
touch days that never had the bug manifest in their data.

**PERF-002/WP-22 (resync/daily-sync walk-forward baselines):** the sleep-session-to-per-day
aggregation machinery (`filterValidBaselineSessions`, `buildHistoricalSleepDays`, and the
`HistoricalSleepDay` per-night data class) is extracted out of `BaselineComputer` into
`HistoricalSleepDayAssembler` (same package), shared by every windowed (`*Between`) baseline method.
The RHR, sleeping HR, `computeHrvBaselineBetween` and `computeHrvWindowsBetween` methods each gained
an optional `prefetchedSessions` parameter (default `null`, behavior unchanged): the RECOMPUTE walk-forward calls
`BaselineComputer.prefetchWalkForwardSessions(startDate, endDate, zoneId)` once (covering the
widest lookback, `maxOf(56, 60)` = 60 days, covering both the 56-day HRV sigma window and the
60-day circadian consistency window) and passes the same in-memory list to every recomputed day,
which slices it to that day's exact `startTime >= from AND endTime <= to` bound instead of
re-querying the DB. Circadian regularity resolution (`SleepModifierResolver` → `CircadianConsistencyRepository.scoreFor`)
likewise consumes this prefetched superset without issuing per-day session queries — same
batched-I/O-only pattern as WP-20's TRIMP series, same equivalence guarantee (identical math,
only the data source changes).

**Run-owned night caching (WP-22):** `WalkForwardBaselineContext` maintains an in-memory run-owned cache of nightly aggregations (`NightCacheKey(sessionId, sourceGeneration, scoringSnapshotId)`) memoizing ordered BPM (`List<Int>`) and average BPM per sleep session. Because percentiles and restoration nadirs only depend on sleep HR samples, this memoization eliminates repeated raw sample scans and expansions across overlapping baseline lookback windows while guaranteeing bit-identical equivalence to the reference implementation. The cache is bound to the immutable run identity and discarded on cancellation or retry.

Every baseline-window consumer in a walk-forward reads through this cache: `ResolveDailyBaselinesUseCase`, `ReadinessSummaryCoordinator` (HRV baseline), `SleepBaselineWindowResolver` (sleeping HR history, HRV windows), `SleepingHrCalculator` (the scored night's own percentile) and `MorningRecoveryLoader` (the same windows at wake time). `ScoringDayContext.baselineContext`/`runContext` and `SleepMetricsRequest.baselineContext`/`runContext` carry the cache and its key; their `nightCache` property joins the two into one `NightCacheScope`. **A new window consumer must pass `nightCache`**: omitting it compiles, scores identically and silently re-reads 30–56 nights per call. The context also memoizes the maturity count (`eligibleSleepDaysThrough`): one `countEligibleSleepDaysThroughBatch` full-history scan per run instead of four scans per day. `WalkForwardNightReuseTest` pins both the heart rate and HRV read counts and equality with the uncached path. Single-day recomputes (`RecomputeTodayUseCase`) have no context and still take the uncached path.

### 2.4.1 Biphasic sleep-day aggregation

`core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringRepositoryImpl.kt`
keeps raw sleep rows intact. `SleepSessionEntity` and `SleepStageEntity` remain the persisted
source records; the scorer derives a day-specific domain aggregate on demand instead of rewriting
those raw tables.

`resolveSleepAggregation(targetDate, zoneId, prefs)` fetches overlapping sleep sessions from the
core scoring window around the target day, builds `SleepDayPolicy` from the current settings, and
projects the raw sessions into `SleepDayAggregate` via `SleepDayAggregator.aggregateForScoreDay(...)`.
The aggregate is score-day aware: `supplementalCutoffMinutesOfDay` decides whether a segment belongs
to the current score day or rolls forward to the next day, `coreMergeGapMinutes` defines the merged
core cluster, and `minimumCountedSleepSegmentMinutes` filters out short fragments.

The aggregate contract is:
- raw sessions and stages stay stored unchanged
- the longest merged cluster becomes the core sleep block
- tie-breaks are deterministic: longer total duration, later final wake time, earlier start time,
  then the smallest stable session id
- non-core segments become `SupplementalSleepBlock`s
- total duration is `core + supplemental` (`totalDurationMinutes`)
- stage totals are `core stage totals + architecture-eligible supplemental stage totals`
- architecture denominator is `architectureDurationMinutes` (`core.durationMinutes + architectureEligibleSupplementalDurationMinutes`): stage-less supplemental naps are excluded from the deep/REM percentage denominator so they do not dilute the architecture score, while still contributing to total duration
- HRV / RHR / duration / architecture inputs use the core *window* (start/end) but the whole-day,
  nap-inclusive duration/stage totals through the derived `scoringSession` and `architectureDurationMinutes` — see `CoreRecoveryInput`
  below for the narrower set of inputs that must never see the nap

`canonicalizeOverlaps(...)` makes overlap resolution deterministic before aggregation. It prefers
segments marked as coming from the selected source, then resolves by duration, tracked-stage
coverage, and stored source identity. If package metadata is not available for a record, the stored
source/device fallback captured on ingest is used so the overlap choice stays stable across daily
sync, historical resync, retention-window changes, and restarts.

**WP-14/C4 — `CoreRecoveryInput` isolates recovery-timing/fragmentation from the nap-inclusive
session.** `scoringSession` (above) is a synthetic row: its `startTime`/`endTime` are the core
window's, but its `durationMinutes`/architecture fields are nap-inclusive
(`aggregate.totalDurationMinutes`/`aggregate.architectureTotals`) — correct for duration/architecture
scoring, but wrong for nadir-timing and fragmentation, which must reflect only the core (overnight)
sleep. `CoreRecoveryInput` (`core/scoring/.../domain/scoring/sleep/CoreRecoveryInput.kt`) is the
explicit value object that keeps these separate: `sessionIds` (the core cluster's own canonical
segment IDs), `window` (`aggregate.recoveryWindow`, i.e. `coreCluster.recoveryWindow` — core-only
start/end/`coreSleepDurationMinutes` and `clockDurationMinutes`), `endZoneOffsetSeconds` (the core cluster's chronologically-last
segment's offset), and `previousCoreEndZoneOffsetSeconds`. `ReadinessSummaryCoordinator.resolveSleepAggregation`
builds it via `CoreRecoveryInput.from(aggregate, previousCoreEndZoneOffsetSeconds)` — strictly from
`aggregate.coreCluster.segments`/`aggregate.recoveryWindow`, never from `scoringSession` — and carries
it on `SleepAggregationContext`/`ReadinessBaseInputs`/`SleepMetricsRequest.core` through to:
- `SleepNadirAnalyzer.analyze(core, minHrTimestamp)` — passes `core.window.startTimeMs`/
  `core.window.clockDurationMinutes` (the core cluster's clock elapsed recovery window) rather than
  `coreSleepDurationMinutes` into `ScoringCalculator.isLateNadir`, resolving the distortion where low
  sleep efficiency prematurely triggered late-nadir penalties (as elapsed clock time of the minimum HR
  was compared against a shortened sleep-only duration),
  and compares `core.endZoneOffsetSeconds` against `core.previousCoreEndZoneOffsetSeconds` for the
  timezone-jump check — never the nap-inclusive `session.durationMinutes` and never an arbitrary
  "most recent session" that could itself be a nap.
- `SleepModifierResolver.resolve(coreSessionIds, ...)` — fetches stages for *every* core-cluster
  segment ID in one call (`SleepSessionRepository.getSessionStages(sessionIds: List<String>)` →
  `SleepStageDao.getStagesForSessions`), deduplicates by `(sessionId, stageType, startTime, endTime)`,
  and orders by `(startTime, endTime, sessionId)` before `SleepFragmentationCalculator.compute` runs —
  so a merged core spanning more than one segment is fragmented as one continuous night, and a
  supplemental nap's stages are never counted.

**Previous-core offset, independent of baseline gating.** `previousCoreEndZoneOffsetSeconds` is
resolved inside `resolveSleepAggregation` itself, from the same `SleepDayAggregator.aggregate(...)`
call already made over the fetched window, via the shared
`findPreviousCoreEndZoneOffsetSeconds(aggregates, currentScoreDay, currentCoreStartTimeMs)`
(`core/scoring/.../domain/scoring/sleep/PreviousCoreOffsetLookup.kt`): the nearest prior day's
`coreCluster` (never a `supplementalBlock`) ending at/before the current core's start, ties broken by
the cluster's own `stableSessionTieBreakId`. This is deliberately **not** sourced from
the `historicalSessions` returned by `SleepBaselineWindowResolver.resolve` — that list is hardcoded
empty on a **frozen** day (frozen baselines skip the live HRV/RHR recompute entirely), which would
otherwise silently disable travel-day (timezone-jump) suppression on every frozen replay. Because the
lookup only ever reads a prior day's `coreCluster`, a same-day-or-later nap can never be mistaken for
the previous core — the pre-C4 bug picked whichever historical *session* had the latest end time,
which could be an afternoon nap rather than the actual previous overnight core.

**Fix round 1 — `MorningRecoveryLoader` shares the same scoping.** The morning-anchored path builds a
degenerate single-session `CoreRecoveryInput` via `CoreRecoveryInput.fromSingleSession(...)` for
*this* core (it has no cluster context of its own — `session` is already the single, wake-time-bounded
record the caller resolved), but its `previousCoreEndZoneOffsetSeconds` now goes through the identical
canonical-core scoping as the daily pipeline rather than a raw "most recent session" scan: it
re-aggregates its own wake-time-bounded `boundedSessions` through `SleepDayAggregator.aggregate(...)`
purely to classify which of them are canonical cores versus naps, then calls the same shared
`findPreviousCoreEndZoneOffsetSeconds`. A same-day-or-later nap can therefore no longer be mistaken
for the previous night's core on this path either.

### 2.4.2 Maturity vs. statistical windows (WP-12, OD-2 gate)

**OD-2, resolved:** calibration/maturity phase and the HRV mu/sigma *statistical* windows
(`BaselineComputer.computeHrvWindowsBetween`, bounded to `HRV_MU_WINDOW_DAYS`/
`HRV_SIGMA_WINDOW_DAYS`) are two deliberately different counters that must never be conflated.
Before this task, `ComputeSleepMetricsUseCase` derived `sessionPhase`/`isCalibrating` from
`totalValidHrvNights = validHistoricalDayCount + (current-night contribution)`, where
`validHistoricalDayCount` came from the bounded HRV window. For a **frozen** day this window was
hardcoded to `0` (frozen baselines skip the live HRV recompute entirely), so replaying a
long-calibrated, frozen-mature day with no live history loaded silently re-derived
`sessionPhase = CALIBRATION`/`isCalibrating = true` from `totalValidHrvNights ∈ {0, 1}` — a frozen
mature user could be mis-reported as still calibrating purely as an artifact of the replay path,
even though nothing about their actual history changed. `ScoringGoldenSnapshotTest`'s
`day_with_workouts_and_frozen_snapshot` fixture is the regression lock for this: with a frozen
`baselineObservationCount = 14` and no `snapshotCalibrationPhase` stamped on the row (a legacy
frozen snapshot with a count but no persisted phase), the corrected pipeline resolves
`EARLY_BASELINE`/`isCalibrating = false`, not the previous `CALIBRATION`/`true`.

**Maturity is now its own cumulative, unbounded counter**, independent of any statistical window
size. `ScoringHistoryRepository.countEligibleSleepDaysThrough(endDay, zoneId)` (impl:
`ScoringHistoryRepositoryImpl`, `core/database/.../data/repository/`) scans full retained
sleep-session history through `endDay` inclusive, evaluates each session against the same
`ScoringCalculator.validateNight` eligibility policy the rest of the pipeline uses, maps each
eligible session to its canonical score day (the session's wake/end-time local date), dedupes by
score day (two sessions landing on one day count once), and returns the count of distinct eligible
score days `<= endDay`. It returns `null` — never a fabricated `0` — when there is no retained
session data at all through `endDay`: missing/gapped older raw history (e.g. past the retention
cutoff) is explicit "unknown," not evidence for inventing observations. `countEligibleSleepDaysThroughBatch(endDays, zoneId)`
is the same computation shared across many requested days from one scan, used by
`ComputeHistoricalBaselinesUseCase`'s backfill and by `WalkForwardBaselineContext.eligibleSleepDaysThrough` (every
walk-forward day) instead of one full-history scan per day.

**`CalibrationState`/`resolveCalibrationState`**
(`core/scoring/.../domain/scoring/CalibrationState.kt`) is the single resolution point for
`observationCount`/`phase`/`isCalibrating`:
- A **frozen** day (`frozenCount != null || frozenPhase != null`, detected from the persisted
  `baselineObservationCount`/`snapshotCalibrationPhase` themselves — never inferred merely from the
  presence of a freeze timestamp) always prefers the frozen count over any live recompute: a frozen
  day's phase was already what the user was scored against, and a live count from a replay with no
  history loaded must never override it.
- If a frozen count and a frozen phase are both present but disagree (`PhaseCalculator.calculatePhase(frozenCount) != frozenPhase`),
  this is corrupted/inconsistent metadata needing repair — never a shortcut to `MATURE` — so both
  `observationCount` and `phase` resolve to `null` and `isCalibrating` resolves to `true` (the
  conservative default), queuing a metadata repair rather than trusting either stored value.
- `isCalibrating` is set exactly once, here, and threaded unchanged into every summary/diagnostics
  branch: `ComputeSleepMetricsUseCase`'s recovery-flag evaluation and `Diagnostics.isCalibrating`,
  `SleepBaselineMetrics.resolveCalibrationSnapshots`'s `observationCount`, and
  `AssembleDailySummaryUseCase.assembleCalibrated` (which now explicitly clears `isCalibrating` —
  that branch is only reached once `CalibrationGate` has already determined the user is
  calibrated, so a stale `true` left on the persisted row must never leak through). No branch
  re-implements the mismatch/resolution logic itself — every consumer, including the gate below,
  calls this one function rather than re-deriving phase/calibration from raw counts on its own.
  `CalibrationGate.isCalibrated` is the one caller that may still short-circuit *without* calling
  the resolver: a frozen row with no `baselineObservationCount`/`snapshotCalibrationPhase` at all
  (pre-C2 legacy data, nothing to check) is trusted from the freeze timestamp alone, exactly as
  before. Once either field is present, the gate consults `resolveCalibrationState` itself
  (`liveCount = null`) before trusting the row, so a genuinely mismatched frozen row is routed the
  same way `ComputeSleepMetricsUseCase` would treat it (falls through to the live eligible-day
  count instead of the calibrated branch) rather than the two call sites disagreeing on the same
  row.
- Existing phase-boundary thresholds (6/7, 20/21, 29/30, 59/60) and every scoring
  formula/coefficient are unchanged by this task — `resolveCalibrationState` only changes *which
  count* is fed into the existing, unmodified `PhaseCalculator.calculatePhase`.

**Threaded through every count consumer:** `CalibrationGate.isCalibrated` (live daily sync and
morning/workout-recommendation calls) now sources the prior-days count from
`ScoringHistoryRepository.countEligibleSleepDaysThrough`, not `BaselineComputer`'s bounded HRV
window, for its live-scan fallback. Before trusting a frozen row outright, the gate also validates
any present `baselineObservationCount`/`snapshotCalibrationPhase` pair through
`resolveCalibrationState` (`liveCount = null`); only a row with neither field set (legacy, nothing
to validate) or a row `resolveCalibrationState` confirms non-calibrating is short-circuited to
`true` — a row with present-but-mismatched metadata falls through to the same live-scan path a
non-frozen day takes. `ComputeSleepMetricsUseCase` only performs a live scan when there is no
frozen count/phase to trust (`frozenObservationCount == null && frozenPhase == null`); a frozen day
never triggers a live scan there. `ComputeHistoricalBaselinesUseCase`'s backfill sources `baselineObservationCount` from
the batched cumulative count instead of `windows.muHistory.size`. No caching layer was introduced
for these counts — `ComputeHistoricalBaselinesUseCase` performs one batched scan per backfill
invocation (function-local, not persisted), and the live single-day scan re-reads on every call —
so there is nothing to leak across H6 historical-run generations (`HistoricalRunIdentity.runId`);
a future cache over this count must be scoped to that run identity the same way H6 scopes its own
state, rather than inventing a parallel mechanism.

**No new Room schema.** `baselineObservationCount: Int?` and `snapshotCalibrationPhase: String?`
on `DailySummaryEntity`/`DailySummary` were already nullable before this task and compatibly encode
"unknown" as `null` — no migration was needed or added.

### 2.5 Sleep & Load scoring strategies

| Component                    | Path                                                | Output                                                                                                                      |
| :--------------------------- | :-------------------------------------------------- | :-------------------------------------------------------------------------------------------------------------------------- |
| `SleepScoringStrategy`       | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/SleepScoringStrategy.kt` | Sleep score = **Duration 40% + Architecture 20% + Restoration 25% + Fragmentation 15%** (default Balanced profile; selectable profiles). Continuous logistic curves for duration and efficiency, configurable oversleep dead zone (`hypersomniaOnsetRatio`), and schedule regularity penalty-only multiplier (0.92–1.00). Evaluates deep and REM percentages against architecture-eligible duration (`architectureDurationMinutes`) rather than total duration so stage-less naps do not dilute architecture scoring. |
| `SleepFragmentationCalculator` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/SleepFragmentationCalculator.kt` | Pure Kotlin. Calculates Wake After Sleep Onset (`wasoMinutes`, wakefulness strictly between sleep onset and final awakening) and discrete awakening count (awake segments ≥90s) with adult grace allowance (20 min WASO / 2 awakenings). |
| `SleepModifierResolver`      | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/SleepModifierResolver.kt` | Assembles `SleepModifiers` (`fragmentation` and `regularityScore`). Fetches stages for every core-cluster segment ID via `SleepSessionRepository.getSessionStages(sessionIds: List<String>)` (`SleepStageDao.getStagesForSessions`), deduplicates/orders them (§2.4.1, WP-14/C4), and reads live regularity via `CircadianConsistencyRepository.scoreFor(targetDate)`. Suppresses fragmentation when stages are missing or suspicious while retaining regularity. |
| `LoadScoringStrategy`        | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/LoadScoringStrategy.kt`  | Load score from the **Strain Ratio** (ATL/CTL): `sr ≤ 1.3 → 100`, `sr > 1.3 → 100·exp(−2.5·(sr−1.3)²)`. Feeds the readiness composite (0.4 restoration + 0.3 sleep + 0.3 load). Delegates recovery flag evaluation to `RecoveryFlagEvaluator`. Only `ILLNESS_ONSET` (cap 50) caps the readiness number and requires two consecutive nights; strong recovery, workout-impact, and rest-day flags are informational only and do not cap the score. |
| `RecoveryFlagEvaluator`      | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/components/RecoveryFlagEvaluator.kt` | Evaluates daily `RecoveryFlag` set (`CALIBRATING`, `HRV_MISSING`, `SUSPICIOUS_STAGE_RATIO`, `NADIR_DELAYED`, `ILLNESS_ONSET`, `STRONG_RECOVERY_SIGNAL`, `WORKOUT_IMPACT`, `REST_DAY_SUCCESS`, `REST_DAY_NO_IMPACT`). Suppresses HRV-comparison insights when HRV is missing. |
| `RasScoringStrategy`         | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/RasScoringStrategy.kt`   | **CTL (42-day)** and **ATL (7-day)** exponential moving averages of daily TRIMP. Pure Kotlin. Implements unified zero-initialized calendar-day EWMA (iterating every calendar day with zero TRIMP on rest days; no `size == 1` cliff, no 35f placeholder). |
| `ComputeSleepMetricsUseCase` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeSleepMetricsUseCase.kt`      | Consumes the nap-inclusive `scoringSession` (duration), `architectureDurationMinutes` (stage-eligible duration for deep/REM denominator, §2.4.1), and the core-only `CoreRecoveryInput` (`SleepMetricsRequest.core`; nadir-timing/fragmentation, §2.4.1 WP-14/C4) from `ReadinessSummaryCoordinator.resolveSleepAggregation(...)`, then assembles sleep/readiness metrics for the day from the strategies + baselines + modifiers. When computing the contributor duration sub-score, passes `scoringConfig.hypersomniaOnsetRatio` to ensure oversleep scaling matches the overall sleep score strategy. Delegating Z-score calculations to `BaselineZScoreComputer` and restoration scoring to `RestorationScoreAssembler`. `invoke` is a staged composition (config → baseline window → night evidence → baseline metrics → modifiers → calibration → nocturnal scoring → summary assembly); the baseline window is resolved by `SleepBaselineWindowResolver` and nocturnal sleep/readiness scoring by `NocturnalSleepScorer`. |
| `SleepBaselineWindowResolver` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/SleepBaselineWindowResolver.kt` | Structural collaborator for `ComputeSleepMetricsUseCase`. Returns the frozen baseline snapshot from the summary on a frozen day, otherwise queries live sleeping HR history and HRV μ/σ windows from `BaselineComputer` (scoped by `SleepDayPolicy`). |
| `NocturnalSleepScorer` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/NocturnalSleepScorer.kt` | Structural collaborator for `ComputeSleepMetricsUseCase`. Runs the nocturnal sleep/readiness scoring for a night with a sleeping HR; formulas live in the strategies/assemblers it delegates to. |
| `BaselineZScoreComputer`     | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BaselineZScoreComputer.kt`         | Pure collaborator for `ComputeSleepMetricsUseCase`. Computes HRV and sleeping HR Z-scores (`zRhr`), and the sleeping HR delta BPM (`rhrDeltaBpm`) against active or frozen baselines. |
| `RestorationScoreAssembler`  | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RestorationScoreAssembler.kt`      | Pure collaborator for `ComputeSleepMetricsUseCase`. Assembles restoration score `sRest` with saturation bounds and late-nadir penalty. |
| `CircadianConsistencyRepository` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/CircadianConsistencyRepository.kt` | Live bed/wake-time consistency score using `CircadianTimeMath` circular math. The allowed deviation **threshold** resolves through the single `CircadianThresholdDefaults.resolveThreshold(profile, override)` (Athlete 20 / Active 30 / Sedentary 45 min; override wins). Habitual bed and wake times are established by `CircadianWakeBaseline` using circular median (`CircadianTimeMath.circularMedianMinutes`) over the `consistencyBaselineDays` nights **before** the `consistencyEvaluationDays` evaluation nights, so a scored night never defines its own "usual" time (self-inclusion would pull deviations toward zero); when fewer than `CircadianWakeBaseline.MIN_BASELINE_SESSIONS` earlier nights exist, the baseline falls back to the most recent nights (evaluation nights included) instead of extending Calibrating. Daily bed/wake deviations are computed circularly in `[-720, 720]` via `CircadianTimeMath.circularDeviationMinutes` / `circularSignedOffsetMinutes`, correctly handling wrap-around across midnight and noon without linear distortion. The encrypted `circadianThresholdOverride` is the user knob; a legacy non-default flat `consistencyThresholdMinutes` is honored as an override for back-compat. `Ready` presentation status delegates to the shared `core:model` circadian-status classifier; `Calibrating` and `MissingData` keep their dedicated statuses. The former per-profile strategy classes are deleted — there is now one resolver. Exposes `scoreFor(targetDate)` as a direct scoring input for the sleep regularity multiplier. |

Supporting helpers live in `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/components/` and `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/`
(architecture targets via `SleepArchitectureTargetFactory`, continuity curves via `SleepContinuityCurves`, restoration weights, nadir analysis, HR coverage validation), plus `CircadianTimeMath` (`domain/scoring/CircadianTimeMath.kt`) for circular median and deviation calculations.
`CircadianThresholdDefaults` (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/circadian/`) is the single threshold source, consumed
by both the live repository above and the diagnostic config built in `ScoringConfigFactory`. `ScoringConfig` encapsulates scoring settings (including `hypersomniaOnsetRatio` and `sleepWeightProfile`) in its deterministic config hash.

**HC-006/WP-11 — stage-less and suspicious sleep stages reweight instead of scoring 0%.** A stage-less HC
sleep session has zero deep/rem/light minutes despite a positive (raw-span fallback) duration.
`LoadScoringStrategy.validateNight`'s deep/rem *fraction* checks read 0/duration as trivially valid
(not the intended signal). To handle both stage-less sessions and devices emitting generic `STAGE_TYPE_SLEEPING`
without stage breakdown, nights where `durationMinutes > 0 && deepSleepMinutes == 0 && remSleepMinutes == 0`
are flagged `stagesSuspicious` by `LoadScoringStrategy.validateNight` (via `StageIntegrity.hasNoStageBreakdown`;
`SleepBaselineMetrics.isStagesSuspicious` just reads the validation result, so `validateNight` is the single
source of truth), triggering the documented Duration + Restoration reweighting (`stagesSuspicious = true` in
`SleepScoringStrategy.computeSleepScore`: Architecture and Fragmentation drop out to 0%, and the score
renormalizes Duration and Restoration according to the active weight profile).
`SleepSession.toSleepDaySegment` (`SleepAggregation.kt`) and `BaselineComputer.toSleepDaySegment` both also fall back
`durationMinutes` to the raw session span when an **already-persisted** session still carries the pre-fix
stored `durationMinutes = 0` (e.g. during a settings-driven recompute-only pass, which never re-reads
Health Connect) — this is what actually prevents `SleepDaySegment`'s `durationMinutes > 0` invariant from
throwing for those rows.

**Coverage validation (`HrCoverageValidator`).** When evaluating nocturnal heart-rate records for
sleep restoration and RHR calculation (`ComputeSleepMetricsUseCase`), `HrCoverageValidator.isValid(sessionStartMs, sessionEndMs, hrRecords)`
requires that heart-rate samples cover at least 70% of the session span. To evaluate active coverage
rather than sample span (preventing boundary-only samples from faking full coverage),
`HrCoverageValidator` caps each inter-sample gap at 15 minutes (`900_000L`, above the sparsest common
sleep-HR cadence of about 10 minutes, so those devices still pass) using `IntervalCoverageAccumulator`
(`core/scoring/.../domain/scoring/sleep/IntervalCoverageAccumulator.kt`). Coverage is the sum of capped
gaps between consecutive in-session samples plus a fixed 1-minute allowance; time before the first and after
the last sample earns no credit.

**Coverage does not gate eligibility.** The live "+1 for tonight" maturity count
(`ComputeSleepMetricsUseCase` → `isEligibleIgnoringHrCoverage`) deliberately ignores `hrCoverageValid`, because
every historical eligibility path (`HistoricalSleepDayAssembler` with `assumeCoverageValid`,
`ScoringHistoryRepositoryImpl.isEligibleForBaseline`) has no HR timestamps and assumes coverage valid. Gating
tonight on it would let a night count live but not after the next recompute/resync, breaking determinism
(`ScoringSyncScopeOutputsDeterminismTest`). The validator result is still carried on `NightValidationResult`;
revisit once the batch paths can evaluate coverage.

### 2.5.1 Training Load & EWMA Engine (ATL / CTL)

Acute and chronic training load (ATL / CTL) are calculated using a unified calendar-day zero-initialized exponentially weighted moving average (EWMA) in `RasScoringStrategy`:
- **Per-value zero-initialized calendar-day EWMA:** Every ATL (7-day decay) / CTL (42-day decay) value for day `d` is a zero-initialized EWMA over the fixed range `[d - LOAD_LOOKBACK_DAYS, d]` (`ScoringConstants.LOAD_LOOKBACK_DAYS = CHRONIC_DAYS * 2 = 84`), iterating every calendar day with zero TRIMP on rest days (no `size == 1` cliff, no 35f placeholder). The origin is anchored per value inside `RasScoringStrategy`, not taken from the earliest key of the map a caller passes, and TRIMP entries older than the anchor are ignored. A series value therefore equals the standalone point value for that date, independent of how much older data the caller holds.
- **84-day lookback everywhere:** Callers fetch at least `LOAD_LOOKBACK_DAYS` before the first date they evaluate: `ReadinessSummaryCoordinator` / `WalkForwardContextLoader.trimp` (`fetchWalkForwardTrimpContext`, stored `DailySummary`), `WorkoutsStateFactory` and `ObserveDashboardStrainIncreaseUseCase` (`displayStartDate - 84`), `GetWorkoutDisplayMetricsUseCase` (per-workout gained strain), `GetDailyPromptDataUseCase` and `WorkoutExampleLoader` (AI prompt data). This keeps stored and live values identical.
- **Series cost:** `RasScoringStrategy.computeEmaSeries` densifies the TRIMP map once into a primitive `DoubleArray` and runs each value's anchored recurrence over array slots (identical arithmetic and order to the point evaluation, so series and point values stay bit-identical) rather than doing 85 boxed `LocalDate` map lookups per date.
- **Minimum-history guard in `BuildLoadSeriesUseCase`:** To prevent acute workload ratio spikes during onboarding, `loadScore` / `loadScoreEverydayHr` return a neutral 100 (`OPTIMAL_SWEET_SPOT_SCORE`) until **both** hold: (1) `MIN_HISTORY_DAYS_FOR_LOAD = 28` calendar days have passed since the **true first data** (`trackingStart` = earlier of the first workout and the first ingested `daily_summaries` row, shared by both load sources so sparse or retention-pruned workouts cannot re-arm the guard for an established user), and (2) the matching CTL is at least `MIN_CTL_FOR_LOAD = 5` (ACWR is unstable near zero chronic load, e.g. one session after a >84-day layoff). The first-data date is not derived from the 84-day TRIMP window. `WalkForwardContextLoader.trimp` (`fetchWalkForwardTrimpContext`) fetches it once per walk-forward into `WalkForwardTrimpContext.trackingStartDate`, and `DailyTrimpComputer.publishTrimpToContext` lowers it as each day commits, so a resync that backfills before the pre-existing first row sees the same history a second run reads from the DB (a `null` there means "no data yet" and is never re-queried per day). The single-day path queries `ScoringSeriesLoader.loadTrackingStartDate`, which skips the workout lookup once the earliest summary alone already satisfies the 28 days. The guard gates the load score only; persisted ATL / CTL / strain ratio remain raw, and UI strain-ratio surfaces keep their separate 7-day "Calibrating" tenure gate — so the displayed ratio can be non-neutral from day 7 while the readiness load contribution stays neutral until day 28 (the ratio is informational; the wake-time score feeds Readiness, §2.5.2).

### 2.5.2 Readiness reads the load as of waking

`ReadinessSummaryCoordinator.computeCalibratedSummary` passes `SleepMetricsRequest.loadScore` /
`loadScoreEverydayHr` from a second `LoadSeriesResolver` pass with the target day's TRIMP set to zero, so a
day's own training (or everyday heart-rate load) does not move that day's Readiness; it counts from the next
day. The stored `loadScore*`, ATL, CTL and strain-ratio columns keep the real TRIMP and stay live, so
`readiness*` cannot be rebuilt from the stored load score. `Contributors.loadContribution` is the wake-time
value. Inputs other than training (a nap, late-arriving sleep data, changed settings) can still change
Readiness on a recompute.

### 2.6 Everyday Heart-Rate Load

| Component | Path | Output |
| :--- | :--- | :--- |
| `EverydayHeartRateLoadCalculator` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/EverydayHeartRateLoadCalculator.kt` | Pure Kotlin. **PERF-006/WP-21:** consumes already SQL-bucketed, already plausibility-filtered `HrMinuteBucketRow` rows (`HeartRateDao.getMinuteBuckets`) — no longer buckets or filters raw samples itself. Classifies each bucket's `avgBpm` via `HrZoneClassifier` and accumulates per-minute TRIMP via `RasCalculator.calculateDailyTrimp` (Zone 0 excluded from TRIMP, included in `coverageMinutes`). Returns `EverydayHrLoadResult` (`nonWorkoutTrimp`, `totalEverydayTrimp = workoutOnlyTrimp + nonWorkoutTrimp`, `coverageMinutes`, `validBucketCount`, `confidence: LoadCoverageConfidence`). |
| `AssembleEverydayLoadInputUseCase` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/AssembleEverydayLoadInputUseCase.kt` | PERF-006/WP-21/UI-002 extraction from `ScoringRepositoryImpl`. Pure; builds `EverydayHrLoadInput` from the caller-resolved bucket rows + intervals and runs `EverydayHeartRateLoadCalculator`. |
| `AssembleDailySummaryUseCase` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/AssembleDailySummaryUseCase.kt` | Pure summary assembler for uncalibrated and calibrated pipeline branches in `ScoringRepositoryImpl`. |
| `BuildLoadSeriesUseCase` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BuildLoadSeriesUseCase.kt` | PERF-002/WP-20/UI-002 extraction from `ScoringRepositoryImpl`. Pure; runs `ScoringCalculator.compute*EmaWithDecay`/`computeStrainRatio`/`computeLoadScore` for both the workout-only and everyday-HR series given the caller-resolved `dailyTrimpByDate`/`everydayTrimpByDate` maps. Enforces the minimum-history guard (`MIN_HISTORY_DAYS_FOR_LOAD = 28` days since the true first data plus the `MIN_CTL_FOR_LOAD` chronic-load floor, §2.5.1) returning neutral 100 load score during ramp-up or near-zero chronic load. |
| `WalkForwardTrimpContext` / `WalkForwardBaselineContext` / `WalkForwardFatigueContext` / `WalkForwardVo2MaxContext` | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/` | PERF-002/WP-20/WP-22. Held by a multi-day walk-forward (`ResyncRangeUseCase`'s RECOMPUTE phase) across every recomputed day: the TRIMP series (two `TreeMap<LocalDate, Float>` plus the `trackingStartDate` first-data date, fetched once via `ScoringRepository.fetchWalkForwardTrimpContext`), the RHR/HRV baseline sleep-session superset (fetched once via `fetchWalkForwardBaselineContext`, delegating to `BaselineComputer.prefetchWalkForwardSessions`), — WP-27, see §2.8 — the residual-fatigue workout-impulse series + running accumulator (`fetchWalkForwardFatigueContext`), and the wearable VO2 Max readings (`TreeMap<Long, Float>` keyed by `timestampMs`, fetched once via `fetchWalkForwardVo2MaxContext`, see §2.6's VO2 Max paragraph above). |
| `ScoringRepositoryImpl.computeDailySummary` | `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringRepositoryImpl.kt` | Fetches the day's SQL-bucketed HR rows (`HeartRateDao.getMinuteBuckets`) plus sleep/workout intervals, feeds them to `AssembleEverydayLoadInputUseCase`, then `BuildLoadSeriesUseCase` for the ATL/CTL/strain/load assembly, and persists both `*WorkoutOnly` and `*EverydayHr` variants (TRIMP, RAS, total RAS, ATL, CTL, Strain Ratio, Load Score, Readiness, Training Load Readiness, Training Readiness) plus shared Residual Fatigue/acute recovery and `everydayCoverageMinutes`/`everydayLoadConfidence` on `DailySummaryEntity`. Accepts one `WalkForwardContexts` holder carrying the optional `WalkForwardTrimpContext`/`WalkForwardBaselineContext`/`WalkForwardFatigueContext`/`WalkForwardVo2MaxContext` (single `computeAndPersistDailySummary` signature, §2.6/§2.8) to slice shared in-memory data instead of re-querying per day. `ComputeResidualFatigueUseCase` and `ComputeTrainingReadinessUseCase` are injected like every other scoring use case (Hilt-injected into the `ResidualFatigueComputer`/`FinalSummaryAssembler` collaborators), never hand-constructed. |
| `LoadSourceSelector` | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/LoadSourceSelector.kt` | Pure mode-aware projection: `select*` functions pick the `*WorkoutOnly`/`*EverydayHr` variant column or derived value (TRIMP, ATL, CTL, strain ratio, RAS, legacy Readiness, Training Readiness, earliest data date) matching `strainLoadSourceMode`/`rasSourceMode`. Zero Android dependencies. |
| `DailyMetricsMapper` | `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/DailyMetricsMapper.kt` | Builds `DailyMetrics` exclusively through `LoadSourceSelector` for all user-visible strain/load/RAS/readiness fields, so switching either source preference re-projects already-stored data instantly with no recompute. |

The two source preferences (`strainLoadSourceMode`, `rasSourceMode`, both on `UserPreferences`)
are independent: Readiness always derives from `strainLoadSourceMode`, never from
`rasSourceMode`. Coefficients and thresholds live solely in
`EverydayHeartRateLoadCalculator.kt` / `ScoringConstants` — see ABOUT.md for the
user-facing description of `coverageMinutes`, `validBucketCount`, and confidence tiers.

### 2.7 Scoring Regression Testing & Golden Fixtures

To guard scoring calculations against unintended architectural or algorithmic regressions, the repository maintains characterization golden snapshot fixtures:

| Test Suite | Path | Responsibility |
| :--- | :--- | :--- |
| `ScoringGoldenSnapshotTest` | `core/database/src/test/kotlin/app/readylytics/health/core/database/domain/scoring/golden/ScoringGoldenSnapshotTest.kt` | Locks 6 representative single-day execution paths against checked-in JSON fixtures in `core/database/src/test/resources/golden/` (`day_with_workouts_and_frozen_snapshot.json`, `day_with_sleep_spanning_midnight.json`, `day_with_no_sleep_session.json`, `day_with_early_return_uncalibrated.json`, `day_with_hrmax_from_prefs_vs_snapshot.json`, `day_with_nap_and_supplemental_sleep.json`). Uses mock-free fakes and in-memory `HealthDatabase`. Regenerated via `-Dupdate.golden=true`. |
| `GoldenFixtureWalkForwardTest` | `core/database/src/test/kotlin/app/readylytics/health/core/database/domain/scoring/golden/GoldenFixtureWalkForwardTest.kt` | Multi-year walk-forward regression test locking end-to-end multi-day scoring state against `core/database/src/test/resources/golden/scoring_walk_forward_golden.json`. |
| `ScoringEquivalenceGoldenTest` | `core/database/src/test/kotlin/app/readylytics/health/core/database/domain/scoring/golden/ScoringEquivalenceGoldenTest.kt` | Verifies mathematical equivalence between hot-tier (raw 1s samples) and warm-tier (1-minute bucket rollups) TRIMP and sleeping HR percentile calculation paths. |

### 2.8 Residual Fatigue

Residual Fatigue models the decay of recent training load as an exponentially decaying sum of per-workout
TRIMP impulses. The model is always on: there is no enable preference or disabled calculation path. The
value is a raw, unbounded, non-normalized, provisional, workout-only derived input. It feeds Training
Readiness when available but does not modify legacy Readiness or Load Score; those remain separate
projections. Everyday-HR load is never a Residual Fatigue impulse source.

**Pipeline & formula location.** Each workout contributes an impulse of `fatigueGain · trimp` keyed by its
`endTime`, decaying with half-life `halfLifeHours`. An impulse always uses the selected-model canonical
per-workout TRIMP calculated by `ComputeWorkoutTrimpUseCase`; Edwards `trimp` is never a fallback. During a
walk-forward, `ComputeDailyTrimpUseCase` publishes every computed per-workout value (including zero) beside
the daily total, and `DailyTrimpComputer` registers those values with the fatigue context immediately after
the workout pass. Everyday-HR TRIMP is **never** an impulse source, so the value is independent of
`LoadSourceMode`. The formula — at
evaluation time `t`, `F(t) = Σ gain · trimp_i · 2^(−(t − end_i) / halfLife)` — lives in pure Kotlin in
`ComputeResidualFatigueUseCase` (`core/scoring/.../domain/scoring/`): `compute()` is the stateless
summation, `advanceAccumulator()` the incremental decay+add step used by the walk-forward. `ResidualFatigueComputer`
(`core/database/.../data/repository/`) owns the per-day snapshot: it resolves the config from the
preferences snapshot and evaluates at **next-day midnight in the stored scoring zone**
(`ScoringDayContext.nextDayMidnightMs`), and `FinalSummaryAssembler` stamps the result onto the assembled
`DailySummary` (`DailySummary.residualFatigue`; `NULL` means canonical input is incomplete or unavailable,
not that the model is disabled). Zero-TRIMP and future workouts contribute nothing; rest days add no
impulse, fatigue simply decays.
Equal/reversed-timestamp backup rows with no usable HR canonicalize to zero before publication, even when
their stored Edwards `trimp` is nonzero and `modelTrimp` was `NULL`; zero is persisted for convergence and
never enters the positive-only fatigue accumulator.

Every persisted snapshot is therefore an *end-of-day* value. For the current day the persistence evaluation
point is in the future, so today's stored row is a projection to the end of today, not fatigue at the moment
of the sync. This keeps the stored series deterministic and wall-clock independent; the snapshot evaluation
point must not be capped at `now`. The optional current-day Dashboard card instead calls the non-persisting
`computeLive(nowMs, prefs)` path described below, and never derives a live value from the stored snapshot.

**Parameter validation.** `ResidualFatigueConfig` requires finite `halfLifeHours`/`fatigueGain` in its
`init` block, and `ResidualFatigueConfig.clamped(...)` — the constructor `ResidualFatigueComputer` uses —
coerces stored preferences into the `SettingsDefaults.MIN_/MAX_RESIDUAL_FATIGUE_*` bounds, falling back to
the shipped default for a non-finite value. Coercion rather than rejection is deliberate: a bad stored pref
degrades that day to the nearest valid parameter instead of failing the recompute. `compute()` and
`advanceAccumulator()` additionally return a finite zero on a non-positive half-life, since `halfLifeMs` is
the divisor in the decay exponent and a zero would otherwise produce a `NaN` that reaches
`daily_summaries` and the backup JSON.

**Walk-forward integration (WP-27).** Both walk-forward orchestrators (`DailySyncUseCase`,
`ResyncRangeUseCase`) build one `WalkForwardFatigueContext` per run via
`DailyRecomputeSupport.buildWalkForwardFatigueContext(...)` (alongside the WP-20 TRIMP and WP-22 baseline
contexts, as one `WalkForwardContexts` holder) and pass it oldest-day-first to every recomputed day. The context prefetches only historical seed
rows whose workout `startTime` precedes the walk-forward start boundary. Historical resync starts at the
`RetentionBounds.HistoricalWindow.startDate`, whose scoring-zone midnight is the same `startTimeMs` used by
startup's `countUnbackfilledSince` gate and retention cleanup; therefore a row is either inside all three
domains (`startTime >= startTimeMs`) or outside all three, including when the device zone differs.
`WorkoutDao.getCanonicalFatigueSeed`
reads every such retained row with non-null positive `modelTrimp` from Room in stable `(endTime, id)` order;
there is no bounded lookback, Health Connect query, or extra raw-HR scan. Partitioning by workout start keeps a
boundary-straddling workout in the seed so it is neither recalculated nor omitted; if its end is after the first
evaluation, it remains pending. Current-range persisted TRIMP is never preloaded. A priority queue ordered by
`(endTime, workoutId)` receives both seed rows and freshly calculated canonical current-range outputs.
Registration is idempotent by workout ID, so a retried day cannot add an impulse twice, and each evaluation
drains only entries whose end is at or before that timestamp. After the deterministic Room/index and queue
ordering cost, reconstruction and evaluation are **O(W + D)**.

**Dual-cursor preview and commit ordering (WP-22).** To eliminate fatigue state leakage on failed day assembly, `WalkForwardFatigueContext` manages two independent fatigue cursors: a morning cursor evaluated at wake timestamp (`morningCursor.previewThrough(wakeTimeMs)`) for morning recovery metrics, and a day-end cursor evaluated at next-day midnight (`dayEndCursor.previewThrough(nextDayMidnightMs)`). Canonical impulses are registered in a monotonic queue ordered by `(endTimeMs, workoutId)`. Previewing generates an immutable candidate accumulator state without altering the committed baseline. Only after `persistDayAssembly` commits the day's atomic 1-day transaction does `commitWalkForwardContexts` advance the cursors. If a day's calculation fails or degrades to `Unavailable`, the candidate is dropped and neither accumulator is advanced. The walk then continues: the failed day is journaled as a `FAILED_DAY` dirty ticket through the end of the run (`DailyRecomputeSupport.journalFailedDay`, one ticket per day however often it fails), because the days after it were scored without it. The ticket grows with every day scored since: `DirtyRangeStore.extendTickets` moves its end when the day fails again and when a drain starts, because the daily sync stops retrying the day after `MAX_INLINE_RECOMPUTE_DAYS`. Daily sync commits its change tokens and still reports `SYNC_PARTIAL_FAILURE`; the historical walk completes. Only when a whole 30-day chunk of at least 7 days fails is the cause assumed to be general: the run fails at the previous checkpoint and the worker retries.

**Never-backfilled canonical TRIMP (HIGH-2).** `modelTrimp` is backfilled lazily by the walk-forward, so a
retained workout that no walk-forward has touched (restore from a pre-SCORE-001 backup, or a day whose
recompute failed) has `modelTrimp IS NULL`. The seed and fallback queries filter those rows out — correct,
since Edwards `trimp` is never a fatigue fallback — which would otherwise leave the day silently *low*
rather than *unknown*. Two things address that. First, `WorkoutDao.countUnbackfilledBefore` /
`countUnbackfilledThrough`, surfaced by `ScoringDayDataLoader.loadUnbackfilledCountBefore` /
`loadUnbackfilledCountThrough`, let the fatigue paths detect a dropped row (one `COUNT(*)` per walk-forward,
not per day). Both gate queries are **bounded below by `RetentionBounds.resolveHistoricalWindow(prefs).startTimeMs`**,
the same instant `countUnbackfilledSince` uses, and both filter that lower bound on `startTime` so a
boundary-straddling workout is classified identically by all three. All three also count only
never-evaluated rows (`modelTrimpQuality IS NULL`): a workout evaluated without HR stays `NULL` for good, and waiting
for it would blank residual fatigue for the whole retention period. The bound is what makes the gate
terminate: an unbounded gate counts rows the recompute-only resync can never reach (history beyond
`ABSOLUTE_MAX_DAYS` with retention disabled, or backup-restored rows awaiting the next `DataCleanupWorker`
pass), so `seedIncomplete` would stay true on every sync and `daily_summaries.residualFatigue` would stay
`NULL` forever while the self-heal deliberately never fires for those rows. The **seed query itself stays
unbounded** — residual fatigue is exact over all retained history, not a fixed-window approximation; only the
gate is clamped. Second, startup self-heals: `WorkoutDao.countUnbackfilledSince` behind the
`WorkoutTrimpBackfillStatus` port (`core/model`, implemented by `WorkoutTrimpBackfillStatusImpl` in
`core/database`) is a second gate on `DatabaseReadyStartupInitializer.scheduleRecomputeResyncIfNeeded`,
alongside the stale-`scoringVersion` gate — both share one `scheduleResyncWorker(recomputeOnly = true)`
enqueue per launch, bounded by the scoring-zone `RetentionBounds.resolveHistoricalWindow(prefs).startTimeMs`.
That is the same instant as cleanup's cutoff and the first recompute day's midnight, so a device/scoring-zone
gap cannot retain and repeatedly enqueue a row that the walk-forward can never touch. It converges: a recompute
evaluates every workout it touches and persists `modelTrimpQuality` alongside `modelTrimp` (a value, including
`0f`, or `NULL` with quality `UNAVAILABLE` when the workout has no HR samples), and the gate counts only
never-evaluated rows (`modelTrimp IS NULL AND modelTrimpQuality IS NULL`), so the count reaches zero and the
gate stops firing. `UNAVAILABLE` rows are terminal — no recompute can fill them — so counting them would
re-enqueue a full retained-history recompute on every cold start. This also closes the matching
`COALESCE(modelTrimp, trimp)` inconsistency in ATL/CTL.
The remaining piece closes the loop: `WalkForwardFatigueContext.seedIncomplete` is set from
`loadUnbackfilledCountBefore` when a walk-forward context is fetched, and `ResidualFatigueComputer.compute`
returns `null` — not a low value — whenever that flag is set (walk-forward path) or
`loadUnbackfilledCountThrough` is nonzero (single-day fallback path). A partial walk over never-backfilled
history therefore persists `NULL` for every affected day until the startup self-heal's recompute-only
resync lands and backfills the retained workout — at which point the seed is complete again and the walk
reconstructs the same exact value as a full walk from `historyStartDate`.

The **single-day fallback** (no walk-forward, e.g. ad-hoc day recompute) analogously reads every retained
canonical impulse with `endTime <= evaluationTime` and sums it with
`ComputeResidualFatigueUseCase.compute()`. Thus full, partial, resumed, and single-day walks reconstruct the
same exact retained-history value. `advanceAccumulator` remains the single source of truth for the incremental
step, keeping it mathematically identical to the summation path (exponential decay + superposition). Both
paths are always active and independent of workout-only versus everyday-HR load-source mode.

**Settings (proto fields 91–93).** Proto field 91/name `residual_fatigue_enabled` is permanently reserved;
legacy wire-format values are ignored and cannot gate calculation. The active settings are
`residual_fatigue_half_life_hours` (field 92) and `residual_fatigue_gain` (field 93), with defaults 24 h /
1.0 via `SettingsDefaults.RESIDUAL_FATIGUE_*` and guardrails 6–96 h / 0.1–5.0 enforced in
`PhysiologyPreferences.toValidFatigueHalfLife`/`toValidFatigueGain`,
`SettingsValidators.FATIGUE_HALF_LIFE_RULE`/`FATIGUE_GAIN_RULE`, and at the domain boundary by
`ResidualFatigueConfig.clamped`. In `AdvancedResidualFatigueSection` (`feature/settings`), the section header
features an info-icon tooltip (`advanced_residual_fatigue_info_tooltip`) with an explanatory dialog. The two sliders use
`RESIDUAL_FATIGUE_HALF_LIFE_SLIDER_STEPS = 89` and `RESIDUAL_FATIGUE_GAIN_SLIDER_STEPS = 48`: M3
`Slider.steps` counts the stops *between* the endpoints, so those give exactly 1-hour and 0.1 increments
and put the documented 24 h / 1.00 defaults on a stop. Resolved per-day from the preferences
snapshot inside `ResidualFatigueComputer.compute`. Changing fatigue settings invalidates resync
checkpoints and triggers a historical recompute via `HealthDataRefresh.refreshHistorical()`.

**Training Readiness projection integration.** The pure formula source is
`ComputeTrainingReadinessUseCase` (`core/scoring/.../domain/scoring/`); formula details and parameter
ranges belong in ABOUT.md and the in-app About copy, not here. In an ordinary daily, full-resync, or
recompute-only scoring walk, `FinalSummaryAssembler` first obtains the legacy scored summary and stamps
the Residual Fatigue snapshot. It then calls the pure projection once for the workout-only Load Score and
once for the everyday-HR Load Score, using one immutable preference snapshot and
`UserPreferences.appliedTrainingReadinessConfig()`. Both read the live stored load score, unlike Readiness
(§2.5.2), and the final score is always computed from its components (never copied from the stored
Readiness), so it follows the day's training; stored Readiness only gates availability. The normal path therefore adds no Health Connect or
raw-data query and calculates workout TRIMP only once. It persists five nullable `daily_summaries` columns:
shared `acuteLoadRecovery`; `trainingLoadReadinessWorkoutOnly` and
`trainingLoadReadinessEverydayHr`; and `trainingReadinessWorkoutOnly` and
`trainingReadinessEverydayHr`. `LoadSourceSelector.selectTrainingReadiness` projects the branch matching
the active Strain / Training Load source for the default-hidden Dashboard card. Legacy Readiness columns
and every Advisor/AI consumer remain unchanged; the Advisor continues selecting legacy Readiness.

**Parameter-only durable branch.** Editing the S/w controls writes only the editable DataStore fields, so
pending values cannot leak into ordinary sync/recompute output. The explicit **Recalculate Training
Readiness** action captures an immutable `TrainingReadinessConfig` in WorkManager input and calls
`WorkerScheduler.scheduleTrainingReadinessRecompute`. It appends the same `HealthResyncWorker` unique
`RESYNC_WORK_NAME` chain (`MODE_TRAINING_READINESS`) and reuses `WorkInfo`/`RecalcProgress`, foreground
notification, exponential backoff, and the shared `HealthMutationCoordinator` ownership. The worker delegates to
`FullHistoricalResyncUseCase.executeTrainingReadinessProjection`, which retention-bounds the range and
then enters `HealthMutationCoordinator.withMutation` before calling `TrainingReadinessProjectionRecomputeUseCase`. That use case performs exactly one retained
summary query, maps both source projections in memory, and batch-upserts once inside one Room transaction.
It performs no Health Connect access, raw-sample DAO read, TRIMP/load-EMA calculation, or residual-fatigue
reconstruction. Progress callbacks do not write per day, so Compose receives one Room invalidation after
commit rather than a per-day invalidation loop.

A killed/cancelled/failed projection transaction rolls back, preserving the prior five score values and
the prior applied S/w pair. Only after the batch commit succeeds does the worker advance the applied pair;
retrying the same captured input is idempotent. If the user edits again while an older request runs, those
new editable values remain pending after the older pair succeeds. Normal daily/full recomputes continue to
read only the applied pair throughout.

**Visualizations & Presentation Pipeline (optional, default-hidden).**
The calculation is always on; users can optionally visualize Residual Fatigue across two default-hidden surfaces:
1. **Dashboard Metric Card (`CardId.RESIDUAL_FATIGUE`):**
   - Registered in `CardId` and default-hidden in `SettingsDefaults.DEFAULT_DASHBOARD_CARDS` (`isVisible = false`, `defaultDisplayMode = GAUGE`).
   - `GetCurrentResidualFatigueUseCase` returns a tri-state `LiveResidualFatigue`, which `DashboardMetricPresentationFactory` maps as follows. `NotApplicable` (selected day already ended) -> the persisted end-of-day snapshot `DailySummary.residualFatigue`. `Value` (current day) -> live fatigue from `ScoringRepository.computeCurrentResidualFatigue` -> `ResidualFatigueComputer.computeLive(nowMs, prefs)`, which evaluates exponential decay through the current instant rather than tonight's midnight, on the same basis as the Workouts tab decay chart's "now" dot and without mutating `daily_summaries` or the walk-forward accumulator. `Unavailable` (current day, but `computeLive` gated or the lookup threw) -> **NO_DATA**.
   - The tri-state is load-bearing, not stylistic: `Unavailable` must never fall back to the snapshot. The two never-backfilled gates differ — `computeLive` uses `loadUnbackfilledCountThrough(retentionStart, nowMs)` (`endTime <= nowMs`), the snapshot uses `loadUnbackfilledCountBefore(retentionStart, dayStart)` (`startTime < dayStart`). A workout *ending today* with a null `modelTrimp` therefore trips the live gate but not the snapshot's, and `getCanonicalFatigueInputsThrough` filters `modelTrimp IS NOT NULL`, so it contributes zero to the snapshot. Falling back would display a silently understated value in exactly the case the HIGH-2 "unknown, not low" gate exists to catch.
   - Refresh cadence: `DashboardFatigueTicker` emits a minute bucket into `DashboardViewModel`'s `combine` (paired with the RAS-increase flow, since the typed `combine` overloads stop at five sources). The bucket is also part of `FatigueCacheKey`, so the value re-decays once a minute while the dashboard is subscribed, and the memo still absorbs the high-frequency data flows in between. `SharingStarted.WhileSubscribed` stops the ticker shortly after the UI goes away and restarts it with a fresh bucket on resubscribe. The lookup is wrapped so a DB failure degrades to `Unavailable` instead of escaping the transform and killing `stateIn`'s sharing coroutine.
   - Formatted into a `UniversalMetricPresentation`: value formatted to 1 decimal place, unit empty/dimensionless, and secondary text `card_residual_fatigue_secondary` ("Half-life: Xh"). The gauge scale is **multiplied by the configured `residualFatigueGain`** (gauge min=0 / max=`100 * gain`), because the metric is `gain * sum(TRIMP) * decay` and gain is user-settable over 0.1–5.0. Fixed cut-points would read Optimal with a pinned-to-zero gauge at gain 0.1 and Warning with a saturated gauge at gain 5.0. The status classification itself (`< 30 * gain` Optimal, `<= 70 * gain` Neutral, above that Warning, null/non-finite/negative value or non-finite/non-positive gain → NO_DATA) is **not** computed inline here — it lives in the shared pure classifier `ResidualFatigueThresholds.classify(value, gain)` (`core/model/.../domain/scoring/`), and this card calls it rather than duplicating the comparison. `ComputeWorkoutRecommendationUseCase` (§2.11) calls the same classifier for its fatigue-based reason, so the two surfaces cannot drift apart on where "high fatigue" begins.
   - Renders via `UniversalMetricCard` across Gauge, Bar, and Value display modes. Tapping the card navigates to the Workouts tab (`onNavigateToWorkouts`).
2. **Workouts Residual Fatigue Curve Chart (`WorkoutChartId.RESIDUAL_FATIGUE_CURVE`):**
   - Registered in `WorkoutChartId` and default-hidden in `SettingsDefaults.DEFAULT_WORKOUT_CHARTS` (`isVisible = false`).
   - Encapsulated within `ResidualFatigueSection` (`feature/workouts/.../ResidualFatigueSection.kt`) which hosts a native Material 3 `SingleChoiceSegmentedButtonRow` for interactive `1D / 3D / 7D` range selection (`FatigueCurveRange`).
   - Multi-day sampling pipeline across `startDate..endDate`:
     ```
     Selected Date Range (FatigueCurveRange: 1D, 3D, or 7D) & WorkoutsUiState
       │
       ▼ loads historical canonical fatigue seed (35 days before range start)
     WorkoutRepository.getCanonicalFatigueSeed(startDate.atStartOfDay()) -> WorkoutDao.getCanonicalFatigueSeed
       │
       ▼ passed with active workouts & preferences (halfLifeHours, gain)
      GenerateResidualFatigueCurveUseCase (core/scoring/.../domain/scoring/)
        │  Samples the timeline in 15-minute steps taken through ZonedDateTime, not through raw
        │  millis: a DST day is 92 or 100 points, never 96, so timeMinutesFromStart stays aligned
        │  with wall clock and with the real day boundaries
        │  + exact workout completion impulse timestamps (TreeSet<Long>)
        │  Truncated at nowMs (System.currentTimeMillis() from the VM): nothing after the present
        │  is drawn, since it would be a projection. For a past range the bound is inert.
        │  Computes continuous decay: F(t) = sum(gain * trimp * 2^(-(t - end) / halfLife)),
        │  evaluated as a single forward pass (decay the running total between samples, fold in
        │  impulses as they fall due) — O(samples + workouts), same algebra as advanceAccumulator
        ▼
      List<FatigueCurvePoint> (timestampMs, timeMinutesFromStart, fatigueValue)
       │
       ▼ rendered by
     ResidualFatigueCurveChart (feature/workouts/.../ResidualFatigueCurveChart.kt)
       Canvas-based smooth Cubic Bézier curve with bottom area gradient fill,
       X-axis ticks and labels from ResidualFatigueAxis.kt (real zoned midnights / wall-clock hours,
       so a DST day's boundaries are not assumed to sit on multiples of 1440 minutes),
       a "now" dot on the final sample whenever the curve stops short of the axis maximum,
       and an interactive long-press scrubber (press and hold, then drag) with tooltip readout
       (HH:mm for 1D, EEE, MMM d, HH:mm for 3D/7D, both read off the sample's own instant).
     ```

### 2.9 Cardio Fitness (VO2 Max)

VO2 Max processing occurs across several layers:
- **Ingestion:** Wearable VO2 Max records are ingested from Health Connect (`READ_VO2_MAX`) via `HealthConnectBodyMetricsReader.readVo2MaxRecords` and persisted as `vo2_max_records` in Room.
- **Resolver:** `FinalSummaryAssembler` selects the estimated-value calculator from the user's `vo2MaxEstimationMethod` preference (`Vo2MaxEstimationMethod.HR_RATIO` | `MATERKO_ADAPTED`), then `Vo2MaxSourceResolver.resolve` chooses between that tagged estimate and the latest wearable value according to `vo2MaxSourceMode` (Auto, Wearable only, Estimate only). Both estimates are unavailable until scoring calibration completes; both use the same day's wake-up resting-HR baseline (§2.2), and the Materko-adapted path adds `exp(hrvMuMssd)` (the resolved frozen-or-computed RMSSD baseline used by the daily summary).
- **Estimation:** `UthVo2MaxCalculator` implements the Uth et al. (2004) resting-HR-ratio method. `MaterkoAdaptedVo2MaxCalculator` implements the experimental resting-RHR + RMSSD-baseline adaptation and documents its departures from the published Materko model (CDR omitted, pNN50 approximated from RMSSD) and its supported-input guards — see the calculator's own doc comment for the full derivation. Persisted sources distinguish `ESTIMATED_UTH` from `ESTIMATED_MATERKO_ADAPTED`; there is no Room schema change for this addition, and existing `ESTIMATED_UTH` rows are unaffected. The two methods diverge on out-of-range behavior: `UthVo2MaxCalculator` clamps its result to `[15.0, 95.0]`, while `MaterkoAdaptedVo2MaxCalculator` returns `null` (no estimate) for results outside its supported range rather than clamping.
- **Classification:** `CooperNormsClassifier` benchmarks the resulting VO2 Max into 5 categories (Superior, Excellent, Good, Fair, Poor) based on the user's age and sex (using Cooper Institute normative data).

### 2.10 Training Stress Balance (TSB)

Training Stress Balance (TSB) represents readiness based on training load, calculated as `TSB = CTL - ATL`.
- **ATL (Acute Training Load):** 7-day exponentially weighted moving average of TRIMP.
- **CTL (Chronic Training Load):** 42-day exponentially weighted moving average of TRIMP.
- **TSB Zones:**
  - **> +25:** Very Fresh
  - **+5 to +25:** Fresh / Peaked
  - **-10 to +5:** Optimal / Productive
  - **-30 to -10:** Fatigued / Overload
  - **< -30:** High Risk / Overreached
- **UI Presentation:** TSB is shown in the Workouts tab (toggleable) and optionally as a Dashboard card.

### 2.11 Workout Recommendation (HRV-guided)

A daily HRV-guided workout recommendation (Rest / Easy / Moderate / Harder, plus several "unavailable"
states) is decided by the pure `ComputeWorkoutRecommendationUseCase` (`core/scoring/.../domain/recommendation/`).
The evaluator is described first; §2.11.1–§2.11.4 then describe how a morning snapshot is
assembled around it. Snapshot persistence and Dashboard presentation are separate, later tasks.

**Contract.** `compute(input: WorkoutRecommendationInput): WorkoutRecommendationDecision` performs
no reads, clock access, Health Connect/Room lookups, or string localization — every field of
`WorkoutRecommendationInput` (`core/scoring/.../domain/recommendation/`) is a value the caller has
already resolved for the day in question (nightly HRV, HRV z-score plus its baseline low/high
bounds, HRV card status, sleep score, wake-time Readiness, residual fatigue plus its configured gain,
circadian-baseline availability,
the day's calibration flag, and the day's `RecoveryFlag` set). A `null` or non-finite number is
always "unknown", never coerced to a value that happens to read as in-range (e.g. a missing HRV
z-score is never treated as zero deviation). `WorkoutRecommendationState` and
`WorkoutRecommendationReason`/`WorkoutRecommendationDecision` live in `core:model`
(`domain/recommendation/WorkoutRecommendation.kt`) so later persistence/UI tasks can depend on the
model without pulling in `core:scoring`.

**Availability gate (checked in this fixed order; the first failing check wins).**
1. No sleep session for the day → `NO_SLEEP`.
2. Nightly HRV missing, non-positive, or non-finite → `NO_HRV`.
3. Day still calibrating (`isCalibrating`) → `CALIBRATING`. The seven-day calibration gate itself is
   computed upstream and handed in as this one boolean; the evaluator has no clock or day-counter of
   its own and does not re-derive it.
4. No circadian baseline for the day → `NO_CIRCADIAN_BASELINE`.
5. HRV z-score or either bound missing/non-finite, or the bounds not strictly ordered
   (`lowHrvBound < highHrvBound`) → `NO_HRV_BASELINE`.

**Limiting reasons (only once available), in this fixed order — all are preserved, never short-circuited:**
1. `RecoveryFlag.ILLNESS_ONSET` present → `POSSIBLE_ILLNESS`. Other `RecoveryFlag` values (strong
   recovery signal, rest-day success, etc.) do not affect the recommendation.
2. HRV z-score strictly below `lowHrvBound` → `HRV_LOW`; strictly above `highHrvBound` → `HRV_HIGH`;
   at either bound is within the usual range (no reason).
3. Sleep score classified via the existing shared `Float?.scoreStatus()` (`core/model/.../domain/model/MetricStatusExtensions.kt`):
   `POOR`/`WARNING` → `SLEEP_LOW`; `CALIBRATING` (null/non-finite input) → `SLEEP_SCORE_MISSING`;
   `NEUTRAL`/`OPTIMAL` → no reason.
4. Readiness through the same `scoreStatus()` bands: `POOR`/`WARNING` (below 60) → `READINESS_LOW`;
   null/non-finite → `READINESS_MISSING`.
5. Residual fatigue classified via the shared `ResidualFatigueThresholds.classify(residualFatigue, fatigueGain)`
   (§2.8): `WARNING` → `FATIGUE_HIGH`; `NO_DATA` (null/non-finite/negative value or invalid gain) →
   `FATIGUE_MISSING`; `OPTIMAL`/`NEUTRAL` → no reason.

**State derivation.** `POSSIBLE_ILLNESS` in the collected reasons → `REST` (still carrying every
other collected reason, not just illness). Otherwise any non-empty reason list → `EASY`. With no
limiting reason, the day is `HARDER` only when Readiness and Sleep Score both reach
`HARDER_MIN_SCORE` (a private constant of the use case) *and* the HRV card status is `OPTIMAL`; its
sole reason is `ALL_SIGNALS_STRONG`. Any shortfall makes it `MODERATE`, carrying each of
`READINESS_NOT_HIGH`, `SLEEP_NOT_HIGH`, and `HRV_NOT_OPTIMAL` that applies. Every available decision
therefore carries at least one reason for display.

`HRV_HIGH` still outranks an Optimal HRV card. The two use different scales (z-score vs. ratio to
baseline), so a user with very low night-to-night HRV variation can cross the upper z bound before
reaching the default 110% ratio, which leaves `HARDER` unreachable until they lower
`hrvOptimalThreshold`. This is accepted behaviour, stated in `ABOUT.md`.

#### 2.11.1 Morning snapshot & date anchoring

`MorningRecommendationAssembler` (`core/scoring/.../domain/dailysummary/recommendation/`) composes one
`WorkoutRecommendationSnapshot` (`core:model`, `domain/recommendation/`) per local scoring day:
`ruleVersion`, the chosen `wakeSessionId`/`wakeTimeMs`, the `WorkoutRecommendationDecision`, and up
to three `WorkoutRecommendationExample` rows. It takes the existing `ScoringDayContext` — the same
per-day context the daily summary pipeline resolves (§2.1) — so the frozen baselines, scoring
config, and preferences it uses are the day's own, not today's.

**The anchor is a recorded wake time, never a wall clock.** Everything in the snapshot is bounded at
the end of one selected sleep record:

1. `sleepSessionRepository.getSince(nextDayMidnight − CIRCADIAN_CONSISTENCY_WINDOW_DAYS)` loads the
   sleep history once, for both the anchor and the bounded scoring pass.
2. `CircadianWakeBaseline.resolve(...)` (`core/scoring/.../domain/scoring/`) derives the habitual
   wake time from sessions ending **strictly before the target day starts**, so the day being scored
   can never define its own "usual". This is the ≥180-minute / ≥3-session / `consistencyBaselineDays`
   baseline routine extracted from `CircadianConsistencyRepository`, which now calls the same object
   — the circadian consistency score's own behaviour is unchanged. Fewer than three qualifying
   nights means *no* baseline; no noon/07:00 default is substituted.
3. `SelectMorningSleepSession.select(sessions, date, zone, usualWakeMinutes)` (pure,
   `core/scoring/.../domain/recommendation/`) keeps every record whose **end** falls on the target
   local date and picks the one whose wake time is closest to the habitual wake time measured
   **around the clock face** (`min(|Δ|, 1440 − |Δ|)`), tie-breaking by earliest end time then stable
   id. A later nap therefore cannot displace the morning record merely by being more recent. Source
   filtering is whatever Room already applied; it is not re-applied here.
4. With a previously stored snapshot in hand, the assembler keeps its `wakeSessionId` across ordinary
   daytime appends but re-reads the row, so corrected timestamps/stages are picked up. A source that
   no longer exists triggers a fresh selection. With no circadian baseline at all, the snapshot still
   names a source (earliest end, then id) so the unavailable state can be explained — but that
   degenerate pick is **not** retained: only a `wakeSessionId` that backed an *available*
   (Rest/Easy/Moderate/Harder) decision survives the retention rule. Otherwise a day whose baseline later
   becomes resolvable through backfill would stay anchored to a fallback session (e.g. the 03:00
   segment of a split night) instead of re-running proper wake-time selection.
5. No sleep record ending on the date → `wakeSessionId`/`wakeTimeMs` are null and the evaluator is
   asked with `hasSleep = false`, yielding `NO_SLEEP`.

#### 2.11.2 Bounded recovery inputs (`MorningRecoveryLoader`)

The loader does **not** copy the completed day's stored `zLnHrv`, sleep score, or illness flag:
those are computed at next-day midnight, where a nap recorded later the same day can still move
them. Instead it re-runs the *same* `ComputeSleepMetricsUseCase` with the same formulas and a
narrowed `SleepMetricsRequest`:

- `dayEndMs = wakeTimeMs`, so `SleepBaselineWindowResolver.resolve`'s sleeping HR history and HRV μ/σ windows stop at the
  wake time;
- `currentSessionIds = { selected session }`, so nightly HRV (`CurrentNightHrvResolver`, floating
  mean — never a rounded UI value) and sleeping HR come from that record alone. The wake-up RHR is not an input here, so readings
  taken after waking can never reach the recommendation;
- `prefetchedSessions` pre-truncated at the wake time, so the regularity modifier's circadian score
  (`SleepModifierResolver` → `CircadianConsistencyRepository.scoreFor`) cannot see a later nap;
- `sleepingHrBaselineValue` **re-derived** at the wake time. `ScoringDayContext.initialBaselines.sleepingHrBaselineValue`
  cannot be forwarded: for an unfrozen day it comes from `computeSleepingHrBaselineBetween(dayMidnight,
  nextDayMidnight)`, a window that deliberately includes the day's own later sessions, and it becomes
  `baselineSleepingHr` → `zRhr` → `isRhrOptimal` → `RecoveryFlag.ILLNESS_ONSET` → Rest. The loader calls the
  same method with `toMs = wakeTime` and falls back to `DEFAULT_RHR_BPM`, like `ResolveDailyBaselinesUseCase`;
- `loadScore`/`loadScoreEverydayHr` **re-derived** by `LoadSeriesResolver` with the target day's own
  TRIMP set to zero, i.e. the load as it stood before any of the day's training. The stored row's load
  score cannot be used: it is absent on a day's first run (reading as a worst-case 0) and on later runs
  already includes workouts recorded after waking. The resolver is the same one
  `ReadinessSummaryCoordinator` uses with the day's real TRIMP, and it reads the prefetched
  `WalkForwardTrimpContext` during a walk-forward;
- `forceLiveBaselines = true`, which keeps the pass on live, `dayEndMs`-bounded windows even after the day's
  baseline has been frozen (below).

**Failure degrades to no snapshot, never to a failed day.** If that `ComputeSleepMetricsUseCase` pass
returns a failure, `MorningRecoveryLoader` logs it at WARN and returns `null`; `assemble` returns
`null`; and `ScoringRepositoryImpl` keeps whatever snapshot was already stored for the day
(`context.dailySummary?.workoutRecommendation`, so a transient failure never *erases* guidance a
previous run computed), leaving `workoutRecommendation` `null` for a day that never had one. The
day's own scores are unaffected and still persist. This must not throw: the recommendation is
assembled *after* the readiness pipeline has produced a complete summary, and throwing would abort
`computeAndPersistDailySummary` — which would leave the day without any scores, and its `FAILED_DAY`
ticket would make `DatabaseReadyStartupInitializer` re-enqueue the same doomed pass on every
launch. `null` is the existing "no snapshot for this day" value; a
computation failure is deliberately *not* dressed up as one of the unavailable
`WorkoutRecommendationState` values, which are user-facing explanations of missing *data*.
`ComputeSleepMetricsUseCase` rethrows `CancellationException` before it can become a failure result,
so cancellation still propagates.

**Why the freeze is bypassed here.** Ordinary scoring reads a day's frozen baseline snapshot
(`hrvMuMssd`/`hrvSigmaMssd`/`sleepingHrBaselineBpm`/`sleepingHrSigma`) once `AssembleDailySummaryUseCase` stamps
`baselineCalculatedAtDate`, and `BaselineComputer`'s `*Between` methods refuse to recompute a frozen day at
all. But that snapshot was itself computed with `dayEndMs = next-day midnight`. A morning-anchored caller
that honoured it would silently switch bounding regimes the instant a day froze, so the *first* assembly of
a day and every *later* replay of the same day could disagree — defeating the reproducibility this section
exists to guarantee. `SleepMetricsRequest.forceLiveBaselines` (default `false`) and
`BaselineComputer.computeHrvWindowsBetween`/`computeSleepingHrBaselineBetween`/`computeHrvBaselineBetween`'s `ignoreFrozenSnapshot`
(default `false`) are the opt-outs that keep the recommendation on one regime. They are only sound because
the recomputed values feed the evaluator alone and are never written back into `daily_summaries`'s frozen
baseline columns (`hrv_mu_mssd`, `hrv_sigma_mssd`, `rhr_bpm`, `rhr_sigma`, …) or any TRIMP/readiness field —
those, and the resync's exact-reconstruction guarantees, stay untouched. The *decision* the evaluator
produces is persisted (§2.11.5, `daily_summaries.workoutRecommendationJson`), but that is a value object
written once per day's assembly and replaced wholesale on the next one, not fed back into the baseline
pipeline above.

**Calibration.** `ComputeSleepMetricsUseCase` does not stamp `isCalibrating` on the summary it returns (it
passes the caller's value straight through), so the loader resolves it through the same `CalibrationGate`
the daily pipeline uses, with `toMs = wakeTime`. A frozen day short-circuits to calibrated in both paths —
the freeze stamp is only ever written for a day that already passed this gate.

Beyond `sleepingHrBaselineValue` and `forceLiveBaselines`, no *bounding* fields were needed; `dayEndMs`,
`currentSessionIds` and `prefetchedSessions` already existed for ordinary daily scoring, which continues to
pass next-day midnight, the aggregated core cluster, and the walk-forward prefetch. (`SleepMetricsRequest`
did later gain `core: CoreRecoveryInput` for WP-14/C4 — see §2.4.1 — but this loader satisfies it with a
degenerate single-session `CoreRecoveryInput.fromSingleSession(...)` rather than a new bounding regime: this
path has no core/nap cluster context of its own, so `session` is treated as its own core.)

Readiness is the output of that same pass, selected by `LoadSourceSelector.selectReadiness` for the
user's `strainLoadSourceMode`. Like the Readiness card it ignores the day's training (§2.5.2), but it can
still differ from the card, because the card's sleep windows close at next-day midnight and these close at
the wake time.

The HRV card status is `assessHrv(...)` with the user's `hrvOptimalThreshold`/`hrvWarningThreshold`,
against `BaselineComputer.computeHrvBaselineBetween` closed at the wake time (scored night included, as
on the card) with `ignoreFrozenSnapshot = true`.

The remaining inputs: HRV deviation bounds are `EmergencyFlagThresholds.illnessZHrvThreshold` /
`.strongRecoveryZHrvThreshold` from the **frozen** profile (`DailySummary.snapshotProfile`, rebuilt
through `ScoringConfigFactory` when it differs from the live preference), so switching profile later
cannot retroactively move a frozen day's bounds — and a positive strong-recovery flag is never
treated as permission to train harder, it only defines the upper bound. Residual fatigue comes from
`ResidualFatigueComputer.computeAt(wakeTimeMs, prefs)` (§2.8), which reuses the exact single-day
fallback and its never-backfilled gate, never advances the shared day-end walk-forward accumulator,
and is not persisted; `computeLive` is now a thin alias of it. As described above, a failed
sleep-metrics pass degrades to no snapshot rather than aborting the day or retrying the outer
computation; `CancellationException` still propagates throughout.

#### 2.11.3 Historical examples (`WorkoutExampleLoader` → `SelectWorkoutRecommendationExamples`)

Only `EASY`, `MODERATE`, and `HARDER` decisions load examples. The window is `wakeTime − 30 days` through
`wakeTime`. `WorkoutExampleLoader` narrows candidate rows first (duration > 15 min, non-blank
exercise type, fully inside the window), fetches the 42-day summary history once per window rather
than per workout, and runs `GetWorkoutDisplayMetricsUseCase.execute` afresh on every load.
Classifications are not cached across scoring calls: stable-ID workout replacements, HR-sample
corrections, and RHR-baseline corrections must all be reflected when examples are recomputed,
even when workout IDs and preferences remain unchanged.

Both of the assembly's history reads are **bounded at both ends**, via
`SleepSessionRepository.getInRange`/`DailySummaryRepository.getInRange` (the bounded counterparts of
`getSince`, matching `WorkoutRepository.getInRange`'s existing shape). The unbounded `getSince` reads
they replaced returned every row through *today*, so replaying N retained days cost O(N²) row
materializations — plus, for summaries, a `UserPreferences` read and a `WorkoutRecommendationCodec`
JSON decode per row — for windows only ~60 and ~42 days wide. The sleep window is
`[dayEnd − CIRCADIAN_CONSISTENCY_WINDOW_DAYS, dayEnd]` (every consumer already discarded anything
ending after the day); the summary window ends at the newest candidate workout's local midnight
(`GetWorkoutDisplayMetricsUseCase` evaluates its ATL/CTL EMA *at* each workout's own date, and this
loader consumes only `classification.finalLoad`, which does not read the summary history at all). `finalLoad` is that use
case's canonical `classification.finalLoad` — not a re-derived score — so an example reads exactly
as the workout does elsewhere; rows with no classification are dropped, and a non-finite or
non-positive average HR is omitted rather than reported as zero.

The pure `SelectWorkoutRecommendationExamples` then filters by allowed load level (`EASY` →
`VERY_LIGHT`/`LIGHT`; `MODERATE` → `MODERATE`; `HARDER` → `HARD`/`VERY_HARD`), sorts by end time descending with
`workoutId` as the final tiebreak, de-duplicates by exercise type, and takes at most three.

#### 2.11.4 Determinism

A day's snapshot is a function of the stored rows and the wake anchor alone, so computing it once on
the morning itself and replaying it during a full historical resync produce identical output.
Concretely: the anchor comes from recorded end times (not `Instant.now()`); the habitual wake time
uses only strictly-earlier days; every read is bounded at the wake time; residual fatigue is
evaluated at the wake time through the exact reconstruction path; and every ordering has a stable
final tiebreak. A nap recorded that afternoon and a workout recorded that evening leave the complete
snapshot byte-for-byte unchanged — this is asserted directly in
`MorningRecommendationAssemblerTest`.

**Reproducibility is bounded by retention, not unconditional.** The guarantee above holds only while
the raw sleep/HR/HRV history a replay needs is still on-device. §2.11.2 deliberately re-derives HRV
and RHR baselines live at wake time (`forceLiveBaselines = true`) rather than reusing the day's frozen,
day-end-bounded snapshot — necessary for correctness, since a frozen snapshot was computed with a
different bounding regime. But a live re-derivation reads whatever raw history currently exists in
Room: once `DataCleanupWorker` prunes samples older than the retention cutoff (§1's Cold tier), a
replay of a day near or before that cutoff can see a shorter HRV/RHR lookback window than the original
morning computation did, because some of the nights that originally fed its baseline are no longer
present (or now only exist as a warm-tier reconstruction, itself a measured approximation — see
"Determinism across tiers" above). This is the same **idempotent-within-a-tier** doctrine this
document already applies to warm-tier HR reconstruction, extended to the recommendation path: replay
reproduces the original decision exactly as long as the underlying raw window is unchanged, and
degrades to a measured approximation, not a bit-identical replay, once retention has moved that window.

#### 2.11.5 Persistence (`WorkoutRecommendationCodec`, `daily_summaries.workoutRecommendationJson`)

`ScoringRepositoryImpl.computeDailySummary` calls `MorningRecommendationAssembler.assemble` last —
after the daily TRIMP/RAS pass and `FinalSummaryAssembler.assemble` have produced `finalSummary` —
and returns `finalSummary.copy(workoutRecommendation = assembler.assemble(context, previous =
context.dailySummary?.workoutRecommendation) ?: previous)` — the `?: previous` fallback keeps an
already-stored snapshot when this day's assembly degrades to `null` (§2.11.2), the same "no fresh
value means keep the stored one" rule `withStepCount` applies to step counts. It never recurses back
into `computeDailySummary`.
`context.dailySummary` is the row already loaded for this exact day by
`ScoringDayContextResolver.resolveScoringDayContext` (`scoringHistoryRepository.getDailySummaryByDate`),
so `previous` is always the snapshot actually stored for that day, not a stale or cross-day value; it
feeds `MorningRecommendationAssembler`'s source-session retention rule (§2.11.1) — passing only the
one-argument `assemble(context)` would silently disable that retention and re-run selection from
scratch on every call.

`ScoringRepositoryImpl` no longer builds any collaborator itself, and the former parameter-object
holders (`ScoringDataLoaders`, `ScoringDayUseCases`, `MorningRecommendationDependencies`) are gone.
Every collaborator -- `DayAssembler`, `WalkForwardContextLoader`, `MorningRecommendationAssembler`
(with `MorningRecoveryLoader`/`WorkoutExampleLoader`), `FinalSummaryAssembler`,
`ResidualFatigueComputer`, `CalibrationGate` and the rest of the §2.x scoring-collaborator table -- is
a Hilt-injected `@Singleton` with an `@Inject` constructor, so the repository constructor takes only
`SettingsRepository`, `DayAssembler`, `ScoringDayDataLoader`, `ResidualFatigueComputer`,
`WalkForwardContextLoader` and `ScoringRuntime`. Because they are singletons, one
`ResidualFatigueComputer` and one `CalibrationGate` are shared by `FinalSummaryAssembler`,
`MorningRecoveryLoader`, `WalkForwardContextLoader` and the repository (both are stateless aside from
the caller-supplied walk-forward context). The recommendation dependency stays required, not
optional: a repository built without it would silently produce permanently-null recommendations.
Hand-built graphs (the test factory `createScoringRepositoryForTest` and the benchmark
`ScoringBenchmarkHelper`) mirror the same sharing; no runtime behavior changed.

`WorkoutRecommendationCodec` (`core/database/.../data/mapper/WorkoutRecommendationCodec.kt`) is the
only place that turns a `WorkoutRecommendationSnapshot` into the column's TEXT value and back, using a
dedicated `Json { ignoreUnknownKeys = true; encodeDefaults = true }` instance (no shared production
`Json` existed elsewhere in this module to reuse; `encodeDefaults` keeps `ruleVersion` explicit in the
stored payload, `ignoreUnknownKeys` lets a future app version's added fields round-trip through an
older build). Its validation constants are imported, not duplicated: `RULE_VERSION` and
`EXAMPLE_STATES` are `internal` on `MorningRecommendationAssembler.kt` specifically so the codec reads
the same values the assembler stamps, and the example-count limit is
`SelectWorkoutRecommendationExamples.MAX_EXAMPLES` (`core/scoring`, exposed non-`private` for the same
reason) -- a hand-duplicated copy would let a future rule-version or example-count change in one file
silently desync from the other, so every snapshot written by the new build decodes as absent with no
error anywhere. `decode` treats any unrecognized `ruleVersion`, any wake-session/wake-time nullness
mismatch, more than three examples, examples sharing an `exerciseType` (the producer keeps at most one
example per type), or examples attached to a non-`EASY`/`MODERATE`/`HARDER` state as **absent** (`null`) rather
than coercing it into a decision — a corrupt or future-version row must read back as "not calculated
yet," never as a guessed `HARDER`. `DailySummaryMapper` calls the codec both ways (`toDomain`/
`toEntity`), so the recommendation travels through the same single upsert as every other computed
field — one `dailySummaryDao.upsert(entity)` call commits category, reasons, and examples together;
there is no separate examples table. A *computation* failure inside assembly (a failed sleep-metrics
pass) degrades to no snapshot and the day still writes normally — see §2.11.2. An *operational*
failure that throws (a Room read failing outright, say) still propagates: assembly runs before the
`persist`/`computeAndPersistDailySummary` call, so the whole day's write is aborted and the prior
persisted row is left untouched rather than partially overwritten.

`daily_summaries.workoutRecommendationJson` is additive/nullable (schema v19, above); a `null` value
means "not calculated yet" — including every row from before this column existed — and is presentation-
distinct from an assembled snapshot whose own `decision.state` is an unavailable value such as
`CALIBRATING`. That presentation distinction is drawn by the dashboard UI, not by this persistence
layer.

**Resync cost (accepted, not yet optimized).** `DailyRecomputeSupport.recomputeDay` →
`computeAndPersistDailySummary` runs recommendation assembly on *every* day of a full historical
resync, exactly as it does for the daily-sync path -- there is no walk-forward fast path for it. Per
day this adds: a bounded `getInRange` sleep-history query (~60 days — it was an unbounded `getSince`,
which made this cost quadratic in retained history rather than per-day constant; see §2.11.3), a full sleep-metrics pass with
`forceLiveBaselines = true` (bypassing the frozen-baseline short-circuit ordinary scoring uses once a
day is frozen), a `CalibrationGate` evaluation, a residual-fatigue evaluation, and — for any day whose
decision lands on EASY/MODERATE/HARDER — a 30-day workout-example load plus its bounded 42-day summary read
(also formerly an unbounded `getSince`, and the worse of the two: `DailySummaryRepositoryImpl.getSince`
reads preferences and maps every returned row through `DailySummaryMapper`, JSON decode included, so
the waste compounded as the backfill populated the very rows it was redundantly re-fetching). Both
reads are now O(window) rather than O(remaining history), making this cost genuinely per-day constant.
None of this is shared across days the
way `WalkForwardTrimpContext`/`WalkForwardBaselineContext`/`WalkForwardFatigueContext`/
`WalkForwardVo2MaxContext` amortize the rest of the pipeline (PERF-002/WP-20/WP-22/WP-27). This is an
accepted cost for this task, not an oversight: batching or otherwise amortizing recommendation
assembly across a walk-forward resync is deferred to whichever future task first has reason to
optimize it. The backfill/upgrade task that follows this one (§1.2's scoring-version-5 paragraph,
above) intentionally does not scope this cost down or skip recommendation assembly for any day — the
version-5 marker asserts a *full* recompute happened, which requires every retained day to actually
get a recommendation.

---

## 3. Presentation Layer (Calculated States → UI)

### 3.1 ViewModels → `StateFlow`

ViewModels collect repository flows, fuse them with `combine()`, and expose immutable
`*UiState` via `stateIn()`. Screens collect with `collectAsStateWithLifecycle()`.

| ViewModel                                                                                                   | Path                                                          | Exposes                                                                                                                                                                                                                    |
| :---------------------------------------------------------------------------------------------------------- | :------------------------------------------------------------ | :------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `DashboardViewModel`                                                                                        | `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/DashboardViewModel.kt` | `uiState: StateFlow<DashboardUiState>` (summary, card map, circadian, RAS, `recalcProgress`); `onRefresh()` → `foregroundSyncController.triggerDailySync()`. Dashboard presentation factories classify raw metric values once to create card status, while `DashboardMetricScalePreparer` provides marker geometry and unavailable reasons only. The overnight-average SpO2 card uses: below 90% Poor; 90–94% Warning; 95–97% Neutral; 98% and above Optimal. |
| `SyncViewModel`                                                                                             | `ui/sync/SyncViewModel.kt`                                    | `uiState` (sealed sync state machine), `isSyncing`, `recalcProgress` (forwarded from `ForegroundSyncController`).                                                                                                          |
| `VitalsViewModel`                                                                                           | `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/overview/VitalsViewModel.kt`         | HRV / RHR / SpO2 / body temperature trends (daily points for 7D/30D, monthly averages for 180D, quarterly averages for 360D) + baseline bands (body temperature via `BodyTemperatureBaselineProvider` — see §1.5).                                                                                     |
| `SleepViewModel`                                                                                            | `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepViewModel.kt`                      | Sleep summary, stage timeline, circadian consistency, sleep window/duration trend data, sleep HR timeline.                                                                                                                                    |
| `WorkoutsViewModel` / `WorkoutDetailViewModel`                                                              | `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/`                                 | Daily TRIMP/strain trends, RAS breakdown; per-workout TRIMP/strain/HRR. Per-workout load cards/rows consume `ComputeWorkoutLoadMetricsUseCase` so history and detail show the same rounded TRIMP and gained-strain values plus the same derived **overall load** and optional **intensity** label. For post-workout HRR, `WorkoutDetailViewModel` extends both the Health Connect pull and Room heart-rate query through `workout end + 3 minutes + hrrToleranceSeconds`; `RecoveryMetricsMapper` then matches each 1/2/3-minute target to the nearest sample inside an inclusive `±hrrToleranceSeconds` window (default `30` seconds). The workout chart and end-of-workout HR input stay clamped to samples at or before the workout end, so the extended recovery read does not widen the plotted workout timeline or shift `endHr`. |
| `HeartRateDetailViewModel`                                                                                  | `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/heartrate/HeartRateDetailViewModel.kt`| Intra-day HR samples + zone totals.                                                                                                                                                                                        |
| `StepDetailViewModel` / `WeightDetailViewModel` / `BloodPressureDetailViewModel` / `BodyFatDetailViewModel` | `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/`                                     | Per-metric trends, statuses, formatted display.                                                                                                                                                                            |

### 3.2 UI state wrappers

`@Immutable` data classes: `DashboardUiState` (+ intermediates in
`feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/DashboardFlowIntermediate.kt`), per-screen
`*UiState` (`HeartRateDetailUiState`, `VitalsUiState`, `SleepUiState`, `WorkoutsUiState`, …),
and `feature/settings/src/main/kotlin/app/readylytics/health/feature/settings/SettingsState.kt` (incl. `SyncSettingsState` with resync current/total
progress).

**PERF-005/WP-23 — HR observation.** `DashboardFlowIntermediate.createDashboardHrFlow` (dashboard
day-summary card) observes `HeartRateRepository.observeAggregateByTimeRange` — SQL
`MIN`/`MAX`/`AVG`/`COUNT` (`HeartRateDao.observeAggregateByTimeRange`, `HAVING COUNT(*) > 0` so an
empty range maps to `null` rather than a row of NULLs) — instead of the full raw-row
`observeByTimeRange`, so a resync's 500-row ingest batches invalidating the Flow re-run a
single-row aggregate instead of re-materializing/re-mapping the whole day. `HeartRateDaySummary` no
longer carries `hourlySamples` (the hourly bucket it fed was computed but never rendered by any live
UI). `HeartRateDetailViewModel` (which genuinely needs the full per-sample series for its
chart/zone-totals) keeps observing raw rows via `observeByTimeRange`, but `.debounce(500)`s the Flow
so a burst of ingest-batch invalidations collapses into one re-render.

**Card Trend and Daily bars modes (Dashboard, Vitals, Sleep, Workouts).**
`BuildMetricHistoriesUseCase` (`core/scoring/.../domain/dashboard/`) turns a 7-day `DailySummary`
window into one `DailySeries` (`core:model`) per card with per-day history (days outside
`selected date − 6 … selected date` are dropped, missing days stay `null`). It only reads stored
values: load metrics go through `LoadSourceSelector` and TSB through `TrainingStressBalanceCalculator`
on the workout-only ATL/CTL (as its card does). The reference holds one value per day: HRV, RHR and
sleeping-HR use each day's stored baseline (as the Vitals charts do), while the body-temperature
baseline (the selected day's, only where the caller supplies it) and the sleep/step goals repeat.
`toCardHistories()` (`core:ui`, `metriccard/CardHistories.kt`) adds the chart styling: the minimum
span and where bars start (`HistoryScale`): totals and scores from zero, measurements (HRV, heart
rates, weight, body fat, SpO2, temperature, VO2 max) over their data range. Sleep Score, Readiness
and Training Readiness bars also have a fixed `fullScale` of 100, so their height is the score itself,
and RAS bars one of 125, with higher values cut off; other totals are scaled to the highest value or
goal of the window.

Each tab supplies its own window and carries the result as `cardHistories` in its UI state:

| Tab       | Window source                                                                     |
| :-------- | :-------------------------------------------------------------------------------- |
| Dashboard | The window the RAS breakdown already observes (`DashboardCardsFactory`); Residual Fatigue's last point is replaced by the live value the card shows |
| Vitals    | The summaries `VitalsViewModel` already observes, with the body-temperature baseline |
| Sleep     | `ObserveSleepDayUseCase` (`SleepDay.recentSummaries`, which also yields the previous day) |
| Workouts  | The load-trend summaries in `WorkoutsDataLoader`                                  |

Which cards offer the two modes is decided by `DashboardCardCatalog` and `SleepCardCatalog`. On the
Sleep tab only the cards with a Dashboard equivalent do (Sleep Score, Sleep Duration, Sleeping HR);
the weekly RAS card on Workouts stays pinned to Value; Heart rate and Blood pressure have neither.
The global display mode in Settings offers both and changes only the cards that support them.

### 3.3 Compose render & visualization components

| Component                                                                                     | Path                                              | Role                                                                                                                                       |
| :-------------------------------------------------------------------------------------------- | :------------------------------------------------ | :----------------------------------------------------------------------------------------------------------------------------------------- |
| `MainScaffold` / `RecalcProgressBanner`                                                       | `ui/scaffold/MainScaffold.kt`                     | Root scaffold, bottom nav, pull-to-refresh; renders the determinate "Recalculating day X of Y" banner (`R.string.recalculating_progress`). |
| `AboutScreen` / `AboutViewModel`                                                              | `feature/about/`                                  | Feature-owned About explanation flow and dismissal preference write (`AboutPreferences.updateAboutDismissed(true)`).                         |
| `InsightDetailSheet` / `InsightDetailRepository`                                              | `feature/insights/`                               | Feature-owned insight explanation sheet + resource-backed detail assembly. `MainNavHost` owns selected insight state and composes the sheet for dashboard via callback + composable slot, avoiding feature-to-feature edges. |
| `UniversalMetricCard`                                                                          | `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/metriccard/UniversalMetricCard.kt`, `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/metriccard/UniversalMetricRenderers.kt` | Soft Arc Metric Card gauge layout (status-colored) with comparison delta pill (`UniversalGaugeRenderer` → `M3MetricGaugeWithValue`, `UniversalMetricDeltaPill`). |
| `UniversalHistoryRenderer` / `MetricTrendChart` / `MetricDailyBarsChart`                      | `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/metriccard/` (`TrendGeometry.kt`, `DailyBarGeometry.kt`) | Trend and Daily bars modes of the metric cards on all four tabs (`ScaleMetricCard` wires a card to them) and the Steps card: `Canvas` sparkline or one pill per day, dashed reference, highlighted selected day, empty slot for a missing day. |
| `UniversalMetricCard` / `MetricTooltip`                                                      | `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/metriccard/UniversalMetricCard.kt`, `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/MetricTooltip.kt` | Status-colored metric cards with tooltips. |
| `TrendCharts`                                                                                 | `ui/components/TrendCharts.kt`                    | Vico line charts (`TrendChart`, `MultiSeriesTrendChart`) — Bezier curves, gradient fills, M3 tonal mapping.                                |
| `SingleBloodPressureChart` / `BloodPressureSplitChart`                                        | `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/bloodpressure/`                       | Vico dual-series synchronized BP charts.                                                                                                   |
| `HrTimelineChart` / `StepsBar`                                                                | `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/`                                     | Custom `Canvas` visualizations in feature:vitals.                                                                                          |
| `RasWeeklyBar`                                                                                | `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/`                                 | Custom `Canvas` visualization in feature:workouts.                                                                                         |
| `TrainingMixSection` / `TrainingMixCard`                                                      | `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/`                                 | Custom `Canvas` donut chart visualization of weekly training distribution by activity type.                                                |
| `RouteContourCard` / `WorkoutPerformanceCharts`                                               | `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/`                                 | Custom on-device `Canvas` route contour visualization (Douglas-Peucker line simplification) and pace/speed/elevation charts.               |
| `SleepStagesChart` / `SleepArchitectureBar` / `SleepHrChart`                                  | `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/`              | Sleep stage + sleep HR Canvas visualizations.                                                                                              |
| `VicoChartTooltipOverlay` / `DataPointTooltip`                                                | `ui/components/`                                  | Passive point-highlight overlay + floating tooltip popup for charts; the popup dismisses itself on the next outside touch.                 |
| `LongPressMarkerController` / `detectLongPressSelection` / `dismissOnMultiTouch`              | `ui/components/`                                  | Long-press-to-open chart tooltips (Vico marker controller + scrub gate, Canvas selection, multi-touch dismissal), so scrolling over a chart never flashes one.|
| `ReorderableCardGrid` (+ `reorder/DragController`)                                            | `ui/components/`                                  | Drag-and-drop dashboard card grid.                                                                                                         |
| `SleepTrendChart`                                                                             | `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepTrendChart.kt` | Vico stacked column & line dual-axis sleep window & duration chart.                                                                        |                                                                        |

### 3.4 Recalc-progress trace (background job → UI)

`ResyncRangeUseCase.run()` reports `(phase, current, total)` at the start of each of its four
phases and, for `INGEST`/`RECOMPUTE`, again after each unit of work (a chunk / a day) completes.
**PERF-002/WP-20:** this per-day `onProgress` signal is unchanged, but the RECOMPUTE phase's
*durable checkpoint save* is no longer written after every day — it now saves every
`RECOMPUTE_CHECKPOINT_INTERVAL_DAYS` (30) days, or on the final day, since recompute is idempotent
and a kill-and-resume redoing up to one interval's worth of already-correct work is cheaper than a
proto-DataStore write per day across a multi-year resync.

`DailySyncUseCase.run()` (the daily pull-to-refresh path — see §2.2/HC-009) feeds the identical
`RecalcProgress` pipeline: it fires `(INGEST, pagesIngested, 0)` after each streamed HC HR/HRV page
persists during `HealthIngestionCoordinator.ingestWindow`, `(RECONCILE, 0, 0)` once immediately
before `SessionLinkReconciler.reconcile`, then determinate `(RECOMPUTE, completedDays, totalDays)`
across its walk-forward. Both `INGEST` and `RECONCILE` are indeterminate on this path (`total = 0`)
since neither a page count nor a reconcile pass has a known total up front — see Phase 1 of
`internal-docs/plans/HEAVY_DATA_SYNC_STABILITY_PLAN.md`.

`HealthResyncWorker` (background WorkManager resync, first-launch load included) and
`DailySyncUseCase.run()` (foreground daily sync, via `ForegroundSyncController.executeSync`) both
funnel through the same `RecalcProgress(phase, current, total)` type:

```
ResyncRangeUseCase.run() / DailySyncUseCase.run()
  → onProgress(phase, current, total)                              // phase-start + per-unit signals
     → HealthResyncWorker / ForegroundSyncController.executeSync / triggerDailySync
        → ForegroundSyncController.recalcProgress: StateFlow<RecalcProgress?>
           → SyncViewModel.recalcProgress
              → MainScaffold's RecalcProgressBanner / SyncProgressScreen (collectAsStateWithLifecycle)
```

`RecalcProgress.fraction()` (`core/model/.../FeatureSyncPorts.kt`) is the single shared computation
all three UI surfaces (bottom banner, full-screen `SyncProgressScreen`, foreground-service
notification) use to render one continuous `LinearProgressIndicator`. Each `ResyncPhase` value owns
an equal-width slice of the bar, derived generically from `phase.ordinal / ResyncPhase.entries.size`
(25% each for the current 4 phases: `INGEST` 0-25%, `PRUNE` 25-50%, `RECONCILE` 50-75%, `RECOMPUTE`
75-100%). On the **historical resync path**, `INGEST` (chunked HC re-fetch) and `RECOMPUTE`
(walk-forward days) report real `current`/`total` and fill smoothly within their slice; `PRUNE` and
`RECONCILE` are single non-chunked passes with no natural sub-progress, so they simply hold the bar
at their slice's start until the next phase begins. On the **daily sync path**, `INGEST` and
`RECONCILE` are always indeterminate (`total = 0`, guarded by `fraction()`'s `total > 0` check) and
likewise hold at their slice's start — `MainScaffold`/`SyncProgressScreen` render a page-count label
instead of a "N of M" count for indeterminate `INGEST`. When a historical resync resumes from
checkpoint, progress starts directly at the resumed phase/offset instead of resetting to zero.

**Settings gating signal.** The Settings screen derives "is a resync running" from
`HistoricalResyncController.state.running` (`WorkManager.getWorkInfosForUniqueWorkFlow(RESYNC_WORK_NAME)`
checking for `WorkInfo.State.RUNNING` or `WorkInfo.State.ENQUEUED`). This durable WorkInfo state
reliably reflects active or enqueued work across the unique work chain. The previous ephemeral
`ForegroundSyncGateway.isResyncing` bridge was removed. All scoring-input Settings controls — Resync button, Data-Sources
Apply, Recalculate scores, HR zones, physiology profile, TRIMP/RAS sliders, sleep scoring inputs
(goal/weight-profile/oversleep/merge-gap/etc.), HRV/RHR baseline overrides, resting-HR window, sleeping-HR percentile,
HRR tolerance, circadian threshold, and load-source pickers — disable while `isResyncing` is `true`, so no
resync or recompute can be kicked off mid-resync. Display/theme, unit-system, retention, step-goal,
backup, and issue-reporting controls stay enabled.

**Recalculate-scores baseline.** The "Recalculate scores" button enables only while the three
sleep-scoring inputs (weight profile, goal sleep hours, hypersomnia onset percent) differ from the
values history was last computed with. The baseline lives on `user_preferences` as the optional
`lastRecalcSleepScoreWeightProfile` / `lastRecalcGoalSleepHours` / `lastRecalcHypersomniaOnsetPercent`
fields (proto fields 86–88, folded in from the deleted `SleepScoreRecalcBaselineStore`). They are written
by the resync worker via `SettingsRepository.updateSleepScoreRecalcBaseline(...)` on successful completion
(absence = "never recalced"), ensuring standard backup/restore carries the baseline. `SleepSettingsViewModel`
exposes `hasPendingSleepScoreRecalc` from this comparison against those stored fields (falling back to factory
defaults when unset).

### 3.5 Feature Clock Ownership & Architecture Verification (WP-20 / DI-101)

Feature paths and ViewModels maintain strict ownership of time queries by accepting an injected `java.time.Clock` instead of reaching out to system time:
- **`DashboardViewModel` & Presentation:** Accepts injected `Clock`. Groups dependencies into `DashboardRepositories` and `DashboardUseCases`. Delegates card management actions to `DashboardCardActions` / `DashboardCardActionHandler`. Presentation calculations like `nowMinutesOfDayFor(selectedDate, clock)` are isolated into pure `DashboardClockPresentation.kt`. Its intermediate flow `createDashboardBasicInputsFlow` consumes `Clock` and resolves "today" in the user's configured scoring zone (`LocalDate.now(clock.withZone(scoringZoneId))`), ensuring cross-timezone calendar changes do not bleed device time into scoring logic.
- **`CardioFitnessDetailViewModel`:** Accepts injected `Clock` and resolves the current day exclusively via `LocalDate.now(clock.withZone(ZoneId.of(prefs.scoringZoneId)))`.
- **`WorkoutsViewModel` & Data Loading:** Accepts injected `Clock` and resolves query boundaries and daily summaries via `LocalDate.now(clock.withZone(zoneId))`. Heavy data-loading routines (`loadRecentWorkouts`, `loadWorkoutOnlyGains`, `loadWeeklyTraining`, `loadResidualFatigueCurve`) are extracted into `WorkoutsDataLoader`, which owns `clock.millis()` for clipping residual fatigue curves to current time. Management of layout items is delegated to `WorkoutsLayoutActions` / `WorkoutsLayoutActionHandler`.
- **`PhysiologySettingsViewModel`:** Birthday changes use its required injected clock in `prefs.scoringZone()` before persistence. The centralized `SettingsValidators.birthdayDateRule(clock)` factory requires a clock; there is no ambient birthday-rule singleton.
- **Architecture Verification:** Enforced via `BackendClockArchitectureTest` and lexical scanner `ClockCallScanner`. The test scans all production code across `core/*/src/main/kotlin`, background workers (`app/.../workers`), every file under `app/.../data/preferences`, `DatabaseReadyStartupInitializer`, the backup/restore classes (`LocalBackupManager`, `LocalRestoreManager`, `BackupRotationService`, `RestoreRecommendationCoverageChecker`), `DatabaseKeyRotator`, the crash-report helpers (`CrashReportHandler`, `CrashReportFileExport`, `CrashReportShareIntent`), and designated feature ViewModels/intermediates (including `OnboardingViewModel`, `VitalsViewModel`, `HeartRateUiModels`, `WorkoutsStateFactory`) to guarantee zero un-injected calls to `System.currentTimeMillis()`, `LocalDate.now()`, `LocalDateTime.now()`, `LocalTime.now()`, `Instant.now()`, `ZonedDateTime.now()`, or `OffsetDateTime.now()`. The scanner also rejects `Clock.system*()` construction, including imported aliases and unlisted constructor/field defaults. The scan also covers `BirthdayDatePickerField.kt` and `OnboardingScreen.kt`, which receive their limits as data from `SettingsValidators.birthdayBounds(clock)` (`BirthdayBounds`: shared `MIN_BIRTH_YEAR`, `maxDate`, year range and picker-selectable checks) and never read wall time. The only named exception is the `DateSwitcher.today` default. Injected-`Clock` constructor parameters have no default: Hilt always supplies the bound clock and hand-constructed instances (tests) pass a fixed one. Each exception has a path, named owner, exact single-occurrence snippet, reason, and an existence assertion; no package/file exemption is permitted.

---

## 4. Component & File Registry

| Source File Path                                                           | Layer / Responsibility                              | Associated Metric / Formula                                                              |
| :------------------------------------------------------------------------- | :-------------------------------------------------- | :--------------------------------------------------------------------------------------- |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/HealthConnectPermissionChecker.kt`                      | UI / Feature — narrow permission probe contract     | `has*Permission()` probes for feature gates/cards                                        |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/HealthConnectRepository.kt`                             | Ingestion — HC contract, permissions                | —                                                                                        |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/HealthConnectRecords.kt`                                      | Ingestion — Android-free HC DTO boundary            | app-owned sleep / HR / HRV / exercise / steps / optional metric records                  |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectRepositoryImpl.kt` | Ingestion — HC repository facade | delegates to the readers/gateway below |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectAvailability.kt` | Ingestion — HC availability probes | `isAvailable`, `isHistoryReadAvailable` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectPermissionGateway.kt` | Ingestion — HC permissions | `checkPermissions`, `hasReadPermission` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectPagedReader.kt` | Ingestion — paginated HC reads | `readAll<T>()`, `readStreaming<T>()` (pageToken) |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectReadGuard.kt` | Ingestion — guarded read wrapper | `guardedRead` (Unsupported/Denied mapping) |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectVitalsReader.kt` | Ingestion — sleep, HR, HRV reads | `readSleepSessions`, `read*SamplesPaged` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectBodyMetricsReader.kt` | Ingestion — body metrics & VO2 Max reads | `readWeightRecords`, `readVo2MaxRecords` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectExerciseReader.kt` | Ingestion — exercise session reads | `readExerciseSessions`, `readExerciseSession` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectDeviceDiscovery.kt` | Ingestion — source device discovery | `discoverDevices` |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/StepRecordReader.kt`                                   | Ingestion — step queries & aggregation              | raw step reads, `readSteps`, `readDailyStepTotals` (HC-003)                               |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/IntervalTotalsReader.kt`                               | Ingestion — distance & elevation interval totals    | `readDistanceTotals`/`readElevationTotals` + `resolveTotal` (single-session); `readDistanceTotalsPaged`/`readElevationTotalsPaged` + `foldPageIntoSessionTotals` (bulk window, WP-15) |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthSyncUseCase.kt`                                         | Ingestion — sync facade (uses `HealthMutationCoordinator.withMutation`)          | delegates `sync` → `DailySyncUseCase`, `resyncRange` → `ResyncRangeUseCase`; no local lock              |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailySyncUseCase.kt`                                          | Ingestion — daily-sync orchestrator                 | recent-window ingest → reconcile → walk-forward recompute                               |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailyChangeDrain.kt` | Ingestion — daily-sync change drain | applies pending changes; journals dates and commits tokens between continuations |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailySyncWindow.kt` | Ingestion — daily-sync day range | `plan`: ingest bounds, inline floor, historical-resync decision |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailyIngestPhase.kt` | Ingestion — daily-sync ingest phase | today's segment, then the overnight back-day |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DailyRecomputePhase.kt` | Ingestion — daily-sync recompute phase | step fetch, walk-forward contexts, per-day recompute (no math) |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/ResyncRangeUseCase.kt`                                        | Ingestion — historical-resync orchestrator          | 4-phase resumable resync (ingest/prune/reconcile/recompute)                             |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthIngestionCoordinator.kt`                               | Ingestion — read→map→filter→upsert funnel           | `ingestWindow` (shared by both flows) + entity→input mappers                            |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/StepCountFetcher.kt`                                          | Ingestion — per-device step reads                   | `fetchWindow` (recent) / `fetchRange` (historical)                                       |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/RetryWithBackoff.kt`                                          | Ingestion — transient-fault retry                   | bounded exponential backoff on `HealthConnectRetryPolicy`-transient errors; never swallows `CancellationException` |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recompute/DailyRecomputeSupport.kt`                                     | Ingestion — per-day recompute helpers               | `recomputeDay` → `ScoringRepository` (no math) + `refreshAutoMaxHr`                     |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HealthChangeSynchronizer.kt`                                  | Ingestion — sync changes port                       | Applies pending changes; captures/commits token maps                                    |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthChangeSynchronizerImpl.kt`                       | Ingestion — sync changes implementation             | Applies changes and returns uncommitted candidate tokens                                |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/ReadOutcome.kt`                                       | Ingestion — read outcome wrapper                    | Models Available, Denied, and Unsupported Health Connect reads                          |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/HealthChangeTokenStore.kt`                                    | Ingestion — token store port                        | Atomic per-type token-map persistence                                                   |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/HealthChangeTokenStoreImpl.kt`                           | Ingestion — token store implementation              | Proto DataStore implementation of change token storage                                  |
| `app/src/main/proto/health_change_tokens.proto`                                         | Ingestion — change token schema                     | Proto schema for change tokens                                                          |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/ResyncCheckpointStore.kt`                                     | Ingestion — checkpoint store port                   | Port for resumable historical resync checkpoints                                       |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/ResyncCheckpointStoreImpl.kt`                            | Ingestion — checkpoint store implementation         | Proto DataStore implementation of resync checkpoint storage                            |
| `app/src/main/proto/resync_checkpoint.proto`                                            | Ingestion — checkpoint schema                       | Resync phase/date; proto field 12 run_identity for protocol v4 immutable run snapshots  |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/HistoricalRunIdentity.kt`                      | Ingestion — immutable run model                     | Protocol v4 immutable run identity binding mode, dates, instant, scoring zone, retention, and snapshot IDs          |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/ScoringRunSnapshot.kt`                        | Ingestion — scoring preferences snapshot            | Canonical serialization parts 1-9 of preferences and source selection for run identity (omitting redundant resolved max HR)  |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/ScoringRunContext.kt`                        | Ingestion — immutable scoring context               | One instant, scoring zone, today, and retention boundary reused for a complete run         |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRunResolver.kt`       | Ingestion — run identity resolution                 | Resolves resume vs restart across runs, handling DST and midnight transitions          |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalIngestPhase.kt`       | Ingestion — chunked ingestion phase                 | Chunked HC window read, adaptive shrink, and deletion reconciliation                    |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalPrunePhase.kt`        | Ingestion — selected-source prune phase             | Deletes already-ingested records whose device no longer matches the current selection   |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/BulkWindowIngestPhase.kt`       | Ingestion — bulk-read phase                         | 8 concurrent bulk reads → map/filter → one persist transaction                          |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/DenseWindowStreamPhase.kt`      | Ingestion — dense streaming phase                   | HR/HRV/steps paged streaming with resume tokens                                         |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/WindowScanReconciler.kt`        | Ingestion — scan staging + reconcile                | stage scanned ids → per-type deletion reconciliation                                    |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRecomputePhase.kt`    | Ingestion — walk-forward recompute phase            | 1-day unit Room transactional walk-forward recompute with 30-day checkpoint commits      |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/ForegroundSyncController.kt`                                  | Ingestion — foreground trigger + progress           | daily sync (1 day); recalc progress publish                                              |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/FullHistoricalResyncUseCase.kt`                               | Ingestion — resync orchestration                    | retention-bounded range                                                                  |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/RetentionBounds.kt`                                           | Ingestion — retention math                          | `today − retentionDays` / `ABSOLUTE_MAX_DAYS`                                            |
| `app/src/main/kotlin/app/readylytics/health/workers/HealthResyncWorker.kt`                                            | Ingestion — durable background resync               | `WorkInfo` progress, foreground notification; input parsing and result mapping only |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/domain/sync/HistoricalRecomputeOrchestrator.kt` | Ingestion — background recompute decisions | drains dirty tickets, scoring-version and baseline state; repair-only mode (WP-17/HC-102) prunes stranded excluded workouts, zero HC reads |
| `app/src/main/kotlin/app/readylytics/health/workers/PeriodicHealthSyncWorker.kt`                                      | Ingestion — periodic background sync (2-day window) | silent transient notification                                                            |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/workers/WorkerScheduler.kt`                                               | Ingestion — work scheduling                         | full resync (`fullResyncPolicy`), recompute successor (APPEND_OR_REPLACE), periodic sync (UPDATE)       |
| `app/src/main/kotlin/app/readylytics/health/workers/DataCleanupWorker.kt`                                             | Ingestion — retention enforcement                   | retention cutoff (shared)                                                                |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/RetentionCleanup.kt`                                           | Ingestion — retention cleanup                       | 13 sensitive tables: HR/HRV batched (10k rows/tx, DB-002), other 11 in one transaction    |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/RoomTransactionRunner.kt`                                      | Ingestion — atomic transaction                      | per-window upsert                                                                        |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/link/SessionLinker.kt`                                        | Ingestion — session linkage                         | pure `resolve()`: sleep > workout > resting precedence                                   |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/link/SessionLinkReconciler.kt`                                | Ingestion — post-resync reconcile                   | re-tags HR/HRV by session, recomputes workout TRIMP/zones                                |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/HealthConnectRecordConverters.kt`                      | Ingestion — unified `toDomain()` converters (ARCH-002) | native HC record → domain DTO, all record types                                       |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/SleepDataMapper.kt`                                    | Ingestion — mapper                                  | sleep session + stages                                                                   |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/SleepStageAccumulator.kt`                              | Ingestion — mapper helper                           | aggregates stage duration in ms before unbiased rounding `(ms + 30_000L) / 60_000L`    |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/HeartRateMapper.kt`                                    | Ingestion — mapper                                  | HR samples → SLEEP/EXERCISE/RESTING                                                      |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/HrvMapper.kt`                                          | Ingestion — mapper                                  | RMSSD samples                                                                            |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/WorkoutMapper.kt`                                      | Ingestion — mapper                                  | elapsed duration only; zone minutes/TRIMP populated later by `ZoneThresholds.computeMetrics` |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/StepAttribution.kt`                                              | Ingestion — shared attribution rule                 | `resolve()`: one rule for daily sync and resync (R2-HC-004)                              |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/mappers/StepsMapper.kt`                                        | Ingestion — mapper                                  | raw selected-device steps / aggregate all-device steps                                   |
| `data/mapper/{Weight,BodyFat,BloodPressure,OxygenSaturation}DataMapper.kt` | Ingestion — mappers                                 | weight / body fat / BP / SpO2                                                            |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/BodyCompositionAssessment.kt` | Domain — canonical BMI/body-fat status seam         | assesses categories/statuses and owns the category-band/visual reference metadata consumed by cards, history labels, and trend-chart coloring |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/BmiService.kt`               | Domain — facade (delegates)                         | `classify()` → `BodyCompositionAssessment.assessBmi(bmi).status`                        |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/VitalStatusClassifiers.kt`      | Domain — canonical steps/heart-rate status seams     | `StepsStatusClassifier` and `HeartRateStatusClassifier` classify display statuses         |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/HealthMetricsService.kt`     | Domain — canonical BP status seam and facade         | delegates BMI/body-fat assessments; owns blood-pressure assessment and component chart-band metadata derived from the same thresholds |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/calculation/HealthMetricsCalculator.kt` | Domain — facade (delegates)                     | `assessBmi()`/`assessBodyFatPercent()` → `BodyCompositionAssessment`; `assessBloodPressure()` → `HealthMetricsService` |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/HealthDatabase.kt`                                             | Storage — Room DB (v24)                             | 26 entities; pre-bridge Room migration chain ends at v6; external migration owns v7; Room owns v7→v24 |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/migration/DatabaseReadinessGate.kt`                                            | Storage — pre-Room readiness guard                  | Checking initially; plaintext requires encryption without key access; missing or encrypted v7..`DATABASE_VERSION` ready; encrypted v5/v6 require external migration |
| `app/src/main/kotlin/app/readylytics/health/data/migration/DatabasePreparationRunner.kt` | Storage — IO preparation before Room | plaintext version/space preflight and encryption; lazy v5/v6 migration; re-inspect Ready |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/security/PlaintextDatabaseExporter.kt` | Storage — native plaintext export | preserve user_version and committed WAL; discard stale target; close/validate then cancellable atomic replacement |
| `app/src/main/kotlin/app/readylytics/health/data/migration/V7DatabaseMigrator.kt`                                               | Storage — resumable external v7 migration           | preflight; 10k keyset copy/checkpoint; per-index transactions; validated atomic cutover  |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/migration/DatabaseMigrationModels.kt`                                 | Domain — migration contracts                        | readiness inspector/state; phase/progress/result models                                  |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/security/SqlCipherKeyManager.kt`                                               | Storage — scoped encrypted DB access                | opens raw SQLCipher DB only inside a callback and zeroes plaintext key bytes              |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/security/DeferredSqlCipherOpenHelper.kt`                                      | Storage — deferred open helper decorator            | defers native loading and delegate construction until first DB access                      |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/entity/DailySummaryEntity.kt`             | Storage — computed-day snapshot                     | scores + frozen baselines + `workoutRecommendationJson` (opaque, §2.11.5)                |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/mapper/WorkoutRecommendationCodec.kt`                        | Storage — recommendation snapshot codec             | `encode`/`decode` `WorkoutRecommendationSnapshot` ↔ TEXT; rejects unknown version/invariants as null (§2.11.5) |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/migration/Migration18To19.kt`                          | Storage — schema v18→v19 migration                  | additive nullable `daily_summaries.workoutRecommendationJson` column                     |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/migration/Migration19To20.kt`                          | Storage — schema v19→v20 migration                  | additive source provenance columns, `dirty_ranges`, `health_mutation_state`             |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/migration/Migration20To21.kt`                          | Storage — schema v20→v21 migration                  | additive nullable workout model TRIMP revision and quality metadata columns             |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/SourceMetadataBackfill.kt`                             | Storage — tested resumable backfill (no production caller) | keyset-paginated `health_source_records` bounds from child samples            |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/entity/InsightDismissalEntity.kt`         | Storage — insight dismissal                         | dateMidnightMs + type                                                                    |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/entity/AuditEventEntity.kt`                       | Storage — local audit events                        | metadata-only backup/restore/key-lifecycle events                                        |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/entity/WorkoutRoutePointEntity.kt`        | Storage — workout route points                      | normalized coordinates per workout; cascade-deleted with workout                          |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/entity/*.kt` (sleep, HR, HRV, workout, weight, …) | Storage — raw metric entities                  | upsert by stable HC id                                                                   |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/RouteSimplifier.kt`                                 | Domain — route simplification                       | Douglas-Peucker point reduction for on-device Canvas rendering                           |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/RouteDistanceCalculator.kt`                         | Domain — route metrics calculation                  | haversine path distance and cumulative elevation calculations                            |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/SyncWorkoutRouteUseCase.kt`                         | Domain — on-demand workout route sync               | single-workout route retrieval from Health Connect and Room atomic persistence           |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/PreparedWorkout.kt`                                 | Domain — delta-sync EXERCISE read outcomes (H5/WP-09) | `PreparedWorkout(workout, route, distanceMeters, elevationMeters)`; `mergeEnrichment` (Available replaces, Denied/Unsupported preserves) |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/WorkoutReadPreparer.kt`      | Domain — pre-transaction EXERCISE SDK reads (H5/WP-09) | resolves route consent + distance/elevation interval totals into a `PreparedWorkout` before any Room writer transaction opens |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/IngestionTokenType.kt`                             | Domain — ingestion token registry (H4/WP-08)         | 13 types: 11 display types + `DISTANCE` + `ELEVATION_GAINED`, decoupling sync tokens from display types |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/IntervalChange.kt`                                 | Domain — interval change & half-open overlap (H4)   | `IntervalChange(sourceId, kind, oldStartMs, oldEndExclusiveMs, newStartMs, newEndExclusiveMs, originPackage)`; `overlaps()` |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sync/IntervalSourceRecord.kt`                           | Domain — interval source record model (H4)          | Tracks distance/elevation interval bounds & origin in `health_source_records`                            |
| `core/healthconnect/src/main/kotlin/app/readylytics/health/core/healthconnect/data/healthconnect/WorkoutEnrichmentRefresher.kt`| Ingestion — interval enrichment refresher (H4/WP-08)  | Queries overlapping workouts, reads distance/elevation by origin outside transactions, atomically applies H5 enrichment |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/dao/InsightDismissalDao.kt`               | Storage — insight dismissal DAO                     | observe / dismiss / restore                                                              |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/local/dao/AuditEventDao.kt`              | Storage — local audit DAO                           | append / observe recent metadata events                                                  |
| `core/database-schema/src/main/kotlin/app/readylytics/health/core/databaseschema/data/local/dao/*.kt`                                 | Storage — DAOs                                      | `@Upsert`, `clearFrozenBaselines`, `deleteBeforeTimestamp`                               |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/model/InsightType.kt`                                              | Domain — insight model                              | enum class and RecoveryFlag mapper                                                       |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dashboard/InsightDeriver.kt`                                       | Domain — insight logic                              | derives active set + ordered visible queue/current insight                               |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/ScoringRepository.kt`                                   | Processing — coordinator contract                   | `computeDailySummary(day)`                                                               |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/scoring/RecomputeToday.kt`                                           | Scoring — single-day settings recompute port        | `execute(day: LocalDate): Result<Unit>`                                                  |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recompute/RecomputeTodayUseCase.kt`                              | Scoring — settings recompute implementation         | executes under `HealthMutationCoordinator.withMutation`; defers via worker during maintenance |
| `core/database/src/main/kotlin/app/readylytics/health/core/database/data/repository/ScoringDayDataLoader.kt`                               | Processing — scoring data loader                    | encapsulates 10 DAOs, loads/persists scoring entities                                   |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ReadinessSummaryCoordinator.kt`                         | Processing — readiness summary coordinator          | coordinates sleep aggregation & calibrated/uncalibrated summary assembly               |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/LoadSeriesResolver.kt` | Processing — load series input resolution | TRIMP history + tracking start → `BuildLoadSeriesUseCase`; shared by the readiness pass (live and wake-time load, §2.5.2) and the morning recommendation (§2.11.2) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ScoringRepositoryImpl.kt`                                 | Processing — scoring orchestrator                   | serializes day scoring, persist-then-commit; delegates to `DayAssembler`/`WalkForwardContextLoader` |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/DayAssembler.kt`                                          | Processing — scoring day assembler                  | TRIMP/RAS → final summary (via `FinalSummaryAssembler`) → morning recommendation         |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/WakeRestingHrCalculator.kt` | Processing — resting HR | **RHR around waking** (median, default 30 min before to 10 min after) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/SleepingHrCalculator.kt` | Processing — sleeping HR | **Sleeping HR percentile** (default 5th) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RestingHrBaselineComputer.kt` | Processing — baselines | nightly populations behind the RHR and sleeping HR baselines (30-day window) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/scoring/TrimpModel.kt`                                             | Processing — TRIMP model enum                       | BANISTER / I_TRIMP / CHENG                                                               |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RasCalculator.kt`                                          | Processing — TRIMP/RAS                              | **TRIMP (default BANISTER)**; RAS = TRIMP × scaling (cap 75)                             |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeWorkoutTrimpUseCase.kt`                             | Processing — per-workout TRIMP                      | model from `prefs.trimpModel`                                                            |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeDailyTrimpUseCase.kt`                               | Processing — daily workout TRIMP aggregation        | aggregates workout TRIMP & model TRIMP updates                                           |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/GetWorkoutDisplayMetricsUseCase.kt`                        | Processing — per-workout display metrics            | orchestrates 42-day history fetching and delegates to `ComputeWorkoutLoadMetricsUseCase` |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ResolveDailyBaselinesUseCase.kt`                           | Processing — baseline resolution                    | resolves pre- and post-computation baselines & frozen snapshots                          |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/AssembleDailySummaryUseCase.kt`                           | Processing — summary assembly                       | assembles uncalibrated & calibrated DailySummary snapshots                               |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BaselineComputer.kt`                                       | Processing — baselines                              | hrMax / RHR / sleeping HR / HRV mu·sigma / RAS factor; freeze + calibration                            |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/SleepScoringStrategy.kt`                        | Processing — sleep score                            | Duration 40% / Architecture 20% / Restoration 25% / Fragmentation 15% (default Balanced profile) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/LoadScoringStrategy.kt`                         | Processing — load/readiness                         | Strain Ratio (ATL/CTL); readiness composite; hrvSigma prior fallback (<2 samples) and blend (7..56 samples, `HRV_SIGMA_BLEND_MAX_N` = 56); computeRhrZScore with `RHR_MIN_SIGMA_BPM = 1.5f` floor |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/components/RecoveryFlagEvaluator.kt`                      | Processing — recovery flags                         | Evaluates recovery flags (illness onset, strong recovery, workout impact, rest day, missing data) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/strategies/RasScoringStrategy.kt`                          | Processing — training load                          | CTL (42-day) / ATL (7-day) EMA                                                           |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeSleepMetricsUseCase.kt`                             | Processing — sleep metrics assembly                 | sleep + restoration                                                                      |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/SleepBaselineWindowResolver.kt` | Processing — baseline window resolution | frozen snapshot vs live RHR/HRV baseline windows |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/NocturnalSleepScorer.kt` | Processing — nocturnal sleep/readiness scoring | sleep + readiness for nights with a sleeping HR |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/BaselineZScoreComputer.kt`                                 | Processing — Z-score computation                    | HRV & sleeping HR Z-scores, sleeping HR delta BPM                                              |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/RestorationScoreAssembler.kt` | Processing — restoration assembly | restoration score (sRest) assembly and contributor subscores |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/StageIntegrity.kt`                                      | Processing — stage integrity                        | `StageIntegrity.hasNoStageBreakdown` (deep == rem == 0 with duration > 0) used by `validateNight` |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/IntervalCoverageAccumulator.kt`                  | Processing — coverage accumulator                   | accumulates HR timestamps capping gaps at 15 minutes (`900_000L`)                         |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/sleep/HrCoverageValidator.kt`                           | Processing — coverage validation                    | validates ≥70% nocturnal HR coverage using `IntervalCoverageAccumulator`                 |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeResidualFatigueUseCase.kt` | Processing — residual fatigue (pure) | `compute()` summation + `advanceAccumulator()` decay/add step (§2.8) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/ComputeTrainingReadinessUseCase.kt` | Processing — Training Readiness (pure) | converts Residual Fatigue to acute recovery, blends the source-matched Load Score, and delegates final scoring to the existing Readiness calculator (§2.8); ABOUT.md owns formula details |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recompute/TrainingReadinessProjectionRecomputeUseCase.kt` | Processing — parameter-only projection | one retained-summary read + one transactional batch write; no Health Connect/raw/TRIMP/fatigue work (§2.8) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/GenerateResidualFatigueCurveUseCase.kt` | Processing — residual fatigue curve (pure) | generates multi-day timeline samples at zoned 15m steps + workout impulses, truncated at `nowMs` (§2.8) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/scoring/ResidualFatigueConfig.kt` | Domain — fatigue parameters | always-on halfLifeHours / fatigueGain (§2.8) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/scoring/ResidualFatigueThresholds.kt` | Domain — shared fatigue classification (pure) | gain-scaled 30/70 `classify(value, gain)`; null/non-finite/negative value or invalid gain → NO_DATA; shared by the Dashboard card and `ComputeWorkoutRecommendationUseCase` (§2.8, §2.11) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/recommendation/WorkoutRecommendation.kt` | Domain — recommendation model | `WorkoutRecommendationState`/`WorkoutRecommendationReason`/`WorkoutRecommendationDecision` (§2.11) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recommendation/WorkoutRecommendationInput.kt` | Processing — recommendation input | fully-resolved parameter object, no reads/clock (§2.11) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recommendation/ComputeWorkoutRecommendationUseCase.kt` | Processing — workout recommendation (pure) | availability gate + ordered limiting reasons + strength check → Rest/Easy/Moderate/Harder decision (§2.11) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/recommendation/WorkoutRecommendationExample.kt` | Domain — recommendation example | one past workout offered as an example; carries the canonical `finalLoad` (§2.11.3) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/recommendation/WorkoutRecommendationSnapshot.kt` | Domain — recommendation snapshot | `ruleVersion` + wake anchor + decision + examples for one local day (§2.11.1) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recommendation/SelectWorkoutRecommendationExamples.kt` | Processing — example selection (pure) | allowed-load filter, end-time-desc sort with stable id tiebreak, dedup by exercise type, cap 3 (§2.11.3) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/recommendation/SelectMorningSleepSession.kt` | Processing — wake anchor (pure) | circular clock distance to the habitual wake time; ties by earliest end then stable id (§2.11.1) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/CircadianTimeMath.kt` | Processing — circular time math (pure) | circular median, signed offset, and circular deviation across 1440-minute day cycle, handling midnight and noon wrap-around |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/scoring/CircadianWakeBaseline.kt` | Processing — habitual bed/wake times (pure) | shared ≥180-min / ≥3-session baseline selection + circular median (`CircadianTimeMath`), used by the circadian score and the morning anchor (§2.11.1) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/recommendation/MorningRecommendationAssembler.kt` | Processing — morning snapshot | anchor selection → bounded recovery inputs → evaluator → example selection (§2.11.1) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/recommendation/MorningRecoveryLoader.kt` | Processing — bounded recovery inputs | re-runs `ComputeSleepMetricsUseCase` bounded at the wake time (`forceLiveBaselines`, wake-bounded sleeping HR baseline, `CalibrationGate` at wake); frozen-profile HRV bounds; `computeAt` fatigue (§2.11.2) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/CalibrationGate.kt` | Processing — calibration gate | frozen + `resolveCalibrationState`-validated (or no count/phase metadata to validate) ⇒ calibrated, else live valid-night count; optional `toMs` for the morning anchor (§2.4, §2.11.2) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/recommendation/WorkoutExampleLoader.kt` | Processing — example candidates | 30-day pre-wake window, pre-narrowed rows, one summary prefetch, fresh display metrics per load (§2.11.3) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/WalkForwardFatigueContext.kt` | Processing — walk-forward accumulator | prefetched impulse series + running accumulated fatigue (WP-27) |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/repository/WalkForwardVo2MaxContext.kt` | Processing — walk-forward VO2 Max lookup | prefetched wearable VO2 Max readings (`TreeMap<Long, Float>`), `floorEntry`-based per-day lookup (§2.6) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/ResidualFatigueComputer.kt` | Processing — fatigue snapshot | per-day snapshot at next-day midnight (`compute`); non-persisting decay through any instant (`computeAt`, aliased by `computeLive`); exact retained-history seed (§2.8, §2.11.2) |
| `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/usecase/GetCurrentResidualFatigueUseCase.kt` | Domain — today-only gate | live residual fatigue gate for today (`clock.withZone(scoringZoneId)`); `NotApplicable` for past/future days, `Unavailable` when gated (§2.8) |
| `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/usecase/LiveResidualFatigue.kt` | Domain — tri-state | separates "use the snapshot" from "unknown", so a gated today cannot render the understated snapshot (§2.8) |
| `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/DashboardFatigueTicker.kt` | UI — refresh cadence | minute-bucket flow driving live fatigue re-decay while the dashboard is subscribed (§2.8) |
| `core/scoring/src/main/kotlin/app/readylytics/health/core/scoring/domain/dailysummary/FinalSummaryAssembler.kt` | Processing — summary assembly | stamps `residualFatigue`, then computes/stores both source-specific Training Readiness projections with the applied S/w pair (§2.8) |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/ResidualFatigueCurveChart.kt`     | UI — Canvas chart                                   | 1D/3D/7D continuous residual fatigue decay curve with long-press scrubber and "now" dot |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/ResidualFatigueAxis.kt`           | UI — chart axis                                     | DST-aware x-axis tick positions and labels for the residual fatigue curve |
| `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/DashboardViewModel.kt` | UI — dashboard state                                | summary, cards, RAS, recalc progress                                                     |
| `ui/sync/SyncViewModel.kt`                                                 | UI — sync state                                     | `recalcProgress` forward                                                                 |
| `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/usecase/ObserveVitalsOverviewUseCase.kt` | Domain — vitals data streams | summary history, chart preferences, and the selected day's metrics + body temperature baseline |
| `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/overview/VitalsViewModel.kt`         | UI — vitals state                                   | HRV / RHR / SpO2 / body temperature trends + bands                                       |
| `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/overview/VitalsTrendSection.kt`      | UI — Vico chart                                     | body temperature trend chart + baseline reference line (display-only, see §1.5)          |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/BodyTemperatureBaselineCalculator.kt`    | Domain — display-only baseline (non-scoring)         | 14-day plain trailing average baseline                                                      |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/service/BodyTemperatureBaselineProvider.kt`      | Domain — display-only baseline (non-scoring)         | `observeBaseline(date)` stream; Room summary/scoring-zone emissions recalculate dashboard + Vitals baseline |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/usecase/ObserveSleepDayUseCase.kt` | Domain — sleep data streams | summary, session, stages, HR/HRV samples and trend days of one selected day |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepViewModel.kt`                      | UI — sleep state                                    | sleep score, stage timeline, sleep window/duration trend data, `sleepHrSamples`          |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/WorkoutsViewModel.kt`             | UI — workouts state                                 | TRIMP / strain / RAS                                                                     |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/WorkoutsStateFactory.kt`           | UI — workouts state assembly                        | Pure presentation state assembly, series padding, and RAS breakdown                      |
| `feature/settings/src/main/kotlin/app/readylytics/health/feature/settings/SettingsState.kt`             | UI — settings state                                 | `SyncSettingsState` resync progress                                                      |
| `ui/scaffold/MainScaffold.kt`                                                                              | UI — scaffold + banner                              | "Recalculating day X of Y"                                                               |
| `feature/dashboard/src/main/kotlin/app/readylytics/health/feature/dashboard/InsightCard.kt`                | UI — component                                      | dismissible M3 health insight card + slim rerun restore state                            |
| `core/ui/src/main/kotlin/app/readylytics/health/core/ui/components/metriccard/UniversalMetricRenderers.kt` | UI — visualization                                  | soft arc gauge metric card renderer + delta pill                                         |
| `ui/components/TrendCharts.kt`                                                                             | UI — Vico charts                                    | line trends (Bezier, gradient)                                                           |
| `feature/vitals/src/main/kotlin/app/readylytics/health/feature/vitals/heartrate/HrTimelineChart.kt`         | UI — Canvas chart                                   | intra-day HR + zones                                                                     |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepStagesChart.kt`                      | UI — Canvas chart                                   | sleep stage timeline                                                                     |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepHrChart.kt`                          | UI — Canvas chart                                   | sleep HR timeline                                                                        |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/RasWeeklyBar.kt`                 | UI — Canvas chart                                   | 7-day RAS breakdown                                                                      |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/TrainingMixSection.kt`            | UI — Canvas chart                                   | Weekly training mix donut chart & breakdown                                               |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/SleepTrendChart.kt`                      | UI — Vico chart                                     | stacked column & line dual-axis sleep window & duration chart                            |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/sleep/SleepLayoutRepository.kt`                      | UI — sleep layout contract                          | Interface for observing and updating sleep top cards, trend charts, and metric card configurations |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/SleepLayoutRepositoryImpl.kt`                     | UI — sleep layout store implementation              | Proto DataStore persistence, default auto-healing/appending, and proto/domain mapping for sleep tab layout |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/SleepLayoutConfigurationsSerializer.kt`         | UI — sleep layout serializer                        | Proto DataStore serializer for `SleepLayoutConfigurationsProto`                          |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/SleepLayoutMapper.kt`                             | UI — sleep layout mapper                            | Bidirectional conversion between proto DTOs and domain sleep layout configurations       |
| `app/src/main/proto/sleep_layout_configurations.proto`                                                          | UI — sleep layout schema                            | Proto schema for sleep tab layout configurations (top cards, trend charts, metric cards) |
| `feature/sleep/src/main/kotlin/app/readylytics/health/feature/sleep/overview/SleepFlowIntermediate.kt`        | UI — sleep tab reactive flow assembly               | Merges daily summary domain state with reactive `SleepLayoutRepository` layout configurations |
| `core/model/src/main/kotlin/app/readylytics/health/core/model/domain/workouts/WorkoutsLayoutRepository.kt`             | UI — workouts layout contract                       | Interface for observing and updating workout cards, diagram, and history configurations |
| `app/src/main/kotlin/app/readylytics/health/data/preferences/WorkoutsLayoutRepositoryImpl.kt`                | UI — workouts layout store implementation           | Proto DataStore persistence, default auto-healing/appending, and proto/domain mapping for workouts tab layout |
| `feature/workouts/src/main/kotlin/app/readylytics/health/feature/workouts/WorkoutsFlowIntermediate.kt`       | UI — workouts tab reactive flow assembly            | Merges workout/daily-summary domain state with reactive `WorkoutsLayoutRepository` layout configurations |

### 3.5 Dashboard Insight Card Derivation & Dismissal Flow

```
DailySummary.recoveryFlags (from Room)
   │
   ▼ (observe selected date)
createDashboardBasicInputsFlow
   │
   ▼ combines with
insightDismissalDao.observeForDate(date) (observing dismissed types)
   │
   ▼
DashboardBasicInputs (with dismissedInsightTypes)
   │
   ▼ passed to
DashboardViewModel.transformToUiState
   │
   ▼ calls
InsightDeriver.derive(recoveryFlags, dismissedInsightTypes)
   │
   ▼ produces
DerivedInsights(active, visibleQueue, current, dismissedCount)
    │
    ▼ mapped to
DashboardUiState (activeInsightTypes, visibleInsightQueue, currentInsight, dismissedInsightCount)
    │
    ▼ rendered by
DashboardCardFactory (single CardId.INSIGHTS slot with AnimatedContent)
```

**Dismissal & Restoration Actions:**

- **Dismiss:** User clicks close button on `InsightCard` → emits `DashboardEvent.DismissInsight` → launches coroutine → `InsightDismissalDao.dismiss(InsightDismissalEntity)` → persists dismissal to database, immediately triggering flow update; if more active insights remain, the single insight slot rotates to the next queued insight.
- **Restore:** When all active insights for the selected date are dismissed, the same `CardId.INSIGHTS` slot renders the slim rerun card. User taps it → emits `DashboardEvent.RestoreInsights` → launches coroutine → `InsightDismissalDao.restoreAllForDate(dateMs)` → deletes all dismissals for date, immediately restoring the first queued insight.

### 3.6 AI Recommendation prompt export (manual copy-to-external-AI-chat)

An offline-first dashboard card (`AiRecommendationCard`, `CardId.AI_RECOMMENDATION`) lets the user
copy a static setup prompt and a populated daily prompt to paste into an external AI chat app. There
is no in-app LLM/network call. The daily prompt is generated on demand from persisted data only —
no score is recomputed (see the scoring section for how the underlying columns are produced).

```
Room DAO
  │  DailySummaryDao.getByDate / getSince
  │  WorkoutDao.getWorkoutsInRange (bounded epoch range)
  ▼
GetDailyPromptDataUseCase (core/scoring/.../domain/airecommendation/)
  │  today's + yesterday's persisted DailySummary rows
  │  yesterday workouts via WorkoutRepository.getInRange([yesterdayMidnight, todayMidnight))
  │  pattern workouts via WorkoutRepository.getInRange([today−3mo, tomorrowMidnight))
  │  per-workout GetWorkoutDisplayMetricsUseCase (same path the Workouts screens use)
  │  active Training Load source via UserPreferencesReader.strainLoadSourceMode
  ▼
DailyPromptData (pure) → DailyPromptFormatter.format(...)  (pure, stable English, Sections A–H)
  ▼
DashboardViewModel.dailyPromptText (one-shot StateFlow<String?>)   [DashboardEvent.RequestDailyPromptCopy]
  ▼
DashboardRoute → LocalClipboardManager.setText + SnackbarHostState  (setup prompt is copied
  synchronously from the static `R.string.ai_init_prompt` resource)
```

Key behaviors:
- `WorkoutRepository.getInRange(fromMs, toMs)` is a thin delegation to
  `WorkoutDao.getWorkoutsInRange` (added for this feature; bounded, no schema change).
- `WorkoutRepository.getRoutePoints(workoutId)` delegates to
  `WorkoutRoutePointDao.getRoutePoints` and maps rows to domain `WorkoutRoutePoint` models in ascending
  `timestampMs` order for route map / distance displays.
- The prompt labels which Training Load source is active; `LoadSourceSelector` projects the
  active-source ATL/CTL/ratio/load/readiness columns. RAS totals are informational only.
- `GetDailyPromptDataUseCase` parses the persisted everyday coverage confidence once and only
  when Everyday heart-rate load is the selected source, then passes the typed value to
  `resolveAdvisorConfidence`. Base confidence derives from the calibration `Phase` × whether today
  is missing HRV or sleep-stage signals: Low during Calibration/Early Baseline, Medium (or Low if
  signals are missing) once Maturing, and High (or Medium if signals are missing) once Mature.
  `LOW` coverage caps an otherwise high advisor confidence at medium; `NONE` coverage lowers it one
  level with a low floor. Absent, medium, and high coverage leave the calibration/recovery-signal
  confidence unchanged. Workout-only prompts pass no everyday coverage confidence.
- `ComputeWorkoutPatternSummaryUseCase` (Section G) groups the three-month window by exercise type
  (frequency, avg TRIMP, avg duration, preferred weekdays) and computes rest-day average, rest-day
  gap, and current training streak. Workout day boundaries resolve in the user's configured
  scoring zone (`preferences.scoringZone()`), matching every other date-boundary computation.
- Exercise types reach the formatter as the raw Health Connect numeric id Room stores (`"2"`), so
  Sections D and G render them through `ExerciseTypeMapper.fromRaw(...).canonicalName` ("Badminton").
  The same `ExerciseType` table backs `WorkoutLayoutTypeMapper` and the localized per-type labels in
  `feature/workouts`; it is the only exercise-type id table in the codebase.
- The formatter is pure Kotlin; unavailable values render as "insufficient data", never fabricated.
  UI copy on the card itself is localized via `feature/dashboard` resources; the prompt text itself
  is stable English to stay machine-parseable and comparable with the template docs.
- Default card presence: `AI_RECOMMENDATION` is in `SettingsDefaults.DEFAULT_DASHBOARD_CARDS`;
  `CardConfigurationRepositoryImpl` appends missing defaults once, visibly, after the highest stored
  position for existing installs.

### 3.7 Sleep Tab Layout Customization & Proto DataStore Persistence Pipeline

The Sleep tab supports customizable layout ordering, visibility toggling, and display mode selection across three distinct card/chart groups: **Top Cards** (score gauge, sleep duration, efficiency, consistency), **Trend Charts** (sleep duration/window, HR/HRV trends, stage timelines), and **Metric Cards** (RHR, HRV, SpO2, body temperature, circadian metrics).

```
SleepManagementBottomSheet / SleepOverviewScreen (UI interaction)
  │
  ▼ emits layout updates (reorder, toggle visibility, change display mode, reset defaults)
SleepViewModel
  │
  ▼ exposes `layout`, a SleepLayoutDelegate (wrapping three generic LayoutManagementDelegate instances: top cards / charts / metric cards)
SleepFlowIntermediate (combines repository flows with daily summary state)
  │
  ▼ updates layout state via
SleepLayoutRepository (core/model/.../domain/sleep/SleepLayoutRepository.kt)
  │
  ▼ implemented by
SleepLayoutRepositoryImpl (app/.../data/preferences/SleepLayoutRepositoryImpl.kt)
  │
  ▼ mapped by SleepLayoutMapper (toTopCardProto / toChartProto / toMetricCardProto)
DataStore<SleepLayoutConfigurationsProto> ("sleep_layout_configurations.pb")
  │  Proto schema: app/src/main/proto/sleep_layout_configurations.proto
  │  Serializer: SleepLayoutConfigurationsSerializer
  ▼
Local backup/restore pipeline (LocalBackupManager & LocalRestoreManager)
```

Key behaviors:
- **Proto Schema:** `sleep_layout_configurations.proto` defines `SleepTopCardConfigurationProto`, `SleepChartConfigurationProto`, `SleepMetricCardConfigurationProto`, and `SleepLayoutConfigurationsProto`.
- **Domain Seam:** Pure domain models (`SleepTopCardConfiguration`, `SleepChartConfiguration`, `SleepMetricCardConfiguration`) and ID enums (`SleepTopCardId`, `SleepChartId`, `SleepMetricCardId`) live in `core/model` (zero Android dependencies).
- **Auto-Healing Defaults:** On initialization or repository flow observation, `SleepLayoutRepositoryImpl` checks stored configurations against `SettingsDefaults.DEFAULT_SLEEP_TOP_CARDS`, `DEFAULT_SLEEP_CHARTS`, and `DEFAULT_SLEEP_METRIC_CARDS`. Any missing default items are automatically appended after the highest stored position. This ensures forward-compatibility when new cards or charts are introduced in app updates without overwriting existing user reordering or visibility choices.
- **Backup & Restore Integration:** `LocalBackupManager` streams active sleep layout configurations (`sleepTopCards`, `sleepCharts`, `sleepMetricCards`) into `UserPreferencesBackup` within encrypted ZIP backups. `LocalRestoreManager` restores these stored configurations back to `SleepLayoutRepository` (Proto DataStore) during the post-database preference restoration stage.

---

### 3.8 Workouts Tab Layout Customization & Proto DataStore Persistence Pipeline

The Workouts tab supports customizable layout ordering, visibility toggling, and display mode selection across three groups: **Cards** (Strain Ratio, Readiness, RAS Daily, Residual Fatigue — reusing the shared `CardId`/`CardConfiguration` model from `core/model/.../domain/dashboard`), **Diagrams** (the ACWR/TRIMP training-load chart, residual fatigue curve (1D/3D/7D), weekly training comparisons, activity volume, training mix), and **History** (recent workout list, status legend).

```
WorkoutsManagementBottomSheet / WorkoutsScreen (UI interaction)
  │
  ▼ emits layout updates (reorder, toggle visibility, change display mode, reset defaults)
WorkoutsViewModel
  │
  ▼ delegates to CardManagementDelegate / LayoutManagementDelegate (charts & history)
WorkoutsFlowIntermediate (combines repository flows with daily-summary/workout state)
  │
  ▼ updates layout state via
WorkoutsLayoutRepository (core/model/.../domain/workouts/WorkoutsLayoutRepository.kt)
  │
  ▼ implemented by
WorkoutsLayoutRepositoryImpl (app/.../data/preferences/WorkoutsLayoutRepositoryImpl.kt)
  │
  ▼ mapped by WorkoutsLayoutMapper (toCardProto / toChartProto / toHistoryProto)
DataStore<WorkoutsLayoutConfigurationsProto> ("workouts_layout_configurations.pb")
  │  Proto schema: app/src/main/proto/workouts_layout_configurations.proto
  │  Serializer: WorkoutsLayoutConfigurationsSerializer
  ▼
Local backup/restore pipeline (LocalBackupManager & LocalRestoreManager)
```

Key behaviors:
- **Proto Schema:** `workouts_layout_configurations.proto` defines `WorkoutCardConfigurationProto`, `WorkoutChartConfigurationProto`, `WorkoutHistoryConfigurationProto`, and `WorkoutsLayoutConfigurationsProto`.
- **Domain Seam:** Cards reuse the existing `CardId`/`CardConfiguration` (already shared with Dashboard/Sleep/Vitals). `WorkoutChartConfiguration`/`WorkoutChartId` and `WorkoutHistoryConfiguration`/`WorkoutHistoryId` are new pure domain models in `core/model` (zero Android dependencies).
- **Auto-Healing Defaults:** On initialization or repository flow observation, `WorkoutsLayoutRepositoryImpl` checks stored configurations against `SettingsDefaults.DEFAULT_WORKOUT_CARDS`, `DEFAULT_WORKOUT_CHARTS`, and `DEFAULT_WORKOUT_HISTORY`. Any missing default items are automatically appended after the highest stored position.
- **RAS Daily is fixed to the weekly view:** on the Workouts tab `CardId.RAS_DAILY` always renders the weekly-breakdown card (`RasWeeklyCard`). `DashboardCardCatalog.workoutsSpec` pins it to VALUE-only, so the manage sheet offers no mode toggle, `workoutsRequestedMode` resolves any persisted GAUGE/BAR back to VALUE, and the Settings global display-mode apply (`applyGlobalDisplayMode(..., DashboardCardCatalog::workoutsSpec)`) skips it. The Dashboard RAS card still supports GAUGE/BAR/VALUE via `DashboardCardCatalog.spec`.
- **Residual Fatigue (optional):** `CardId.RESIDUAL_FATIGUE` in Cards and `WorkoutChartId.RESIDUAL_FATIGUE_CURVE` in Diagrams are registered as default-hidden items (`visible = false`). Users can enable them via the Workouts layout management bottom sheet.
- **Backup & Restore Integration:** `LocalBackupManager` streams active workout layout configurations (`workoutCards`, `workoutCharts`, `workoutHistory`) into `UserPreferencesBackup` within encrypted ZIP backups. `LocalRestoreManager` restores these back to `WorkoutsLayoutRepository` (Proto DataStore) during the post-database preference restoration stage.


---

### 3.9 Release Diagnostics Sanitization & Safe-Field Policy (SEC-001, WP-02)

Release diagnostics (logcat mirroring, encrypted file logs, and crash reports) must never leak private health payloads, record source IDs, GPS coordinates, or raw exception messages. All diagnostic emission in release builds is sanitized through a centralized pipeline before reaching any sink or persistent storage.

```
Diagnostic Event (Exception / Log statement)
  │
  ▼
SafeDiagnosticFormatter.safeDiagnostic(DiagnosticReason, Throwable?, DiagnosticFields?, component?)
  │  Emits only:
  │  • Structured reason (DiagnosticReason enum)
  │  • Optional component=<log tag>, only when the tag is a letters-only PascalCase name
  │  • Optional DiagnosticFields on the reason line: enum names (HealthDataType, ResyncPhase,
  │    CountBucket, SyncStep, SyncStatus, HealthConnectErrorCode), a relative dayOffset, a
  │    duration and a retry number — no free-form text (SEC-101)
  │  • Exception class names (e.g., java.lang.IllegalStateException)
  │  • Bounded stack traces (max 16 causes, 32 frames per cause, 8 suppressed)
  │  • Cyclic exception cycle detection via IdentityHashMap
  │  • NEVER interpolates raw exception messages, device IDs, GPS coordinates, or payload data
  ├──► SecureFileLogSink (logs_v2/prod_logs.txt)
  │      • Buffers safe text lines into encrypted active slot, each entry prefixed with its UTC time
  │      • Writes "SESSION app=<version> (<code>)" before the first entry of each process
  │      • Mirrors to logcat via Log.println(priority, "Readylytics", safeText) without throwable overload
  │      • Drops DEBUG logs in release builds (INFO+ only)
  │      • Retires legacy un-sanitized "logs" slot on startup via CachePrune
  │
  └──► CrashReportStoreImpl (crash_reports_v2/)
         • Formats unhandled crashes via CrashReportFormatter using safeDiagnostic(OPERATION_FAILED, throwable)
         • Persists plain-text diagnostic files in crash_reports_v2/
         • Retires legacy un-sanitized "crash_reports" slot on startup via CachePrune
         • Exported only when explicitly shared by user (email or GitHub issue)
```

Key components:
- **`SafeDiagnosticFormatter` (`core/model/.../SafeDiagnosticFormatter.kt`):** Pure-Kotlin formatter defining `DiagnosticReason` (`OPERATION_FAILED`, `PERMISSION_DENIED`, `BACKUP_FAILED`, `RESTORE_FAILED`, `LOG_WRITE_FAILED`, `INFO`, `WARNING`) and `safeDiagnostic(reason, failure, fields, component)`. `component` is written as `component=<name>` only if it matches `[A-Z][A-Za-z]{0,63}`; any other value is omitted. Strips all message interpolation and enforces bounded traversal of cause and suppressed chains. When `fields` renders non-empty, its `key=value` pairs are appended to the reason line; otherwise the output is byte-identical to the fieldless form.
- **`DiagnosticFields` (`core/model/src/main/kotlin/app/readylytics/health/core/model/domain/util/DiagnosticFields.kt`):** The only structured context a release diagnostic may carry (SEC-101 / OD-1): `HealthDataType`, `ResyncPhase`, `dayOffsetFromToday` (relative `Int`), `CountBucket`, `SyncStep`, `SyncStatus`, `durationMs`, `retryAttempt` and `HealthConnectErrorCode`. Travels on `LogContext.fields` via the `fields` parameter of `logI`/`logW`/`logE`. `DiagnosticFieldsTest` fails if any other field is added. First callers: `DailyRecomputeSupport.recomputeDay` failures (`RECOMPUTE` + day offset from `runContext.today`) and `HistoricalIngestPhase` token-fallback warnings (`INGEST`).
- **Sync timeline (`core/model/.../SyncDiagnostics.kt`):** `DailySyncUseCase` and `ResyncRangeUseCase` log `STARTED`, one INFO entry with `step`, `status` and `durationMs` per completed step (`Clock.timedSyncStep`), and one closing status with the total duration (`COMPLETED`, `PARTIAL_FAILURE`, `FAILED`, `DEFERRED`, `CANCELLED`, `PERMISSION_LOST`, `HISTORICAL_RESYNC_REQUIRED`). A step that throws logs no step entry, so a run without a closing status was still going, or its process was killed, after the last logged step. `ForegroundSyncController` logs the status it acted on, plus `SKIPPED` when no sync ran. The daily sync also logs `RECOMPUTE_DAY` `STARTED`/`COMPLETED` with the day offset, and `WalkForwardContexts.logStepTimings` turns on one entry per part of a day (`DAY_*`, `timedScoringStep`); a historical resync leaves it off because thousands of days would push everything else out of the log. `ELIGIBLE_NIGHTS`, and night loads (`NIGHT_HISTORY`) and recommendation example loads (`EXAMPLE_WORKOUTS`) of at least 100 ms, are logged for both. `LogcatCaptureStoreImpl` writes an entry just before a release export, so the export shows how long an unfinished step had been running.
- **`SecureFileLogSink` (`app/.../SecureFileLogSink.kt`):** Release logging sink configured under `logs_v2/`. Resolves structured `DiagnosticReason` from the level and tag — INFO is always `INFO`; WARN/ERROR take a specific reason if the tag or exception implies one, else `WARNING`/`OPERATION_FAILED` — passes the tag as `component`, and formats all entries with `SafeDiagnosticFormatter`. Uses `Log.println` directly to ensure Android's logcat runtime does not print unsanitized `throwable.message`. Passes `LogContext.fields` to the formatter, adding `hcError` when the throwable carries a platform Health Connect error code; `sessionId` is never emitted. The time and session marker are only in the file, because logcat adds its own. `readLogsDecrypted()` leaves out the entries before the first timestamped one (written by builds without timestamps); they stay on disk until rotation.
- **`CrashReportFormatter` (`core/model/.../CrashReportFormatter.kt`):** Generates crash report text containing device/OS metadata and sanitized stack frames via `SafeDiagnosticFormatter`. Raw crash messages and payload contexts are excluded.
- **`CrashReportStoreImpl` (`app/.../CrashReportStoreImpl.kt`):** Manages crash report files under the isolated directory `crash_reports_v2/`, exposed via `FileProvider` cache path `crash_reports_v2`.
- **Recalc diagnostics (`core/model/.../RecalcDiagnostic.kt`, `RecalcDiagnosticStore`, `RecalcDiagnosticRecorder`; `app/.../RecalcDiagnosticStoreImpl.kt`, `RecalcDiagnosticRecorderImpl.kt`):** When an unexpected `RecalcTrigger` resolves to more than `LARGE_RECALC_THRESHOLD_DAYS` (3) days, a background recompute appends a plain-text entry (trigger, detail, mode, range, pending dirty tickets — dates, counts and reason names only) to `cacheDir/recalc_diagnostics/recalc_diagnostics.txt`, keeping the newest `MAX_RECALC_DIAGNOSTIC_ENTRIES` (20). On the next start `CrashReportViewModel.promptKind` offers it through the same `CrashReportPrompt` (email / GitHub issue) when no crash report is pending; it is exposed via `FileProvider` cache path `recalc_diagnostics` and leaves the device only when the user shares it. The range is the one the run actually walks: an explicit range; else, for a recompute-only drain with pending tickets, `pendingTicketRange(pending)` (#295/#302 reported the full retained window while only a two-day drain ran); else the full retained window.
- **`CachePrune` (`app/.../CachePrune.kt`):** Executed during `Application.onCreate()`. Recursively deletes deprecated legacy diagnostic slots (`logs` and `crash_reports`) while bounding file retention in active directories (`logs_v2` and `crash_reports_v2`).

---

Keep this document synchronized with the source.

## Dirty Tickets and Resync Behavior (Phase 4 Incremental Recalculation)
- **Reason-to-Closure Mapping:** In `ScoreInvalidation.dependencyClosure`, most ingestion modifications (`HOT_TIER_ROLLUP`, `RETENTION_CLEANUP`, `RECORD_DELETION`, `INTERVAL_CORRECTION`, `RESTORE_REGENERATE`, `AUTHORITATIVE_SOURCE_REPLACEMENT`) propagate to the entire retained suffix up through today. Legacy/unknown reasons are treated as `UNKNOWN` and mapped conservatively to the full suffix. The only reason with a bounded cutoff is `RECOMMENDATION_EXAMPLES` (30 days).
- **Score-Day Attribution:** Source replacement captures both old and incoming HR/HRV session links before replacing rows, so invalidation retains sessions whose links are removed or changed. Linked sleep samples and deletions resolve to the canonical sleep score day: the session's localized wake/end-time date; linked workouts use their localized start-time date.
- **Acknowledgment Behavior:** Dirty tickets are drained implicitly via `HistoricalRecomputeOrchestrator` loops and other workers. Pending tickets are only removed from the dirty ranges table upon successful publication (acknowledgment) of recomputed days. Failure to acknowledge leaves the tickets safely intact, and if the DB schema/generation changes, work resumes from a new immutable snapshot.


### Changes Path and Token Updates (Phase 2)
Changes API polling now batches deletes, reads, and persists (up to 500 per chunk, max 20 pages or 60s foreground budget per run, both checked before fetching another page). Within one page, when the same HC record id appears more than once (e.g. an upsert then a deletion), only the last event for that id is applied -- `HealthChangeSynchronizerImpl.lastEventPerId` resolves this before the page's batched delete/upsert calls run.
Candidate tokens are only committed durably after their respective summaries or durable repair tickets cover the entire applied page: `DailySyncUseCase.run()` commits once, after the walk-forward recompute covers every applied page's affected dates, and skips that commit entirely when `requiresHistoricalResync` is true (an out-of-window date older than the inline floor is covered by the escalation instead, never by a committed token).
A budget exhaustion stops polling early, emitting REQUIRES_HISTORICAL_RESYNC with continuationRequired=true and the already-applied-page tokens. `DailySyncUseCase`'s continuation loop commits exactly those tokens before calling `applyPendingChanges()` again -- every already-applied page already committed its own Room transaction (and, for deletes/interval corrections, its own durable dirty-range ticket) before that outcome was returned, so this is what lets the next call resume past this run's progress instead of re-fetching the same pages forever.
