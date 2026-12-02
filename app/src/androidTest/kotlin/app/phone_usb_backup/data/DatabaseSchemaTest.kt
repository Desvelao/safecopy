package app.phone_usb_backup.data

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks the exported schemas in `app/schemas` (served as test assets). When the database version goes up, add a
 * test here that creates the old version with [helper], runs the new `Migration` with
 * `helper.runMigrationsAndValidate(DB, newVersion, true, MIGRATION_x_y)`, and checks the data survived.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseSchemaTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun version1SchemaOpensWithTheCurrentCode() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO settings_row (id, encoded) VALUES (1, 'x')")
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(context, AppDatabase::class.java, DB).addMigrations(*AppDatabase.MIGRATIONS).build()
        try {
            assertEquals("x", runBlocking { room.settings().get() }?.encoded)
        } finally {
            room.close()
        }
    }

    @Test
    fun migrate1To2KeepsRunsAsBackups() {
        helper.createDatabase(DB, 1).use { db ->
            db.execSQL("INSERT INTO backup_run (id, startedAt, endedAt, filesCopied, bytesCopied, alreadyOnDrive, problems, tooLarge, result) VALUES (1, 10, 20, 3, 30, 0, 0, 0, 'OK')")
        }
        helper.runMigrationsAndValidate(DB, 2, true, AppDatabase.MIGRATION_1_2).use { db ->
            db.query("SELECT kind, verified, damaged, filesCopied FROM backup_run WHERE id = 1").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(BackupRunEntity.KIND_BACKUP, c.getString(0))
                assertEquals(0, c.getInt(1))
                assertEquals(0, c.getInt(2))
                assertEquals(3, c.getInt(3))
            }
        }
    }

    @Test
    fun migrate2To3KeepsRunsWithoutADrive() {
        helper.createDatabase(DB, 2).use { db ->
            db.execSQL("INSERT INTO backup_run (id, startedAt, endedAt, filesCopied, bytesCopied, alreadyOnDrive, problems, tooLarge, result, kind, verified, damaged) VALUES (1, 10, 20, 3, 30, 0, 0, 0, 'OK', 'BACKUP', 3, 0)")
        }
        helper.runMigrationsAndValidate(DB, 3, true, AppDatabase.MIGRATION_2_3).use { db ->
            db.query("SELECT driveId, filesCopied, result FROM backup_run WHERE id = 1").use { c ->
                assertEquals(true, c.moveToFirst())
                assertEquals(true, c.isNull(0))
                assertEquals(3, c.getInt(1))
                assertEquals("OK", c.getString(2))
            }
        }
    }

    private companion object {
        const val DB = "schema-test.db"
    }
}
