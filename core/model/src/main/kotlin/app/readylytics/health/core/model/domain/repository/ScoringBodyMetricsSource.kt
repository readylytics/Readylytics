package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.model.Vo2MaxReading

data class LatestBodyMetrics(
    val weightKg: Float?,
    val bodyFatPercent: Float?,
    val bloodPressureSystolic: Int?,
    val bloodPressureDiastolic: Int?,
)

/** Body measurements and overnight vitals that scoring adds to a day. */
interface ScoringBodyMetricsSource {
    suspend fun loadAvgSpo2(session: SleepSession?): Float?

    suspend fun loadAvgBodyTemp(session: SleepSession?): Float?

    suspend fun loadLatestBodyMetrics(nextDayMidnightMs: Long): LatestBodyMetrics

    suspend fun loadLatestVo2Max(
        minTimestampMs: Long,
        endExclusiveMs: Long,
    ): Vo2MaxReading?

    suspend fun loadVo2MaxRange(
        fromMs: Long,
        toMs: Long,
    ): List<Vo2MaxReading>
}
