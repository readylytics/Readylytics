package app.readylytics.health.feature.workouts

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailyMetrics
import app.readylytics.health.core.model.domain.model.DailyMetricsMapper
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.model.domain.util.toLocalDateIn
import app.readylytics.health.core.model.domain.workouts.FatigueCurvePoint
import app.readylytics.health.core.model.domain.workouts.FatigueCurveRange
import app.readylytics.health.core.scoring.domain.cardio.TrainingStressBalanceCalculator
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.calculateDailyStrainIncrease
import app.readylytics.health.core.scoring.domain.workouts.weekly.WeeklyTrainingStats
import app.readylytics.health.core.ui.common.TimeRange
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class CombinedParams(
    val range: TimeRange,
    val date: LocalDate,
    val page: Int,
    val fatigueRange: FatigueCurveRange = FatigueCurveRange.ONE_DAY,
)

internal data class WorkoutsRangeWindow(
    val displayStartDate: LocalDate,
    val displayFromMs: Long,
    val fetchFromMs: Long,
    val selectedMidnightMs: Long,
    val selectedDayEndMs: Long,
    val rasFromMs: Long,
)

internal fun resolveWorkoutsRangeWindow(
    range: TimeRange,
    selectedDate: LocalDate,
    zoneId: ZoneId,
): WorkoutsRangeWindow {
    val displayStartDate = selectedDate.minusDays(range.days.toLong() - 1)
    return WorkoutsRangeWindow(
        displayStartDate = displayStartDate,
        displayFromMs = displayStartDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
        fetchFromMs =
            displayStartDate
                .minusDays(ScoringConstants.LOAD_LOOKBACK_DAYS)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli(),
        selectedMidnightMs = selectedDate.atStartOfDay(zoneId).toInstant().toEpochMilli(),
        selectedDayEndMs =
            selectedDate
                .plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli(),
        rasFromMs =
            selectedDate
                .minusDays(6)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli(),
    )
}

internal suspend fun resolveEarliestLocalDate(
    prefs: UserPreferences,
    trimpSummaries: List<DailySummary>,
    zoneId: ZoneId,
    getEarliestWorkoutTimestamp: suspend () -> Long?,
): LocalDate? =
    when (prefs.strainLoadSourceMode) {
        LoadSourceMode.WORKOUT_ONLY ->
            getEarliestWorkoutTimestamp()?.toLocalDateIn(zoneId)
        LoadSourceMode.EVERYDAY_HEART_RATE ->
            LoadSourceSelector.selectEarliestDataDate(trimpSummaries)
    }

internal fun buildRasBreakdown(
    endDate: LocalDate,
    summaries: List<DailySummary>,
    prefs: UserPreferences,
): List<Pair<String, Float>> {
    val fmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault())
    return (6 downTo 0).map { daysBack ->
        val day = endDate.minusDays(daysBack.toLong())
        val entry = summaries.firstOrNull { it.date == day }
        val ras = entry?.let { LoadSourceSelector.selectDailyRas(it, prefs.rasSourceMode) }
        day.format(fmt) to (ras ?: 0f)
    }
}

/** Inputs for [buildWorkoutsState]. Bundled rather than passed as 14 positional parameters:
 *  the function is a wide UI-state assembler, and a record keeps the call sites readable and
 *  keeps detekt's LongParameterList/LongMethod honest about real complexity. */
internal data class WorkoutsStateInputs(
    val scoringCalculator: ScoringCalculator,
    val trainingStressBalanceCalculator: TrainingStressBalanceCalculator,
    val latestSummary: DailySummary?,
    val trimpSummaries: List<DailySummary>,
    val rasSummaries: List<DailySummary>,
    val prefs: UserPreferences,
    val range: TimeRange,
    val selectedDate: LocalDate,
    val zoneId: ZoneId,
    val recentWorkouts: List<WorkoutDisplayItem>,
    val currentPage: Int,
    val totalPages: Int,
    val earliestLocalDate: LocalDate?,
    val workoutOnlyGains: List<Float> = emptyList(),
    val todayStrainIncrease: Float? = null,
    val weeklyTraining: WeeklyTrainingStats? = null,
    val hasDistancePermission: Boolean = true,
    val residualFatigueCurve: List<FatigueCurvePoint> = emptyList(),
    val selectedFatigueRange: FatigueCurveRange = FatigueCurveRange.ONE_DAY,
    val cardHistories: Map<CardId, UniversalMetricHistory> = emptyMap(),
)

