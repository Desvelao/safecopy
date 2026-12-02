package app.phone_usb_backup.data

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.SettingsCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An in-memory [SettingsDao] with the same rules as the Room queries. */
class FakeSettingsDao : SettingsDao {
    val row = MutableStateFlow<SettingsEntity?>(null)
    val snapshots = ArrayList<SnapshotEntity>()
    private var nextId = 1L

    override fun observe(): Flow<SettingsEntity?> = row
    override suspend fun get(): SettingsEntity? = row.value
    override suspend fun put(row: SettingsEntity) {
        this.row.value = row
    }

    override suspend fun snapshot(s: SnapshotEntity): Long = nextId++.also { snapshots += s.copy(id = it) }
    override suspend fun latestSnapshot(): SnapshotEntity? = snapshots.maxByOrNull { it.id }
    override suspend fun lastWorking(): SnapshotEntity? = snapshots.filter { it.workedAt != null }.maxByOrNull { it.id }
    override suspend fun markWorked(id: Long, at: Long) {
        val i = snapshots.indexOfFirst { it.id == id }
        if (i >= 0) snapshots[i] = snapshots[i].copy(workedAt = at)
    }

    override suspend fun trimSnapshots() {
        val newest = snapshots.sortedByDescending { it.id }.take(200).map { it.id }.toSet()
        val worked = lastWorking()?.id
        snapshots.removeAll { it.id !in newest && it.id != worked }
    }
}

class SettingsRepositoryTest {
    private val dao = FakeSettingsDao()
    private var now = 1_000L
    private val clock = Clock { now }

    private fun repo(scope: TestScope) = SettingsRepository(dao, clock, scope.backgroundScope)

    @Test
    fun safeChangesAreSavedAndSnapshotted() = runTest {
        val repo = repo(this)
        assertTrue(repo.update(false) { it.copy(largeText = true) })
        assertTrue(repo.current().largeText)
        assertEquals(1, dao.snapshots.size)
        assertTrue(repo.update(false) { it }) // no change, no snapshot
        assertEquals(1, dao.snapshots.size)
    }

    @Test
    fun riskyChangesNeedTheHelperWhileProtected() = runTest {
        val repo = repo(this)
        repo.update(true) { it.copy(folders = listOf("DCIM"), pinHash = "h") }
        assertFalse(repo.update(false) { it.copy(folders = emptyList()) })
        assertEquals(listOf("DCIM"), repo.current().folders)
        assertTrue(repo.update(true) { it.copy(folders = emptyList()) })
        assertEquals(emptyList<String>(), repo.current().folders)
    }

    @Test
    fun markWorkingRecordsTheSettingsTheRunUsed() = runTest {
        val repo = repo(this)
        repo.update(true) { it.copy(folders = listOf("DCIM")) }
        val used = repo.current()
        repo.update(true) { it.copy(folders = listOf("Download")) } // changed while the backup ran
        now = 2_000L
        repo.markWorking(used)
        val worked = dao.lastWorking()
        assertNotNull(worked)
        assertEquals(listOf("DCIM"), SettingsCodec.decode(worked!!.encoded).folders)
        assertEquals(2_000L, worked.workedAt)
    }

    @Test
    fun restoreLastWorkingBringsBackBackupSettingsButKeepsPersonalOnes() = runTest {
        val repo = repo(this)
        assertFalse(repo.restoreLastWorking()) // nothing has worked yet
        repo.update(true) { it.copy(folders = listOf("DCIM"), excludes = listOf("*.tmp"), driveId = "d1", pinHash = "h") }
        repo.markWorking(repo.current())
        repo.update(true) { it.copy(folders = listOf("Music"), excludes = emptyList(), driveId = "d2", largeText = true, pinHash = "h2") }
        assertTrue(repo.restoreLastWorking())
        val s = repo.current()
        assertEquals(listOf("DCIM"), s.folders)
        assertEquals(listOf("*.tmp"), s.excludes)
        assertEquals("d1", s.driveId)
        assertTrue(s.largeText)
        assertEquals("h2", s.pinHash)
    }

    @Test
    fun manyChangesNeverTrimTheLastWorkingSnapshot() = runTest {
        val repo = repo(this)
        repo.update(true) { it.copy(folders = listOf("DCIM")) }
        repo.markWorking(repo.current())
        repeat(250) { n -> repo.update(true) { it.copy(reminderWeeks = 1 + n % 2, largeText = n % 3 == 0) } }
        assertTrue(dao.snapshots.size <= 201)
        assertTrue(repo.restoreLastWorking())
        assertEquals(listOf("DCIM"), repo.current().folders)
    }

    @Test
    fun resetGoesBackToDefaults() = runTest {
        val repo = repo(this)
        repo.update(true) { it.copy(folders = listOf("DCIM"), pinHash = "h") }
        repo.reset()
        assertEquals(Settings(), repo.current())
    }
}
