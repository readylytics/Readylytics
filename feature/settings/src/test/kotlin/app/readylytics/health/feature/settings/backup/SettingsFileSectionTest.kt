package app.readylytics.health.feature.settings.backup

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.core.net.toUri
import app.readylytics.health.core.designsystem.FitDashboardTheme
import app.readylytics.health.feature.settings.SettingsFileActions
import app.readylytics.health.feature.settings.SettingsFileState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsFileSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val events = mutableListOf<String>()

    @Test
    fun exportWritesToThePickedFile() {
        show()

        composeRule.onNodeWithText("Export settings").performClick()

        assertEquals(listOf("export content://picked/file"), events)
    }

    @Test
    fun importHappensOnlyAfterConfirmation() {
        show()

        composeRule.onNodeWithText("Import settings").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), events)

        composeRule.onNodeWithText("Import settings").performClick()
        composeRule.onNodeWithText("Replace").performClick()
        assertEquals(listOf("import content://picked/file"), events)
    }

    @Test
    fun importWaitsForARunningResync() {
        show(importEnabled = false)

        composeRule.onNodeWithText("Import settings").assertIsNotEnabled()
    }

    private fun show(importEnabled: Boolean = true) =
        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides PickerStub) {
                FitDashboardTheme {
                    SettingsFileSection(
                        state = SettingsFileState(),
                        actions =
                            SettingsFileActions(
                                onExport = { events += "export $it" },
                                onImport = { events += "import $it" },
                            ),
                        importEnabled = importEnabled,
                    )
                }
            }
        }

    private object PickerStub : ActivityResultRegistryOwner {
        private val picked: Uri = "content://picked/file".toUri()

        override val activityResultRegistry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    dispatchResult(requestCode, picked)
                }
            }
    }
}
