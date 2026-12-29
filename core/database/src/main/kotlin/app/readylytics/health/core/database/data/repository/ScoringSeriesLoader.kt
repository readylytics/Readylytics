package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.WorkoutDao
import app.readylytics.health.core.model.domain.model.TimestampedTrimp
import app.readylytics.health.core.model.domain.repository.DailyRasValues
import app.readylytics.health.core.model.domain.repository.ScoringSeriesSource
import app.readylytics.health.core.model.domain.util.toLocalDateIn
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScoringSeriesLoader
    @Inject
    constructor(
        private val workoutDao: WorkoutDao,
        private val dailySummaryDao: DailySummaryDao,
    ) : ScoringSeriesSource {
        override suspend fun loadPreviousDaysRas(
            previousDaysMs: List<Long>,
            zoneId: ZoneId,
        ): List<DailyRasValues> =
            dailySummaryDao.getByDates(previousDaysMs).map { summary ->
                DailyRasValues(
                    date = summary.dateMidnightMs.toLocalDateIn(zoneId),
                    rasWorkoutOnly = summary.rasWorkoutOnly,
                    rasEverydayHr = summary.rasEverydayHr,
                )
            }

        override suspend fun loadWorkoutTrimpPoints(fromMs: Long, toMs: Long): List<TimestampedTrimp> =
            workoutDao.getTrimpPoints(fromMs, toMs)

        override suspend fun loadEverydayTrimpPoints(fromMs: Long, toMs: Long): List<TimestampedTrimp> =
            dailySummaryDao.getEverydayTrimpPoints(fromMs, toMs)

        override suspend fun loadTrackingStartDate(
            zoneId: ZoneId,
            satisfiedBefore: LocalDate?,
        ): LocalDate? {
            val summaryStart = dailySummaryDao.getEarliestDateMs()?.toLocalDateIn(zoneId)
            if (summaryStart != null && satisfiedBefore != null && !summaryStart.isAfter(satisfiedBefore)) {
                return summaryStart
            }
            val workoutStart = workoutDao.getEarliestWorkoutTimestamp()?.toLocalDateIn(zoneId)
            return listOfNotNull(summaryStart, workoutStart).minOrNull()
        }
    }
