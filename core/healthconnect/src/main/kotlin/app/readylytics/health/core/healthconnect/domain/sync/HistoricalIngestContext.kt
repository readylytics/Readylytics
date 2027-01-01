package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity
import app.readylytics.health.core.model.domain.sync.ResyncCheckpoint
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class IngestPhaseContext(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val zoneId: ZoneId,
    val prefs: UserPreferences,
    val chunkDays: Int,
    val totalChunks: Int,
    val reconcileStartMs: Long,
    val reconcileEndMs: Long,
    val selectionHash: String,
    val baselineChangeTokens: Map<HealthDataType, String>,
    val intervalTokens: IntervalTokenProgress = IntervalTokenProgress(),
    val initialCompletedTypes: Set<HealthDataType>,
    val runIdentity: HistoricalRunIdentity,
    val checkpoint: ResyncCheckpoint?,
    val skipIngestAndPrune: Boolean,
)

data class IngestPhaseOutcome(
    val intervalTokens: IntervalTokenProgress = IntervalTokenProgress(),
    val earliestDeletionDate: LocalDate?,
    val completedTypes: Set<HealthDataType>,
    val hrBeforePrune: Int,
    val hrvBeforePrune: Int,
    val sleepBeforePrune: Int,
    val workoutBeforePrune: Int,
)

/**
 * Chunks of the planned size that are complete once everything before [date] is loaded. Counted by
 * date, because a timeout splits a chunk into more requests than were planned.
 */
internal fun IngestPhaseContext.chunksCompletedBefore(date: LocalDate): Int =
    if (date.isAfter(endDate)) {
        totalChunks
    } else {
        (ChronoUnit.DAYS.between(startDate, date) / chunkDays).toInt().coerceIn(0, totalChunks)
    }

/** Grows back in steps: after a timeout, the next days are usually as dense as the last ones. */
internal fun IngestPhaseContext.grownChunkDays(current: Int): Int = (current * 2).coerceAtMost(chunkDays)
