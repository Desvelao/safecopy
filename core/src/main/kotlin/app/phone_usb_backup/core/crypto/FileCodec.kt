package app.phone_usb_backup.core.crypto

import app.phone_usb_backup.core.RandomSource
import app.phone_usb_backup.core.fs.DriveFs
import java.io.InputStream
import java.io.OutputStream

/** Thrown when an encrypted copy is read on a phone that does not have the key (it needs the backup password). */
class KeyNeededException : AgeException("the backup key is needed")

/**
 * How copies are written to the drive: as they are, or encrypted to an age key (`name.ext.age`). Reading never
 * depends on it: [DriveReader] opens any copy by its name.
 */
interface FileCodec {
    /** Added to the name of each copy: "" or ".age". */
    val suffix: String

    /** Wraps the stream of a new copy. */
    fun wrap(out: OutputStream): OutputStream

    companion object {
        val PLAIN: FileCodec = object : FileCodec {
            override val suffix = ""
            override fun wrap(out: OutputStream) = out
        }
    }
}

/** Encrypts each copy to [recipient], in the age format: the backup password is not needed to make backups. */
class AgeCodec(private val recipient: AgeRecipient, private val random: RandomSource) : FileCodec {
    override val suffix = SUFFIX
    override fun wrap(out: OutputStream): OutputStream = Age.encrypt(out, recipient, random)

    companion object {
        const val SUFFIX = ".age"
    }
}

/**
 * Opens copies on the drive as they were on the phone: an `.age` copy is decrypted with [identity], or with one of
 * the [older] keys this phone used before (throws [KeyNeededException] without any key), any other copy is read as it is.
 */
class DriveReader(
    private val drive: DriveFs,
    private val identity: AgeIdentity? = null,
    private val older: List<AgeIdentity> = emptyList(),
) {
    private val identities = listOfNotNull(identity) + older

    fun open(path: String): InputStream? {
        val input = drive.openRead(path) ?: return null
        if (!isEncrypted(path)) return input
        if (identities.isEmpty()) {
            input.close()
            throw KeyNeededException()
        }
        return try {
            Age.decrypt(input, identities)
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    companion object {
        fun isEncrypted(path: String): Boolean = path.endsWith(AgeCodec.SUFFIX, ignoreCase = true)

        /** The name the file had on the phone: `IMG_1.jpg.age` → `IMG_1.jpg`. */
        fun plainName(name: String): String = if (isEncrypted(name)) name.dropLast(AgeCodec.SUFFIX.length) else name
    }
}
