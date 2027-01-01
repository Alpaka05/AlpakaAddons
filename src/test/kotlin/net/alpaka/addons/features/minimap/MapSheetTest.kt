package net.alpaka.addons.features.minimap

import net.alpaka.addons.client.gui.MenuAnimations.Mode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MapSheetTest {
    @Test
    fun `the paper comes up and then the island appears on it`() {
        assertEquals(1f, MapSheet.below(1000, 1000, Mode.SMOOTH))
        assertEquals(0f, MapSheet.revealed(1000, 1000, Mode.SMOOTH))
        var below = 1f
        var revealed = 0f
        for (ms in 0L..600L step 20) {
            val nowBelow = MapSheet.below(1000, 1000 + ms, Mode.SMOOTH)
            val nowRevealed = MapSheet.revealed(1000, 1000 + ms, Mode.SMOOTH)
            assertTrue(nowBelow <= below && nowRevealed >= revealed)
            below = nowBelow
            revealed = nowRevealed
        }
        assertEquals(0f, below)
        assertEquals(1f, revealed)
        assertEquals(0f, MapSheet.below(1000, 1000, Mode.OFF))
        assertEquals(1f, MapSheet.revealed(1000, 1000, Mode.OFF))
    }

    @Test
    fun `everything has its place on the map at any screen size`() {
        for ((w, h) in listOf(320 to 240, 427 to 240, 640 to 360, 640 to 400, 853 to 533, 960 to 540, 1920 to 1080)) {
            val l = MapSheet.Layout(w, h)
            assertTrue(l.left >= 0 && l.top >= 0 && l.right <= w && l.bottom <= h, "$w x $h")
            assertTrue(l.onMap(l.originX.toDouble(), l.originY.toDouble()))
            // The map lies on whole pixels of the paper.
            for (length in listOf(l.right - l.left, l.bottom - l.top, l.mapX - l.left, l.mapY - l.top, l.mapW, l.mapH)) assertEquals(0, length % 2, "$w x $h")
            // Six buttons beside the map, on the paper.
            assertTrue(l.buttonX + MapSheet.BUTTON < l.mapX && l.buttonY(5) + MapSheet.BUTTON <= l.mapY + l.mapH, "$w x $h")
            assertTrue(l.compassY > l.mapY && l.closeY + MapSheet.BUTTON <= l.mapY, "$w x $h")
            assertTrue(l.lineY + 9 <= l.bottom - 6, "$w x $h")
            // The name never runs into the search.
            for (name in listOf(20, 100, l.fieldX - 8 - l.mapX)) {
                val x = MapSheet.titleX(l, name)
                assertTrue(x >= l.mapX && x + name <= l.fieldX - 8, "$w x $h, $name")
            }
        }
    }

    @Test
    fun `the paper's edges repeat without gaps, and its corners stay`() {
        for (length in listOf(30, 64, 65, 106, 203, 950)) {
            val spans = MapSheet.spans(length)
            var at = 0
            for (i in spans.indices step 3) {
                assertEquals(at, spans[i])
                assertTrue(spans[i + 1] >= 0 && spans[i + 1] + spans[i + 2] <= 64)
                at += spans[i + 2]
            }
            assertEquals(length, at)
            assertEquals(0, spans[1])
            assertEquals(64, spans[spans.size - 2] + spans[spans.size - 1])
        }
    }

    @Test
    fun `the compass points north however the map is turned`() {
        // Its pictures go round clockwise from straight down.
        assertEquals(16, MapSheet.needle(0f))
        val quarter = (Math.PI / 2).toFloat()
        // Turned so that north is to the left.
        assertEquals(8, MapSheet.needle(quarter))
        assertEquals(24, MapSheet.needle(-quarter))
        assertEquals(0, MapSheet.needle(2 * quarter))
        assertEquals(16, MapSheet.needle(4 * quarter))
        assertEquals(17, MapSheet.needle(-quarter / 8))
    }

    @Test
    fun `the scale's bar has a round length that fits`() {
        assertEquals(20, MapSheet.barBlocks(2f, 70))
        assertEquals(200, MapSheet.barBlocks(0.25f, 70))
        assertEquals(5, MapSheet.barBlocks(12f, 70))
        assertEquals(2, MapSheet.barBlocks(100f, 70))
    }

    @Test
    fun `the game has every picture the map is made of`() {
        val pictures = MapSheet.Mark.entries.map { it.picture.path } + listOf("textures/map/map_background.png",
            "textures/entity/villager/villager.png", "textures/item/compass_00.png", "textures/item/compass_31.png") +
            listOf("container/slot_highlight_back", "container/slot_highlight_front", "icon/checkmark", "icon/search",
                "widget/text_field", "widget/text_field_highlighted", "widget/scroller").map { "textures/gui/sprites/$it.png" }
        for (picture in pictures) assertNotNull(MapSheetTest::class.java.getResource("/assets/minecraft/$picture"), picture)
    }
}
