package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.preferences.Vo2MaxEstimationMethod
import app.readylytics.health.core.model.domain.preferences.appliedTrainingReadinessConfig
import app.readylytics.health.core.model.domain.repository.FatigueWorkoutInput
import app.readylytics.health.core.model.domain.repository.ScoringBodyMetricsSource
import app.readylytics.health.core.model.domain.repository.Vo2MaxKey
import app.readylytics.health.core.model.domain.repository.WalkForwardBaselineContext
import app.readylytics.health.core.model.domain.repository.WalkForwardFatigueContext
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.model.domain.repository.WalkForwardVo2MaxContext
import app.readylytics.health.core.model.domain.scoring.DayAssembly
import app.readylytics.health.core.model.domain.scoring.DayAssemblyUnavailableReason
import app.readylytics.health.core.model.domain.scoring.ScoringWorkout
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.scoring.domain.cardio.MaterkoAdaptedVo2MaxCalculator
import app.readylytics.health.core.scoring.domain.cardio.UthVo2MaxCalculator
import app.readylytics.health.core.scoring.domain.cardio.Vo2MaxResolution
import app.readylytics.health.core.scoring.domain.cardio.Vo2MaxSourceResolver
import app.readylytics.health.core.scoring.domain.scoring.BaselineComputer
import app.readylytics.health.core.scoring.domain.scoring.ComputeTrainingReadinessUseCase
import app.readylytics.health.core.scoring.domain.scoring.EverydayHrLoadResult
import app.readylytics.health.core.scoring.domain.scoring.TrainingReadinessProjection
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class Vo2MaxScoringDependencies @Inject constructor(
    val uthCalculator: UthVo2MaxCalculator,
    val materkoAdaptedCalculator: MaterkoAdaptedVo2MaxCalculator,
    val sourceResolver: Vo2MaxSourceResolver,
)

/**
 * Assembles the final per-day [DailySummary] from the raw scoring inputs, mirroring
 * [BaseSummaryAssembler]/[CalibrationGate]: the repository orchestrates, this class owns the
 * calibrated/uncalibrated finalization plus the shadow-mode residual-fatigue snapshot.
 */
