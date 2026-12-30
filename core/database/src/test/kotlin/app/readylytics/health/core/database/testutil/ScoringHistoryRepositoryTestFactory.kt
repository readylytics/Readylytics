package app.readylytics.health.core.database.testutil

import app.readylytics.health.core.database.data.local.AuthoritativeHeartRateReader
import app.readylytics.health.core.database.data.repository.ScoringHistoryRepositoryImpl
import app.readylytics.health.core.databaseschema.data.local.dao.DailySummaryDao
import app.readylytics.health.core.databaseschema.data.local.dao.HeartRateDao
import app.readylytics.health.core.databaseschema.data.local.dao.HrvDao
import app.readylytics.health.core.databaseschema.data.local.dao.MinuteBucketDao
import app.readylytics.health.core.databaseschema.data.local.dao.SleepSessionDao
import app.readylytics.health.core.scoring.domain.scoring.CompositeScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.ScoringCalculator
import app.readylytics.health.core.scoring.domain.scoring.strategies.LoadScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.RasScoringStrategy
import app.readylytics.health.core.scoring.domain.scoring.strategies.SleepScoringStrategy

/** The production calculator, which Hilt provides in the app. */
internal fun createScoringCalculatorForTest(): ScoringCalculator =
    CompositeScoringCalculator(
        sleepStrategy = SleepScoringStrategy(LoadScoringStrategy()),
        rasStrategy = RasScoringStrategy(),
        loadStrategy = LoadScoringStrategy(),
    )

/** Builds the history adapter from the DAOs a test already has. */
internal fun createScoringHistoryRepositoryForTest(
    heartRateDao: HeartRateDao,
    hrvDao: HrvDao,
    sleepSessionDao: SleepSessionDao,
    dailySummaryDao: DailySummaryDao,
    minuteBucketDao: MinuteBucketDao,
    scoringCalculator: ScoringCalculator = createScoringCalculatorForTest(),
) = ScoringHistoryRepositoryImpl(
    heartRateDao = heartRateDao,
    hrvDao = hrvDao,
    sleepSessionDao = sleepSessionDao,
    dailySummaryDao = dailySummaryDao,
    authoritativeReader = AuthoritativeHeartRateReader(heartRateDao, minuteBucketDao),
    scoringCalculator = scoringCalculator,
)
