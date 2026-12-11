package com.gundil.lifetracking.location

/**
 * Remembers which alerts and chat messages were already notified in this process.
 * Push (FCM) and the on-device fallback can both see the same item; only the first shows it.
 */
class SeenIds(private val capacity: Int = 500) {
    private val ids = LinkedHashSet<String>()

    /** True the first time [id] is seen, false after that. */
    @Synchronized
    fun firstTime(id: String): Boolean {
        if (id.isBlank() || !ids.add(id)) return false
        if (ids.size > capacity) ids.remove(ids.first())
        return true
    }
}
