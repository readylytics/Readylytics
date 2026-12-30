package app.readylytics.health.core.model.domain.model

/** Lowest, highest and average heart rate of one day. */
data class HeartRateDaySummary(
    val minBpm: Int,
    val maxBpm: Int,
    val avgBpm: Int,
)
