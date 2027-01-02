package app.readylytics.health.core.ui.components

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.cardContainer
import com.patrykandpatrick.vico.compose.cartesian.CartesianDrawingContext
import com.patrykandpatrick.vico.compose.cartesian.decoration.Decoration
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.Position
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.component.TextComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent

private val LABEL_GAP = 2.dp
private val LABEL_PADDING = 3.dp

/** The ends of one range capsule with the text written next to each. */
@Immutable
data class RangeLabel(
    val slot: Int,
    val top: SlotText,
    val bottom: SlotText,
) {
    @Immutable
    data class SlotText(
        val value: Float,
        val text: String,
    )
}

/** Writes both values of each range capsule above and below it. The upper one leads. */
@Composable
fun rememberRangeLabels(labels: List<RangeLabel>): Decoration {
    // Backed by the card's colour, so a reference line behind a label does not run through its digits.
    val background = ShapeComponent(fill = Fill(MaterialTheme.colorScheme.cardContainer), shape = CircleShape)
    val style = MaterialTheme.typography.labelMedium
    val upper =
        rememberTextComponent(
            style = style.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold),
            margins = Insets(vertical = LABEL_GAP),
            padding = Insets(horizontal = LABEL_PADDING),
            background = background,
        )
    val lower =
        rememberTextComponent(
            style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            margins = Insets(vertical = LABEL_GAP),
            padding = Insets(horizontal = LABEL_PADDING),
            background = background,
        )
    return remember(labels, upper, lower) { RangeLabelDecoration(labels, upper, lower) }
}

private class RangeLabelDecoration(
    private val labels: List<RangeLabel>,
    private val upper: TextComponent,
    private val lower: TextComponent,
) : Decoration {
    override fun drawOverLayers(context: CartesianDrawingContext) {
        val geometry = context.plotGeometry() ?: return
        labels.forEach { label ->
            val x = geometry.x(label.slot.toDouble())
            val top = geometry.y(label.top.value.toDouble())
            val bottom = geometry.y(label.bottom.value.toDouble())
            upper.draw(context, label.top.text, x, top, verticalPosition = Position.Vertical.Top)
            lower.draw(context, label.bottom.text, x, bottom, verticalPosition = Position.Vertical.Bottom)
        }
    }
}
