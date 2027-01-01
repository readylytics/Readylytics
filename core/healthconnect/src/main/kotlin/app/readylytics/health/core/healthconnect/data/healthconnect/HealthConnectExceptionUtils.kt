package app.readylytics.health.core.healthconnect.data.healthconnect

import app.readylytics.health.core.healthconnect.domain.sync.HealthConnectRetryPolicy
import android.health.connect.HealthConnectException
import android.os.Build
import android.os.RemoteException
import androidx.annotation.RequiresApi
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.Record
import app.readylytics.health.core.healthconnect.domain.sync.retryWithBackoff
import app.readylytics.health.core.model.domain.repository.HealthConnectPermissionRevokedException
import app.readylytics.health.core.model.domain.repository.HealthConnectReadBlockedException
import app.readylytics.health.core.model.domain.repository.ReadOutcome
import app.readylytics.health.core.model.domain.repository.ReadRetryScope
import app.readylytics.health.core.model.domain.repository.TransientHealthConnectException
import app.readylytics.health.core.model.domain.util.HealthConnectErrorCode
import app.readylytics.health.core.model.domain.util.logW
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException

private const val MAX_CAUSE_DEPTH = 10

/**
 * The platform error code behind this failure, or null when no platform Health Connect exception is
 * in the cause chain (always null below API 34, where the class does not exist).
 *
 * The Health Connect client collapses every code without a dedicated exception type -- internal
 * error, rate limit, data sync in progress, unknown -- into a bare IllegalStateException, so the code
 * on the wrapped platform exception is the only reliable way to tell them apart.
 */
fun Throwable.healthConnectErrorCode(): HealthConnectErrorCode? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) platformHealthConnectErrorCode() else null

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal fun Throwable.platformHealthConnectErrorCode(): HealthConnectErrorCode? =
    generateSequence(this) { it.cause }
        .take(MAX_CAUSE_DEPTH)
        .filterIsInstance<HealthConnectException>()
        .firstOrNull()
        ?.let { platformErrorCodeName(it.errorCode) }

@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
private fun platformErrorCodeName(errorCode: Int): HealthConnectErrorCode =
    when (errorCode) {
        HealthConnectException.ERROR_INTERNAL -> HealthConnectErrorCode.INTERNAL
        HealthConnectException.ERROR_INVALID_ARGUMENT -> HealthConnectErrorCode.INVALID_ARGUMENT
        HealthConnectException.ERROR_IO -> HealthConnectErrorCode.IO
        HealthConnectException.ERROR_SECURITY -> HealthConnectErrorCode.SECURITY
        HealthConnectException.ERROR_REMOTE -> HealthConnectErrorCode.REMOTE
        HealthConnectException.ERROR_DATA_SYNC_IN_PROGRESS -> HealthConnectErrorCode.DATA_SYNC_IN_PROGRESS
        HealthConnectException.ERROR_RATE_LIMIT_EXCEEDED -> HealthConnectErrorCode.RATE_LIMIT_EXCEEDED
        HealthConnectException.ERROR_UNSUPPORTED_OPERATION -> HealthConnectErrorCode.UNSUPPORTED_OPERATION
        else -> HealthConnectErrorCode.UNKNOWN
    }

/** Platform errors that can clear by themselves. UNKNOWN is excluded: nothing says a retry would help. */
private val TRANSIENT_ERROR_CODES =
    setOf(
        HealthConnectErrorCode.INTERNAL,
        HealthConnectErrorCode.IO,
        HealthConnectErrorCode.REMOTE,
        HealthConnectErrorCode.DATA_SYNC_IN_PROGRESS,
        HealthConnectErrorCode.RATE_LIMIT_EXCEEDED,
    )

/**
 * This failure as a [TransientHealthConnectException] when retrying can help, else unchanged.
 *
 * The platform error code decides when there is one. The client converts ERROR_REMOTE to a
 * [RemoteException] that drops the platform exception, so that type counts by itself.
 */
internal fun Exception.translateTransientFailure(
    platformErrorCode: HealthConnectErrorCode? = healthConnectErrorCode(),
): Exception {
    // A revoked permission may arrive wrapped in any other type; the callers translate it.
    if (asHealthConnectSecurityCause() != null) return this
    val error = platformErrorCode ?: HealthConnectErrorCode.REMOTE.takeIf { this is RemoteException }
    return error?.takeIf { it in TRANSIENT_ERROR_CODES }?.let { TransientHealthConnectException(it, this) } ?: this
}

/**
 * Runs one Health Connect read call with retries for transient failures. Attempts come from
 * [retryScope] when there is one, or else from [policy].
 */
internal suspend fun <T> retryingRead(
    retryScope: ReadRetryScope?,
    policy: HealthConnectRetryPolicy = HealthConnectRetryPolicy(),
    call: suspend () -> T,
): T =
    retryWithBackoff(policy = policy, budget = retryScope) {
        try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw e.translateTransientFailure()
        }
    }

// On API 34+ (platform-integrated Health Connect) a permission-denied call throws
// android.health.connect.HealthConnectException, which wraps the real SecurityException as its
// cause rather than extending it -- so a plain `catch (e: SecurityException)` misses it and the
// call is treated as a fatal error instead of "permission not granted". Shared by every Health
// Connect call site in this module (module-internal visibility) that needs to tell the two apart.
internal fun Throwable.asHealthConnectSecurityCause(): SecurityException? {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < MAX_CAUSE_DEPTH) {
        if (current is SecurityException) return current
        current = current.cause
        depth++
    }
    return null
}

/** Whether the user grants reading [recordType] right now; false when that cannot be determined. */
internal suspend fun HealthConnectClient.isReadGranted(recordType: KClass<out Record>): Boolean =
    try {
        HealthPermission.getReadPermission(recordType) in permissionController.getGrantedPermissions()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logW("HealthConnectRepository", e) { "Failed to check ${recordType.simpleName} permission" }
        false
    }

/**
 * Runs [read] and turns a permission failure into [ReadOutcome.Denied], but only when
 * [isStillGranted] confirms the permission is gone. Health Connect reports a read from the
 * background with the same SecurityException; that one becomes [HealthConnectReadBlockedException],
 * so a sync stops instead of recording the window as empty. Other failures propagate unchanged.
 */
internal suspend fun <T> translatingDenials(
    isStillGranted: suspend () -> Boolean,
    onDenied: (SecurityException) -> Unit,
    read: suspend () -> T,
): ReadOutcome<T> =
    try {
        ReadOutcome.Available(read())
    } catch (e: CancellationException) {
        throw e
    } catch (e: HealthConnectReadBlockedException) {
        throw e // From a nested read, which already checked its own permission.
    } catch (e: Exception) {
        val securityCause = e.asHealthConnectSecurityCause() ?: throw e
        if (isStillGranted()) throw HealthConnectReadBlockedException(securityCause)
        onDenied(securityCause)
        ReadOutcome.Denied
    }

internal fun rethrowReadFailureOrOriginal(
    recordTypeName: String?,
    e: Exception,
): Nothing {
    val securityCause = e.asHealthConnectSecurityCause()
    if (securityCause != null) {
        throw HealthConnectPermissionRevokedException(
            cause = securityCause,
            operation = "read",
            recordType = recordTypeName,
        )
    }
    throw e
}
