package app.readylytics.health.core.testing

import app.readylytics.health.core.model.domain.audit.AuditEvent
import app.readylytics.health.core.model.domain.audit.AuditTrailRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Records appended events. Set [appendFailure] to make [append] throw for chosen events. */
class FakeAuditTrailRepository : AuditTrailRepository {
    val events = mutableListOf<AuditEvent>()
    var appendFailure: (AuditEvent) -> Throwable? = { null }

    override suspend fun append(event: AuditEvent) {
        appendFailure(event)?.let { throw it }
        events += event
    }

    override fun observeRecent(limit: Int): Flow<List<AuditEvent>> =
        flowOf(events.sortedByDescending { it.occurredAt }.take(limit))
}
