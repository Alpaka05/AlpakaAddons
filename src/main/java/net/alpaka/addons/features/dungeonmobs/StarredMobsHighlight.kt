package net.alpaka.addons.features.dungeonmobs

import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap
import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import net.alpaka.addons.utils.EntityCache
import net.alpaka.addons.utils.EntityColors
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.colorblind.ColorblindMode
import net.alpaka.addons.features.dungeon.room.DungeonRooms
import net.alpaka.addons.features.slayer.BossHighlightRenderState
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.EntityHighlight
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB

/**
 * Highlights the starred mobs during a dungeon clear, the ones a room needs killed before it counts
 * as cleared, and the minibosses. Optionally hides the name tags of every other mob.
 *
 * Hypixel marks a starred mob with a ✯ on the name tag over it (`✯ Zombie Commander 1.2M❤`), which
 * is how Odin, NoFrills and Skyblocker all tell them. The tag is an invisible armor stand of its own;
 * the mob is the one just below it, found the way Boss Highlight finds a slayer boss under its
 * owner line. Minibosses are player NPCs, also known by name, as Skyblocker does.
 *
 * Only mobs in the player's line of sight are highlighted, never one behind a wall.
 *
 * Only during the clear: in the boss room the starred mobs are gone and the boss has its own
 * features. Nothing runs outside a dungeon.
 */
object StarredMobsHighlight {

    /** How often the name tags are read, in ticks. A tag that changes in between keeps its mob. */
    private const val RESCAN_TICKS = 5

    /** How far below the bottom of its name tag stand a mob may stand, in blocks. */
    private const val MOB_BELOW = 3.0

    /** How far above the bottom of its stand the mob may reach; the stand stands inside its head. */
    private const val MOB_ABOVE = 1.0

    /** How far beside its name tag a mob may stand. Hypixel keeps the tag right over it. */
    private const val TAG_SLACK = 0.6

    /** Ticks until the name tags are read again. */
    private var rescanIn = 0

    /** Up to this far (squared), a mob's line of sight is checked every tick. */
    private const val SIGHT_NEAR_SQ = 16.0 * 16.0

    /** Up to this far (squared) every second tick; farther, every fourth. */
    private const val SIGHT_MID_SQ = 32.0 * 32.0

    /** Counts the ticks in a dungeon, to spread the line of sight checks; see [canSee]. */
    private var ticks = 0L

    /** Starred mob id to whether the player saw it when last checked (-1 unknown, 0 false, 1 true). */
    private val sight = Int2ByteOpenHashMap().apply { defaultReturnValue(-1) }

    /** Entity id to ARGB highlight color, for this tick. */
    private val targets = EntityColors()

    /** Ids of the mobs found under starred name tags by the last scan. */
    private val starredIds = IntOpenHashSet()

    /** [AlpakaConfig.starredMobsHighlightStyle], taken once per tick with [targets]. */
    private var style = EntityHighlight.STYLE_OUTLINE

    /** Whether name tags of mobs without a star are hidden this tick. */
    private var hideNames = false

