package app.readylytics.health.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.ui.common.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import app.readylytics.health.core.ui.R as CoreUiR

data class SettingsFileState(
    val isExporting: Boolean = false,
    val isImporting: Boolean = false,
    val success: UiText? = null,
    val error: UiText? = null,
    val suggestedFileName: String = "readylytics-settings.json",
)

/** Locations are the URIs returned by the system file picker. */
data class SettingsFileActions(
    val onExport: (location: String) -> Unit = {},
    val onImport: (location: String) -> Unit = {},
    val onDismissResult: () -> Unit = {},
)

@HiltViewModel
class SettingsFileViewModel
    @Inject
    constructor(
        private val settingsFileService: SettingsFileService,
        private val resyncController: HistoricalResyncController,
        clock: Clock,
    ) : ViewModel() {
        private val idle =
            SettingsFileState(suggestedFileName = "readylytics-settings-${LocalDate.now(clock)}.json")
        private val _uiState = MutableStateFlow(idle)
        val uiState: StateFlow<SettingsFileState> = _uiState.asStateFlow()

        fun export(location: String) =
            runExclusively(idle.copy(isExporting = true)) {
                settingsFileService.export(location).fold(
                    onSuccess = { idle.copy(success = UiText.StringRes(R.string.settings_file_export_done)) },
                    onFailure = { idle.copy(error = UiText.StringRes(R.string.error_settings_file_write)) },
                )
            }

        fun import(location: String) =
            runExclusively(idle.copy(isImporting = true)) {
                settingsFileService.import(location).fold(
                    onSuccess = {
                        // A full resync, because the devices to read from and the retention may have changed.
                        resyncController.requestHistoricalResync()
                        idle.copy(success = UiText.StringRes(R.string.settings_file_import_done))
                    },
                    onFailure = { idle.copy(error = it.toImportError()) },
                )
            }

        fun dismissResult() {
            if (!_uiState.value.isBusy) _uiState.value = idle
        }

        private fun runExclusively(
            running: SettingsFileState,
            action: suspend () -> SettingsFileState,
        ) {
            if (_uiState.value.isBusy) return
            _uiState.value = running
            viewModelScope.launch { _uiState.value = action() }
        }

        private val SettingsFileState.isBusy get() = isExporting || isImporting
    }

private fun Throwable.toImportError(): UiText =
    UiText.StringRes(
        if (this is InvalidSettingsFileException) {
            CoreUiR.string.error_settings_file_invalid
        } else {
            CoreUiR.string.error_settings_file_read
        },
    )
