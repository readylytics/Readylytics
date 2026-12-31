package app.readylytics.health.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.SettingsDefaults

private val AppShapes = Shapes()

private data class ThemeHolder(
    val colorScheme: ColorScheme,
    val semanticColors: StatusColors,
    val extendedColors: ExtendedColors,
)

private data class ColorSchemeParams(
    val dynamicColor: Boolean,
    val darkTheme: Boolean,
    val customPrimaryColor: Long,
    val customSecondaryColor: Long,
    val customTertiaryColor: Long,
    val isCustomPaletteEnabled: Boolean,
    val fallbackThemeColor: FallbackThemeColor,
    val context: android.content.Context,
)

data class StatusColors(
    val optimal: Color,
    val neutral: Color,
    val warning: Color,
    val poor: Color,
)

// Fallback only. Live, theme-aware values are always supplied by [FitDashboardTheme]. These defaults
// serve the rare read outside the theme (e.g. an unwrapped @Preview): the light default preset.
val LocalStatusColors = staticCompositionLocalOf { fallbackThemeHolder.semanticColors }

data class ExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val neutralContainer: Color,
    val onNeutralContainer: Color,
)

val LocalExtendedColors = staticCompositionLocalOf { fallbackThemeHolder.extendedColors }

private val fallbackThemeHolder: ThemeHolder by lazy {
    buildThemeHolder(presetColorScheme(FallbackThemeColor.GREEN_PERFORMANCE, isDark = false), isDark = false)
}

internal fun presetColorScheme(
    preset: FallbackThemeColor,
    isDark: Boolean,
): ColorScheme =
    expressiveColorScheme(
        seed = Color(preset.primaryColor),
        secondarySeed = Color(preset.secondaryColor),
        tertiarySeed = Color(preset.tertiaryColor),
        isDark = isDark,
    )

private fun buildThemeHolder(
    colorScheme: ColorScheme,
    isDark: Boolean,
): ThemeHolder {
    val extendedColors = resolveExtendedColors(isDark, colorScheme)
    return ThemeHolder(
        colorScheme = colorScheme,
        semanticColors =
            StatusColors(
                optimal = extendedColors.success,
                neutral = colorScheme.onSurfaceVariant,
                warning = extendedColors.warning,
                poor = colorScheme.error,
            ),
        extendedColors = extendedColors,
    )
}

private fun resolveColorScheme(params: ColorSchemeParams): ColorScheme {
    val secondarySeed =
        if (params.isCustomPaletteEnabled) Color(params.customSecondaryColor) else null
    val tertiarySeed =
        if (params.isCustomPaletteEnabled) Color(params.customTertiaryColor) else null

    val matchingPreset =
        if (params.isCustomPaletteEnabled) {
            FallbackThemeColor.entries.find { it.primaryColor == params.customPrimaryColor }
        } else {
            params.fallbackThemeColor
        }

    return when {
        params.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (params.darkTheme) {
                dynamicDarkColorScheme(params.context)
            } else {
                dynamicLightColorScheme(params.context)
            }
        }

        matchingPreset != null -> presetColorScheme(matchingPreset, params.darkTheme)

        else ->
            expressiveColorScheme(
                seed = Color(params.customPrimaryColor),
                secondarySeed = secondarySeed,
                tertiarySeed = tertiarySeed,
                isDark = params.darkTheme,
            )
    }
}

private fun resolveExtendedColors(
    darkTheme: Boolean,
    colorScheme: ColorScheme,
): ExtendedColors {
    val success = statusRoles(SuccessSeed, colorScheme.primary, darkTheme)
    val warning = statusRoles(WarningSeed, colorScheme.primary, darkTheme)
    return ExtendedColors(
        success = success.color,
        onSuccess = success.onColor,
        successContainer = success.container,
        onSuccessContainer = success.onContainer,
        warning = warning.color,
        onWarning = warning.onColor,
        warningContainer = warning.container,
        onWarningContainer = warning.onContainer,
        neutralContainer = colorScheme.primaryContainer,
        onNeutralContainer = colorScheme.onPrimaryContainer,
    )
}

@Composable
fun FitDashboardTheme(
    appTheme: AppTheme = AppTheme.SYSTEM,
    dynamicColor: Boolean = true,
    fallbackThemeColor: FallbackThemeColor = FallbackThemeColor.GREEN_PERFORMANCE,
    isCustomPaletteEnabled: Boolean = false,
    customSecondaryColor: Long = 0L,
    customTertiaryColor: Long = 0L,
    customPrimaryColor: Long = SettingsDefaults.CUSTOM_PRIMARY_COLOR,
    content: @Composable () -> Unit,
) {
    val darkTheme =
        when (appTheme) {
            AppTheme.LIGHT -> false
            AppTheme.DARK -> true
            AppTheme.SYSTEM -> isSystemInDarkTheme()
        }

    val params =
        ColorSchemeParams(
            dynamicColor = dynamicColor,
            darkTheme = darkTheme,
            customPrimaryColor = customPrimaryColor,
            customSecondaryColor = customSecondaryColor,
            customTertiaryColor = customTertiaryColor,
            isCustomPaletteEnabled = isCustomPaletteEnabled,
            fallbackThemeColor = fallbackThemeColor,
            context = LocalContext.current,
        )
    val themeHolder = remember(params) { buildThemeHolder(resolveColorScheme(params), darkTheme) }

    val spacing = remember { Spacing() }
    val dimens = remember { Dimens() }

    CompositionLocalProvider(
        LocalExtendedColors provides themeHolder.extendedColors,
        LocalStatusColors provides themeHolder.semanticColors,
        LocalSpacing provides spacing,
        LocalDimens provides dimens,
    ) {
        MaterialExpressiveTheme(
            colorScheme = themeHolder.colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = AppShapes,
            typography = Typography,
            content = content,
        )
    }
}
