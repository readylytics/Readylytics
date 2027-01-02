package app.readylytics.health.ui.recovery

import android.net.Uri
import app.readylytics.health.core.model.domain.backup.RestoreResult
import app.readylytics.health.core.model.domain.backup.WrongBackupPasswordException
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
    private val backup = mockk<Uri>()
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

        assertEquals(DatabaseRecoveryUiState.RestartRequired(restored = false), viewModel.state.value)
    }

    @Test
    fun `a failure is shown instead of crashing`() {
        coEvery { manager.reset() } throws IllegalStateException("locked")
        coEvery { manager.restore(any(), any()) } throws IllegalStateException("locked")

        viewModel.reset()
        assertEquals(DatabaseRecoveryUiState.ResetFailed, viewModel.state.value)

        viewModel.restore(backup)
        assertEquals(DatabaseRecoveryUiState.RestoreFailed, viewModel.state.value)
    }

    @Test
    fun `an encrypted backup asks for its password until one fits`() {
        coEvery { manager.restore(backup, null) } returns RestoreResult.Failure(WrongBackupPasswordException())
        coEvery { manager.restore(backup, "wrong") } returns RestoreResult.Failure(WrongBackupPasswordException())
        coEvery { manager.restore(backup, "right") } returns RestoreResult.SuccessRequiresRestart

        viewModel.restore(backup)
        assertEquals(DatabaseRecoveryUiState.NeedsPassword(backup, false), viewModel.state.value)

        viewModel.restore(backup, "wrong")
        assertEquals(DatabaseRecoveryUiState.NeedsPassword(backup, true), viewModel.state.value)

        viewModel.restore(backup, "right")
        assertEquals(DatabaseRecoveryUiState.RestartRequired(restored = true), viewModel.state.value)
    }

    @Test
    fun `a second tap while working is ignored`() {
        val running = CompletableDeferred<Unit>()
        coEvery { manager.reset() } coAnswers { running.await() }

        viewModel.reset()
        viewModel.reset()
        viewModel.restore(backup)
        running.complete(Unit)

        coVerify(exactly = 1) { manager.reset() }
        coVerify(exactly = 0) { manager.restore(any(), any()) }
    }
}
