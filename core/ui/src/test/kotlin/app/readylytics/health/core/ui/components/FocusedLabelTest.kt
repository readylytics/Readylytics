package app.readylytics.health.core.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusedLabelTest {
    @Test
    fun `focused label is not mistaken for the cached plain one`() {
        val focused = focusedLabel("Tue", Color.White).toString()

        assertNotEquals("Tue", focused)
        assertTrue(focused.startsWith("Tue"))
    }
}
