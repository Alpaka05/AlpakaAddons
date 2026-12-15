package net.alpaka.addons.features.dps

import net.minecraft.world.phys.AABB
import kotlin.math.sqrt

/**
 * Which damage numbers the DPS meter counts.
 *
 * Hypixel shows every player's hits to everyone near, and a number does not say whose hit it was:
 * a crit's stars and colors, the fire, poison and magic colors and the marks after the number look
 * the same for all players. Time does not tell them apart either. In a fight log of six Inferno
 * Demonlord IV bosses the player hit every 150 to 250 ms, and each hit's numbers came about one
 * round trip later, so there is always one of your hits just before any number on the boss.
 *
 * Where a number appears does tell something: Hypixel puts it next to the mob that was hit, within
 * two or three blocks (in that log, 79% of the numbers that came while the player was hitting the boss
 * stood within four blocks of it; the rest were further off, many of them on other mobs). So
 * Your Targets counts the numbers on mobs you hit or aimed at, which is all of your damage on them,
 * and also anyone else's. Around You counts every number near you and says so in the HUD's title.
 */
object DpsAttribution {

    const val COUNT_YOUR_TARGETS = 0
    const val COUNT_AROUND_YOU = 1

    /** Names for the config's choice, indexed by the COUNT_* constants. */
    @JvmField
    val COUNT_NAMES = arrayOf("Your Targets", "Around You")

    /** How far from a mob's box a number may stand and still be that mob's, in blocks. */
    const val MOB_REACH = 2.5

    /**
     * A number floats above the mob more than below it, as a name tag does, so the box counts as this
     * much taller for the distance.
     */
    private const val ABOVE = 1.5
    private const val BELOW = 0.5

    /**
     * When two mobs stand this close to the same number, one of them yours, it is taken as yours: the
     * number's spot is random within a block or so, and a crowd of mobs around your target should
     * not swallow your hits on it.
     */
    private const val TIE = 0.35

    /** A mob near a damage number: its box and whether it is one of yours. */
    class Mob(@JvmField val box: AABB, @JvmField val yours: Boolean)

    /**
     * Whether the number at [x], [y], [z] belongs to one of your mobs: the mob nearest to it, within
     * [MOB_REACH], is yours, or one of yours is nearly as near.
     */
    @JvmStatic
    fun onYourMob(x: Double, y: Double, z: Double, mobs: List<Mob>): Boolean {
        var nearest = Double.MAX_VALUE
        var nearestYours = Double.MAX_VALUE
        for (mob in mobs) {
            val distance = distance(x, y, z, mob.box)
            if (distance > MOB_REACH) continue
            if (distance < nearest) nearest = distance
            if (mob.yours && distance < nearestYours) nearestYours = distance
        }
        return nearestYours != Double.MAX_VALUE && nearestYours <= nearest + TIE
    }

    /**
     * How far the point is from the box, the box made [ABOVE] taller on top and [BELOW] lower at the
     * bottom; zero inside.
     */
    @JvmStatic
    fun distance(x: Double, y: Double, z: Double, box: AABB): Double {
        val dx = gap(x, box.minX, box.maxX)
        val dy = gap(y, box.minY - BELOW, box.maxY + ABOVE)
        val dz = gap(z, box.minZ, box.maxZ)
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun gap(value: Double, min: Double, max: Double): Double = when {
        value < min -> min - value
        value > max -> value - max
        else -> 0.0
    }
}
