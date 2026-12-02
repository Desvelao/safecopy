package app.phone_usb_backup.ui.browse

import app.phone_usb_backup.ui.formatCount
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import app.phone_usb_backup.core.Problem
import app.phone_usb_backup.ui.ProblemNotice
import app.phone_usb_backup.ui.settings.UnlockKeyDialog
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.phone_usb_backup.R
import app.phone_usb_backup.core.BrowseFile
import app.phone_usb_backup.core.BrowseFolder
import app.phone_usb_backup.core.DriveBrowser
import app.phone_usb_backup.core.DriveCheck
import app.phone_usb_backup.core.RestoreResult
import app.phone_usb_backup.ui.BackLink
import app.phone_usb_backup.ui.CalmCard
import app.phone_usb_backup.ui.CalmScreen
import app.phone_usb_backup.ui.CardDivider
import app.phone_usb_backup.ui.Notice
import app.phone_usb_backup.ui.NoticeKind
import app.phone_usb_backup.ui.OutlinePill
import app.phone_usb_backup.ui.PrimaryPill
import app.phone_usb_backup.ui.ScreenTitle
import app.phone_usb_backup.ui.currentLocale
import app.phone_usb_backup.ui.friendlyDate
import app.phone_usb_backup.ui.size
import app.phone_usb_backup.ui.theme.CalmIcons
import app.phone_usb_backup.ui.theme.LocalCalm
import java.time.Month
import java.time.format.TextStyle

@Composable
fun BrowseScreen(onBack: () -> Unit, viewModel: BrowseViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val restore by viewModel.restore.collectAsStateWithLifecycle()
    val handoff by viewModel.handoff.collectAsStateWithLifecycle()
    fun back() {
        if (!viewModel.back()) onBack()
    }
    BackHandler { back() }
    // One scroll position per folder, kept while a file is open and when going back up from a sub-folder.
    val folder = (state as? BrowseState.Ready)?.folder
    val listState = remember(folder) { viewModel.scrollOf(folder).let { (i, o) -> LazyListState(i, o) } }
    DisposableEffect(folder) {
        onDispose { viewModel.saveScroll(folder, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    }

    val file = selected
    when {
        file != null -> FileView(file, restore, handoff, viewModel, ::back)
        else -> when (val s = state) {
            BrowseState.Loading -> CalmScreen {
                BackLink(onBack)
                ScreenTitle(stringResource(R.string.browse_title))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = LocalCalm.current.primary)
                    Text(stringResource(R.string.browse_loading), style = MaterialTheme.typography.bodyLarge)
                }
            }
            BrowseState.KeyNeeded -> CalmScreen {
                BackLink(onBack)
                ScreenTitle(stringResource(R.string.browse_title))
                var asking by rememberSaveable { mutableStateOf(false) }
                ProblemNotice(Problem.KEY_NEEDED, { asking = true })
                if (asking) UnlockKeyDialog(viewModel::unlockKey, { asking = false }, { asking = false })
            }
            is BrowseState.NoDrive -> CalmScreen {
                BackLink(onBack)
                ScreenTitle(stringResource(R.string.browse_title))
                Notice(
                    NoticeKind.WARN,
                    stringResource(if (s.check == DriveCheck.NOT_YOURS) R.string.browse_not_yours else R.string.browse_no_drive),
                    icon = CalmIcons.Usb,
                    action = stringResource(R.string.browse_try_again) to viewModel::load,
                )
            }
            is BrowseState.Ready -> FolderView(s, listState, viewModel, ::back)
        }
    }
}

