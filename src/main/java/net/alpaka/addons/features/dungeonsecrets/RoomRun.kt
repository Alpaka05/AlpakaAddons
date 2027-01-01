package net.alpaka.addons.features.dungeonsecrets

/** What stands at a secret's block, as far as it says something about the secret. */
enum class Seen {
    UNLOADED, AIR,
    /** Nothing, on the redstone block a redstone skull is set down on. */
    SOCKET,
    CHEST, CHEST_OPEN,
    /** A wither essence, a redstone skull (it is carried to its place and is no secret), or a skull that says neither. */
    ESSENCE, KEY, SKULL,
    LEVER_OFF, LEVER_ON, OTHER;

    val skull get() = this == ESSENCE || this == KEY || this == SKULL
    val empty get() = this == AIR || this == SOCKET
}

/**
 * What is known about the secrets of one room, by where they are. It outlives a [RoomRun]: another
 * route through the same room, picked because the player came back by another door, starts with it.
 *
 * Whether a secret has been taken is told from the blocks: its chest stands open, its skull (wither
 * essence, redstone skull) is gone or has been set down, its lever has been flipped.
 */
class RoomMemory {
    /** What a block was when it was first seen; something in the way of a secret is replaced by the secret. */
    private val first = HashMap<Long, Seen>()
    /** The places proven taken, and whether each is one of the secrets the room counts. */
    private val taken = HashMap<Long, Boolean>()

    /** How many of the finds the room counts are accounted for. */
    val counted get() = taken.values.count { it }

    fun isTaken(point: SecretPoint) = place(point) in taken

    /** Notes a find. False if it is known already: two steps may lead to the same secret. */
    fun take(point: SecretPoint, counts: Boolean): Boolean = taken.putIfAbsent(place(point), counts) == null

    /** Whether the secret at [point] is taken now that [seen] is at its block. [near]: the player is close by. */
    fun look(point: SecretPoint, seen: Seen, near: Boolean): Boolean {
        val type = point.type
        if (type !in BLOCKS || seen == Seen.UNLOADED) return false
        if (seen == Seen.CHEST_OPEN) return true
        val at = spot(point)
        val before = first[at]
        // Something else may stand there at first: what hides a chest, or a chest without its contents yet.
        if (before == null || before == Seen.OTHER || before.empty) {
            if (!seen.empty) first[at] = seen
            else if (before == null) first[at] = seen
            // A step whose doing is setting the redstone skull down. An essence that shows up is none.
            if (before != null && before.empty && near && type == SecretType.CLICK) return seen == Seen.KEY || seen == Seen.SKULL
            // An essence or a key that is not there was taken before we came. For a secret of an
            // unknown kind it may as well be a slip in the data.
            return before == null && seen.empty && (type == SecretType.ESSENCE || type == SecretType.KEY)
        }
        return when (before) {
            // Some chests are taken away once they have been opened.
            Seen.ESSENCE, Seen.KEY, Seen.SKULL, Seen.CHEST -> seen.empty
            Seen.LEVER_OFF -> seen == Seen.LEVER_ON
            Seen.LEVER_ON -> seen == Seen.LEVER_OFF
            else -> false
        }
    }

    /** Whether anything has been seen in place at [point]. */
    fun knows(point: SecretPoint) = first[spot(point)].let { it != null && !it.empty }

    /** The kind of a secret the data only says "click this" about, by the block first seen there. */
    fun kind(point: SecretPoint): SecretType {
        if (point.type != SecretType.CLICK && point.type != SecretType.SECRET) return point.type
        return when (first[spot(point)]) {
            Seen.CHEST -> SecretType.CHEST
            Seen.ESSENCE, Seen.SKULL -> SecretType.ESSENCE
            Seen.KEY -> SecretType.KEY
            Seen.LEVER_OFF, Seen.LEVER_ON -> SecretType.LEVER
            else -> point.type
        }
    }

    private fun spot(point: SecretPoint) = ((point.x + 512L) * 1024 + point.z + 512) * 1024 + point.y + 512

