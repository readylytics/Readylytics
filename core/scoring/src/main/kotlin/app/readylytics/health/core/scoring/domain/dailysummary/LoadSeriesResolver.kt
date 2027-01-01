package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import app.readylytics.health.core.model.domain.repository.WalkForwardTrimpContext
import app.readylytics.health.core.model.domain.scoring.ScoringConstants
import app.readylytics.health.core.scoring.domain.scoring.BuildLoadSeriesUseCase
import app.readylytics.health.core.scoring.domain.scoring.TrimpDateBucketer
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One day's load-series question. [dailyTrimp] and [everydayTrimp] are the target day's own values
 * and always replace whatever is stored for that day.
 */
data class LoadSeriesRequest(
    val targetDate: LocalDate,
    val zoneId: ZoneId,
    val nextDayMidnightMs: Long,
    val dailyTrimp: Float,
    val everydayTrimp: Float,
    val trimpContext: WalkForwardTrimpContext?,
)

/**
 * Resolves the TRIMP history a day's ATL/CTL/load score needs and hands it to
 * [BuildLoadSeriesUseCase]. Shared by the daily readiness pass and the morning recommendation. The
 * daily pass asks twice: with the day's real TRIMP for the stored load metrics, and with zero for
 * the load as it stood on waking, which Readiness uses. The recommendation only asks for the latter.
 */
@Singleton
class LoadSeriesResolver
    @Inject
    constructor(
        private val seriesLoader: ScoringSeriesSource,
        private val buildLoadSeriesUseCase: BuildLoadSeriesUseCase,
    ) {
        suspend fun resolve(request: LoadSeriesRequest): BuildLoadSeriesUseCase.LoadSeriesResult {
            val fromDate = request.targetDate.minusDays(ScoringConstants.LOAD_LOOKBACK_DAYS)
            val fromMs = fromDate.atStartOfDay(request.zoneId).toInstant().toEpochMilli()
            val dailyTrimpByDate =
                request.trimpContext?.dailyTrimpByDate?.subMap(fromDate, true, request.targetDate, true)
                    ?: TrimpDateBucketer.bucket(
                        seriesLoader.loadWorkoutTrimpPoints(fromMs, request.nextDayMidnightMs),
                        request.zoneId,
                    )
            val everydayTrimpByDate =
                request.trimpContext?.everydayTrimpByDate?.subMap(fromDate, true, request.targetDate, true)
                    ?: TrimpDateBucketer.bucket(
                        seriesLoader.loadEverydayTrimpPoints(fromMs, request.nextDayMidnightMs),
                        request.zoneId,
                    )
            // `+` copies, so the shared walk-forward context is never written through its subMap view.
            return buildLoadSeriesUseCase.execute(
                request.targetDate,
                dailyTrimpByDate + (request.targetDate to request.dailyTrimp),
                everydayTrimpByDate + (request.targetDate to request.everydayTrimp),
                resolveTrackingStart(request),
            )
        }

        /**
         * First-data day for the minimum-history guard. A walk-forward context carries it (a null
         * there definitively means "no data yet", so it is never re-queried per day); the
         * single-day path queries, skipping the workout lookup once the summary date alone proves
         * the guard satisfied.
         */
        private suspend fun resolveTrackingStart(request: LoadSeriesRequest): LocalDate? {
            val trimpContext = request.trimpContext
            if (trimpContext != null) return trimpContext.trackingStartDate
            return seriesLoader.loadTrackingStartDate(
                request.zoneId,
                satisfiedBefore = request.targetDate.minusDays(ScoringConstants.Strain.MIN_HISTORY_DAYS_FOR_LOAD - 1L),
            )
        }
    }
