package app.readylytics.health.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
    val iconColor = if (enabled) contentColor else contentColor.copy(alpha = DISABLED_ALPHA)
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier =
            modifier
                .size(MaterialTheme.dimens.minTouchTarget)
                .semantics { this.contentDescription = contentDescription },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(MaterialTheme.dimens.iconContainerLarge)
                    .background(contentColor.copy(alpha = TONAL_CONTAINER_ALPHA), CircleShape),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(MaterialTheme.dimens.iconMedium),
            )
        }
    }
}

/**
 * Lets a 48dp action take up only its visible 32dp circle, so it does not make a card header taller.
 * Use it for a single action with nothing clickable directly beside it: the touch target overhangs.
 */
@Composable
fun Modifier.compactTouchTarget(): Modifier =
    size(MaterialTheme.dimens.iconContainerLarge).wrapContentSize(unbounded = true)
