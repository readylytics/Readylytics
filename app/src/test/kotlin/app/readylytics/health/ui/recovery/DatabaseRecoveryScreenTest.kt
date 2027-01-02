package app.readylytics.health.ui.recovery

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.readylytics.health.core.designsystem.FitDashboardTheme
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class DatabaseRecoveryScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val events = mutableListOf<String>()

    @Test
    fun resetHappensOnlyAfterConfirmation() {
        show(DatabaseRecoveryUiState.Idle)

        composeRule.onNodeWithText("Reset database & start fresh").performScrollTo().performClick()
        assertEquals(emptyList<String>(), events)

        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Reset database & start fresh").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete and reset").performClick()
        assertEquals(listOf("reset"), events)
    }

    @Test
    fun anEncryptedBackupAsksForItsPassword() {
        show(DatabaseRecoveryUiState.NeedsPassword(mockk(), previousWasWrong = false))

        composeRule.onNodeWithText("Restore").assertIsNotEnabled()
        composeRule.onNodeWithText("Password").performTextInput("secret")
        composeRule.onNodeWithText("Restore").performClick()

        assertEquals(listOf("restore secret"), events)
    }

    @Test
    fun aFinishedRecoveryOffersOnlyTheRestart() {
        show(DatabaseRecoveryUiState.RestartRequired(restored = true))

        composeRule.onNodeWithText("Reset database & start fresh").assertDoesNotExist()
        composeRule
            .onNodeWithText("Restart app")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(listOf("restart"), events)
    }

    private fun show(state: DatabaseRecoveryUiState) =
        composeRule.setContent {
            FitDashboardTheme { Screen(state) }
        }

    @Composable
    private fun Screen(state: DatabaseRecoveryUiState) =
        DatabaseRecoveryScreen(
            state = state,
            onReset = { events += "reset" },
            onRestore = { _, password -> events += "restore $password" },
            onCancelPassword = { events += "cancel" },
            onRestartApp = { events += "restart" },
        )
}
