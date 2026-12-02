package app.phone_usb_backup.ui.folders

import app.phone_usb_backup.core.settings.FolderCategory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldersUiTest {
    private val loaded = FoldersUi(
        rows = listOf(FolderRow(listOf("DCIM"), FolderCategory.CAMERA, true), FolderRow(listOf("Music"), FolderCategory.MUSIC, false)),
        excludes = listOf("*.tmp"),
        loaded = true,
        savedFolders = setOf("DCIM"),
        savedExcludes = listOf("*.tmp"),
    )

    @Test
    fun changedOnlyWhenFoldersOrRulesDiffer() {
        assertFalse(loaded.changed)
        assertFalse(loaded.copy(rows = loaded.rows.map { it.copy(bytes = 10) }).changed) // sizes arriving is no change
        assertTrue(loaded.copy(rows = loaded.rows.map { it.copy(checked = true) }).changed)
        assertTrue(loaded.copy(excludes = emptyList()).changed)
        assertFalse(FoldersUi().changed) // not loaded yet
    }
}