internal fun buildWorkoutsState(inputs: WorkoutsStateInputs): WorkoutsUiState =
    with(inputs) {
        val ctx =
            buildRangeContext(
                scoringCalculator = scoringCalculator,
                trimpSummaries = trimpSummaries,
                prefs = prefs,
                range = range,
                selectedDate = selectedDate,
                zoneId = zoneId,
            )

        val (dailyTrimp, dailyStrainRatio, dailyTsb) =
            buildDailySeries(
                calculators = WorkoutsScoringCalculators(scoringCalculator, trainingStressBalanceCalculator),
                ctx = ctx,
                earliestLocalDate = earliestLocalDate,
                zoneId = zoneId,
            )

        val series =
            buildPaddedSeries(
                dailyTrimp = dailyTrimp,
                dailyStrainRatio = dailyStrainRatio,
                dailyTsb = dailyTsb,
                range = range,
                displayStartDayDate = ctx.displayStartDayDate,
                selectedDate = selectedDate,
            )

        val yesterdayMetrics =
            rasSummaries
                .firstOrNull { it.date == selectedDate.minusDays(1) }
                ?.let { DailyMetricsMapper.toMetrics(it, prefs) }
        val dataTenureDaysForDate =
            earliestLocalDate
                ?.let { ChronoUnit.DAYS.between(it, selectedDate).toInt() + 1 }
                ?: 0

        val resolvedTodayStrainIncrease =
            resolveTodayStrainIncrease(
                todayStrainIncrease = todayStrainIncrease,
                scoringCalculator = scoringCalculator,
                prefs = prefs,
                ctx = ctx,
                selectedDate = selectedDate,
                dataTenureDaysForDate = dataTenureDaysForDate,
                workoutOnlyGains = workoutOnlyGains,
            )

        assembleWorkoutsUiState(
            inputs = inputs,
            series = series,
            displayStartDayMs = ctx.displayStartDayMs,
            yesterdayMetrics = yesterdayMetrics,
            resolvedTodayStrainIncrease = resolvedTodayStrainIncrease,
        )
    }

/** Today's strain increase, falling back to a per-load-source computation when the caller
 *  did not supply one. Extracted verbatim from buildWorkoutsState; no expression changed. */
private fun resolveTodayStrainIncrease(
    todayStrainIncrease: Float?,
    scoringCalculator: ScoringCalculator,
    prefs: UserPreferences,
    ctx: RangeContext,
    selectedDate: LocalDate,
    dataTenureDaysForDate: Int,
    workoutOnlyGains: List<Float>,
): Float? =
    todayStrainIncrease ?: run {
        when (prefs.strainLoadSourceMode) {
            LoadSourceMode.WORKOUT_ONLY -> {
                calculateDailyStrainIncrease(
                    dataTenureDays = dataTenureDaysForDate,
                    loadSourceMode = prefs.strainLoadSourceMode,
                    workoutOnlyGains = workoutOnlyGains,
                    strainRatioWithDay = null,
                    strainRatioWithoutDay = null,
                )
            }

            LoadSourceMode.EVERYDAY_HEART_RATE -> {
                val trimpByDateWithout =
                    ctx.trimpByDate.toMutableMap().apply { put(selectedDate, 0f) }
                val ctlWith =
                    ctx.ctlSeries[selectedDate] ?: 0f
                val atlWith =
                    ctx.atlSeries[selectedDate] ?: 0f
                val strainRatioWithDay =
                    scoringCalculator.computeStrainRatio(atlWith, ctlWith)
                val ctlWithout =
                    scoringCalculator.computeCtlEmaWithDecay(trimpByDateWithout, selectedDate)
                val atlWithout =
                    scoringCalculator.computeAtlEmaWithDecay(trimpByDateWithout, selectedDate)
                val strainRatioWithoutDay =
                    scoringCalculator.computeStrainRatio(atlWithout, ctlWithout)
                calculateDailyStrainIncrease(
                    dataTenureDays = dataTenureDaysForDate,
                    loadSourceMode = prefs.strainLoadSourceMode,
                    workoutOnlyGains = emptyList(),
                    strainRatioWithDay = strainRatioWithDay,
                    strainRatioWithoutDay = strainRatioWithoutDay,
                )
            }
        }
    }

/** Final [WorkoutsUiState] assembly. Extracted verbatim from buildWorkoutsState; no
 *  expression changed. */
private fun assembleWorkoutsUiState(
    inputs: WorkoutsStateInputs,
    series: PaddedSeries,
    displayStartDayMs: Long,
    yesterdayMetrics: DailyMetrics?,
    resolvedTodayStrainIncrease: Float?,
): WorkoutsUiState =
    with(inputs) {
        WorkoutsUiState(
            latestSummary = latestSummary,
            latestMetrics = latestSummary?.let { DailyMetricsMapper.toMetrics(it, prefs) },
            dailyTrimp = series.paddedTrimp,
            dailyStrainRatio = series.paddedStrain,
            dailyTsb = series.paddedTsb,
            recentWorkouts = recentWorkouts,
            selectedRange = range,
            selectedDate = selectedDate,
            rangeStartMs = displayStartDayMs,
            rasDailyBreakdown = buildRasBreakdown(selectedDate, rasSummaries, prefs),
            todayRasScore =
                latestSummary?.let {
                    LoadSourceSelector.selectDailyRas(
                        it,
                        prefs.rasSourceMode,
                    )
                },
            currentPage = currentPage,
            totalPages = totalPages,
            yesterdayStrainRatio = yesterdayMetrics?.strainRatioRaw,
            yesterdayReadiness = yesterdayMetrics?.readinessRounded?.toFloat(),
            todayStrainIncrease = resolvedTodayStrainIncrease,
            todayTsb =
                latestSummary?.let {
                    inputs.trainingStressBalanceCalculator.calculate(it.ctlWorkoutOnly, it.atlWorkoutOnly)?.value
                },
            weeklyTraining = weeklyTraining,
            unitSystem = prefs.unitSystem,
            hasDistancePermission = hasDistancePermission,
            trimpPeriodSummary = series.trimpSummary,
            strainRatioPeriodSummary = series.strainSummary,
            residualFatigueCurve = residualFatigueCurve,
            selectedFatigueRange = selectedFatigueRange,
            zoneId = zoneId,
            cardHistories = cardHistories,
        )
    }
