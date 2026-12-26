package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TileRingTest {
    /** Map color id to RGB: id 1 is pure gray, so the light can be read off a channel. */
    private val palette = IntArray(256).also { it[1] = 0x808080; it[Column.WATER_COLOR] = 0x4040FF }

    private fun flat(tile: MapTile, height: Int, color: Int = 1) {
        tile.columns.fill(Column.pack(height, color, Column.GROUND, 0))
    }

    @Test
    fun `slots wrap every 64 chunks`() {
        assertEquals(0, TileRing.slot(0, 0))
        assertEquals(1, TileRing.slot(1, 0))
        assertEquals(64, TileRing.slot(0, 1))
        assertEquals(63 * 64 + 63, TileRing.slot(-1, -1))
        assertEquals(TileRing.slot(3, 7), TileRing.slot(3 + 64, 7 - 128))
    }

    @Test
    fun `a chunk 64 chunks away takes the slot over`() {
        val ring = TileRing()
        val tile = ring.claim(5, 5)
        assertSame(tile, ring.get(5, 5))
        assertSame(tile, ring.claim(5, 5))
        assertNull(ring.get(69, 5))
        val other = ring.claim(69, 5)
        assertNull(ring.get(5, 5))
        assertSame(other, ring.get(69, 5))
        assertEquals(1, ring.size)
    }

    @Test
    fun `a changed tile is drawn again with its eastern and southern neighbors`() {
        val ring = TileRing()
        for (x in 0..2) for (z in 0..2) ring.claim(x, z)
        ring.changed(1, 1)
        val out = ArrayList<MapTile>()
        ring.takeChanged(10, out)
        assertEquals(setOf(1 to 1, 2 to 1, 1 to 2), out.map { it.chunkX to it.chunkZ }.toSet())
        assertFalse(ring.hasChanges())
    }

    @Test
    fun `changes are taken a bounded number at a time`() {
        val ring = TileRing()
        for (x in 0 until 10) {
            ring.claim(x * 2, 0)
            ring.changed(x * 2, 0)
        }
        val out = ArrayList<MapTile>()
        ring.takeChanged(4, out)
        assertEquals(4, out.size)
        assertTrue(ring.hasChanges())
        out.clear()
        ring.takeChanged(100, out)
        assertEquals(6, out.size)
        assertFalse(ring.hasChanges())
    }

    @Test
    fun `a chunk the ring does not hold is not marked`() {
        val ring = TileRing()
        ring.changed(3, 3)
        assertFalse(ring.hasChanges())
    }

    @Test
    fun `columns are found by block position, west and north of zero too`() {
        val ring = TileRing()
        val tile = ring.claim(-1, -1)
        tile.columns[15 * 16 + 15] = Column.pack(70, 1, Column.GROUND, 0)
        assertEquals(70, Column.height(ring.column(-1, -1)!!))
        assertNull(ring.column(0, 0))
    }

    @Test
    fun `edges are shaded against the neighboring tile`() {
        val ring = TileRing()
        flat(ring.claim(0, 0), 64)
        val east = ring.claim(1, 0)
        flat(east, 66)
        val out = IntArray(256)
        ring.pixels(east, palette, out)
        // Its western edge rises two blocks from the tile beside it; the rest is flat.
        assertEquals(MapShading.tag(MapShading.shade(0x808080, 248), 1, 0), out[0])
        assertEquals(MapShading.tag(MapShading.shade(0x808080, 220), 1, 0), out[1])
    }

    @Test
    fun `an edge with nothing beside it reads as flat`() {
        val ring = TileRing()
        ring.claim(0, 0)
        val east = ring.claim(1, 0)
        flat(east, 66)
        val out = IntArray(256)
        ring.pixels(east, palette, out)
        assertEquals(MapShading.tag(MapShading.shade(0x808080, 220), 1, 0), out[0])
    }

    @Test
    fun `empty columns stay see-through and the rest carry the tag`() {
        val ring = TileRing()
        val tile = ring.claim(64, -1)
        flat(tile, 64)
        tile.columns[5] = Column.EMPTY
        val out = IntArray(256)
        ring.pixels(tile, palette, out)
        assertEquals(0, out[5])
        assertTrue(MapShading.shows(out[6], 64 * 16 + 6, -16))
        assertFalse(MapShading.shows(out[6], 6, -16))
    }

    @Test
    fun `clearing forgets every tile`() {
        val ring = TileRing()
        ring.claim(1, 1)
        ring.changed(1, 1)
        ring.clear()
        assertNull(ring.get(1, 1))
        assertEquals(0, ring.size)
        assertFalse(ring.hasChanges())
    }
}
