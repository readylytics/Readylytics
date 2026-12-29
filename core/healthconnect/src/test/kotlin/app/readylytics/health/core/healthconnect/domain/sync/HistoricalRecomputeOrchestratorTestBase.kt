package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.crashreport.RecalcDiagnosticRecorder
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.preferences.SettingsRepository
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.DirtyRangeStore
import app.readylytics.health.core.model.domain.sync.DirtyTicket
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.sync.SelectedSourcePruner
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

abstract class HistoricalRecomputeOrchestratorTestBase {
    protected val clock: Clock = Clock.fixed(Instant.parse("2026-09-15T12:00:00Z"), ZoneOffset.UTC)
    protected val resync = mockk<FullHistoricalResyncUseCase>()
    protected val settings = mockk<SettingsRepository>(relaxed = true)
    protected val pruner = mockk<SelectedSourcePruner>()
    protected val coordinator = mockk<HealthMutationCoordinator>()
    protected val recorder = mockk<RecalcDiagnosticRecorder>(relaxed = true)
    protected val noProgress: RecomputeProgress = { _, _, _ -> }

    init {
        givenPreferences(UserPreferences(scoringVersion = 0))
        givenResyncReturns(Result.Success(Unit))
        coEvery { coordinator.withMutation<ScoreInvalidation.AffectedRange?>(any()) } coAnswers {
            firstArg<suspend () -> ScoreInvalidation.AffectedRange?>().invoke()
        }
    }

    protected fun givenPreferences(prefs: UserPreferences) {
        every { settings.userPreferences } returns MutableStateFlow(prefs)
    }

    protected fun givenResyncReturns(result: Result<Unit>) {
        coEvery { resync.execute(any(), any(), any(), any()) } returns result
    }

    protected fun orchestrator(dirtyRangeStore: DirtyRangeStore = pendingBatches()) =
        HistoricalRecomputeOrchestrator(
            fullHistoricalResyncUseCase = resync,
            settingsRepository = settings,
            dirtyRangeStore = dirtyRangeStore,
            selectedSourcePruner = pruner,
            healthMutationCoordinator = coordinator,
            diagnosticRecorder = recorder,
            clock = clock,
        )

    /** Returns each batch once, then nothing. */
    protected fun pendingBatches(vararg batches: List<DirtyTicket>): DirtyRangeStore =
        mockk<DirtyRangeStore>(relaxed = true) {
            coEvery { pending(any()) } returnsMany batches.toList() + listOf(emptyList())
        }

    protected fun ticket(
        id: Long,
        nextDay: LocalDate,
        endInclusive: LocalDate = nextDay,
    ) = DirtyTicket(
        id = id,
        sourceGeneration = 1,
        nextDay = nextDay,
        endInclusive = endInclusive,
        scoringSnapshotId = "snapshot",
    )
}
