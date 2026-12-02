package app.phone_usb_backup.ui.freeup

import android.content.Context
import android.media.MediaScannerConnection
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.DriveIndex
import app.phone_usb_backup.core.FreeUp
import app.phone_usb_backup.core.FreeUpGroup
import app.phone_usb_backup.core.FreeUpResult
import app.phone_usb_backup.core.FreeUpper
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.settings.HelperSession
import app.phone_usb_backup.storage.PhoneFiles
import app.phone_usb_backup.ui.driveName
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface FreeUpUi {
    data object Loading : FreeUpUi
    data object Busy : FreeUpUi
    data class NoDrive(val check: DriveCheck) : FreeUpUi

    /** The folders that can be freed; [selected] holds the chosen folders. [drive] names the drive the copies are on. */
    data class Ready(val groups: List<FreeUpGroup>, val selected: Set<String>, val drive: String?) : FreeUpUi {
        private val chosen get() = groups.filter { it.folder in selected }
        val files: Int get() = chosen.sumOf { it.files.size }
        val bytes: Long get() = chosen.sumOf { it.bytes }
    }

    data class Working(val done: Int, val total: Int) : FreeUpUi
    data class Done(val result: FreeUpResult) : FreeUpUi
}

/** "Free up space" (helper only): delete phone files whose copy on the drive is checked again first. */
@HiltViewModel
class FreeUpViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val controller: BackupController,
    private val phone: PhoneFiles,
    private val encryption: app.phone_usb_backup.crypto.Encryption,
    private val helper: HelperSession,
) : ViewModel() {
    val unlocked get() = helper.unlocked

    fun remainingMs() = helper.remainingMs()

    private val _ui = MutableStateFlow<FreeUpUi>(FreeUpUi.Loading)
    val ui: StateFlow<FreeUpUi> = _ui

    init {
        load()
    }

    fun load() = viewModelScope.launch {
        _ui.value = FreeUpUi.Loading
        if (controller.isBusy) return@launch run { _ui.value = FreeUpUi.Busy }
        val s = settings.current()
        val status = controller.driveStatus(s)
        if (status.check != DriveCheck.OK) return@launch run { _ui.value = FreeUpUi.NoDrive(status.check) }
        _ui.value = withContext(Dispatchers.IO) {
            runCatching {
                val drive = controller.drive(s)!!
                val index = DriveIndex.parse(drive.readText(controller.layout(s).indexPath))
                val groups = FreeUp.candidates(controller.phoneFiles(s), index)
                val name = if (s.rotating) controller.activeDrive(s)?.let { driveName(context, it) } else null
                FreeUpUi.Ready(groups, emptySet(), name)
            }.getOrElse { FreeUpUi.NoDrive(DriveCheck.MISSING) }
        }
    }

    fun toggle(folder: String) = _ui.update { u ->
        if (u !is FreeUpUi.Ready) u else u.copy(selected = if (folder in u.selected) u.selected - folder else u.selected + folder)
    }

    /**
     * Checks each chosen file against the drive again and deletes it from the phone; nothing on the drive changes.
     * Deleting is the helper's: when helper mode ended while the screen was open, nothing is deleted and [onLocked] runs.
     */
    fun freeUp(onLocked: () -> Unit) {
        val ready = _ui.value as? FreeUpUi.Ready ?: return
        val files = ready.groups.filter { it.folder in ready.selected }.flatMap { it.files }
        if (files.isEmpty() || controller.isBusy) return
        viewModelScope.launch {
            if (!helper.canChangeRisky()) return@launch onLocked()
            _ui.value = FreeUpUi.Working(0, files.size)
            val s = settings.current()
            val result = withContext(Dispatchers.IO) {
                val drive = controller.drive(s) ?: return@withContext FreeUpResult(0, 0, emptyList(), driveLost = true)
                val deleted = ArrayList<String>()
                FreeUpper(drive, phone, encryption.reader(drive)::open).free(files, onDeleted = { deleted += it }) { done, total -> _ui.value = FreeUpUi.Working(done, total) }
                    .also {
                        // Tell the gallery the photos are gone.
                        if (deleted.isNotEmpty()) MediaScannerConnection.scanFile(context, deleted.map { phone.file(it).absolutePath }.toTypedArray(), null, null)
                    }
            }
            _ui.value = FreeUpUi.Done(result)
        }
    }
}
