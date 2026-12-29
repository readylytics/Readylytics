package app.readylytics.health.core.database.data.backup

import kotlinx.serialization.Serializable

@Serializable
internal data class LegacyHeartRateRecordBackup(
    val id: String,
    val timestampMs: Long,
    val beatsPerMinute: Int,
    val recordType: String,
    val sessionId: String? = null,
    val deviceName: String? = null,
) {
    fun toSourceRecordId(): String = legacySourceRecordId(id, timestampMs)
}

@Serializable
internal data class LegacyHrvRecordBackup(
    val id: String,
    val timestampMs: Long,
    val rmssdMs: Float,
    val recordType: String,
    val sessionId: String? = null,
    val deviceName: String? = null,
) {
    fun toSourceRecordId(): String = legacySourceRecordId(id, timestampMs)
}

// Backups stamped in [BackupSchemaPolicy.CURRENT_RECORD_FORMAT_MIN_VERSION]..9 carry the TEXT
// sourceRecordId (`<baseUuid>_<timestampMs>`); restore recovers the base UUID and re-resolves an
// integer sourceRecordRef against the restored health_source_records table.
@Serializable
internal data class SourceRecordIdHeartRateRecordBackup(
    val sourceRecordId: String,
    val timestampMs: Long,
    val beatsPerMinute: Int,
    val recordType: String,
    val sessionId: String? = null,
    val deviceName: String? = null,
)

@Serializable
internal data class SourceRecordIdHrvRecordBackup(
    val sourceRecordId: String,
    val timestampMs: Long,
    val rmssdMs: Float,
    val recordType: String,
    val sessionId: String? = null,
    val deviceName: String? = null,
)

internal fun legacySourceRecordId(
    id: String,
    timestampMs: Long,
): String {
    val suffix = "_$timestampMs"
    return if (id.endsWith(suffix) && id.length > suffix.length) {
        id.dropLast(suffix.length)
    } else {
        id
    }
}
