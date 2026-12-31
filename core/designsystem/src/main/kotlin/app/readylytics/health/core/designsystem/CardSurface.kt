package app.readylytics.health.core.designsystem

import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The one container role of every card without a status tint, so neighbouring cards always match. */
val ColorScheme.cardContainer: Color
    get() = surfaceContainer

@Composable
fun neutralCardColors(): CardColors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.cardContainer)
