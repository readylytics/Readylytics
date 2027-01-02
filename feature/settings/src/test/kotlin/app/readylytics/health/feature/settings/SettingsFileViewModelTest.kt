package app.readylytics.health.feature.settings

import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.model.domain.sync.HistoricalResyncController
import app.readylytics.health.core.ui.common.UiText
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
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import app.readylytics.health.core.ui.R as CoreUiR

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsFileViewModelTest {
    private val service = mockk<SettingsFileService>()
    private val resync = mockk<HistoricalResyncController>(relaxed = true)
    private lateinit var viewModel: SettingsFileViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val clock = Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC)
        viewModel = SettingsFileViewModel(service, resync, clock)
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the suggested file name carries the date`() =
        assertEquals("readylytics-settings-2026-06-15.json", viewModel.uiState.value.suggestedFileName)

    @Test
    fun `an import is followed by a full resync`() {
        coEvery { service.import("file") } returns Result.success(Unit)

        viewModel.import("file")

        coVerify(exactly = 1) { resync.requestHistoricalResync() }
        assertEquals(UiText.StringRes(R.string.settings_file_import_done), viewModel.uiState.value.success)
    }

    @Test
    fun `a failed import explains itself and recalculates nothing`() {
        coEvery { service.import("wrong") } returns Result.failure(InvalidSettingsFileException())
        coEvery { service.import("gone") } returns Result.failure(IOException())

        viewModel.import("wrong")
        assertEquals(UiText.StringRes(CoreUiR.string.error_settings_file_invalid), viewModel.uiState.value.error)
        viewModel.import("gone")
        assertEquals(UiText.StringRes(CoreUiR.string.error_settings_file_read), viewModel.uiState.value.error)

        coVerify(exactly = 0) { resync.requestHistoricalResync() }
        viewModel.dismissResult()
        assertEquals(null, viewModel.uiState.value.error)
    }

    @Test
    fun `only one action runs at a time`() {
        val writing = CompletableDeferred<Result<Unit>>()
        coEvery { service.export("file") } coAnswers { writing.await() }

        viewModel.export("file")
        viewModel.import("file")
        viewModel.dismissResult()
        assertEquals(true, viewModel.uiState.value.isExporting)
        writing.complete(Result.failure(IOException()))

        assertEquals(UiText.StringRes(R.string.error_settings_file_write), viewModel.uiState.value.error)
        coVerify(exactly = 0) { service.import(any()) }
    }
}
