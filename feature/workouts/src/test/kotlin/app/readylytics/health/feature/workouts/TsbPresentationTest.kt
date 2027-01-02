package app.readylytics.health.feature.workouts

import org.junit.Assert.assertEquals
import org.junit.Test

class TsbPresentationTest {
    @Test
    fun `level names change exactly at the zone limits`() {
        val expected =
            mapOf(
                25.1f to R.string.tsb_zone_very_fresh,
                25.0f to R.string.tsb_zone_fresh,
                5.0f to R.string.tsb_zone_fresh,
                4.9f to R.string.tsb_zone_optimal,
                -10.0f to R.string.tsb_zone_optimal,
                -10.1f to R.string.tsb_zone_fatigued,
                -30.0f to R.string.tsb_zone_fatigued,
                -30.1f to R.string.tsb_zone_overreached,
            )

        assertEquals(expected, expected.mapValues { (tsb, _) -> tsbLevelNameRes(tsb) })
    }
}
