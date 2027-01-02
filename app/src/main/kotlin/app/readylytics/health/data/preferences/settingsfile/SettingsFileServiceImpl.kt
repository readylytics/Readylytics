package app.readylytics.health.data.preferences.settingsfile

import android.content.Context
import androidx.core.net.toUri
import app.readylytics.health.core.model.di.IoDispatcher
import app.readylytics.health.core.model.domain.preferences.CircadianThresholdPreferences
import app.readylytics.health.core.model.domain.preferences.InvalidSettingsFileException
import app.readylytics.health.core.model.domain.preferences.SettingsFileService
import app.readylytics.health.core.model.domain.util.logE
import app.readylytics.health.core.model.domain.validation.SettingsValidators
import app.readylytics.health.core.model.workers.WorkerScheduler
import app.readylytics.health.data.preferences.SettingsRepository
import app.readylytics.health.data.preferences.replaceSettings
import app.readylytics.health.data.preferences.toDomainModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import javax.inject.Inject

class SettingsFileServiceImpl
    @Inject
    internal constructor(
        @param:ApplicationContext private val context: Context,
        private val settings: SettingsRepository,
        private val layouts: SettingsFileLayoutStore,
        private val circadianThreshold: CircadianThresholdPreferences,
        private val workerScheduler: WorkerScheduler,
        private val clock: Clock,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : SettingsFileService {
        override suspend fun export(location: String): Result<Unit> =
            attempt("export") {
                val file =
                    settings.userPreferences
                        .first()
                        .toSettingsFile(circadianThreshold.overrideMinutesFlow.first(), layouts.read())
                val bytes = json.encodeToString(SettingsFile.serializer(), file).encodeToByteArray()
                // "wt" also empties the file first when an existing one is overwritten.
                val output = context.contentResolver.openOutputStream(location.toUri(), "wt")
                (output ?: throw IOException("The chosen file cannot be written")).use { it.write(bytes) }
            }

        override suspend fun import(location: String): Result<Unit> =
            attempt("import") {
                val input = context.contentResolver.openInputStream(location.toUri())
                val file = parse((input ?: throw IOException("The chosen file cannot be read")).use(::readLimited))

                importCircadianThreshold(file.sleep.circadianThresholdMinutes)
                layouts.write(file.layouts)
                // Last, because onboarding moves on as soon as the birthday is stored.
                settings.batchUpdate { replaceSettings(file.applyTo(build().toDomainModel(clock), clock)) }
                scheduleBackgroundSync()
            }

        /** Stored encrypted with a key of this device, so it takes its own way instead of [applyTo]. */
        private suspend fun importCircadianThreshold(minutes: Int?) {
            if (minutes == null || SettingsValidators.CONSISTENCY_THRESHOLD_MINUTES_RULE.accepts(minutes)) {
                circadianThreshold.setOverride(minutes)
            }
        }

        private fun parse(text: String): SettingsFile {
            val file =
                try {
                    json.decodeFromString(SettingsFile.serializer(), text)
                } catch (e: SerializationException) {
                    throw InvalidSettingsFileException(e)
                }
            if (file.format != SETTINGS_FILE_FORMAT || file.version > SETTINGS_FILE_VERSION) {
                throw InvalidSettingsFileException()
            }
            return file
        }

        private suspend fun scheduleBackgroundSync() {
            val current = settings.userPreferences.first()
            if (current.backgroundSyncEnabled) {
                workerScheduler.schedulePeriodicSync(current.backgroundSyncIntervalMinutes.toLong())
            } else {
                workerScheduler.cancelPeriodicSync()
            }
        }

        private suspend fun attempt(
            action: String,
            block: suspend () -> Unit,
        ): Result<Unit> =
            withContext(ioDispatcher) {
                try {
                    Result.success(block())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logE("SettingsFile", e) { "Settings $action failed" }
                    Result.failure(e)
                }
            }

        private companion object {
            val json =
                Json {
                    prettyPrint = true
                    encodeDefaults = true
                    ignoreUnknownKeys = true
                    coerceInputValues = true
                }
        }
    }

/** A settings file has a few kilobytes. Anything far larger is the wrong file and must not fill the memory. */
private const val MAX_FILE_BYTES = 1_048_576

private fun readLimited(input: InputStream): String {
    val content = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) return content.toString(Charsets.UTF_8.name())
        content.write(buffer, 0, count)
        if (content.size() > MAX_FILE_BYTES) throw InvalidSettingsFileException()
    }
}
