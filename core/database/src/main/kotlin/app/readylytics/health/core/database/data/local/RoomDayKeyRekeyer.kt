package app.readylytics.health.core.database.data.local

import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.InsightDismissalDao
import app.readylytics.health.core.model.domain.repository.TransactionRunner
import app.readylytics.health.core.model.domain.sync.DayKeyRekeyer
import app.readylytics.health.core.model.domain.util.toLocalDateIn
import app.readylytics.health.core.model.domain.util.toMidnightEpochMilli
import java.time.ZoneId
import javax.inject.Inject

class RoomDayKeyRekeyer
    @Inject
    constructor(
        private val transactionRunner: TransactionRunner,
        private val dailySummaryDao: DailySummaryDao,
        private val insightDismissalDao: InsightDismissalDao,
    ) : DayKeyRekeyer {
        override suspend fun rekey(
            from: ZoneId,
            to: ZoneId,
        ) {
            transactionRunner.runInTransaction {
                val summaries = dailySummaryDao.getAllSummaries()
                if (summaries.needRekey(to) { it.dateMidnightMs }) {
                    // Keys of two days can swap places, so rows are replaced as a whole.
                    dailySummaryDao.deleteAll()
                    dailySummaryDao.upsertAll(
                        summaries.map { it.copy(dateMidnightMs = it.dateMidnightMs.rekeyed(from, to)) },
                    )
                }
                val dismissals = insightDismissalDao.getAll()
                if (dismissals.needRekey(to) { it.dateMidnightMs }) {
                    insightDismissalDao.deleteAll()
                    insightDismissalDao.insertAll(
                        dismissals.map { it.copy(dateMidnightMs = it.dateMidnightMs.rekeyed(from, to)) },
                    )
                }
            }
        }

        /** All rows move in one transaction, so a single midnight of another zone means none has moved yet. */
        private fun <T> List<T>.needRekey(
            to: ZoneId,
            key: (T) -> Long,
        ): Boolean = any { key(it).toLocalDateIn(to).toMidnightEpochMilli(to) != key(it) }

        private fun Long.rekeyed(
            from: ZoneId,
            to: ZoneId,
        ): Long = toLocalDateIn(from).toMidnightEpochMilli(to)
    }
