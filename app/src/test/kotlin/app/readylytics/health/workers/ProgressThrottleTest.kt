package app.readylytics.health.workers

import app.readylytics.health.core.model.domain.sync.ResyncPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class ProgressThrottleTest {
    private val time = TestTimeSource()
    private val throttle = ProgressThrottle(time)

    @Test
    fun `fast updates are reduced to two per second`() {
        val published =
            (1..100).count {
                time += 10.milliseconds
                throttle.shouldPublish(ResyncPhase.RECOMPUTE, it, 1_000)
            }

        assertEquals(2, published)
    }

    @Test
    fun `a new phase and the last step are never skipped`() {
        assertTrue(throttle.shouldPublish(ResyncPhase.INGEST, 1, 2))
        assertFalse(throttle.shouldPublish(ResyncPhase.INGEST, 1, 2))
        assertTrue(throttle.shouldPublish(ResyncPhase.INGEST, 2, 2))
        assertTrue(throttle.shouldPublish(ResyncPhase.RECOMPUTE, 1, 10))
    }
}
