package app.readylytics.health.feature.settings

import app.readylytics.health.core.testing.FakeCrashReportStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportSettingsViewModelTest {
    @Test
    fun markSentDeletesReportAndClearsHasCrashReportFlag() {
        val store = FakeCrashReportStore(hasReport = true)
        val viewModel = CrashReportSettingsViewModel(store)

        assertTrue(viewModel.hasCrashReport.value)

        viewModel.markSent()

        assertEquals(1, store.deleteCallCount)
        assertFalse(viewModel.hasCrashReport.value)
    }
}
