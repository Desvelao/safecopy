package app.phone_usb_backup.core.fs

import java.io.InputStream
import java.io.OutputStream

/** A file on the phone. [path] is relative to shared storage and uses `/`, e.g. `DCIM/Camera/IMG_1.jpg`. */
data class SourceFile(val path: String, val size: Long, val modified: Long) {
    val name: String get() = path.substringAfterLast('/')
}

/** The phone side: reads shared storage. Sideload builds use plain files; a Play build could use MediaStore. */
interface SourceFs {
    /**
     * Calls [visit] for every regular file below [folder]; [skipDir] gets each folder's relative path.
     * [onUnreadable] gets the relative path of each folder that could not be listed, so it is not missed silently.
     */
    fun walk(folder: String, skipDir: (String) -> Boolean, onUnreadable: (String) -> Unit = {}, visit: (SourceFile) -> Unit)

    fun open(path: String): InputStream
}

/**
 * The drive side. Paths are relative to the folder picked as the backup drive and use `/`.
 * There is deliberately no delete: the app never removes anything from the drive.
 */
interface DriveFs {
    fun isAvailable(): Boolean

    fun exists(path: String): Boolean

    fun mkdirs(path: String)

    /** Creates [path] (or truncates it when it exists) and opens it for writing. Only used for `.part` files. */
    fun openWrite(path: String): OutputStream

    /** Renames [from] to [newName] in the same folder. Fails if a file called [newName] is already there. */
    fun rename(from: String, newName: String)

    /** Appends [text] to [path], creating it when missing. */
    fun append(path: String, text: String)

    /** Writes a new file; fails if it exists. */
    fun createText(path: String, text: String)

    fun readText(path: String): String?

    /** Opens a file on the drive for reading, or null when it does not exist. */
    fun openRead(path: String): InputStream?

    fun freeBytes(): Long?

    /** Size of the file at [path], or null when there is none. */
    fun size(path: String): Long?
}

/** Thrown when the drive went away mid-run (cable pulled, drive ejected). */
class DriveLostException(cause: Throwable? = null) : java.io.IOException("drive lost", cause)

/**
 * The phone side for putting files back (restore) and for "Free up space". Paths are relative to shared storage.
 * [delete] removes the restore's own unfinished `.part` file, or a file the helper chose in "Free up space" after its
 * copy on the drive was read back and found identical ([app.phone_usb_backup.core.FreeUpper]); a person's files on
 * the phone are never overwritten.
 */
interface PhoneFs {
    /** Size of the file at [path], or null when there is no file there. */
    fun size(path: String): Long?

    fun open(path: String): InputStream

    /** Creates [path] and its folders (or truncates [path]) and opens it for writing. */
    fun openWrite(path: String): OutputStream

    /** Renames [from] to [to]; fails if [to] exists. */
    fun rename(from: String, to: String)

    /** Deletes the file at [path]; false when it could not be deleted. */
    fun delete(path: String): Boolean

    fun setModified(path: String, millis: Long)
}
