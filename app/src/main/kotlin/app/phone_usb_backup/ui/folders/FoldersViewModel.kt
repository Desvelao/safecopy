package app.phone_usb_backup.ui.folders

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.phone_usb_backup.core.ExcludeRules
import app.phone_usb_backup.core.settings.FolderCategory
import app.phone_usb_backup.data.SettingsRepository
import app.phone_usb_backup.settings.HelperSession
import app.phone_usb_backup.ui.settings.SettingsMessage
import app.phone_usb_backup.storage.AllFilesSource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** One line of the folder list: a friendly category (one or more real folders) or a folder the helper added. */
data class FolderRow(val folders: List<String>, val category: FolderCategory?, val checked: Boolean, val bytes: Long? = null)

data class FoldersUi(
    val rows: List<FolderRow> = emptyList(),
    val excludes: List<String> = emptyList(),
    val loaded: Boolean = false,
    /** Photos go to year/month folders on the drive; shown next to each folder. */
    val sortPhotos: Boolean = true,
    /** The folders and rules as loaded, to tell whether anything changed. */
    private val savedFolders: Set<String> = emptySet(),
    private val savedExcludes: List<String> = emptyList(),
) {
    val selected: List<String> get() = rows.filter { it.checked }.flatMap { it.folders }

    /** True when the helper changed something that is not saved yet. */
    val changed: Boolean get() = loaded && (selected.toSet() != savedFolders || excludes != savedExcludes)
}

@HiltViewModel
class FoldersViewModel @Inject constructor(
    private val repo: SettingsRepository,
    private val source: AllFilesSource,
    private val helper: HelperSession,
) : ViewModel() {
    private val _ui = MutableStateFlow(FoldersUi())
    val ui: StateFlow<FoldersUi> = _ui

    init {
        viewModelScope.launch {
            val s = repo.current()
            val chosen = withContext(Dispatchers.IO) { s.folders.ifEmpty { FolderCategory.defaults(source::exists) } }.toSet()
            val rows = withContext(Dispatchers.IO) {
                val cats = FolderCategory.entries.mapNotNull { cat ->
                    val present = cat.candidates.filter(source::exists)
                    if (present.isEmpty()) null else FolderRow(present, cat, present.any { it in chosen })
                }
                val known = cats.flatMap { it.folders }.toSet()
                cats + chosen.filter { it !in known }.sorted().map { FolderRow(listOf(it), null, true) }
            }
            val loadedUi = FoldersUi(rows, s.excludes, loaded = true, sortPhotos = s.sortPhotosByDate)
            _ui.value = loadedUi.copy(savedFolders = loadedUi.selected.toSet(), savedExcludes = s.excludes)
            computeSizes()
        }
    }

    private var sizesJob: Job? = null

    /** Works out the sizes still missing; a newer call (rules changed) stops an older one, so they never race. */
    private fun computeSizes() {
        sizesJob?.cancel()
        sizesJob = viewModelScope.launch(Dispatchers.IO) {
            val rules = ExcludeRules(_ui.value.excludes)
            for (row in _ui.value.rows.filter { it.bytes == null }) {
                val total = row.folders.sumOf { source.sizeOf(it, rules::excludesPath) }
                ensureActive()
                _ui.update { ui -> ui.copy(rows = ui.rows.map { if (it.folders == row.folders) it.copy(bytes = total) else it }) }
            }
        }
    }

    fun toggle(row: FolderRow) = _ui.update { ui -> ui.copy(rows = ui.rows.map { if (it.folders == row.folders) it.copy(checked = !it.checked) else it }) }

    fun addFolder(path: String) {
        if (_ui.value.rows.any { path in it.folders }) return
        _ui.update { it.copy(rows = it.rows + FolderRow(listOf(path), null, true)) }
        computeSizes()
    }

    fun subfolders(path: String): List<String> = source.subfolders(path)

    fun addRule(rule: String) {
        val r = rule.trim()
        if (r.isNotEmpty() && r !in _ui.value.excludes) {
            _ui.update { it.copy(excludes = it.excludes + r) }
            sizesChanged()
        }
    }

    fun removeRule(rule: String) {
        _ui.update { it.copy(excludes = it.excludes - rule) }
        sizesChanged()
    }

    /** A skip rule changed what would be copied: the sizes shown are worked out again. */
    private fun sizesChanged() {
        _ui.update { ui -> ui.copy(rows = ui.rows.map { it.copy(bytes = null) }) }
        computeSizes()
    }

    /** Saves the folders and rules, then locks helper mode. */
    suspend fun saveAndLock(): Boolean {
        val ui = _ui.value
        val ok = repo.update(helper.canChangeRisky()) { it.copy(folders = ui.selected, excludes = ui.excludes) }
        if (ok) helper.lockNow()
        return ok
    }

    /** RESTORED, NOTHING_TO_RESTORE, or LOCKED when helper mode ended meanwhile. */
    suspend fun restoreLastWorking(): SettingsMessage = when {
        !helper.canChangeRisky() -> SettingsMessage.LOCKED
        repo.restoreLastWorking() -> SettingsMessage.RESTORED
        else -> SettingsMessage.NOTHING_TO_RESTORE
    }

    fun remainingMs() = helper.remainingMs()

    val unlocked get() = helper.unlocked
}
