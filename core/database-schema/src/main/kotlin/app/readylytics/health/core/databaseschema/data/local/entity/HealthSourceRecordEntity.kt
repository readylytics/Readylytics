package app.readylytics.health.core.databaseschema.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "health_source_records",
    indices = [
        Index(value = ["sourceRecordId"], unique = true),
        Index(value = ["recordType", "metadataState", "recordStartMs"]),
    ],
)
data class HealthSourceRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sourceRecordId: String,
    val recordType: String,
    val createdAtMs: Long,
    val originPackage: String? = null,
    val recordStartMs: Long? = null,
    val recordEndExclusiveMs: Long? = null,
    val lastModifiedMs: Long? = null,
    @ColumnInfo(defaultValue = "UNKNOWN")
    val metadataState: String = "UNKNOWN",
    @ColumnInfo(defaultValue = "0")
    val sourceRevision: Long = 0,
)
