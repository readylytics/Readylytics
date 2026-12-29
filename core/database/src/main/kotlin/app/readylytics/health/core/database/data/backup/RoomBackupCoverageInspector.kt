package app.readylytics.health.core.database.data.backup

import app.readylytics.health.core.database.data.mapper.WorkoutRecommendationCodec
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.model.domain.backup.BackupCoverageInspector
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomBackupCoverageInspector
    @Inject
    constructor(
        private val dailySummaryDao: DailySummaryDao,
    ) : BackupCoverageInspector {
        override suspend fun lacksWorkoutRecommendations(sinceMs: Long?): Boolean {
            val summaries = sinceMs?.let { dailySummaryDao.getSince(it) } ?: dailySummaryDao.getAllSummaries()
            return summaries.isNotEmpty() &&
                summaries.none { WorkoutRecommendationCodec.decode(it.workoutRecommendationJson) != null }
        }
    }
