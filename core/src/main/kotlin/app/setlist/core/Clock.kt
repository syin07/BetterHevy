package app.setlist.core

/** Source of the current time, so tests can control it. */
fun interface Clock {
    /** Milliseconds since the Unix epoch. */
    fun nowMillis(): Long

    companion object {
        val SYSTEM = Clock { System.currentTimeMillis() }
    }
}
