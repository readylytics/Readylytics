package app.readylytics.health.core.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration

private const val GUIDE_ALPHA = 0.7f
private val GUIDE_WIDTH = 3.dp

/** Rounded bar behind the picked day. Nothing is drawn while only the latest day is in focus. */
@Composable
internal fun rememberSelectionGuide(selection: TrendSelection): Decoration {
    val color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = GUIDE_ALPHA)
    return remember(selection, color) { SelectionGuideDecoration(selection, color) }
}

private class SelectionGuideDecoration(
    private val selection: TrendSelection,
    private val color: Color,
) : Decoration {
    override fun drawUnderLayers(context: CartesianDrawingContext) {
        val selectedSlot = selection.selectedSlot ?: return
        val geometry = context.plotGeometry() ?: return
        val width = with(context) { GUIDE_WIDTH.pixels }
        context.mutableDrawScope.drawRoundRect(
            color = color,
            topLeft = Offset(geometry.x(selectedSlot.toDouble()) - width / 2f, geometry.bounds.top),
            size = Size(width, geometry.bounds.height),
            cornerRadius = CornerRadius(width / 2f),
        )
    }
}
