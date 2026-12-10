package app.phone_usb_backup.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.backup.BackupController
import app.phone_usb_backup.backup.RegisterResult
import app.phone_usb_backup.core.settings.PinHasher
import app.phone_usb_backup.core.settings.UnlockResult
import app.phone_usb_backup.core.settings.Settings
import app.phone_usb_backup.core.settings.ThemeMode
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.settings.HelperSession
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import javax.inject.Inject

enum class SettingsMessage { RESTORED, NOTHING_TO_RESTORE, DRIVE_SAVED, DRIVE_FAILED, DRIVE_SAME, DRIVE_REMOVED, PIN_SET, PIN_REMOVED, LOCKED, ENCRYPTION_ON, ENCRYPTION_OFF, PASSWORD_CHANGED }

/** The toast text for a [SettingsMessage]; shared by the settings and drives screens. */
fun SettingsMessage.messageRes(): Int = when (this) {
    SettingsMessage.RESTORED -> app.phone_usb_backup.R.string.msg_restored
    SettingsMessage.NOTHING_TO_RESTORE -> app.phone_usb_backup.R.string.msg_nothing_to_restore
    SettingsMessage.DRIVE_SAVED -> app.phone_usb_backup.R.string.msg_drive_saved
    SettingsMessage.DRIVE_FAILED -> app.phone_usb_backup.R.string.msg_drive_failed
    SettingsMessage.DRIVE_SAME -> app.phone_usb_backup.R.string.msg_drive_same
    SettingsMessage.DRIVE_REMOVED -> app.phone_usb_backup.R.string.msg_drive_removed
    SettingsMessage.PIN_SET -> app.phone_usb_backup.R.string.msg_pin_set
    SettingsMessage.PIN_REMOVED -> app.phone_usb_backup.R.string.msg_pin_removed
    SettingsMessage.LOCKED -> app.phone_usb_backup.R.string.msg_locked
    SettingsMessage.ENCRYPTION_ON -> app.phone_usb_backup.R.string.msg_encryption_on
    SettingsMessage.ENCRYPTION_OFF -> app.phone_usb_backup.R.string.msg_encryption_off
    SettingsMessage.PASSWORD_CHANGED -> app.phone_usb_backup.R.string.msg_password_changed
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val helper: HelperSession,
    private val hasher: PinHasher,
    private val controller: BackupController,
    private val personal: app.phone_usb_backup.storage.PersonalData,
    private val encryption: app.phone_usb_backup.crypto.Encryption,
) : ViewModel() {
    val settings: StateFlow<Settings?> = repo.settings
    val unlocked: StateFlow<Boolean> = helper.unlocked
    private val _messages = MutableSharedFlow<SettingsMessage>(extraBufferCapacity = 4)
    val messages: SharedFlow<SettingsMessage> = _messages

    fun remainingMs() = helper.remainingMs()

    private fun safe(change: (Settings) -> Settings) = viewModelScope.launch { repo.update(false, change) }

    private fun risky(change: (Settings) -> Settings) = viewModelScope.launch {
        if (!repo.update(helper.canChangeRisky(), change)) _messages.emit(SettingsMessage.LOCKED)
    }

    fun setLargeText(on: Boolean) = safe { it.copy(largeText = on) }
    fun setSound(on: Boolean) = safe { it.copy(soundWhenDone = on) }
    fun setSortPhotos(on: Boolean) = safe { it.copy(sortPhotosByDate = on) }
    fun setSpeak(on: Boolean) = safe { it.copy(speakWhenDone = on) }
    fun setHighContrast(on: Boolean) = safe { it.copy(highContrast = on) }
    fun setTheme(mode: ThemeMode) = safe { it.copy(theme = mode) }
    fun setReminderDay(day: DayOfWeek) = safe { it.copy(reminderDay = day) }

    /** Turning checking off needs the helper (see SettingsGuard); turning it on does not. */
    fun setVerify(on: Boolean) = risky { it.copy(verifyCopies = on) }

    /** The permission saving [kind] needs, and whether the app has it. */
    fun permission(kind: app.phone_usb_backup.core.ExportKind): String = personal.permission(kind)

    fun allowed(kind: app.phone_usb_backup.core.ExportKind): Boolean = personal.allowed(kind)

    /** Turning saving on needs the permission (asked by the screen first); turning it off needs the helper. */
    fun setExport(kind: app.phone_usb_backup.core.ExportKind, on: Boolean) = risky {
        if (kind == app.phone_usb_backup.core.ExportKind.CONTACTS) it.copy(saveContacts = on) else it.copy(saveCalendar = on)
    }

    /** weeks = 0 turns the reminder off. Turning it off or making it rarer needs the helper. */
    fun setReminder(weeks: Int) = risky { if (weeks == 0) it.copy(reminderEnabled = false) else it.copy(reminderEnabled = true, reminderWeeks = weeks) }

    suspend fun unlock(pin: String): UnlockResult = helper.unlock(pin)

    fun lock() = helper.lockNow()

    fun setPin(pin: String) = viewModelScope.launch {
        val hash = withContext(Dispatchers.Default) { hasher.hash(pin) } // slow on purpose: not on the main thread
        if (repo.update(helper.canChangeRisky()) { it.copy(pinHash = hash) }) {
            helper.startSession()
            _messages.emit(SettingsMessage.PIN_SET)
        } else {
            _messages.emit(SettingsMessage.LOCKED)
        }
    }

    fun removePin() = viewModelScope.launch {
        if (repo.update(helper.canChangeRisky()) { it.copy(pinHash = null) }) {
            helper.lockNow()
            _messages.emit(SettingsMessage.PIN_REMOVED)
        }
    }

    fun restoreLastWorking() = viewModelScope.launch {
        if (!helper.canChangeRisky()) return@launch _messages.emit(SettingsMessage.LOCKED).let { }
        _messages.emit(if (repo.restoreLastWorking()) SettingsMessage.RESTORED else SettingsMessage.NOTHING_TO_RESTORE)
    }

    /** Registers the picked folder as drive A ([slot] 1) or, for drive rotation, drive B (slot 2). */
    fun registerDrive(uri: Uri, slot: Int = 1) = viewModelScope.launch {
        val result = runCatching { controller.registerDrive(uri, helper.canChangeRisky(), slot) }.getOrNull()
        _messages.emit(
            when (result) {
                RegisterResult.SAVED -> SettingsMessage.DRIVE_SAVED
                RegisterResult.SAME_DRIVE -> SettingsMessage.DRIVE_SAME
                else -> SettingsMessage.DRIVE_FAILED
            },
        )
    }

    /** Stops using drive B (needs the helper); its backups stay on it. */
    fun forgetSecondDrive() = viewModelScope.launch {
        _messages.emit(if (controller.forgetSecondDrive(helper.canChangeRisky())) SettingsMessage.DRIVE_REMOVED else SettingsMessage.LOCKED)
    }

    /** Swapping less often needs the helper (see SettingsGuard). */
    fun setSwapWeeks(weeks: Int) = risky { it.copy(swapWeeks = weeks) }

    /** A new key made from the password, waiting for the helper to keep the recovery key (survives turning the phone). */
    private val _pending = kotlinx.coroutines.flow.MutableStateFlow<app.phone_usb_backup.crypto.Encryption.Pending?>(null)
    val pending: StateFlow<app.phone_usb_backup.crypto.Encryption.Pending?> = _pending
    private val _preparing = kotlinx.coroutines.flow.MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing

    fun prepareEncryption(password: String) = viewModelScope.launch {
        _preparing.value = true
        _pending.value = encryption.prepare(password)
        _preparing.value = false
    }

    fun cancelEncryption() {
        _pending.value = null
    }

    /** The helper kept the recovery key: encryption is on from the next backup. */
    fun confirmEncryption() = viewModelScope.launch {
        val p = _pending.value ?: return@launch
        _pending.value = null
        _messages.emit(if (encryption.enable(p, helper.canChangeRisky())) SettingsMessage.ENCRYPTION_ON else SettingsMessage.LOCKED)
    }

    fun canResumeEncryption(s: Settings) = encryption.canResume(s)

    fun resumeEncryption() = viewModelScope.launch {
        _messages.emit(if (encryption.resume(helper.canChangeRisky())) SettingsMessage.ENCRYPTION_ON else SettingsMessage.LOCKED)
    }

    fun disableEncryption() = viewModelScope.launch {
        _messages.emit(if (encryption.disable(helper.canChangeRisky())) SettingsMessage.ENCRYPTION_OFF else SettingsMessage.LOCKED)
    }

    fun changePassword(password: String) = viewModelScope.launch {
        _preparing.value = true
        val ok = encryption.changePassword(password, helper.canChangeRisky())
        _preparing.value = false
        _messages.emit(if (ok) SettingsMessage.PASSWORD_CHANGED else SettingsMessage.LOCKED)
    }

    fun recoveryKey(): String? = encryption.recoveryKey()

    /** For a forgotten PIN: back to first-run setup. The backup history and the drive's backups stay. */
    fun resetApp() = viewModelScope.launch {
        helper.lockNow()
        repo.reset()
    }
}
