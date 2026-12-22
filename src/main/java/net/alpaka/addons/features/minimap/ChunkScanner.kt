package net.alpaka.addons.features.minimap

import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.AbstractChestBlock
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.StainedGlassBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.LevelChunkSection

/**
 * Reads a loaded chunk's columns for the map, one [ColumnSource] at a time.
 *
 * Blocks come straight out of the chunk's sections, and a section that holds only air answers
 * without a lookup, so scanning the sky above an island costs next to nothing.
 */
class ChunkScanner : ColumnSource {
    private var chunk: LevelChunk? = null
    private var sections: Array<LevelChunkSection> = emptyArray()
    private var minSection = 0
    private var baseX = 0
    private var baseZ = 0
    private var x = 0
    private var z = 0
    private val pos = BlockPos.MutableBlockPos()

    override var minY = 0
        private set

    /** The highest block that can be anything but air in the current chunk. */
    var top = 0
        private set

    /** Reads [chunk] from now on. */
    fun chunk(chunk: LevelChunk) {
        this.chunk = chunk
        sections = chunk.sections
        minSection = chunk.minSectionY
        minY = chunk.minY
        baseX = chunk.pos.minBlockX
        baseZ = chunk.pos.minBlockZ
        val highest = chunk.highestFilledSectionIndex
        top = if (highest < 0) minY - 1 else chunk.getSectionYFromSectionIndex(highest) * 16 + 15
    }

    /** Reads the column at [localX], [localZ] (0 to 15) of the chunk from now on. */
    fun column(localX: Int, localZ: Int) {
        x = localX
        z = localZ
    }

    /** Lets go of the chunk, so a chunk the world unloaded is not kept. */
    fun release() {
        chunk = null
        sections = emptyArray()
    }

    private fun state(y: Int): BlockState? {
        val index = (y shr 4) - minSection
        if (index < 0 || index >= sections.size) return null
        val section = sections[index]
        if (section.hasOnlyAir()) return null
        return section.getBlockState(x, y and 15, z)
    }

    /** Whether the scan is an underground one, which does not tell chests and gemstones apart from the floor. */
    private var underground = false

    override fun color(y: Int): Int {
        val state = state(y) ?: return 0
        if (state.isAir) return 0
        if (underground && state.block is StainedGlassBlock) return Column.STONE_COLOR
        return state.getMapColor(chunk ?: return 0, pos.set(baseX + x, y, baseZ + z)).id
    }

    override fun fluid(y: Int): Int {
        val state = state(y) ?: return 0
        val fluid = state.fluidState
        if (fluid.isEmpty) return 0
        return fluid.createLegacyBlock().getMapColor(chunk ?: return 0, pos.set(baseX + x, y, baseZ + z)).id
    }

    override fun solid(y: Int): Boolean {
        val state = state(y) ?: return false
        return state.isSolid && !(underground && state.block is AbstractChestBlock<*>)
    }

    override fun roof(y: Int): Boolean {
        val state = state(y) ?: return false
        return state.isSolid && state.block !is LeavesBlock
    }

    /** Scans every column of [chunk] into [tile] in [view] ([Column.SURFACE] or the player's feet underground). */
    fun scan(chunk: LevelChunk, tile: MapTile, view: Int) {
        chunk(chunk)
        tile.view = view
        for (localZ in 0 until 16) for (localX in 0 until 16) {
            column(localX, localZ)
            tile.columns[localZ * 16 + localX] = scanColumn(view)
        }
        release()
    }

    /** Scans the columns of [chunk] whose bits are set in [mask] (bit z * 16 + x) into [tile]. */
    fun scan(chunk: LevelChunk, tile: MapTile, mask: LongArray) {
        chunk(chunk)
        for (index in 0 until 256) {
            if (!ScanQueue.has(mask, index)) continue
            column(index and 15, index shr 4)
            tile.columns[index] = scanColumn(tile.view)
        }
        release()
    }

    private fun scanColumn(view: Int): Int {
        underground = view != Column.SURFACE
        return if (underground) Column.underground(this, view + UNDERGROUND_START) else Column.surface(this, top)
    }

    companion object {
        /**
         * How far above the feet an underground scan starts: above the head, so the ceiling right
         * over a tunnel counts as rock and the tunnel's floor shows.
         */
        const val UNDERGROUND_START = 2
    }
}
