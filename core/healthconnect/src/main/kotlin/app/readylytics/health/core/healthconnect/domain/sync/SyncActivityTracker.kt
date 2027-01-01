package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.sync.RecalcProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What the UI shows as the one running sync. A foreground sync and a worker can be active at once,
 * so each reports for itself and the end of one does not hide the other.
 */
internal class SyncActivityTracker {
    private class Activity(
        val isRunning: Boolean = false,
        val progress: RecalcProgress? = null,
    )

    private var foreground = Activity()
    private var background = Activity()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _progress = MutableStateFlow<RecalcProgress?>(null)
    val progress: StateFlow<RecalcProgress?> = _progress.asStateFlow()

    @Synchronized
    fun reportForeground(
        isRunning: Boolean,
        progress: RecalcProgress? = null,
    ) {
        foreground = Activity(isRunning, progress)
        publish()
    }

    @Synchronized
    fun reportBackground(
        isRunning: Boolean,
        progress: RecalcProgress? = null,
    ) {
        background = Activity(isRunning, progress)
        publish()
    }

    private fun publish() {
        _isSyncing.value = foreground.isRunning || background.isRunning
        _progress.value = background.progress ?: foreground.progress
    }
}
