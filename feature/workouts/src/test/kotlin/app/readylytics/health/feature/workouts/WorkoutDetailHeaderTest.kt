package app.readylytics.health.feature.workouts

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.readylytics.health.core.designsystem.FitDashboardTheme
import app.readylytics.health.core.model.domain.repository.WorkoutData
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkoutDetailHeaderTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun workoutWithoutHeartRate_saysItIsNotCounted() {
        showHeader(quality = "UNAVAILABLE")

        composeRule.onNodeWithText(NOTE, substring = true).assertIsDisplayed()
    }

    @Test
    fun workoutWithLoadOrNotYetScored_showsNoNote() {
        listOf("RAW", "WARM_APPROXIMATE", "VALIDATED_PRIOR", null).forEach {
            assert(!workout(it).isMissingFromLoad()) { "$it must not be reported as missing" }
        }
    }

    private fun showHeader(quality: String?) {
        composeRule.setContent {
            FitDashboardTheme { WorkoutDetailHeader(workout(quality)) }
        }
    }

    private fun workout(quality: String?) =
        WorkoutData(
            id = "w1",
            startTime = 1000L,
            endTime = 70000L,
            exerciseType = "Running",
            durationMinutes = 30,
            zone1Minutes = 0f,
            zone2Minutes = 0f,
            zone3Minutes = 0f,
            zone4Minutes = 0f,
            zone5Minutes = 0f,
            trimp = 0f,
            avgHr = 0f,
            modelTrimpQuality = quality,
        )

    private companion object {
        const val NOTE = "counted in your training load"
    }
}
