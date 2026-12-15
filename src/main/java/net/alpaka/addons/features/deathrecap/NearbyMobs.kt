package net.alpaka.addons.features.deathrecap

import net.alpaka.addons.utils.EntityCache
import net.alpaka.addons.utils.SkyblockUtils
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import kotlin.math.sqrt

/**
 * The mobs the player could see around them, by the names on their name tags.
 *
 * Only what the player saw: a name tag within [RADIUS] blocks with a clear line of sight to it.
 * Name tags show through walls, but a mob behind one is not something the card should report - it
 * would be telling the player about mobs they could not see.
 */
object NearbyMobs {

    /** How far around the player a mob counts as nearby, in blocks. */
    private const val RADIUS = 24.0

    /** How many kinds of mob the card names; the rest are counted. */
    const val MAX_KINDS = 4

    /** A scan's result: the kinds in sight, nearest first, and how many more kinds there were. */
    class Scan(@JvmField val mobs: List<DeathRecap.Mob>, @JvmField val more: Int)

    @JvmField
    val NONE = Scan(emptyList(), 0)

    /**
     * Each name tag stand's mob name, kept with the name it was read from: Hypixel sets a new name
     * whenever the health changes, so a stale entry is told by the name object.
     */
    private val names = EntityCache<Pair<Component, String?>>()

    fun scan(level: ClientLevel, player: Player): Scan {
        if (names.size() > 512) names.clear()
        val kinds = LinkedHashMap<String, FloatArray>()
        val radiusSq = RADIUS * RADIUS
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || !entity.isAlive || !entity.hasCustomName() || !entity.isCustomNameVisible) continue
            val distanceSq = player.distanceToSqr(entity)
            if (distanceSq > radiusSq) continue
            val name = nameOf(entity) ?: continue
            if (!player.hasLineOfSight(entity)) continue
            val distance = sqrt(distanceSq).toFloat()
            val kind = kinds.getOrPut(name) { floatArrayOf(0.0f, Float.MAX_VALUE) }
            kind[0] += 1.0f
            if (distance < kind[1]) kind[1] = distance
        }
        if (kinds.isEmpty()) return NONE
        val sorted = kinds.entries
            .map { DeathRecap.Mob(it.key, it.value[0].toInt(), it.value[1]) }
            .sortedBy { it.distance }
        return Scan(sorted.take(MAX_KINDS), (sorted.size - MAX_KINDS).coerceAtLeast(0))
    }

    private fun nameOf(stand: ArmorStand): String? {
        val component = stand.customName ?: return null
        val cached = names.get(stand.id)
        if (cached != null && cached.first === component) return cached.second
        val name = MobNameTag.name(SkyblockUtils.cleanColor(component.string))
        names.put(stand.id, component to name)
        return name
    }

    fun reset() {
        names.clear()
    }
}
