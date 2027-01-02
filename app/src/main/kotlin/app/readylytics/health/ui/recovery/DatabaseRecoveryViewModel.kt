package app.readylytics.health.ui.recovery

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.domain.backup.RestoreResult
import app.readylytics.health.core.model.domain.backup.WrongBackupPasswordException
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

    data class NeedsPassword(
        val backup: Uri,
        val previousWasWrong: Boolean,
    ) : DatabaseRecoveryUiState

    data object RestoreFailed : DatabaseRecoveryUiState

    data object ResetFailed : DatabaseRecoveryUiState

    /** The process must restart: everything created before recovery still refers to the old database. */
    data class RestartRequired(
        val restored: Boolean,
    ) : DatabaseRecoveryUiState
}

@HiltViewModel
class DatabaseRecoveryViewModel
    @Inject
    constructor(
        private val recoveryManager: DatabaseRecoveryManager,
    ) : ViewModel() {
        private val _state = MutableStateFlow<DatabaseRecoveryUiState>(DatabaseRecoveryUiState.Idle)
        val state: StateFlow<DatabaseRecoveryUiState> = _state.asStateFlow()

        fun reset() =
            recover(onError = DatabaseRecoveryUiState.ResetFailed) {
                recoveryManager.reset()
                DatabaseRecoveryUiState.RestartRequired(restored = false)
            }

        fun restore(
            backup: Uri,
            password: String? = null,
        ) = recover(onError = DatabaseRecoveryUiState.RestoreFailed) {
            when (val result = recoveryManager.restore(backup, password)) {
                is RestoreResult.Failure ->
                    if (result.cause is WrongBackupPasswordException) {
                        DatabaseRecoveryUiState.NeedsPassword(backup, previousWasWrong = password != null)
                    } else {
                        logE(TAG, result.cause) { "Restore during key recovery failed" }
                        DatabaseRecoveryUiState.RestoreFailed
                    }
                // Startup recovery finishes the remaining preferences after the restart.
                is RestoreResult.PartialSuccessRequiresRestart,
                RestoreResult.Success,
                RestoreResult.SuccessRequiresRestart,
                -> DatabaseRecoveryUiState.RestartRequired(restored = true)
            }
        }

        fun cancelPasswordEntry() {
            if (_state.value is DatabaseRecoveryUiState.NeedsPassword) _state.value = DatabaseRecoveryUiState.Idle
        }

        private fun recover(
            onError: DatabaseRecoveryUiState,
            action: suspend () -> DatabaseRecoveryUiState,
        ) {
            if (_state.value == DatabaseRecoveryUiState.Working) return
            _state.value = DatabaseRecoveryUiState.Working
            viewModelScope.launch {
                _state.value =
                    try {
                        action()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logE(TAG, e) { "Database recovery failed" }
                        onError
                    }
            }
        }

        private companion object {
            const val TAG = "DatabaseRecovery"
        }
    }
