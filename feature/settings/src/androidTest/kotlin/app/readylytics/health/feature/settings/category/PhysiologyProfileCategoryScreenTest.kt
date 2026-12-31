package app.readylytics.health.feature.settings.category

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.feature.settings.defaultSettingsStates
import app.readylytics.health.feature.settings.noOpSettingsIntents
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhysiologyProfileCategoryScreenTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun physiologyProfileCategoryScreen_renders_bothItems() {
        composeTestRule.setContent {
            Surface {
                PhysiologyProfileCategoryScreen(
                    states = defaultSettingsStates,
                    intents = noOpSettingsIntents,
                    controlsEnabled = true,
                    highlightItemId = null,
                )
            }
        }

        composeTestRule.onNodeWithText("Physiology Profile").assertIsDisplayed()
        composeTestRule.onNodeWithText("Activity Profile", substring = true).assertIsDisplayed()
    }

    @Test
    fun physiologyProfileCategoryScreen_scrollsToHighlightedItem_withoutCrashing() {
        composeTestRule.setContent {
            Surface {
                PhysiologyProfileCategoryScreen(
                    states = defaultSettingsStates,
                    intents = noOpSettingsIntents,
                    controlsEnabled = true,
                    highlightItemId =
                        app.readylytics.health.feature.settings.search.SettingsItemIds.PHYSIOLOGY_HR_ZONES,
                )
            }
        }

        composeTestRule.onNodeWithText("Auto-calculate Max HR", substring = true).assertIsDisplayed()
    }
}