@Singleton
class FinalSummaryAssembler @Inject constructor(
    private val baseSummaryAssembler: BaseSummaryAssembler,
    private val calibrationGate: CalibrationGate,
    private val baselineComputer: BaselineComputer,
    private val bodyMetricsDataLoader: ScoringBodyMetricsSource,
    private val readinessSummaryCoordinator: ReadinessSummaryCoordinator,
    private val residualFatigueComputer: ResidualFatigueComputer,
    private val computeTrainingReadiness: ComputeTrainingReadinessUseCase,
    private val vo2MaxDependencies: Vo2MaxScoringDependencies,
) {
    data class Inputs(
        val context: ScoringDayContext,
        val session: SleepSession?,
        val currentSessionIds: Set<String>,
        val dailyTrimpRaw: Float,
        val trimpEverydayHr: Float,
        val rasTotals: RasTotalsComputer.RasTotals,
        val everydayResult: EverydayHrLoadResult,
        val aggregatedSleep: SleepAggregationContext?,
        val trimpContext: WalkForwardTrimpContext?,
        val baselineContext: WalkForwardBaselineContext?,
        val fatigueContext: WalkForwardFatigueContext?,
        val vo2MaxContext: WalkForwardVo2MaxContext?,
        val stagedFatigueInputs: List<FatigueWorkoutInput> = emptyList(),
        val stagedWorkouts: List<ScoringWorkout> = emptyList(),
    )

    /**
     * C3 (WP-13): each stage of this pipeline is wrapped so a transient failure anywhere converts
     * to an explicit [DayAssembly.Unavailable] with a stage-specific reason code instead of a bare
     * exception -- the caller (`ScoringRepositoryImpl`) must then leave the previous complete day,
     * its canonical workout values, and its dirty ticket entirely untouched. [CancellationException]
     * always rethrows: cancellation must propagate as cancellation, never get swallowed into an
     * "unavailable" result. On success the day is [DayAssembly.Computed] when its required sleep
     * session was present, or [DayAssembly.Absent] when it was confirmed missing -- both are
     * genuinely complete, publishable candidates.
     */
    suspend fun assemble(inputs: Inputs): DayAssembly {
        val base = assembleBase(inputs)
        val isCalibrated = base?.let { isCalibratedOrNull(inputs, inputs.session != null) }
        val summary = base?.let { b -> isCalibrated?.let { resolveScoredSummaryOrNull(b, inputs, it) } }
        val finalSummary = summary?.let { s -> isCalibrated?.let { finalizeScoredSummaryOrNull(s, inputs, it) } }

        // Single terminal return keeps this within detekt's ReturnCount limit -- each `null` above
        // was already logged at its own stage by the *OrNull helper that produced it. `base != null`
        // is implied once we reach the `isCalibrated == null` branch, so that case unambiguously
        // means the calibration gate itself failed, not that base assembly never ran.
        return when {
            base == null -> DayAssembly.Unavailable(DayAssemblyUnavailableReason.BASE_ASSEMBLY_FAILED)
            isCalibrated == null -> DayAssembly.Unavailable(DayAssemblyUnavailableReason.CALIBRATION_GATE_FAILED)
            summary == null -> DayAssembly.Unavailable(DayAssemblyUnavailableReason.READINESS_ASSEMBLY_FAILED)
            finalSummary == null -> DayAssembly.Unavailable(DayAssemblyUnavailableReason.FINAL_ASSEMBLY_FAILED)
            inputs.session == null -> DayAssembly.Absent(finalSummary)
            else -> DayAssembly.Computed(finalSummary)
        }
    }

    private suspend fun isCalibratedOrNull(inputs: Inputs, hasSession: Boolean): Boolean? =
        try {
            calibrationGate.isCalibrated(inputs.context, hasSession)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE("FinalSummaryAssembler", e) { "Calibration gate failed for ${inputs.context.targetDate}" }
            null
        }

    private suspend fun resolveScoredSummaryOrNull(
        base: ReadinessBaseInputs,
        inputs: Inputs,
        isCalibrated: Boolean,
    ): DailySummary? =
        try {
            resolveScoredSummary(base, inputs, isCalibrated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE("FinalSummaryAssembler", e) { "Readiness assembly failed for ${inputs.context.targetDate}" }
            null
        }

    private suspend fun finalizeScoredSummaryOrNull(
        summary: DailySummary,
        inputs: Inputs,
        isCalibrated: Boolean,
    ): DailySummary? =
        try {
            finalizeScoredSummary(summary, inputs, isCalibrated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE("FinalSummaryAssembler", e) { "Final assembly failed for ${inputs.context.targetDate}" }
            null
        }

    private suspend fun assembleBase(inputs: Inputs): ReadinessBaseInputs? =
        try {
            val baseSummary =
                baseSummaryAssembler.buildBaseSummary(
                    inputs.context,
                    inputs.dailyTrimpRaw,
                    inputs.trimpEverydayHr,
                    inputs.rasTotals,
                    inputs.everydayResult,
                    inputs.aggregatedSleep,
                )
            ReadinessBaseInputs(
                session = inputs.session,
                currentSessionIds = inputs.currentSessionIds,
                baseSummary = baseSummary,
                avgSpo2 = bodyMetricsDataLoader.loadAvgSpo2(inputs.session),
                avgBodyTemp = bodyMetricsDataLoader.loadAvgBodyTemp(inputs.session),
                coreRecoveryInput = inputs.aggregatedSleep?.coreRecoveryInput,
                architectureDurationMinutes = inputs.aggregatedSleep?.aggregate?.architectureDurationMinutes,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logE("FinalSummaryAssembler", e) { "Base summary assembly failed for ${inputs.context.targetDate}" }
            null
        }

    private suspend fun finalizeScoredSummary(
        summary: DailySummary,
        inputs: Inputs,
        isCalibrated: Boolean,
    ): DailySummary {
        val withFatigue =
            summary.copy(
                residualFatigue =
                    residualFatigueComputer.compute(
                        context = inputs.context,
                        fatigueContext = inputs.fatigueContext,
                        stagedFatigueInputs = inputs.stagedFatigueInputs,
                        stagedWorkouts = inputs.stagedWorkouts,
                    ),
            )
        val (projectionForWorkout, projectionForEveryday) = resolveReadinessProjections(withFatigue, inputs)
        val vo2MaxResolution = resolveVo2Max(inputs, isCalibrated, withFatigue.hrvMuMssd)
        return withFatigue.copy(
            acuteLoadRecovery = projectionForWorkout.acuteLoadRecovery,
            trainingLoadReadinessWorkoutOnly = projectionForWorkout.trainingLoadReadiness,
            trainingReadinessWorkoutOnly = projectionForWorkout.trainingReadiness,
            trainingLoadReadinessEverydayHr = projectionForEveryday.trainingLoadReadiness,
            trainingReadinessEverydayHr = projectionForEveryday.trainingReadiness,
            vo2Max = vo2MaxResolution.vo2Max,
            vo2MaxSource = vo2MaxResolution.source,
        )
    }

    private fun resolveReadinessProjections(
        withFatigue: DailySummary,
        inputs: Inputs,
    ): Pair<TrainingReadinessProjection, TrainingReadinessProjection> {
        val config = inputs.context.prefs.appliedTrainingReadinessConfig()
        val projectionForWorkout = computeTrainingReadiness.compute(
            restoration = withFatigue.sRest,
            sleepScore = withFatigue.sleepScore,
            loadScore = withFatigue.loadScoreWorkoutOnly,
            legacyReadiness = withFatigue.readinessWorkoutOnly,
            residualFatigue = withFatigue.residualFatigue,
            recoveryFlags = withFatigue.recoveryFlags,
            config = config,
        )
        val projectionForEveryday = computeTrainingReadiness.compute(
            restoration = withFatigue.sRest,
            sleepScore = withFatigue.sleepScore,
            loadScore = withFatigue.loadScoreEverydayHr,
            legacyReadiness = withFatigue.readinessEverydayHr,
            residualFatigue = withFatigue.residualFatigue,
            recoveryFlags = withFatigue.recoveryFlags,
            config = config,
        )
        require(projectionForWorkout.acuteLoadRecovery == projectionForEveryday.acuteLoadRecovery) {
            "Acute load recovery must match between load variants"
        }
        return projectionForWorkout to projectionForEveryday
    }

    private suspend fun resolveVo2Max(
        inputs: Inputs,
        isCalibrated: Boolean,
        hrvMuMssd: Float?,
    ): Vo2MaxResolution {
        val prefs = inputs.context.prefs
        val (estimate, source) =
            when (prefs.vo2MaxEstimationMethod) {
                Vo2MaxEstimationMethod.HR_RATIO ->
                    vo2MaxDependencies.uthCalculator.estimate(
                        hrMax = inputs.context.initialBaselines.hrMax,
                        rhrBaselineBpm = inputs.context.initialBaselines.rhrBaselineValue,
                        isCalibrating = !isCalibrated,
                    ) to Vo2MaxSourceResolver.SOURCE_ESTIMATED_UTH
                // Calibration semantics: `isCalibrated` is passed DIRECTLY here (guard inside the
                // calculator is `if (!isCalibrated) return null`). The Uth calculator above keeps its
                // existing `isCalibrating` contract, so its call site inverts (`!isCalibrated`). Do
                // not "unify" the two call sites — that is what would introduce an inversion bug.
                Vo2MaxEstimationMethod.MATERKO_ADAPTED ->
                    vo2MaxDependencies.materkoAdaptedCalculator.estimate(
                        rhrBaselineBpm = inputs.context.initialBaselines.rhrBaselineValue,
                        hrvMuMssd = hrvMuMssd,
                        isCalibrated = isCalibrated,
                    ) to Vo2MaxSourceResolver.SOURCE_ESTIMATED_MATERKO_ADAPTED
            }
        val thirtyDaysMs = TimeUnit.DAYS.toMillis(30)
        val wearableLookbackMs = inputs.context.nextDayMidnightMs - thirtyDaysMs
        val wearableVo2Max = resolveWearableVo2Max(inputs, wearableLookbackMs)
        return vo2MaxDependencies.sourceResolver.resolve(
            mode = prefs.vo2MaxSourceMode,
            wearableVo2Max = wearableVo2Max,
            estimatedVo2Max = estimate,
            estimatedSource = source,
        )
    }

    /**
     * PERF: prefers the prefetched-once [Inputs.vo2MaxContext] over a per-day DB query when a
     * multi-day walk-forward is running (see [WalkForwardVo2MaxContext]); falls back to
     * [BodyMetricsDataLoader.loadLatestVo2Max] for the single-day case (context null).
     */
    private suspend fun resolveWearableVo2Max(inputs: Inputs, wearableLookbackMs: Long): Float? {
        val context = inputs.vo2MaxContext
        return if (context != null) {
            context.vo2MaxByTimestampMs
                .lowerEntry(Vo2MaxKey(inputs.context.nextDayMidnightMs, ""))
                ?.takeIf { it.key.timestampMs >= wearableLookbackMs }
                ?.value
        } else {
            bodyMetricsDataLoader
                .loadLatestVo2Max(wearableLookbackMs, inputs.context.nextDayMidnightMs)
                ?.vo2Max
        }
    }

    private suspend fun resolveScoredSummary(
        base: ReadinessBaseInputs,
        inputs: Inputs,
        isCalibrated: Boolean,
    ): DailySummary =
        if (!isCalibrated) {
            val calibHrvBaseline =
                baselineComputer.computeHrvBaselineBetween(
                    fromMs = inputs.context.dayMidnightMs,
                    toMs = inputs.context.nextDayMidnightMs,
                    hrvBaselineOverride = inputs.context.prefs.hrvBaselineOverride,
                    zoneId = inputs.context.zoneId,
                    sleepDayPolicy = inputs.context.sleepDayPolicy,
                    prefetchedSessions = inputs.baselineContext?.sessions,
                    baselineContext = inputs.baselineContext,
                    sourceGen = inputs.context.runContext.sourceGeneration,
                    snapshotId = inputs.context.runContext.scoringSnapshotId,
                )
            readinessSummaryCoordinator.computeUncalibratedSummary(
                base = base,
                calibHrvBaseline = calibHrvBaseline,
                rhrBaselineValue = inputs.context.initialBaselines.rhrBaselineValue,
                prefs = inputs.context.prefs,
            )
        } else {
            readinessSummaryCoordinator.computeCalibratedSummary(
                base = base,
                context =
                    CalibratedScoringContext(
                        targetDate = inputs.context.targetDate,
                        zoneId = inputs.context.zoneId,
                        nextDayMidnightMs = inputs.context.nextDayMidnightMs,
                        dailyTrimpRaw = inputs.dailyTrimpRaw,
                        trimpEverydayHr = inputs.trimpEverydayHr,
                        initialBaselines = inputs.context.initialBaselines,
                        scoringConfig = inputs.context.scoringConfig,
                        prefs = inputs.context.prefs,
                        sleepDayPolicy = inputs.context.sleepDayPolicy,
                        trimpContext = inputs.trimpContext,
                        baselineContext = inputs.baselineContext,
                        runContext = inputs.context.runContext,
                    ),
            )
        }
}
