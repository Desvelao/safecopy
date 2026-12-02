package app.phone_usb_backup.core

/**
 * Exclude patterns, matched against each name in a path (folders and files), case-insensitively.
 * `*` matches any run of characters and `?` one character; a pattern without wildcards matches a whole name.
 */
class ExcludeRules(patterns: List<String>) {
    private val regexes = patterns.map { it.trim() }.filter { it.isNotEmpty() }.map(::toRegex)

    fun excludesName(name: String): Boolean = regexes.any { it.matches(name) }

    fun excludesPath(path: String): Boolean = path.split('/').any { it.isNotEmpty() && excludesName(it) }

    companion object {
        val DEFAULTS = listOf("*.tmp", ".thumbnails", "cache", ".cache", ".trashed-*", ".nomedia", "*.part")

        private fun toRegex(glob: String): Regex {
            val sb = StringBuilder()
            for (c in glob) {
                when (c) {
                    '*' -> sb.append(".*")
                    '?' -> sb.append('.')
                    else -> sb.append(Regex.escape(c.toString()))
                }
            }
            return Regex(sb.toString(), RegexOption.IGNORE_CASE)
        }
    }
}
