package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.FitDashboardTheme
import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.LocalClock
import app.readylytics.health.core.ui.common.LocalScoringZone
import app.readylytics.health.core.ui.common.TimeRange
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrendChartInteractionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val data =
        TrendChartData(
            points = (0..6).map { DailyDataPoint(it, 50f + it) },
            period = TrendPeriod(startMs = 0, days = 7),
        )

    private fun showChart(today: LocalDate = LocalDate.EPOCH.plusDays(6)) {
        val clock = Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC)
        composeRule.setContent {
            CompositionLocalProvider(LocalScoringZone provides ZoneOffset.UTC, LocalClock provides clock) {
                FitDashboardTheme(dynamicColor = false) {
                    TrendChart(
                        data = data,
                        format = TrendValueFormat("bpm"),
                        viewport = rememberChartViewport(TimeRange.SEVEN_DAYS),
                        modifier = Modifier.width(360.dp).testTag(CHART),
                    )
                }
            }
        }
        // The chart prepares its model on a background thread the test clock does not know about.
        repeat(MODEL_LOAD_STEPS) {
            Thread.sleep(MODEL_LOAD_STEP_MS)
            drawChart()
        }
    }

    /**
     * Vico places its plot and reports touch targets while drawing, which Robolectric only does on request.
     * The second draw stands for the frame that follows the change caused by the first.
     */
    private fun drawChart() {
        repeat(2) {
            composeRule.onNodeWithTag(CHART).captureToImage()
            composeRule.waitForIdle()
        }
    }

    private fun longPress(xFraction: Float) {
        composeRule.onNodeWithTag(CHART).performTouchInput { down(Offset(width * xFraction, height * 0.6f)) }
        composeRule.mainClock.advanceTimeBy(LONG_PRESS_MS)
        drawChart()
    }

    @Test
    fun `header shows the latest value until another day is picked`() {
        showChart()
        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test
    fun `only the day of the clock is called today`() {
        showChart(today = LocalDate.EPOCH.plusDays(7))
        composeRule.onNodeWithText("56").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertDoesNotExist()
    }

    @Test
    fun `long press picks the day below the finger and it stays after lifting`() {
        showChart()
        longPress(xFraction = 0.2f)
        composeRule.onNodeWithText("50").assertIsDisplayed()

        composeRule.onNodeWithTag(CHART).performTouchInput { up() }
        drawChart()
        composeRule.onNodeWithText("50").assertIsDisplayed()
    }

    @Test
    fun `dragging moves the picked day and a tap returns to the latest`() {
        showChart()
        longPress(xFraction = 0.2f)
        composeRule.onNodeWithTag(CHART).performTouchInput { moveTo(Offset(width * 0.58f, height * 0.6f)) }
        drawChart()
        composeRule.onNodeWithText("53").assertIsDisplayed()

        composeRule.onNodeWithTag(CHART).performTouchInput {
            up()
            advanceEventTime(LONG_PRESS_MS)
            down(Offset(width * 0.3f, height * 0.6f))
            up()
        }
        composeRule.mainClock.advanceTimeBy(LONG_PRESS_MS)
        drawChart()
        composeRule.onNodeWithText("56").assertIsDisplayed()
    }

    private companion object {
        const val CHART = "chart"
        const val MODEL_LOAD_STEPS = 5
        const val MODEL_LOAD_STEP_MS = 100L
        const val LONG_PRESS_MS = 1_000L
    }
}
