package app.readylytics.health.feature.settings.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import app.readylytics.health.core.designsystem.dimens
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.designsystem.toHexCode
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.util.logD
import app.readylytics.health.feature.settings.R

private const val DISABLED_ALPHA = 0.38f
private const val MAX_HEX_CODE_LENGTH = 9
private val PREVIEW_SIZE = 56.dp

private fun FallbackThemeColor.labelRes(): Int =
    when (this) {
        FallbackThemeColor.GREEN_PERFORMANCE -> R.string.fallback_color_green_performance
        FallbackThemeColor.BLUE_TRUST -> R.string.fallback_color_blue_trust
        FallbackThemeColor.PURPLE_INSIGHT -> R.string.fallback_color_purple_insight
        FallbackThemeColor.ICON_SIGNATURE -> R.string.fallback_color_icon_signature
        FallbackThemeColor.ICON_ELEMENTS -> R.string.fallback_color_icon_elements
    }

private fun contentColorFor(background: Color): Color =
    if (background.luminance() > 0.179f) Color.Black else Color.White

internal fun parseHexColor(hex: String): Color? {
    val cleanHex = hex.trim().removePrefix("#")
    return try {
        if (cleanHex.length == 6) {
            Color("#FF$cleanHex".toColorInt())
        } else if (cleanHex.length == 8) {
            Color("#$cleanHex".toColorInt())
        } else {
            null
        }
    } catch (e: IllegalArgumentException) {
        logD("CustomColorPicker") { "Invalid color input: ${e.message}" }
        null
    }
}

@Composable
fun CustomColorPicker(
    label: String,
    selectedColor: Color,
    onColorSelected: (Color) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onReset: (() -> Unit)? = null,
    showPresets: Boolean = true,
) {
    val contentAlpha = if (enabled) 1f else DISABLED_ALPHA

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small)) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth().alpha(contentAlpha),
        )
        if (showPresets) {
            PresetSwatches(selectedColor, onColorSelected, enabled, Modifier.alpha(contentAlpha))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smallMedium),
        ) {
            HexCodeField(selectedColor, onColorSelected, enabled, Modifier.weight(1f))
            ColorPreview(selectedColor, contentAlpha)
            if (onReset != null && enabled) {
                IconButton(onClick = onReset, shapes = IconButtonDefaults.shapes()) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.settings_reset_color_desc),
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetSwatches(
    selectedColor: Color,
    onColorSelected: (Color) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.smallMedium),
    ) {
        FallbackThemeColor.entries.forEach { option ->
            val color = Color(option.seedColor)
            PresetSwatch(
                color = color,
                description = stringResource(option.labelRes()),
                isSelected = color.toArgb() == selectedColor.toArgb(),
                enabled = enabled,
                onClick = { onColorSelected(color) },
            )
        }
    }
}

@Composable
private fun PresetSwatch(
    color: Color,
    description: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(MaterialTheme.dimens.avatarMedium)
                .selectable(
                    selected = isSelected && enabled,
                    onClick = onClick,
                    enabled = enabled,
                    role = Role.RadioButton,
                ).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .size(MaterialTheme.dimens.avatarSmall)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width =
                            if (isSelected) MaterialTheme.dimens.borderSelected else MaterialTheme.spacing.default,
                        color = MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                    ),
            contentAlignment = Alignment.Center,
        ) {
            if (isSelected) {
                Icon(imageVector = Icons.Filled.Check, contentDescription = null, tint = contentColorFor(color))
            }
        }
    }
}

/** Text field for a hex code. It keeps what is typed and reports a colour once the code is complete. */
@Composable
private fun HexCodeField(
    selectedColor: Color,
    onColorSelected: (Color) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var hexCode by remember(selectedColor) { mutableStateOf(selectedColor.toHexCode()) }

    OutlinedTextField(
        value = hexCode,
        onValueChange = { input ->
            val filtered = input.filter { it.isHexCodeCharacter() }
            if (filtered.length <= MAX_HEX_CODE_LENGTH) {
                hexCode = filtered
                parseHexColor(filtered)
                    ?.takeIf { it.toArgb() != selectedColor.toArgb() }
                    ?.let(onColorSelected)
            }
        },
        label = { Text(stringResource(R.string.color_picker_hex_code_label)) },
        placeholder = { Text(stringResource(R.string.color_picker_hex_code_placeholder)) },
        singleLine = true,
        enabled = enabled,
        modifier = modifier,
    )
}

private fun Char.isHexCodeCharacter(): Boolean = isDigit() || this in 'a'..'f' || this in 'A'..'F' || this == '#'

@Composable
private fun ColorPreview(
    color: Color,
    contentAlpha: Float,
) {
    Box(
        modifier =
            Modifier
                .size(PREVIEW_SIZE)
                .clip(MaterialTheme.shapes.medium)
                .background(color.copy(alpha = color.alpha * contentAlpha))
                .border(
                    width = MaterialTheme.dimens.borderThin,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = contentAlpha),
                    shape = MaterialTheme.shapes.medium,
                ),
    )
}