    /**
     * Name tag stand id to whether it is hidden, together with the name it was decided for. Hypixel
     * sets a new name whenever the health changes, so a stale entry is told by the name object.
     */
    private val hiddenTags = EntityCache<Pair<Component, Boolean>>()

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            if (style != EntityHighlight.STYLE_HITBOX || targets.isEmpty()) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                EntityHighlight.submitHitboxes(context, targets)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
    }

    @JvmStatic
    fun reset() {
        targets.clear()
        starredIds.clear()
        sight.clear()
        hiddenTags.clear()
        starredTags.clear()
        hideNames = false
        rescanIn = 0
    }

    // The boss room by chat, or by position for a player who rejoined mid-boss and missed that line.
    private fun inClear(): Boolean =
        DungeonState.inDungeon() && !DungeonRooms.inBossRoom() && SkyblockUtils.isOnSkyblock()

    private fun tick(mc: Minecraft) {
        targets.clear()
        val cfg = AlpakaConfig.instance
        val level = mc.level
        val player = mc.player
        if (!cfg.starredMobsHighlightEnabled || level == null || player == null || !inClear()) {
            if (starredIds.isNotEmpty() || hiddenTags.isNotEmpty() || hideNames) reset()
            return
        }
        hideNames = cfg.starredMobsHideNames
        style = EntityHighlight.style(cfg.starredMobsHighlightStyle)

        if (--rescanIn <= 0) {
            rescanIn = RESCAN_TICKS
            rescan(level, player)
            if (hiddenTags.size() > 512) hiddenTags.clear()
            if (starredTags.size() > 512) starredTags.clear()
        }

        // Only mobs the player can see: the outline glow is drawn through walls, and highlighting a
        // mob behind one is the mob ESP Hypixel bans. Checked every tick, so a mob lights up as it
        // comes into view and goes dark behind the next corner. Never an invisible one either: a
        // Shadow Assassin turns invisible on its own, and outlining it then would show what the game
        // hides. Checked here rather than in the rescan, which only runs every few ticks.
        ticks++
        val color = ColorblindMode.setting { it.starredMobsHighlightColor }
        val it = starredIds.iterator()
        while (it.hasNext()) {
            val id = it.nextInt()
            val mob = level.getEntity(id) as? LivingEntity ?: continue
            if (!mob.isRemoved && mob.isAlive && !mob.isInvisible && canSee(player, mob)) {
                targets.put(id, color)
            }
        }
    }

    /**
     * [Player.hasLineOfSight], a ray through the blocks up to 128 long, for every starred mob loaded.
     * Close by it is cast every tick, where a mob steps out from behind a corner; a far one is
     * checked every second or fourth tick, spread out over the ticks by its id, and keeps the last
     * answer in between: a tenth of a second later at most, at a distance where that can't be told.
     */
    private fun canSee(player: Player, mob: LivingEntity): Boolean {
        val distanceSq = player.distanceToSqr(mob)
        val every = if (distanceSq <= SIGHT_NEAR_SQ) 1 else if (distanceSq <= SIGHT_MID_SQ) 2 else 4
        val known = sight.get(mob.id)
        if (known != (-1).toByte() && (ticks + mob.id) % every != 0L) return known == 1.toByte()
        val visible = player.hasLineOfSight(mob)
        sight.put(mob.id, if (visible) 1.toByte() else 0.toByte())
        return visible
    }

    private fun rescan(level: ClientLevel, player: Player) {
        starredIds.clear()
        for (entity in level.entitiesForRendering()) {
            if (entity is Player && entity !== player && isNpc(entity) &&
                StarredMobs.isMiniboss(entity.gameProfile.name)) {
                if (entity.isAlive) starredIds.add(entity.id)
                continue
            }
            if (entity !is ArmorStand || !entity.isAlive || !entity.hasCustomName()) continue
            val name = entity.customName ?: continue
            if (!isStarred(entity.id, name)) continue
            mobUnder(level, entity, player)?.let { starredIds.add(it.id) }
        }
        val sightIt = sight.int2ByteEntrySet().fastIterator()
        while (sightIt.hasNext()) {
            if (!starredIds.contains(sightIt.next().intKey)) sightIt.remove()
        }
    }

    /**
     * [StarredMobs.isStarredTag] for a stand's name, kept with the name object it was read from: the
     * rescan reads every named stand, and most of them keep their name between rescans.
     */
    private fun isStarred(id: Int, name: Component): Boolean {
        val cached = starredTags.get(id)
        if (cached != null && cached.first === name) return cached.second
        val starred = StarredMobs.isStarredTag(name.string)
        starredTags.put(id, name to starred)
        return starred
    }

    private val starredTags = EntityCache<Pair<Component, Boolean>>()

    private val LIVING_ENTITIES: EntityTypeTest<Entity, LivingEntity> = EntityTypeTest.forClass(LivingEntity::class.java)
    private val scratchMobs = ArrayList<LivingEntity>(8)

    /**
     * The mob a name tag floats over. Hypixel spawns a mob's name tag straight after the mob, so the
     * few ids below the stand are tried first; the nearest mob underneath otherwise.
     */
    private fun mobUnder(level: ClientLevel, stand: ArmorStand, player: Player): LivingEntity? {
        val below = AABB(stand.x - TAG_SLACK, stand.y - MOB_BELOW, stand.z - TAG_SLACK,
            stand.x + TAG_SLACK, stand.y + MOB_ABOVE, stand.z + TAG_SLACK)
        for (offset in 1..3) {
            val mob = level.getEntity(stand.id - offset) as? LivingEntity ?: continue
            if (!isCandidate(mob, player)) continue
            if (mob.boundingBox.intersects(below)) return mob
        }
        scratchMobs.clear()
        var best: LivingEntity? = null
        var bestDistance = Double.MAX_VALUE
        try {
            level.getEntities(LIVING_ENTITIES, below, { isCandidate(it, player) }, scratchMobs)
            for (i in 0 until scratchMobs.size) {
                val mob = scratchMobs[i]
                val distance = mob.distanceToSqr(stand)
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = mob
                }
            }
        } finally {
            scratchMobs.clear()
        }
        return best
    }

    /**
     * A mob a name tag can belong to. Never a real player (a teammate standing under a tag), and
     * never an invisible helper entity; dungeon NPC players, like a Dreadlord or a Lost Adventurer,
     * have a version 2 id where real players have version 4.
     */
    private fun isCandidate(mob: LivingEntity, player: Player): Boolean = when (mob) {
        is ArmorStand, is WitherBoss -> false
        is Player -> mob !== player && isNpc(mob) && !mob.isInvisible
        else -> !mob.isInvisible
    }

    private fun isNpc(player: Player): Boolean = player.uuid.version() == 2

    /** Whether [entity] has a highlight color this tick; its color is then [targets]' value for it. */
    private fun highlighted(entity: Entity): Boolean = !targets.isEmpty() && targets.has(entity.id)

    /** Called from EntityRendererMixin after Boss Highlight: the outline style. */
    @JvmStatic
    fun applyOutline(entity: Entity, state: EntityRenderState) {
        if (style != EntityHighlight.STYLE_OUTLINE) return
        if (!highlighted(entity)) return
        EntityHighlight.outline(state, targets.get(entity.id))
    }

    /**
     * Called from LivingEntityRendererMixin after Boss Highlight, which clears the overlay of every
     * mob it does not highlight; this only ever sets one.
     */
    @JvmStatic
    fun applyOverlay(entity: Entity, state: BossHighlightRenderState) {
        if (style != EntityHighlight.STYLE_OVERLAY) return
        if (!highlighted(entity)) return
        EntityHighlight.overlay(state, targets.get(entity.id))
    }

    /** Whether [entity] is the name tag of a mob without a star, to be left undrawn. */
    @JvmStatic
    fun shouldHideEntity(entity: Entity): Boolean {
        if (!hideNames || entity !is ArmorStand || !entity.isInvisible) return false
        val name = entity.customName ?: return false
        val cached = hiddenTags.get(entity.id)
        if (cached != null && cached.first === name) return cached.second
        val hide = StarredMobs.isPlainMobTag(name.string)
        hiddenTags.put(entity.id, name to hide)
        return hide
    }
}
