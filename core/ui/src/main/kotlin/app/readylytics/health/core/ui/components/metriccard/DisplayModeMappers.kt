package app.readylytics.health.core.ui.components.metriccard

import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode

/** Map the domain display mode to the UI display mode. */
fun DashboardCardDisplayMode.toUniversalMode(): UniversalCardDisplayMode =
    when (this) {
        DashboardCardDisplayMode.GAUGE -> UniversalCardDisplayMode.GAUGE
        DashboardCardDisplayMode.BAR -> UniversalCardDisplayMode.BAR
        DashboardCardDisplayMode.VALUE -> UniversalCardDisplayMode.VALUE
        DashboardCardDisplayMode.TREND -> UniversalCardDisplayMode.TREND
        DashboardCardDisplayMode.DAILY_BARS -> UniversalCardDisplayMode.DAILY_BARS
    }

/** Map the UI display mode back to the domain display mode. */
fun UniversalCardDisplayMode.toDashboardMode(): DashboardCardDisplayMode =
    when (this) {
        UniversalCardDisplayMode.GAUGE -> DashboardCardDisplayMode.GAUGE
        UniversalCardDisplayMode.BAR -> DashboardCardDisplayMode.BAR
        UniversalCardDisplayMode.VALUE -> DashboardCardDisplayMode.VALUE
        UniversalCardDisplayMode.TREND -> DashboardCardDisplayMode.TREND
        UniversalCardDisplayMode.DAILY_BARS -> DashboardCardDisplayMode.DAILY_BARS
    }
