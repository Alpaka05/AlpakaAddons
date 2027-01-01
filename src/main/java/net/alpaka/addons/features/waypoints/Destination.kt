package net.alpaka.addons.features.waypoints

import kotlin.math.abs

/**
 * The one place the player is being led to, chosen on the full map ([net.alpaka.addons.features.minimap.IslandMapScreen])
 * by clicking an NPC or finding it by name: a beam and a line in the world, a mark on both maps.
 *
 * Not one of the player's waypoints ([WaypointStore]): those are theirs to keep, this one is gone once
 * they are there, and it works with the Waypoints feature off. It may be on another island than the
 * player; it then waits for them to get there.
 */
object Destination {
    /** The place, or null while there is none. */
    @JvmStatic
    var waypoint: Waypoint? = null
        private set

    /** The island the place is on. */
    @JvmStatic
    var island: String = Islands.OUTSIDE
        private set

    /** Whether the player was on [island] since the place was set: leaving it then ends the way there. */
    private var beenThere = false

    @JvmStatic
    fun set(name: String, x: Int, y: Int, z: Int, island: String) {
        waypoint = Waypoint(x, y, z, name)
        this.island = island
        beenThere = false
    }

    @JvmStatic
    fun clear() {
        waypoint = null
    }

    /** The place if it is on [island], else null. */
    @JvmStatic
    fun on(island: String): Waypoint? = waypoint?.takeIf { this.island == island }

    fun isAt(x: Int, y: Int, z: Int, island: String): Boolean = on(island)?.let { it.x == x && it.y == y && it.z == z } == true

    /**
     * Ends the way once the player at [px], [py], [pz] is there, or has left its island for another one.
     * A new lobby of the island is not leaving it, nor is the moment SkyBlock has not named the island in
     * ([Islands.EVERYWHERE], and [Islands.OUTSIDE] before its sidebar is there).
     */
    @JvmStatic
    fun update(here: String, px: Double, py: Double, pz: Double) {
        val place = waypoint ?: return
        if (here == island) {
            beenThere = true
            val dx = place.x + 0.5 - px
            val dz = place.z + 0.5 - pz
            if (dx * dx + dz * dz <= REACHED * REACHED && abs(place.y - py) <= REACHED) clear()
        } else if (beenThere && here != Islands.EVERYWHERE && here != Islands.OUTSIDE) clear()
    }

    /** How close to the place the player is there, in blocks: close enough to talk to an NPC. */
    private const val REACHED = 3.5
}
