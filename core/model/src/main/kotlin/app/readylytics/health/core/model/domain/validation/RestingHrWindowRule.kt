package app.readylytics.health.core.model.domain.validation

import app.readylytics.health.core.model.domain.preferences.RestingHrWindow

/** Validates both sides of the wake-up resting-HR window together: neither side is valid alone. */
class RestingHrWindowRule : ValidationRule<RestingHrWindow> {
    override val errorMessage: String =
        "Window: 0–${RestingHrWindow.MAX_BEFORE_MINUTES} min before and " +
            "0–${RestingHrWindow.MAX_AFTER_MINUTES} min after waking, " +
            "at least ${RestingHrWindow.MIN_TOTAL_MINUTES} min in total"

    override fun validate(value: RestingHrWindow): ValidationResult =
        if (value.isValid) ValidationResult.Valid else ValidationResult.Invalid(errorMessage)
}
