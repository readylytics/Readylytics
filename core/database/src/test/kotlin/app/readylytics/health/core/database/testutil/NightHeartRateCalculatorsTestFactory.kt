package app.readylytics.health.core.database.testutil

import app.readylytics.health.core.model.domain.repository.ScoringHistoryRepository
import app.readylytics.health.core.scoring.domain.scoring.sleep.NightHeartRateCalculators
import app.readylytics.health.core.scoring.domain.scoring.sleep.SleepingHrCalculator
import app.readylytics.health.core.scoring.domain.scoring.sleep.WakeRestingHrCalculator

/** The real night heart-rate calculators over [repository], as Hilt wires them in the app. */
internal fun nightHeartRateCalculatorsForTest(repository: ScoringHistoryRepository) =
    NightHeartRateCalculators(SleepingHrCalculator(repository), WakeRestingHrCalculator(repository))
