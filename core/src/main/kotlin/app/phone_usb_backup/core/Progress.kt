package app.phone_usb_backup.core

/** Everything the run screen shows. */
data class Progress(
    val filesTotal: Int,
    val bytesTotal: Long,
    val filesDone: Int,
    val bytesDone: Long,
    val alreadyOnDrive: Int,
    val currentName: String?,
    /** Null until there is enough data for a fair estimate. */
    val secondsLeft: Long?,
) {
    val fraction: Float
        get() = when {
            bytesTotal > 0 -> (bytesDone.toDouble() / bytesTotal).toFloat().coerceIn(0f, 1f)
            filesTotal > 0 -> filesDone.toFloat() / filesTotal
            else -> 1f
        }
}

/** Time left from the copy speed so far, plus a small cost per file. */
class TimeEstimator(private val clock: Clock) {
    private var start = 0L

    fun start() {
        start = clock.now()
    }

    fun secondsLeft(bytesDone: Long, bytesTotal: Long, filesDone: Int, filesTotal: Int): Long? {
        val elapsed = clock.now() - start
        if (elapsed < 2_000 || (bytesDone == 0L && filesDone == 0)) return null
        val bytesLeft = (bytesTotal - bytesDone).coerceAtLeast(0)
        val filesLeft = (filesTotal - filesDone).coerceAtLeast(0)
        val share = if (bytesTotal > 0) bytesDone.toDouble() / bytesTotal else filesDone.toDouble() / filesTotal.coerceAtLeast(1)
        if (share <= 0.0) return null
        val total = elapsed / share
        val byShare = (total - elapsed) / 1000
        val rate = if (bytesDone > 0) bytesDone.toDouble() / elapsed else 0.0
        val byRate = if (rate > 0) bytesLeft / rate / 1000 + filesLeft * 0.01 else byShare
        return ((byShare + byRate) / 2).toLong().coerceAtLeast(1)
    }

    companion object {
        /** Rough guess before a run: 20 MB/s plus 20 ms per file (USB 2 sticks are often slower). */
        fun estimateSeconds(bytes: Long, files: Int): Long = (bytes / 20_000_000.0 + files * 0.02).toLong().coerceAtLeast(1)
    }
}
