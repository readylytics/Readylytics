package app.readylytics.health.core.ui.components

import app.readylytics.health.core.ui.common.DailyDataPoint
import app.readylytics.health.core.ui.common.TrendGranularity
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrendSlotsTest {
    private val start = LocalDate.of(2026, 1, 10)
    private val startMs = start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun slots(
        days: Int,
        granularity: TrendGranularity,
    ) = trendSlots(TrendPeriod(startMs, days, granularity), ZoneOffset.UTC)

    @Test
    fun `daily ranges have one slot per day`() {
        val slots = slots(days = 7, TrendGranularity.DAILY)

        assertEquals(7, slots.count)
        assertEquals(6, slots.last)
        assertEquals(3, slots.slotOf(3))
        assertEquals(3, slots.dayOffsetOf(3))
        assertNull(slots.slotOf(7))
    }

    @Test
    fun `averages have one evenly spaced slot per month, including partial ones`() {
        val slots = slots(days = 60, TrendGranularity.MONTHLY)

        // Jan 10 to Mar 10 touches three months.
        assertEquals(3, slots.count)
        assertEquals(1, slots.slotWithin(22, 50))
        assertEquals(0, slots.slotOf(slots.dayOffsetOf(0)))
    }

    @Test
    fun `values without a number or outside the range are left out`() {
        val points =
            listOf(DailyDataPoint(2, 30f), DailyDataPoint(0, 10f), DailyDataPoint(1, null), DailyDataPoint(9, 1f))

        assertEquals(
            listOf(SlotValue(0, 10f), SlotValue(2, 30f)),
            slots(days = 7, TrendGranularity.DAILY).valuesOf(points),
        )
    }

    @Test
    fun `each value is marked for a week and for averages but not for thirty days`() {
        assertTrue(TrendPeriod(startMs, 7).marksEachValue)
        assertTrue(TrendPeriod(startMs, 180, TrendGranularity.MONTHLY).marksEachValue)
        assertFalse(TrendPeriod(startMs, 30).marksEachValue)
    }
}
