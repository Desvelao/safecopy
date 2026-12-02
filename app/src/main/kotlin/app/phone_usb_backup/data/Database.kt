package app.phone_usb_backup.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** How a run ended; the rules live in core ([app.phone_usb_backup.core.RunHistory]). */
typealias RunResult = app.phone_usb_backup.core.RunResult

@Entity(tableName = "backup_run")
data class BackupRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val filesCopied: Int = 0,
    val bytesCopied: Long = 0,
    val alreadyOnDrive: Int = 0,
    val problems: Int = 0,
    val tooLarge: Int = 0,
    val result: String = RunResult.RUNNING.name,
    /** [KIND_BACKUP] or [KIND_CHECK] (a check of the whole backup; it never counts as a backup). */
    val kind: String = KIND_BACKUP,
    /** Backup: copies read back and found identical. Check: files found safe. */
    val verified: Int = 0,
    /** Check: files found damaged or unreadable on the drive. */
    val damaged: Int = 0,
    /** The id of the drive the run used (drive rotation); null for runs made before it was recorded. */
    val driveId: String? = null,
) {
    val runResult: RunResult get() = runCatching { RunResult.valueOf(result) }.getOrDefault(RunResult.FAILED)
    val isCheck: Boolean get() = kind == KIND_CHECK

    companion object {
        const val KIND_BACKUP = "BACKUP"
        const val KIND_CHECK = "CHECK"
    }
}

@Entity(tableName = "settings_row")
data class SettingsEntity(@PrimaryKey val id: Int = 1, val encoded: String)

@Entity(tableName = "settings_snapshot")
data class SnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAt: Long,
    val encoded: String,
    /** Set when a backup succeeded with these settings. */
    val workedAt: Long? = null,
)

@Dao
interface RunDao {
    @Query("SELECT * FROM backup_run ORDER BY startedAt DESC")
    fun all(): Flow<List<BackupRunEntity>>

    @Insert
    suspend fun insert(run: BackupRunEntity): Long

    @Update
    suspend fun update(run: BackupRunEntity)

    @Query("SELECT * FROM backup_run WHERE id = :id")
    suspend fun get(id: Long): BackupRunEntity?

    @Query("UPDATE backup_run SET result = 'INTERRUPTED' WHERE result = 'RUNNING'")
    suspend fun markInterrupted()

    @Query("SELECT * FROM backup_run WHERE result IN ('OK','PARTIAL') AND kind = 'BACKUP' ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastGood(): BackupRunEntity?

    /** Good backups, newest first: with drive rotation, the last one per drive comes from this list. */
    @Query("SELECT * FROM backup_run WHERE result IN ('OK','PARTIAL') AND kind = 'BACKUP' ORDER BY startedAt DESC")
    suspend fun goodBackups(): List<BackupRunEntity>
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings_row WHERE id = 1")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings_row WHERE id = 1")
    suspend fun get(): SettingsEntity?

    @Upsert
    suspend fun put(row: SettingsEntity)

    @Insert
    suspend fun snapshot(s: SnapshotEntity): Long

    @Query("SELECT * FROM settings_snapshot ORDER BY id DESC LIMIT 1")
    suspend fun latestSnapshot(): SnapshotEntity?

    @Query("SELECT * FROM settings_snapshot WHERE workedAt IS NOT NULL ORDER BY id DESC LIMIT 1")
    suspend fun lastWorking(): SnapshotEntity?

    @Query("UPDATE settings_snapshot SET workedAt = :at WHERE id = :id")
    suspend fun markWorked(id: Long, at: Long)

    /** Keeps the newest 200 snapshots, and always the last working one: "Restore last working settings" needs it. */
    @Query(
        "DELETE FROM settings_snapshot WHERE id NOT IN (SELECT id FROM settings_snapshot ORDER BY id DESC LIMIT 200) " +
            "AND id NOT IN (SELECT id FROM settings_snapshot WHERE workedAt IS NOT NULL ORDER BY id DESC LIMIT 1)",
    )
    suspend fun trimSnapshots()
}

@Database(entities = [BackupRunEntity::class, SettingsEntity::class, SnapshotEntity::class], version = 3, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun runs(): RunDao

    abstract fun settings(): SettingsDao

    companion object {
        /** 1 → 2: checks of the whole backup are kept in the history, and runs count their checked files. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE backup_run ADD COLUMN kind TEXT NOT NULL DEFAULT 'BACKUP'")
                db.execSQL("ALTER TABLE backup_run ADD COLUMN verified INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE backup_run ADD COLUMN damaged INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 2 → 3: each run records its drive (drive rotation). Older runs keep null: they used the first drive. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE backup_run ADD COLUMN driveId TEXT")
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
