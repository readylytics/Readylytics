package app.readylytics.health.util

import android.content.Context
import android.util.Log
import app.readylytics.health.BuildConfig
import app.readylytics.health.core.healthconnect.data.healthconnect.healthConnectErrorCode
import app.readylytics.health.core.model.domain.util.DiagnosticFields
import app.readylytics.health.core.model.domain.util.DiagnosticReason
import app.readylytics.health.core.model.domain.util.DomainLogSink
import app.readylytics.health.core.model.domain.util.LogContext
import app.readylytics.health.core.model.domain.util.LogLevel
import app.readylytics.health.core.model.domain.util.safeDiagnostic
import app.readylytics.health.data.security.SecureFileStore
import app.readylytics.health.data.security.TinkSecureFileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds

class SecureFileLogSink(
    private val context: Context,
    private val maxFileSize: Long = DEFAULT_MAX_FILE_SIZE_BYTES,
    private val maxBackups: Int = DEFAULT_MAX_BACKUPS,
    private val encryptStreams: Boolean = true,
    coroutineContext: CoroutineContext = Dispatchers.IO.limitedParallelism(1),
    private val secureFileStore: SecureFileStore = TinkSecureFileStore.create(context),
    private val flushLineThreshold: Int = DEFAULT_FLUSH_LINE_THRESHOLD,
    private val flushIntervalMs: Long = DEFAULT_FLUSH_INTERVAL_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + coroutineContext),
    private val clock: Clock = Clock.systemUTC(),
) : DomainLogSink {
    private val writeDispatcher: CoroutineContext = coroutineContext
    private val logDirectory = File(context.cacheDir, LOG_DIRECTORY_NAME)

    // Slot rotation, crypto, and the active-slot memory buffer live here; this class only formats,
    // sanitizes, and batches. Confined to the single-threaded [writeDispatcher], so LogSlotStore
    // needs no locking of its own.
    private val slotStore =
        LogSlotStore(
            logDirectory = logDirectory,
            maxFileSize = maxFileSize,
            maxBackups = maxBackups,
            encryptStreams = encryptStreams,
            secureFileStore = secureFileStore,
        )

    // Memory buffer for logs
    private val pendingLogs = mutableListOf<String>()
    private var lastWriteTimestamp = System.currentTimeMillis()
    private var flushJob: Job? = null

    // Confined to [writeDispatcher] like the buffer above.
    private var sessionMarkerWritten = false

    init {
        if (!logDirectory.exists()) {
            logDirectory.mkdirs()
        }
    }

    // Release sink: DEBUG is developer chatter (per-day sync narration, per-batch ingest counts) and
    // is dropped before the message lambda even runs -- DomainLogger.log checks isLoggable first.
    // INFO/WARN/ERROR still reach the encrypted diagnostic file.
    override fun isLoggable(
        level: LogLevel,
        tag: String,
    ): Boolean = level != LogLevel.DEBUG

    override fun log(
        level: LogLevel,
        tag: String,
        message: String,
        throwable: Throwable?,
        context: LogContext,
    ) {
        if (!isLoggable(level, tag)) return

        val priority =
            when (level) {
                LogLevel.DEBUG -> Log.DEBUG
                LogLevel.INFO -> Log.INFO
                LogLevel.WARN -> Log.WARN
                LogLevel.ERROR -> Log.ERROR
            }
        val reason = resolveReason(level, tag, message, throwable)
        val fields = context.fields.withHealthConnectError(throwable)
        val safeText = safeDiagnostic(reason, throwable, fields, component = tag)
        Log.println(priority, LOGCAT_TAG, safeText)
        // Taken here, not when the write runs: the file must show when the event happened. Logcat
        // adds its own time, so only the file entry carries this one.
        val timestamp = TIMESTAMP_FORMAT.format(clock.instant())

        // Offload file writing to serialization coroutine scope
        scope.launch {
            try {
                bufferSafeLog(timestamp, safeText)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Deliberately broad: this is the logging sink itself, running detached in
                // `scope.launch`. bufferSafeLog does file I/O, so a narrower type would let
                // an unexpected failure escape into the scope's handler and take down logging.
                val failureText = safeDiagnostic(DiagnosticReason.LOG_WRITE_FAILED, e)
                Log.println(Log.ERROR, LOGCAT_TAG, failureText)
            }
        }
    }

    // INFO is never a failure, whatever its tag says; only WARN/ERROR may resolve to a *_FAILED reason.
    private fun resolveReason(
        level: LogLevel,
        tag: String,
        message: String,
        throwable: Throwable?,
    ): DiagnosticReason {
        val matchingEntry =
            DiagnosticReason.entries.find {
                it.name.equals(tag, ignoreCase = true) || it.name.equals(message, ignoreCase = true)
            }
        val lowerTag = tag.lowercase(Locale.US)
        return when {
            level == LogLevel.INFO -> DiagnosticReason.INFO
            throwable is SecurityException -> DiagnosticReason.PERMISSION_DENIED
            matchingEntry != null -> matchingEntry
            lowerTag.contains("permission") -> DiagnosticReason.PERMISSION_DENIED
            lowerTag.contains("backup") -> DiagnosticReason.BACKUP_FAILED
            lowerTag.contains("restore") -> DiagnosticReason.RESTORE_FAILED
            lowerTag.contains("log") -> DiagnosticReason.LOG_WRITE_FAILED
            level == LogLevel.WARN -> DiagnosticReason.WARNING
            else -> DiagnosticReason.OPERATION_FAILED
        }
    }

    private fun DiagnosticFields?.withHealthConnectError(throwable: Throwable?): DiagnosticFields? {
        val errorCode = throwable?.healthConnectErrorCode() ?: return this
        return (this ?: DiagnosticFields()).copy(healthConnectError = errorCode)
    }

    private fun bufferSafeLog(
        timestamp: String,
        safeText: String,
    ) {
        val entry = "$timestamp ${safeText.removeSuffix("\n")}\n"
        // Written with the first entry of a process, so an export shows which build produced what
        // and where the app was restarted.
        pendingLogs.add(if (sessionMarkerWritten) entry else "$timestamp $SESSION_MARKER\n$entry")
        sessionMarkerWritten = true

        val timeSinceLastWrite = System.currentTimeMillis() - lastWriteTimestamp
        if (pendingLogs.size >= flushLineThreshold || timeSinceLastWrite >= flushIntervalMs) {
            flush(fromSchedule = false)
        } else {
            if (flushJob == null) {
                val delayTime = (flushIntervalMs - timeSinceLastWrite).coerceAtLeast(0)
                flushJob =
                    scope.launch {
                        delay(delayTime.milliseconds)
                        flush(fromSchedule = true)
                    }
            }
        }
    }

    private fun flush(fromSchedule: Boolean = false) {
        if (!fromSchedule) {
            flushJob?.cancel()
        }
        flushJob = null

        if (pendingLogs.isEmpty()) return
        val lines = pendingLogs.toList()
        pendingLogs.clear()

        slotStore.appendLines(lines)

        lastWriteTimestamp = System.currentTimeMillis()
    }

    /**
     * Safe decryption exposure helper for internal diagnostics use.
     *
     * Entries written before timestamps existed cannot be placed in time or tied to a build, so
     * they are left out of the export as soon as there is a timestamped entry to show instead. They
     * stay on disk until they rotate out.
     */
    suspend fun readLogsDecrypted(): String =
        withContext(writeDispatcher) {
            flush(fromSchedule = false)
            slotStore.readAll().dropUntimestampedPrefix()
        }

    companion object {
        const val LOG_DIRECTORY_NAME: String = "logs_v2"
        private const val LOGCAT_TAG: String = "Readylytics"

        // 512 KB x 12 slots keeps total retention at the historical ~6 MB while bounding both the
        // in-memory active-slot buffer and the per-flush encrypt to 512 KB (F2). Before F2 a flush
        // decrypted and rewrote all 6 MB.
        const val DEFAULT_MAX_FILE_SIZE_BYTES: Long = 512L * 1024L
        const val DEFAULT_MAX_BACKUPS: Int = 11

        // Raised from 5 lines / 2 s: safe now that a flush costs one small encrypt instead of a
        // full decrypt-rewrite cycle. The 2 s -> 5 s interval keeps the durability window (pending
        // lines lost on process death) the same order of magnitude; the 5 -> 64 line threshold does
        // not (up to ~13x more lines can be pending). Accepted because readLogsDecrypted() always
        // flushes first, so a user-initiated export never misses them.
        const val DEFAULT_FLUSH_LINE_THRESHOLD: Int = 64
        const val DEFAULT_FLUSH_INTERVAL_MS: Long = 5_000L

        private const val SESSION_MARKER: String =
            "SESSION app=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

        private val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).withZone(ZoneOffset.UTC)

        private val TIMESTAMPED_LINE =
            Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z """, RegexOption.MULTILINE)

        private fun String.dropUntimestampedPrefix(): String =
            TIMESTAMPED_LINE.find(this)?.let { substring(it.range.first) } ?: this

        internal fun sanitizeLogMessage(message: String): String {
            var sanitized = message

            // Redact UUIDs
            sanitized =
                sanitized.replace(
                    Regex(
                        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}",
                        RegexOption.IGNORE_CASE,
                    ),
                    "***",
                )

            // Redact specific health metrics numbers
            sanitized =
                sanitized.replace(
                    Regex("(?i)\\b(HR|HRV|BP|BPM)\\s*[:=]?\\s*(?:is\\s*)?\\d+(?:\\.\\d+)?(?:/\\d+)?"),
                    "$1 ***",
                )

            return sanitized
        }
    }
}
