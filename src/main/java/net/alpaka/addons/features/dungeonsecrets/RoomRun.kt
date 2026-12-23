package net.alpaka.addons.features.dungeonsecrets

/** What stands at a secret's block, as far as it says something about the secret. */
enum class Seen { UNLOADED, AIR, CHEST, CHEST_OPEN, SKULL, LEVER_OFF, LEVER_ON, OTHER }

/**
 * Tells from the blocks alone whether a secret has been taken: its chest stands open, its skull
 * (wither essence, redstone key) is gone, its lever has been flipped. Only what the world shows is
 * looked at, no click, so a chest opened by a teammate counts just the same and a click on a locked
 * one does not.
 */
class SecretWatch {
    /** What a block was when it was first seen. */
    private val first = HashMap<Int, Seen>()

    /** Whether the secret numbered [id], of [type], is taken now that [seen] is at its block. */
    fun taken(id: Int, type: SecretType, seen: Seen): Boolean {
        if (type !in BLOCKS || seen == Seen.UNLOADED) return false
        if (seen == Seen.CHEST_OPEN) return true
        val before = first[id]
        // Something else may stand there at first: what hides a chest, or a chest without its contents yet.
        if (before == null || before == Seen.OTHER) {
            if (seen != Seen.AIR) first[id] = seen
            // An essence or a key that is not there was taken before we came. For a secret of an
            // unknown kind it may as well be a slip in the data.
            return before == null && seen == Seen.AIR && (type == SecretType.ESSENCE || type == SecretType.KEY)
        }
        return when (before) {
            // Some chests are taken away once they have been opened.
            Seen.SKULL, Seen.CHEST -> seen == Seen.AIR
            Seen.LEVER_OFF -> seen == Seen.LEVER_ON
            Seen.LEVER_ON -> seen == Seen.LEVER_OFF
            else -> false
        }
    }

    /** Whether the block of the secret numbered [id] has been seen in place. */
    fun knows(id: Int) = id in first

    /** The kind of a secret the data only says "click this" about, by the block first seen there. */
    fun kind(id: Int, type: SecretType): SecretType {
        if (type != SecretType.CLICK && type != SecretType.SECRET) return type
        return when (first[id]) {
            Seen.CHEST -> SecretType.CHEST
            Seen.SKULL -> SecretType.ESSENCE
            Seen.LEVER_OFF, Seen.LEVER_ON -> SecretType.LEVER
            else -> type
        }
    }

    companion object {
        /** The kinds that are a block. */
        val BLOCKS = setOf(SecretType.CHEST, SecretType.ESSENCE, SecretType.KEY, SecretType.CLICK, SecretType.SECRET, SecretType.LEVER)
    }
}

/**
 * How far one room is, along its route or, without one, over all of its secrets. Positions are the
 * room's own. Nothing here touches the world, so RoomRunTest can play a room through.
 */
class RoomRun(val route: List<RouteStep>?, val points: List<SecretPoint>) {
    /** What is to be found: the steps' ends of a route, or every mark. An id is its place in here. */
    val targets: List<SecretPoint> = route?.map { it.target } ?: points
    private val watch = SecretWatch()
    private val found = java.util.BitSet()
    /** Told by the world already. Told once only: a step the player went back to must not close again at once. */
    private val told = java.util.BitSet()
    private val foundGroups = HashSet<Int>()

    /** The step to do now; the route's size once it is done. */
    var step = 0
        private set

    /** Secrets seen taken whose count on the action bar is still to come, by the tick they were seen in. */
    private val awaited = ArrayDeque<Long>()
    /** Counts nothing has been seen for yet, with where the player stood. */
    private val unclaimed = ArrayDeque<Counted>()
    private class Counted(val tick: Long, val step: Int, val x: Double, val y: Double, val z: Double)
    private var count: Int? = null
    private var completed = false
    /** When a secret was last seen to be still there: a count that rises then is somebody else's find. */
    private val untouched = HashMap<Int, Long>()
    /** Since when, and until when, nothing has been there at a mark the player stands by. */
    private val absent = HashMap<Int, LongRange>()
    /** An exit the player went back to while standing at it: it has to be left before it can be reached again. */
    private var toLeave = -1

