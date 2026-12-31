package app.readylytics.health.feature.sleep

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.model.domain.model.SleepStageType

private const val LIGHT_SLEEP_FADE = 0.3f

/** The one colour for each sleep stage, shared by the stage bar, the timeline and their legends. */
internal fun sleepStageColor(
    stageType: String,
    colorScheme: ColorScheme,
): Color =
    when (stageType) {
        SleepStageType.DEEP.value -> colorScheme.primary
        SleepStageType.REM.value -> colorScheme.tertiary
        SleepStageType.AWAKE.value -> colorScheme.error
        // Light sleep is a paler deep sleep, so the two differ in tone and not only in hue.
        else -> lerp(colorScheme.primary, colorScheme.cardContainer, LIGHT_SLEEP_FADE)
    }
