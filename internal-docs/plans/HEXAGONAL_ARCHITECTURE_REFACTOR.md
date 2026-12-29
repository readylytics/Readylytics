# Plan: Hexagonal Architecture (Ports & Adapters) Remediation

> **Status:** Phases 0 (#383), 1 (#384) and 7 (#385) merged; Phase 2 in review (#386); Phase 3 (#387) and Phases 4a (#389), 4b (#390), 4c (#391), 5 (#392) and 6 stacked on it; Phase 8 not started. Written 2026-11-13 against `main` @ `f35bc9f`; revised
> 2026-12-28 against `main` @ `0d5831f` (no Kotlin changed in between, only dependency bumps).
> Nine phases (0–8). Each phase is independently shippable and behaviour-preserving.
> Phase 8 (JVM domain core) depends on a compiler spike that is **untested on the current toolchain**.
> Names marked *(new)* do not exist yet. §"Revision log" lists what the 2026-12-28 review corrected.

## Context
This plan evaluates the Readylytics module graph against the Ports & Adapters model and lays out a phased, behaviour-preserving remediation. The scoring math (`core/scoring/**` formulas and coefficients) is **off-limits**: every phase is a move, split or rewire, protected by the existing golden and determinism tests. Each phase also adds a Konsist or architecture guard test, so the fixed boundary cannot regress. Follow every repository rule in `.claude/CLAUDE.md`: the pre-commit chain, no new detekt issues or `@Suppress`, synchronous `internal-docs/DATA_FLOW.md` updates, `codegraph index`/`sync`, and never uninstalling `app.readylytics.health`.

**Hexagonal mapping used in this repo:**
- Domain and ports: `core:model` (models, outbound port interfaces).
- Domain and application: `core:scoring` (pure engine, use cases).
- Outbound adapters: `core:database` + `core:database-schema` (Room), `core:healthconnect` (Health Connect), `app/data/*` (DataStore, backup files, security), `app/workers` (WorkManager).
- Inbound adapters: `feature/*` ViewModels and Compose, plus the WorkManager workers as scheduled inbound triggers.
- Composition root: the Hilt modules (`app/di`, `core/*/di`).

## Score card (baseline ~7/10)

| Area | Now | After phases | Phase(s) that move it |
|---|---|---|---|
| Domain purity | 9 | 10 | 8 (compiler-enforced JVM core) |
| Port ownership | 9 | 9–10 | 1, 3, 5 |
| Inbound adapters (features) | 8 | 9–10 | 6 |
| Composition root | 7 | 9–10 | 1, 3 |
| Testability and guards | 7 | 9–10 | 0, 7, and every phase's guard |
| Application-layer placement | 5 | 9 | 2, 3, 4 |
| Outbound adapter isolation | 5 | 9 | 4, 5 |

Expected trajectory: about 8 after Phase 3, about 9 after Phase 5, and up to 10 only if the Phase 8 spike passes.

## Evaluation summary

**Already hexagonal (keep):**
- Almost every outbound port interface lives in `core:model/domain/**`. There are about 40.
- `core:model` and `core:scoring` main sources have zero `android*`/Room/Health Connect/DataStore imports.
- Adapters implement ports cleanly:
  - `core:database` repositories return domain models (no Entity leaks through ports).
  - `core:healthconnect` implements `HealthConnectRepository`.
  - `app/data/preferences` implements the DataStore ports.
- Feature ViewModels never import `core.database`, `core.healthconnect`, Room, WorkManager or `Context`. They inject ports from `core:model` or use cases from `core:scoring`.
- `HealthChangeSynchronizer` is declared in `core:healthconnect/domain/sync`, beside the use cases that consume it. That is correct placement; leave it there.
- Guardrails already exist: `app/src/test/.../CleanArchTest.kt` (Konsist) and `app/src/test/.../architecture/*`.

**Accepted exception.** `feature:onboarding`, `feature:settings` and `feature:workouts` import the Health Connect SDK in Compose files, for permission requests and settings links only, never to read health data. Phase 1 pins this to the current files.

**Leaks, ranked:**

| # | Leak | Evidence |
|---|---|---|
| L1 | Backup/restore is a second persistence adapter wired straight into Room | `app/data/backup/*` makes about 100 `HealthDatabase` DAO calls, imports 15+ entities, and uses `withTransaction` and a raw `PRAGMA` (`RestoreDatabaseOperations.kt`, `BackupStreamWriter.kt`, `RestoreBatchLoader.kt`, …). This forces `app` main to depend on `core:database-schema`. |
| L2 | Application/scoring orchestration lives in the DB adapter, so one adapter depends on another | `core/database/domain/{scoring,sync}/*` holds 3 classes that use only ports. Two of them are the only reason `core:healthconnect` depends on `core:database`. Scoring assembly (`DayAssembler`, `ReadinessSummaryCoordinator`, `FinalSummaryAssembler`, `MorningRecommendationAssembler`, …) also sits in `core/database/data/repository`. |
| L3 | Infrastructure in `app/domain` | `domain/sync/HistoricalResyncControllerImpl.kt` and `domain/migration/DatabaseMigrationController.kt` import `androidx.work` and concrete worker classes. |
| L4 | Workers hold business logic | `HealthResyncWorker.kt` (463 lines) drains dirty ranges, discards retention, prunes, persists TR config, and writes post-recompute version/baseline state. `BirthdayCheckWorker` does age math. |
| L5 | Concrete classes injected where ports exist | The concrete `app.readylytics.health.data.preferences.SettingsRepository` is injected in `ThemeViewModel`, `SyncViewModel`, `BirthdayCheckWorker`, `DataCleanupWorker`, `PreferencesPrewarmer`, `DatabaseReadyStartupInitializer`, `HealthDashboardApplication` and 5 `data/backup` classes. `SyncViewModel` also injects the concrete `SelectedDateRepository` and `ForegroundSyncController`. `UIPreferences` injects the concrete `HealthDeviceRepository`, which is adapter-to-adapter coupling. Workers use the concrete `RetentionCleanup`, `DataRollupManager` and `LocalBackupManager`. |
| L6 | Inbound side: domain math and orchestration in ViewModels | `WeightDetailViewModel` computes BMI inline although the same file already calls `HealthMetricsCalculator.calculateBmi`. `BodyFatDetailViewModel` computes lean mass. `HeartRateDetailViewModel.computeZoneTotals` is domain math. `SleepViewModel` does an untyped 8-flow `combine`. `VitalsViewModel` is 425 lines, over the 400-line target. `GetDashboardDataUseCase` imports `core.ui` types. `LocalBackupViewModel` verifies the password itself. |
| L7 | Minor | `WorkerModule` uses `@Provides` where `@Binds` would do. `ForegroundSyncController` takes `dagger.Lazy`. `CircadianConsistencyRepository` is a concrete class named like a port. Test doubles are mostly MockK, `FakeAuditTrailRepository` is declared 5 times, and there is no shared fakes module. |
| L8 | Coverage gates that check nothing | The package floors in `core/scoring/build.gradle.kts` (0.80) and `core/healthconnect/build.gradle.kts` (0.70) name packages that no longer exist, and CI runs neither task. |

## Phased refactor plan

**Execution conventions:**
- One branch and one PR per phase. Phase 4 is three PRs (4a, 4b, 4c).
- **Order:** 0 → 1 → 7 → 2 → 3 → 4a → 4b → 4c → 5. Phase 7 runs early because the new Phase 3 and 5 tests need its shared fakes. Phase 6 is independent and may run any time after Phase 1.
- Phase 8's spike can run now, on a throwaway branch. The conversion itself waits for Phases 2 and 4.
- If a phase uncovers a needed change to scoring output, stop. That is out of scope for this plan.
- **Hilt bindings for anything implemented in `core:scoring` go in `app/di`.** Not in `core:scoring` (Phase 8 removes its Hilt modules) and not in `core:database` (Phase 4's guard forbids the import).
- **New `core:scoring` packages go under `core.scoring.domain..`.** `CleanArchTest.domainPackageGlobs` covers only that prefix, so classes anywhere else would lose the purity checks.

Each phase follows the same steps: (a) add a characterization or architecture test that would fail on the old code, (b) move and rewire, (c) add the guard, (d) update docs if the touched area is load-bearing, (e) run `codegraph index`/`sync`, (f) commit.

### Phase 0 — Make the safety net real (L8)
Phases 3 and 4 move code out of `app.readylytics.health.workers` and `core.database.data.repository`, the only two packages with a working 60% line floor in CI. The destination modules are covered only by the repo-wide 30% floor, so without this phase the moves would quietly lower the bar.
- In `core/scoring/build.gradle.kts`, change the rule's package to `app.readylytics.health.core.scoring.domain.scoring`. In `core/healthconnect/build.gradle.kts`, change it to `app.readylytics.health.core.healthconnect.domain.sync`.
- In both files, point `classDirectories` at `intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes`, as `core/database/build.gradle.kts` does. They still use `tmp/kotlin-classes/debug`.
- **Keep both floors where they are: 0.80 for `core:scoring`** (maintainer decision, 2026-12-28) **and 0.70 for `core:healthconnect`.** They may only go up.
- Measured line coverage on 2026-12-28, with the rules corrected: `core:scoring` **91.4%** (2,532 of 2,770 lines), `core:healthconnect` **96.8%** (2,103 of 2,172). Both pass.
- Then add `:core:scoring:jacocoCoverageVerification` and `:core:healthconnect:jacocoCoverageVerification` to the verification step in `.github/workflows/ci.yml`.
- **Guard:** `CoverageGateOwnershipTest` fails if a floor names a package without sources, reads the old class directory, or is missing from CI.

### Phase 1 — Quick wins: concrete classes to ports (L3, L5, L7)
- Replace the concrete `SettingsRepository` with the `core:model` interface or a narrower port in every class listed under L5.
  - `ThemeViewModel`: derive its flows from `UserPreferencesReader.userPreferences` with plain `map`, exactly as the concrete class does today. `DisplaySettings` has setters only.
  - `updateAge` (`BirthdayCheckWorker`) and `updateInstallDate` (`SyncViewModel`) were on no port. `updateAge` joins `PhysiologySettings`, next to `updateBirthday`; `updateInstallDate` joins the `SettingsRepository` interface.
  - The other four backup classes only read `userPreferences`, so they can take `UserPreferencesReader`. `RestorePreferencesApplier` calls `batchUpdate`, which is on no port and belongs to the DataStore adapter; keep it as a named exception in the guard.
- `SyncViewModel`: replace `SelectedDateRepository` with `SelectedDateStore`, and `ForegroundSyncController` with `ForegroundSyncGateway`. Both ports already have every member it uses.
- `UIPreferences`: put `HealthDeviceRepository` behind a `HealthDeviceLookup` port in `core:model/domain/repository`, bound in `LookupBindingsModule` (`DatabaseRepositoryModule` is at its ten-function limit). The device functions move to `DevicePreferences`, the only class that takes the port, and the theme functions to `ThemePreferences`. That also clears the `TooManyFunctions` baseline entry for `UIPreferences`.
- Move the WorkManager adapters out of `app/domain`: `HistoricalResyncControllerImpl` and `DatabaseMigrationControllerImpl` go to `app/workers/`. The `DatabaseMigrationController` interface and `DatabaseMigrationUiState` share a file with the implementation today; split it and leave them in `domain/migration`. Move `HealthDataRefreshAdapter` to `app/data/sync/`.
- `WorkerModule`: use `@Binds` for everything except `WorkManager`, which still needs `@Provides`.
- `FeaturePortModule`: move the settings bindings to `SettingsPortModule`, which clears its `TooManyFunctions` baseline entry. `DataCleanupWorker.doWork` is restructured to clear its `ReturnCount` entry.
- `ForegroundSyncController`: replace `dagger.Lazy<WorkerScheduler>` with `javax.inject.Provider`, and update the two constructions in `ForegroundSyncControllerTest`.
- **Guards** (`PortBoundaryTest`):
  - `app/domain` has no `androidx.*` or `app.readylytics.health.workers` imports.
  - The concrete `data.preferences.SettingsRepository` is referenced only in `data/preferences`, `di` and any named exception above.
  - `app/ui/**` doesn't import `core.database`.
  - In `feature/**` main, `androidx.health.connect` is imported only by `OnboardingRoute.kt`, `OnboardingPermissionGateHelpers.kt`, `PermissionBullets.kt`, `DataSettings.kt` and `ActivityVolumeSection.kt`.

### Phase 2 — Sync application layer out of the DB adapter (L2, part 1)
- Move these to `core.scoring.domain.recompute`, with no logic change. All three depend only on `core:model` ports and `core:scoring`:
  - `core/database/domain/sync/DailyRecomputeSupport.kt`
  - `core/database/domain/scoring/TrainingReadinessProjectionRecomputeUseCase.kt`
  - `core/database/domain/scoring/RecomputeTodayUseCase.kt`
- Move the `@Binds` for `RecomputeToday` from `ScoringSyncBindingsModule` to `FeaturePortModule` in `app/di`.
- Move the unit tests that use fakes or mocks to `core:scoring`. `RecomputeTodayUseCase` recognises maintenance by the message `HealthMutationCoordinatorImpl` throws, so `RecomputeTodayCoordinationTest` in `core:database` keeps checking the two together. Tests that need Room (`WalkForwardCorrectionEquivalenceTest`, `WalkForwardTransactionEquivalenceTest`, `ScoringSyncScopeOutputsDeterminismTest`, `ResidualFatigueScoringIntegrityTest`) stay in `core:database` and only update imports.
- Update imports in `core/healthconnect/domain/sync/{DailySyncUseCase,ResyncRangeUseCase,HistoricalRecomputePhase,FullHistoricalResyncUseCase}.kt` and that module's tests.
- **Remove** `implementation(project(":core:database"))` from `core/healthconnect/build.gradle.kts`. Its tests import only the moved classes, so no `testImplementation` is needed.
- **Guards** (in `PortBoundaryTest`)**:** `core:healthconnect` never imports `core.database`, tests included. No class under `core.database..` is named `*UseCase`.
- **Docs:** update the `DailyRecomputeSupport` row and other moved paths in `internal-docs/DATA_FLOW.md`.

### Phase 3 — Thin workers (L4)
- Extract a `HistoricalRecomputeOrchestrator` into `core:healthconnect/domain/sync/`, next to `FullHistoricalResyncUseCase`. It takes over from `HealthResyncWorker`:
  - `runTrainingReadinessProjection`, `runSelectedWorkoutRepair`, `pruneExcludedWorkoutsIfSelected`
  - `drainJournaledRepairTickets`, `runNormalRecompute`, `discardExpiredDirtyRanges`, `persistPostRecomputeState`
  - the helpers `resolveNextRange`, `pendingTicketRange` and `coversRetainedHistory`
- These methods can't move untouched, because they read `inputData` and use app classes:
  - The worker parses `inputData` once into a `HistoricalRecomputeRequest` (mode, range, run id, trigger, trigger detail, TR parameters).
  - `RecalcDiagnosticRecorder` stays in `app` (it uses the app's `BuildConfig`). Put it behind a small port in `core:model`.
  - The orchestrator returns an outcome type. Only the worker maps it to a WorkManager `Result`.
- Progress goes out through a callback, which the worker maps to `setProgressAsync` and the `ForegroundSyncController.onBackgroundRecalc*` bridge. This keeps the single RecalcProgress path CLAUDE.md requires.
- The worker keeps input parsing, foreground and notification code, the readiness gate and retry mapping. Expect about 200 lines, not fewer.
- Preserve the contract: unique work name, `ExistingWorkPolicy.KEEP`, the foreground `dataSync` service, the `KEY_*`/`MODE_*` constants that `WorkerSchedulerImpl` uses, cooperative `ensureActive()`/`yield()`, and re-throwing `CancellationException`.
- `BirthdayCheckWorker`: share only the pure age calculation. Don't call `UserUseCase.updateBirthday`, which also recomputes today and queues a historical pass.
- Put `RetentionCleanup` and `DataRollupManager` behind the ports `RetentionCleaner` and `HotTierRollup` in `core:model/domain/maintenance`, bound in `core:database/di`. `LocalBackupWorker` uses the existing `BackupService` port, so it needs no new one.
- Tests: move logic tests from `HealthResyncWorkerTest`, `HealthResyncWorkerScoringVersionTest` and `HealthResyncWorkerSelectedWorkoutRepairTest` to the orchestrator. The first and last use real Room in places; those cases stay in `app` as integration tests. Keep a thin worker test for progress and retry mapping. The `workers` 60% floor still applies to what remains.
- **Guard:** `app.readylytics.health.workers` doesn't import `core.database`.
- **Docs:** update the `HealthResyncWorker` references in `DATA_FLOW.md` and the KDoc links in `DatabaseReadyStartupInitializer`.

### Phase 4 — Scoring orchestration out of the DB adapter (L2, part 2; the largest move)

**Why it needs three steps.** An import search makes some of these classes look database-free when they aren't. `BaseSummaryAssembler`, `WalkForwardContextLoader`, `MorningRecoveryLoader` and `MorningRecommendationAssembler` have no Room imports, but they reach the Room-backed loaders through same-package classes. Only `ScoringDayContextResolver`, `CalibrationGate`, `ScoringTelemetry` and `WorkoutExampleLoader` are free of them today.

**4a — Domain types at the loader boundary (nothing changes module).**
- `ScoringDayDataLoader`, `ScoringSeriesLoader`, `ScoringHeartRateDataLoader` and `BodyMetricsDataLoader` return domain types, reusing the existing mappers. `ReadinessSummaryCoordinator`, `FinalSummaryAssembler`, `DayAssembler`, `DailyTrimpComputer`, `RasTotalsComputer` and `ResidualFatigueComputer` then drop their entity imports.
- **Data-loss trap:** `ScoringDayDataLoader.persistDayAssembly` saves model TRIMP by copying and upserting whole `WorkoutRecordEntity` rows. Never rebuild those rows from a domain type, because any column the domain type lacks would be overwritten. Pass workout ids and updates, and let the adapter re-read or update only the TRIMP columns inside the same transaction. Add a test that every other column is unchanged.

**4b — One port per loader.**
- Extract four outbound ports *(new)* in `core:model/domain/repository` with today's method shapes. Don't merge them into one per-day bundle: that would change when and how often queries run, and undo the batched walk-forward reads.
- `ComputeDailyTrimpUseCase.WorkoutModelTrimpUpdate` appears in the persistence signature. Move it to `core:model`, because a port there can't refer to a `core:scoring` type.
- Day persistence stays one atomic call. The captured `DirtySummaryPublisher.DayPublication` crosses the port as an opaque handle, so the stale-generation check keeps working.

**4c — Move.**
- Move the assemblers, computers and `ScoringRepositoryImpl` to `core.scoring.domain.dailysummary` *(new package)*. Bind `ScoringRepository` in `app/di`. Keep the interface name, because CLAUDE.md and DATA_FLOW.md reference `ScoringRepository.computeDailySummary`.
- Move the percentile helpers that `BpmHistogram` and `MinuteBucketAggregator` import from `core.scoring.domain.util` to `core:model/domain/util`.
- `ScoringHistoryRepositoryImpl` stays in `core:database`. Remove its default strategy construction, so it depends only on the injected `ScoringCalculator`.
- Golden tests that need Room stay in `core:database`.

**Exit criterion.** `core:database` keeps its Gradle dependency on `core:scoring`, but only two named files may use it: `ScoringHistoryRepositoryImpl` (sleep eligibility through `validateNight`) and `WorkoutRecommendationCodec`. Removing those is a possible follow-up, not a goal here.

**Must pass unchanged after each of 4a, 4b and 4c:**
- `WalkForwardCorrectionEquivalenceTest`, `WalkForwardTransactionEquivalenceTest`, `BaselineComputerWalkForwardEquivalenceTest`, `BaselineLiveFrozenEquivalenceTest`
- `GoldenFixtureWalkForwardTest`, `ScoringEquivalenceGoldenTest`, `ScoringGoldenSnapshotTest`
- `ScoringSyncScopeOutputsDeterminismTest`, `ResidualFatigueScoringIntegrityTest`, `ChunkAlignmentIndependenceTest`
- every `*DocumentationDriftTest`

Regenerating a golden file to get a green run counts as a failure.

- **Guard:** `core.database..` main imports `core.scoring..` only in the two files above.
- **Docs:** update the moved paths in `DATA_FLOW.md` (paths only, no formula text).

### Phase 5 — Backup/restore behind ports (L1)
- **Characterization first.** Existing tests already cover rollback, legacy formats, snapshot consistency and several single-table round trips. Add only what is missing:
  - one test that fills every backed-up table, backs up, restores into a fresh database and compares row by row
  - a checked-in archive in the current format, made from synthetic data and a test-only password, plus a test that restores it
- Ports *(new)* in `core:model/domain/backup/`, with `java.io` streams and no Android or zip4j types in signatures:
  - `HealthDataSnapshotSource`: writes the whole document to an output stream, with the preferences section passed in as ready-made JSON. It also exposes the current schema version for the snapshot identity.
  - `HealthDataSnapshotInspector`: validates a document and returns its preferences section as raw JSON.
  - `HealthDataSnapshotSink`: restores and verifies inside one transaction. It takes a **stream supplier**, because the restore reads the archive entry twice (parents, then children).
  - `BackupCoverageInspector`
  - `MaintenanceMarkerStore` (in `domain/sync/`): the persisted marker that both export and restore clear on failure.
- Move whole to `core/database/.../data/backup/` *(new package)*: `BackupStreamWriter`, `BackupTableWriter`, `RestoreBatchLoader`, `RestoreVitalsLoader`, `CoverageBackupWriter`, `CoverageRestoreLoader`, `BackupRecordDecoders`, `JsonReaderExtensions`, `RestoreInventoryValidator`, plus the schema policy and legacy row formats from `BackupModels`. That keeps all knowledge of the document format in one module.
- **Split** these, because they mix Room with app concerns. Only the Room part moves:

  | Class | Stays in `app` |
  |---|---|
  | `RestoreDatabaseOperations` | zip4j entry handling and `UserPreferencesBackup` parsing |
  | `BackupSnapshotExporter` | zip4j/AES output, preferences and layout sections |
  | `RestoreMaintenanceCoordinator` | journal, preferences, encryption, token and checkpoint handling |
  | `RestoreRecommendationCoverageChecker` | preferences and `WorkerScheduler` use |

  Preferences sit in the same JSON document as the tables. The planned callback from the sink was dropped: `LocalRestoreManager` already reads that section before the transaction and ignored the second result, so the inspector returns it instead.
- `app/build.gradle.kts`: replace `implementation(project(":core:database-schema"))` with the narrower configurations that still need it: `testImplementation`, `androidTestImplementation`, and the `benchmark` and `nonMinifiedRelease` build types, which compile `src/profileSeed` and `src/profileSupport`.
- **Guards:** `app` main doesn't import `core.databaseschema`. `HealthDatabase` is imported nowhere in `app` main, and other `core.database` classes only from `data/migration`, `di` and the application/activity bootstrap. Remove the `RestoreBatchLoader.kt` and `BackupRecordDecoders.kt` exemptions from `CleanArchTest`.
- **Docs:** update the backup references in `DATA_FLOW.md`. No data collection changes, so `docs/privacy.md` stays as is.

### Phase 6 — Inbound adapters: domain logic out of ViewModels (L6)
- `WeightDetailViewModel`: replace the inline BMI with `HealthMetricsCalculator.calculateBmi`, which has the same formula. Don't use `BmiService`: it validates input and returns a `Result`.
- Move lean mass, `HeartRateDetailViewModel.computeZoneTotals` (including its 10-minute gap constant) and the per-day blood pressure, weight and body-fat averaging into pure functions in `core:scoring`, with boundary tests. `HealthMetricsCalculator.calculateDailyBpAverage` is not reused: it truncates to whole numbers, while the chart shows the exact average.
- Add an `ObserveSleepDayUseCase` *(new)*. It replaces the untyped 8-flow `combine` in `SleepViewModel` with a typed data class, and the `SleepRepositories`/`SleepDispatchers` bundles.
- Split `feature/vitals/.../overview/VitalsViewModel.kt` to under 400 lines with an `ObserveVitalsOverviewUseCase` *(new)*.
- Dashboard: move the `*PresentationFactory` files and `DashboardMetricPresentationHelpers.kt` from `usecase/` to `presentation/` *(new)*, and move presentation mapping out of `GetDashboardDataUseCase`. It did nothing else, so the whole class became `presentation/DashboardCardsFactory`. `HeartRateDaySummary` moves from `core:ui` to `core:model`.
- `LocalBackupViewModel`: move password verification behind the `BackupService` port.
- The baselined detekt issues in the touched ViewModels, `SleepScreen` and `DashboardRecoveryMetricPresentationFactory` are fixed on the way. The sleep and vitals ViewModels expose their customization callbacks as one `layout` object.
- **Guard:** `feature.*.usecase..` doesn't import `core.ui..`.

### Phase 7 — Test-double hygiene (L7)
- Add a `core:testing` module using `readylytics.android-library-conventions`. It holds the fakes that were declared more than once: `FakeAuditTrailRepository` (5 copies), `FakeSettingsRepository` (3), `FakeCrashReportStore` (2), `FakeEncryptionManager` (2) and `FakeUserPreferencesReader`.
- Add it as `testImplementation` where needed and replace the duplicated private fakes. `database-benchmark` uses it as a normal dependency. Don't migrate MockK usages wholesale.
- **Health Connect stays out of `core:testing`.** Three near-identical fakes in `core:healthconnect` now extend `EmptyHealthConnectRepository` in that module's own tests. In `core:testing` it would count as production code and break detekt's `TooManyFunctions`. The on-device fake in `app` models real permission and paging behaviour, so it stays separate.
- `FakeDailySummaryRepository` *(new)* is added by the first phase whose tests need it.
- `core:model` and `core:scoring` tests must not depend on it, or Phase 8 would pull an Android module onto a JVM test classpath.
- **Guard:** `SharedTestDoublesTest` keeps `core:testing` out of production dependencies, `core:model` and `core:scoring`, and fails if a shared fake is declared again.
- Optionally rename `CircadianConsistencyRepository` to `CircadianConsistencyCalculator`, since it isn't a port.

### Phase 8 — Compiler-enforced domain purity: `core:model` + `core:scoring` as `kotlin("jvm")`
**Goal.** Purity of the core is enforced only by Konsist today. As JVM modules, any `android.*`, `androidx.*`, Room or Health Connect import there fails the build, and their tests need no Android test task.

**Gate: untested on the current toolchain.** The conversion crashed in `shrinkAndSaveClasspathSnapshot` with AGP 9.3.1 and 9.4.0, because AGP's bundled Kotlin compiler and the standalone `kotlin("jvm")` compiler wrote incompatible classpath snapshots. The project has been on **AGP 9.5.1 / Kotlin 2.4.21** since 2026-11-08, and no spike is recorded for that pair. It may or may not still crash.
- Run the spike in `CORE_SCORING_JVM_MIGRATION.md` §2: compile, delete `build/`, and recompile at least twice, green every time. The 9.4.0 attempt passed once and then failed every clean rebuild.
- Record the result there either way. If it fails, repeat at the next AGP or Kotlin bump.

**Path A — scoring only (default).** Follow `CORE_SCORING_JVM_MIGRATION.md` §3.1–3.8:
- Add the catalog entries, and replace `BuildConfig.DEBUG`.
- Move the bindings in `core/scoring/di/{ScoringModule,ScoringBindsModule}` to `app/di`.
- De-Android `core:model`'s dependencies: `androidx.core.ktx` becomes `kotlinx.coroutines.core`, and `hilt.android` becomes `javax.inject`.
- Convert `core/scoring/build.gradle.kts`, using the artifact-type rules to consume `core:model`.
- Resolve the `core:database-schema` test dependency with option (A): rewrite the 3 tests to use domain fixtures.

**Path B — model first (if Path A's spike still crashes).** Convert `core:model`, then `core:scoring`, so the standalone compiler never reads classes built by the bundled one.
- The spike must also confirm the reverse direction: every Android module must consume the JVM `core:model` jar across clean rebuilds.
- Land it as two PRs: 8a (`core:model`), then 8b (`core:scoring`).

**Guards:**
- An architecture test, `DomainModulePurityTest` *(new)*, reads both build files. It asserts that converted modules apply `kotlin("jvm")` and no `com.android.*` plugin, and have no dependency on the database, Health Connect or UI modules, test scope included. On Path A it covers `core:scoring` only.
- Keep the existing Konsist purity assertions.

**Docs:** mark `CORE_SCORING_JVM_MIGRATION.md` as done, and update the "Logic Isolation" bullet in `.claude/CLAUDE.md`.

**Verification:**
- The spike passes for the chosen path.
- The converted modules' `test` tasks pass twice in a row after deleting `core/*/build`.
- The Phase 0 scoring floor still holds with the JVM task names and class directory.
- All suites listed in Phase 4 pass unchanged, as do the pre-commit chain and `./gradlew lintRelease`.

**Rollback:** follow `CORE_SCORING_JVM_MIGRATION.md` §5. On Path B, revert 8b before 8a.

### Deferred, not in this plan
- Extracting `core:healthconnect/domain/sync` into its own `:core:sync` application module. Revisit after Phase 3. If Phase 8 has landed, it could start as a `kotlin("jvm")` module.

## Verification (every phase)
1. `./gradlew ktlintFormat && ./gradlew detekt && ./gradlew assembleDebug && ./gradlew testDebugUnitTest`. No new detekt issues and no `@Suppress` or baseline edits; if one seems unavoidable, stop and ask.
2. The coverage tasks CI runs, including the two added in Phase 0.
3. The new guards pass, and each fails when the old import is temporarily reintroduced (check by hand once).
4. Phases 2, 4 and 5: the suites listed in Phase 4 pass unchanged. Phase 5 also needs its two new backup tests.
5. On a device or emulator (a debug build, never uninstall `app.readylytics.health`):
   - Phases 1, 3 and 4: pull-to-refresh still runs the current-day sync, and Settings → Resync still shows the "day X of Y" banner and notification.
   - Phase 5: backup then restore round-trips, including an archive made by the version before the change.
   - Phase 5: the `benchmark` build type still compiles.
6. `codegraph index` (new files) and `codegraph sync` (moves) after each phase.
7. After the final phase: `./gradlew lintRelease`.

## Revision log

**2026-12-28.** Direction, leaks and risk ranking confirmed. These instructions were wrong or incomplete:
- **Phase 0** added: two coverage floors checked nothing, and Phases 3 and 4 move code out of the packages with working floors.
- **Phase 1:** the `SettingsRepository` guard would have failed at once (6 users were missed), and `DisplaySettings` has no flows.
- **Phases 2 and 4:** the `application` package would have escaped the purity guards, and bindings in `core:database` contradicted Phase 4's guard.
- **Phase 2:** `core:healthconnect` tests don't use Room, so the dependency goes entirely.
- **Phase 3:** the worker methods can't move unchanged.
- **Phase 4:** four classes listed as database-free weren't. The single inputs bundle would have changed query behaviour. The goal of removing the `core:scoring` dependency missed four users.
- **Phase 5:** four classes can't move whole, and dropping `core:database-schema` outright would break tests and profile builds.
- **Phase 6:** `BmiService` isn't a drop-in replacement.
- **Phase 8:** the gate was described as blocked, but AGP 9.5.1 has never been tried.
- **Score card:** it credited moving `HealthChangeSynchronizer`, which no phase did and which isn't needed.

This review read the source, Gradle and CI files. The two Phase 0 coverage tasks were run afterwards; the Phase 8 spike was not.
