package app.phone_usb_backup.core

import app.phone_usb_backup.core.fs.SourceFile

enum class ChangeKind { NEW, CHANGED }

data class PlanItem(val file: SourceFile, val kind: ChangeKind, val previous: IndexEntry?)

/** What a run will do: the files to copy, and what is already safely on the drive. */
data class BackupPlan(
    val items: List<PlanItem>,
    val alreadyOnDrive: Int,
    val alreadyOnDriveBytes: Long,
    /** Files that cannot be copied to this drive (over 4 GB on FAT32). */
    val tooLarge: List<SourceFile>,
) {
    val filesToCopy: Int get() = items.size
    val bytesToCopy: Long get() = items.sumOf { it.file.size }
}

object BackupPlanner {
    /** FAT32 cannot hold a file of 4 GiB or more. */
    const val FAT32_MAX_FILE: Long = 4L * 1024 * 1024 * 1024 - 1

    /**
     * New = never copied; changed = copied before with another size or date, or its copy was found damaged;
     * unchanged = same size and date.
     * [maxFileSize] (FAT32) moves bigger files to [BackupPlan.tooLarge].
     */
    fun plan(files: List<SourceFile>, index: Map<String, IndexEntry>, maxFileSize: Long? = null): BackupPlan {
        val items = ArrayList<PlanItem>()
        val tooLarge = ArrayList<SourceFile>()
        var already = 0
        var alreadyBytes = 0L
        for (f in files.sortedBy { it.path }) {
            val prev = index[f.path]
            when {
                // A copy found damaged by a check is copied again (as a dated copy; the damaged one stays).
                prev != null && prev.size == f.size && prev.modified == f.modified && prev.checksum != Checksums.DAMAGED -> {
                    already++
                    alreadyBytes += f.size
                }
                maxFileSize != null && f.size > maxFileSize -> tooLarge += f
                else -> items += PlanItem(f, if (prev == null) ChangeKind.NEW else ChangeKind.CHANGED, prev)
            }
        }
        return BackupPlan(items, already, alreadyBytes, tooLarge)
    }
}
