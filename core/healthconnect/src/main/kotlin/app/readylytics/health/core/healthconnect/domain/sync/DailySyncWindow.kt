package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.ScoreInvalidation
import app.readylytics.health.core.model.domain.sync.ScoringRunContext
import app.readylytics.health.core.model.domain.util.RetentionBounds
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The day range and ingest bounds of one daily sync. */
internal data class DailySyncWindow(
    val windowDays: Int,
    val today: LocalDate,
    val zoneId: ZoneId,
    val inlineFloor: LocalDate,
    val outOfWindowAffected: List<LocalDate>,
    val requiresHistoricalResync: Boolean,
    val oldestTargetDay: LocalDate,
    val ingestStart: Instant,
    val todayMidnight: Instant,
    val windowEnd: Instant,
) {
    companion object {
        fun plan(
            windowDays: Int,
            affectedDates: Set<LocalDate>,
            prefs: UserPreferences,
            runContext: ScoringRunContext,
        ): DailySyncWindow {
            val today = runContext.today
            val zoneId = runContext.zoneId
            val standardOldest = today.minusDays((windowDays - 1).coerceAtLeast(0).toLong())
            val inlineFloor = today.minusDays(MAX_INLINE_RECOMPUTE_DAYS.toLong())
            val outOfWindowAffected = affectedDates.filter { it.isBefore(standardOldest) }
            val requiresHistoricalResync = outOfWindowAffected.any { it.isBefore(inlineFloor) }
            val oldestTargetDay =
                if (requiresHistoricalResync) {
                    standardOldest
                } else {
                    resolveInlineOldestTargetDay(outOfWindowAffected, standardOldest, today, prefs)
                }
            return DailySyncWindow(
                windowDays = windowDays,
                today = today,
                zoneId = zoneId,
                inlineFloor = inlineFloor,
                outOfWindowAffected = outOfWindowAffected,
                requiresHistoricalResync = requiresHistoricalResync,
                oldestTargetDay = oldestTargetDay,
                // Overnight sleep sessions cross midnight: a session ending inside the
                // recompute range may begin the previous evening. Reach the raw-sample fetch
                // back one extra day from the earliest target day so pre-midnight HR/HRV
                // samples of the earliest in-range night are captured.
                ingestStart = oldestTargetDay.minusDays(1).atStartOfDay(zoneId).toInstant(),
                todayMidnight = today.atStartOfDay(zoneId).toInstant(),
                windowEnd = today.plusDays(1).atStartOfDay(zoneId).toInstant(),
            )
        }

        /**
         * Task 5: the earliest day the inline (non-escalated) walk-forward must recompute, widened
         * so it also satisfies [ScoreInvalidation.exampleFanOutRange]'s dependency -- a corrected or
         * deleted workout on [outOfWindowAffected] can change which past workouts are eligible as
         * recommendation examples for [ScoreInvalidation.EXAMPLE_SELECTION_LOOKBACK_DAYS] days after
         * it. The naive floor (earliest out-of-window affected day, absorbed contiguously through
         * [today] by this method's caller) already happens to satisfy that dependency today, since
         * this walk-forward always recomputes through `today` and the fan-out's own end is capped at
         * `today` too -- but that coverage was previously an *unwritten* invariant of this date
         * arithmetic, silently broken by any future change that narrows it. Routing the floor through
         * the shared, tested [ScoreInvalidation] utility instead makes the dependency explicit and
         * `merge`s in the wider of the two (never narrower, per [ScoreInvalidation.merge]) so a
         * regression here fails the exact-range assertions in `DailySyncUseCaseTest` instead of
         * silently letting recommendation examples go stale.
         */
        private fun resolveInlineOldestTargetDay(
            outOfWindowAffected: List<LocalDate>,
            standardOldest: LocalDate,
            today: LocalDate,
            prefs: UserPreferences,
        ): LocalDate {
            val naiveOldest = outOfWindowAffected.minOrNull() ?: return standardOldest
            val retentionStart = RetentionBounds.resolveResyncStartDate(prefs, today)
            val exampleFanOut =
                ScoreInvalidation.merge(
                    outOfWindowAffected.map { ScoreInvalidation.exampleFanOutRange(it, today, retentionStart) },
                )
            return ScoreInvalidation
                .merge(ScoreInvalidation.AffectedRange(naiveOldest, today), exampleFanOut)
                ?.start
                ?: naiveOldest
        }
    }
}
