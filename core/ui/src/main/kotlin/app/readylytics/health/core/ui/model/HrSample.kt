package app.readylytics.health.core.ui.model

data class HrSample(
    val timeMs: Long,
    val bpm: Int,
    val zone: Int,
)
