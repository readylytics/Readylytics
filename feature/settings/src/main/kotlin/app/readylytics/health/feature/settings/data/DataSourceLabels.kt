package app.readylytics.health.feature.settings.data

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.readylytics.health.core.model.domain.model.HealthDataCategory
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.feature.settings.R

/** Name to show for a Health Connect source device. Unknown devices keep their own name. */
@Composable
internal fun deviceDisplayName(device: String): String = deviceLabelRes(device)?.let { stringResource(it) } ?: device

@StringRes
private fun deviceLabelRes(device: String): Int? =
    when (device) {
        "This Phone" -> R.string.device_this_phone
        "Google Fit" -> R.string.provider_google_fit
        "Samsung Health (Watch)" -> R.string.provider_samsung_health_watch
        "Samsung Health (Phone)" -> R.string.provider_samsung_health_phone
        "Garmin Connect" -> R.string.provider_garmin_connect
        "Whoop" -> R.string.provider_whoop
        "Oura" -> R.string.provider_oura
        "Strava" -> R.string.provider_strava
        "Withings" -> R.string.provider_withings
        else -> null
    }

@StringRes
internal fun HealthDataCategory.labelRes(): Int =
    when (this) {
        HealthDataCategory.ACTIVITY -> R.string.category_activity
        HealthDataCategory.BODY_MEASUREMENTS -> R.string.category_body_measurements
        HealthDataCategory.SLEEP -> R.string.category_sleep
        HealthDataCategory.VITALS -> R.string.category_vitals
    }

@StringRes
internal fun HealthDataType.labelRes(): Int =
    when (this) {
        HealthDataType.EXERCISE -> R.string.data_type_exercise
        HealthDataType.STEPS -> R.string.data_type_steps
        HealthDataType.BODY_FAT -> R.string.data_type_body_fat
        HealthDataType.WEIGHT -> R.string.data_type_weight
        HealthDataType.SLEEP -> R.string.data_type_sleep
        HealthDataType.BLOOD_PRESSURE -> R.string.data_type_blood_pressure
        HealthDataType.HEART_RATE -> R.string.data_type_heart_rate
        HealthDataType.HRV -> R.string.data_type_hrv
        HealthDataType.OXYGEN_SATURATION -> R.string.data_type_oxygen_saturation
        HealthDataType.BODY_TEMPERATURE -> R.string.data_type_body_temperature
        HealthDataType.VO2_MAX -> R.string.data_type_vo2_max
    }
