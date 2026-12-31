package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import app.readylytics.health.core.designsystem.ExtendedColors
import app.readylytics.health.core.designsystem.LocalStatusColors
import app.readylytics.health.core.model.domain.model.HealthZone
import app.readylytics.health.core.model.domain.model.ZoneBand

// Single source of truth for chart zone-background alpha values.
// Edit here to adjust opacity globally across all Canvas and Vico charts.
object ChartZoneAlphas {
    const val RESTING = 0.15f
    const val HIGH = 0.30f
}

private const val HIGHEST_HR_ZONE = 5

data class HrZoneColors(
    val zone0: Color,
    val zone1: Color,
    val zone2: Color,
    val zone3: Color,
    val zone4: Color,
    val zone5: Color,
)

/** The one colour for each heart-rate zone (0 = resting), shared by charts, bars and legends. */
@Composable
fun hrZoneColor(zone: Int): Color {
    val status = LocalStatusColors.current
    return when (zone) {
        0 -> MaterialTheme.colorScheme.outlineVariant
        1 -> MaterialTheme.colorScheme.onSurfaceVariant
        2 -> status.neutral
        3 -> status.optimal
        4 -> status.warning
        else -> status.poor
    }
}

/** [hrZoneColor] as faint chart backgrounds. */
@Composable
fun hrZoneColors(): HrZoneColors {
    val bands = (0..HIGHEST_HR_ZONE).map { hrZoneColor(it).copy(alpha = ChartZoneAlphas.RESTING) }
    return remember(bands) { HrZoneColors(bands[0], bands[1], bands[2], bands[3], bands[4], bands[5]) }
}

/**
 * Utility function to generate background colors for a list of [ZoneBand]s.
 *
 * The function mirrors the colour logic used across the various trend charts
 * (RHR, HRV, Blood Pressure) while keeping the opacity values configurable.
 */
fun zoneBandColors(
    zoneBands: List<ZoneBand>,
    extendedColors: ExtendedColors,
    primaryContainer: Color,
    errorContainer: Color,
    optimalAlpha: Float = ChartZoneAlphas.HIGH,
    neutralAlpha: Float = ChartZoneAlphas.RESTING,
    warningAlpha: Float = ChartZoneAlphas.HIGH,
    criticalAlpha: Float = ChartZoneAlphas.HIGH,
): List<Color> =
    zoneBands.map { band ->
        when (band.zone) {
            HealthZone.OPTIMAL -> primaryContainer.copy(alpha = optimalAlpha)
            HealthZone.NEUTRAL -> extendedColors.neutralContainer.copy(alpha = neutralAlpha)
            HealthZone.WARNING -> extendedColors.warningContainer.copy(alpha = warningAlpha)
            HealthZone.CRITICAL -> errorContainer.copy(alpha = criticalAlpha)
        }
    }

@Composable
fun rememberZoneBandColors(
    zoneBands: List<ZoneBand>,
    extendedColors: ExtendedColors,
    primaryContainer: Color,
    errorContainer: Color,
    optimalAlpha: Float = ChartZoneAlphas.HIGH,
    neutralAlpha: Float = ChartZoneAlphas.RESTING,
    warningAlpha: Float = ChartZoneAlphas.HIGH,
    criticalAlpha: Float = ChartZoneAlphas.HIGH,
): List<Color> =
    remember(
        zoneBands,
        extendedColors,
        primaryContainer,
        errorContainer,
        optimalAlpha,
        neutralAlpha,
        warningAlpha,
        criticalAlpha,
    ) {
        zoneBandColors(
            zoneBands = zoneBands,
            extendedColors = extendedColors,
            primaryContainer = primaryContainer,
            errorContainer = errorContainer,
            optimalAlpha = optimalAlpha,
            neutralAlpha = neutralAlpha,
            warningAlpha = warningAlpha,
            criticalAlpha = criticalAlpha,
        )
    }
