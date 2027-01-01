package app.readylytics.health.feature.settings.zone

import app.readylytics.health.core.model.data.preferences.UserPreferences
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.model.domain.sync.HistoricalResyncState
import app.readylytics.health.core.model.domain.sync.ScoringZoneChanger
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class ScoringZoneViewModelTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val resync = MutableStateFlow(HistoricalResyncState(running = false, current = 0, total = 0))
    private val changer = mockk<ScoringZoneChanger>(relaxed = true)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a change is busy until the days are moved`() =
        runTest {
            val moved = CompletableDeferred<Unit>()
            coEvery { changer.change(tokyo) } coAnswers { moved.await() }
            val viewModel = observedViewModel()
            assertEquals(ScoringZoneUiState(zone = berlin), viewModel.uiState.value)

            viewModel.changeZone(tokyo)
            viewModel.changeZone(tokyo)
            assertTrue(viewModel.uiState.value.isBusy)

            moved.complete(Unit)
            assertFalse(viewModel.uiState.value.isBusy)
            coVerify(exactly = 1) { changer.change(tokyo) }
        }

    @Test
    fun `a failed change is reported and can be repeated`() =
        runTest {
            coEvery { changer.change(tokyo) } throws IOException("disk full") andThen Unit
            val viewModel = observedViewModel()

            viewModel.changeZone(tokyo)
            assertTrue(viewModel.uiState.value.hasFailed)

            viewModel.changeZone(tokyo)
            assertFalse(viewModel.uiState.value.hasFailed)
        }

    @Test
    fun `the same zone or a running resync starts nothing`() =
        runTest {
            val viewModel = observedViewModel()
            viewModel.changeZone(berlin)
            resync.value = HistoricalResyncState(running = true, current = 1, total = 2)
            viewModel.changeZone(tokyo)

            assertTrue(viewModel.uiState.value.isBusy)
            coVerify(exactly = 0) { changer.change(any()) }
        }

    private fun TestScope.observedViewModel(): ScoringZoneViewModel {
        val reader =
            mockk<UserPreferencesReader> {
                every { userPreferences } returns flowOf(UserPreferences(scoringZoneId = berlin.id))
            }
        val controller = mockk<HistoricalResyncController> { every { state } returns resync }
        val viewModel = ScoringZoneViewModel(reader, controller, changer)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.uiState.collect {} }
        return viewModel
    }
}
