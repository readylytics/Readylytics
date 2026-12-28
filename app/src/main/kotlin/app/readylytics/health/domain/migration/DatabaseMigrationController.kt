package app.readylytics.health.domain.migration

import app.readylytics.health.core.model.domain.migration.DatabaseMigrationProgress
import app.readylytics.health.core.model.domain.migration.DatabaseReadiness
import kotlinx.coroutines.flow.StateFlow

data class DatabaseMigrationUiState(
    val readiness: DatabaseReadiness,
    val progress: DatabaseMigrationProgress? = null,
)

interface DatabaseMigrationController {
    val state: StateFlow<DatabaseMigrationUiState>

    fun startOrResume()
}
