package app.readylytics.health.data.preferences

import androidx.datastore.core.DataStore
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.DeviceSettings
import app.readylytics.health.core.model.domain.repository.HealthDeviceLookup
import dagger.Lazy
import javax.inject.Inject

/**
 * [healthDeviceLookup] is Room-backed and must stay lazy: [SettingsRepository] is resolved before the
 * database readiness check (startup pre-warm, worker construction), and an eager lookup would open
 * Room there and fail.
 */
internal class DevicePreferences
    @Inject
    constructor(
        private val dataStore: DataStore<UserPreferencesProto>,
        private val healthDeviceLookup: Lazy<HealthDeviceLookup>,
    ) : DeviceSettings {
        override suspend fun getAvailableDevices(): List<String> = healthDeviceLookup.get().getAvailableDevices()

        override suspend fun clearDeviceCache() {
            healthDeviceLookup.get().invalidateCache()
        }

        /**
         * One-time migration from the legacy single global "primary device" to the
         * per–data-type selection. Seeds every data type with the previously chosen
         * device so existing users keep their behavior, then clears the legacy field.
         */
        override suspend fun migrateDeviceSelectionIfNeeded() {
            dataStore.updateData { proto ->
                if (proto.deviceByDataTypeMap.isEmpty() && proto.hasPrimaryDeviceName()) {
                    val builder = proto.toBuilder()
                    HealthDataType.entries.forEach { type ->
                        builder.putDeviceByDataType(type.name, proto.primaryDeviceName)
                    }
                    builder.clearPrimaryDeviceName().build()
                } else {
                    proto
                }
            }
        }

        override suspend fun updatePrimaryDevice(deviceName: String?) {
            dataStore.updateData { builder ->
                if (deviceName != null) {
                    builder.toBuilder().setPrimaryDeviceName(deviceName).build()
                } else {
                    builder.toBuilder().clearPrimaryDeviceName().build()
                }
            }
        }

        override suspend fun updateDeviceForDataType(
            dataTypeKey: String,
            deviceLabel: String?,
        ) {
            dataStore.updateData { proto ->
                val builder = proto.toBuilder()
                if (deviceLabel.isNullOrBlank()) {
                    builder.removeDeviceByDataType(dataTypeKey)
                } else {
                    builder.putDeviceByDataType(dataTypeKey, deviceLabel)
                }
                builder.build()
            }
        }

        override suspend fun applyDeviceOverrides(overrides: Map<String, String?>) {
            dataStore.updateData { proto ->
                val builder = proto.toBuilder()
                overrides.forEach { (key, label) ->
                    if (label.isNullOrBlank()) {
                        builder.removeDeviceByDataType(key)
                    } else {
                        builder.putDeviceByDataType(key, label)
                    }
                }
                builder.build()
            }
        }

        override suspend fun updateDeviceChangeNoticeDismissed(dismissed: Boolean) {
            dataStore.updateData { it.toBuilder().setDeviceChangeNoticeDismissed(dismissed).build() }
        }
    }
