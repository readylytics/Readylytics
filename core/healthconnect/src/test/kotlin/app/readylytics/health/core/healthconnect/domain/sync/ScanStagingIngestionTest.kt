package app.readylytics.health.core.healthconnect.domain.sync

import app.readylytics.health.core.model.domain.model.DomainHeartRateRecord
import app.readylytics.health.core.model.domain.model.DomainHeartRateSample
import app.readylytics.health.core.model.domain.model.HealthDataType
import app.readylytics.health.core.model.domain.preferences.UserPreferences
import app.readylytics.health.core.model.domain.repository.HealthConnectRepository
import app.readylytics.health.core.model.domain.repository.ReadOutcome
import app.readylytics.health.core.model.domain.repository.ReadRetryScope
import app.readylytics.health.core.model.domain.sync.HealthIngestionStore
import app.readylytics.health.core.model.domain.sync.ScanIdentity
import app.readylytics.health.core.model.domain.sync.TypeScanState
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanStagingIngestionTest {
    private val staging = FakeScanStagingStore()
    private val healthIngestionStore = mockk<HealthIngestionStore>(relaxed = true)

    private fun coordinator(repo: HealthConnectRepository) =
        HealthIngestionCoordinator(repo, healthIngestionStore, staging)

    private fun prefs(): UserPreferences = UserPreferences()

    private fun hrPage(id: String, sampleCount: Int): DomainHeartRateRecord =
        DomainHeartRateRecord(
            id = id,
            deviceName = "Pixel Watch",
            samples = (0 until sampleCount).map {
                DomainHeartRateSample(
                    time = Instant.ofEpochMilli(it * 1000L),
                    beatsPerMinute = 70,
                )
            },
        )

    @Test
    fun everyHeartRatePageIdIsStagedAndTheTypeIsMarkedComplete() =
        runTest {
            val repo = FakeHealthConnectRepository(hrPages = listOf(hrPage("a", 3), hrPage("b", 3)))
            val coordinator = coordinator(repo)
            val scanId = ScanIdentity("run-a", "0")

            coordinator.ingestWindow(
                windowStart = Instant.ofEpochMilli(0),
                windowEnd = Instant.ofEpochMilli(86_400_000),
                prefs = prefs(),
                scanIdentity = scanId,
            )

            assertEquals(setOf("a", "b"), staging.stagedIds(scanId, HealthDataType.HEART_RATE))
            assertEquals(TypeScanState.COMPLETE, staging.stateOf(scanId, HealthDataType.HEART_RATE))
        }

    @Test
    fun deniedTypeIsNeverMarkedCompleteAndStagesNothing() =
        runTest {
            val repo = FakeHealthConnectRepository(hrOutcome = ReadOutcomeKind.DENIED)
            val coordinator = coordinator(repo)
            val scanId = ScanIdentity("run-a", "0")

            coordinator.ingestWindow(
                windowStart = Instant.ofEpochMilli(0),
                windowEnd = Instant.ofEpochMilli(86_400_000),
                prefs = prefs(),
                scanIdentity = scanId,
            )

            assertTrue(staging.stagedIds(scanId, HealthDataType.HEART_RATE).isEmpty())
            assertEquals(TypeScanState.SCANNING, staging.stateOf(scanId, HealthDataType.HEART_RATE))
        }

    @Test
    fun cancelledPageStreamLeavesScanIncompleteSoNothingIsPruned() =
        runTest {
            val repo = FakeHealthConnectRepository(hrPages = listOf(hrPage("a", 3)), failOnPage = 1)
            val coordinator = coordinator(repo)
            val scanId = ScanIdentity("run-a", "0")

            runCatching {
                coordinator.ingestWindow(
                    windowStart = Instant.ofEpochMilli(0),
                    windowEnd = Instant.ofEpochMilli(86_400_000),
                    prefs = prefs(),
                    scanIdentity = scanId,
                )
            }

            assertEquals(TypeScanState.SCANNING, staging.stateOf(scanId, HealthDataType.HEART_RATE))
        }

    @Test
    fun resumingKeepsPreviouslyStagedIdsAndForwardsTheStartToken() =
        runTest {
            val repo = FakeHealthConnectRepository(hrPages = listOf(hrPage("b", 3)))
            val coordinator = coordinator(repo)
            val scanId = ScanIdentity("run-a", "0")
            staging.beginTypeScan(scanId, HealthDataType.HEART_RATE, resume = false)
            staging.stageIds(scanId, HealthDataType.HEART_RATE, listOf("a"))

            coordinator.ingestWindow(
                windowStart = Instant.ofEpochMilli(0),
                windowEnd = Instant.ofEpochMilli(86_400_000),
                prefs = prefs(),
                scanIdentity = scanId,
                resumeHrScan = true,
                hrStartPageToken = "token-1",
            )

            assertEquals(setOf("a", "b"), staging.stagedIds(scanId, HealthDataType.HEART_RATE))
            assertEquals("token-1", repo.observedHrStartToken)
        }

    enum class ReadOutcomeKind {
        AVAILABLE,
        DENIED,
        UNSUPPORTED,
    }

    private class FakeHealthConnectRepository(
        val hrPages: List<DomainHeartRateRecord> = emptyList(),
        val hrOutcome: ReadOutcomeKind = ReadOutcomeKind.AVAILABLE,
        val failOnPage: Int? = null,
    ) : EmptyHealthConnectRepository() {
        var observedHrStartToken: String? = null

        override suspend fun hasVo2MaxPermission(): Boolean = false

        override suspend fun readHeartRateSamplesPaged(
            from: Instant,
            to: Instant,
            startPageToken: String?,
        retryScope: ReadRetryScope?,
            onPage: suspend (records: List<DomainHeartRateRecord>, nextPageToken: String?) -> Unit,
        ): ReadOutcome<Unit> {
            observedHrStartToken = startPageToken
            return when (hrOutcome) {
                ReadOutcomeKind.DENIED -> ReadOutcome.Denied
                ReadOutcomeKind.UNSUPPORTED -> ReadOutcome.Unsupported
                ReadOutcomeKind.AVAILABLE -> {
                    for ((index, page) in hrPages.withIndex()) {
                        if (failOnPage != null && index >= failOnPage) {
                            error("Simulated cancellation at page $index")
                        }
                        val nextToken = if (index + 1 < hrPages.size) "token-${index + 1}" else null
                        onPage(listOf(page), nextToken)
                    }
                    if (failOnPage != null && hrPages.size >= failOnPage) {
                        error("Simulated cancellation after pages at $failOnPage")
                    }
                    ReadOutcome.Available(Unit)
                }
            }
        }
    }
}
