package net.alpaka.addons.features.waypoints

import java.util.IdentityHashMap

/**
 * Where the player is on each route: the stop to go to next. Not saved; a route starts over at its
 * first stop on a new island or after the game restarts.
 */
object Routes {
    private val targets = IdentityHashMap<WaypointGroup, Int>()

    /** The place in the route of the stop to go to next, or -1 for a route without stops. */
    @JvmStatic
    fun target(group: WaypointGroup): Int {
        val size = group.waypoints.size
        if (size == 0) return -1
        return (targets[group] ?: 0).coerceIn(0, size - 1)
    }

    @JvmStatic
    fun setTarget(group: WaypointGroup, index: Int) {
        val size = group.waypoints.size
        targets[group] = if (size == 0) 0 else Math.floorMod(index, size)
    }

    /** Moves the target on by [by] stops, back for a negative one; the route is a loop. */
    @JvmStatic
    fun step(group: WaypointGroup, by: Int) {
        if (group.waypoints.isEmpty()) return
        setTarget(group, target(group) + by)
    }

    /** Every route starts over. */
    @JvmStatic
    fun reset() = targets.clear()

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

    /** Moves on to the next stop once the target is reached. True if it did. */
    @JvmStatic
    fun advance(group: WaypointGroup, x: Double, y: Double, z: Double, range: Double): Boolean {
        val index = target(group)
        if (index < 0 || !reached(group.waypoints[index], x, y, z, range)) return false
        // A route of one stop has nowhere to move on to.
        if (group.waypoints.size > 1) setTarget(group, index + 1)
        return group.waypoints.size > 1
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
