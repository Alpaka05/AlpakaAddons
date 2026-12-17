package net.alpaka.addons.features.minimap

import net.alpaka.addons.features.minimap.FakeColumn.Companion.dirt
import net.alpaka.addons.features.minimap.FakeColumn.Companion.flower
import net.alpaka.addons.features.minimap.FakeColumn.Companion.gemstone
import net.alpaka.addons.features.minimap.FakeColumn.Companion.glass
import net.alpaka.addons.features.minimap.FakeColumn.Companion.grass
import net.alpaka.addons.features.minimap.FakeColumn.Companion.lava
import net.alpaka.addons.features.minimap.FakeColumn.Companion.leaves
import net.alpaka.addons.features.minimap.FakeColumn.Companion.log
import net.alpaka.addons.features.minimap.FakeColumn.Companion.sand
import net.alpaka.addons.features.minimap.FakeColumn.Companion.stone
import net.alpaka.addons.features.minimap.FakeColumn.Companion.water
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ColumnTest {
    private fun assertColumn(column: Int, height: Int, color: Int, kind: Int, depth: Int = 0) {
        assertEquals(height, Column.height(column), "height")
        assertEquals(color, Column.color(column), "color")
        assertEquals(kind, Column.kind(column), "kind")
        assertEquals(depth, Column.depth(column), "depth")
    }

    @Test
    fun `packing keeps negative heights and the deepest water`() {
        assertColumn(Column.pack(-20, 11, Column.GROUND, 0), -20, 11, Column.GROUND)
        assertColumn(Column.pack(319, 255, Column.WATER, 63), 319, 255, Column.WATER, 63)
        // Deeper water is counted as the deepest, not wrapped back to shallow.
        assertEquals(Column.MAX_DEPTH, Column.depth(Column.pack(60, 12, Column.WATER, 200)))
        assertEquals(Column.VOID, Column.kind(Column.EMPTY))
    }

    // ------------------------------------------------------------------- from the sky

    @Test
    fun `from the sky the top block with a color shows`() {
        val column = FakeColumn().fill(0, 60, stone).fill(61, 63, dirt).set(64, grass)
        assertColumn(Column.surface(column, 100), 64, FakeColumn.GRASS, Column.GROUND)
    }

    @Test
    fun `glass is looked through, as on a vanilla map`() {
        val column = FakeColumn().fill(0, 64, stone).set(70, glass)
        assertColumn(Column.surface(column, 100), 64, FakeColumn.STONE, Column.GROUND)
    }

    @Test
    fun `water shows as water with its depth`() {
        val column = FakeColumn().fill(0, 59, sand).fill(60, 62, water)
        assertColumn(Column.surface(column, 100), 62, FakeColumn.WATER, Column.WATER, 3)
    }

    @Test
    fun `very deep water is counted to the deepest level`() {
        val column = FakeColumn().fill(1, 120, water).set(0, sand)
        assertColumn(Column.surface(column, 200), 120, FakeColumn.WATER, Column.WATER, Column.MAX_DEPTH)
    }

    @Test
    fun `lava shows in its own color`() {
        val column = FakeColumn().fill(0, 30, stone).fill(31, 32, lava)
        assertColumn(Column.surface(column, 100), 32, FakeColumn.FIRE, Column.GROUND)
    }

    @Test
    fun `a column of air over the void is empty`() {
        assertEquals(Column.EMPTY, Column.surface(FakeColumn(), 100))
        assertEquals(Column.EMPTY, Column.surface(FakeColumn(minY = -64), 100))
    }

    // ------------------------------------------------------------------- underground

    /** The player's feet; underground scans start two blocks above them, just over their head. */
    private val feet = 100
    private val top = feet + 2

    @Test
    fun `a tunnel shows its floor under the ceiling`() {
        val column = FakeColumn().fill(0, feet - 1, stone).fill(top, top + 40, stone)
        assertColumn(Column.underground(column, top), feet - 1, FakeColumn.STONE, Column.GROUND)
    }

    @Test
    fun `a wall is plain rock, whatever is inside it`() {
        val column = FakeColumn().fill(0, 200, stone).fill(feet - 3, top + 3, gemstone)
        assertColumn(Column.underground(column, top), top, Column.STONE_COLOR, Column.ROCK)
    }

    @Test
    fun `a cave under a wall does not show through it`() {
        val column = FakeColumn().fill(0, 79, stone).fill(feet - 1, top + 30, stone)
        assertColumn(Column.underground(column, top), top, Column.STONE_COLOR, Column.ROCK)
    }

    @Test
    fun `a step up at the player's level shows as floor`() {
        val oneUp = FakeColumn().fill(0, feet, stone)
        assertColumn(Column.underground(oneUp, top), feet, FakeColumn.STONE, Column.GROUND)
        val twoUp = FakeColumn().fill(0, feet + 1, stone)
        assertColumn(Column.underground(twoUp, top), feet + 1, FakeColumn.STONE, Column.GROUND)
    }

    @Test
    fun `a pit shows its bottom, a bottomless one nothing`() {
        val pit = FakeColumn().fill(0, 79, stone)
        assertColumn(Column.underground(pit, top), 79, FakeColumn.STONE, Column.GROUND)
        val bottomless = FakeColumn().fill(0, 10, stone)
        assertEquals(Column.EMPTY, Column.underground(bottomless, top))
    }

    @Test
    fun `plants and torches are walked through`() {
        val column = FakeColumn().fill(0, feet - 1, stone).set(feet, flower)
        assertColumn(Column.underground(column, top), feet - 1, FakeColumn.STONE, Column.GROUND)
    }

    @Test
    fun `a floor a map leaves out is drawn as stone`() {
        val column = FakeColumn().fill(0, feet - 2, stone).set(feet - 1, glass)
        assertColumn(Column.underground(column, top), feet - 1, Column.STONE_COLOR, Column.GROUND)
    }

    @Test
    fun `water at the player's level shows as water`() {
        val column = FakeColumn().fill(0, feet - 3, sand).fill(feet - 2, feet, water)
        assertColumn(Column.underground(column, top), feet, FakeColumn.WATER, Column.WATER, 3)
    }

    // ------------------------------------------------------------------- the roof

    @Test
    fun `a solid block above is a roof, leaves are not`() {
        assertFalse(Column.roofed(FakeColumn().fill(0, feet - 1, stone), feet + 1, 100))
        assertFalse(Column.roofed(FakeColumn().fill(feet + 4, feet + 7, leaves), feet + 1, 100))
        assertTrue(Column.roofed(FakeColumn().fill(feet + 4, feet + 7, leaves).set(feet + 20, log), feet + 1, 100))
        // Beyond the reach it does not count.
        assertFalse(Column.roofed(FakeColumn().set(feet + 20, log), feet + 1, 10))
    }
}
