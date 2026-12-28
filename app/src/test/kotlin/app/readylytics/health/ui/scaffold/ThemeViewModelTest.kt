package app.readylytics.health.ui.scaffold

import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class ThemeViewModelTest {
    @Test
    fun `theme flows mirror the stored preferences`() =
        runTest {
            val color = FallbackThemeColor.entries.last()
            val viewModel =
                ThemeViewModel(
                    object : UserPreferencesReader {
                        override val userPreferences =
                            flowOf(
                                UserPreferences(
                                    dynamicColorEnabled = false,
                                    fallbackThemeColor = color,
                                    isCustomPaletteEnabled = true,
                                    customPrimaryColor = 1L,
                                    customSecondaryColor = 2L,
                                    customTertiaryColor = 3L,
                                ),
                            )
                    },
                )

            assertEquals(false, viewModel.dynamicColorFlow.first())
            assertEquals(color, viewModel.fallbackThemeColorFlow.first())
            assertEquals(true, viewModel.isCustomPaletteEnabledFlow.first())
            assertEquals(1L, viewModel.customPrimaryColorFlow.first())
            assertEquals(2L, viewModel.customSecondaryColorFlow.first())
            assertEquals(3L, viewModel.customTertiaryColorFlow.first())
        }
}
