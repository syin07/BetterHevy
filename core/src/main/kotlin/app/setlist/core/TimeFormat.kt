package app.setlist.core

/**
 * Formats a number of seconds as `m:ss`, or `h:mm:ss` from one hour up.
 * Negative input is treated as zero.
 */
fun formatClock(totalSeconds: Long): String {
    val s = if (totalSeconds < 0) 0 else totalSeconds
    val hours = s / 3600
    val minutes = (s % 3600) / 60
    val seconds = s % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** Formats a workout length for lists, for example `45 min` or `1 h 05 min`. */
fun formatDurationShort(totalSeconds: Long): String {
    val s = if (totalSeconds < 0) 0 else totalSeconds
    val totalMinutes = s / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 -> "%d h %02d min".format(hours, minutes)
        totalMinutes > 0 -> "$totalMinutes min"
        else -> "$s s"
    }
}
