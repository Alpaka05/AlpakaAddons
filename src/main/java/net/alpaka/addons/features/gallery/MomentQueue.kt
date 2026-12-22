package net.alpaka.addons.features.gallery

/** The moments waiting for their picture, oldest first, at most [max]: a flood of lines takes no more. */
class MomentQueue(private val max: Int) {
    class Waiting(val key: String, val moment: Moment, val atNanos: Long)

    private val waiting = ArrayDeque<Waiting>()

    /** Adds a moment that came at [nowNanos]; false when too many are waiting already. */
    fun add(key: String, moment: Moment, nowNanos: Long): Boolean {
        if (waiting.size >= max) return false
        waiting.addLast(Waiting(key, moment, nowNanos))
        return true
    }

    /**
     * Puts what [change] makes of the waiting moment [key] in its place, for a line that says more
     * about it. It keeps its turn and its time. False when no such moment is waiting.
     */
    fun amend(key: String, change: (Moment) -> Moment): Boolean {
        val at = waiting.indexOfFirst { it.key == key }
        if (at < 0) return false
        val old = waiting[at]
        waiting[at] = Waiting(key, change(old.moment), old.atNanos)
        return true
    }

    fun first(): Waiting? = waiting.firstOrNull()
    fun removeFirst(): Waiting = waiting.removeFirst()
    fun isEmpty(): Boolean = waiting.isEmpty()
    fun clear() = waiting.clear()
}
