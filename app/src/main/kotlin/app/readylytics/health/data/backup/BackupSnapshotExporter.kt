package app.readylytics.health.data.backup

import app.readylytics.health.core.model.domain.backup.BackupSnapshotIdentity
import app.readylytics.health.core.model.domain.backup.HealthDataSnapshotSource
import app.readylytics.health.core.model.domain.preferences.UserPreferencesReader
import app.readylytics.health.core.model.domain.sync.HealthMutationCoordinator
import app.readylytics.health.core.model.domain.sync.HistoricalRunIdentity
import app.readylytics.health.core.model.domain.sync.MaintenanceMarkerStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File
import java.time.Clock
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupSnapshotExporter
    @Inject
    constructor(
        private val snapshotSource: HealthDataSnapshotSource,
        private val healthMutationCoordinator: HealthMutationCoordinator,
        private val maintenanceMarkerStore: MaintenanceMarkerStore,
        private val userPreferencesReader: UserPreferencesReader,
        private val layoutRepositories: RestoreLayoutRepositories,
        private val clock: Clock,
    ) {
        private val json = Json { encodeDefaults = true }

        suspend fun captureEncrypted(
            target: File,
            password: CharArray,
            pageHook: (suspend (tableName: String) -> Unit)? = null,
        ): BackupSnapshotIdentity {
            val operationId = "backup_export_${UUID.randomUUID()}"
            var snapshotIdentity: BackupSnapshotIdentity? = null

            healthMutationCoordinator.withMaintenance(operationId) {
                var exported = false
                try {
                    val sourceGeneration = snapshotSource.sourceGeneration()
                    val prefs = userPreferencesReader.userPreferences.first()
                    val layouts = captureLayouts()
                    val capturedPreferences = buildUserPreferencesBackup(prefs, layouts)

                    val scoringSnapshotId = HistoricalRunIdentity.computeSnapshotId(prefs)
                    val exportedAtEpochMs = clock.millis()

                    val identity =
                        BackupSnapshotIdentity(
                            sourceGeneration = sourceGeneration,
                            scoringSnapshotId = scoringSnapshotId,
                            schemaVersion = snapshotSource.schemaVersion,
                            exportedAtEpochMs = exportedAtEpochMs,
                        )

                    val parameters =
                        ZipParameters().apply {
                            fileNameInZip = "backup.json"
                            isEncryptFiles = true
                            encryptionMethod = EncryptionMethod.AES
                            aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                        }

                    ZipOutputStream(target.outputStream().buffered(), password).use { zip ->
                        zip.putNextEntry(parameters)
                        snapshotSource.writeSnapshot(
                            output = zip,
                            identity = identity,
                            preferencesJson = json.encodeToString(capturedPreferences),
                            onPageWritten = pageHook,
                        )
                        zip.closeEntry()
                    }

                    snapshotIdentity = identity
                    exported = true
                } finally {
                    if (!exported) {
                        target.delete()
                        withContext(NonCancellable) {
                            runCatching { maintenanceMarkerStore.clear() }
                        }
                    }
                }
            }

            return snapshotIdentity
                ?: error("Backup snapshot export completed without producing an identity")
        }

        private suspend fun captureLayouts(): BackupLayoutSnapshots =
            BackupLayoutSnapshots(
                dashboardCards =
                    layoutRepositories.cardConfigurationRepository
                        .dashboardCardConfigurations()
                        .first(),
                vitalsCards = layoutRepositories.vitalsLayoutRepository.vitalsCardConfigurations().first(),
                vitalsCharts = layoutRepositories.vitalsLayoutRepository.vitalsChartConfigurations().first(),
                sleepTopCards = layoutRepositories.sleepLayoutRepository.sleepTopCardConfigurations().first(),
                sleepCharts = layoutRepositories.sleepLayoutRepository.sleepChartConfigurations().first(),
                sleepMetricCards = layoutRepositories.sleepLayoutRepository.sleepMetricCardConfigurations().first(),
                workoutCards = layoutRepositories.workoutsLayoutRepository.workoutCardConfigurations().first(),
                workoutCharts = layoutRepositories.workoutsLayoutRepository.workoutChartConfigurations().first(),
                workoutHistory = layoutRepositories.workoutsLayoutRepository.workoutHistoryConfigurations().first(),
                workoutDetailLayouts =
                    layoutRepositories.workoutDetailLayoutRepository
                        .allLayouts()
                        .first()
                        .mapKeys { it.key.name },
            )
    }
