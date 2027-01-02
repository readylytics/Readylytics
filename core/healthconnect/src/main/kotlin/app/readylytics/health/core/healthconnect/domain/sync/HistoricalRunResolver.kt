package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity
import app.readylytics.health.core.model.domain.sync.ResyncCheckpoint
import app.readylytics.health.core.model.domain.sync.ResyncPhase
import app.readylytics.health.core.model.domain.sync.ScoringRunSnapshot
import java.time.LocalDate

object HistoricalRunResolver {
    /**
     * The run to execute for [requested]: [existing] when it covers the same days, a continuation of
     * it that covers the requested days when only the calendar has moved on, or else [requested].
     */
    fun resolve(
        existing: HistoricalRunIdentity?,
        requested: HistoricalRunIdentity,
    ): HistoricalRunIdentity =
        when {
            existing == null || !hasSameSettings(existing, requested) -> requested
            existing.startEpochDay == requested.startEpochDay &&
                existing.endEpochDayInclusive == requested.endEpochDayInclusive -> existing
            hasMovedForward(existing, requested) -> requested.copy(runId = existing.runId)
            else -> requested
        }

    fun resolveEffectiveCheckpoint(
        savedCheckpoint: ResyncCheckpoint?,
        runIdentity: HistoricalRunIdentity,
        isSameRun: Boolean,
        skipIngestAndPrune: Boolean,
        runStartDate: LocalDate,
    ): ResyncCheckpoint? {
        val checkpoint = savedCheckpoint ?: return null
        val savedRun = checkpoint.runIdentity
        val isUsable = skipIngestAndPrune || checkpoint.baselineChangeTokens.isNotEmpty()
        return when {
            isSameRun -> checkpoint.takeIf { isUsable }
            savedRun == null -> null
            hasSameSettings(savedRun, runIdentity) && hasMovedForward(savedRun, runIdentity) ->
                checkpoint.takeIf { isUsable }?.let { continueInLaterWindow(it, savedRun, runIdentity) }
            canPreservePhases(savedRun, runIdentity) ->
                remapCheckpointForNewSettings(checkpoint, runIdentity, runStartDate)
            else -> null
        }
    }

    /**
     * Keeps what is loaded and adds the new days. A run that had finished loading goes back to
     * [ResyncPhase.INGEST] for just those days; the later phases then cover the whole range again.
     */
    private fun continueInLaterWindow(
        checkpoint: ResyncCheckpoint,
        savedRun: HistoricalRunIdentity,
        newRun: HistoricalRunIdentity,
    ): ResyncCheckpoint {
        val newStart = LocalDate.ofEpochDay(newRun.startEpochDay)
        val firstNewDay = LocalDate.ofEpochDay(savedRun.endEpochDayInclusive + 1)
        val mustLoadNewDays =
            newRun.mode == HistoricalRunIdentity.MODE_FULL_INGEST && checkpoint.phase != ResyncPhase.INGEST
        return checkpoint.copy(
            startDate = newStart,
            endDate = LocalDate.ofEpochDay(newRun.endEpochDayInclusive),
            phase = if (mustLoadNewDays) ResyncPhase.INGEST else checkpoint.phase,
            nextDate = maxOf(newStart, if (mustLoadNewDays) firstNewDay else checkpoint.nextDate),
            runIdentity = newRun,
            // They belong to a window that ended on the old last day.
            hrPageToken = null,
            hrvPageToken = null,
        )
    }

    /**
     * WP-10 review fix: dropped the exact `sourceSelectionId` match this used to require -- a
     * source-selection change is now handled by its own narrower [remapForSourceSelectionRestart]
     * branch in [remapCheckpointForNewSettings] instead of forcing every phase back to a full
     * restart (see [affectedSourceTypes]).
     */
    private fun canPreservePhases(
        oldRun: HistoricalRunIdentity,
        newRun: HistoricalRunIdentity,
    ): Boolean =
        oldRun.protocolVersion == newRun.protocolVersion &&
            oldRun.mode == newRun.mode &&
            oldRun.startEpochDay == newRun.startEpochDay &&
            oldRun.endEpochDayInclusive == newRun.endEpochDayInclusive &&
            oldRun.zoneId == newRun.zoneId

    /** Choose the earliest invalidated phase so combined settings changes cannot skip ingestion. */
    private fun remapCheckpointForNewSettings(
        checkpoint: ResyncCheckpoint,
        runIdentity: HistoricalRunIdentity,
        runStartDate: LocalDate,
    ): ResyncCheckpoint {
        val oldSnapshot = checkpoint.runIdentity?.decodeScoringSnapshot()
        val newSnapshot = runIdentity.decodeScoringSnapshot()
        val hrZonesChanged =
            oldSnapshot == null || newSnapshot == null || hasHrZonesOrLinkPolicyChanged(oldSnapshot, newSnapshot)
        val affectedTypes =
            if (oldSnapshot != null && newSnapshot != null) {
                affectedSourceTypes(oldSnapshot, newSnapshot)
            } else {
                emptySet()
            }

        return when {
            affectedTypes.isNotEmpty() || oldSnapshot == null || newSnapshot == null ->
                remapForSourceSelectionRestart(checkpoint, runIdentity, runStartDate)
            hrZonesChanged -> remapForReconcileRestart(checkpoint, runIdentity, runStartDate)
            else -> remapForRecomputeRestart(checkpoint, runIdentity)
        }
    }

