package app.readylytics.health.core.healthconnect.data.healthconnect

import app.readylytics.health.core.healthconnect.domain.sync.HealthConnectRetryPolicy
import androidx.health.connect.client.response.ChangesResponse
import androidx.health.connect.client.HealthConnectClient
import android.os.RemoteException
import androidx.health.connect.client.records.BloodPressureRecord as HealthConnectBloodPressureRecord
import androidx.health.connect.client.records.BodyFatRecord as HealthConnectBodyFatRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord as HealthConnectHeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.Vo2MaxRecord
import androidx.health.connect.client.records.WeightRecord as HealthConnectWeightRecord
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.sync.BloodPressureInput
import app.readylytics.health.core.model.domain.sync.BodyFatInput
import app.readylytics.health.core.model.domain.sync.BodyTemperatureInput
import app.readylytics.health.core.model.domain.sync.HealthIngestionBatch
import app.readylytics.health.core.model.domain.sync.OxygenSaturationInput
import app.readylytics.health.core.model.domain.sync.SleepSessionInput
import app.readylytics.health.core.model.domain.sync.SleepStageInput
import app.readylytics.health.core.model.domain.sync.StepRecordInput
import app.readylytics.health.core.model.domain.sync.Vo2MaxInput
import app.readylytics.health.core.model.domain.sync.WeightInput
import app.readylytics.health.core.model.domain.sync.WorkoutInput
import app.readylytics.health.core.model.domain.util.logW
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ElevationGainedRecord
import app.readylytics.health.core.model.domain.sync.IngestionTokenType

/**
 * Stateless support functions for [HealthChangeSynchronizerImpl], split out to keep that file
 * under the file-size target (R2-ARCH-002). None of these need the synchronizer's injected
 * dependencies -- they operate purely on their parameters.
 */
internal fun recordClassesFor(tokenType: IngestionTokenType): Set<kotlin.reflect.KClass<out Record>> =
    when (tokenType) {
        IngestionTokenType.EXERCISE -> setOf(ExerciseSessionRecord::class)
        IngestionTokenType.STEPS -> setOf(StepsRecord::class)
        IngestionTokenType.BODY_FAT -> setOf(HealthConnectBodyFatRecord::class)
        IngestionTokenType.WEIGHT -> setOf(HealthConnectWeightRecord::class)
        IngestionTokenType.SLEEP -> setOf(SleepSessionRecord::class)
        IngestionTokenType.BLOOD_PRESSURE -> setOf(HealthConnectBloodPressureRecord::class)
        IngestionTokenType.HEART_RATE -> setOf(HealthConnectHeartRateRecord::class)
        IngestionTokenType.HRV -> setOf(HeartRateVariabilityRmssdRecord::class)
        IngestionTokenType.OXYGEN_SATURATION -> setOf(OxygenSaturationRecord::class)
        IngestionTokenType.BODY_TEMPERATURE -> setOf(BodyTemperatureRecord::class)
        IngestionTokenType.VO2_MAX -> setOf(Vo2MaxRecord::class)
        IngestionTokenType.DISTANCE -> setOf(DistanceRecord::class)
        IngestionTokenType.ELEVATION_GAINED -> setOf(ElevationGainedRecord::class)
    }

internal fun recordClassesFor(dataType: HealthDataType): Set<kotlin.reflect.KClass<out Record>> =
    recordClassesFor(IngestionTokenType.fromHealthDataType(dataType))

/** Fewer attempts than a record read gets, because pull-to-refresh waits for this. */
private val CHANGES_RETRY_POLICY = HealthConnectRetryPolicy(maxAttempts = 3)

/** One page of changes. A short outage of Health Connect must not look like an expired token. */
internal suspend fun HealthConnectClient.getChangesWithRetry(token: String): ChangesResponse =
    retryingRead(retryScope = null, policy = CHANGES_RETRY_POLICY) { getChanges(token) }

