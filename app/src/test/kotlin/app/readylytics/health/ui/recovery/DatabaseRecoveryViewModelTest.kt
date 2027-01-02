package app.readylytics.health.ui.recovery

import app.readylytics.health.data.recovery.DatabaseRecoveryManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class DatabaseRecoveryViewModelTest {
    private val manager = mockk<DatabaseRecoveryManager>(relaxed = true)
    private lateinit var viewModel: DatabaseRecoveryViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = DatabaseRecoveryViewModel(manager)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `reset asks for a restart`() {
        viewModel.reset()

        assertEquals(DatabaseRecoveryUiState.RestartRequired, viewModel.state.value)
    }

    @Test
    fun `a failure is shown instead of crashing`() {
        coEvery { manager.reset() } throws IllegalStateException("locked")

        viewModel.reset()
        assertEquals(DatabaseRecoveryUiState.ResetFailed, viewModel.state.value)
    }

    @Test
    fun `a second tap while working is ignored`() {
        val running = CompletableDeferred<Unit>()
        coEvery { manager.reset() } coAnswers { running.await() }

        viewModel.reset()
        viewModel.reset()
        running.complete(Unit)

        coVerify(exactly = 1) { manager.reset() }
    }
}
