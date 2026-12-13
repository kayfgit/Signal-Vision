package app.signalvision.log

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** A signal that has been logged at least once. [id] is the same key the live list uses ("WIFI:aa:bb:..."). */
@Entity(tableName = "sources")
data class LoggedSource(
    @PrimaryKey val id: String,
    val kind: String,
    val address: String,
    val name: String?,
    val vendor: String?,
    /** 0 none, 1 possible camera, 2 likely camera (Suspicion ordinal). */
    val suspicion: Int,
    @ColumnInfo(name = "first_seen") val firstSeenMs: Long,
    @ColumnInfo(name = "last_seen") val lastSeenMs: Long
) {
    companion object {
        /** An updated record: newest name and maker if known, strongest flag, earliest and latest sighting. */
        fun merge(old: LoggedSource, new: LoggedSource) = new.copy(
            name = new.name ?: old.name,
            vendor = new.vendor ?: old.vendor,
            suspicion = maxOf(old.suspicion, new.suspicion),
            firstSeenMs = minOf(old.firstSeenMs, new.firstSeenMs),
            lastSeenMs = maxOf(old.lastSeenMs, new.lastSeenMs)
        )
    }
}

/** One reading of one signal with the phone's GPS position. */
@Entity(
    tableName = "samples",
    foreignKeys = [ForeignKey(LoggedSource::class, ["id"], ["source_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("source_id"), Index("time")]
)
data class LoggedSample(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    @ColumnInfo(name = "source_id") val sourceId: String,
    val time: Long,
    val lat: Double,
    val lon: Double,
    @ColumnInfo(name = "accuracy") val accuracyM: Float,
    val rssi: Int
)

/** A camera you added yourself, stored as OpenStreetMap tags (JSON object text). */
@Entity(tableName = "user_cameras")
data class UserCameraRow(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val lat: Double,
    val lon: Double,
    @ColumnInfo(name = "tags_json") val tagsJson: String,
    val created: Long,
    val updated: Long
)

/** A name you gave a signal, by the same id the live list uses. Kept when the log is cleared. */
@Entity(tableName = "signal_names")
data class SignalNameRow(@PrimaryKey val id: String, val name: String, val updated: Long)

/** A logged signal with totals, for the list. [name] is the one you gave it, if any. */
data class SourceSummary(
    val id: String,
    val kind: String,
    val address: String,
    val name: String?,
    val vendor: String?,
    val suspicion: Int,
    @ColumnInfo(name = "last_seen") val lastSeenMs: Long,
    val samples: Int,
    @ColumnInfo(name = "max_rssi") val maxRssi: Int
)

@Dao
interface SignalLogDao {
    @Upsert
    suspend fun upsertSources(sources: List<LoggedSource>)

    @Insert
    suspend fun insertSamples(samples: List<LoggedSample>)

    @Query("SELECT * FROM sources WHERE id IN (:ids)")
    suspend fun sourcesById(ids: List<String>): List<LoggedSource>

    /** Stores a batch, keeping what's already known about each signal (first sighting, name, flags). */
    @Transaction
    suspend fun write(sources: List<LoggedSource>, samples: List<LoggedSample>) {
        val known = sourcesById(sources.map { it.id }).associateBy { it.id }
        upsertSources(sources.map { new -> known[new.id]?.let { LoggedSource.merge(it, new) } ?: new })
        insertSamples(samples)
    }

    @Query(
        """
        SELECT s.id, s.kind, s.address, COALESCE(n.name, s.name) AS name, s.vendor, s.suspicion, s.last_seen,
               COUNT(m.rowId) AS samples, MAX(m.rssi) AS max_rssi
        FROM sources s JOIN samples m ON m.source_id = s.id
        LEFT JOIN signal_names n ON n.id = s.id
        GROUP BY s.id
        ORDER BY s.suspicion DESC, samples DESC
        """
    )
    fun summaries(): Flow<List<SourceSummary>>

    @Query("SELECT * FROM samples WHERE source_id = :id ORDER BY time")
    suspend fun samples(id: String): List<LoggedSample>

    @Query("SELECT COUNT(*) FROM samples")
    fun sampleCount(): Flow<Int>

    @Query("DELETE FROM sources")
    suspend fun deleteAll()

    @Query("DELETE FROM sources WHERE id = :id")
    suspend fun delete(id: String)

    // ---- cameras you added ----

    @Query("SELECT * FROM user_cameras ORDER BY created")
    fun userCameras(): Flow<List<UserCameraRow>>

    @Upsert
    suspend fun saveUserCamera(row: UserCameraRow): Long

    @Query("SELECT * FROM user_cameras WHERE rowId = :rowId")
    suspend fun userCamera(rowId: Long): UserCameraRow?

    @Query("DELETE FROM user_cameras WHERE rowId = :rowId")
    suspend fun deleteUserCamera(rowId: Long)

    // ---- names you gave signals ----

    @Query("SELECT * FROM signal_names")
    fun names(): Flow<List<SignalNameRow>>

    @Upsert
    suspend fun saveName(row: SignalNameRow)

    @Query("DELETE FROM signal_names WHERE id = :id")
    suspend fun deleteName(id: String)
}

/**
 * Everything the app saves about the world: the signal log, the cameras you added and the names you gave
 * signals. Kept on this phone
 * only (backups are off for the whole app).
 */
@Database(
    entities = [LoggedSource::class, LoggedSample::class, UserCameraRow::class, SignalNameRow::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)]
)
abstract class SignalLogDb : RoomDatabase() {
    abstract fun dao(): SignalLogDao

    companion object {
        @Volatile private var instance: SignalLogDb? = null

        fun get(context: Context): SignalLogDb = instance ?: synchronized(this) {
            instance
                ?: Room.databaseBuilder(context.applicationContext, SignalLogDb::class.java, "signal_log.db").build().also { instance = it }
        }
    }
}