    private fun remapForReconcileRestart(
        checkpoint: ResyncCheckpoint,
        runIdentity: HistoricalRunIdentity,
        runStartDate: LocalDate,
    ): ResyncCheckpoint {
        val nextPhase =
            if (checkpoint.phase == ResyncPhase.RECONCILE || checkpoint.phase == ResyncPhase.RECOMPUTE) {
                ResyncPhase.RECONCILE
            } else {
                checkpoint.phase
            }
        return checkpoint.copy(
            phase = nextPhase,
            nextDate = if (nextPhase == ResyncPhase.RECONCILE) runStartDate else checkpoint.nextDate,
            runIdentity = runIdentity,
            selectionHash = runIdentity.scoringSnapshotId,
        )
    }

    private fun remapForRecomputeRestart(
        checkpoint: ResyncCheckpoint,
        runIdentity: HistoricalRunIdentity,
    ): ResyncCheckpoint =
        checkpoint.copy(
            nextDate = if (checkpoint.phase == ResyncPhase.RECOMPUTE) checkpoint.startDate else checkpoint.nextDate,
            runIdentity = runIdentity,
            selectionHash = runIdentity.scoringSnapshotId,
        )

    /**
     * WP-10 review fix: a device/source-selection change, including simultaneous HR-zone changes,
     * invalidates only the INGEST phase (and whatever naturally follows it: PRUNE, then RECONCILE,
     * then RECOMPUTE), rather than collapsing into the same full-restart-from-scratch path a
     * protocol-version or date-range mismatch takes. The run is rewound to [ResyncPhase.INGEST] at
     * `runStartDate` because ingestion filters records to the selected device *before persisting*
     * (`BulkWindowIngestPhase.fetchAndPersist`), so a newly selected device's
     * records were never persisted under the old selection and must be re-fetched from Health
     * Connect across the full range -- there is no per-type ingest cursor to resume mid-range from.
     *
     * Deliberately preserves, rather than resets, [ResyncCheckpoint.completedTypes] and
     * [ResyncCheckpoint.baselineChangeTokens] from the old checkpoint: unlike a full restart (fresh
     * baseline tokens captured, `completedTypes` reset to that fresh baseline), this keeps the run's
     * original Changes-API baseline anchored and lets the ingest loop's own
     * `runCompletedTypes.intersect(...)` bookkeeping re-derive accurate per-type completion as the
     * re-scan proceeds -- removing the affected type(s) here instead would incorrectly and
     * permanently exclude them forever, since that intersect can only shrink a type set, never
     * re-admit a removed one.
     *
     * KNOWN LIMITATION: because [HistoricalIngestPhase]/`HealthIngestionCoordinator.ingestWindow`
     * ingest every [HealthDataType] together per chunk (no `typesToIngest` filter exists), this
     * re-scan still re-fetches Health Connect data for *every* type across the full range, not only
     * [affectedSourceTypes] -- idempotent (upsert-keyed, immediately corrected by the following
     * [HistoricalPrunePhase]) but not scoped at the network-I/O level. Scoping the re-fetch itself
     * to just the affected type(s) would require threading a type filter through
     * `IngestWindowParams`/`HealthIngestionCoordinator` and reworking how `completedTypes` are
     * intersected per chunk (which currently assumes every chunk scans every type) -- a larger
     * restructure than this checkpoint-resolution fix.
     */
    private fun remapForSourceSelectionRestart(
        checkpoint: ResyncCheckpoint,
        runIdentity: HistoricalRunIdentity,
        runStartDate: LocalDate,
    ): ResyncCheckpoint =
        checkpoint.copy(
            phase = ResyncPhase.INGEST,
            nextDate = runStartDate,
            runIdentity = runIdentity,
            selectionHash = runIdentity.scoringSnapshotId,
            chunkDaysOverride = null,
            hrPageToken = null,
            hrvPageToken = null,
        )

    private fun hasHrZonesOrLinkPolicyChanged(
        old: ScoringRunSnapshot,
        new: ScoringRunSnapshot,
    ): Boolean =
        old.part1.manualZoneEditing != new.part1.manualZoneEditing ||
            old.part1.zone1MinPercent != new.part1.zone1MinPercent ||
            old.part2 != new.part2 ||
            old.part3.zone3MaxBpm != new.part3.zone3MaxBpm ||
            old.part3.zone4MaxBpm != new.part3.zone4MaxBpm ||
            old.part6.strainLoadSourceMode != new.part6.strainLoadSourceMode ||
            old.part6.rasSourceMode != new.part6.rasSourceMode

