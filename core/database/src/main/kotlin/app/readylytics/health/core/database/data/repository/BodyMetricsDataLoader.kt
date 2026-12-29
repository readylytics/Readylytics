package app.readylytics.health.core.database.data.repository

import app.readylytics.health.core.databaseschema.data.local.dao.BloodPressureRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.BodyFatRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.BodyTemperatureRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.OxygenSaturationRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.Vo2MaxRecordDao
import app.readylytics.health.core.databaseschema.data.local.dao.WeightRecordDao
import app.readylytics.health.core.databaseschema.data.local.entity.Vo2MaxRecordEntity
import app.readylytics.health.core.model.domain.model.SleepSession
import app.readylytics.health.core.model.domain.model.Vo2MaxReading
import app.readylytics.health.core.model.domain.repository.LatestBodyMetrics
import app.readylytics.health.core.model.domain.repository.ScoringBodyMetricsSource
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BodyMetricsDataLoader
    @Inject
    constructor(
        private val weightRecordDao: WeightRecordDao,
        private val bodyFatRecordDao: BodyFatRecordDao,
        private val bloodPressureRecordDao: BloodPressureRecordDao,
        private val oxygenSaturationRecordDao: OxygenSaturationRecordDao,
        private val bodyTemperatureRecordDao: BodyTemperatureRecordDao,
        private val vo2MaxRecordDao: Vo2MaxRecordDao,
    ) : ScoringBodyMetricsSource {
        override suspend fun loadAvgSpo2(session: SleepSession?): Float? {
            if (session == null) return null
            val spo2Samples = oxygenSaturationRecordDao.getByTimeRange(session.startTime, session.endTime)
            return if (spo2Samples.isNotEmpty()) {
                spo2Samples.asSequence().map { it.percentage }.average().toFloat()
            } else {
                null
            }
        }

        override suspend fun loadAvgBodyTemp(session: SleepSession?): Float? {
            if (session == null) return null
            val bodyTempSamples = bodyTemperatureRecordDao.getByTimeRange(session.startTime, session.endTime)
            return if (bodyTempSamples.isNotEmpty()) {
                bodyTempSamples.asSequence().map { it.celsius }.average().toFloat()
            } else {
                null
            }
        }

        override suspend fun loadLatestBodyMetrics(nextDayMidnightMs: Long): LatestBodyMetrics {
            val weight = weightRecordDao.getLatestUpTo(nextDayMidnightMs)
            val bodyFat = bodyFatRecordDao.getLatestUpTo(nextDayMidnightMs)
            val bp = bloodPressureRecordDao.getLatestUpTo(nextDayMidnightMs)
            return LatestBodyMetrics(
                weightKg = weight?.weightKg,
                bodyFatPercent = bodyFat?.bodyFatPercent,
                bloodPressureSystolic = bp?.systolicMmHg,
                bloodPressureDiastolic = bp?.diastolicMmHg,
            )
        }

        override suspend fun loadLatestVo2Max(minTimestampMs: Long, endExclusiveMs: Long): Vo2MaxReading? =
            vo2MaxRecordDao.getLatestInRange(minTimestampMs, endExclusiveMs)?.toReading()

        override suspend fun loadVo2MaxRange(fromMs: Long, toMs: Long): List<Vo2MaxReading> =
            vo2MaxRecordDao.getByTimeRange(fromMs, toMs).map { it.toReading() }
    }

private fun Vo2MaxRecordEntity.toReading() = Vo2MaxReading(id = id, timestampMs = timestampMs, vo2Max = vo2Max)
