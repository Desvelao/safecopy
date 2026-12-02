package app.phone_usb_backup.ui.browse

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.util.Log
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.core.crypto.DriveReader
import app.phone_usb_backup.crypto.Encryption
import app.phone_usb_backup.core.BrowseFile
import app.phone_usb_backup.core.BrowseListing
import app.phone_usb_backup.core.DriveBrowser
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.RestoreResult
import app.phone_usb_backup.core.Restorer
import app.phone_usb_backup.core.fs.DriveFs
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.storage.PhoneFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface BrowseState {
    /** The backup is encrypted and this phone needs the backup password once. */
    data object KeyNeeded : BrowseState

    data object Loading : BrowseState

    /** The backup drive is not plugged in (or another drive is). */
    data class NoDrive(val check: DriveCheck) : BrowseState
    data class Ready(val folder: String, val listing: BrowseListing, val total: Int) : BrowseState
}

sealed interface RestoreUi {
    data object Idle : RestoreUi
    data object Working : RestoreUi
    data class Done(val result: RestoreResult) : RestoreUi

    /** Copying failed (phone full, permission gone, drive unplugged). */
    data object Failed : RestoreUi
}

/** Handing a contacts or calendar file to the phone's own app, which imports it. */
sealed interface HandoffUi {
    data object Idle : HandoffUi
    data object Working : HandoffUi
    data object Damaged : HandoffUi
    data object Failed : HandoffUi

    /** No app on the phone opens this kind of file. */
    data object NoApp : HandoffUi
}

/** What the phone's apps call these files, so "Put back" finds the Contacts or Calendar app. */
fun importType(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
    "vcf" -> "text/x-vcard"
    "ics" -> "text/calendar"
    else -> null
}

