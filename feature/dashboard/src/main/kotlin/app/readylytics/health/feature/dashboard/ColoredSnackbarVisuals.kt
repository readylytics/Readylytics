package app.readylytics.health.feature.dashboard

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarVisuals

internal data class ColoredSnackbarVisuals(
    override val message: String,
    val isError: Boolean,
    override val actionLabel: String? = null,
    override val withDismissAction: Boolean = false,
    override val duration: SnackbarDuration = SnackbarDuration.Short,
) : SnackbarVisuals
