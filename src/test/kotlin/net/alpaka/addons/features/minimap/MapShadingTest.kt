package net.alpaka.addons.features.minimap

import net.minecraft.world.level.material.MapColor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapShadingTest {
    @Test
    fun `flat ground has vanilla's normal light`() {
        assertEquals(220, MapShading.slopeLight(64, 64, 64))
    }

    @Test
    fun `a slope facing the north-west is lighter and one turned away darker`() {
        assertEquals(248, MapShading.slopeLight(65, 64, 64))
        assertEquals(234, MapShading.slopeLight(65, 65, 64))
        assertEquals(192, MapShading.slopeLight(64, 65, 65))
    }

    @Test
    fun `cliffs stop at the brightest and darkest levels`() {
        assertEquals(255, MapShading.slopeLight(90, 60, 60))
        assertEquals(135, MapShading.slopeLight(60, 90, 90))
    }

    @Test
    fun `water darkens with depth down to a floor`() {
        assertEquals(255, MapShading.waterLight(1))
        assertEquals(246, MapShading.waterLight(2))
        assertEquals(210, MapShading.waterLight(6))
        assertEquals(170, MapShading.waterLight(30))
    }

    @Test
    fun `floors below the player fade, floors at their feet do not`() {
        // Standing at 100 means standing on a block at 99.
        assertEquals(255, MapShading.belowLight(99, 100))
        assertEquals(255, MapShading.belowLight(101, 100))
        assertEquals(225, MapShading.belowLight(94, 100))
        assertEquals(150, MapShading.belowLight(20, 100))
    }

    @Test
    fun `shading scales each channel and makes the pixel opaque`() {
        // Grass, 0x7FB238, at flat light.
        assertEquals(0xFF6D9930.toInt(), MapShading.shade(0x7FB238, 220))
        assertEquals(0xFF7FB238.toInt(), MapShading.shade(0x7FB238, 255))
    }

    @Test
    fun `an empty column stays see-through`() {
        assertEquals(0, MapShading.pixel(0x7FB238, Column.VOID, 0, 0, 0, 0, Column.SURFACE))
    }

    @Test
    fun `rock is dark whatever its neighbors and the player's height`() {
        val rock = MapShading.pixel(0x707070, Column.ROCK, 102, 50, 50, 0, 100)
        assertEquals(MapShading.shade(0x707070, MapShading.ROCK_LIGHT), rock)
    }

    @Test
    fun `underground a pit is darker than the floor the player stands on`() {
        val level = MapShading.pixel(0x707070, Column.GROUND, 99, 99, 99, 0, 100)
        val pit = MapShading.pixel(0x707070, Column.GROUND, 90, 90, 90, 0, 100)
        assertTrue(pit and 0xFF < level and 0xFF)
        // From the sky the same height is not faded.
        assertEquals(MapShading.shade(0x707070, 220), MapShading.pixel(0x707070, Column.GROUND, 90, 90, 90, 0, Column.SURFACE))
    }

    @Test
    fun `the tag keeps an empty column empty`() {
        assertEquals(0, MapShading.tag(0, 3, 4))
    }

    @Test
    fun `the tag names the chunk's place in the wrap`() {
        val near = MapShading.tag(0xFF336699.toInt(), 0, 0)
        assertEquals(0x80, near ushr 24)
        assertEquals(0x336699, near and 0xFFFFFF)
        // 64 chunks east is the next wrap in x; one chunk west of 0 is the last wrap.
        val far = MapShading.tag(0xFF336699.toInt(), 64, -1)
        assertEquals(0x80 or (1 shl 3) or 7, far ushr 24)
    }

    @Test
    fun `a texel shows only for the chunk it was written for`() {
        // Chunks -1 and 63 share the texture's last column of chunks.
        val pixel = MapShading.tag(0xFF336699.toInt(), -1, 5)
        assertTrue(MapShading.shows(pixel, -16, 80))
        assertTrue(MapShading.shows(pixel, -1, 95))
        assertFalse(MapShading.shows(pixel, 63 * 16, 80))
        assertFalse(MapShading.shows(pixel, -16, 80 + 64 * 16))
        assertFalse(MapShading.shows(0, 0, 0))
    }

    @Test
    fun `the color ids the scans rely on are vanilla's`() {
        assertEquals(MapColor.WATER.id, Column.WATER_COLOR)
        assertEquals(MapColor.STONE.id, Column.STONE_COLOR)
        assertEquals(MapColor.GRASS.id, FakeColumn.GRASS)
        assertEquals(MapColor.FIRE.id, FakeColumn.FIRE)
        assertEquals(MapColor.COLOR_PINK.id, FakeColumn.COLOR_PINK)
    }
}
