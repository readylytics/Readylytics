package app.readylytics.health.core.healthconnect.data.healthconnect

import android.os.RemoteException
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.response.ChangesResponse
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ChangesRetryTest {
    private val client = mockk<HealthConnectClient>()

    @Test
    fun `a short outage is not taken for an expired token`() =
        runTest {
            val page = mockk<ChangesResponse>()
            coEvery { client.getChanges("token") } throws RemoteException() andThen page

            assertSame(page, client.getChangesWithRetry("token"))
        }

    @Test
    fun `a lasting remote failure still counts as an expired token`() =
        runTest {
            coEvery { client.getChanges("token") } throws RemoteException()

            val failure = assertFailsWith<Exception> { client.getChangesWithRetry("token") }

            assertTrue(isTokenExpiredException(failure))
            coVerify(exactly = 3) { client.getChanges("token") }
        }

    @Test
    fun `a missing permission is not retried`() =
        runTest {
            coEvery { client.getChanges("token") } throws SecurityException("denied")

            assertFailsWith<SecurityException> { client.getChangesWithRetry("token") }
            coVerify(exactly = 1) { client.getChanges("token") }
        }
}
