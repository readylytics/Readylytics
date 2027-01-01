package app.readylytics.health.workers

import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.readylytics.health.core.model.domain.sync.HistoricalResyncState
import app.readylytics.health.core.model.domain.sync.RecalcTrigger
import app.readylytics.health.core.model.workers.WorkerScheduler
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.util.UUID
import kotlin.test.assertEquals

class HistoricalResyncControllerImplTest {
    private val scheduler = mockk<WorkerScheduler>(relaxed = true)

    @Test
    fun `running work reports its progress`() =
        runTest {
            val progress = workDataOf(HealthResyncWorker.KEY_CURRENT to 3, HealthResyncWorker.KEY_TOTAL to 10)
            val info = WorkInfo(UUID.randomUUID(), WorkInfo.State.RUNNING, emptySet(), progress = progress)

            assertEquals(HistoricalResyncState(running = true, current = 3, total = 10), stateFor(info))
        }

    @Test
    fun `work behind a finished request is still reported`() =
        runTest {
            val progress = workDataOf(HealthResyncWorker.KEY_CURRENT to 3, HealthResyncWorker.KEY_TOTAL to 10)
            val finished = WorkInfo(UUID.randomUUID(), WorkInfo.State.SUCCEEDED, emptySet())
            val running = WorkInfo(UUID.randomUUID(), WorkInfo.State.RUNNING, emptySet(), progress = progress)
            val blocked = WorkInfo(UUID.randomUUID(), WorkInfo.State.BLOCKED, emptySet())

            assertEquals(HistoricalResyncState(running = true, current = 3, total = 10), stateFor(finished, running))
            assertEquals(true, stateFor(finished, blocked).running)
        }

    @Test
    fun `finished or missing work is idle`() =
        runTest {
            val finished = WorkInfo(UUID.randomUUID(), WorkInfo.State.SUCCEEDED, emptySet())

            assertEquals(false, stateFor(finished).running)
            assertEquals(HistoricalResyncState(running = false, current = 0, total = 0), stateFor())
        }

    @Test
    fun `resync and score recompute enqueue different work`() =
        runTest {
            val controller = controller()

            controller.requestHistoricalResync()
            controller.requestScoreRecompute()

            coVerify(exactly = 1) { scheduler.scheduleResyncWorker(trigger = RecalcTrigger.USER_RESYNC) }
            coVerify(exactly = 1) { scheduler.scheduleResyncWorker(recomputeOnly = true) }
        }

    private suspend fun stateFor(vararg infos: WorkInfo) = controller(*infos).state.first()

    private fun controller(vararg infos: WorkInfo): HistoricalResyncControllerImpl {
        val workManager = mockk<WorkManager>()
        every { workManager.getWorkInfosForUniqueWorkFlow(WorkerScheduler.RESYNC_WORK_NAME) } returns
            flowOf(infos.toList())
        return HistoricalResyncControllerImpl(scheduler, workManager)
    }
}
