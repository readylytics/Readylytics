package app.readylytics.health.core.model.domain.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class AgeCalculatorTest {
    private val birthDate = LocalDate.of(1995, 8, 27)

    @Test
    fun `age changes on the birthday itself`() {
        assertEquals(30, ageInYears(birthDate, LocalDate.of(2026, 8, 26)))
        assertEquals(31, ageInYears(birthDate, LocalDate.of(2026, 8, 27)))
    }

    @Test
    fun `a leap-day birthday counts from March 1 in a common year`() {
        val leapDay = LocalDate.of(2000, 2, 29)

        assertEquals(25, ageInYears(leapDay, LocalDate.of(2026, 2, 28)))
        assertEquals(26, ageInYears(leapDay, LocalDate.of(2026, 3, 1)))
    }
}
