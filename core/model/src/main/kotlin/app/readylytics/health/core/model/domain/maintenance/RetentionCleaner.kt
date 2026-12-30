package app.readylytics.health.core.model.domain.maintenance

import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.sync.ScoringRunContext

interface RetentionCleaner {
    /** Deletes stored health data older than [cutoffMs]. Returns the dates it touched, or null. */
    suspend fun deleteBefore(
        cutoffMs: Long,
        runContext: ScoringRunContext,
    ): ScoreInvalidation.AffectedRange?
}
