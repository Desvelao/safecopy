package app.phone_usb_backup.storage

import android.os.Environment
import app.phone_usb_backup.core.fs.SourceFile
import app.phone_usb_backup.core.fs.SourceFs
import java.io.File
import java.io.InputStream
import javax.inject.Inject

/**
 * Reads shared storage with plain files (sideload build, all-files access). `Android/data` and `Android/obb`
 * belong to other apps and are skipped.
 */
class AllFilesSource @Inject constructor() : SourceFs {
    val root: File get() = Environment.getExternalStorageDirectory()

    override fun walk(folder: String, skipDir: (String) -> Boolean, onUnreadable: (String) -> Unit, visit: (SourceFile) -> Unit) {
        val base = root
        val start = File(base, folder)
        if (!start.isDirectory) return
        val prefix = base.absolutePath.trimEnd('/') + "/"
        start.walkTopDown()
            .onEnter { dir ->
                val rel = dir.absolutePath.removePrefix(prefix)
                dir == start || (!isPrivate(rel) && !skipDir(rel))
            }
            // A folder that cannot be listed (permission lost, I/O error) would otherwise be skipped without a trace.
            .onFail { dir, _ -> onUnreadable(dir.absolutePath.removePrefix(prefix)) }
            .filter { it.isFile }
            .forEach { f -> visit(SourceFile(f.absolutePath.removePrefix(prefix), f.length(), f.lastModified())) }
    }

    override fun open(path: String): InputStream = File(root, path).inputStream()

    fun exists(folder: String): Boolean = File(root, folder).isDirectory

    /** Total size of a folder, for the folder list. */
    fun sizeOf(folder: String, skipDir: (String) -> Boolean): Long {
        var total = 0L
        walk(folder, skipDir) { total += it.size }
        return total
    }

    /** Sub-folders of [folder] ("" = top level), for "Add another folder". */
    fun subfolders(folder: String): List<String> =
        (File(root, folder).listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .map { if (folder.isEmpty()) it.name else "$folder/${it.name}" }
            .filterNot { isPrivate(it) }
            .sorted()

    private fun isPrivate(rel: String) =
        rel == "Android/data" || rel.startsWith("Android/data/") || rel == "Android/obb" || rel.startsWith("Android/obb/")
}
