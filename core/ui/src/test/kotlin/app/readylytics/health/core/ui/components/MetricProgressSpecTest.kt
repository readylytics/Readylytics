package app.readylytics.health.core.ui.components

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricProgressSpecTest {
    @Test
    fun `progress rises to its value without passing it`() {
        val animation = TargetBasedAnimation(MetricProgressSpec, Float.VectorConverter, 0f, 0.8f)

        val frames = (0L..animation.durationNanos step FRAME_NANOS).map(animation::getValueFromNanos)

        assertTrue(frames.all { it <= 0.8f })
        assertEquals(frames.sorted(), frames)
        assertEquals(0.8f, animation.getValueFromNanos(animation.durationNanos))
    }

    private companion object {
        const val FRAME_NANOS = 16_000_000L
    }
}
