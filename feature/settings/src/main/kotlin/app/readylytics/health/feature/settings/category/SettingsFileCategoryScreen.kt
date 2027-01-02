package app.readylytics.health.feature.settings.category

import androidx.compose.runtime.Composable
import app.readylytics.health.feature.settings.SettingsIntents
import app.readylytics.health.feature.settings.SettingsStates
import app.readylytics.health.feature.settings.backup.SettingsFileSection
import app.readylytics.health.feature.settings.nav.SettingsCategoryId
import app.readylytics.health.feature.settings.nav.SettingsCategoryListItem
import app.readylytics.health.feature.settings.nav.SettingsCategoryScaffold
import app.readylytics.health.feature.settings.search.SettingsItemIds

@Composable
internal fun SettingsFileCategoryScreen(
    states: SettingsStates,
    intents: SettingsIntents,
    controlsEnabled: Boolean,
    highlightItemId: String?,
    onNavigateBack: () -> Unit = {},
) {
    SettingsCategoryScaffold(
        titleRes = SettingsCategoryId.SETTINGS_FILE.titleRes,
        items =
            listOf(
                SettingsCategoryListItem(SettingsItemIds.SETTINGS_FILE) {
                    SettingsFileSection(
                        state = states.settingsFileState,
                        actions = intents.settingsFileActions,
                        importEnabled = controlsEnabled,
                    )
                },
            ),
        highlightItemId = highlightItemId,
        onNavigateBack = onNavigateBack,
    )
}