    /**
     * WP-10 review fix: the [HealthDataType]s whose device selection actually differs between
     * [old] and [new]'s [ScoringRunSnapshot.sourceSelection] maps. Keys that aren't a valid
     * [HealthDataType] name (namely `PRIMARY_DEVICE_KEY`) are dropped -- ingestion's per-type device
     * filter (`HealthIngestionCoordinator`'s private `deviceFor(type)`) reads only
     * `UserPreferences.deviceByDataType`, never the primary-device fallback, so a primary-device-only
     * change has no effect on what gets ingested/pruned and correctly yields an empty set here.
     */
    private fun affectedSourceTypes(
        old: ScoringRunSnapshot,
        new: ScoringRunSnapshot,
    ): Set<HealthDataType> {
        val oldSelection = old.sourceSelection
        val newSelection = new.sourceSelection
        val changedKeys = (oldSelection.keys + newSelection.keys).filter { oldSelection[it] != newSelection[it] }
        return changedKeys.mapNotNullTo(mutableSetOf()) { key ->
            runCatching { HealthDataType.valueOf(key) }.getOrNull()
        }
    }
}

private fun hasSameSettings(
    existing: HistoricalRunIdentity,
    requested: HistoricalRunIdentity,
): Boolean =
    existing.protocolVersion == HistoricalRunIdentity.CURRENT_PROTOCOL_VERSION &&
        existing.protocolVersion == requested.protocolVersion &&
        existing.mode == requested.mode &&
        existing.zoneId == requested.zoneId &&
        existing.algorithmRevision == requested.algorithmRevision &&
        existing.sourceSelectionId == requested.sourceSelectionId &&
        existing.scoringSnapshotId == requested.scoringSnapshotId

/**
 * Whether [requested] covers later days than [existing] and nothing before it, as after
 * midnight: with a retention limit the first day moves along with the last, by no more than it.
 * A recompute-only run must start on the same day, because its days can have become outdated
 * again since the checkpoint.
 */
private fun hasMovedForward(
    existing: HistoricalRunIdentity,
    requested: HistoricalRunIdentity,
): Boolean {
    val addedDays = requested.endEpochDayInclusive - existing.endEpochDayInclusive
    val droppedDays = requested.startEpochDay - existing.startEpochDay
    val canDropDays = existing.mode == HistoricalRunIdentity.MODE_FULL_INGEST
    return addedDays > 0 && droppedDays in 0..(if (canDropDays) addedDays else 0)
}

internal fun UserPreferences.scoringCheckpointIdentity(): String =
    listOf(
        "goalSleepHours=$goalSleepHours",
        "hrvBaselineOverride=$hrvBaselineOverride",
        "rhrBaselineOverride=$rhrBaselineOverride",
        "maxHeartRate=$maxHeartRate",
        "autoCalculateMaxHr=$autoCalculateMaxHr",
        "zone1MinBpm=$zone1MinBpm",
        "zone1MaxBpm=$zone1MaxBpm",
        "zone2MaxBpm=$zone2MaxBpm",
        "zone3MaxBpm=$zone3MaxBpm",
        "zone4MaxBpm=$zone4MaxBpm",
        "age=$age",
        "gender=${gender?.name}",
        "hrvOptimalThreshold=$hrvOptimalThreshold",
        "rhrOptimalThreshold=$rhrOptimalThreshold",
        "restingHrPercentile=$restingHrPercentile",
        "restingHrWindow=${restingHrWindow.beforeMinutes}/${restingHrWindow.afterMinutes}",
        "consistencyThresholdMinutes=$consistencyThresholdMinutes",
        "consistencyEvaluationDays=$consistencyEvaluationDays",
        "consistencyBaselineDays=$consistencyBaselineDays",
        "rasScalingFactor=$rasScalingFactor",
        "physiologyProfile=${physiologyProfile.name}",
        "installDate=$installDate",
        "circadianThresholdOverride=$circadianThresholdOverride",
        "trimpModel=${trimpModel.name}",
        "banisterMultiplier=$banisterMultiplier",
        "chengBeta=$chengBeta",
        "itrimB=$itrimB",
        "scoringZone=${scoringZone().id}",
        "strainLoadSourceMode=${strainLoadSourceMode.name}",
        "rasSourceMode=${rasSourceMode.name}",
        "coreMergeGapMinutes=$coreMergeGapMinutes",
        "supplementalCutoffMinutesOfDay=$supplementalCutoffMinutesOfDay",
        "minimumCountedSleepSegmentMinutes=$minimumCountedSleepSegmentMinutes",
        "supplementalArchitectureCoveragePercent=$supplementalArchitectureCoveragePercent",
        "residualFatigueHalfLifeHours=$residualFatigueHalfLifeHours",
        "residualFatigueGain=$residualFatigueGain",
    ).joinToString("|")
