package net.alpaka.addons.features.blaze

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerQuestDetector
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState

/**
 * Marks the Blaze slayer boss's fire pits with a glowing column, so they can be seen without
 * looking at the floor.
 *
 * During the fight the Inferno Demonlord turns patches of the floor into clay, and a moment later
 * flames come up out of them; standing on one when they do costs a lot of health. The patch is easy
 * to miss while watching the boss, so each of its blocks gets a translucent column two blocks high,
 * strongest at the floor and fading out towards the top. A patch reads as one shape: walls are only
 * drawn where a pit block borders a block that is not one.
 *
 * ### What counts as a pit
 *
 * A block that *becomes* clay or terracotta (any color) while the player's own Blaze boss is up,
 * within [RADIUS] blocks of the player. The change is what matters: the Blaze slayer's zones are
 * built from terracotta, and only a block that was something else a moment ago is a pit. The column
 * stays exactly as long as the block does and goes the moment the server turns it back.
 *
 * The boss's fire pillar is terracotta too, but it is not a pit: it stands on the floor, four blocks
 * high, where there was only air, while a pit takes the place of a floor block. So a block that
 * appears where nothing solid was does not count, and neither does one with more terracotta on top
 * of it: that is the foot of a pillar, and nobody can step on it.
 *
 * Nothing is scanned: the changes are the block updates the server sends this client anyway, read
 * as they arrive (see ClientLevelMixin).
 */
object FirePitFeature {

    /** How far from the player a changed block may be and still count, in blocks. */
    private const val RADIUS = 24.0

    /** Upper bound on tracked pits, so a misread arena rebuild cannot grow this without limit. */
    private const val MAX_PITS = 256

    /** Height of the column above the pit block, in blocks. */
    private const val AURA_HEIGHT = 2.0f

    /**
     * Alpha of the column at the floor; it fades to nothing at the top. The color itself is
     * [AlpakaConfig.blazeFirePitColor], whose own alpha scales this.
     */
    private const val FLOOR_ALPHA = 0.42f

    /** The tint laid over the pit's own top face. */
    private const val TOP_ALPHA = 0.30f

    /** A new pit fades in over this long rather than popping up. */
    private const val FADE_IN_MS = 180L

    /** Lifts the floor tint off the block's top face, so the two do not z-fight. */
    private const val SURFACE_OFFSET = 0.01f

    /** Pit block and the time it appeared, in insertion order. */
    private val pits = LinkedHashMap<BlockPos, Long>()

    /**
     * Whether the feature is running this tick. Worked out once per tick rather than per block
     * update, because a single packet can carry a whole section's worth of changes.
     */
    private var active = false

    /**
     * Runs the feature outside a Blaze boss fight, from "/alpakadebug firepits": the only way to
     * see the column without summoning the boss. Not saved; a restart turns it off.
     */
    private var preview = false

