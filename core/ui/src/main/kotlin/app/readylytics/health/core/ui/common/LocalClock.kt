package app.readylytics.health.core.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import java.time.Clock

/**
 * The app's injected clock, for naming today in the UI. Null where nothing provides it, such as in
 * previews; no day is called today there.
 */
val LocalClock = staticCompositionLocalOf<Clock?> { null }
