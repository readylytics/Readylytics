package app.readylytics.health.core.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import java.time.ZoneId

/**
 * The zone every date and time is shown in. Days are cut at midnight in the scoring zone, so labels
 * in the device's zone would disagree with the day they belong to after travelling.
 */
val LocalScoringZone = staticCompositionLocalOf<ZoneId> { ZoneId.systemDefault() }
