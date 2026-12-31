package app.readylytics.health.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.Locale

// Material 3 has no success or warning role. These are seeds only: the visible tones come from
// their tonal palettes, see [statusRoles].
internal val SuccessSeed = Color(0xFF1E8B4A)
internal val WarningSeed = Color(0xFFF57C00)

fun Color.toHexCode(): String = String.format(Locale.ROOT, "#%06X", (0xFFFFFF and this.toArgb()))
