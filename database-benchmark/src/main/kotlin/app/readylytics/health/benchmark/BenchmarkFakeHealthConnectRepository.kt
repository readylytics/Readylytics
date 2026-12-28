package app.readylytics.health.benchmark

import app.readylytics.health.core.model.domain.model.DomainBloodPressureRecord
import app.readylytics.health.core.model.domain.model.DomainBodyFatRecord
import app.readylytics.health.core.model.domain.model.DomainBodyTemperatureRecord
import app.readylytics.health.core.model.domain.model.DomainExerciseSessionRecord
import app.readylytics.health.core.model.domain.model.DomainHeartRateRecord
import app.readylytics.health.core.model.domain.model.DomainHrvRecord
import app.readylytics.health.core.model.domain.model.DomainOxygenSaturationRecord
import app.readylytics.health.core.model.domain.model.DomainSleepSessionRecord
import app.readylytics.health.core.model.domain.model.DomainStepsRecord
import app.readylytics.health.core.model.domain.model.DomainVo2MaxRecord
import app.readylytics.health.core.model.domain.model.DomainWeightRecord
import app.readylytics.health.core.model.domain.repository.HealthConnectRepository
import app.readylytics.health.core.model.domain.repository.PermissionStatus
import app.readylytics.health.core.model.domain.repository.ReadOutcome
import app.readylytics.health.core.model.domain.repository.ReadRetryScope
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class BenchmarkFakeHealthConnectRepository(
    var pagesSequence: Sequence<List<DomainHeartRateRecord>> = emptySequence(),
    var stepsPagesSequence: Sequence<List<DomainStepsRecord>> = emptySequence(),
) : HealthConnectRepository {
    var onStepsPageProcessed: (Int) -> Unit = {}
    var stepsOutcome: ReadOutcome<Unit> = ReadOutcome.Available(Unit)

    override val criticalPermissions: Set<String> = emptySet()
    override val requiredPermissions: Set<String> = emptySet()
    override val optionalPermissions: Set<String> = emptySet()
    override val allPermissions: Set<String> = emptySet()
    override val backgroundReadPermission: String = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

    override fun isAvailable(): Boolean = true

    override suspend fun checkPermissions(): PermissionStatus = PermissionStatus.Granted

    override suspend fun hasBodyTemperaturePermission(): Boolean = true

    override suspend fun hasStepsPermission(): Boolean = true

    override suspend fun hasWeightPermission(): Boolean = true

    override suspend fun hasDistancePermission(): Boolean = true

    override suspend fun hasBodyFatPermission(): Boolean = true

    override suspend fun hasBloodPressurePermission(): Boolean = true

    override suspend fun hasOxygenSaturationPermission(): Boolean = true

    override suspend fun hasExerciseRoutesPermission(): Boolean = true

    override suspend fun hasVo2MaxPermission(): Boolean = true

    override suspend fun readSleepSessions(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainSleepSessionRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readHeartRateSamples(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainHeartRateRecord>> = ReadOutcome.Available(pagesSequence.flatten().toList())

    override suspend fun readHrvSamples(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainHrvRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readHeartRateSamplesPaged(
        from: Instant,
        to: Instant,
        startPageToken: String?,
        retryScope: ReadRetryScope?,
        onPage: suspend (records: List<DomainHeartRateRecord>, nextPageToken: String?) -> Unit,
    ): ReadOutcome<Unit> {
        val pages = pagesSequence.toList()
        for (i in pages.indices) {
            val nextToken = if (i < pages.size - 1) "token_${i + 1}" else null
            onPage(pages[i], nextToken)
        }
        return ReadOutcome.Available(Unit)
    }

    override suspend fun readHrvSamplesPaged(
        from: Instant,
        to: Instant,
        startPageToken: String?,
        retryScope: ReadRetryScope?,
        onPage: suspend (records: List<DomainHrvRecord>, nextPageToken: String?) -> Unit,
    ): ReadOutcome<Unit> = ReadOutcome.Available(Unit)

    override suspend fun readExerciseSessions(
        from: Instant,
        to: Instant,
        includeDetails: Boolean,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainExerciseSessionRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readStepsRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainStepsRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readStepsRecordsPaged(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
        onPage: suspend (records: List<DomainStepsRecord>) -> Unit,
    ): ReadOutcome<Unit> {
        for (page in stepsPagesSequence) {
            onPage(page)
            onStepsPageProcessed(page.size)
        }
        return stepsOutcome
    }

    override suspend fun readSteps(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<Long> = ReadOutcome.Available(0L)

    override suspend fun readDailyStepTotals(
        from: Instant,
        to: Instant,
        zoneId: ZoneId,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<Map<LocalDate, Long>> = ReadOutcome.Available(emptyMap())

    override suspend fun discoverDevices(windowDays: Int): List<String> =
        listOf("fixture-origin-0", "fixture-origin-1", "fixture-origin-2")

    override suspend fun readWeightRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainWeightRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readBodyFatRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainBodyFatRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readBloodPressureRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainBloodPressureRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readOxygenSaturationRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainOxygenSaturationRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readBodyTemperatureRecords(
        from: Instant,
        to: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainBodyTemperatureRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readVo2MaxRecords(
        startTime: Instant,
        endTime: Instant,
        retryScope: ReadRetryScope?,
    ): ReadOutcome<List<DomainVo2MaxRecord>> = ReadOutcome.Available(emptyList())

    override suspend fun readExerciseSession(id: String): DomainExerciseSessionRecord? = null
}
