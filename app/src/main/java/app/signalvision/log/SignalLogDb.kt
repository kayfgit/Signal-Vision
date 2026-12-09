package app.signalvision.log

import android.content.Context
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
)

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

/** A logged signal with totals, for the list. */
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

    @Transaction
    suspend fun write(sources: List<LoggedSource>, samples: List<LoggedSample>) {
        upsertSources(sources)
        insertSamples(samples)
    }

    @Query("SELECT first_seen FROM sources WHERE id = :id")
    suspend fun firstSeen(id: String): Long?

    @Query(
        """
        SELECT s.id, s.kind, s.address, s.name, s.vendor, s.suspicion, s.last_seen,
               COUNT(m.rowId) AS samples, MAX(m.rssi) AS max_rssi
        FROM sources s JOIN samples m ON m.source_id = s.id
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
}

/** The signal log: kept on this phone only (backups are off for the whole app). */
@Database(entities = [LoggedSource::class, LoggedSample::class], version = 1, exportSchema = true)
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
