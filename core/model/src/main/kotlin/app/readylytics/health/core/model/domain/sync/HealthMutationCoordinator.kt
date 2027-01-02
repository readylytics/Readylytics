package app.readylytics.health.core.model.domain.sync

interface HealthMutationCoordinator {
    suspend fun <T> withMutation(block: suspend () -> T): T
}
