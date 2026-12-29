package net.alpaka.addons.features.blaze

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerQuestDetector
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext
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
 * Pits can appear in air, but only the fire pillar stacks newly changed blocks vertically.
 * Keep its blocks marked until they disappear, even if the server removes them one at a time.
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
     * Alpha of one of the two layers the column's look is made of, at the floor; together they cover
     * about 0.66 there (see [Tint]). It fades to nothing at the top. The color itself is
     * [AlpakaConfig.blazeFirePitColor], whose own alpha scales this.
     */
    private const val FLOOR_ALPHA = 0.42f

    /** The same for the tint laid over the pit's own top face: two layers, together about 0.51. */
    private const val TOP_ALPHA = 0.30f

    /** A new pit fades in over this long rather than popping up. */
    private const val FADE_IN_MS = 180L

    /** Lifts the floor tint off the block's top face, so the two do not z-fight. */
    private const val SURFACE_OFFSET = 0.01f

    internal class PitBlocks {
        private val changed = LinkedHashSet<BlockPos>()
        private val neighbor = BlockPos.MutableBlockPos()
        val visible = LinkedHashMap<BlockPos, Long>()

        fun add(pos: BlockPos, level: BlockGetter): Boolean {
            if (changed.size >= MAX_PITS || pos in changed || isPitBlock(level.getBlockState(pos))) return false
            val key = pos.immutable()
            changed.add(key)
            val size = visible.size
            val above = hideNeighbor(key, Direction.UP)
            val below = hideNeighbor(key, Direction.DOWN)
            if (above || below) return visible.size != size
            visible[key] = System.currentTimeMillis()
            return true
        }

        private fun hideNeighbor(pos: BlockPos, direction: Direction): Boolean {
            neighbor.setWithOffset(pos, direction)
            if (neighbor !in changed) return false
            visible.remove(neighbor)
            return true
        }

        fun prune(level: BlockGetter): Boolean {
            if (changed.isEmpty()) return false
            val size = visible.size
            val iterator = changed.iterator()
            while (iterator.hasNext()) {
                val pos = iterator.next()
                if (isPitBlock(level.getBlockState(pos))) continue
                iterator.remove()
                visible.remove(pos)
            }
            return visible.size != size
        }

        fun clear() {
            changed.clear()
            visible.clear()
        }
    }

    private val tracked = PitBlocks()
    private val pits = tracked.visible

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
        tracked.clear()
        drawn = null
        active = false
    }

    private fun tick(mc: Minecraft) {
        val cfg = AlpakaConfig.instance
        active = cfg.blazeFirePitsEnabled && mc.level != null && (preview || inOwnBlazeFight())
        if (!active) {
            tracked.clear()
            drawn = null
            return
        }
        // A pit ends when its block stops being clay. An unloaded chunk reads as air, so pits there
        // go too.
        val level = mc.level ?: return
        if (tracked.prune(level)) {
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
        val player = Minecraft.getInstance().player ?: return
        if (player.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) > RADIUS * RADIUS) return
        if (tracked.add(pos, level)) drawn = null
    }

    private fun isPitBlock(state: BlockState): Boolean =
        state.`is`(Blocks.CLAY) || state.`is`(BlockTags.TERRACOTTA)

    private fun submit(context: LevelSubmitContext) {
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
        val neighbor = BlockPos.MutableBlockPos()
        for ((pos, born) in pits) {
            var open = 0
            for (index in SIDES.indices) {
                if (neighbor.setWithOffset(pos, SIDES[index]) !in pits) open = open or (1 shl index)
            }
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
        val top = tint.top(fade)
        buffer.addVertex(pose, x0, y0, z0).setColor(top)
        buffer.addVertex(pose, x0, y0, z1).setColor(top)
        buffer.addVertex(pose, x1, y0, z1).setColor(top)
        buffer.addVertex(pose, x1, y0, z0).setColor(top)
        if (openSides == 0) return
        val floor = tint.floor(fade)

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
                     xa: Float, za: Float, xb: Float, zb: Float, y0: Float, y1: Float, floor: Int) {
        buffer.addVertex(pose, xa, y0, za).setColor(floor)
        buffer.addVertex(pose, xb, y0, zb).setColor(floor)
        buffer.addVertex(pose, xb, y1, zb).setColor(tint.clear)
        buffer.addVertex(pose, xa, y1, za).setColor(tint.clear)
    }

    private var lastTint: Tint? = null
    private var lastTintArgb = 0

    /** The config color as packed vertex colors, worked out once instead of per vertex. */
    internal class Tint(argb: Int) {
        val clear = argb and 0xFFFFFF
        private val alpha = (argb ushr 24) / 255.0f
        private val fullTop = composite(TOP_ALPHA * alpha)
        private val fullFloor = composite(FLOOR_ALPHA * alpha)

        fun top(fade: Float): Int = if (fade == 1f) fullTop else composite(TOP_ALPHA * alpha * fade)
        fun floor(fade: Float): Int = if (fade == 1f) fullFloor else composite(FLOOR_ALPHA * alpha * fade)

        /**
         * The color at the alpha two layers of [opacity] add up to, 1 - (1 - a)^2. Every face used to
         * be drawn twice, once per winding; the pipeline does not cull, so one face with this alpha
         * looks the same.
         */
        private fun composite(opacity: Float): Int {
            val single = (opacity * 255).toInt()
            val combined = 2 * single - (single * single + 127) / 255
            return clear or (combined shl 24)
        }
    }
}
