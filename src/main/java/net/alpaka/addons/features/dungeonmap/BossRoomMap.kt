package net.alpaka.addons.features.dungeonmap

import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.material.MapColor
import kotlin.math.floor

/**
 * A top-down picture of the loaded arena, one pixel per sampled block, in the blocks' own map colors
 * and shaded by height the way a vanilla map is, so walls, stairs, pits and platforms read as they
 * look in the world. Nothing is requested from the server and no floor layout is assumed.
 */
object BossRoomMap {
    var projection: BossMapProjection? = null
        private set
    var pixels: IntArray? = null
        private set
    var revision = 0
        private set
    /** Drawn and refilled on the client thread, so one buffer serves every sampling. */
    private val buffer = IntArray(BossMapProjection.TEXTURE * BossMapProjection.TEXTURE)
    private val heights = IntArray(BossMapProjection.TEXTURE)
    /** Map colors of the last sampled row, reused when an adjacent row projects onto the same world Z. */
    private val rowColors = arrayOfNulls<MapColor>(BossMapProjection.TEXTURE)
    /** The floor last stood on, so a jump or a fall into a pit doesn't redraw the arena from the air. */
    private var groundY = Int.MIN_VALUE

    /** Blocks above the feet that still count as the room: anything solid higher up is a ceiling. */
    private const val HEADROOM = 6
    /** How far below the feet the floor of a pit or a lower platform is still drawn. */
    private const val DEPTH = 24
    private const val NOTHING = Int.MIN_VALUE
    /** The map color of the block [surface] found last. */
    private var found = MapColor.NONE

    fun update(client: Minecraft) {
        val level = client.level ?: return
        val player = client.player ?: return
        val cfg = AlpakaConfig.instance
        val view = BossMapProjection(floor(player.x), floor(player.z), cfg.dungeonMapBossRange.toInt().coerceIn(32, 192))
        val standing = floor(player.y + 0.01).toInt()
        if (player.onGround() || groundY == Int.MIN_VALUE || kotlin.math.abs(standing - groundY) > 12) groundY = standing
        val feet = groundY
        val side = BossMapProjection.TEXTURE
        val margin = BossMapProjection.MARGIN
        val steps = BossMapProjection.STEPS
        // Only a view that follows the player ever shows the margin.
        val sampled = if (cfg.dungeonMapSmoothMarkers) margin else 0
        val result = buffer.also { it.fill(0) }
        heights.fill(NOTHING)
        val pos = BlockPos.MutableBlockPos()
        // Neighbouring columns mostly fall in the same chunk: the last lookup (missing or not) is
        // kept for this sampling only.
        var lastChunkX = Int.MIN_VALUE
        var lastChunkZ = Int.MIN_VALUE
        var lastChunk: LevelChunk? = null
        var prevZ = Int.MIN_VALUE
        val colStart = -sampled
        val colEnd = steps + sampled
        // Adjacent map pixels often fall in the same world (x, z) column, so reuse the last column's color.
        for (row in colStart until colEnd) {
            val z = view.worldZ(row)
            val rowOffset = (row + margin) * side
            if (z == prevZ) {
                for (column in colStart until colEnd) {
                    val cell = column + margin
                    val y = heights[cell]
                    if (y == NOTHING) continue
                    val color = rowColors[cell] ?: continue
                    val x = view.worldX(column)
                    result[rowOffset + cell] = shade(color, y, y, feet, x + z)
                }
                continue
            }
            prevZ = z
            val cz = z shr 4
            var prevX = Int.MIN_VALUE
            var prevY = NOTHING
            var prevColor = MapColor.NONE
            for (column in colStart until colEnd) {
                val x = view.worldX(column)
                val cell = column + margin
                val north = heights[cell]
                val y: Int
                val color: MapColor
                if (x == prevX) {
                    y = prevY
                    color = prevColor
                } else {
                    prevX = x
                    val cx = x shr 4
                    if (cx != lastChunkX || cz != lastChunkZ) {
                        lastChunkX = cx
                        lastChunkZ = cz
                        lastChunk = level.chunkSource.getChunk(cx, cz, ChunkStatus.FULL, false)
                    }
                    val chunk = lastChunk
                    if (chunk == null) {
                        y = NOTHING
                        color = MapColor.NONE
                    } else {
                        y = surface(chunk, x, z, feet, pos)
                        color = if (y == NOTHING) MapColor.NONE else found
                    }
                    prevY = y
                    prevColor = color
                }
                heights[cell] = y
                rowColors[cell] = color
                if (y == NOTHING) continue
                result[rowOffset + cell] = shade(color, y, north, feet, x + z)
            }
        }
        pixels = result
        projection = view
        // A new revision makes the renderer rewrite and upload the whole texture; standing still in
        // an arena that does not change, the samples come out the same every time.
        if (!hasPrevious || !result.contentEquals(previous)) {
            result.copyInto(previous)
            hasPrevious = true
            revision++
        }
    }