/** Browse the backed-up files on the drive and copy one back to the phone. The drive is only read. */
@HiltViewModel
class BrowseViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val controller: BackupController,
    private val phone: PhoneFiles,
    private val encryption: Encryption,
) : ViewModel() {
    private val _state = MutableStateFlow<BrowseState>(BrowseState.Loading)
    val state: StateFlow<BrowseState> = _state
    private val _selected = MutableStateFlow<BrowseFile?>(null)
    val selected: StateFlow<BrowseFile?> = _selected
    private val _restore = MutableStateFlow<RestoreUi>(RestoreUi.Idle)
    val restore: StateFlow<RestoreUi> = _restore
    private val _handoff = MutableStateFlow<HandoffUi>(HandoffUi.Idle)
    val handoff: StateFlow<HandoffUi> = _handoff

    private var drive: DriveFs? = null

    /** Where each folder's list was scrolled to (first visible item, its offset), so going back returns there. */
    private val scroll = HashMap<String, Pair<Int, Int>>()

    fun scrollOf(folder: String?): Pair<Int, Int> = folder?.let(scroll::get) ?: (0 to 0)

    fun saveScroll(folder: String?, index: Int, offset: Int) {
        if (folder != null) scroll[folder] = index to offset
    }
    private var browser: DriveBrowser? = null

    // SafDrive caches folder listings in plain maps: all drive reads go through one thread.
    private val driveDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    init {
        load()
    }

    /** The backup password, when this phone lost the key; reloads on success. */
    suspend fun unlockKey(password: String): Boolean = encryption.unlock(password).also { if (it) load() }

    fun load() {
        viewModelScope.launch {
            _state.value = BrowseState.Loading
            val s = settings.current()
            val status = controller.driveStatus(s)
            if (status.check != DriveCheck.OK) {
                _state.value = BrowseState.NoDrive(status.check)
                return@launch
            }
            if (encryption.keyNeeded(s)) {
                _state.value = BrowseState.KeyNeeded
                return@launch
            }
            val result = withContext(driveDispatcher) {
                runCatching {
                    val d = controller.drive(s)!!
                    val layout = controller.layout(s)
                    d to DriveBrowser(d.readText(layout.indexPath), layout)
                }.getOrNull()
            }
            if (result == null) {
                _state.value = BrowseState.NoDrive(DriveCheck.MISSING)
                return@launch
            }
            drive = result.first
            browser = result.second
            show((state.value as? BrowseState.Ready)?.folder ?: "")
        }
    }

    private fun show(folder: String) {
        val b = browser ?: return
        _state.value = BrowseState.Ready(folder, b.list(folder), b.totalFiles)
    }

    fun open(folder: String) = show(folder)

    fun select(file: BrowseFile?) {
        _selected.value = file
        _restore.value = RestoreUi.Idle
        _handoff.value = HandoffUi.Idle
    }

    /** One step back: from a file to its folder, from a folder to its parent. False at the top. */
    fun back(): Boolean {
        if (_selected.value != null) {
            select(null)
            return true
        }
        val s = state.value as? BrowseState.Ready ?: return false
        if (s.folder.isEmpty()) return false
        show(s.folder.substringBeforeLast('/', ""))
        return true
    }

    fun restore(file: BrowseFile) {
        val d = drive ?: return
        if (_restore.value == RestoreUi.Working) return
        _restore.value = RestoreUi.Working
        viewModelScope.launch {
            _restore.value = withContext(driveDispatcher) {
                try {
                    val r = Restorer(d, phone, encryption.reader(d)).restore(file.entry)
                    // So the gallery and file apps see the file at once.
                    if (r is RestoreResult.Restored) {
                        MediaScannerConnection.scanFile(context, arrayOf(phone.file(r.phonePath).absolutePath), null, null)
                    }
                    RestoreUi.Done(r)
                } catch (e: Exception) {
                    Log.w(TAG, "Restore failed", e)
                    RestoreUi.Failed
                }
            }
        }
    }

    /**
     * Copies [file] into the app's own cache (checked against its checksum) and gives a link another app may read,
     * or null when it cannot (the state says why). The drive is only read.
     */
    suspend fun prepareHandoff(file: BrowseFile): android.net.Uri? {
        val d = drive ?: return null
        if (_handoff.value == HandoffUi.Working) return null
        _handoff.value = HandoffUi.Working
        if (file.damaged) {
            _handoff.value = HandoffUi.Damaged
            return null
        }
        return withContext(driveDispatcher) {
            try {
                val dir = java.io.File(context.cacheDir, "handoff").apply { mkdirs() }
                // Only the app's own earlier hand-off copies are removed.
                dir.listFiles()?.forEach { it.delete() }
                val out = java.io.File(dir, file.name)
                val hasher = app.phone_usb_backup.core.Hasher()
                val input = encryption.reader(d).open(file.entry.backupPath) ?: throw java.io.FileNotFoundException(file.entry.backupPath)
                input.use { inp ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            hasher.update(buf, n)
                        }
                    }
                }
                val expected = file.entry.checksum
                if (app.phone_usb_backup.core.Checksums.isChecksum(expected) && hasher.value() != expected) {
                    out.delete()
                    _handoff.value = HandoffUi.Damaged
                    return@withContext null
                }
                _handoff.value = HandoffUi.Idle
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", out)
            } catch (e: Exception) {
                Log.w(TAG, "Could not prepare ${file.name}", e)
                _handoff.value = HandoffUi.Failed
                null
            }
        }
    }

    fun noApp() {
        _handoff.value = HandoffUi.NoApp
    }

    /** A picture from the drive, scaled down to about [px] wide, or null when it cannot be read. */
    suspend fun picture(file: BrowseFile, px: Int): Bitmap? {
        val key = "${file.entry.backupPath}@$px"
        thumbs.get(key)?.let { return it }
        val d = drive ?: return null
        return withContext(driveDispatcher) {
            runCatching { decode(d, file.entry.backupPath, px) }
                .onFailure { Log.w(TAG, "Could not show ${file.entry.backupPath}", it) }
                .getOrNull()?.also { thumbs.put(key, it) }
        }
    }

    private fun decode(d: DriveFs, path: String, px: Int): Bitmap? {
        // An encrypted copy is decrypted once into memory; a plain one is read straight from the drive each time.
        val open: () -> java.io.InputStream? = if (DriveReader.isEncrypted(path)) {
            val bytes = encryption.reader(d).open(path)?.use { it.readBytes() } ?: return null
            { bytes.inputStream() }
        } else {
            { d.openRead(path) }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // With inJustDecodeBounds, decodeStream always returns null: only the sizes in [bounds] count.
        (open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
        val bitmap = open()?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val rotation = runCatching {
            open()?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
        if (rotation == 0) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
    }

    private companion object {
        const val TAG = "Browse"
    }
}
