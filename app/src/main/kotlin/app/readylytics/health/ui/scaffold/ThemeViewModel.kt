package app.readylytics.health.ui.scaffold

import androidx.lifecycle.ViewModel
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@HiltViewModel
class ThemeViewModel
    @Inject
    constructor(
        userPreferencesReader: UserPreferencesReader,
    ) : ViewModel() {
        private val userPreferences = userPreferencesReader.userPreferences

        val dynamicColorFlow: Flow<Boolean> = userPreferences.map { it.dynamicColorEnabled }
        val fallbackThemeColorFlow: Flow<FallbackThemeColor> = userPreferences.map { it.fallbackThemeColor }
        val isCustomPaletteEnabledFlow: Flow<Boolean> = userPreferences.map { it.isCustomPaletteEnabled }
        val customSecondaryColorFlow: Flow<Long> = userPreferences.map { it.customSecondaryColor }
        val customTertiaryColorFlow: Flow<Long> = userPreferences.map { it.customTertiaryColor }
        val customPrimaryColorFlow: Flow<Long> = userPreferences.map { it.customPrimaryColor }
    }