@Composable
private fun FolderView(s: BrowseState.Ready, listState: LazyListState, viewModel: BrowseViewModel, onBack: () -> Unit) {
    val c = LocalCalm.current
    val pictures = s.listing.files.filter { DriveBrowser.isImage(it.name) || DriveBrowser.isVideo(it.name) }
    val others = s.listing.files - pictures.toSet()
    val count = if (s.folder.isEmpty()) s.total else s.listing.folders.sumOf { it.files } + s.listing.files.size
    val countText = pluralStringResource(R.plurals.browse_files, count, java.text.NumberFormat.getIntegerInstance(currentLocale()).format(count))
    LazyColumn(
        Modifier.fillMaxSize().safeDrawingPadding(),
        state = listState,
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { BackLink(onBack) }
        item { ScreenTitle(folderTitle(s.folder), countText) }
        if (s.listing.folders.isEmpty() && s.listing.files.isEmpty()) {
            item { Text(stringResource(R.string.browse_empty), style = MaterialTheme.typography.bodyLarge, color = c.textSecondary) }
        }
        if (s.listing.folders.isNotEmpty()) {
            item {
                CalmCard {
                    s.listing.folders.forEachIndexed { i, f ->
                        if (i > 0) CardDivider()
                        FolderRow(f) { viewModel.open(f.path) }
                    }
                }
            }
        }
        items(pictures.chunked(3), key = { row -> row.first().entry.backupPath }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { Thumb(it, viewModel, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (others.isNotEmpty()) {
            item {
                CalmCard {
                    others.forEachIndexed { i, f ->
                        if (i > 0) CardDivider()
                        FileRow(f) { viewModel.select(f) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(f: BrowseFolder, onClick: () -> Unit) {
    val c = LocalCalm.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(CalmIcons.Folder, null, tint = c.primary, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text(folderTitle(f.path), style = MaterialTheme.typography.titleMedium)
            Text(pluralStringResource(R.plurals.browse_files, f.files, formatCount(f.files)), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        Icon(CalmIcons.Chevron, null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun FileRow(f: BrowseFile, onClick: () -> Unit) {
    val c = LocalCalm.current
    val damaged = stringResource(R.string.browse_damaged_state)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { if (f.damaged) stateDescription = damaged }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(if (f.damaged) CalmIcons.Alert else CalmIcons.File, null, tint = if (f.damaged) c.warning else c.textSecondary, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${friendlyDate(f.entry.modified)} · ${size(f.entry.size)}", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
    }
}

@Composable
private fun Thumb(f: BrowseFile, viewModel: BrowseViewModel, modifier: Modifier) {
    val c = LocalCalm.current
    val video = DriveBrowser.isVideo(f.name)
    val picture by produceState<Bitmap?>(null, f.entry.backupPath) { if (!video) value = viewModel.picture(f, 256) }
    val damaged = stringResource(R.string.browse_damaged_state)
    Box(
        modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(c.muted)
            .clickable(role = Role.Button) { viewModel.select(f) }
            .semantics {
                contentDescription = f.name
                if (f.damaged) stateDescription = damaged
            },
        contentAlignment = Alignment.Center,
    ) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (video || picture == null) Icon(if (video) CalmIcons.Play else CalmIcons.File, null, tint = c.textSecondary, modifier = Modifier.size(32.dp))
        if (f.damaged) Icon(CalmIcons.Alert, null, tint = c.warning, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp))
    }
}

@Composable
private fun FileView(f: BrowseFile, restore: RestoreUi, handoff: HandoffUi, viewModel: BrowseViewModel, onBack: () -> Unit) {
    val c = LocalCalm.current
    val image = DriveBrowser.isImage(f.name)
    val widthPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.coerceAtLeast(256)
    val picture by produceState<Bitmap?>(null, f.entry.backupPath) { if (image) value = viewModel.picture(f, widthPx) }
    // The result sits next to the button, always in view: below a big picture it would be off screen.
    // Contacts and calendar files go back through the phone's own app, which shows what it will add and asks.
    val type = importType(f.name)
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    CalmScreen(bottom = {
        HandoffNotice(handoff)
        RestoreNotice(restore)
        if (!f.damaged && type != null) {
            PrimaryPill(
                stringResource(if (f.name.endsWith(".ics", ignoreCase = true)) R.string.handoff_calendar else R.string.handoff_contacts),
                {
                    scope.launch {
                        val uri = viewModel.prepareHandoff(f) ?: return@launch
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(uri, type)
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        try {
                            context.startActivity(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            viewModel.noApp()
                        }
                    }
                },
                height = 64.dp, enabled = handoff != HandoffUi.Working,
            )
        }
        if (!f.damaged && restore !is RestoreUi.Done) {
            val label = stringResource(if (restore == RestoreUi.Working) R.string.restore_working else R.string.restore_button)
            if (type == null) {
                PrimaryPill(label, { viewModel.restore(f) }, height = 64.dp, enabled = restore != RestoreUi.Working)
            } else {
                OutlinePill(label, { if (restore != RestoreUi.Working) viewModel.restore(f) })
            }
        }
    }) {
        BackLink(onBack)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(RoundedCornerShape(20.dp)).background(c.muted),
            contentAlignment = Alignment.Center,
        ) {
            val p = picture
            if (p != null) {
                Image(p.asImageBitmap(), null, Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit)
            } else {
                Icon(if (DriveBrowser.isVideo(f.name)) CalmIcons.Play else CalmIcons.File, null, tint = c.textSecondary, modifier = Modifier.size(56.dp))
            }
        }
        Text(f.name, style = MaterialTheme.typography.headlineSmall)
        CalmCard(padding = 18.dp) {
            Detail(stringResource(R.string.browse_date), friendlyDate(f.entry.modified))
            CardDivider()
            Detail(stringResource(R.string.browse_size), size(f.entry.size))
            CardDivider()
            val fromLabel = if (app.phone_usb_backup.core.Exports.isExport(f.entry.phonePath)) R.string.browse_saved_from else R.string.browse_from
            Detail(stringResource(fromLabel), phoneFolder(f.entry.phonePath))
        }
        if (f.damaged) Notice(NoticeKind.WARN, stringResource(R.string.browse_damaged))
        else if (f.olderVersion) Notice(NoticeKind.INFO, stringResource(R.string.browse_older))
    }
}

@Composable
private fun HandoffNotice(handoff: HandoffUi) {
    when (handoff) {
        HandoffUi.Damaged -> Notice(NoticeKind.WARN, stringResource(R.string.restore_damaged))
        HandoffUi.Failed -> Notice(NoticeKind.BAD, stringResource(R.string.handoff_failed))
        HandoffUi.NoApp -> Notice(NoticeKind.WARN, stringResource(R.string.handoff_no_app))
        else -> Unit
    }
}

@Composable
private fun RestoreNotice(restore: RestoreUi) {
    when (restore) {
        is RestoreUi.Done -> when (val r = restore.result) {
            is RestoreResult.Restored -> Notice(
                NoticeKind.GOOD,
                stringResource(R.string.restore_done, phoneFolder(r.phonePath)) +
                    if (r.renamed) " " + stringResource(R.string.restore_renamed, r.phonePath.substringAfterLast('/')) else "",
            )
            is RestoreResult.AlreadyOnPhone -> Notice(NoticeKind.GOOD, stringResource(R.string.restore_already, phoneFolder(r.phonePath)))
            RestoreResult.Damaged -> Notice(NoticeKind.WARN, stringResource(R.string.restore_damaged))
            RestoreResult.Missing -> Notice(NoticeKind.WARN, stringResource(R.string.restore_missing))
        }
        RestoreUi.Failed -> Notice(NoticeKind.BAD, stringResource(R.string.restore_failed))
        else -> Unit
    }
}

@Composable
private fun Detail(label: String, value: String) {
    val c = LocalCalm.current
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

/** The folder a phone path is in, as the person knows it (`DCIM/Camera`), or "the main folder". */
@Composable
private fun phoneFolder(phonePath: String): String = when (phonePath) {
    app.phone_usb_backup.core.ExportKind.CONTACTS.phonePath -> stringResource(R.string.browse_folder_contacts)
    app.phone_usb_backup.core.ExportKind.CALENDAR.phonePath -> stringResource(R.string.browse_folder_calendar)
    else -> phonePath.substringBeforeLast('/', "").ifEmpty { stringResource(R.string.restore_top_folder) }
}

/** A drive folder's name in plain words: `Photos` in the app's language, `Photos/2026/12` as "December 2026". */
@Composable
private fun folderTitle(path: String): String {
    if (path.isEmpty()) return stringResource(R.string.browse_title)
    val parts = path.split('/')
    if (parts.size == 3 && parts[0] == "Photos") {
        val month = parts[2].toIntOrNull()?.takeIf { it in 1..12 }
        if (month != null) {
            val locale = currentLocale()
            return Month.of(month).getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) } + " " + parts[1]
        }
    }
    if (parts.size == 1) {
        TOP_FOLDERS[parts[0]]?.let { return stringResource(it) }
    }
    return parts.last()
}

private val TOP_FOLDERS = mapOf(
    "Photos" to R.string.browse_folder_photos,
    "Videos" to R.string.browse_folder_videos,
    "Downloads" to R.string.browse_folder_downloads,
    "Documents" to R.string.browse_folder_documents,
    "Music" to R.string.browse_folder_music,
    "Recordings" to R.string.browse_folder_recordings,
    "Other" to R.string.browse_folder_other,
    "Contacts" to R.string.browse_folder_contacts,
    "Calendar" to R.string.browse_folder_calendar,
)
