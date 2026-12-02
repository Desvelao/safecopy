package app.phone_usb_backup.crypto

import app.phone_usb_backup.core.Clock
import app.phone_usb_backup.core.DriveLayout
import app.phone_usb_backup.core.RandomSource
import app.phone_usb_backup.core.crypto.Age
import app.phone_usb_backup.core.crypto.AgeCodec
import app.phone_usb_backup.core.crypto.AgeIdentity
import app.phone_usb_backup.core.crypto.AgeRecipient
import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.core.crypto.FileCodec
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.toLocalDate
import app.phone_usb_backup.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.time.ZoneId
import java.util.Base64
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Opt-in encryption (helper only). Copies are encrypted to a public key, so backups never ask for a password. The
 * private key is kept on this phone ([KeyBox]) and, locked with the backup password, as a key file on each drive;
 * its text form is the recovery key. The format is age, so a backup opens on any computer with the free `age` tool.
 */
@Singleton
class Encryption @Inject constructor(
    private val box: KeyBox,
    private val settingsRepo: SettingsRepository,
    private val random: RandomSource,
    private val clock: Clock,
    private val zoneProvider: Provider<ZoneId>,
) {
    /** Read on each use: the phone's time zone can change while the app keeps running. */
    private val zone: ZoneId get() = zoneProvider.get()

    /** This phone's current key, or null. */
    private fun key(): AgeIdentity? = box.loadAll().firstOrNull()

    /** Makes [identity] the current key; the keys used before stay, for the copies they encrypted. */
    private fun keep(identity: AgeIdentity) =
        box.saveAll(listOf(identity) + box.loadAll().filter { it.toString() != identity.toString() })

    /** A new key, made from the password, not saved until the helper confirms the recovery key was kept. */
    class Pending(val identity: AgeIdentity, val keyFile: ByteArray, val created: String)

    /** Makes a new key and its password-locked key file (scrypt: about a second). */
    suspend fun prepare(password: String): Pending = withContext(Dispatchers.Default) {
        val identity = AgeIdentity.generate(random)
        val created = clock.now().toLocalDate(zone).toString()
        Pending(identity, Age.encryptWithPassword(identity.identityFile(created).toByteArray(), password, random), created)
    }

    /**
     * Turns encryption on with [pending]'s key. The key is kept only once the settings change went through, and any
     * key used before stays on this phone, so earlier encrypted copies still open here.
     */
    suspend fun enable(pending: Pending, unlocked: Boolean): Boolean {
        val ok = settingsRepo.update(unlocked) {
            it.copy(
                encrypt = true, ageRecipient = pending.identity.recipient.toString(),
                keyFile = Base64.getEncoder().encodeToString(pending.keyFile), keyCreated = pending.created,
            )
        }
        if (ok) withContext(Dispatchers.IO) { keep(pending.identity) }
        return ok
    }

    /** Encryption was on before with a key this phone still has: turn it on again with the same key and password. */
    fun canResume(s: Settings): Boolean = !s.encrypt && s.ageRecipient != null && s.keyFile != null && key()?.recipient?.toString() == s.ageRecipient

    suspend fun resume(unlocked: Boolean): Boolean = settingsRepo.update(unlocked) { it.copy(encrypt = true) }

    /** New backups are no longer encrypted; the encrypted ones stay, and this phone keeps the key to open them. */
    suspend fun disable(unlocked: Boolean): Boolean = settingsRepo.update(unlocked) { it.copy(encrypt = false) }

    /** A new key file for the same key, locked with [password]. Older key files stay on the drives (nothing is deleted). */
    suspend fun changePassword(password: String, unlocked: Boolean): Boolean {
        val identity = key() ?: return false
        val created = clock.now().toLocalDate(zone).toString()
        val file = withContext(Dispatchers.Default) { Age.encryptWithPassword(identity.identityFile(created).toByteArray(), password, random) }
        return settingsRepo.update(unlocked) { it.copy(keyFile = Base64.getEncoder().encodeToString(file), keyCreated = created) }
    }

    /** This phone has lost the key (app data cleared): the password opens the key file again. */
    suspend fun unlock(password: String): Boolean = withContext(Dispatchers.Default) {
        val s = settingsRepo.current()
        val file = s.keyFile?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return@withContext false
        val identity = runCatching { AgeIdentity.parse(String(Age.decryptWithPassword(file, password))) }.getOrNull() ?: return@withContext false
        if (identity.recipient.toString() != s.ageRecipient) return@withContext false
        keep(identity)
        true
    }

    /** Encryption is on but this phone does not have the key: it needs the backup password once. */
    fun keyNeeded(s: Settings): Boolean = s.encrypt && key()?.recipient?.toString() != s.ageRecipient

    /** How new copies are written. */
    fun codec(s: Settings): FileCodec {
        val recipient = s.ageRecipient?.let(AgeRecipient::parse)
        return if (s.encrypt && recipient != null) AgeCodec(recipient, random) else FileCodec.PLAIN
    }

    /** Opens copies on [drive], decrypting the encrypted ones with this phone's key (or a key it used before). */
    fun reader(drive: DriveFs): DriveReader = box.loadAll().let { DriveReader(drive, it.firstOrNull(), it.drop(1)) }

    /** The recovery key (`AGE-SECRET-KEY-1…`), to show again to the helper. */
    fun recoveryKey(): String? = key()?.toString()

    /**
     * Puts the current key file on the drive (named by its day and a short fingerprint, so a new password adds a file
     * and never replaces one) and the "How to open" note, when they are missing.
     */
    fun ensureOnDrive(drive: DriveFs, layout: DriveLayout, s: Settings, readme: String) {
        val file = s.keyFile?.let { Base64.getDecoder().decode(it) } ?: return
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(file).take(4).joinToString("") { "%02x".format(it) }
        val name = "key (${s.keyCreated ?: "key"}) $fingerprint.age"
        val path = "${layout.keysDir}/$name"
        if (!drive.exists(path)) {
            drive.mkdirs(layout.keysDir)
            val part = "$path.part"
            drive.openWrite(part).use { it.write(file) }
            drive.rename(part, name)
        }
        if (!drive.exists(layout.readmePath)) drive.createText(layout.readmePath, readme)
    }

    companion object {
        const val MIN_PASSWORD = 8
    }
}
