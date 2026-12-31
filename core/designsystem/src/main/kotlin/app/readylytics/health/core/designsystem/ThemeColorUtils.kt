package app.readylytics.health.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.google.android.material.color.MaterialColors

fun Color.harmonizeWith(primary: Color): Color = Color(MaterialColors.harmonize(this.toArgb(), primary.toArgb()))

fun calculateSecondarySeedColor(primary: Color): Color {
    val hsl = FloatArray(3)
    primary.toHsl(hsl)
    val sSat = maxOf(0.16f, hsl[1] * 0.35f)
    return hslToColor(hsl[0], sSat, hsl[2])
}

fun calculateTertiarySeedColor(primary: Color): Color {
    val hsl = FloatArray(3)
    primary.toHsl(hsl)
    val tHue = (hsl[0] + 60f) % 360f
    val tSat = maxOf(0.24f, hsl[1] * 0.5f)
    return hslToColor(tHue, tSat, hsl[2])
}

/**
 * Dynamically calculates a fresh/peaked accent color from the theme's primary color,
 * harmonized with the active palette and adapted for dark or light theme.
 */
fun calculateFreshColor(
    primary: Color,
    isDark: Boolean,
): Color {
    val hsl = FloatArray(3)
    primary.toHsl(hsl)
    val freshHue = 180f
    val freshSat = maxOf(0.50f, hsl[1] * 0.8f)
    val freshLightness = if (isDark) 0.65f else 0.35f
    return hslToColor(freshHue, freshSat, freshLightness).harmonizeWith(primary)
}

internal fun Color.toHsl(outHsl: FloatArray) {
    val r = red
    val g = green
    val b = blue
    val max = maxOf(r, maxOf(g, b))
    val min = minOf(r, minOf(g, b))

    var h: Float
    val s: Float
    val l = (max + min) / 2f

    if (max == min) {
        h = 0f
        s = 0f
    } else {
        val d = max - min
        s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        h =
            when (max) {
                r -> (g - b) / d + (if (g < b) 6f else 0f)
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            }
        h /= 6f
    }

    outHsl[0] = h * 360f
    outHsl[1] = s
    outHsl[2] = l
}

internal fun hslToColor(
    h: Float,
    s: Float,
    l: Float,
    alpha: Float = 1f,
): Color {
    val r: Float
    val g: Float
    val b: Float

    if (s == 0f) {
        r = l
        g = l
        b = l
    } else {
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        r = hueToRgb(p, q, h / 360f + 1f / 3f)
        g = hueToRgb(p, q, h / 360f)
        b = hueToRgb(p, q, h / 360f - 1f / 3f)
    }

    return Color(
        red = r.coerceIn(0f, 1f),
        green = g.coerceIn(0f, 1f),
        blue = b.coerceIn(0f, 1f),
        alpha = alpha,
    )
}

private fun hueToRgb(
    p: Float,
    q: Float,
    t: Float,
): Float {
    val wrapped = t.mod(1f)
    return when {
        wrapped < 1f / 6f -> p + (q - p) * 6f * wrapped
        wrapped < 1f / 2f -> q
        wrapped < 2f / 3f -> p + (q - p) * (2f / 3f - wrapped) * 6f
        else -> p
    }
}
