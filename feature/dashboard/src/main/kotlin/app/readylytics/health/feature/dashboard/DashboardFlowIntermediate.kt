package app.readylytics.health.feature.dashboard

import androidx.compose.runtime.Immutable
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardConfigurationRepository
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.CardManagementDelegate
import app.readylytics.health.core.model.domain.model.DailySummary
import app.readylytics.health.core.model.domain.model.HeartRateDaySummary
import app.readylytics.health.core.model.domain.model.InsightType
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.repository.DailySummaryRepository
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionChecker
import app.readylytics.health.core.model.domain.repository.HeartRateRepository
import app.readylytics.health.core.model.domain.repository.InsightDismissalRepository
import app.readylytics.health.core.model.domain.repository.SleepSessionData
import app.readylytics.health.core.model.domain.service.BodyTemperatureBaselineProvider
import app.readylytics.health.core.model.domain.sync.ForegroundSyncGateway
import app.readylytics.health.core.model.domain.sync.RecalcProgress
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyRepository
import app.readylytics.health.core.scoring.domain.scoring.CircadianConsistencyResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Basic inputs for dashboard (date-dependent data).
 * Extracted to separate testing of date-range queries.
 *
 * This data class represents the foundation layer - all the raw data
 * fetched from repositories based on the selected date.
 */
@Immutable
data class DashboardBasicInputs(
    val selectedDate: LocalDate,
    val summary: DailySummary?,
    val userPreferences: UserPreferences,
    val circadianResult: CircadianConsistencyResult?,
    val rasSummaries: List<DailySummary>,
    val dismissedInsightTypes: Set<InsightType> = emptySet(),
    val bodyTempBaseline: Float? = null,
)

/**
 * Card configuration state.
 * Extracted to separate testing of card management.
 *
 * This data class represents the middle layer - card visibility,
 * ordering, and display configuration.
 */
@Immutable
data class DashboardCardState(
    val isManagingCards: Boolean,
    val cardConfiguration: List<CardConfiguration>,
    val lastSleepSession: SleepSessionData?,
    val pendingConfiguration: List<CardConfiguration>?,
)

/**
 * Real-time state (sync, foreground).
 * Extracted to separate testing of sync integration.
 *
 * This data class represents the realtime layer - transient state
 * that changes frequently during app usage.
 */
@Immutable
data class DashboardRealtimeState(
    val isSyncing: Boolean,
    val recalcProgress: RecalcProgress? = null,
)

