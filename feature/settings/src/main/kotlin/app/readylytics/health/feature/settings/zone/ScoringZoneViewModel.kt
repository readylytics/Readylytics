package app.readylytics.health.feature.settings.zone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.preferences.scoringZone
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.model.domain.sync.ScoringZoneChanger
import app.readylytics.health.core.model.domain.util.logE
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject

data class ScoringZoneUiState(
    /** Null until the preferences are read. */
    val zone: ZoneId? = null,
    /** A change would have to wait for a running resync, and then start another one. */
    val isBusy: Boolean = false,
    val hasFailed: Boolean = false,
)

private enum class ChangeStatus { NONE, RUNNING, FAILED }

@HiltViewModel
class ScoringZoneViewModel
    @Inject
    constructor(
        preferences: UserPreferencesReader,
        resyncController: HistoricalResyncController,
        private val scoringZoneChanger: ScoringZoneChanger,
    ) : ViewModel() {
        private val changeStatus = MutableStateFlow(ChangeStatus.NONE)

        val uiState: StateFlow<ScoringZoneUiState> =
            combine(preferences.userPreferences, resyncController.state, changeStatus) { prefs, resync, status ->
                ScoringZoneUiState(
                    zone = prefs.scoringZone(),
                    isBusy = resync.running || status == ChangeStatus.RUNNING,
                    hasFailed = status == ChangeStatus.FAILED,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScoringZoneUiState())

        fun changeZone(zone: ZoneId) {
            val state = uiState.value
            if (state.isBusy || state.zone == null || state.zone == zone) return
            changeStatus.value = ChangeStatus.RUNNING
            viewModelScope.launch {
                changeStatus.value =
                    try {
                        scoringZoneChanger.change(zone)
                        ChangeStatus.NONE
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logE("ScoringZoneViewModel", e) { "Failed to change the scoring time zone" }
                        ChangeStatus.FAILED
                    }
            }
        }
    }
