package app.readylytics.health.core.testing

import app.readylytics.health.core.model.domain.crashreport.CrashReportStore
import java.io.File

/** Tracks whether a report exists and how often it was deleted. It never touches the file system. */
class FakeCrashReportStore(
    private var hasReport: Boolean,
) : CrashReportStore {
    var deleteCallCount = 0
        private set

    override fun hasReport(): Boolean = hasReport

    override fun write(report: String) {
        hasReport = true
    }

    override fun read(): String? = null

    override fun delete() {
        deleteCallCount++
        hasReport = false
    }

    override fun reportFile(): File = File("dummy")
}
