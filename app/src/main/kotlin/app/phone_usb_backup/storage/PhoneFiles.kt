package app.phone_usb_backup.storage

import app.phone_usb_backup.core.fs.PhoneFs
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject

/** Puts restored files into shared storage with plain files (sideload build, all-files access). */
class PhoneFiles @Inject constructor(private val source: AllFilesSource) : PhoneFs {
    fun file(path: String): File = File(source.root, path)

    // A folder with that name also blocks the place: report a size no file can match.
    override fun size(path: String): Long? = file(path).let { if (it.isFile) it.length() else if (it.exists()) -1L else null }

    override fun open(path: String): InputStream = file(path).inputStream()

    override fun openWrite(path: String): OutputStream {
        val f = file(path)
        f.parentFile?.mkdirs()
        return FileOutputStream(f)
    }

    // File.renameTo replaces an existing file on Linux: check first, the person's files are never overwritten.
    override fun rename(from: String, to: String) {
        val target = file(to)
        if (target.exists()) throw IOException("$to already exists")
        if (!file(from).renameTo(target)) throw IOException("could not rename $from")
    }

    override fun delete(path: String): Boolean = file(path).delete()

    override fun setModified(path: String, millis: Long) {
        file(path).setLastModified(millis)
    }
}
