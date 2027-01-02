package app.readylytics.health.core.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.cardContainer
import app.readylytics.health.core.model.domain.model.MetricStatus
import com.patrykandpatrick.vico.compose.cartesian.data.LineCartesianLayerModel
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.component.ShapeComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt

private const val SELECTED_SCALE = 1.35f
private const val PRESSED_SCALE = 0.6f
private val RING_WIDTH = 3.dp

/** Which values needing attention are marked in their status colour. */
enum class AttentionMarks { EVERY_DAY, FOCUSED_DAY }

/** How the values on a trend line are marked. */
@Immutable
data class TrendMarkStyle(
    val lineColor: Color,
    val marksEachValue: Boolean,
    val attentionMarks: AttentionMarks = AttentionMarks.EVERY_DAY,
)

/**
 * Marks on a trend line: a cookie on the latest value, a diamond on values needing attention, and round
 * dots where there is room for every day. Shape and colour carry the status together.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun rememberTrendMarks(
    style: TrendMarkStyle,
    selection: TrendSelection,
    attention: Map<Int, MetricStatus>,
): LineCartesianLayer.PointProvider {
    val shapes =
        MarkShapes(latest = MaterialShapes.Cookie9Sided.toShape(), attention = MaterialShapes.Diamond.toShape())
    val colors =
        MarkColors(
            line = style.lineColor,
            warning = MetricStatus.WARNING.contentColor(),
            poor = MetricStatus.POOR.contentColor(),
            ring = MaterialTheme.colorScheme.cardContainer,
        )
    val motion = rememberMarkMotion(selection)
    return remember(style, selection, attention, shapes, colors, motion) {
        TrendMarks(style, selection, attention, MarkComponents(shapes, colors), motion)
    }
}

private enum class Mark(
    val size: Dp,
) {
    LATEST(20.dp),
    ATTENTION(15.dp),
    PLAIN(10.dp),
}

private data class MarkShapes(
    val latest: Shape,
    val attention: Shape,
)

private data class MarkColors(
    val line: Color,
    val warning: Color,
    val poor: Color,
    val ring: Color,
)

/** Builds each needed combination of shape and colour once. */
private class MarkComponents(
    private val shapes: MarkShapes,
    private val colors: MarkColors,
) {
    private val components = mutableMapOf<Pair<Mark, MetricStatus?>, ShapeComponent>()

    fun get(
        mark: Mark,
        status: MetricStatus?,
    ): ShapeComponent =
        components.getOrPut(mark to status) {
            ShapeComponent(
                fill = Fill(colorOf(status)),
                shape = shapeOf(mark),
                strokeFill = Fill(colors.ring),
                strokeThickness = RING_WIDTH,
            )
        }

    private fun colorOf(status: MetricStatus?): Color =
        when (status) {
            MetricStatus.WARNING -> colors.warning
            MetricStatus.POOR -> colors.poor
            else -> colors.line
        }

    private fun shapeOf(mark: Mark): Shape =
        when (mark) {
            Mark.LATEST -> shapes.latest
            Mark.ATTENTION -> shapes.attention
            Mark.PLAIN -> CircleShape
        }
}

private class TrendMarks(
    private val style: TrendMarkStyle,
    private val selection: TrendSelection,
    private val attention: Map<Int, MetricStatus>,
    private val components: MarkComponents,
    private val motion: MarkMotion,
) : LineCartesianLayer.PointProvider {
    override fun getPoint(
        entry: LineCartesianLayerModel.Entry,
        extraStore: ExtraStore,
    ): LineCartesianLayer.Point? {
        val slot = entry.x.roundToInt()
        val status = statusAt(slot)
        val mark = markAt(slot, status) ?: return null
        val scale =
            when (slot) {
                selection.selectedSlot -> SELECTED_SCALE * motion.selection.value
                selection.latestSlot -> motion.entrance.value
                else -> 1f
            }
        return LineCartesianLayer.Point(components.get(mark, status), mark.size * scale + RING_WIDTH * 2)
    }

    private fun statusAt(slot: Int): MetricStatus? {
        val isFocused = slot == selection.latestSlot || slot == selection.selectedSlot
        return attention[slot].takeIf { isFocused || style.attentionMarks == AttentionMarks.EVERY_DAY }
    }

    private fun markAt(
        slot: Int,
        status: MetricStatus?,
    ): Mark? =
        when {
            slot == selection.latestSlot -> Mark.LATEST
            status != null -> Mark.ATTENTION
            style.marksEachValue || slot == selection.selectedSlot -> Mark.PLAIN
            else -> null
        }

    // Marks must not widen the layer: linked panels only line up when all layers measure the same.
    override fun getLargestPoint(extraStore: ExtraStore): LineCartesianLayer.Point? = null
}

/** Springs of the marks. They scale marks only, so a spring that overshoots never shows a wrong value. */
@Stable
private class MarkMotion {
    val entrance = Animatable(0f)
    val selection = Animatable(1f)
}

@Composable
private fun rememberMarkMotion(selection: TrendSelection): MarkMotion {
    val motion = remember { MarkMotion() }
    val entranceSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val selectionSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    LaunchedEffect(motion) { motion.entrance.animateTo(1f, entranceSpec) }
    LaunchedEffect(motion, selection) {
        snapshotFlow { selection.selectedSlot }.filterNotNull().collectLatest {
            motion.selection.snapTo(PRESSED_SCALE)
            motion.selection.animateTo(1f, selectionSpec)
        }
    }
    return motion
}
