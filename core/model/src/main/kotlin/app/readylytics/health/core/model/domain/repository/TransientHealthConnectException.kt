package app.readylytics.health.core.model.domain.repository

import app.readylytics.health.core.model.domain.util.HealthConnectErrorCode
import java.io.IOException

/**
 * A Health Connect call failed in a way that can clear by itself, so the same call may be retried.
 * The data layer translates provider failures to this at the SDK call, because their types and
 * platform error codes are Android-specific.
 */
class TransientHealthConnectException(
    val error: HealthConnectErrorCode,
    cause: Throwable,
) : IOException("Transient Health Connect failure: $error", cause)
