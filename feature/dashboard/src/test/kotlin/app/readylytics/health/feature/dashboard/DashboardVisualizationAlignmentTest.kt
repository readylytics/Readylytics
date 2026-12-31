package app.readylytics.health.feature.dashboard

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.dashboard.DashboardCardCatalog
import app.readylytics.health.core.model.domain.dashboard.DashboardCardDisplayMode
import app.readylytics.health.core.ui.components.metriccard.UNIVERSAL_BAR_TAG
import app.readylytics.health.core.ui.components.metriccard.UNIVERSAL_DELTA_PILL_TAG
import app.readylytics.health.core.ui.components.metriccard.UNIVERSAL_METRIC_CARD_TAG
import app.readylytics.health.core.ui.components.metriccard.UniversalMetricPresentation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Cards that sit next to each other must line up: same height, value row, bar and info button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DashboardVisualizationAlignmentTest : DashboardVisualizationRegressionTestBase() {
    @Test
    fun valueAndBarModes_shareTheirValueUnitAndSecondaryGeometry() {
        val hrvSpecification = requireNotNull(DashboardCardCatalog.spec(CardId.HRV))
        var mode by mutableStateOf(DashboardCardDisplayMode.BAR)
        composeRule.setContent {
            TestTheme {
                DashboardMetricCard(
                    presentation =
                        presentation.copy(
                            title = "HRV",
                            valueText = "41",
                            unitText = "ms",
                            secondaryText = "\u2193 2",
                            accessibilityDescription = "HRV 41 milliseconds, normal.",
                        ),
                    specification = hrvSpecification,
                    requestedMode = mode,
                    isEditing = false,
                    onModeSelected = {},
                    usesDeltaPill = true,
                )
            }
        }

        val barValue = boundsOfText("41")
        val barUnit = boundsOfText("ms")
        val barPill = boundsOfTag(UNIVERSAL_DELTA_PILL_TAG)
        composeRule.runOnIdle { mode = DashboardCardDisplayMode.VALUE }

        // Value mode is Bar mode without the painted track: the value/unit row and the
        // secondary slot must land in exactly the same place, and the unit must sit beside
        // the value rather than on its own line below it.
        assertEquals("Value row must not move between Bar and Value", barValue, boundsOfText("41"))
        assertEquals("Unit must not move between Bar and Value", barUnit, boundsOfText("ms"))
        assertEquals("Delta pill must not move between Bar and Value", barPill, boundsOfTag(UNIVERSAL_DELTA_PILL_TAG))
        assertTrue(
            "Unit must sit beside the value, not below it: value=$barValue, unit=$barUnit",
            barUnit.left >= barValue.right,
        )
        composeRule.onNodeWithTag(UNIVERSAL_BAR_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun plainSecondaryText_isAnchoredToTheValueRowBottomStart() {
        composeRule.setContent {
            TestTheme {
                DashboardMetricCard(
                    presentation =
                        presentation.copy(
                            title = "Sleep duration",
                            valueText = "7h 11m",
                            secondaryText = "22:51 → 06:02",
                        ),
                    specification = requireNotNull(DashboardCardCatalog.spec(CardId.SLEEP_DURATION)),
                    requestedMode = DashboardCardDisplayMode.VALUE,
                    isEditing = false,
                    onModeSelected = {},
                )
            }
        }

        val valueBounds = boundsOfText("7h 11m")
        val secondaryBounds = boundsOfText("22:51 → 06:02")
        assertEquals(
            "Plain secondary text must start at the value row's content edge",
            valueBounds.left,
            secondaryBounds.left,
        )
        assertTrue(
            "Plain secondary text must be below the value row: value=$valueBounds, secondary=$secondaryBounds",
            secondaryBounds.top >= valueBounds.bottom,
        )
    }

    @Test
    fun barTrack_sharesVerticalPositionAcrossDifferentValueHeights() {
        composeRule.setContent {
            TestTheme {
                Row(modifier = Modifier.width(400.dp)) {
                    DashboardMetricCard(
                        presentation =
                            presentation.copy(
                                title = "HRV",
                                valueText = "42",
                                unitText = "ms",
                                secondaryText = "↑ 1 ms",
                            ),
                        specification = requireNotNull(DashboardCardCatalog.spec(CardId.HRV)),
                        requestedMode = DashboardCardDisplayMode.BAR,
                        isEditing = false,
                        onModeSelected = {},
                        modifier = Modifier.weight(1f).height(240.dp),
                    )
                    DashboardMetricCard(
                        presentation =
                            presentation.copy(
                                title = "Sleep Time",
                                valueText = "7h 11m",
                                unitText = "",
                                secondaryText = "22:56 → 06:50",
                            ),
                        specification = requireNotNull(DashboardCardCatalog.spec(CardId.SLEEP_DURATION)),
                        requestedMode = DashboardCardDisplayMode.BAR,
                        isEditing = false,
                        onModeSelected = {},
                        modifier = Modifier.weight(1f).height(240.dp),
                    )
                }
            }
        }

        val barBounds =
            composeRule
                .onAllNodesWithTag(UNIVERSAL_BAR_TAG, useUnmergedTree = true)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
        assertEquals(
            "HRV and Sleep Time bars must share the same vertical position",
            barBounds[0].top,
            barBounds[1].top,
        )
        assertEquals(
            "HRV and Sleep Time bars must share the same height",
            barBounds[0].bottom,
            barBounds[1].bottom,
        )

        val sleepSecondaryBounds = boundsOfText("22:56 → 06:50")
        assertEquals(
            "Sleep Time bar must start at the same content edge as its plain secondary text",
            barBounds[1].left,
            sleepSecondaryBounds.left,
        )
    }

    @Test
    fun titleInfoIcon_staysPinnedToTheCardTopRightCorner_forShortAndLongTitles() {
        val titles = listOf("HRV", "Heart rate variability over the last night")
        var title by mutableStateOf(titles.first())
        composeRule.setContent {
            TestTheme {
                DashboardMetricCard(
                    presentation = presentation.copy(title = title),
                    specification = specification,
                    requestedMode = DashboardCardDisplayMode.GAUGE,
                    isEditing = false,
                    onModeSelected = {},
                )
            }
        }

        titles.forEach { newTitle ->
            composeRule.runOnIdle { title = newTitle }
            val cardBounds =
                composeRule
                    .onNodeWithTag(UNIVERSAL_METRIC_CARD_TAG)
                    .fetchSemanticsNode()
                    .boundsInRoot
            val titleBounds =
                composeRule
                    .onNodeWithText(newTitle, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot
            val actionBounds =
                composeRule
                    .onNodeWithContentDescription("More information", useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .boundsInRoot

            assertEquals(
                "Info action must be centered on the title for '$newTitle'",
                titleBounds.center.y,
                actionBounds.center.y,
                1f,
            )
            assertEquals(
                "The visible circle must end at the card's content edge for '$newTitle'",
                cardBounds.right - CARD_PADDING_PX,
                actionBounds.right - TOUCH_TARGET_OVERHANG_PX,
                1f,
            )
        }
    }

    @Test
    fun siblingCards_haveEqualHeights_inEveryModeAndAtLargeFontScales() {
        var mode by mutableStateOf(DashboardCardDisplayMode.VALUE)
        var fontScale by mutableStateOf(1f)
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = fontScale)) {
                TestTheme {
                    Row(modifier = Modifier.width(400.dp)) {
                        SiblingCard(hrvPresentation, mode, usesDeltaPill = true, Modifier.weight(1f))
                        SiblingCard(sleepTimePresentation, mode, usesDeltaPill = false, Modifier.weight(1f))
                    }
                }
            }
        }

        listOf(1f, 1.5f, 2f).forEach { newScale ->
            DashboardCardDisplayMode.entries.forEach { newMode ->
                composeRule.runOnIdle {
                    fontScale = newScale
                    mode = newMode
                }
                val cards = composeRule.onAllNodesWithTag(UNIVERSAL_METRIC_CARD_TAG)
                cards.assertCountEquals(2)
                repeat(2) { cards[it].assertHeightIsEqualTo(168.dp) }
            }
        }
    }

    @Test
    fun values_shareTheirVerticalPosition_withAPillAndWithACaption() {
        composeRule.setContent {
            TestTheme {
                Row(modifier = Modifier.width(400.dp)) {
                    SiblingCard(hrvPresentation, DashboardCardDisplayMode.VALUE, true, Modifier.weight(1f))
                    SiblingCard(sleepTimePresentation, DashboardCardDisplayMode.VALUE, false, Modifier.weight(1f))
                }
            }
        }

        assertEquals(boundsOfText("42").center.y, boundsOfText("7h 11m").center.y, 1f)
    }

    @Composable
    private fun SiblingCard(
        presentation: UniversalMetricPresentation,
        mode: DashboardCardDisplayMode,
        usesDeltaPill: Boolean,
        modifier: Modifier,
    ) {
        DashboardMetricCard(
            presentation = presentation,
            specification = specification,
            requestedMode = mode,
            isEditing = false,
            onModeSelected = {},
            usesDeltaPill = usesDeltaPill,
            modifier = modifier,
        )
    }

    private val hrvPresentation =
        presentation.copy(title = "HRV", valueText = "42", unitText = "ms", secondaryText = "↑ 1 ms")

    private val sleepTimePresentation =
        presentation.copy(title = "Sleep Time", valueText = "7h 11m", secondaryText = "22:56 → 06:50")

    private companion object {
        const val CARD_PADDING_PX = 16f
        const val TOUCH_TARGET_OVERHANG_PX = 8f
    }
}
