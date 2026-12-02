package app.phone_usb_backup.crypto

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.DriveLayout
import app.phone_usb_backup.core.RandomSource
import app.phone_usb_backup.core.crypto.Age
import app.phone_usb_backup.core.crypto.AgeCodec
import app.phone_usb_backup.core.crypto.AgeIdentity
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.data.FakeSettingsDao
import app.phone_usb_backup.data.SettingsRepository
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.ZoneOffset

class FakeKeyBox : KeyBox {
    var keys: List<AgeIdentity> = emptyList()
    override fun loadAll() = keys
    override fun saveAll(keys: List<AgeIdentity>) {
        this.keys = keys
    }

    override fun clear() {
        keys = emptyList()
    }
}

/** Just enough of a drive for the key file and the note: files in memory, `.part` then rename. */
private class MemoryDrive : DriveFs {
    val files = LinkedHashMap<String, ByteArray>()
    override fun isAvailable() = true
    override fun exists(path: String) = path in files
    override fun mkdirs(path: String) {}
    override fun openWrite(path: String): OutputStream = object : ByteArrayOutputStream() {
        override fun close() {
            files[path] = toByteArray()
        }
    }

    override fun rename(from: String, newName: String) {
        val to = from.substringBeforeLast('/') + "/" + newName
        if (to in files) throw IOException("exists: $to")
        files[to] = files.remove(from) ?: throw IOException("missing $from")
    }

    override fun append(path: String, text: String) {
        files[path] = (files[path] ?: ByteArray(0)) + text.toByteArray()
    }

    override fun createText(path: String, text: String) {
        if (path in files) throw IOException("exists: $path")
        files[path] = text.toByteArray()
    }

    override fun readText(path: String) = files[path]?.decodeToString()
    override fun openRead(path: String): InputStream? = files[path]?.let(::ByteArrayInputStream)
    override fun freeBytes(): Long? = null
    override fun size(path: String) = files[path]?.size?.toLong()
}

class EncryptionTest {
    private val dao = FakeSettingsDao()
    private val box = FakeKeyBox()
    private var now = 1_764_633_600_000L // 2025-12-02
    private val clock = Clock { now }
    private val random = java.util.Random(7).let { r -> RandomSource { n -> ByteArray(n).also(r::nextBytes) } }

    private fun setup(scope: TestScope): Pair<SettingsRepository, Encryption> {
        val repo = SettingsRepository(dao, clock, scope.backgroundScope)
        return repo to Encryption(box, repo, random, clock) { ZoneOffset.UTC }
    }

    private fun encryptTo(identity: AgeIdentity, text: String): ByteArray {
        val out = ByteArrayOutputStream()
        AgeCodec(identity.recipient, random).wrap(out).use { it.write(text.toByteArray()) }
        return out.toByteArray()
    }

    @Test
    fun enableKeepsTheKeyAndTheSettingsTogether() = runTest {
        val (repo, enc) = setup(this)
        val pending = enc.prepare("long password")
        assertTrue(enc.enable(pending, unlocked = true))
        val s = repo.current()
        assertTrue(s.encrypt)
        assertEquals(pending.identity.recipient.toString(), s.ageRecipient)
        assertEquals(pending.identity.toString(), enc.recoveryKey())
        assertFalse(enc.keyNeeded(s))
    }

    @Test
    fun aRefusedChangeLeavesTheKeyAlone() = runTest {
        val (repo, enc) = setup(this)
        val first = enc.prepare("long password")
        enc.enable(first, unlocked = true)
        repo.update(true) { it.copy(pinHash = "set") } // the helper protects the settings
        assertFalse(enc.enable(enc.prepare("other password"), unlocked = false))
        assertEquals(listOf(first.identity.toString()), box.keys.map { it.toString() })
    }

    @Test
    fun aNewKeyAfterAResetStillOpensTheOldCopies() = runTest {
        val (repo, enc) = setup(this)
        val old = enc.prepare("long password")
        enc.enable(old, unlocked = true)
        val drive = MemoryDrive()
        drive.files["a.txt.age"] = encryptTo(old.identity, "old copy")
        repo.reset()
        assertFalse(enc.canResume(repo.current())) // the settings forgot the key: setup makes a new one
        val new = enc.prepare("new password")
        assertTrue(enc.enable(new, unlocked = true))
        assertEquals(new.identity.toString(), enc.recoveryKey())
        assertEquals("old copy", enc.reader(drive).open("a.txt.age")!!.readBytes().decodeToString())
    }

    @Test
    fun resumeNeedsTheSameKeyOnThisPhone() = runTest {
        val (repo, enc) = setup(this)
        enc.enable(enc.prepare("long password"), unlocked = true)
        enc.disable(unlocked = true)
        assertTrue(enc.canResume(repo.current()))
        box.clear()
        assertFalse(enc.canResume(repo.current()))
    }

    @Test
    fun theBackupPasswordBringsBackALostKey() = runTest {
        val (repo, enc) = setup(this)
        val pending = enc.prepare("long password")
        enc.enable(pending, unlocked = true)
        box.clear()
        assertTrue(enc.keyNeeded(repo.current()))
        assertFalse(enc.unlock("wrong password"))
        assertTrue(enc.unlock("long password"))
        assertFalse(enc.keyNeeded(repo.current()))
        // A key file for another key is refused even with its own password.
        val other = AgeIdentity.generate(random)
        val otherFile = Age.encryptWithPassword(other.identityFile("2025-12-02").toByteArray(), "other password", random)
        repo.update(true) { it.copy(keyFile = java.util.Base64.getEncoder().encodeToString(otherFile)) }
        assertFalse(enc.unlock("other password"))
    }

    @Test
    fun keyFilesAreAddedNeverReplaced() = runTest {
        val (repo, enc) = setup(this)
        enc.enable(enc.prepare("long password"), unlocked = true)
        val drive = MemoryDrive()
        val layout = DriveLayout("Phone")
        enc.ensureOnDrive(drive, layout, repo.current(), "How to open")
        enc.ensureOnDrive(drive, layout, repo.current(), "How to open, changed")
        val keyFiles = { drive.files.keys.filter { it.startsWith(layout.keysDir + "/") } }
        assertEquals(1, keyFiles().size)
        assertTrue(keyFiles().single().matches(Regex(".*/key \\(2025-12-02\\) [0-9a-f]{8}\\.age")))
        assertEquals("How to open", drive.readText(layout.readmePath))
        assertTrue(drive.files.keys.none { it.endsWith(".part") })

        now += 86_400_000L
        assertTrue(enc.changePassword("another password", unlocked = true))
        enc.ensureOnDrive(drive, layout, repo.current(), "How to open")
        assertEquals(2, keyFiles().size)
        assertNull(drive.files.keys.firstOrNull { it.endsWith(".part") })
    }
}
