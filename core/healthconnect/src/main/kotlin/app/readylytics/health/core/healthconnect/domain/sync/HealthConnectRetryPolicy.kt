package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.repository.TransientHealthConnectException
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.HealthConnectErrorCode
import app.readylytics.health.core.model.domain.util.logW
import java.io.IOException
import kotlin.math.min
import kotlin.random.Random

internal class HealthConnectRetryPolicy(
    val maxAttempts: Int = 5,
    private val initialDelayMs: Long = 1_000,
    private val maxDelayMs: Long = 60_000,
    private val jitterRatio: Double = 0.20,
    private val random: Random = Random.Default,
) {
    fun shouldRetry(
        throwable: Throwable,
        attempt: Int,
    ): Boolean = attempt < maxAttempts && throwable.transientHealthConnectError() != null

    fun delayForAttempt(attempt: Int): Long {
        val exponential = initialDelayMs * (1L shl (attempt - 1).coerceAtLeast(0))
        val capped = min(exponential, maxDelayMs)
        val jitter = (capped * jitterRatio).toLong()
        return if (jitter == 0L) capped else capped + random.nextLong(-jitter, jitter + 1)
    }
}

private val RATE_LIMIT_MESSAGES = listOf("rate limit", "too many requests", "quota")

/**
 * The kind of transient Health Connect failure this is, or null when retrying cannot help.
 *
 * Provider failures arrive already classified, as [TransientHealthConnectException]. Matching
 * message text is a last resort for Android versions without platform error codes; it is not a
 * stable API contract.
 */
internal fun Throwable.transientHealthConnectError(): HealthConnectErrorCode? =
    when {
        this is TransientHealthConnectException -> error
        this is IOException -> HealthConnectErrorCode.IO
        RATE_LIMIT_MESSAGES.any { message?.contains(it, ignoreCase = true) == true } ->
            HealthConnectErrorCode.RATE_LIMIT_EXCEEDED
        else -> null
    }

/** Logs a retry at WARN without the stack trace, so release logs show why a read is slow. */
internal fun logReadRetry(
    component: String,
    failure: Throwable,
    attempt: Int,
    delayMs: Long,
) {
    logW(
        component,
        fields = DiagnosticFields(retryAttempt = attempt, healthConnectError = failure.transientHealthConnectError()),
    ) { "Health Connect read failed (attempt $attempt); backing off ${delayMs}ms" }
}