    val done get() = route != null && step >= route.size

    /** Whether anything has been found or skipped yet. */
    val begun get() = !found.isEmpty

    /**
     * The player has come into the room, or back into it. The next count is where it stands now; what
     * it grew by since they left are their teammates' finds and says nothing about the marks here.
     */
    fun entered() {
        count = null
        awaited.clear()
        unclaimed.clear()
        absent.clear()
    }

    fun isFound(id: Int) = found[id]

    /** Whether a secret of this kind is still to be found, so its entities need watching. */
    fun waitsFor(type: SecretType) = targets.indices.any { waits(it, type) }

    /** The secrets of this kind still to be found. */
    fun waiting(type: SecretType): List<Int> = targets.indices.filter { waits(it, type) }

    /** Whether the block at a target can still tell something. */
    fun looksAt(id: Int) = !told[id] && targets[id].type in SecretWatch.BLOCKS

    private fun waits(id: Int, type: SecretType) = !found[id] && (targets[id].type == type || targets[id].type == SecretType.SECRET)

    /** What a target turned out to be; see [SecretWatch.kind]. */
    fun kind(id: Int) = watch.kind(id, targets[id].type)

    /** The marks still to be shown without a route: not found themselves, nor every secret they belong to. */
    fun open(): List<Int> = targets.indices.filter { id ->
        !found[id] && targets[id].groups.let { it.isEmpty() || !foundGroups.containsAll(it) }
    }

    /** The block at a target, looked at every tick. */
    fun see(id: Int, seen: Seen, tick: Long) {
        if (told[id]) return
        val before = watch.knows(id)
        if (!watch.taken(id, targets[id].type, seen)) {
            if (seen == Seen.CHEST || seen == Seen.LEVER_OFF || seen == Seen.LEVER_ON) untouched[id] = tick
            return
        }
        told.set(id)
        if (found[id]) return
        // A lever is no secret of the room's count, and one taken before we came is in it already.
        if (before && kind(id).secret) observed(tick)
        mark(id)
    }

    /** An item was picked up, or a bat died, at this place: the nearest such secret in reach is found. */
    fun gone(type: SecretType, x: Double, y: Double, z: Double, reach: Double, tick: Long) {
        val id = nearest(x, y, z, reach) { it == type || it == SecretType.SECRET } ?: return
        told.set(id)
        observed(tick)
        mark(id)
    }

    /** The secret's item or bat is seen where it belongs. */
    fun there(id: Int, tick: Long) {
        untouched[id] = tick
        absent.remove(id)
    }

    /**
     * The player stands by the mark of an item or a bat, and there is none. It was taken before they
     * came, if the room's count holds more finds than are known here.
     */
    fun missing(id: Int, tick: Long) {
        if (told[id] || found[id]) return
        val since = absent[id]?.takeIf { it.last >= tick - 1 }?.first ?: tick
        absent[id] = since..tick
        val known = targets.indices.count { found[it] && targets[it].type.secret }
        if (tick - since < MISSING_TICKS || (count ?: 0) <= known) return
        told.set(id)
        mark(id)
    }

    /** A secret was seen taken: its count has just come, or is about to. */
    private fun observed(tick: Long) {
        if (unclaimed.isNotEmpty()) unclaimed.removeFirst() else awaited.addLast(tick)
    }

