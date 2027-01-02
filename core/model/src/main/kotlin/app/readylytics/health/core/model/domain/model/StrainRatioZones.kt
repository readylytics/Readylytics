package app.readylytics.health.core.model.domain.model

private const val SEVERELY_LOW_BELOW = 0.5
private const val OPTIMAL_FROM = 0.8
private const val OPTIMAL_TO = 1.3
private const val ELEVATED_TO = 1.5
private const val HIGH_TO = 2.0

/** Levels of the strain ratio (acute to chronic training load). Both too little and too much load are flagged. */
val StrainRatioZoneBands: List<ZoneBand> =
    listOf(
        ZoneBand(0.0, SEVERELY_LOW_BELOW, HealthZone.CRITICAL),
        ZoneBand(SEVERELY_LOW_BELOW, OPTIMAL_FROM, HealthZone.WARNING),
        ZoneBand(OPTIMAL_FROM, OPTIMAL_TO, HealthZone.OPTIMAL, includesMaximum = true),
        ZoneBand(OPTIMAL_TO, ELEVATED_TO, HealthZone.NEUTRAL, includesMinimum = false, includesMaximum = true),
        ZoneBand(ELEVATED_TO, HIGH_TO, HealthZone.WARNING, includesMinimum = false, includesMaximum = true),
        ZoneBand(HIGH_TO, Double.POSITIVE_INFINITY, HealthZone.CRITICAL, includesMinimum = false),
    )

/** A ratio that is negative or not a number cannot be judged yet. */
fun Float.strainRatioStatus(): MetricStatus =
    takeUnless(Float::isNaN)?.let(StrainRatioZoneBands::zoneOf)?.toMetricStatus() ?: MetricStatus.CALIBRATING
