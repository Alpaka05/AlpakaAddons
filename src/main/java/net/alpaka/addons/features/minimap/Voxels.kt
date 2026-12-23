package net.alpaka.addons.features.minimap

import net.minecraft.core.BlockPos
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.AbstractChestBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.CarpetBlock
import net.minecraft.world.level.block.SnowLayerBlock
import net.minecraft.world.level.block.StainedGlassBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.chunk.PalettedContainer

/**
 * One block of the 3D map in a byte: its vanilla map color (6 bits) and what it is (the top 2).
 * Air, and whatever is walked through or left out by a map (plants, torches, clear glass), is [AIR].
 */
object Voxel {
    const val AIR = 0
    const val SOLID = 0
    const val FLUID = 0x40
    /** A carpet or a layer of snow: no block of its own, but it colors the top of the one below. */
    const val COVER = 0x80
    /** A chest or a gemstone: like any other block from the sky, but not told underground. */
    const val TREASURE = 0xC0

    @JvmStatic fun color(voxel: Int): Int = voxel and 0x3F
    @JvmStatic fun kind(voxel: Int): Int = voxel and 0xC0

    /** Whether light and a look go through it: air, and the thin covers. */
    @JvmStatic fun open(voxel: Int): Boolean = voxel == AIR || kind(voxel) == COVER

    /** Whether it is a chest; the other treasures are gemstones. */
    @JvmStatic fun isChest(voxel: Int): Boolean = kind(voxel) == TREASURE && color(voxel) == WOOD

    /** The map color of a chest. */
    private const val WOOD = 13

    /** Every block state's voxel, filled as states turn up. Only [MapWorker]'s thread uses it. */
    private var known = ByteArray(0)
    private var asked = BooleanArray(0)

    /** The voxel of [state]. */
    fun of(state: BlockState): Int {
        if (state.isAir) return AIR
        val id = Block.getId(state)
        if (id >= known.size) {
            val size = maxOf(id + 1, Block.BLOCK_STATE_REGISTRY.size())
            known = known.copyOf(size)
            asked = asked.copyOf(size)
        }
        if (!asked[id]) {
            known[id] = work(state).toByte()
            asked[id] = true
        }
        return known[id].toInt() and 0xFF
    }

    private fun work(state: BlockState): Int {
        val color = state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).id
        val block = state.block
        if (color != 0 && (block is CarpetBlock || block is SnowLayerBlock && !state.isSolid)) return color or COVER
        if (color != 0 && state.isSolid) {
            return if (block is AbstractChestBlock<*> || block is StainedGlassBlock) color or TREASURE else color
        }
        val fluid = state.fluidState
        if (fluid.isEmpty) return AIR
        val fluidColor = fluid.createLegacyBlock().getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).id
        return if (fluidColor == 0) AIR else fluidColor or FLUID
    }
}

/** A chunk's voxels, from [minY] up; what lies outside is air. Index (y - minY) * 256 + z * 16 + x. */
class VoxelChunk(@JvmField val minY: Int, @JvmField val data: ByteArray) {
    /** The height the voxels end below. */
    @JvmField val maxY: Int = minY + data.size / 256

    fun get(x: Int, y: Int, z: Int): Int =
        if (y < minY || y >= maxY) Voxel.AIR else data[(y - minY) * 256 + z * 16 + x].toInt() and 0xFF
}

/**
 * A chunk's blocks as they were when it was taken, for the mesh worker: the copy is made on the
 * game's thread, which costs microseconds, and read into voxels on the worker's.
 */
class VoxelSnapshot private constructor(private var states: Array<PalettedContainer<BlockState>?>?, private var packed: ByteArray?) {
    private var minSection = 0
    private var voxels: VoxelChunk? = null

    /** A chunk the game does not have loaded but the map knows ([KnownMaps]). */
    constructor(packed: ByteArray) : this(null, packed)

    constructor(chunk: LevelChunk) : this(null, null) {
        val sections = chunk.sections
        val first = sections.indexOfFirst { !it.hasOnlyAir() }
        val last = sections.indexOfLast { !it.hasOnlyAir() }
        if (first < 0) {
            states = null
            voxels = EMPTY
        } else {
            minSection = chunk.minSectionY + first
            states = Array(last - first + 1) { i -> sections[first + i].let { if (it.hasOnlyAir()) null else it.states.copy() } }
        }
    }

    /** The voxels, read on the first call; only the worker calls this. */
    fun voxels(): VoxelChunk {
        voxels?.let { return it }
        packed?.let { known ->
            packed = null
            return PackedChunk.unpack(known).also { voxels = it }
        }
        val copied = states!!
        val data = ByteArray(copied.size * 4096)
        for ((section, container) in copied.withIndex()) {
            if (container == null) continue
            var at = section * 4096
            for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16) data[at++] = Voxel.of(container.get(x, y, z)).toByte()
        }
        states = null
        return VoxelChunk(minSection * 16, data).also { voxels = it }
    }

    companion object {
        val EMPTY = VoxelChunk(0, ByteArray(0))
    }
}
