package app.readylytics.health.feature.settings

import app.readylytics.health.core.model.domain.validation.BirthdayBounds
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val testClock = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC)

internal val defaultSettingsStates =
    SettingsStates(
        thresholdState = ThresholdSettingsState(),
        sleepState = SleepSettingsState(),
        physiologyState = PhysiologySettingsState(birthdayBounds = BirthdayBounds.at(testClock)),
        heartRateState = HeartRateZonesState(),
        settingsFileState = SettingsFileState(),
        syncState = SyncSettingsState(),
        uiState = UIState(),
        dashboardCardsState = DashboardCardsSettingsState(),
        hasCrashReport = false,
    )

internal val noOpSettingsIntents =
    SettingsIntents(
        onThresholdEvent = {},
        onSleepEvent = {},
        onPhysiologyEvent = {},
        onHeartRateEvent = {},
        settingsFileActions = SettingsFileActions(),
        onSyncEvent = {},
        onUIEvent = {},
        onDashboardCardsEvent = {},
        onNavigateToAbout = {},
        onNavigateToLicenses = {},
        onOpenPrivacyPolicy = {},
        onOpenSourceCode = {},
        onSendIssueReport = {},
    )
