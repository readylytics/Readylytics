package app.readylytics.health.core.ui.components.metriccard

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.readylytics.health.core.model.domain.model.MetricStatus
import app.readylytics.health.core.ui.components.StepsCard
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UniversalTrendCardTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val presentation =
        UniversalMetricPresentation(
            title = "HRV",
            valueText = "52",
            unitText = "ms",
            secondaryText = "+4",
            status = MetricStatus.NEUTRAL,
            tooltip = "",
            accessibilityDescription = "HRV 52",
            visual = UniversalMetricVisual.ValueOnly,
        )
    private val specification =
        UniversalMetricCardSpec(
            supportedModes = listOf(UniversalCardDisplayMode.VALUE, UniversalCardDisplayMode.TREND),
            usesDeltaPill = true,
        )

    private fun setCard(
        trend: UniversalMetricTrend?,
        requestedMode: UniversalCardDisplayMode = UniversalCardDisplayMode.TREND,
        isEditing: Boolean = false,
        onModeSelected: (UniversalCardDisplayMode) -> Unit = {},
    ) = composeTestRule.setContent {
        UniversalMetricCard(
            presentation = presentation,
            specification = specification,
            requestedMode = requestedMode,
            isEditing = isEditing,
            onModeSelected = onModeSelected,
            trend = trend,
        )
    }

    @Test
    fun `trend mode shows the value, delta and chart`() {
        setCard(UniversalMetricTrend(listOf(48f, 52f)))

        composeTestRule.onNodeWithText("52").assertIsDisplayed()
        composeTestRule.onNodeWithText("+4").assertIsDisplayed()
        composeTestRule.onNodeWithTag(UNIVERSAL_TREND_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("HRV 52, trend over the last 2 days").assertExists()
    }

    @Test
    fun `a single day shows the empty state instead of a chart`() {
        setCard(UniversalMetricTrend(listOf(null, 52f)))

        composeTestRule.onNodeWithText("Not enough data").assertIsDisplayed()
        composeTestRule.onNodeWithTag(UNIVERSAL_TREND_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `edit menu offers trend`() {
        var selected: UniversalCardDisplayMode? = null
        setCard(
            trend = null,
            requestedMode = UniversalCardDisplayMode.VALUE,
            isEditing = true,
            onModeSelected = { selected = it },
        )

        composeTestRule.onNodeWithContentDescription("Change visualization style").performClick()
        composeTestRule.onNodeWithText("Trend").performClick()

        assertEquals(UniversalCardDisplayMode.TREND, selected)
    }

    @Test
    fun `steps card replaces its bar with the trend and keeps the count`() {
        composeTestRule.setContent {
            StepsCard(stepCount = 4321, stepGoal = 10000, trend = UniversalMetricTrend(listOf(1000f, 4321f)))
        }

        composeTestRule.onNodeWithTag(UNIVERSAL_TREND_TAG, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("4321").assertIsDisplayed()
        composeTestRule.onNodeWithText("/ 10000").assertIsDisplayed()
    }
}
