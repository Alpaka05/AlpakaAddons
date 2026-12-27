package net.alpaka.addons.features.blaze

import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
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

    @Test
    fun `a floor block turning into clay is a pit`() {
        val world = World()
        for (block in listOf(Blocks.STONE_BRICKS, Blocks.WARPED_NYLIUM, Blocks.STONE_BRICK_SLAB)) {
            world[floor] = block
            assertTrue(FirePitFeature.replacesFloor(world, floor), block.toString())
        }
        world[floor] = Blocks.CLAY
        assertTrue(FirePitFeature.staysPit(world, floor))
    }

    @Test
    fun `flames over a pit do not end it`() {
        val world = World()
        world[floor] = Blocks.CLAY
        world[floor.above()] = Blocks.FIRE
        assertTrue(FirePitFeature.staysPit(world, floor))
    }

    @Test
    fun `clay that appears where nothing solid was is a pillar`() {
        val world = World()
        world[floor] = Blocks.STONE_BRICKS
        assertFalse(FirePitFeature.replacesFloor(world, floor.above()))
        world[floor.above()] = Blocks.FIRE
        assertFalse(FirePitFeature.replacesFloor(world, floor.above()))
    }

    @Test
    fun `the foot of a pillar set into the floor is no pit`() {
        val world = World()
        world[floor] = Blocks.CLAY
        world[floor.above()] = Blocks.CLAY
        assertFalse(FirePitFeature.staysPit(world, floor))
    }

    @Test
    fun `clay that was there before is no pit`() {
        val world = World()
        world[floor] = Blocks.CLAY
        assertFalse(FirePitFeature.replacesFloor(world, floor))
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
