package app.readylytics.health.core.model.domain.model

data class Vo2MaxReading(
    val id: String,
    val timestampMs: Long,
    val vo2Max: Float,
)
