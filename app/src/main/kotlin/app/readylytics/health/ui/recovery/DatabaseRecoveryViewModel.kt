package app.readylytics.health.ui.recovery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.data.recovery.DatabaseRecoveryManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface DatabaseRecoveryUiState {
    data object Idle : DatabaseRecoveryUiState

    data object Working : DatabaseRecoveryUiState

    data object ResetFailed : DatabaseRecoveryUiState

    /** The process must restart: everything created before recovery still refers to the old database. */
    data object RestartRequired : DatabaseRecoveryUiState
}

@HiltViewModel
class DatabaseRecoveryViewModel
    @Inject
    constructor(
        private val recoveryManager: DatabaseRecoveryManager,
    ) : ViewModel() {
        private val _state = MutableStateFlow<DatabaseRecoveryUiState>(DatabaseRecoveryUiState.Idle)
        val state: StateFlow<DatabaseRecoveryUiState> = _state.asStateFlow()

        fun reset() {
            if (_state.value == DatabaseRecoveryUiState.Working) return
            _state.value = DatabaseRecoveryUiState.Working
            viewModelScope.launch {
                _state.value =
                    try {
                        recoveryManager.reset()
                        DatabaseRecoveryUiState.RestartRequired
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logE(TAG, e) { "Database recovery failed" }
                        DatabaseRecoveryUiState.ResetFailed
                    }
            }
        }

        private companion object {
            const val TAG = "DatabaseRecovery"
        }
    }