/**
 * Creates the basic inputs flow (date-dependent queries).
 * Can be tested independently of card management/sync state.
 *
 * This flow handles:
 * - Daily summary for selected date
 * - User preferences
 * - Circadian consistency data
 * - 7-day RAS breakdown
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun createDashboardBasicInputsFlow(
    selectedDate: Flow<LocalDate>,
    dailySummaryRepository: DailySummaryRepository,
    settingsRepository: UserPreferencesReader,
    circadianRepository: CircadianConsistencyRepository,
    insightDismissalRepository: InsightDismissalRepository,
    bodyTemperatureBaselineProvider: BodyTemperatureBaselineProvider,
    clock: java.time.Clock,
): Flow<DashboardBasicInputs> =
    combine(selectedDate, settingsRepository.userPreferences) { date, prefs -> date to prefs }
        .flatMapLatest { (date, prefs) ->
            // Every date-range query below must key off the same scoring-zone midnight that
            // DailySummaryEntity.dateMidnightMs is written with, not the device zone, or the
            // summary/RAS/dismissal lookups can silently miss or hit the wrong day.
            val zoneId = prefs.scoringZone()
            val today = LocalDate.now(clock.withZone(zoneId))

            // Select appropriate summary flow based on whether date is today or historical
            val summaryFlow =
                if (date == today) {
                    val todayMs = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    dailySummaryRepository.observeSince(todayMs).map { it.firstOrNull() }
                } else {
                    val midnightMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
                    dailySummaryRepository.observeByDate(midnightMs)
                }

            // RAS breakdown is always 7-day window
            val rasFromMs =
                date
                    .minusDays(6)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            val rasBreakdownFlow = dailySummaryRepository.observeSince(rasFromMs)

            val dismissalFlow =
                insightDismissalRepository
                    .observeForDate(date.atStartOfDay(zoneId).toInstant().toEpochMilli())

            val bodyTempBaselineFlow = bodyTemperatureBaselineProvider.observeBaseline(date)

            // Combine all basic inputs
            combine(
                summaryFlow,
                circadianRepository.resultFor(date),
                rasBreakdownFlow,
                dismissalFlow,
                bodyTempBaselineFlow,
            ) { summary, circadian, rasSummaries, dismissed, bodyTempBaseline ->
                DashboardBasicInputs(
                    selectedDate = date,
                    summary = summary,
                    userPreferences = prefs,
                    circadianResult = circadian,
                    rasSummaries = rasSummaries,
                    dismissedInsightTypes = dismissed,
                    bodyTempBaseline = bodyTempBaseline,
                )
            }
        }

/**
 * Creates the card state flow.
 * Can be tested independently of basic inputs/sync state.
 *
 * This flow handles:
 * - Card management mode (editing vs viewing)
 * - Card visibility and ordering configuration
 * - Current sleep session data
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun createDashboardCardStateFlow(
    selectedDate: Flow<LocalDate>,
    cardManagementDelegate: CardManagementDelegate,
    cardConfigRepository: CardConfigurationRepository,
    dailySummaryRepository: DailySummaryRepository,
    permissionChecker: HealthConnectPermissionChecker,
    settingsRepository: UserPreferencesReader,
): Flow<DashboardCardState> {
    val scoringZoneFlow =
        settingsRepository.userPreferences
            .map { it.scoringZone() }
            .distinctUntilChanged()

    // Combine optional HC permission checks into a single flow of grant flags.
    // The individual combine overloads top out at 5 flows, so we pre-combine
    // the 6 optional permission checks into a list before joining the main combine.
    val permissionGrants: Flow<List<Boolean>> =
        combine(
            flow { emit(permissionChecker.hasBodyTemperaturePermission()) },
            flow { emit(permissionChecker.hasStepsPermission()) },
            flow { emit(permissionChecker.hasWeightPermission()) },
            flow { emit(permissionChecker.hasBodyFatPermission()) },
            flow { emit(permissionChecker.hasBloodPressurePermission()) },
            flow { emit(permissionChecker.hasOxygenSaturationPermission()) },
        ) { results -> results.toList() }

    return combine(
        cardManagementDelegate.isManagingCards,
        cardManagementDelegate.pendingConfigs,
        cardConfigRepository.dashboardCardConfigurations(),
        combine(selectedDate, scoringZoneFlow) { date, zoneId -> date to zoneId }
            .flatMapLatest { (date, zoneId) ->
                // Get the most recent sleep session ending on the selected date
                dailySummaryRepository.observeFirstSessionEndingInRange(
                    fromMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    toMs =
                        date
                            .plusDays(1)
                            .atStartOfDay(zoneId)
                            .toInstant()
                            .toEpochMilli(),
                )
            },
        // One-shot checks, not re-polled -- relies on DashboardViewModel.uiState's
        // WhileSubscribed(5_000) sharing policy naturally restarting this flow after a
        // permission-grant round trip (navigating to the Health Connect permission screen and
        // back always takes > 5s). If that sharing policy ever changes, this needs an explicit
        // refresh trigger.
        permissionGrants,
    ) { isManaging, pendingConfig, cardConfig, session, grants ->
        val bodyTempGranted = grants[0]
        val stepsGranted = grants[1]
        val weightGranted = grants[2]
        val bodyFatGranted = grants[3]
        val bpGranted = grants[4]
        val spo2Granted = grants[5]

        fun List<CardConfiguration>.filteredForPermission(): List<CardConfiguration> {
            var list = this
            if (!bodyTempGranted) list = list.filter { it.cardId != CardId.BODY_TEMPERATURE }
            if (!stepsGranted) list = list.filter { it.cardId != CardId.STEPS }
            if (!weightGranted) list = list.filter { it.cardId != CardId.WEIGHT }
            if (!bodyFatGranted) list = list.filter { it.cardId != CardId.BODY_FAT }
            if (!bpGranted) list = list.filter { it.cardId != CardId.BLOOD_PRESSURE }
            if (!spo2Granted) list = list.filter { it.cardId != CardId.OXYGEN_SATURATION }
            return list
        }
        DashboardCardState(
            isManagingCards = isManaging,
            cardConfiguration = cardConfig.filteredForPermission(),
            lastSleepSession = session,
            pendingConfiguration = pendingConfig?.filteredForPermission(),
        )
    }
}

/**
 * Creates the realtime state flow (sync, foreground).
 * Can be tested independently of other state.
 *
 * This flow handles:
 * - Sync progress and completion state
 * - Background work status
 */
fun createDashboardRealtimeStateFlow(foregroundSyncController: ForegroundSyncGateway): Flow<DashboardRealtimeState> =
    combine(
        foregroundSyncController.isSyncing,
        foregroundSyncController.recalcProgress,
    ) { isSyncing, recalcProgress ->
        DashboardRealtimeState(isSyncing = isSyncing, recalcProgress = recalcProgress)
    }

@OptIn(ExperimentalCoroutinesApi::class)
fun createDashboardHrFlow(
    selectedDate: Flow<LocalDate>,
    heartRateRepository: HeartRateRepository,
    settingsRepository: UserPreferencesReader,
): Flow<HeartRateDaySummary?> {
    val scoringZoneFlow =
        settingsRepository.userPreferences
            .map { it.scoringZone() }
            .distinctUntilChanged()
    return combine(selectedDate, scoringZoneFlow) { date, zoneId -> date to zoneId }
        .flatMapLatest { (date, zoneId) ->
            val startMs = date.atStartOfDay(zoneId).toInstant().toEpochMilli()
            val endMs =
                date
                    .plusDays(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
            // PERF-005/WP-23: SQL-aggregated min/max/avg instead of observing every raw row -- a
            // 5,000-row ingest batch invalidating this Flow re-runs a cheap single-row aggregate
            // instead of re-materializing and re-mapping the whole day.
            heartRateRepository.observeAggregateByTimeRange(startMs, endMs).map { aggregate ->
                aggregate?.let {
                    HeartRateDaySummary(
                        minBpm = it.minBpm,
                        maxBpm = it.maxBpm,
                        // toInt() truncates toward zero, matching the previous sumBpm/entities.size
                        // integer division exactly (both truncate the same sum/count quotient).
                        avgBpm = it.avgBpm.toInt(),
                    )
                }
            }
        }
}