    /** The samples behind the current revision, to tell whether a new sampling changed anything. */
    private val previous = IntArray(BossMapProjection.TEXTURE * BossMapProjection.TEXTURE)
    private var hasPrevious = false

    /**
     * The top block of the column as seen from the player's level. Starting a few blocks above the
     * feet and looking past the first solid layer with air under it keeps the ceiling of an indoor
     * arena from covering the floor.
     */
    private fun surface(chunk: LevelChunk, x: Int, z: Int, feet: Int, pos: BlockPos.MutableBlockPos): Int {
        val bottom = maxOf(feet - DEPTH, chunk.minY)
        var y = minOf(feet + HEADROOM, chunk.maxY)
        val lx = x and 15
        val lz = z and 15
        var open = false
        while (y >= bottom) {
            val index = chunk.getSectionIndex(y)
            val section = chunk.getSection(index)
            val sectionBase = chunk.getSectionYFromSectionIndex(index) shl 4
            if (section.hasOnlyAir()) {
                open = true
                // Straight on to the top of the next section down.
                y = sectionBase - 1
                continue
            }
            val sectionStop = maxOf(bottom, sectionBase)
            while (y >= sectionStop) {
                val state = section.getBlockState(lx, y and 15, lz)
                // Barriers and light blocks have no map color and stay as see-through as in the world.
                val color = if (state.isAir) MapColor.NONE else state.getMapColor(chunk, pos.set(x, y, z))
                if (color != MapColor.NONE) {
                    found = color
                    // Solid where the player's legs would be: a wall, even when it reaches into the ceiling.
                    if (open || y <= feet) return y
                } else open = true
                y--
            }
        }
        return NOTHING
    }

    /**
     * Vanilla's map shading: lighter where the ground rises towards the south, darker where it drops,
     * plus a faint checker on flat ground. Walls stay light and pits fade with depth.
     */
    private fun shade(color: MapColor, y: Int, north: Int, feet: Int, parity: Int): Int {
        val brightness = when {
            y >= feet -> MapColor.Brightness.HIGH
            north == NOTHING -> MapColor.Brightness.NORMAL
            else -> {
                val d = (y - north) * 0.8 + ((parity and 1) - 0.5) * 0.4
                when {
                    d > 0.6 -> MapColor.Brightness.HIGH
                    d < -0.6 -> MapColor.Brightness.LOW
                    else -> MapColor.Brightness.NORMAL
                }
            }
        }
        val argb = color.calculateARGBColor(brightness)
        val below = feet - 1 - y
        if (below <= 2) return argb
        val keep = 1.0 - 0.5 * minOf(below, DEPTH) / DEPTH
        val r = ((argb shr 16 and 255) * keep).toInt()
        val g = ((argb shr 8 and 255) * keep).toInt()
        val b = ((argb and 255) * keep).toInt()
        return (argb and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    }

    /** Whether the player has walked far enough from the last sampling to need the next one early. */
    fun drifted(client: Minecraft): Boolean {
        val view = projection ?: return false
        val player = client.player ?: return false
        val limit = view.span / 8.0
        return kotlin.math.abs(player.x - view.centerX) > limit || kotlin.math.abs(player.z - view.centerZ) > limit
    }

    fun reset() {
        pixels = null
        projection = null
        groundY = Int.MIN_VALUE
        hasPrevious = false
        revision++
    }
}
