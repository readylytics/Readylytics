package app.readylytics.health.core.model.domain.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.test.assertFailsWith

class PercentileUtilsTest {
    @Test
    fun `percentile returns correct interpolated values`() {
        val list = listOf(10, 20, 30, 40, 50)
        assertEquals(10, list.percentile(0.0))
        assertEquals(20, list.percentile(0.25))
        assertEquals(30, list.percentile(0.5))
        assertEquals(40, list.percentile(0.75))
        assertEquals(50, list.percentile(1.0))
    }

    @Test
    fun `percentile throws on empty list`() {
        assertFailsWith<IllegalArgumentException> {
            emptyList<Int>().percentile(0.5)
        }
    }

    @Test
    fun `weightedPercentile matches unweighted percentile for equal weights`() {
        val values = intArrayOf(10, 20, 30, 40, 50)
        val weights = intArrayOf(1, 1, 1, 1, 1)
        assertEquals(10, weightedPercentile(values, weights, 0.0))
        assertEquals(20, weightedPercentile(values, weights, 0.25))
        assertEquals(30, weightedPercentile(values, weights, 0.5))
        assertEquals(40, weightedPercentile(values, weights, 0.75))
        assertEquals(50, weightedPercentile(values, weights, 1.0))
    }

    @Test
    fun `weightedPercentile matches expanded list for arbitrary weights`() {
        val values = intArrayOf(50, 60, 70, 80)
        val weights = intArrayOf(10, 20, 15, 5) // total weight = 50
        val expanded = ArrayList<Int>()
        for (i in values.indices) {
            repeat(weights[i]) { expanded.add(values[i]) }
        }

        listOf(0.0, 0.05, 0.10, 0.25, 0.50, 0.75, 0.90, 0.95, 1.0).forEach { p ->
            val expectedIndex = ((p * (expanded.size - 1)).let { kotlin.math.round(it) }).toInt()
            val expectedValue = expanded[expectedIndex]
            val actualValue = weightedPercentile(values, weights, p)
            assertEquals("Mismatch for p=$p", expectedValue, actualValue)
        }
    }

    @Test
    fun `weightedPercentile throws on empty array`() {
        assertFailsWith<IllegalArgumentException> {
            weightedPercentile(intArrayOf(), intArrayOf(), 0.5)
        }
    }

    @Test
    fun `weightedPercentile throws on mismatched array sizes`() {
        assertFailsWith<IllegalArgumentException> {
            weightedPercentile(intArrayOf(10, 20), intArrayOf(1), 0.5)
        }
    }

    @Test
    fun `weightedPercentile throws on out of bounds p`() {
        assertFailsWith<IllegalArgumentException> {
            weightedPercentile(intArrayOf(10, 20), intArrayOf(1, 1), -0.1)
        }
        assertFailsWith<IllegalArgumentException> {
            weightedPercentile(intArrayOf(10, 20), intArrayOf(1, 1), 1.1)
        }
    }

    @Test
    fun `weightedPercentile handles single element`() {
        assertEquals(42, weightedPercentile(intArrayOf(42), intArrayOf(100), 0.5))
    }

    @Test
    fun `weightedPercentile handles zero total weight`() {
        assertEquals(42, weightedPercentile(intArrayOf(42, 50), intArrayOf(0, 0), 0.5))
    }

    @Test
    fun `nearestRankPercentile rounds a tie between two ranks to the even one`() {
        // 5% of 51 readings lies exactly between ranks 2 and 3.
        assertEquals(2, (0..50).toList().nearestRankPercentile(5))
        assertEquals(5, (0..100).toList().nearestRankPercentile(5))
        assertEquals(42, listOf(42).nearestRankPercentile(5))
        assertNull(emptyList<Int>().nearestRankPercentile(5))
    }
}