    /** A chest and a bat may be at the same block. */
    private fun place(point: SecretPoint) = spot(point) * 4 + when (point.type) {
        SecretType.ITEM -> 1
        SecretType.BAT -> 2
        else -> 0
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
class RoomRun(val route: List<RouteStep>?, val points: List<SecretPoint>, private val memory: RoomMemory = RoomMemory()) {
    /** What is to be found: the steps' ends of a route, or every mark. An id is its place in here. */
    val targets: List<SecretPoint> = route?.map { it.target } ?: points
    private val found = java.util.BitSet()
    /** Told by the world already. Told once only: a step the player went back to must not close again at once. */
    private val told = java.util.BitSet()
    private val foundGroups = HashSet<Int>()

    /** The step to do now; the route's size once it is done. */
    var step = 0
        private set

    /** Which point of the current step's [RouteStep.way] the player is on the way to. */
    var along = 0
        private set
    /** Which of the current step's etherwarps comes next; those before it are behind the player. */
    var nextWarp = 0
        private set

    /**
     * The first point of the way the path is drawn to, from the one before it. With the guide line
     * ([guided]) that already leads to the next point, the path starts there: two lines to the same
     * point only leave the player wondering which one to follow.
     */
    fun pathFrom(guided: Boolean) = if (guided) along + 1 else maxOf(along, 1)

    /** Told why each step was closed, for the log. */
    var onDone: ((id: Int, why: String) -> Unit)? = null

    /** Secrets seen taken whose count on the action bar is still to come, by the tick they were seen in. */
    private val awaited = ArrayDeque<Long>()
    /** Counts nothing has been seen for yet. */
    private val unclaimed = ArrayDeque<Counted>()
    /** A count that rose: when, at which step, and which secrets the player had just been standing at. */
    private class Counted(val tick: Long, val step: Int, val near: Map<Int, Double>)
    private var count: Int? = null
    private var completed = false
    /** Where the player has been in the last [TRAIL_TICKS]: a count comes when they may be gone already. */
    private val trail = ArrayDeque<Place>()
    private class Place(val tick: Long, val x: Double, val y: Double, val z: Double)
    /** When a secret was last seen to be still there: a count that rises then is somebody else's find. */
    private val untouched = HashMap<Int, Long>()
    /** When the player last clicked a secret's chest: a count that follows is theirs, even if no lid was seen to open. */
    private val clicked = HashMap<Int, Long>()
    /** Since when a block that was there is gone. */
    private val emptied = HashMap<Int, Long>()
    /** Since when, and until when, nothing has been there at a mark the player stands by. */
    private val absent = HashMap<Int, LongRange>()
    /** An exit the player went back to while standing at it: it has to be left before it can be reached again. */
    private var toLeave = -1

    init {
        for (id in targets.indices) if (memory.isTaken(targets[id])) {
            told.set(id)
            close(id)
        }
    }

    val done get() = route != null && step >= route.size

    /** Whether the player has got past a step of the route. Until then another route may suit them better. */
    val begun get() = step > 0 && walked

    /**
     * The player has come into the room, or back into it. The next count is where it stands now; what
     * it grew by since they left are their teammates' finds and says nothing about the marks here.
     */
    fun entered() {
        count = null
        awaited.clear()
        unclaimed.clear()
        emptied.clear()
        absent.clear()
        trail.clear()
        clicked.clear()
        // They left the room, by whichever door.
        if (route != null && step == route.size - 1 && step != toLeave && route[step].target.type == SecretType.EXIT) mark(step, "left the room")
    }

    fun isFound(id: Int) = found[id]

    /** Whether a secret of this kind is still to be found, so its entities need watching. */
    fun waitsFor(type: SecretType) = targets.indices.any { waits(it, type) }

    /** The secrets of this kind still to be found. */
    fun waiting(type: SecretType): List<Int> = targets.indices.filter { waits(it, type) }

    /** Whether the block at a target can still tell something. */
    fun looksAt(id: Int) = !told[id] && targets[id].type in RoomMemory.BLOCKS

    private fun waits(id: Int, type: SecretType) = !found[id] && (targets[id].type == type || targets[id].type == SecretType.SECRET)

    /** What a target turned out to be; see [RoomMemory.kind]. */
    fun kind(id: Int) = memory.kind(targets[id])

    /** The marks still to be shown without a route: not found themselves, nor every secret they belong to. */
    fun open(): List<Int> = targets.indices.filter { id ->
        !found[id] && targets[id].groups.let { it.isEmpty() || !foundGroups.containsAll(it) }
    }

    /** The block at a target, looked at every tick. [near]: the player is within reach of it. */
    fun see(id: Int, seen: Seen, tick: Long, near: Boolean = false) {
        if (told[id]) return
        val point = targets[id]
        val before = memory.knows(point)
        if (!seen.empty) emptied.remove(id)
        if (!memory.look(point, seen, near)) {
            if (seen == Seen.CHEST || seen.skull || seen == Seen.LEVER_OFF || seen == Seen.LEVER_ON) there(id, tick)
            // Its essence was taken before anybody looked; what is a slip in the data stays until the count speaks.
            else if (seen == Seen.AIR && near && point.type == SecretType.CLICK) missing(id, tick, GONE_TICKS)
            return
        }
        // A dungeon pickaxe takes any block away on the player's own screen; the server puts back at
        // once what may not be mined, a secret's chest for one.
        if (before && seen.empty && tick - emptied.getOrPut(id) { tick } < DUG_TICKS) return
        // One taken before we came is in the room's count already.
        // A skull set down where it belongs is a step done, but no secret.
        find(id, if (before) tick else null, "seen $seen", !seen.skull && kind(id).secret)
    }

    /** An item was picked up, or a bat died, at this place: the nearest such secret in reach is found. */
    fun gone(type: SecretType, x: Double, y: Double, z: Double, reach: Double, tick: Long) {
        val id = nearest(type, x, y, z, reach) ?: return
        find(id, tick, "taken")
    }

    /** The secret still to be found that an item or a bat at this place belongs to. A mark of its own kind comes first. */
    fun nearest(type: SecretType, x: Double, y: Double, z: Double, reach: Double): Int? =
        nearest(x, y, z, reach) { it == type } ?: nearest(x, y, z, minOf(reach, LOOSE_REACH)) { it == SecretType.SECRET }

    /** The chat says that the chest the player clicked had been searched before. */
    fun searched(id: Int) {
        if (!told[id]) find(id, null, "already searched")
    }

    /** The player clicked the chest of a secret. */
    fun clicked(id: Int, tick: Long) {
        clicked[id] = tick
    }

    /** The chat says that the chest just clicked is locked, so that click found nothing. */
    fun locked() = clicked.clear()

    /** The secret is seen where it belongs. */
    fun there(id: Int, tick: Long) {
        untouched[id] = tick
        absent.remove(id)
    }

    /**
     * The player stands by the mark of a secret, and there is none. It was taken before they came, if
     * the room's count holds more finds than are known here.
     */
    fun missing(id: Int, tick: Long, patience: Long = MISSING_TICKS) {
        if (told[id] || found[id]) return
        val since = absent[id]?.takeIf { it.last >= tick - 1 }?.first ?: tick
        absent[id] = since..tick
        if (tick - since < patience || (count ?: 0) <= memory.counted) return
        find(id, null, "not there any more")
    }

    /** A secret turned out to be taken; [tick] if it was just now, and its count has just come or is about to. */
    private fun find(id: Int, tick: Long?, why: String, counts: Boolean = kind(id).secret) {
        told.set(id)
        val new = memory.take(targets[id], counts)
        if (new && counts && tick != null) {
            if (unclaimed.isNotEmpty()) unclaimed.removeFirst() else awaited.addLast(tick)
        }
        mark(id, why)
    }

    /**
     * The room's count on the action bar, told every tick, and where the player is. A count that rises
     * without anything seen taken still says that a secret was found; after a moment it is taken for
     * the one the player has just been at, and for none otherwise, since a teammate may have found it
     * elsewhere.
     */
    fun counted(now: Int?, total: Int, x: Double, y: Double, z: Double, tick: Long) {
        trail.addLast(Place(tick, x, y, z))
        while (tick - trail.first().tick > TRAIL_TICKS) trail.removeFirst()
        if (now == null) return
        while (awaited.isNotEmpty() && tick - awaited.first() > AWAIT_TICKS) awaited.removeFirst()
        val before = count
        count = now
        if (total > 0 && now >= total) {
            unclaimed.clear()
            // Once only: a step the player goes back to afterwards stays open.
            if (completed) return
            completed = true
            for (id in targets.indices) if (targets[id].type.secret && !found[id]) mark(id, "room complete")
            // Everything had been found when they came: there is nothing left to be led to, not even out.
            if (before == null && route != null && found.cardinality() > 0 && !walked) step = route.size
            return
        }
        // What was seen taken before the first count came is in it already.
        if (before == null) repeat(minOf(now, awaited.size)) { awaited.removeFirst() }
        else repeat(now - before) {
            if (awaited.isNotEmpty()) awaited.removeFirst() else unclaimed.addLast(Counted(tick, step, passed()))
        }
        while (unclaimed.isNotEmpty() && tick - unclaimed.first().tick >= CLAIM_TICKS) {
            val at = unclaimed.removeFirst()
            val id = attribute(at, tick) ?: continue
            told.set(id)
            memory.take(targets[id], true)
            mark(id, "by the count")
        }
    }

    /** Whether the player has done a step here themselves, by finding, skipping or reaching it. */
    private var walked = false

    /** The secrets the player has been within reach of lately, and how close. */
    private fun passed(): Map<Int, Double> = targets.indices.filter { !found[it] && targets[it].type.secret }
        .associateWith { id -> trail.minOf { distanceSq(targets[id], it.x, it.y, it.z) } }
        .filterValues { it <= COUNT_REACH * COUNT_REACH }

    /** The secret a count nothing was seen for belongs to: the one the route was at then, or the nearest one. */
    private fun attribute(at: Counted, tick: Long): Int? = at.near.filterKeys { id ->
        !found[id] && (route == null || id == at.step) &&
            ((untouched[id] ?: Long.MIN_VALUE) < tick - 1 || (clicked[id] ?: Long.MIN_VALUE) >= at.tick - AWAIT_TICKS)
    }.minByOrNull { it.value }?.key

    /** Where the player stands: a step that ends at a place rather than a secret is done on getting there. */
    fun reach(x: Double, y: Double, z: Double) {
        val now = route?.getOrNull(step) ?: return
        if (now.target.type == SecretType.EXIT || now.target.type == SecretType.PRINCE) {
            if (distanceSq(now.target, x, y, z) > EXIT_REACH * EXIT_REACH) toLeave = -1
            else if (step != toLeave) {
                mark(step, "reached")
                return
            }
        }
        along = advance(along, now.way, x, y, z).coerceAtMost(now.way.size - 1)
        // Where one stands after the etherwarp, on top of its block.
        nextWarp = advance(nextWarp, now.warps, x, y - 1, z)
    }

    /**
     * The point after the one of [points] the player is at, if they are at any from [next] on. A way
     * may pass the same spot twice, so the points just ahead are tried first and a later one only
     * counts once the player is well off the next: they took a way of their own.
     */
    private fun advance(next: Int, points: List<SecretPoint>, x: Double, y: Double, z: Double): Int {
        if (next >= points.size) return next
        fun at(index: Int) = distanceSq(points[index], x, y, z) <= WAY_REACH * WAY_REACH
        val ahead = minOf(next + WAY_WINDOW, points.size)
        for (index in ahead - 1 downTo next) if (at(index)) return index + 1
        if (distanceSq(points[next], x, y, z) < OFF_WAY * OFF_WAY) return next
        for (index in ahead until points.size) if (at(index)) return index + 1
        return next
    }

    /** The chat says that a Prince has fallen. */
    fun princeFell() {
        if (route?.getOrNull(step)?.target?.type == SecretType.PRINCE) mark(step, "a Prince fell")
    }

    /** The keys: on to the next step, or back to the one before. True if there was one. */
    fun skip(): Boolean {
        if (route == null || step >= route.size) return false
        mark(step, "skipped")
        return true
    }

    fun back(): Boolean {
        if (route == null || step == 0) return false
        step--
        found.clear(step)
        toLeave = step
        restart()
        return true
    }

    private fun mark(id: Int, why: String) {
        if (why != "room complete") walked = true
        val before = step
        close(id)
        if (step != before) restart()
        onDone?.invoke(id, why)
    }

    private fun close(id: Int) {
        found.set(id)
        if (targets[id].type.secret) foundGroups += targets[id].groups
        // Steps done out of order, by a teammate say, are passed over when the route gets to them.
        if (route != null) step = found.nextClearBit(step).coerceAtMost(route.size)
    }

    private fun restart() {
        along = 0
        nextWarp = 0
    }

    private fun nearest(x: Double, y: Double, z: Double, reach: Double, wanted: (SecretType) -> Boolean): Int? =
        targets.indices.filter { !found[it] && wanted(targets[it].type) && distanceSq(targets[it], x, y, z) <= reach * reach }
            .minByOrNull { distanceSq(targets[it], x, y, z) }

    companion object {
        /** The action bar shows a found secret well within this. */
        const val AWAIT_TICKS = 60L
        /** What is seen of a find may come a little after its count. */
        const val CLAIM_TICKS = 10L
        /** So long a block has to stay away to be gone; less than [CLAIM_TICKS], so that its count waits for it. */
        const val DUG_TICKS = 8L
        /** The action bar is sent about once a second, and a player with speed is ten blocks on by then. */
        const val TRAIL_TICKS = 30L
        /** So long nothing may be at a mark before it counts as gone; its entity may still be on its way. */
        const val MISSING_TICKS = 30L
        /** The same for a block, which is there as soon as its chunk is. */
        const val GONE_TICKS = 10L
        /** A chest is opened from no further away than this. */
        const val COUNT_REACH = 6.0
        /** An item or a bat this close to a secret of a kind the data leaves open is that secret. */
        const val LOOSE_REACH = 2.5
        const val EXIT_REACH = 2.5
        /** So close to a point of the way the player is at it. */
        const val WAY_REACH = 2.5
        /** How many points of the way ahead may be cut short. */
        const val WAY_WINDOW = 3
        /** So far from the next point of the way the player has left it. */
        const val OFF_WAY = 8.0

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
