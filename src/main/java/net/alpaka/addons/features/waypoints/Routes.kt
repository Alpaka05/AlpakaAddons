package net.alpaka.addons.features.waypoints

import java.util.Collections
import java.util.IdentityHashMap

/**
 * Where the player is on each route: the stop to go to next. Not saved; on a new island or after
 * the game restarts a route picks up again at the stop nearest to the player.
 */
object Routes {
    private val targets = IdentityHashMap<WaypointGroup, Int>()

    /**
     * Routes whose place is settled: a stop was reached, or the player chose the next one. Until
     * then the next stop is the one nearest to the player, so joining a new lobby in the middle of
     * a route does not send them back to stop 1.
     */
    private val settled = Collections.newSetFromMap(IdentityHashMap<WaypointGroup, Boolean>())

    /**
     * A stop up to this many places after the next one also moves the route on when reached, to
     * the stop after it: a stop walked past (mined from below, say) does not hold the route up.
     */
    const val LOOK_AHEAD = 3

    /** The place in the route of the stop to go to next, or -1 for a route without stops. */
    @JvmStatic
    fun target(group: WaypointGroup): Int {
        val size = group.waypoints.size
        if (size == 0) return -1
        return (targets[group] ?: 0).coerceIn(0, size - 1)
    }

    /** Makes stop [index] the next one; the player chose it, so the route's place is settled. */
    @JvmStatic
    fun setTarget(group: WaypointGroup, index: Int) {
        val size = group.waypoints.size
        targets[group] = if (size == 0) 0 else Math.floorMod(index, size)
        settled.add(group)
    }

    /** Moves the target on by [by] stops, back for a negative one; the route is a loop. */
    @JvmStatic
    fun step(group: WaypointGroup, by: Int) {
        if (group.waypoints.isEmpty()) return
        setTarget(group, target(group) + by)
    }

    /**
     * Moves waypoint [from] of the group to place [to], counted in the list without it. A route's
     * next stop stays the same waypoint wherever it ends up, so reordering the stops in the menu
     * does not send the player elsewhere. False when nothing moved.
     */
    @JvmStatic
    fun move(group: WaypointGroup, from: Int, to: Int): Boolean {
        val points = group.waypoints
        if (from !in points.indices) return false
        val dest = to.coerceIn(0, points.size - 1)
        if (dest == from) return false
        val next = if (group in targets) points[target(group)] else null
        points.add(dest, points.removeAt(from))
        if (next != null) targets[group] = points.indexOfFirst { it === next }
        return true
    }

    /** Every route picks up again at the stop nearest to the player. */
    @JvmStatic
    fun reset() {
        targets.clear()
        settled.clear()
    }

    /**
     * Whether someone standing at the given feet position has arrived at [waypoint]: within [range]
     * blocks of the middle of the block's top, which is where they stand on it.
     */
    @JvmStatic
    fun reached(waypoint: Waypoint, x: Double, y: Double, z: Double, range: Double): Boolean =
        distanceSq(waypoint, x, y, z) <= range * range

    @JvmStatic
    fun distanceSq(waypoint: Waypoint, x: Double, y: Double, z: Double): Double {
        val dx = waypoint.x + 0.5 - x
        val dy = waypoint.y + 1.0 - y
        val dz = waypoint.z + 0.5 - z
        return dx * dx + dy * dy + dz * dz
    }

    /**
     * Moves on once the player reaches the next stop, or one of the [LOOK_AHEAD] stops after it.
     * Before any stop was reached the next stop follows the player: it is the nearest one. True if
     * the route moved on.
     */
    @JvmStatic
    fun advance(group: WaypointGroup, x: Double, y: Double, z: Double, range: Double): Boolean {
        val size = group.waypoints.size
        if (size == 0) return false
        if (group !in settled) targets[group] = nearest(group, x, y, z)
        val index = target(group)
        val reached = reachedAhead(group, index, x, y, z, range)
        if (reached < 0) return false
        // A route of one stop has nowhere to move on to.
        if (size == 1) {
            settled.add(group)
            return false
        }
        setTarget(group, reached + 1)
        return true
    }

    /**
     * The stop the player stands at among the next one and the [LOOK_AHEAD] after it, or -1. A
     * stop further on only counts while the player is nearer to it than to the stop just left:
     * standing on that one, a close stop ahead must not skip the one between them.
     */
    private fun reachedAhead(group: WaypointGroup, index: Int, x: Double, y: Double, z: Double, range: Double): Int {
        val points = group.waypoints
        val size = points.size
        if (reached(points[index], x, y, z, range)) return index
        if (group !in settled) return -1
        val left = distanceSq(points[Math.floorMod(index - 1, size)], x, y, z)
        for (n in 1..minOf(LOOK_AHEAD, size - 2)) {
            val ahead = (index + n) % size
            if (reached(points[ahead], x, y, z, range) && distanceSq(points[ahead], x, y, z) < left) return ahead
        }
        return -1
    }

    /** The place of the stop nearest to the position, or -1 for an empty group. */
    @JvmStatic
    fun nearest(group: WaypointGroup, x: Double, y: Double, z: Double): Int {
        var best = -1
        var bestDistance = Double.MAX_VALUE
        group.waypoints.forEachIndexed { index, waypoint ->
            val distance = distanceSq(waypoint, x, y, z)
            if (distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }
}
