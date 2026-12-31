package app.readylytics.health.core.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.material3.MotionScheme
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ScreenTransitionsTest {
    private val transitions = ScreenTransitions(MotionScheme.expressive())

    @Test
    fun `predictive back animates both screens`() {
        assertNotEquals(EnterTransition.None, transitions.predictivePopEnter())
        assertNotEquals(ExitTransition.None, transitions.predictivePopExit())
    }
}
