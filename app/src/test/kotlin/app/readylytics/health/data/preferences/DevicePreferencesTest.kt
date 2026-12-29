package app.readylytics.health.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.repository.HealthDeviceLookup
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class DevicePreferencesTest {
    private val clock = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneId.of("UTC"))
    private lateinit var dataStore: DataStore<UserPreferencesProto>
    private val healthDeviceLookup = mockk<HealthDeviceLookup>(relaxed = true)
    private lateinit var devicePreferences: DevicePreferences

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileName = "device_prefs_${System.nanoTime()}.pb"
        dataStore =
            DataStoreFactory.create(
                serializer = UserPreferencesSerializer,
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.dataStoreFile(fileName) },
            )
        devicePreferences = DevicePreferences(dataStore, Lazy { healthDeviceLookup })
    }

    @Test
    fun `selection updates never resolve the Room-backed device lookup`() =
        runTest {
            var resolutions = 0
            val preferences =
                DevicePreferences(
                    dataStore,
                    Lazy {
                        resolutions += 1
                        healthDeviceLookup
                    },
                )

            preferences.updateDeviceForDataType(HealthDataType.STEPS.name, "Pixel Watch")
            assertEquals(0, resolutions)

            preferences.getAvailableDevices()
            assertEquals(1, resolutions)
        }

    @Test
    fun `updateDeviceForDataType stores selection and toDomainModel exposes it`() =
        runTest {
            devicePreferences.updateDeviceForDataType(HealthDataType.STEPS.name, "Pixel Watch")

            val prefs = dataStore.data.first().toDomainModel(clock)
            assertEquals("Pixel Watch", prefs.deviceByDataType[HealthDataType.STEPS.name])
        }

    @Test
    fun `updateDeviceForDataType with null clears the selection`() =
        runTest {
            devicePreferences.updateDeviceForDataType(HealthDataType.STEPS.name, "Pixel Watch")
            devicePreferences.updateDeviceForDataType(HealthDataType.STEPS.name, null)

            val prefs = dataStore.data.first().toDomainModel(clock)
            assertNull(prefs.deviceByDataType[HealthDataType.STEPS.name])
        }

    @Test
    fun `migration seeds all data types from legacy primary device and clears it`() =
        runTest {
            dataStore.updateData { it.toBuilder().setPrimaryDeviceName("Legacy Watch").build() }

            devicePreferences.migrateDeviceSelectionIfNeeded()

            val proto = dataStore.data.first()
            assertFalse(proto.hasPrimaryDeviceName())
            HealthDataType.entries.forEach { type ->
                assertEquals("Legacy Watch", proto.deviceByDataTypeMap[type.name])
            }
        }

    @Test
    fun `migration is a no-op when per-type selections already exist`() =
        runTest {
            devicePreferences.updateDeviceForDataType(HealthDataType.SLEEP.name, "Oura")
            dataStore.updateData { it.toBuilder().setPrimaryDeviceName("Legacy Watch").build() }

            devicePreferences.migrateDeviceSelectionIfNeeded()

            val proto = dataStore.data.first()
            // Existing per-type map preserved; legacy field left untouched.
            assertEquals("Oura", proto.deviceByDataTypeMap[HealthDataType.SLEEP.name])
            assertEquals(1, proto.deviceByDataTypeMap.size)
        }

    @Test
    fun `available devices and cache invalidation go through the device lookup port`() =
        runTest {
            coEvery { healthDeviceLookup.getAvailableDevices() } returns listOf("Oura", "Pixel Watch")

            assertEquals(listOf("Oura", "Pixel Watch"), devicePreferences.getAvailableDevices())
            devicePreferences.clearDeviceCache()

            verify(exactly = 1) { healthDeviceLookup.invalidateCache() }
        }
}
