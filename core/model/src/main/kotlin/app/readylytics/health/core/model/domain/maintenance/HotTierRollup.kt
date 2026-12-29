package app.readylytics.health.core.model.domain.maintenance

import app.readylytics.health.core.model.domain.sync.ScoreInvalidation

interface HotTierRollup {
    /**
     * Folds raw heart-rate samples older than [cutoffMs] into minute buckets and deletes the raw
     * rows. Returns the dates it touched, or null.
     */
    suspend fun rollupExpiredHotTier(cutoffMs: Long): ScoreInvalidation.AffectedRange?
}
