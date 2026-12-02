package app.phone_usb_backup.storage

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.core.Problems
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.core.fs.DriveLostException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/**
 * The backup drive through the Storage Access Framework: the tree the person picked once, with its permission
 * persisted. Folder listings are cached for the life of this object (one run), so each folder is listed once.
 * Nothing here deletes a document.
 */
class SafDrive(private val resolver: ContentResolver, private val tree: Uri, private val freeSpace: () -> Long?) : DriveFs {
    private val rootId: String = DocumentsContract.getTreeDocumentId(tree)
    // USB drives (FAT32/exFAT) ignore letter case, so names and paths are looked up case-blind:
    // `IMG.jpg` exists when `img.jpg` is on the drive.
    private val children = HashMap<String, MutableMap<String, String>>() // dir docId -> name -> docId
    private val ids = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER) // path -> docId

    private fun uri(docId: String): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    override fun isAvailable(): Boolean = try {
        resolver.query(uri(rootId), arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { it.moveToFirst() } ?: false
    } catch (_: Exception) {
        false
    }

    private fun list(dirId: String): MutableMap<String, String> = children.getOrPut(dirId) {
        val map = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, dirId)
        try {
            resolver.query(childrenUri, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) map[c.getString(1)] = c.getString(0)
            } ?: throw DriveLostException()
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw DriveLostException(e)
        }
        map
    }

    private fun resolve(path: String): String? {
        if (path.isEmpty()) return rootId
        ids[path]?.let { return it }
        val parent = resolve(path.substringBeforeLast('/', "")) ?: return null
        val id = list(parent)[path.substringAfterLast('/')] ?: return null
        ids[path] = id
        return id
    }

    override fun exists(path: String): Boolean = resolve(path) != null

    override fun size(path: String): Long? {
        val id = resolve(path) ?: return null
        return wrap {
            resolver.query(uri(id), arrayOf(Document.COLUMN_SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
        }
    }

    override fun mkdirs(path: String) {
        if (path.isEmpty() || resolve(path) != null) return
        val parentPath = path.substringBeforeLast('/', "")
        mkdirs(parentPath)
        create(parentPath, path.substringAfterLast('/'), Document.MIME_TYPE_DIR)
    }

    private fun create(parentPath: String, name: String, mime: String): String {
        val parentId = resolve(parentPath) ?: throw FileNotFoundException(parentPath)
        val created = wrap { DocumentsContract.createDocument(resolver, uri(parentId), mime, name) } ?: throw IOException("could not create $name")
        val id = DocumentsContract.getDocumentId(created)
        val actualName = displayName(created)
        if (actualName != null && actualName != name) {
            // Some providers rename on clash; never write to a file we didn't ask for. The file is there now
            // (nothing is ever deleted), so remember it: later checks must see that its name is taken.
            list(parentId)[actualName] = id
            throw IOException("provider renamed $name to $actualName")
        }
        list(parentId)[name] = id
        ids[if (parentPath.isEmpty()) name else "$parentPath/$name"] = id
        return id
    }

    private fun displayName(doc: Uri): String? = runCatching {
        resolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun fileId(path: String): String =
        resolve(path) ?: create(path.substringBeforeLast('/', ""), path.substringAfterLast('/'), MIME)

    /**
     * The stream syncs the file to the drive when it is closed. Without that, a write the drive cannot hold (full, or
     * failing) is only noticed by the system later, and the `.part` file looks complete. With it, the error
     * (`ENOSPC` for a full drive) reaches the copy before the file is renamed.
     */
    override fun openWrite(path: String): OutputStream = wrap {
        val pfd = resolver.openFileDescriptor(uri(fileId(path)), "wt") ?: throw IOException("no stream")
        object : ParcelFileDescriptor.AutoCloseOutputStream(pfd) {
            override fun close() {
                try {
                    flush()
                    Os.fsync(pfd.fileDescriptor)
                } catch (e: ErrnoException) {
                    super.close()
                    throw IOException(e.message, e)
                }
                super.close()
            }
        }
    }

    override fun rename(from: String, newName: String) {
        val dir = from.substringBeforeLast('/', "")
        val target = if (dir.isEmpty()) newName else "$dir/$newName"
        if (exists(target)) throw IOException("$target already exists")
        val id = resolve(from) ?: throw FileNotFoundException(from)
        val renamed = wrap { DocumentsContract.renameDocument(resolver, uri(id), newName) }
        val newId = renamed?.let { DocumentsContract.getDocumentId(it) } ?: id
        // The provider may pick another name (made unique or FAT-safe): record the name the file really has.
        val actualName = displayName(renamed ?: uri(newId)) ?: newName
        val parentId = resolve(dir) ?: throw FileNotFoundException(dir)
        list(parentId).apply {
            remove(from.substringAfterLast('/'))
            put(actualName, newId)
        }
        ids.remove(from)
        ids[if (dir.isEmpty()) actualName else "$dir/$actualName"] = newId
        if (actualName != newName) throw IOException("provider renamed $newName to $actualName")
    }

    /** Synced before it returns, like [openWrite]: an index line counts only once it is on the drive. */
    override fun append(path: String, text: String) {
        val pfd = wrap { resolver.openFileDescriptor(uri(fileId(path)), "wa") } ?: throw IOException("no stream")
        ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
            wrap {
                out.write(text.toByteArray())
                out.flush()
                try {
                    Os.fsync(pfd.fileDescriptor)
                } catch (e: ErrnoException) {
                    throw IOException(e.message, e)
                }
            }
        }
    }

    /** Written as `name.part`, synced and then renamed, like a copy: a pulled-out drive never leaves half a file. */
    override fun createText(path: String, text: String) {
        if (exists(path)) throw IOException("$path already exists")
        val part = "$path.part"
        openWrite(part).use { it.write(text.toByteArray()) }
        rename(part, path.substringAfterLast('/'))
    }

    override fun readText(path: String): String? {
        val id = resolve(path) ?: return null
        return wrap { resolver.openInputStream(uri(id)) }?.use { it.readBytes().toString(Charsets.UTF_8) }
    }

    override fun openRead(path: String): java.io.InputStream? {
        val id = resolve(path) ?: return null
        return wrap { resolver.openInputStream(uri(id)) }
    }

    override fun freeBytes(): Long? = freeSpace()

    private inline fun <T> wrap(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        // The provider reports a full or read-only drive as IllegalStateException ("Failed to touch …: Read-only
        // file system"): that drive is still there, so keep the reason instead of calling it unplugged.
        if (Problems.classify(e, null) != Problem.UNKNOWN) throw IOException(e.message, e)
        // SecurityException / IllegalArgumentException when the drive went away or the grant is gone.
        throw DriveLostException(e)
    }

    private companion object {
        const val MIME = "application/octet-stream"
    }
}
