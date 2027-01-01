package net.alpaka.addons.features.slayer

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.dungeon.render.SolverDraw
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.EntityHighlight
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Sven Packmaster V (the Packmaster Soul): marks the wolf to hit, with a glow and a line from the
 * crosshair. Hypixel makes the boss glow by itself, but not the chief it is hiding in.
 *
 * The boss fights with four Alpha Chiefs (Warrior, Ranger, Howling and Explosive Wolf) and keeps
 * possessing one of them, turning invisible meanwhile. Only killing the possessed chief stuns it and
 * opens the boss up; killing another one makes the boss leap at the player for heavy true damage.
 * While the boss is visible it is the target itself.
 *
 * Which chief is possessed is read off [AlphaChiefScores]: the boss's name tag stays visible and
 * floats over the possessed chief, and soul particles come off it. A stunned chief (its health at 1
 * on the client) can't be possessed and is left out.
 *
 * Only reads what the server sends this client to draw: the boss and chiefs' name tags and
 * positions, and particles. Nothing is sent.
 */
object AlphaChiefSolver {

    /** The chiefs' name tags; also what the Tier I-IV pups are called, so only Tier V looks for them. */
    private val CHIEF_NAMES = arrayOf("Warrior Wolf", "Ranger Wolf", "Howling Wolf", "Explosive Wolf")

    /** How far from the player chiefs are looked for, in blocks. They stay in the boss's arena. */
    private const val SEARCH_RADIUS = 24.0

    /** How often the chiefs are looked for, in ticks; followed by id in between. */
    private const val RESCAN_TICKS = 10

    /** How far beside a chief the boss's name tag may float and still count as over it, squared. */
    private const val NEAR_TAG_SQ = 1.5 * 1.5

    /** How far from a chief a soul particle may appear and still count as its own, squared. */
    private const val NEAR_PARTICLE_SQ = 2.0 * 2.0

    /** How far below its name tag a chief may stand, in blocks. */
    private const val MOB_BELOW = 3.5

    /** How far beside a chief's name tag the owner line may float, and how far above or below. */
    private const val OWNER_SLACK = 0.5
    private const val OWNER_HEIGHT = 2.0

    /** A stunned chief sits at this health on the client. */
    private const val STUNNED_HEALTH = 1.0f

    /** The line starts this far in front of the camera, at the crosshair. */
    private const val LINE_START = 0.5

    private const val LINE_WIDTH = 3.0f

    /** The chiefs of this fight by entity id; one per kind. */
    private val chiefs = LinkedHashMap<Int, String>()

    private val scores = AlphaChiefScores()

    private var rescanIn = 0

    /** Whether the boss was invisible (possessing a chief) last tick. */
    private var possessing = false

    /** The entity to hit, by id, or -1. */
    private var targetId = -1

