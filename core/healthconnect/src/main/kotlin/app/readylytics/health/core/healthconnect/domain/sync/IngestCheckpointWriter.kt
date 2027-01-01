package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.sync.ResyncCheckpoint
import app.readylytics.health.core.model.domain.sync.ResyncCheckpointStore
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import java.time.LocalDate

/** Saves how far the chunked ingest got, so an interrupted run continues from there. */
internal class IngestCheckpointWriter(
    private val store: ResyncCheckpointStore,
) {
    /** The chunk at [chunkStart] is unfinished; the page tokens tell how much of it was read. */
    suspend fun saveProgress(
        context: IngestPhaseContext,
        chunkStart: LocalDate,
        chunkOverride: Int?,
        completedTypes: Set<HealthDataType>,
        hrToken: String? = null,
        hrvToken: String? = null,
    ) {
        store.save(
            context
                .checkpointAt(ResyncPhase.INGEST, chunkStart, completedTypes)
                .copy(chunkDaysOverride = chunkOverride, hrPageToken = hrToken, hrvPageToken = hrvToken),
        )
    }

    /** Everything before [chunkEndExclusive] is loaded; after the last chunk, pruning is next. */
    suspend fun saveCompleted(
        context: IngestPhaseContext,
        chunkEndExclusive: LocalDate,
        completedTypes: Set<HealthDataType>,
        nextChunkDays: Int,
    ) {
        store.save(
            if (chunkEndExclusive.isAfter(context.endDate)) {
                context.checkpointAt(ResyncPhase.PRUNE, context.startDate, completedTypes)
            } else {
                context
                    .checkpointAt(ResyncPhase.INGEST, chunkEndExclusive, completedTypes)
                    .copy(chunkDaysOverride = nextChunkDays.takeIf { it != context.chunkDays })
            },
        )
    }

    private fun IngestPhaseContext.checkpointAt(
        phase: ResyncPhase,
        nextDate: LocalDate,
        completedTypes: Set<HealthDataType>,
    ) = ResyncCheckpoint(
        startDate = startDate,
        endDate = endDate,
        phase = phase,
        nextDate = nextDate,
        selectionHash = selectionHash,
        baselineChangeTokens = baselineChangeTokens,
        baselineIntervalTokens = intervalTokens.baseline,
        completedIntervalTypes = intervalTokens.completed,
        completedTypes = completedTypes,
        runIdentity = runIdentity,
    )
}
