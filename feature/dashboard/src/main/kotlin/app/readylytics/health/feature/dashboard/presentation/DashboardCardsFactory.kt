package app.readylytics.health.feature.dashboard.presentation

import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.DomainError
import app.readylytics.health.core.model.domain.model.HeartRateDaySummary
import app.readylytics.health.core.model.domain.model.LoadSourceSelector
import app.readylytics.health.core.model.domain.model.Result
import app.readylytics.health.core.model.domain.model.SleepSessionSummary
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.scoring.domain.dashboard.BuildMetricHistoriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricHistory
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import app.readylytics.health.core.ui.components.metriccard.toCardHistories
import app.readylytics.health.feature.dashboard.usecase.LiveResidualFatigue
import app.readylytics.health.feature.dashboard.usecase.endingOnLiveResidualFatigue
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DashboardCardsFactory
    @Inject
    constructor(
        private val factory: DashboardMetricPresentationFactory,
        private val buildMetricHistories: BuildMetricHistoriesUseCase,
    ) {
        data class DashboardCards(
            val cardDataMap: Map<CardId, UniversalMetricPresentation>,
            val rasDailyBreakdown: List<Pair<String, Float>>,
            val histories: Map<CardId, UniversalMetricHistory> = emptyMap(),
        )

        fun build(
            summary: DailySummary?,
            prefs: UserPreferences,
            date: LocalDate,
            lastSleepSession: SleepSessionSummary?,
            rasSummaries: List<DailySummary>,
            circadianResult: CircadianConsistencyResult? = null,
            heartRateSummary: HeartRateDaySummary? = null,
            todayStrainIncrease: Float? = null,
            todayRasIncrease: Float? = null,
            bodyTempBaseline: Float? = null,
            liveResidualFatigue: LiveResidualFatigue = LiveResidualFatigue.NotApplicable,
        ): Result<DashboardCards> =
            try {
                val cardDataMap =
                    factory.build(
                        summary,
                        prefs,
                        lastSleepSession,
                        circadianResult,
                        heartRateSummary,
                        todayStrainIncrease,
                        todayRasIncrease,
                        bodyTempBaseline,
                        liveResidualFatigue,
                    )
                val rasDailyBreakdown = buildRasBreakdown(date, rasSummaries, prefs)

                val histories =
                    buildMetricHistories(date, rasSummaries, prefs, bodyTempBaseline)
                        .endingOnLiveResidualFatigue(liveResidualFatigue)
                        .toCardHistories()

                Result.success(DashboardCards(cardDataMap, rasDailyBreakdown, histories))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logE("DashboardCardsFactory", e) { "Failed to build dashboard data" }
                Result.failure(DomainError.CardGenerationError)
            }

        private fun buildRasBreakdown(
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
    }
