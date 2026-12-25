package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.MenuAnimations.Mode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import javax.imageio.ImageIO

class MapSheetTest {
    private fun resource(path: String) = MapSheetTest::class.java.getResourceAsStream("/assets/alpaka/$path")

    @Test
    fun `the map unrolls from the middle to the sides and stays open`() {
        assertEquals(0f, MapSheet.unrolled(1000, 1000, Mode.SMOOTH))
        var last = 0f
        for (ms in 0L..600L step 20) {
            val now = MapSheet.unrolled(1000, 1000 + ms, Mode.SMOOTH)
            assertTrue(now >= last)
            last = now
        }
        assertEquals(1f, last)
        assertEquals(1f, MapSheet.unrolled(1000, 1000, Mode.OFF))
        val l = MapSheet.Layout(640, 400)
        assertEquals((l.right - l.left) / 2f, MapSheet.rollAt(l, 1f))
        assertTrue(MapSheet.rollAt(l, 0f) > 0f)
    }

    @Test
    fun `everything has its place on the map at any screen size`() {
        for ((w, h) in listOf(320 to 240, 427 to 240, 640 to 360, 640 to 400, 960 to 540, 1920 to 1080)) {
            val l = MapSheet.Layout(w, h)
            assertTrue(l.left >= 0 && l.top >= 0 && l.right <= w && l.bottom <= h, "$w x $h")
            assertTrue(l.onMap(l.originX.toDouble(), l.originY.toDouble()))
            // Six stamps, and under them the scale.
            assertTrue(l.stampY(5) + MapSheet.STAMP <= l.mapY + l.mapH - 6 - MapSheet.LABEL_H, "$w x $h")
            assertTrue(l.roseY - MapSheet.ROSE / 2 > l.stampY(0) + MapSheet.STAMP, "$w x $h")
            assertTrue(l.lineY + 10 <= l.bottom, "$w x $h")
        }
    }

    @Test
    fun `the scale's bar has a round length that fits`() {
        assertEquals(20, MapSheet.barBlocks(2f, 70))
        assertEquals(200, MapSheet.barBlocks(0.25f, 70))
        assertEquals(5, MapSheet.barBlocks(12f, 70))
        assertEquals(2, MapSheet.barBlocks(100f, 70))
    }

    @Test
    fun `the icons' picture has one cell for each of them`() {
        val icons = resource("textures/gui/map_icons.png")!!.use(ImageIO::read)
        assertEquals(48, icons.height)
        assertEquals(48 * MapSheet.Icon.entries.size, icons.width)
        val rose = resource("textures/gui/map_rose.png")!!.use(ImageIO::read)
        assertEquals(192, rose.width)
        for (scale in 2..4) for (font in listOf("map_text", "map_title")) assertNotNull(resource("font/${font}_s$scale.json"))
    }
}
