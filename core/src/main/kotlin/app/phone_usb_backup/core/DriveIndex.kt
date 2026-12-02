package app.phone_usb_backup.core

/** One line of the drive index: where a phone file was copied, and the size and date it had then. */
data class IndexEntry(
    val phonePath: String,
    val backupPath: String,
    val size: Long,
    val modified: Long,
    /** `sha256:<hex>` of the file's bytes, [Checksums.DAMAGED] when a check found the copy broken, or null (older copies). */
    val checksum: String? = null,
)

/**
 * The index file on the drive: a header line, then one tab-separated line per copied file. It is only ever
 * appended to, so a run interrupted at any point leaves a valid index; the last line for a phone path wins.
 */
object DriveIndex {
    const val HEADER = "# phone-usb-backup index v1"

    fun encode(e: IndexEntry): String =
        listOf(escFirst(e.phonePath), esc(e.backupPath), e.size.toString(), e.modified.toString(), esc(e.checksum ?: ""))
            .joinToString("\t") + "\n"

    /** Parses the index: the latest entry per phone path. Unreadable lines are skipped rather than failing the backup. */
    fun parse(text: String?): MutableMap<String, IndexEntry> {
        val map = LinkedHashMap<String, IndexEntry>()
        lines(text) { map[it.phonePath] = it }
        return map
    }

    /**
     * Every file the index points at, old versions of changed files included: the latest entry per backup path,
     * in index order. Used to check the whole backup.
     */
    fun parseAll(text: String?): List<IndexEntry> {
        val map = LinkedHashMap<String, IndexEntry>()
        lines(text) { map[it.backupPath] = it }
        return map.values.toList()
    }

    private inline fun lines(text: String?, onEntry: (IndexEntry) -> Unit) {
        text ?: return
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size < 4) continue
            val size = parts[2].toLongOrNull() ?: continue
            val modified = parts[3].toLongOrNull() ?: continue
            onEntry(IndexEntry(unesc(parts[0]), unesc(parts[1]), size, modified, parts.getOrNull(4)?.let(::unesc)?.ifEmpty { null }))
        }
    }

    /** The first column also escapes a leading `#`, so the line is not read as a comment (`unesc` turns `\#` back). */
    private fun escFirst(s: String) = esc(s).let { if (it.startsWith("#")) "\\$it" else it }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                sb.append(
                    when (s[i + 1]) {
                        't' -> '\t'
                        'n' -> '\n'
                        'r' -> '\r'
                        else -> s[i + 1]
                    },
                )
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
