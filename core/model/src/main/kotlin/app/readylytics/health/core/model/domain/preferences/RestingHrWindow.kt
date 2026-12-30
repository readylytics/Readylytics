package app.readylytics.health.core.model.domain.preferences

import app.readylytics.health.core.model.data.preferences.SettingsDefaults

/**
 * The window around the end of the core sleep in which the wake-up resting HR is measured:
 * `[wake - beforeMinutes, wake + afterMinutes)`.
 *
 * Construct user or stored input through [of], which rejects or repairs invalid values.
 */
data class RestingHrWindow(
    val beforeMinutes: Int,
    val afterMinutes: Int,
) {
    val isValid: Boolean
        get() =
            beforeMinutes in 0..MAX_BEFORE_MINUTES &&
                afterMinutes in 0..MAX_AFTER_MINUTES &&
                beforeMinutes % STEP_MINUTES == 0 &&
                afterMinutes % STEP_MINUTES == 0 &&
                beforeMinutes + afterMinutes >= MIN_TOTAL_MINUTES

    companion object {
        const val MAX_BEFORE_MINUTES = 60
        const val MAX_AFTER_MINUTES = 30
        const val STEP_MINUTES = 5
        const val MIN_TOTAL_MINUTES = 10

        val DEFAULT =
            RestingHrWindow(
                beforeMinutes = SettingsDefaults.RESTING_HR_WINDOW_BEFORE_MINUTES,
                afterMinutes = SettingsDefaults.RESTING_HR_WINDOW_AFTER_MINUTES,
            )

        /** The given window, or [DEFAULT] as a whole when a side is missing or the pair is invalid. */
        fun of(
            beforeMinutes: Int?,
            afterMinutes: Int?,
        ): RestingHrWindow =
            if (beforeMinutes == null || afterMinutes == null) {
                DEFAULT
            } else {
                RestingHrWindow(beforeMinutes, afterMinutes).takeIf { it.isValid } ?: DEFAULT
            }
    }
}
