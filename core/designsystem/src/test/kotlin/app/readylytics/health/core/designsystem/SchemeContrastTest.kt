package app.readylytics.health.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.data.preferences.SettingsDefaults
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val MIN_TEXT_CONTRAST = 4.5
private const val MIN_GRAPHIC_CONTRAST = 3.0

/** Every preset and the default custom colour must stay readable in light and dark. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SchemeContrastTest {
    @Test
    fun textRolesAreReadableOnTheirContainers() =
        forEachScheme { name, scheme ->
            listOf(
                "onPrimary" to (scheme.onPrimary to scheme.primary),
                "onPrimaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
                "onSecondary" to (scheme.onSecondary to scheme.secondary),
                "onSecondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
                "onTertiary" to (scheme.onTertiary to scheme.tertiary),
                "onTertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
                "onError" to (scheme.onError to scheme.error),
                "onErrorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
                "inverseOnSurface" to (scheme.inverseOnSurface to scheme.inverseSurface),
            ).forEach { (role, pair) -> assertContrast("$name $role", pair, MIN_TEXT_CONTRAST) }
        }

    @Test
    fun textAndAccentsAreReadableOnPagesAndCards() =
        forEachScheme { name, scheme ->
            val accents =
                mapOf(
                    "onSurface" to scheme.onSurface,
                    "onSurfaceVariant" to scheme.onSurfaceVariant,
                    "primary" to scheme.primary,
                    "error" to scheme.error,
                )
            for ((role, color) in accents) {
                assertContrast("$name $role on page", color to scheme.surface, MIN_TEXT_CONTRAST)
                assertContrast("$name $role on card", color to scheme.cardContainer, MIN_TEXT_CONTRAST)
            }
        }

    @Test
    fun chartColorsAreVisibleOnCards() =
        forEachScheme { name, scheme ->
            assertContrast("$name secondary", scheme.secondary to scheme.cardContainer, MIN_GRAPHIC_CONTRAST)
            assertContrast("$name tertiary", scheme.tertiary to scheme.cardContainer, MIN_GRAPHIC_CONTRAST)
        }

    @Test
    fun successAndWarningAreReadableInEveryRole() =
        forEachScheme { name, scheme, isDark ->
            for ((status, seed) in mapOf("success" to SuccessSeed, "warning" to WarningSeed)) {
                val roles = statusRoles(seed, scheme.primary, isDark)
                assertContrast("$name $status", roles.color to scheme.cardContainer, MIN_TEXT_CONTRAST)
                assertContrast("$name on $status", roles.onColor to roles.color, MIN_TEXT_CONTRAST)
                assertContrast("$name $status container", roles.onContainer to roles.container, MIN_TEXT_CONTRAST)
            }
        }

    private fun forEachScheme(check: (name: String, scheme: ColorScheme) -> Unit) =
        forEachScheme { name, scheme, _ -> check(name, scheme) }

    private fun forEachScheme(check: (name: String, scheme: ColorScheme, isDark: Boolean) -> Unit) {
        for (isDark in listOf(false, true)) {
            val mode = if (isDark) "dark" else "light"
            for (preset in FallbackThemeColor.entries) {
                check("${preset.name} $mode", presetColorScheme(preset, isDark), isDark)
            }
            val custom = expressiveColorScheme(Color(SettingsDefaults.CUSTOM_PRIMARY_COLOR), null, null, isDark)
            check("custom $mode", custom, isDark)
        }
    }

    private fun assertContrast(
        name: String,
        pair: Pair<Color, Color>,
        minimum: Double,
    ) {
        val (lighter, darker) = pair.toList().map { it.luminance() + 0.05 }.sortedDescending()
        val contrast = lighter / darker
        assertTrue("$name has contrast %.2f, expected at least $minimum".format(contrast), contrast >= minimum)
    }
}
