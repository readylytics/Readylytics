package app.readylytics.health.core.database.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.readylytics.health.core.database.data.local.HealthDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HealthMutationCoordinatorImplTest {
    private lateinit var database: HealthDatabase
    private lateinit var coordinator: HealthMutationCoordinatorImpl

    @Before
    fun setUp() {
        database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    HealthDatabase::class.java,
                ).allowMainThreadQueries()
                .build()
        coordinator = HealthMutationCoordinatorImpl(database.healthMutationStateDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun nestedMutationInSameCoroutineCompletes() = runBlocking {
        withTimeout(1000) {
            assertEquals(42, coordinator.withMutation { coordinator.withMutation { 42 } })
        }
    }

    @Test
    fun childJobCannotBypassParentsMutationLock() = runBlocking {
        var entered = false
        coordinator.withMutation {
            val child = async(start = CoroutineStart.UNDISPATCHED) {
                coordinator.withMutation { entered = true }
            }
            assertFalse(entered)
            child.cancelAndJoin()
        }
        assertEquals(42, coordinator.withMutation { 42 })
    }

    @Test
    fun cancellationReleasesMutationLock() =
        runBlocking {
            val entered = CompletableDeferred<Unit>()
            val mutation =
                async(Dispatchers.Default) {
                    coordinator.withMutation {
                        entered.complete(Unit)
                        awaitCancellation()
                    }
                }
            entered.await()
            mutation.cancelAndJoin()

            assertEquals("ok", coordinator.withMutation { "ok" })
        }
}
