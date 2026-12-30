package app.readylytics.health.core.scoring.domain.scoring.sleep

import javax.inject.Inject

/** The two heart-rate measures of one night. They are different things and never substitute each other. */
data class NightHeartRateCalculators
    @Inject
    constructor(
        val sleepingHr: SleepingHrCalculator,
        val wakeRestingHr: WakeRestingHrCalculator,
    )
