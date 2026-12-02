package app.phone_usb_backup.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import app.phone_usb_backup.core.FileSystem
import app.phone_usb_backup.core.Preflight
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Facts about the drive behind a SAF tree: its volume, free space, file system and name. */
@Singleton
class DriveInfo @Inject constructor(@ApplicationContext private val context: Context) {
    private val storage get() = context.getSystemService(StorageManager::class.java)

    /** `1234-ABCD:PhoneBackup` → `1234-ABCD`; `primary:…` → `primary`. */
    private fun volumeId(tree: Uri): String? =
        runCatching { DocumentsContract.getTreeDocumentId(tree).substringBefore(':') }.getOrNull()

    private fun volumeFor(tree: Uri): StorageVolume? {
        val id = volumeId(tree) ?: return null
        return storage.storageVolumes.firstOrNull { v ->
            if (id == "primary") v.isPrimary else v.uuid.equals(id, ignoreCase = true)
        }
    }

    private fun directory(v: StorageVolume): File? = when {
        Build.VERSION.SDK_INT >= 30 -> v.directory
        v.isPrimary -> Environment.getExternalStorageDirectory()
        else -> v.uuid?.let { File("/storage/$it") }
    }

    fun freeBytes(tree: Uri): Long? {
        val dir = volumeFor(tree)?.let(::directory) ?: return null
        return runCatching { StatFs(dir.path).availableBytes }.getOrNull()
    }

    fun totalBytes(tree: Uri): Long? {
        val dir = volumeFor(tree)?.let(::directory) ?: return null
        return runCatching { StatFs(dir.path).totalBytes }.getOrNull()
    }

    fun label(tree: Uri): String? = volumeFor(tree)?.getDescription(context)

    fun fileSystem(tree: Uri): FileSystem {
        val v = volumeFor(tree) ?: return FileSystem.UNKNOWN
        if (v.isPrimary) return FileSystem.OTHER // internal storage has no 4 GB limit
        val uuid = v.uuid ?: return FileSystem.UNKNOWN
        // Removable volumes are mounted under /mnt/media_rw/<uuid>; /storage/<uuid> is a FUSE view of it.
        val type = runCatching {
            File("/proc/mounts").readLines().map { it.split(' ') }
                .firstOrNull { it.size > 2 && it[1].endsWith("/$uuid") && it[2] != "fuse" && it[2] != "sdcardfs" }?.get(2)
        }.getOrNull()
        return Preflight.fileSystemOf(type)
    }

    /** True when a removable drive is plugged in that is none of the registered drives behind [trees]. */
    fun otherRemovableDrivePresent(trees: List<Uri>): Boolean {
        val ours = trees.mapNotNull(::volumeId)
        return storage.storageVolumes.any { v ->
            v.isRemovable && v.state == Environment.MEDIA_MOUNTED && ours.none { v.uuid.equals(it, ignoreCase = true) }
        }
    }
}
