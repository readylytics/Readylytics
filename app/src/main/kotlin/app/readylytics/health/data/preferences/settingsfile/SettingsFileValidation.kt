package app.readylytics.health.data.preferences.settingsfile

import app.readylytics.health.core.model.domain.validation.ValidationResult
import app.readylytics.health.core.model.domain.validation.ValidationRule
import java.time.LocalDate
import java.time.format.DateTimeParseException

private const val ZONE_LIMIT_COUNT = 5

internal fun ValidationRule<String>.accepts(value: Any): Boolean = validate(value.toString()) is ValidationResult.Valid

internal fun <T : Any> T?.orKeep(
    current: T,
    rule: ValidationRule<String>,
): T = this?.takeIf(rule::accepts) ?: current

/** Like [orKeep], but a missing value clears the setting. */
internal fun <T : Any> T?.orKeepOptional(
    current: T?,
    isValid: (T) -> Boolean,
): T? = if (this == null || isValid(this)) this else current

internal fun <T : Comparable<T>> List<T>.isRisingWithin(range: ClosedRange<T>): Boolean =
    size == ZONE_LIMIT_COUNT && all { it in range } && zipWithNext().all { (low, high) -> low < high }

internal fun parseDate(value: String): LocalDate? =
    try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
