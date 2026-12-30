package app.readylytics.health.data.preferences

import androidx.datastore.core.DataStore
import app.readylytics.health.core.model.data.preferences.AppTheme
import app.readylytics.health.core.model.data.preferences.FallbackThemeColor
import app.readylytics.health.core.model.domain.preferences.ThemeSettings

internal class ThemePreferences(
    private val dataStore: DataStore<UserPreferencesProto>,
) : ThemeSettings {
    override suspend fun updateAppTheme(theme: AppTheme) {
        dataStore.updateData {
            it
                .toBuilder()
                .setAppTheme(
                    when (theme) {
                        AppTheme.SYSTEM -> AppThemeProto.THEME_SYSTEM
                        AppTheme.LIGHT -> AppThemeProto.THEME_LIGHT
                        AppTheme.DARK -> AppThemeProto.THEME_DARK
                    },
                ).build()
        }
    }

    override suspend fun updateDynamicColorEnabled(enabled: Boolean) {
        dataStore.updateData { it.toBuilder().setDynamicColorEnabled(enabled).build() }
    }

    override suspend fun updateFallbackThemeColor(color: FallbackThemeColor) {
        dataStore.updateData {
            it
                .toBuilder()
                .setFallbackThemeColor(color.toProto())
                .build()
        }
    }

    override suspend fun updateCustomPaletteEnabled(enabled: Boolean) {
        dataStore.updateData { it.toBuilder().setIsCustomPaletteEnabled(enabled).build() }
    }

    override suspend fun updateCustomPrimaryColor(color: Long) {
        dataStore.updateData { it.toBuilder().setCustomPrimaryColor(color).build() }
    }

    override suspend fun updateCustomSecondaryColor(color: Long) {
        dataStore.updateData { it.toBuilder().setCustomSecondaryColor(color).build() }
    }

    override suspend fun updateCustomTertiaryColor(color: Long) {
        dataStore.updateData { it.toBuilder().setCustomTertiaryColor(color).build() }
    }
}
