package app.readylytics.health.data.preferences

import androidx.datastore.core.DataStore
import app.readylytics.health.core.model.domain.sync.ScoringZoneStore
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import javax.inject.Inject

internal class DataStoreScoringZoneStore
    @Inject
    constructor(
        private val dataStore: DataStore<UserPreferencesProto>,
    ) : ScoringZoneStore {
        override suspend fun pendingZone(): ZoneId? =
            dataStore.data
                .first()
                .pendingScoringZoneId
                .takeIf { it.isNotBlank() }
                ?.let(ZoneId::of)

        override suspend fun beginChange(zone: ZoneId) {
            dataStore.updateData { it.toBuilder().setPendingScoringZoneId(zone.id).build() }
        }

        override suspend fun completeChange(zone: ZoneId) {
            dataStore.updateData {
                it
                    .toBuilder()
                    .setScoringZoneId(zone.id)
                    .clearPendingScoringZoneId()
                    .build()
            }
        }

        override suspend fun cancelChange() {
            dataStore.updateData { it.toBuilder().clearPendingScoringZoneId().build() }
        }
    }
