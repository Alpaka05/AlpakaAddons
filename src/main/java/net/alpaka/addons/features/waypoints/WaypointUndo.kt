package net.alpaka.addons.features.waypoints

/**
 * What the [Undo] behind "Added a waypoint ..." takes back: the waypoints added last, each under a
 * token of its own that the chat line's button carries.
 *
 * The token is random, so a click event a server puts into chat cannot name one. Only the last few
 * additions are kept; an older line's button says that its waypoint cannot be taken back any more.
 */
object WaypointUndo {
    /** One addition: the waypoint, the group it went into, and whether that group was made for it. */
    private class Added(val group: WaypointGroup, val waypoint: Waypoint, val madeGroup: Boolean)

    /** What a click on [Undo] came to. */
    enum class Result { REMOVED, ALREADY_GONE, UNKNOWN }

    private const val KEPT = 32
    private val added = LinkedHashMap<String, Added>()

    /** Remembers an addition and returns the token its button carries. */
    @JvmStatic
    fun remember(group: WaypointGroup, waypoint: Waypoint, madeGroup: Boolean): String {
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        added[token] = Added(group, waypoint, madeGroup)
        while (added.size > KEPT) added.remove(added.keys.first())
        return token
    }

    /**
     * Takes the addition under [token] back: the waypoint itself, wherever in its group it is by
     * now, and the group too if it was made for this waypoint and holds nothing else.
     */
    @JvmStatic
    fun undo(token: String): Result {
        // Kept after use, so a second click on the same button is told its waypoint is gone.
        val entry = added[token] ?: return Result.UNKNOWN
        // By identity: another waypoint on the same block is not the one that was added.
        val index = entry.group.waypoints.indexOfFirst { it === entry.waypoint }
        if (index < 0 || entry.group !in WaypointStore.groups) return Result.ALREADY_GONE
        entry.group.waypoints.removeAt(index)
        if (entry.madeGroup && entry.group.waypoints.isEmpty()) WaypointStore.groups.remove(entry.group)
        WaypointStore.changed()
        return Result.REMOVED
    }

    /** Forgets everything; the tests start from nothing. */
    @JvmStatic
    fun clear() = added.clear()
}