    /**
     * The room's count on the action bar, told every tick. A count that rises without anything seen
     * taken still says that a secret was found; after a moment it is taken for the one the player
     * stood at, and for none otherwise, since a teammate may have found it elsewhere.
     */
    fun counted(now: Int?, total: Int, x: Double, y: Double, z: Double, tick: Long) {
        if (now == null) return
        while (awaited.isNotEmpty() && tick - awaited.first() > AWAIT_TICKS) awaited.removeFirst()
        val before = count
        count = now
        if (total > 0 && now >= total) {
            unclaimed.clear()
            // Once only: a step the player goes back to afterwards stays open.
            if (completed) return
            completed = true
            for (id in targets.indices) if (targets[id].type.secret && !found[id]) mark(id)
            return
        }
        // What was seen taken before the first count came is in it already.
        if (before == null) repeat(minOf(now, awaited.size)) { awaited.removeFirst() }
        else repeat(now - before) {
            if (awaited.isNotEmpty()) awaited.removeFirst() else unclaimed.addLast(Counted(tick, step, x, y, z))
        }
        while (unclaimed.isNotEmpty() && tick - unclaimed.first().tick >= CLAIM_TICKS) {
            val at = unclaimed.removeFirst()
            attribute(at, tick)?.let(::mark)
        }
    }

    /** The secret a count nothing was seen for belongs to: the one the route was at then, or the nearest one. */
    private fun attribute(at: Counted, tick: Long): Int? {
        val candidates = if (route == null) targets.indices else (at.step until minOf(at.step + 1, route.size))
        return candidates.filter { id ->
            !found[id] && targets[id].type.secret && (untouched[id] ?: Long.MIN_VALUE) < tick - 1 &&
                distanceSq(targets[id], at.x, at.y, at.z) <= COUNT_REACH * COUNT_REACH
        }.minByOrNull { distanceSq(targets[it], at.x, at.y, at.z) }
    }

    /** Where the player stands: a step that ends at a place rather than a secret is done on getting there. */
    fun reach(x: Double, y: Double, z: Double) {
        val now = route?.getOrNull(step) ?: return
        if (now.target.type != SecretType.EXIT && now.target.type != SecretType.PRINCE) return
        if (distanceSq(now.target, x, y, z) > EXIT_REACH * EXIT_REACH) toLeave = -1
        else if (step != toLeave) mark(step)
    }

    /** The keys: on to the next step, or back to the one before. True if there was one. */
    fun skip(): Boolean {
        if (route == null || step >= route.size) return false
        mark(step)
        return true
    }

    fun back(): Boolean {
        if (route == null || step == 0) return false
        step--
        found.clear(step)
        toLeave = step
        return true
    }

    private fun mark(id: Int) {
        found.set(id)
        if (targets[id].type.secret) foundGroups += targets[id].groups
        // Steps done out of order, by a teammate say, are passed over when the route gets to them.
        if (route != null) step = found.nextClearBit(step).coerceAtMost(route.size)
    }

    private fun nearest(x: Double, y: Double, z: Double, reach: Double, wanted: (SecretType) -> Boolean): Int? =
        targets.indices.filter { !found[it] && wanted(targets[it].type) && distanceSq(targets[it], x, y, z) <= reach * reach }
            .minByOrNull { distanceSq(targets[it], x, y, z) }

    companion object {
        /** The action bar shows a found secret well within this. */
        const val AWAIT_TICKS = 60L
        /** What is seen of a find may come a little after its count. */
        const val CLAIM_TICKS = 10L
        /** So long nothing may be at a mark before it counts as gone; its entity may still be on its way. */
        const val MISSING_TICKS = 40L
        /** A chest is opened from no further away than this. */
        const val COUNT_REACH = 6.0
        const val EXIT_REACH = 2.5

        /** From a position to the middle of a mark's block. */
        fun distanceSq(point: SecretPoint, x: Double, y: Double, z: Double): Double {
            val dx = point.x + 0.5 - x
            val dy = point.y + 0.5 - y
            val dz = point.z + 0.5 - z
            return dx * dx + dy * dy + dz * dz
        }

        /** Of a room's routes the one that starts nearest to where the player came in. */
        fun nearestRoute(routes: List<List<RouteStep>>, x: Double, y: Double, z: Double): List<RouteStep>? =
            routes.filter { it.isNotEmpty() }.minByOrNull { route -> distanceSq(route[0].path.firstOrNull() ?: route[0].target, x, y, z) }
    }
}
