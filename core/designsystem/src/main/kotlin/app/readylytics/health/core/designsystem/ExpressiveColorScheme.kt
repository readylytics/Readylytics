package app.readylytics.health.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.dynamiccolor.ColorSpec.SpecVersion
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.dynamiccolor.Variant
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import com.materialkolor.scheme.SchemeTonalSpot

/**
 * Builds a full Material 3 Expressive colour scheme (2025 colour spec) from [seed]. Every role comes
 * from a tonal palette, so role pairs keep the contrast the spec guarantees. Optional secondary and
 * tertiary seeds only change the hue of their palettes, never the tone of a role.
 *
 * The error container is the one exception to the 2025 spec: it uses the same tones as [statusRoles],
 * so error, warning and success cards read as one family.
 */
internal fun expressiveColorScheme(
    seed: Color,
    secondarySeed: Color?,
    tertiarySeed: Color?,
    isDark: Boolean,
): ColorScheme {
    val base = tonalSpot(seed, isDark)
    return DynamicScheme(
        sourceColorHct = Hct.fromInt(seed.toArgb()),
        variant = Variant.TONAL_SPOT,
        isDark = isDark,
        contrastLevel = 0.0,
        specVersion = SpecVersion.SPEC_2025,
        primaryPalette = base.primaryPalette,
        secondaryPalette = secondarySeed?.let { tonalSpot(it, isDark).primaryPalette } ?: base.secondaryPalette,
        tertiaryPalette = tertiarySeed?.let { tonalSpot(it, isDark).primaryPalette } ?: base.tertiaryPalette,
        neutralPalette = base.neutralPalette,
        neutralVariantPalette = base.neutralVariantPalette,
        errorPalette = base.errorPalette,
    ).toColorScheme()
}

private fun tonalSpot(
    seed: Color,
    isDark: Boolean,
): DynamicScheme = SchemeTonalSpot(Hct.fromInt(seed.toArgb()), isDark, 0.0, SpecVersion.SPEC_2025)

private fun DynamicScheme.toColorScheme(): ColorScheme =
    ColorScheme(
        primary = Color(primary),
        onPrimary = Color(onPrimary),
        primaryContainer = Color(primaryContainer),
        onPrimaryContainer = Color(onPrimaryContainer),
        inversePrimary = Color(inversePrimary),
        secondary = Color(secondary),
        onSecondary = Color(onSecondary),
        secondaryContainer = Color(secondaryContainer),
        onSecondaryContainer = Color(onSecondaryContainer),
        tertiary = Color(tertiary),
        onTertiary = Color(onTertiary),
        tertiaryContainer = Color(tertiaryContainer),
        onTertiaryContainer = Color(onTertiaryContainer),
        background = Color(background),
        onBackground = Color(onBackground),
        surface = Color(surface),
        onSurface = Color(onSurface),
        surfaceVariant = Color(surfaceVariant),
        onSurfaceVariant = Color(onSurfaceVariant),
        surfaceTint = Color(primary),
        inverseSurface = Color(inverseSurface),
        inverseOnSurface = Color(inverseOnSurface),
        error = Color(error),
        onError = Color(onError),
        errorContainer = Color(errorPalette.tone(if (isDark) 30 else 90)),
        onErrorContainer = Color(errorPalette.tone(if (isDark) 90 else 30)),
        outline = Color(outline),
        outlineVariant = Color(outlineVariant),
        scrim = Color(scrim),
        surfaceBright = Color(surfaceBright),
        surfaceDim = Color(surfaceDim),
        surfaceContainer = Color(surfaceContainer),
        surfaceContainerHigh = Color(surfaceContainerHigh),
        surfaceContainerHighest = Color(surfaceContainerHighest),
        surfaceContainerLow = Color(surfaceContainerLow),
        surfaceContainerLowest = Color(surfaceContainerLowest),
        primaryFixed = Color(primaryFixed),
        primaryFixedDim = Color(primaryFixedDim),
        onPrimaryFixed = Color(onPrimaryFixed),
        onPrimaryFixedVariant = Color(onPrimaryFixedVariant),
        secondaryFixed = Color(secondaryFixed),
        secondaryFixedDim = Color(secondaryFixedDim),
        onSecondaryFixed = Color(onSecondaryFixed),
        onSecondaryFixedVariant = Color(onSecondaryFixedVariant),
        tertiaryFixed = Color(tertiaryFixed),
        tertiaryFixedDim = Color(tertiaryFixedDim),
        onTertiaryFixed = Color(onTertiaryFixed),
        onTertiaryFixedVariant = Color(onTertiaryFixedVariant),
    )

/** Colour, on-colour, container and on-container of a status that Material has no role for. */
internal data class StatusRoles(
    val color: Color,
    val onColor: Color,
    val container: Color,
    val onContainer: Color,
)

internal fun statusRoles(
    seed: Color,
    primary: Color,
    isDark: Boolean,
): StatusRoles {
    val palette = TonalPalette.fromInt(seed.harmonizeWith(primary).toArgb())

    fun tone(value: Int) = Color(palette.tone(value))
    return if (isDark) {
        StatusRoles(tone(80), tone(20), tone(30), tone(90))
    } else {
        StatusRoles(tone(40), tone(100), tone(90), tone(30))
    }
}
