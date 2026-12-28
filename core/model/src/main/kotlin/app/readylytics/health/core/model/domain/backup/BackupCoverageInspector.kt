package app.readylytics.health.core.model.domain.backup

/** Answers whether restored data predates a feature that needs a local recompute. */
interface BackupCoverageInspector {
    /**
     * True when there are daily summaries since [sinceMs] (all of them when null) and not one
     * carries a readable workout recommendation.
     */
    suspend fun lacksWorkoutRecommendations(sinceMs: Long?): Boolean
}
