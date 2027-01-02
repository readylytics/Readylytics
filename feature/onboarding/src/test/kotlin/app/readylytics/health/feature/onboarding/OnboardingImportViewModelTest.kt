package app.readylytics.health.feature.onboarding

import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.ui.R
import app.readylytics.health.core.ui.common.UiText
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
class OnboardingImportViewModelTest {
    private val imports = mutableListOf<String>()
    private var answer = CompletableDeferred<Result<Unit>>()
    private val viewModel =
        OnboardingImportViewModel(
            object : SettingsFileService {
                override suspend fun export(location: String) = error("not used")

                override suspend fun import(location: String): Result<Unit> {
                    imports += location
                    return answer.await()
                }
            },
        )

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a second file is ignored while the first is imported`() {
        viewModel.import("first")
        viewModel.import("second")
        assertEquals(OnboardingImportState(isImporting = true), viewModel.state.value)

        answer.complete(Result.success(Unit))

        assertEquals(listOf("first"), imports)
        assertEquals(OnboardingImportState(isImported = true), viewModel.state.value)
    }

    @Test
    fun `a wrong file leaves setup where it was`() {
        answer.complete(Result.failure(InvalidSettingsFileException()))

        viewModel.import("wrong")
        assertEquals(
            OnboardingImportState(error = UiText.StringRes(R.string.error_settings_file_invalid)),
            viewModel.state.value,
        )

        viewModel.dismissError()
        assertEquals(OnboardingImportState(), viewModel.state.value)
    }
}
