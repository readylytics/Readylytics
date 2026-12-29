package app.readylytics.health.core.healthconnect.data.healthconnect

import android.health.connect.HealthConnectException
import android.os.RemoteException
import app.readylytics.health.core.model.domain.repository.TransientHealthConnectException
import app.readylytics.health.core.model.domain.util.HealthConnectErrorCode
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

class HealthConnectErrorCodeTest {
    private fun platformFailure(code: Int): HealthConnectException =
        mockk {
            every { errorCode } returns code
            every { cause } returns null
        }

    private fun wrapped(code: Int) = IllegalStateException("outer", IllegalStateException(platformFailure(code)))

    @Test
    fun namesEveryPlatformCodeBehindTheClientsWrapper() {
        val expected =
            mapOf(
                HealthConnectException.ERROR_UNKNOWN to HealthConnectErrorCode.UNKNOWN,
                HealthConnectException.ERROR_INTERNAL to HealthConnectErrorCode.INTERNAL,
                HealthConnectException.ERROR_INVALID_ARGUMENT to HealthConnectErrorCode.INVALID_ARGUMENT,
                HealthConnectException.ERROR_IO to HealthConnectErrorCode.IO,
                HealthConnectException.ERROR_SECURITY to HealthConnectErrorCode.SECURITY,
                HealthConnectException.ERROR_REMOTE to HealthConnectErrorCode.REMOTE,
                HealthConnectException.ERROR_DATA_SYNC_IN_PROGRESS to HealthConnectErrorCode.DATA_SYNC_IN_PROGRESS,
                HealthConnectException.ERROR_RATE_LIMIT_EXCEEDED to HealthConnectErrorCode.RATE_LIMIT_EXCEEDED,
                HealthConnectException.ERROR_UNSUPPORTED_OPERATION to HealthConnectErrorCode.UNSUPPORTED_OPERATION,
            )

        assertEquals(HealthConnectErrorCode.entries.toSet(), expected.values.toSet())
        expected.forEach { (code, name) -> assertEquals(name, wrapped(code).platformHealthConnectErrorCode()) }
    }

    @Test
    fun codeAddedByALaterPlatformIsUnknown() {
        assertEquals(HealthConnectErrorCode.UNKNOWN, wrapped(9_999).platformHealthConnectErrorCode())
    }

    @Test
    fun nullWithoutAPlatformExceptionOrBelowApi34() {
        assertNull(IllegalStateException("opaque").platformHealthConnectErrorCode())
        // Local unit tests run with SDK_INT = 0, i.e. below API 34.
        assertNull(wrapped(HealthConnectException.ERROR_INTERNAL).healthConnectErrorCode())
    }

    @Test
    fun translatesOnlyErrorsThatCanClearByThemselves() {
        val transient =
            setOf(
                HealthConnectErrorCode.INTERNAL,
                HealthConnectErrorCode.IO,
                HealthConnectErrorCode.REMOTE,
                HealthConnectErrorCode.DATA_SYNC_IN_PROGRESS,
                HealthConnectErrorCode.RATE_LIMIT_EXCEEDED,
            )

        HealthConnectErrorCode.entries.forEach { code ->
            val failure = IllegalStateException("opaque")
            val translated = failure.translateTransientFailure(code)
            if (code in transient) {
                assertEquals(code, assertIs<TransientHealthConnectException>(translated).error)
                assertSame(failure, translated.cause)
            } else {
                assertSame(failure, translated, "code=$code")
            }
        }
    }

    @Test
    fun remoteServiceFailureIsTransientWithoutAPlatformCode() {
        val translated = RemoteException().translateTransientFailure(platformErrorCode = null)

        assertEquals(HealthConnectErrorCode.REMOTE, assertIs<TransientHealthConnectException>(translated).error)
    }

    @Test
    fun permissionFailureIsNeverTransient() {
        val failure = IllegalStateException("wrapped", SecurityException("denied"))

        assertSame(failure, failure.translateTransientFailure(HealthConnectErrorCode.INTERNAL))
    }

    @Test
    fun readRecoversFromATransientProviderFailure() =
        runTest {
            var calls = 0

            val result =
                retryingRead(retryScope = null) {
                    calls++
                    if (calls == 1) throw RemoteException()
                    "records"
                }

            assertEquals("records", result)
            assertEquals(2, calls)
        }
}
