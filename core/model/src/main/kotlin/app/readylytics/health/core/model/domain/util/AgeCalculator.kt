package app.readylytics.health.core.model.domain.util

import java.time.LocalDate
import java.time.Period

/** Completed years between [birthDate] and [today]. */
fun ageInYears(
    birthDate: LocalDate,
    today: LocalDate,
): Int = Period.between(birthDate, today).years
