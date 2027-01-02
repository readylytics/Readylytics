package app.readylytics.health.feature.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.common.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnboardingImportState(
    val isImporting: Boolean = false,
    val isImported: Boolean = false,
    val error: UiText? = null,
)

/** Takes over settings exported on another device. The first sync that follows fills in the health data. */
@HiltViewModel
class OnboardingImportViewModel
    @Inject
    constructor(
        private val settingsFileService: SettingsFileService,
    ) : ViewModel() {
        private val _state = MutableStateFlow(OnboardingImportState())
        val state: StateFlow<OnboardingImportState> = _state.asStateFlow()

        fun import(location: String) {
            if (_state.value.isImporting) return
            _state.value = OnboardingImportState(isImporting = true)
            viewModelScope.launch {
                _state.value =
                    settingsFileService.import(location).fold(
                        onSuccess = { OnboardingImportState(isImported = true) },
                        onFailure = { OnboardingImportState(error = UiText.StringRes(it.messageRes())) },
                    )
            }
        }

        fun dismissError() {
            _state.value = OnboardingImportState()
        }

        private fun Throwable.messageRes() =
            if (this is InvalidSettingsFileException) {
                R.string.error_settings_file_invalid
            } else {
                R.string.error_settings_file_read
            }
    }