    private val draw = SolverDraw()

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            if (targetId == -1 || !AlpakaConfig.instance.svenAlphaChiefSolverLine) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                submitLine(context)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
    }

    /** Whether a Packmaster Soul of ours is being fought right now. */
    private fun active(): Boolean =
        AlpakaConfig.instance.svenAlphaChiefSolver
            && SlayerQuestDetector.inBossFight
            && SlayerQuestDetector.activeType == SlayerType.WOLF
            && SlayerQuestDetector.tier == 5
            && SkyblockUtils.isOnSkyblock()

    private fun tick(mc: Minecraft) {
        val level = mc.level
        val player = mc.player
        if (level == null || player == null || !active()) {
            reset()
            return
        }
        val boss = SlayerBossEntityTracker.bossMob(level)
        if (boss == null) {
            targetId = -1
            return
        }

        if (--rescanIn <= 0) {
            rescanIn = RESCAN_TICKS
            findChiefs(level, player, boss)
        }
        chiefs.keys.removeIf { id ->
            val gone = (level.getEntity(id) as? LivingEntity)?.let { it.isRemoved } ?: true
            if (gone) scores.drop(id)
            gone
        }

        val hidden = boss.isInvisible
        if (hidden != possessing) {
            possessing = hidden
            scores.clear()
        }
        if (!possessing) {
            targetId = boss.id
            return
        }

        scores.tick()
        for (id in chiefs.keys) if (stunned(level, id)) scores.drop(id)
        val anchor = SlayerBossEntityTracker.bossNameTag(level) ?: boss
        nearestChief(level, anchor.x, null, anchor.z, NEAR_TAG_SQ)?.let { scores.add(it, AlphaChiefScores.NEAR_TAG) }
        targetId = scores.pick()
    }

    /**
     * Called from EntityRendererMixin once vanilla has extracted an entity's render state: gives the
     * wolf to hit the glowing outline vanilla draws for the Glowing effect, in the solver's color.
     */
    @JvmStatic
    fun applyOutline(entity: Entity, state: EntityRenderState) {
        if (targetId == -1 || entity.id != targetId) return
        EntityHighlight.outline(state, AlpakaConfig.instance.svenAlphaChiefSolverColor)
    }

    /**
     * Called from ClientPacketListenerMobDeathMixin for every particle packet, on the client thread:
     * a soul particle on a chief is a hint that it is the possessed one.
     */
    @JvmStatic
    fun onParticles(packet: ClientboundLevelParticlesPacket) {
        if (!possessing || chiefs.isEmpty()) return
        if (packet.particle().type != ParticleTypes.SOUL) return
        val level = Minecraft.getInstance().level ?: return
        nearestChief(level, packet.x(), packet.y(), packet.z(), NEAR_PARTICLE_SQ)
            ?.let { scores.add(it, AlphaChiefScores.SOUL_PARTICLE) }
    }

    /**
     * The chief that can be possessed nearest to a point, within [maxSq]. Horizontal distance only
     * when [y] is null: the boss's name tag floats well above the chief's feet.
     */
    private fun nearestChief(level: ClientLevel, x: Double, y: Double?, z: Double, maxSq: Double): Int? {
        var best: Int? = null
        var bestSq = maxSq
        for (id in chiefs.keys) {
            val chief = level.getEntity(id) as? LivingEntity ?: continue
            if (chief.health <= STUNNED_HEALTH) continue
            val dx = chief.x - x
            val dz = chief.z - z
            val dy = if (y == null) 0.0 else chief.y + chief.bbHeight / 2 - y
            val sq = dx * dx + dy * dy + dz * dz
            if (sq <= bestSq) {
                bestSq = sq
                best = id
            }
        }
        return best
    }

    private fun stunned(level: ClientLevel, id: Int): Boolean =
        (level.getEntity(id) as? LivingEntity)?.let { it.health <= STUNNED_HEALTH } ?: true

    /**
     * Picks up this player's chiefs: a name tag with a chief's name and the player's name on a tag
     * right above or below it, over a mob. Another player's chiefs next to ours stay out.
     */
    private fun findChiefs(level: ClientLevel, player: Player, boss: LivingEntity) {
        val playerName = player.gameProfile?.name ?: return
        val stands = level.getEntitiesOfClass(ArmorStand::class.java, player.boundingBox.inflate(SEARCH_RADIUS)) {
            it.hasCustomName()
        }
        for (stand in stands) {
            val raw = stand.customName?.string ?: continue
            val kind = CHIEF_NAMES.firstOrNull { SkyblockUtils.containsIgnoringFormatting(raw, it) } ?: continue
            if (chiefs.containsValue(kind)) continue
            if (!ownedBy(stands, stand, playerName)) continue
            val mob = mobUnder(level, stand, player, boss) ?: continue
            if (chiefs.containsKey(mob.id)) continue
            chiefs[mob.id] = kind
        }
    }

    private fun ownedBy(stands: List<ArmorStand>, tag: ArmorStand, playerName: String): Boolean {
        val box = tag.boundingBox.inflate(OWNER_SLACK, OWNER_HEIGHT, OWNER_SLACK)
        for (other in stands) {
            if (other === tag || !other.boundingBox.intersects(box)) continue
            val name = SkyblockUtils.cleanColor(other.customName?.string ?: continue)
            if (name.split(' ', '\'').any { it == playerName }) return true
        }
        return false
    }

    /** The mob under a name tag: the ids just below it first, as Hypixel numbers them, then the nearest. */
    private fun mobUnder(level: ClientLevel, stand: ArmorStand, player: Player, boss: LivingEntity): LivingEntity? {
        fun candidate(e: Entity?): Boolean =
            e is LivingEntity && e !is ArmorStand && e !== player && e !== boss && e.isAlive
        val below = AABB(stand.x - 1.0, stand.y - MOB_BELOW, stand.z - 1.0, stand.x + 1.0, stand.y + 0.5, stand.z + 1.0)
        for (offset in 1..3) {
            val mob = level.getEntity(stand.id - offset)
            if (candidate(mob) && mob!!.boundingBox.intersects(below)) return mob as LivingEntity
        }
        return level.getEntitiesOfClass(LivingEntity::class.java, below) { candidate(it) }
            .minByOrNull { it.distanceToSqr(stand) }
    }

    private fun submitLine(context: LevelSubmitContext) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val target = level.getEntity(targetId) ?: return
        val from = lineStart(mc, context.levelState().cameraRenderState.pos) ?: return
        val partial = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        val to = target.getPosition(partial).add(0.0, target.bbHeight / 2.0, 0.0)
        draw.clear()
        draw.line(from, to, AlpakaConfig.instance.svenAlphaChiefSolverColor or 0xFF000000.toInt(), LINE_WIDTH)
        draw.submit(context)
    }

    /**
     * Just in front of the camera in first person, so the line leaves from the crosshair; in front of
     * the player's eyes while the camera is behind or in front of the player.
     */
    private fun lineStart(mc: Minecraft, cameraPos: Vec3): Vec3? {
        val camera = mc.gameRenderer.mainCamera()
        if (camera.isInitialized && !camera.isDetached) {
            val f = camera.forwardVector()
            return cameraPos.add(f.x() * LINE_START, f.y() * LINE_START, f.z() * LINE_START)
        }
        val player = mc.player ?: return null
        val partial = mc.deltaTracker.getGameTimeDeltaPartialTick(false)
        return player.getEyePosition(partial).add(player.getViewVector(partial).scale(LINE_START))
    }

    fun reset() {
        chiefs.clear()
        scores.clear()
        possessing = false
        targetId = -1
        rescanIn = 0
    }
}
