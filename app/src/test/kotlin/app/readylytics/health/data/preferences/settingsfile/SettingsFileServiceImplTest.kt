package app.readylytics.health.data.preferences.settingsfile

import android.content.Context
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.model.domain.dashboard.CardConfiguration
import app.readylytics.health.core.model.domain.dashboard.CardConfigurationRepository
import app.readylytics.health.core.model.domain.dashboard.CardId
import app.readylytics.health.core.model.domain.date.ScoringZoneClock
import app.readylytics.health.core.model.domain.preferences.CircadianThresholdPreferences
import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.sleep.SleepLayoutRepository
import app.readylytics.health.core.model.domain.vitals.VitalsLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutDetailLayoutRepository
import app.readylytics.health.core.model.domain.workouts.WorkoutsLayoutRepository
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemConfiguration
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutDetailItemId
import app.readylytics.health.core.model.domain.workouts.detail.WorkoutLayoutType
import app.readylytics.health.core.model.workers.WorkerScheduler
import app.readylytics.health.data.preferences.SettingsRepository
import app.readylytics.health.data.preferences.UserPreferencesProto
import app.readylytics.health.data.preferences.UserPreferencesSerializer
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class SettingsFileServiceImplTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC)
    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private val circadianMinutes = MutableStateFlow<Int?>(35)
    private val circadian =
        mockk<CircadianThresholdPreferences> {
            every { overrideMinutesFlow } returns circadianMinutes
            coEvery { setOverride(any()) } answers { circadianMinutes.value = firstArg() }
        }
    private val dashboard = mockk<CardConfigurationRepository>(relaxed = true)
    private val workoutDetails = mockk<WorkoutDetailLayoutRepository>(relaxed = true)
    private val scheduler = mockk<WorkerScheduler>(relaxed = true)
    private lateinit var dataStore: DataStore<UserPreferencesProto>
    private lateinit var service: SettingsFileServiceImpl

    private val cards = listOf(CardConfiguration(CardId.entries.first(), isVisible = false, position = 3))
    private val details =
        mapOf(
            WorkoutLayoutType.entries.first() to
                listOf(
                    WorkoutDetailItemConfiguration(WorkoutDetailItemId.entries.first(), isVisible = true, position = 0),
                ),
        )

    @Before
    fun setUp() {
        dataStore =
            DataStoreFactory.create(
                UserPreferencesSerializer,
                scope = scope,
            ) { folder.newFile("prefs.pb").also { it.delete() } }
        every { dashboard.dashboardCardConfigurations() } returns flowOf(cards)
        every { workoutDetails.allLayouts() } returns flowOf(details)
        val settings =
            SettingsRepository(
                dataStore = dataStore,
                physiology = mockk(relaxed = true),
                thresholds = mockk(relaxed = true),
                sleep = mockk(relaxed = true),
                ui = mockk(relaxed = true),
                device = mockk(relaxed = true),
                sync = mockk(relaxed = true),
                clock = ScoringZoneClock(clock),
            )
        service =
            SettingsFileServiceImpl(
                context,
                settings,
                SettingsFileLayoutStore(
                    dashboard,
                    emptyLayouts<VitalsLayoutRepository>(),
                    emptyLayouts<SleepLayoutRepository>(),
                    emptyLayouts<WorkoutsLayoutRepository>(),
                    workoutDetails,
                ),
                circadian,
                scheduler,
                clock,
                Dispatchers.Unconfined,
            )
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `an exported file brings the settings back`() =
        runTest {
            dataStore.updateData {
                it
                    .toBuilder()
                    .setHeightCm(181f)
                    .setGender("MALE")
                    .setStepGoal(9_999)
                    .build()
            }
            val file = folder.newFile("settings.json").apply { writeText("x".repeat(100_000)) }
            assertTrue(service.export(file.location()).isSuccess)

            circadianMinutes.value = null
            dataStore.updateData {
                it
                    .toBuilder()
                    .setHeightCm(150f)
                    .clearGender()
                    .setRhrBaselineOverride(50f)
                    .build()
            }
            assertTrue(service.import(file.location()).isSuccess)

            val stored = dataStore.data.first()
            assertEquals(181f, stored.heightCm)
            assertEquals("MALE", stored.gender)
            assertEquals(9_999, stored.stepGoal)
            assertFalse(stored.hasRhrBaselineOverride(), "an override the export did not have is removed")
            assertEquals(35, circadianMinutes.value)
            coVerify { dashboard.updateDashboardCardConfigurations(cards) }
            coVerify { workoutDetails.replaceAll(details) }
            assertContains(file.readText(), "\"circadianThresholdMinutes\": 35")
        }

    @Test
    fun `import applies the background sync setting right away`() =
        runTest {
            import("""{"format":"readylytics-settings","version":1,"data":{"backgroundSyncEnabled":false}}""")
            verify { scheduler.cancelPeriodicSync() }

            import(
                """{"format":"readylytics-settings","version":1,
                "data":{"backgroundSyncEnabled":true,"backgroundSyncIntervalMinutes":60}}""",
            )
            verify { scheduler.schedulePeriodicSync(60L) }
        }

    @Test
    fun `an import keeps the time zone the stored days were cut in`() =
        runTest {
            dataStore.updateData { it.toBuilder().setScoringZoneId("Asia/Tokyo").build() }

            val result = import("""{"format":"readylytics-settings","version":1,"scoring":{"stepGoal":8000}}""")

            assertTrue(result.isSuccess)
            assertEquals("Asia/Tokyo", dataStore.data.first().scoringZoneId)
        }

    @Test
    fun `entries this version does not know are skipped`() =
        runTest {
            val known = CardId.entries.first().name
            val result =
                import(
                    """{"format":"readylytics-settings","version":1,"added":{"later":1},
                    "scoring":{"trimpModel":"FUTURE_MODEL","stepGoal":8000},
                    "layouts":{"dashboardCards":[
                        {"cardId":"REMOVED_CARD","isVisible":true,"position":0},
                        {"cardId":"$known","isVisible":false,"position":3}],
                        "workoutDetails":{"REMOVED_TYPE":[]}}}""",
                )

            assertTrue(result.isSuccess)
            assertEquals(8_000, dataStore.data.first().stepGoal)
            coVerify { dashboard.updateDashboardCardConfigurations(cards) }
            coVerify { workoutDetails.replaceAll(emptyMap()) }
        }

    @Test
    fun `a file that is not ours changes nothing`() =
        runTest {
            val before = dataStore.data.first()

            listOf(
                "not json",
                "{}",
                """{"format":"other-app","version":1}""",
                """{"format":"readylytics-settings","version":2}""",
                "[]",
                "\u0000".repeat(1_100_000),
            ).forEach { content ->
                assertIs<InvalidSettingsFileException>(import(content).exceptionOrNull(), content.take(50))
            }

            assertEquals(before, dataStore.data.first())
            coVerify(exactly = 0) { dashboard.updateDashboardCardConfigurations(any()) }
            coVerify(exactly = 0) { circadian.setOverride(any()) }
        }

    @Test
    fun `a location that cannot be opened is reported as a failure`() =
        runTest {
            val missing = File(folder.root, "missing/settings.json").location()

            assertTrue(service.export(missing).isFailure)
            val error = service.import(missing).exceptionOrNull()
            assertTrue(error != null && error !is InvalidSettingsFileException)
        }

    private suspend fun import(content: String) =
        service.import(folder.newFile().apply { writeText(content) }.location())

    private fun File.location() = toUri().toString()

    private inline fun <reified T : Any> emptyLayouts(): T =
        mockk(relaxed = true) {
            if (this is VitalsLayoutRepository) {
                every { vitalsCardConfigurations() } returns flowOf(emptyList())
                every { vitalsChartConfigurations() } returns flowOf(emptyList())
            }
            if (this is SleepLayoutRepository) {
                every { sleepTopCardConfigurations() } returns flowOf(emptyList())
                every { sleepChartConfigurations() } returns flowOf(emptyList())
                every { sleepMetricCardConfigurations() } returns flowOf(emptyList())
            }
            if (this is WorkoutsLayoutRepository) {
                every { workoutCardConfigurations() } returns flowOf(emptyList())
                every { workoutChartConfigurations() } returns flowOf(emptyList())
                every { workoutHistoryConfigurations() } returns flowOf(emptyList())
            }
        }
}