    /** Flips the preview and returns whether it is now on. */
    @JvmStatic
    fun togglePreview(): Boolean {
        preview = !preview
        return preview
    }

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            // Nothing to draw on nearly every frame: skip the timing too.
            if (pits.isEmpty()) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS)
            try {
                submit(context)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t)
            }
        }
    }

    @JvmStatic
    fun reset() {
        pits.clear()
        drawn = null
        active = false
    }

    private fun tick(mc: Minecraft) {
        val cfg = AlpakaConfig.instance
        active = cfg.blazeFirePitsEnabled && mc.level != null && (preview || inOwnBlazeFight())
        if (!active) {
            pits.clear()
            drawn = null
            return
        }
        // A pit ends when its block stops being clay. An unloaded chunk reads as air, so pits there
        // go too. The block above is looked at here rather than when the pit's own update arrives:
        // a pillar's upper blocks may come after its foot.
        val level = mc.level ?: return
        if (pits.keys.removeIf { !staysPit(level, it) }) {
            drawn = null
        }
    }

    private fun inOwnBlazeFight(): Boolean =
        SkyblockUtils.isOnSkyblock() &&
            SlayerQuestDetector.inBossFight &&
            SlayerQuestDetector.currentOrRecent() == SlayerType.BLAZE

    /**
     * A block update from the server, before it is applied. Called from ClientLevelMixin for every
     * block the server changes, so it returns as early as it can.
     */
    @JvmStatic
    fun onServerBlockChange(level: ClientLevel, pos: BlockPos, newState: BlockState) {
        if (!active || !isPitBlock(newState)) return
        if (pits.size >= MAX_PITS || pits.containsKey(pos)) return
        if (!replacesFloor(level, pos)) return
        val player = Minecraft.getInstance().player ?: return
        if (player.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) > RADIUS * RADIUS) return
        // The packet's position may be a mutable one that is reused for the next block.
        pits[pos.immutable()] = System.currentTimeMillis()
        drawn = null
    }

    private fun isPitBlock(state: BlockState): Boolean =
        state.`is`(Blocks.CLAY) || state.`is`(BlockTags.TERRACOTTA)

    /**
     * Whether the block at [pos], about to turn into clay, is a piece of floor: something to stand
     * on, not air, fire or a plant, and not clay already.
     */
    internal fun replacesFloor(level: BlockGetter, pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        return !isPitBlock(state) && !state.getCollisionShape(level, pos).isEmpty
    }

    /** Whether the pit at [pos] is still clay, with no more of it on top. */
    internal fun staysPit(level: BlockGetter, pos: BlockPos): Boolean =
        isPitBlock(level.getBlockState(pos)) && !isPitBlock(level.getBlockState(pos.above()))

    private fun submit(context: LevelRenderContext) {
        if (pits.isEmpty()) return
        val camera = context.levelState().cameraRenderState.pos
        val poseStack = context.poseStack()
        val now = System.currentTimeMillis()

        // The pits with their open sides, worked out again only when the set changed. The list is
        // never changed once made, so it also serves as this frame's copy: the geometry is built
        // later in the frame, and the set may change before then.
        val columns = drawn ?: buildColumns().also { drawn = it }
        val camX = camera.x
        val camY = camera.y
        val camZ = camera.z
        val argb = AlpakaConfig.instance.blazeFirePitColor
        // The same tint every frame until the color setting changes.
        val tint = lastTint?.takeIf { lastTintArgb == argb } ?: Tint(argb).also { lastTint = it; lastTintArgb = argb }
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugQuads()) { pose, buffer ->
            for (column in columns) {
                drawColumn(buffer, pose, tint, column.pos, fadeIn(now - column.bornMs), column.openSides, camX, camY, camZ)
            }
        }
    }

    /** A pit as drawn: where, since when, and which sides border something other than a pit (bit per [SIDES] index). */
    private class Column(val pos: BlockPos, val bornMs: Long, val openSides: Int)

    /** The columns for [pits], in its order; null when the set changed since. */
    private var drawn: List<Column>? = null

    /** In Direction.Plane.HORIZONTAL's order, the order the walls have always been drawn in. */
    private val SIDES = arrayOf(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)

    private fun buildColumns(): List<Column> {
        val out = ArrayList<Column>(pits.size)
        for ((pos, born) in pits) {
            var open = 0
            for (i in SIDES.indices) if (!pits.containsKey(pos.relative(SIDES[i]))) open = open or (1 shl i)
            out.add(Column(pos, born, open))
        }
        return out
    }

    /** 0..1 strength of a pit that appeared [ageMs] ago, eased out. */
    private fun fadeIn(ageMs: Long): Float {
        val t = (ageMs.toFloat() / FADE_IN_MS).coerceIn(0.0f, 1.0f)
        val inv = 1.0f - t
        return 1.0f - inv * inv * inv
    }

    /**
     * One pit's column: the tint over its top face, and a fading wall on each side that borders
     * something other than a pit. Coordinates are taken relative to the camera in double precision
     * first: far from the world's origin a float cannot hold a block position finely enough, and the
     * column would shake as the camera moves.
     */
    private fun drawColumn(buffer: VertexConsumer, pose: PoseStack.Pose, tint: Tint, pos: BlockPos, fade: Float,
                           openSides: Int, camX: Double, camY: Double, camZ: Double) {
        val x0 = (pos.x - camX).toFloat()
        val z0 = (pos.z - camZ).toFloat()
        val x1 = x0 + 1.0f
        val z1 = z0 + 1.0f
        val y0 = (pos.y + 1.0 - camY).toFloat() + SURFACE_OFFSET
        val y1 = y0 + AURA_HEIGHT
        val floor = FLOOR_ALPHA * tint.a * fade

        val top = TOP_ALPHA * tint.a * fade
        quad(buffer, pose, tint, x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, top, top, top, top)

        // North, east, south, west: Direction.Plane.HORIZONTAL's order, as the walls were always drawn.
        for (i in 0..3) {
            if (openSides and (1 shl i) == 0) continue
            when (i) {
                0 -> wall(buffer, pose, tint, x0, z0, x1, z0, y0, y1, floor)
                1 -> wall(buffer, pose, tint, x1, z0, x1, z1, y0, y1, floor)
                2 -> wall(buffer, pose, tint, x0, z1, x1, z1, y0, y1, floor)
                else -> wall(buffer, pose, tint, x0, z0, x0, z1, y0, y1, floor)
            }
        }
    }

    /** A vertical wall from (xa, za) to (xb, zb), at [floor] alpha at the bottom and clear at the top. */
    private fun wall(buffer: VertexConsumer, pose: PoseStack.Pose, tint: Tint,
                     xa: Float, za: Float, xb: Float, zb: Float, y0: Float, y1: Float, floor: Float) {
        quad(buffer, pose, tint, xa, y0, za, xb, y0, zb, xb, y1, zb, xa, y1, za, floor, floor, 0.0f, 0.0f)
    }

    /**
     * A quad with its own alpha per corner, in both windings: the pit's walls are seen from inside
     * the column as well as from outside, and debug quads may be culled.
     */
    private fun quad(buffer: VertexConsumer, pose: PoseStack.Pose, tint: Tint,
                     x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float,
                     x3: Float, y3: Float, z3: Float, x4: Float, y4: Float, z4: Float,
                     a1: Float, a2: Float, a3: Float, a4: Float) {
        vertex(buffer, pose, tint, x1, y1, z1, a1)
        vertex(buffer, pose, tint, x2, y2, z2, a2)
        vertex(buffer, pose, tint, x3, y3, z3, a3)
        vertex(buffer, pose, tint, x4, y4, z4, a4)

        vertex(buffer, pose, tint, x4, y4, z4, a4)
        vertex(buffer, pose, tint, x3, y3, z3, a3)
        vertex(buffer, pose, tint, x2, y2, z2, a2)
        vertex(buffer, pose, tint, x1, y1, z1, a1)
    }

    private fun vertex(buffer: VertexConsumer, pose: PoseStack.Pose, tint: Tint,
                       x: Float, y: Float, z: Float, alpha: Float) {
        buffer.addVertex(pose, x, y, z).setColor(tint.r, tint.g, tint.b, alpha)
    }

    /** An ARGB config color split into 0..1 channels. */
    private var lastTint: Tint? = null
    private var lastTintArgb = 0

    private class Tint(argb: Int) {
        val r = (argb ushr 16 and 0xFF) / 255.0f
        val g = (argb ushr 8 and 0xFF) / 255.0f
        val b = (argb and 0xFF) / 255.0f
        val a = (argb ushr 24 and 0xFF) / 255.0f
    }
}
