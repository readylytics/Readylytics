package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity
import app.readylytics.health.core.model.domain.sync.ResyncCheckpoint
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScanIdentity
import app.readylytics.health.core.model.domain.sync.ScanStagingStore
import java.time.LocalDate

internal data class ResumePageTokens(
    val shouldPersist: Boolean,
    val hr: String?,
    val hrv: String?,
)

internal suspend fun ScanStagingStore.resolveResumePageTokens(
    checkpoint: ResyncCheckpoint?,
    runIdentity: HistoricalRunIdentity,
    chunkStart: LocalDate,
    effectiveChunkDays: Int,
    defaultChunkDays: Int,
): ResumePageTokens {
    val resumingThisChunk =
        checkpoint?.phase == ResyncPhase.INGEST &&
            checkpoint.nextDate == chunkStart &&
            checkpoint.runIdentity?.runId == runIdentity.runId &&
            effectiveChunkDays == (checkpoint.chunkDaysOverride ?: defaultChunkDays)
    val checkpointHrToken = if (resumingThisChunk) checkpoint.hrPageToken else null
    val checkpointHrvToken = if (resumingThisChunk) checkpoint.hrvPageToken else null
    val scan = ScanIdentities.historical(runIdentity.runId, chunkStart)
    val hrToken = resumablePageToken(scan, HealthDataType.HEART_RATE, checkpointHrToken)
    val hrvToken = resumablePageToken(scan, HealthDataType.HRV, checkpointHrvToken)
    return ResumePageTokens(
        shouldPersist = resumingThisChunk &&
            (checkpointHrToken != hrToken || checkpointHrvToken != hrvToken),
        hr = hrToken,
        hrv = hrvToken,
    )
}

private suspend fun ScanStagingStore.resumablePageToken(
    scan: ScanIdentity,
    type: HealthDataType,
    token: String?,
): String? =
    token?.takeIf {
        stateOf(scan, type) != null && stagedCount(scan, type) > 0
    }
