package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.v2.createComposeRule
import app.readylytics.health.core.designsystem.FitDashboardTheme
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.model.MetricStatus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

private const val MIN_TEXT_CONTRAST = 4.5
private const val MIN_GRAPHIC_CONTRAST = 3.0

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MetricStatusContrastTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun everyStatusIsReadableOnItsCardInEveryPreset() {
        val tooLow = mutableListOf<String>()
        composeTestRule.setContent {
            ForEachPreset { theme ->
                for (status in MetricStatus.entries) {
                    val container = status.containerColor()
                    val card = MaterialTheme.colorScheme.cardContainer

                    fun check(
                        role: String,
                        color: Color,
                        background: Color,
                        minimum: Double,
                    ) {
                        val contrast = contrast(color, background)
                        if (contrast < minimum) tooLow += "$theme $status $role: $contrast"
                    }
                    check("value", status.onContainerColor(), container, MIN_TEXT_CONTRAST)
                    check("caption", status.supportingColor(), container, MIN_TEXT_CONTRAST)
                    check("gauge", status.gaugeColor(), container, MIN_GRAPHIC_CONTRAST)
                    check("pill", status.onContainerColor(), status.pillContainerColor(), MIN_TEXT_CONTRAST)
                    check("on neutral card", status.contentColor(), card, MIN_TEXT_CONTRAST)
                }
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(emptyList(), tooLow)
    }

    @Test
    fun neutralPillStandsOutFromTheNeutralCard() {
        composeTestRule.setContent {
            ForEachPreset {
                assertNotEquals(MetricStatus.NEUTRAL.containerColor(), MetricStatus.NEUTRAL.pillContainerColor())
            }
        }
        composeTestRule.waitForIdle()
    }

    @Composable
    private fun ForEachPreset(content: @Composable (name: String) -> Unit) {
        for (appTheme in listOf(AppTheme.LIGHT, AppTheme.DARK)) {
            for (preset in FallbackThemeColor.entries) {
                FitDashboardTheme(appTheme = appTheme, dynamicColor = false, fallbackThemeColor = preset) {
                    content("$preset $appTheme")
                }
            }
        }
    }

    private fun contrast(
        first: Color,
        second: Color,
    ): Double {
        val (lighter, darker) = listOf(first, second).map { it.luminance() + 0.05 }.sortedDescending()
        return lighter / darker
    }
}