internal fun isTokenExpiredException(e: Exception): Boolean {
    // The Health Connect client maps ErrorCode.CHANGES_TOKEN_OUTDATED to a RemoteException, so the
    // expired-token signal is detected by concrete type rather than by scanning message text (which
    // was brittle and locale-dependent). A bare RemoteException is an imprecise signal (it can also
    // mean a genuine service failure), so it only counts once [getChangesWithRetry] has used up its
    // attempts; a full resync is safe and idempotent either way.
    // `android.health.connect.HealthConnectException` (API 34+) is deliberately not
    // referenced here — the module's minSdk is 26, and the client already normalizes the platform
    // exception to RemoteException.
    if (containsRemoteException(e)) {
        logW("HealthChangeSyncSupport") {
            "Inferring expired Health Connect change token from RemoteException"
        }
        return true
    }
    return false
}

private fun containsRemoteException(throwable: Throwable): Boolean {
    var current: Throwable? = throwable
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current is RemoteException) return true
        current = current.cause
        depth++
    }
    return false
}

private const val MAX_CAUSE_DEPTH = 10

internal fun getDatesBetween(
    start: Instant,
    end: Instant,
    zoneId: ZoneId,
): Set<LocalDate> {
    val startDate = start.atZone(zoneId).toLocalDate()
    val endDate = end.atZone(zoneId).toLocalDate()
    val dates = mutableSetOf<LocalDate>()
    var current = startDate
    while (!current.isAfter(endDate)) {
        dates.add(current)
        current = current.plusDays(1)
    }
    return dates
}

internal fun getDateFor(
    time: Instant,
    zoneId: ZoneId,
): Set<LocalDate> = setOf(time.atZone(zoneId).toLocalDate())

internal fun getDatesForRecord(
    record: Record,
    zoneId: ZoneId,
): Set<LocalDate> =
    when (record) {
        is SleepSessionRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is ExerciseSessionRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is StepsRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is HealthConnectHeartRateRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is DistanceRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is ElevationGainedRecord -> getDatesBetween(record.startTime, record.endTime, zoneId)
        is HeartRateVariabilityRmssdRecord -> getDateFor(record.time, zoneId)
        is HealthConnectWeightRecord -> getDateFor(record.time, zoneId)
        is HealthConnectBodyFatRecord -> getDateFor(record.time, zoneId)
        is HealthConnectBloodPressureRecord -> getDateFor(record.time, zoneId)
        is OxygenSaturationRecord -> getDateFor(record.time, zoneId)
        is BodyTemperatureRecord -> getDateFor(record.time, zoneId)
        is Vo2MaxRecord -> getDateFor(record.time, zoneId)
        else -> emptySet()
    }

internal fun emptyBatch(
    sleepSessions: List<SleepSessionInput> = emptyList(),
    sleepStages: List<SleepStageInput> = emptyList(),
    workouts: List<WorkoutInput> = emptyList(),
    weights: List<WeightInput> = emptyList(),
    bodyFatSamples: List<BodyFatInput> = emptyList(),
    bloodPressureSamples: List<BloodPressureInput> = emptyList(),
    oxygenSaturationSamples: List<OxygenSaturationInput> = emptyList(),
    bodyTemperatureSamples: List<BodyTemperatureInput> = emptyList(),
    stepRecords: List<StepRecordInput> = emptyList(),
    vo2MaxSamples: List<Vo2MaxInput> = emptyList(),
) = HealthIngestionBatch(
    sleepSessions = sleepSessions, sleepStages = sleepStages, heartRateSamples = emptyList(),
    hrvSamples = emptyList(), workouts = workouts, weights = weights, bodyFatSamples = bodyFatSamples,
    bloodPressureSamples = bloodPressureSamples, oxygenSaturationSamples = oxygenSaturationSamples,
    bodyTemperatureSamples = bodyTemperatureSamples, stepRecords = stepRecords, vo2MaxSamples = vo2MaxSamples,
)
