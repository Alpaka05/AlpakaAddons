package net.alpaka.addons.features.blaze

import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Telling the Blaze boss's fire pits in the floor from the fire pillar that stands on it. */
class FirePitFeatureTest {

    /** Air, but for the blocks put into it. */
    private class World(private val blocks: MutableMap<BlockPos, Block> = HashMap()) : BlockGetter by EmptyBlockGetter.INSTANCE {
        operator fun set(pos: BlockPos, block: Block) { blocks[pos] = block }
        override fun getBlockState(pos: BlockPos): BlockState = (blocks[pos] ?: Blocks.AIR).defaultBlockState()
    }

    private val floor = BlockPos(0, 64, 0)
    private val tracked = FirePitFeature.PitBlocks()
    private val world = World()

    private fun place(pos: BlockPos): Boolean {
        val redraw = tracked.add(pos, world)
        world[pos] = Blocks.CLAY
        return redraw
    }

    @Test
    fun `only visible changes invalidate the column cache`() {
        assertTrue(place(floor.east()))
        assertTrue(place(floor))
        assertTrue(place(floor.above()))
        assertFalse(place(floor.above(2)))
        assertFalse(place(floor.east()))
        world[floor] = Blocks.AIR
        assertFalse(tracked.prune(world))
        world[floor.east()] = Blocks.AIR
        assertTrue(tracked.prune(world))
        assertTrue(tracked.visible.isEmpty())
    }

    @Test
    fun `packed colors match two passes at the floor and top face during fade`() {
        val rgb = 0x37B1FF
        for (alpha in listOf(0, 128, 255)) {
            val tint = FirePitFeature.Tint((alpha shl 24) or rgb)
            assertEquals(rgb, tint.clear)
            for (fade in listOf(0f, 0.5f, 1f)) {
                for ((color, opacity) in listOf(tint.top(fade) to 0.30f, tint.floor(fade) to 0.42f)) {
                    val single = (opacity * (alpha / 255f) * fade * 255).toInt() / 255.0
                    val expected = 1.0 - (1.0 - single) * (1.0 - single)
                    assertEquals(rgb, color and 0xFFFFFF)
                    assertEquals(expected, (color ushr 24) / 255.0, 0.5 / 255)
                }
            }
        }
    }

    @Test
    fun `a floor block turning into clay is a pit`() {
        for (block in listOf(Blocks.STONE_BRICKS, Blocks.WARPED_NYLIUM, Blocks.STONE_BRICK_SLAB)) {
            world[floor] = block
            place(floor)
            assertTrue(floor in tracked.visible, block.toString())
            tracked.clear()
        }
    }

    @Test
    fun `flames over a pit do not end it`() {
        place(floor)
        world[floor.above()] = Blocks.FIRE
        tracked.prune(world)
        assertTrue(floor in tracked.visible)
    }

    @Test
    fun `pits in air above slabs and existing clay stay visible side by side`() {
        world[floor] = Blocks.STONE_BRICK_SLAB
        world[floor.east()] = Blocks.CLAY
        place(floor.above())
        place(floor.east().above())
        tracked.prune(world)
        assertTrue(floor.above() in tracked.visible)
        assertTrue(floor.east().above() in tracked.visible)
    }

    @Test
    fun `all pillar blocks disappear in any update order but a nearby pit remains`() {
        val orders = listOf(listOf(0, 1, 2, 3), listOf(3, 2, 1, 0), listOf(0, 2, 1, 3))
        for ((index, order) in orders.withIndex()) {
            val base = floor.east(index)
            world[base] = Blocks.STONE_BRICKS
            place(base.north())
            for (height in order) place(base.above(height))
            assertEquals(setOf(base.north()), tracked.visible.keys)
            tracked.clear()
        }
    }

    @Test
    fun `a remaining pillar block stays hidden until replaced by a new pit`() {
        place(floor)
        place(floor.above())
        world[floor.above()] = Blocks.AIR
        tracked.prune(world)
        assertFalse(floor in tracked.visible)
        world[floor] = Blocks.AIR
        tracked.prune(world)
        place(floor)
        assertTrue(floor in tracked.visible)
    }

    @Test
    fun `clay that was there before is no pit`() {
        world[floor] = Blocks.CLAY
        place(floor)
        assertFalse(floor in tracked.visible)
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun blocks() {
            SharedConstants.tryDetectVersion()
            Bootstrap.bootStrap()
        }
    }
}
