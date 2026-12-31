package app.readylytics.health.feature.sleep

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import app.readylytics.health.core.model.domain.model.SleepStageType
import org.junit.Assert.assertEquals
import org.junit.Test

class SleepStageColorsTest {
    private val schemes: List<ColorScheme> = listOf(lightColorScheme(), darkColorScheme())

    @Test
    fun `every known stage has its own colour`() {
        schemes.forEach { scheme ->
            val colors = (SleepStageType.entries - SleepStageType.UNKNOWN).map { sleepStageColor(it.value, scheme) }
            assertEquals(colors.size, colors.toSet().size)
        }
    }

    @Test
    fun `unknown stage is drawn as light sleep`() {
        schemes.forEach { scheme ->
            assertEquals(
                sleepStageColor(SleepStageType.LIGHT.value, scheme),
                sleepStageColor("SOMETHING_NEW", scheme),
            )
        }
    }
}
