package app.readylytics.health.core.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.readylytics.health.core.designsystem.dimens

/** Opacity of a container tinted with the content colour of the card it sits on. */
internal const val TONAL_CONTAINER_ALPHA = 0.12f

private const val DISABLED_ALPHA = 0.38f

/** Small round icon action: a 32dp tonal circle inside a 48dp touch target. */
@Composable
fun TonalIconAction(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentColor: Color = LocalContentColor.current,
    enabled: Boolean = true,
) {
    val containerColor = contentColor.copy(alpha = TONAL_CONTAINER_ALPHA)
    FilledTonalIconButton(
        onClick = onClick,
        shapes =
            IconButtonDefaults.shapes(
                shape = IconButtonDefaults.extraSmallRoundShape,
                pressedShape = IconButtonDefaults.extraSmallPressedShape,
            ),
        enabled = enabled,
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = containerColor,
                disabledContentColor = contentColor.copy(alpha = DISABLED_ALPHA),
            ),
        modifier =
            modifier
                // Outermost, so accessibility services see the whole touch target and not only the circle.
                .semantics(mergeDescendants = true) { this.contentDescription = contentDescription }
                .minimumInteractiveComponentSize()
                .size(MaterialTheme.dimens.iconContainerLarge),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(MaterialTheme.dimens.iconMedium))
    }
}

/**
 * Lets a 48dp action take up only its visible 32dp circle, so it does not make a card header taller.
 * Use it for a single action with nothing clickable directly beside it: the touch target overhangs.
 */
@Composable
fun Modifier.compactTouchTarget(): Modifier =
    size(MaterialTheme.dimens.iconContainerLarge).wrapContentSize(unbounded = true)
