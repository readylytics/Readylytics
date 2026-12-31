package app.readylytics.health.feature.workouts

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.readylytics.health.core.designsystem.neutralCardColors
import app.readylytics.health.core.designsystem.spacing
import app.readylytics.health.core.model.domain.util.ProjectedPoint

private val CONTOUR_PADDING = 16.dp

/**
 * Below this the distance grid stops being a reading aid and turns into noise. The scale ladder
 * keeps cells at 20-50% of the contour, so this only ever trips on a degenerate route.
 */
private val MIN_GRID_CELL = 12.dp

enum class RouteDataState {
    Available,
    PermissionRequired,
    NotAvailable,
}

data class RouteUiState(
    val state: RouteDataState = RouteDataState.NotAvailable,
    val projectedPoints: List<ProjectedPoint> = emptyList(),
    val scaleLabel: String = "",
    /**
     * Scale-bar length as a fraction of the drawn contour's square side. Sized against the real
     * canvas at draw time so the bar's length actually matches [scaleLabel].
     */
    val scaleWidthFraction: Float = 0f,
)

@Composable
fun RouteContourCard(
    uiState: RouteUiState,
    onGrantPermissionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.state == RouteDataState.NotAvailable) return

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = neutralCardColors(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(MaterialTheme.spacing.medium),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
        ) {
            Text(
                text = stringResource(R.string.workout_route_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            when (uiState.state) {
                RouteDataState.PermissionRequired -> RoutePermissionPrompt(onGrantPermissionClick)
                RouteDataState.Available -> RouteContour(uiState)
                RouteDataState.NotAvailable -> Unit
            }
        }
    }
}

@Composable
private fun RoutePermissionPrompt(onGrantPermissionClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = MaterialTheme.spacing.small),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.small),
    ) {
        Text(
            text = stringResource(R.string.workout_route_permission_required_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onGrantPermissionClick,
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(stringResource(R.string.workout_route_grant_permission))
        }
    }
}

@Composable
private fun RouteContour(uiState: RouteUiState) {
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.4f)
                .padding(MaterialTheme.spacing.small),
    ) {
        val colors =
            RouteContourColors(
                route = MaterialTheme.colorScheme.primary,
                start = Color(0xFF4CAF50),
                end = MaterialTheme.colorScheme.error,
                grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.20f),
            )
        val gridDescription = stringResource(R.string.workout_route_grid_content_description, uiState.scaleLabel)
        Canvas(
            modifier =
                Modifier
                    .fillMaxSize()
                    .semantics { contentDescription = gridDescription },
        ) {
            drawRouteContour(uiState.projectedPoints, uiState.scaleWidthFraction, colors)
        }

        if (uiState.scaleLabel.isNotEmpty() && uiState.scaleWidthFraction > 0f) {
            val contourSide = (minOf(maxWidth, maxHeight) - CONTOUR_PADDING * 2).coerceAtLeast(0.dp)
            RouteScaleLegend(
                scaleLabel = uiState.scaleLabel,
                cellWidth = contourSide * uiState.scaleWidthFraction,
                barColor = colors.route,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
            )
        }
    }
}

private data class RouteContourColors(
    val route: Color,
    val start: Color,
    val end: Color,
    val grid: Color,
)

private fun DrawScope.drawRouteContour(
    points: List<ProjectedPoint>,
    gridCellFraction: Float,
    colors: RouteContourColors,
) {
    // RouteProjector emits an aspect-ratio-preserving [0,1] box, so both axes must share one scale
    // factor. Mapping x across the full (wider) canvas would stretch the contour by the 1.4 aspect
    // ratio.
    val side = minOf(size.width, size.height) - 2 * CONTOUR_PADDING.toPx()
    if (points.size < 2 || side <= 0f) return
    val origin = Offset((size.width - side) / 2f, (size.height - side) / 2f)

    fun offsetFor(p: ProjectedPoint) = Offset(origin.x + p.x * side, origin.y + p.y * side)

    drawDistanceGrid(origin, cell = side * gridCellFraction, color = colors.grid)

    val path = Path()
    points.map(::offsetFor).forEachIndexed { i, o ->
        if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
    }
    drawPath(
        path = path,
        color = colors.route,
        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawCircle(color = colors.start, radius = 5.dp.toPx(), center = offsetFor(points.first()))
    drawCircle(color = colors.end, radius = 5.dp.toPx(), center = offsetFor(points.last()))
}

/**
 * RouteProjector normalises by the route's longest dimension, so the contour square's side IS that
 * dimension -- a [cell] of `side * scaleWidthFraction` therefore measures exactly `scaleLabel` on both
 * axes. Lines are anchored to the contour [origin] and extended across the whole canvas so the reader
 * can step off distance anywhere, not just inside the square.
 */
private fun DrawScope.drawDistanceGrid(
    origin: Offset,
    cell: Float,
    color: Color,
) {
    if (cell < MIN_GRID_CELL.toPx()) return
    val stroke = 1.dp.toPx() / 2f
    gridPositions(origin.x, cell, size.width).forEach { x ->
        drawLine(color, Offset(x, 0f), Offset(x, size.height), stroke)
    }
    gridPositions(origin.y, cell, size.height).forEach { y ->
        drawLine(color, Offset(0f, y), Offset(size.width, y), stroke)
    }
}

/** Every position within `0..length` that lies a whole number of [cell]s from [origin]. */
private fun gridPositions(
    origin: Float,
    cell: Float,
    length: Float,
): Sequence<Float> = generateSequence(origin.mod(cell)) { it + cell }.takeWhile { it <= length }

@Composable
private fun RouteScaleLegend(
    scaleLabel: String,
    cellWidth: Dp,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    // The decorative mini-grid that used to sit behind this label is
    // gone -- the real grid now spans the canvas, so the legend only
    // needs an opaque backdrop to stay readable on top of it.
    Column(
        modifier =
            modifier
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                ).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text =
                stringResource(
                    R.string.workout_route_grid_legend,
                    scaleLabel,
                ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        // Exactly one grid cell wide, so the label, the bar and a
        // square on the map all state the same distance.
        Box(
            modifier =
                Modifier
                    .width(cellWidth)
                    .height(3.dp)
                    .padding(top = 1.dp),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawLine(
                    color = barColor,
                    start = Offset(0f, size.height / 2),
                    end = Offset(size.width, size.height / 2),
                    strokeWidth = 2.dp.toPx(),
                )
            }
        }
    }
}
