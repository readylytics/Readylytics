package app.readylytics.health.core.scoring.domain.dailysummary

import app.readylytics.health.core.model.domain.repository.WalkForwardContexts
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.model.domain.util.SyncStep
import app.readylytics.health.core.model.domain.util.timedScoringStep
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Logs how long the parts of scoring [day] take, when the run asked for it. */
internal class DayStepTimer(
    day: LocalDate,
    runContext: ScoringRunContext,
    contexts: WalkForwardContexts,
) {
    @PublishedApi
    internal val dayOffset = ChronoUnit.DAYS.between(runContext.today, day).toInt()

    @PublishedApi
    internal val enabled = contexts.logStepTimings

    inline fun <T> timed(
        step: SyncStep,
        block: () -> T,
    ): T = timedScoringStep(COMPONENT, step, dayOffset, enabled, block = block)

    @PublishedApi
    internal companion object {
        const val COMPONENT = "DayAssembler"
    }
}
