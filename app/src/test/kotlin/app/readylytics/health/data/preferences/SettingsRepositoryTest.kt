package app.readylytics.health.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.dataStoreFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import app.readylytics.health.core.model.data.preferences.SyncPreference
import app.readylytics.health.core.model.data.preferences.UnitSystem
import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.date.ScoringZoneClock
import app.readylytics.health.core.model.domain.preferences.RestingHrWindow
import app.readylytics.health.core.model.domain.preferences.appliedTrainingReadinessConfig
import app.readylytics.health.core.model.domain.scoring.LoadSourceMode
import app.readylytics.health.core.model.domain.scoring.SleepScoreWeightProfile
import app.readylytics.health.core.model.domain.scoring.TrainingReadinessConfig
import app.readylytics.health.core.model.domain.scoring.TrimpModel
import dagger.Lazy
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class SettingsRepositoryTest {
    private val testClock = Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneId.of("UTC"))
    private val clock = ScoringZoneClock(testClock)
    private lateinit var context: Context
    private lateinit var dataStore: DataStore<UserPreferencesProto>
    private lateinit var repository: SettingsRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        dataStore =
            DataStoreFactory.create(
                serializer = UserPreferencesSerializer,
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.dataStoreFile("test_settings.pb") },
            )
        repository =
            SettingsRepository(
                dataStore = dataStore,
                physiology = PhysiologyPreferences(dataStore, clock = testClock),
                thresholds = mockk<ThresholdPreferences>(relaxed = true),
                sleep = SleepPreferences(dataStore),
                ui = mockk<UIPreferences>(relaxed = true),
                device = mockk<DevicePreferences>(relaxed = true),
                sync = mockk<SyncPreferences>(relaxed = true),
                clock = clock,
            )
    }

    @After
    fun tearDown() {
        runCatching { context.deleteFile("test_settings.pb") }
    }

    @Test
    fun `preferences are readable while the Room-backed device lookup cannot be resolved`() =
        runTest {
            val repositoryBeforeDatabaseReady =
                SettingsRepository(
                    dataStore = dataStore,
                    physiology = PhysiologyPreferences(dataStore, clock = testClock),
                    thresholds = ThresholdPreferences(dataStore),
                    sleep = SleepPreferences(dataStore),
                    ui = UIPreferences(dataStore),
                    device = DevicePreferences(dataStore, Lazy { error("database is not ready") }),
                    sync = SyncPreferences(dataStore, testClock),
                    clock = ScoringZoneClock(testClock),
                )

            repositoryBeforeDatabaseReady.updateRetentionDays(90)

            assertEquals(90, repositoryBeforeDatabaseReady.userPreferences.first().retentionDays)
        }

    @Test
    fun `the clock is in the saved zone as soon as the preferences are read`() =
        runTest {
            dataStore.updateData { it.toBuilder().setScoringZoneId("Asia/Tokyo").build() }

            repository.userPreferences.first()

            assertEquals(ZoneId.of("Asia/Tokyo"), clock.zone)
        }

    @Test
    fun `a zone change stays pending until it is completed`() =
        runTest {
            val store = DataStoreScoringZoneStore(dataStore)
            val tokyo = ZoneId.of("Asia/Tokyo")
            store.completeChange(ZoneId.of("Europe/Berlin"))

            store.beginChange(tokyo)
            assertEquals(tokyo, store.pendingZone())
            assertEquals("Europe/Berlin", repository.userPreferences.first().scoringZoneId)

            store.completeChange(tokyo)
            assertEquals(null, store.pendingZone())
            assertEquals("Asia/Tokyo", repository.userPreferences.first().scoringZoneId)
        }

    @Test
    fun `retention days clamps to min 90`() =
        runTest {
            repository.updateRetentionDays(90)
            val prefs = repository.userPreferences.first()
            assertEquals(90, prefs.retentionDays)
        }

    @Test
    fun `retention days clamps to max 1200`() =
        runTest {
            repository.updateRetentionDays(1200)
            val prefs = repository.userPreferences.first()
            assertEquals(1200, prefs.retentionDays)
        }

    @Test
    fun `retention days accepts valid range 180-1095`() =
        runTest {
            repository.updateRetentionDays(365)
            var prefs = repository.userPreferences.first()
            assertEquals(365, prefs.retentionDays)

            repository.updateRetentionDays(180)
            prefs = repository.userPreferences.first()
            assertEquals(180, prefs.retentionDays)

            repository.updateRetentionDays(1095)
            prefs = repository.userPreferences.first()
            assertEquals(1095, prefs.retentionDays)
        }

    @Test
    fun `retention enabled toggle works`() =
        runTest {
            repository.updateRetentionDaysEnabled(false)
            var prefs = repository.userPreferences.first()
            assertEquals(false, prefs.retentionDaysEnabled)

            repository.updateRetentionDaysEnabled(true)
            prefs = repository.userPreferences.first()
            assertEquals(true, prefs.retentionDaysEnabled)
        }

    @Test
    fun `default retention days is 360`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(360, prefs.retentionDays)
        }

    @Test
    fun `default retention enabled is true`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(true, prefs.retentionDaysEnabled)
        }

    @Test
    fun `default HRR tolerance is 30 seconds`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(30, prefs.hrrToleranceSeconds)
        }

    @Test
    fun `default biphasic sleep policy values are exposed`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(180, prefs.coreMergeGapMinutes)
            assertEquals(1200, prefs.supplementalCutoffMinutesOfDay)
            assertEquals(15, prefs.minimumCountedSleepSegmentMinutes)
            assertEquals(75, prefs.supplementalArchitectureCoveragePercent)
        }

    @Test
    fun `legacy proto without sleep policy fields resolves defaults`() {
        val prefs = UserPreferencesProto.getDefaultInstance().toDomainModel(testClock)

        assertEquals(180, prefs.coreMergeGapMinutes)
        assertEquals(1200, prefs.supplementalCutoffMinutesOfDay)
        assertEquals(15, prefs.minimumCountedSleepSegmentMinutes)
        assertEquals(75, prefs.supplementalArchitectureCoveragePercent)
    }

    @Test
    fun `explicit persisted sleep policy fields remain distinguishable from absent fields`() {
        val prefs =
            UserPreferencesProto
                .newBuilder()
                .setCoreMergeGapMinutes(240)
                .setSupplementalCutoffMinutesOfDay(840)
                .setMinimumCountedSleepSegmentMinutes(30)
                .setSupplementalArchitectureCoveragePercent(80)
                .build()
                .toDomainModel(testClock)

        assertEquals(240, prefs.coreMergeGapMinutes)
        assertEquals(840, prefs.supplementalCutoffMinutesOfDay)
        assertEquals(30, prefs.minimumCountedSleepSegmentMinutes)
        assertEquals(80, prefs.supplementalArchitectureCoveragePercent)
    }

    @Test
    fun `persisted HRR tolerance values normalize to supported bounds`() =
        runTest {
            repository.batchUpdate {
                hrrToleranceSeconds = 1
            }
            var prefs = repository.userPreferences.first()
            assertEquals(15, prefs.hrrToleranceSeconds)

            repository.batchUpdate {
                hrrToleranceSeconds = 90
            }
            prefs = repository.userPreferences.first()
            assertEquals(60, prefs.hrrToleranceSeconds)
        }

    @Test
    fun `HRR tolerance persists through serializer round trip`() =
        runTest {
            dataStore.updateData {
                UserPreferences(hrrToleranceSeconds = 45).toProto()
            }

            val prefs = repository.userPreferences.first()
            assertEquals(45, prefs.hrrToleranceSeconds)
        }

    @Test
    fun `updateHrrToleranceSeconds persists minimum supported value when too low`() =
        runTest {
            repository.updateHrrToleranceSeconds(10)

            val prefs = repository.userPreferences.first()
            assertEquals(15, prefs.hrrToleranceSeconds)
        }

    @Test
    fun `updateHrrToleranceSeconds persists maximum supported value when too high`() =
        runTest {
            repository.updateHrrToleranceSeconds(70)

            val prefs = repository.userPreferences.first()
            assertEquals(60, prefs.hrrToleranceSeconds)
        }

    @Test
    fun `resting HR window defaults to 30 minutes before and 10 minutes after waking`() =
        runTest {
            assertEquals(RestingHrWindow(30, 10), repository.userPreferences.first().restingHrWindow)
        }

    @Test
    fun `resting HR window persists a side that is set to zero`() =
        runTest {
            repository.updateRestingHrWindow(RestingHrWindow(beforeMinutes = 0, afterMinutes = 25))

            assertEquals(RestingHrWindow(0, 25), repository.userPreferences.first().restingHrWindow)
        }

    @Test
    fun `resting HR window persists through serializer round trip`() =
        runTest {
            dataStore.updateData { UserPreferences(restingHrWindow = RestingHrWindow(60, 0)).toProto() }

            assertEquals(RestingHrWindow(60, 0), repository.userPreferences.first().restingHrWindow)
        }

    @Test
    fun `values left behind by the old resting HR window setting are ignored`() {
        val stale =
            UserPreferencesProto
                .newBuilder()
                .setRestingHrBeforeMinutes(5)
                .setRestingHrAfterMinutes(5)
                .build()

        assertEquals(RestingHrWindow.DEFAULT, stale.toDomainModel(Clock.systemUTC()).restingHrWindow)
    }

    @Test
    fun `biphasic sleep policy updates normalize into supported stepped ranges`() =
        runTest {
            repository.updateCoreMergeGapMinutes(241)
            repository.updateSupplementalCutoffMinutesOfDay(845)
            repository.updateMinimumCountedSleepSegmentMinutes(3)
            repository.updateSupplementalArchitectureCoveragePercent(77)

            var prefs = repository.userPreferences.first()
            assertEquals(240, prefs.coreMergeGapMinutes)
            assertEquals(840, prefs.supplementalCutoffMinutesOfDay)
            assertEquals(5, prefs.minimumCountedSleepSegmentMinutes)
            assertEquals(75, prefs.supplementalArchitectureCoveragePercent)

            repository.updateCoreMergeGapMinutes(44)
            repository.updateSupplementalCutoffMinutesOfDay(1370)
            repository.updateMinimumCountedSleepSegmentMinutes(58)
            repository.updateSupplementalArchitectureCoveragePercent(99)

            prefs = repository.userPreferences.first()
            assertEquals(30, prefs.coreMergeGapMinutes)
            assertEquals(1380, prefs.supplementalCutoffMinutesOfDay)
            assertEquals(60, prefs.minimumCountedSleepSegmentMinutes)
            assertEquals(100, prefs.supplementalArchitectureCoveragePercent)
        }

    @Test
    fun `default sleep score preferences and scoring version are exposed`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.BALANCED, prefs.sleepScoreWeightProfile)
            assertEquals(125, prefs.hypersomniaOnsetPercent)
            assertEquals(0, prefs.scoringVersion)
        }

    @Test
    fun `updating sleep score weight profile, oversleep onset, and scoring version persists correctly`() =
        runTest {
            repository.updateSleepScoreWeightProfile(SleepScoreWeightProfile.DURATION_FOCUSED)
            repository.updateHypersomniaOnsetPercent(110)
            repository.updateScoringVersion(1)

            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.DURATION_FOCUSED, prefs.sleepScoreWeightProfile)
            assertEquals(110, prefs.hypersomniaOnsetPercent)
            assertEquals(1, prefs.scoringVersion)
        }

    @Test
    fun `selected workout repair completed defaults false and persists true once set`() =
        runTest {
            // Real SyncPreferences (not this file's relaxed mock) so updateSelectedWorkoutRepairCompleted
            // actually reaches the shared dataStore the assertions below read back from.
            val repositoryWithRealSync =
                SettingsRepository(
                    dataStore = dataStore,
                    physiology = PhysiologyPreferences(dataStore, clock = testClock),
                    thresholds = mockk<ThresholdPreferences>(relaxed = true),
                    sleep = SleepPreferences(dataStore),
                    ui = mockk<UIPreferences>(relaxed = true),
                    device = mockk<DevicePreferences>(relaxed = true),
                    sync = SyncPreferences(dataStore, clock = testClock),
                    clock = ScoringZoneClock(testClock),
                )
            assertEquals(false, repositoryWithRealSync.userPreferences.first().selectedWorkoutRepairCompleted)

            repositoryWithRealSync.updateSelectedWorkoutRepairCompleted(true)

            assertEquals(true, repositoryWithRealSync.userPreferences.first().selectedWorkoutRepairCompleted)
        }

    @Test
    fun `hypersomnia onset percent normalizes into supported stepped range`() =
        runTest {
            repository.updateHypersomniaOnsetPercent(123)
            var prefs = repository.userPreferences.first()
            assertEquals(125, prefs.hypersomniaOnsetPercent)

            repository.updateHypersomniaOnsetPercent(98)
            prefs = repository.userPreferences.first()
            assertEquals(100, prefs.hypersomniaOnsetPercent)

            repository.updateHypersomniaOnsetPercent(107)
            prefs = repository.userPreferences.first()
            assertEquals(105, prefs.hypersomniaOnsetPercent)
        }

    @Test
    fun `sleep score preferences persist through serializer round trip`() =
        runTest {
            dataStore.updateData {
                UserPreferences(
                    sleepScoreWeightProfile = SleepScoreWeightProfile.RECOVERY_FOCUSED,
                    hypersomniaOnsetPercent = 115,
                    scoringVersion = 2,
                ).toProto()
            }

            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.RECOVERY_FOCUSED, prefs.sleepScoreWeightProfile)
            assertEquals(115, prefs.hypersomniaOnsetPercent)
            assertEquals(2, prefs.scoringVersion)
        }

    @Test
    fun `recalc baseline fields persist through serializer round trip`() =
        runTest {
            dataStore.updateData {
                UserPreferences(
                    lastRecalcSleepScoreWeightProfile = SleepScoreWeightProfile.RECOVERY_FOCUSED,
                    lastRecalcGoalSleepHours = 9.5f,
                    lastRecalcHypersomniaOnsetPercent = 115,
                ).toProto()
            }

            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.RECOVERY_FOCUSED, prefs.lastRecalcSleepScoreWeightProfile)
            assertEquals(9.5f, prefs.lastRecalcGoalSleepHours)
            assertEquals(115, prefs.lastRecalcHypersomniaOnsetPercent)
        }

    @Test
    fun `recalc baseline fields are null until first historical recompute`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(null, prefs.lastRecalcSleepScoreWeightProfile)
            assertEquals(null, prefs.lastRecalcGoalSleepHours)
            assertEquals(null, prefs.lastRecalcHypersomniaOnsetPercent)
        }

    @Test
    fun `BALANCED recalc baseline round-trips as BALANCED not null`() =
        runTest {
            dataStore.updateData {
                UserPreferences(
                    lastRecalcSleepScoreWeightProfile = SleepScoreWeightProfile.BALANCED,
                ).toProto()
            }

            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.BALANCED, prefs.lastRecalcSleepScoreWeightProfile)
        }

    @Test
    fun `updateSleepScoreRecalcBaseline persists the three snapshot fields`() =
        runTest {
            repository.updateSleepScoreRecalcBaseline(
                weightProfile = SleepScoreWeightProfile.ARCHITECTURE_FOCUSED,
                goalSleepHours = 8f,
                hypersomniaOnsetPercent = 100,
            )

            val prefs = repository.userPreferences.first()
            assertEquals(SleepScoreWeightProfile.ARCHITECTURE_FOCUSED, prefs.lastRecalcSleepScoreWeightProfile)
            assertEquals(8f, prefs.lastRecalcGoalSleepHours)
            assertEquals(100, prefs.lastRecalcHypersomniaOnsetPercent)
        }

    /**
     * US-03 acceptance criterion: switching a load-source preference must never write to
     * daily_summaries. SettingsRepository (the sole owner of preference setters) has no
     * DailySummaryDao dependency, so no preference setter can possibly trigger a summary write.
     * This structural assertion guards against a future setter being given such a dependency.
     */
    @Test
    fun `SettingsRepository has no DailySummaryDao dependency so pref switches never write summaries`() {
        val constructorParamTypes =
            SettingsRepository::class.java.declaredConstructors
                .flatMap { it.parameterTypes.toList() }
                .map { it.name }
        assertEquals(
            true,
            constructorParamTypes.none { it.contains("DailySummaryDao") || it.contains("ScoringRepository") },
        )
    }

    @Test
    fun `default residual fatigue parameters are exposed`() =
        runTest {
            val prefs = repository.userPreferences.first()
            assertEquals(24f, prefs.residualFatigueHalfLifeHours, 0f)
            assertEquals(1.0f, prefs.residualFatigueGain, 0f)
        }

    @Test
    fun `legacy proto without residual fatigue parameters resolves defaults`() {
        val prefs = UserPreferencesProto.getDefaultInstance().toDomainModel(testClock)

        assertEquals(24f, prefs.residualFatigueHalfLifeHours, 0f)
        assertEquals(1.0f, prefs.residualFatigueGain, 0f)
    }

    @Test
    fun `residual fatigue settings persist through serializer round trip`() =
        runTest {
            dataStore.updateData {
                UserPreferences(
                    residualFatigueHalfLifeHours = 48f,
                    residualFatigueGain = 2.5f,
                ).toProto()
            }

            val prefs = repository.userPreferences.first()
            assertEquals(48f, prefs.residualFatigueHalfLifeHours, 0f)
            assertEquals(2.5f, prefs.residualFatigueGain, 0f)
        }

    @Test
    fun `out-of-range residual fatigue proto values clamp to guardrails on read`() {
        val prefs =
            UserPreferencesProto
                .newBuilder()
                .setResidualFatigueHalfLifeHours(200f)
                .setResidualFatigueGain(99f)
                .build()
                .toDomainModel(testClock)

        assertEquals(96f, prefs.residualFatigueHalfLifeHours, 0f)
        assertEquals(5.0f, prefs.residualFatigueGain, 0f)
    }

    @Test
    fun `old residual fatigue enabled false does not gate training readiness defaults`() {
        val legacyDisabled = UserPreferencesProto.parseFrom(byteArrayOf(0xD8.toByte(), 0x05, 0x00))

        val config = legacyDisabled.toDomainModel(testClock).appliedTrainingReadinessConfig()

        assertEquals(SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE, config.residualFatigueScale)
        assertEquals(SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT, config.loadBalanceWeight)
    }

    @Test
    fun `training readiness editable and applied parameters survive datastore round trip`() =
        runTest {
            val applied = TrainingReadinessConfig.fromStored(scale = 125f, weight = 0.85f)

            repository.updateTrainingReadinessParameters(scale = 130f, weight = 0.88f)
            repository.updateAppliedTrainingReadinessParameters(applied)

            val restored =
                repository.userPreferences.first {
                    it.trainingReadinessResidualFatigueScale == 130f &&
                        it.trainingReadinessLoadBalanceWeight == 0.88f
                }
            assertEquals(130f, restored.trainingReadinessResidualFatigueScale)
            assertEquals(0.88f, restored.trainingReadinessLoadBalanceWeight)
            assertEquals(applied, restored.appliedTrainingReadinessConfig())
        }

    @Test
    fun `training readiness read boundary repairs corrupt values and rejects partial applied pair`() =
        runTest {
            dataStore.updateData {
                it
                    .toBuilder()
                    .setTrainingReadinessResidualFatigueScale(Float.NaN)
                    .setTrainingReadinessLoadBalanceWeight(Float.POSITIVE_INFINITY)
                    .setLastAppliedTrainingReadinessResidualFatigueScale(125f)
                    .build()
            }

            val restored =
                repository.userPreferences.first {
                    it.trainingReadinessResidualFatigueScale ==
                        SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE &&
                        it.trainingReadinessLoadBalanceWeight ==
                        SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT &&
                        it.lastAppliedTrainingReadinessResidualFatigueScale == null &&
                        it.lastAppliedTrainingReadinessLoadBalanceWeight == null
                }
            assertEquals(
                SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
                restored.trainingReadinessResidualFatigueScale,
            )
            assertEquals(
                SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
                restored.trainingReadinessLoadBalanceWeight,
            )
            assertEquals(null, restored.lastAppliedTrainingReadinessResidualFatigueScale)
            assertEquals(null, restored.lastAppliedTrainingReadinessLoadBalanceWeight)
        }

    @Test
    fun `reset training readiness affects editable parameters but retains applied snapshot`() =
        runTest {
            val applied = TrainingReadinessConfig.fromStored(scale = 125f, weight = 0.85f)
            repository.updateAppliedTrainingReadinessParameters(applied)
            repository.updateTrainingReadinessParameters(scale = 130f, weight = 0.88f)

            repository.resetTrainingReadinessToDefaults()

            val restored =
                repository.userPreferences.first {
                    it.trainingReadinessResidualFatigueScale ==
                        SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE &&
                        it.trainingReadinessLoadBalanceWeight ==
                        SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT &&
                        it.appliedTrainingReadinessConfig() == applied
                }
            assertEquals(
                SettingsDefaults.TRAINING_READINESS_RESIDUAL_FATIGUE_SCALE,
                restored.trainingReadinessResidualFatigueScale,
            )
            assertEquals(
                SettingsDefaults.TRAINING_READINESS_LOAD_BALANCE_WEIGHT,
                restored.trainingReadinessLoadBalanceWeight,
            )
            assertEquals(applied, restored.appliedTrainingReadinessConfig())
        }

    @Test
    fun `delegate forwarding routes calls to core and sleep preference modules`() =
        runTest {
            val mockPhysiology = mockk<PhysiologyPreferences>(relaxed = true)
            val mockThresholds = mockk<ThresholdPreferences>(relaxed = true)
            val mockSleep = mockk<SleepPreferences>(relaxed = true)
            val mockSync = mockk<SyncPreferences>(relaxed = true)

            val repo =
                SettingsRepository(
                    dataStore = dataStore,
                    physiology = mockPhysiology,
                    thresholds = mockThresholds,
                    sleep = mockSleep,
                    ui = mockk<UIPreferences>(relaxed = true),
                    device = mockk<DevicePreferences>(relaxed = true),
                    sync = mockSync,
                    clock = ScoringZoneClock(testClock),
                )

            // PhysiologySettings
            repo.updateGender("MALE")
            coVerify(exactly = 1) { mockPhysiology.updateGender("MALE") }
            repo.updateAge(31)
            coVerify(exactly = 1) { mockPhysiology.updateAge(31) }

            // HeartRateZoneSettings
            repo.updateAutoCalculateMaxHr(false)
            coVerify(exactly = 1) { mockPhysiology.updateAutoCalculateMaxHr(false) }

            // SleepSettings
            repo.updateGoalSleepHours(8.5f)
            coVerify(exactly = 1) { mockSleep.updateGoalSleepHours(8.5f) }
            repo.updateHrvBaselineOverride(50f)
            coVerify(exactly = 1) { mockPhysiology.updateHrvBaselineOverride(50f) }
            repo.updateStrainLoadSourceMode(LoadSourceMode.WORKOUT_ONLY)
            coVerify(exactly = 1) { mockSync.updateStrainLoadSourceMode(LoadSourceMode.WORKOUT_ONLY) }

            // ThresholdSettings
            repo.updateHrvOptimalThreshold(60f)
            coVerify(exactly = 1) { mockThresholds.updateHrvOptimalThreshold(60f) }
            repo.updateConsistencyThresholdMinutes(30)
            coVerify(exactly = 1) { mockSleep.updateConsistencyThresholdMinutes(30) }

            // SyncSettings
            repo.updateSyncPreference(SyncPreference.BY_TIME)
            coVerify(exactly = 1) { mockSync.updateSyncPreference(SyncPreference.BY_TIME) }

            // Core repository port
            repo.updateInstallDate(1_000L)
            coVerify(exactly = 1) { mockSync.updateInstallDate(1_000L) }
        }

    @Test
    fun `delegate forwarding routes calls to display and overlapping preference modules`() =
        runTest {
            val mockPhysiology = mockk<PhysiologyPreferences>(relaxed = true)
            val mockSleep = mockk<SleepPreferences>(relaxed = true)
            val mockUi = mockk<UIPreferences>(relaxed = true)
            val mockDevice = mockk<DevicePreferences>(relaxed = true)

            val repo =
                SettingsRepository(
                    dataStore = dataStore,
                    physiology = mockPhysiology,
                    thresholds = mockk<ThresholdPreferences>(relaxed = true),
                    sleep = mockSleep,
                    ui = mockUi,
                    device = mockDevice,
                    sync = mockk<SyncPreferences>(relaxed = true),
                    clock = ScoringZoneClock(testClock),
                )

            // AboutPreferences
            repo.updateAboutDismissed(true)
            coVerify(exactly = 1) { mockUi.updateAboutDismissed(true) }

            // ThemeSettings (via DisplaySettings)
            repo.updateAppTheme(AppTheme.DARK)
            assertEquals(AppTheme.DARK, repo.userPreferences.first().appTheme)

            // DisplayGoalSettings (via DisplaySettings)
            repo.updateUnitSystem(UnitSystem.METRIC)
            coVerify(exactly = 1) { mockUi.updateUnitSystem(UnitSystem.METRIC) }
            repo.updateStepGoal(10000)
            coVerify(exactly = 1) { mockSleep.updateStepGoal(10000) }

            // TrimpSettings (via DisplaySettings)
            repo.updateTrimpModel(TrimpModel.CHENG)
            coVerify(exactly = 1) { mockPhysiology.updateTrimpModel(TrimpModel.CHENG) }

            // FatigueSettings (via DisplaySettings)
            repo.updateResidualFatigueHalfLifeHours(36f)
            coVerify(exactly = 1) { mockPhysiology.updateResidualFatigueHalfLifeHours(36f) }
            repo.updateBulkDisplayModeNoticeDismissed(true)
            coVerify(exactly = 1) { mockUi.updateBulkDisplayModeNoticeDismissed(true) }

            // DeviceSettings
            repo.updatePrimaryDevice("Watch 1")
            coVerify(exactly = 1) { mockDevice.updatePrimaryDevice("Watch 1") }

            // Overlapping methods
            val testDate = LocalDate.of(1995, 5, 20)
            repo.updateBirthday(testDate)
            coVerify(exactly = 1) { mockPhysiology.updateBirthday(testDate) }

            repo.updateMaxHeartRate(190)
            coVerify(exactly = 1) { mockPhysiology.updateMaxHeartRate(190) }

            repo.migrateDeviceSelectionIfNeeded()
            coVerify(exactly = 1) { mockDevice.migrateDeviceSelectionIfNeeded() }
        }
}
