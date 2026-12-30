package app.readylytics.health.core.model.domain.crashreport

import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation

/** Best effort: a failure to record never affects the recompute itself. */
interface RecalcDiagnosticRecorder {
    /** [resolveRange] is only invoked for unexpected triggers. */
    suspend fun recordIfLarge(
        trigger: RecalcTrigger,
        triggerDetail: String?,
        recomputeOnly: Boolean,
        resolveRange: suspend () -> ScoreInvalidation.AffectedRange?,
    )
}
