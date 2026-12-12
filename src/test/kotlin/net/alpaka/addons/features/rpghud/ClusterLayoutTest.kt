package net.alpaka.addons.features.rpghud

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClusterLayoutTest {

    /** 960 by 540: a 1920x1080 screen at GUI scale 2. */
    private fun lay(
        width: Int = 960, height: Int = 540, hotbar: Boolean = true, inventory: Boolean = true, bars: Boolean = true,
        armor: Boolean = true, pet: Boolean = true, reserved: Int = 0,
    ) = ClusterLayout.lay(width, height, hotbar, inventory, bars, armor, pet, reserved)

    @Test
    fun `the hotbar's items stay where vanilla draws them`() {
        for (width in intArrayOf(427, 480, 640, 961)) {
            val placed = lay(width = width, height = 240)
            // Vanilla: guiWidth / 2 - 90 + slot * 20 + 2, and guiHeight - 16 - 3.
            assertEquals(width / 2 - 88, placed.itemsX)
            assertEquals(240 - 19, placed.hotbarY)
        }
    }

    @Test
    fun `one panel holds the bars, the rows and the hotbar`() {
        val placed = lay()
        val panel = placed.panel!!
        assertEquals(540, panel.y1)
        assertEquals(ClusterLayout.HOTBAR_WIDTH, panel.width)
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.ROWS_HEIGHT + ClusterLayout.HOTBAR_HEIGHT, panel.height)
        assertEquals(panel.y0, placed.barsY)
        assertEquals(panel.y0, placed.top)
        // The rows continue the hotbar's grid upward, right under the bars' part.
        assertEquals(placed.hotbarY - 3 * ClusterLayout.PITCH, placed.gridY)
        assertEquals(placed.barsY + ClusterLayout.BARS_HEIGHT + ClusterLayout.INSET, placed.gridY)
        // The line between the rows and the hotbar is where vanilla's hotbar begins.
        assertEquals(540 - ClusterLayout.HOTBAR_HEIGHT, placed.divider)
    }

    @Test
    fun `the bars' part is as tall as the two rows of bars with the inset above them`() {
        assertEquals(RpgHud.HEALTH_Y + RpgHud.BAR_HEIGHT, ClusterLayout.BARS_HEIGHT)
        assertEquals(ClusterLayout.INSET, RpgHud.TOP_Y)
        assertEquals(ClusterLayout.HOTBAR_WIDTH, RpgHud.WIDTH)
        // Experience and Mana share the upper row from inset to inset.
        assertEquals(ClusterLayout.INSET, RpgHud.BAR_X)
        assertEquals(RpgHud.WIDTH - ClusterLayout.INSET, RpgHud.MANA_X + RpgHud.HALF_WIDTH)
        assertEquals(RpgHud.WIDTH - 2 * ClusterLayout.INSET, RpgHud.BAR_WIDTH)
    }

    @Test
    fun `the pet and the armor stand in one column next to the rows they belong to`() {
        val placed = lay()
        val side = placed.side!!
        val panel = placed.panel!!
        for (i in 0 until 3) assertEquals(placed.gridY + i * ClusterLayout.PITCH, placed.armorY[i], "armor $i")
        assertEquals(placed.hotbarY, placed.armorY[3])
        // The pet beside the bars, an inset under the block's top edge.
        assertEquals(placed.barsY + ClusterLayout.INSET, placed.petY)
        assertTrue(placed.armorX.all { it == side.x0 + ClusterLayout.INSET })
        assertEquals(side.x0 + ClusterLayout.INSET, placed.petX)
        // As tall as the block, the block's gap beside it.
        assertEquals(panel.y0, side.y0)
        assertEquals(panel.y1, side.y1)
        assertEquals(ClusterLayout.GAP, side.x0 - panel.x1)
        assertEquals(ClusterLayout.SLOT, side.width)
    }

    @Test
    fun `without the inventory the bars lie on the hotbar and the slots in a row beside it`() {
        val placed = lay(inventory = false)
        val panel = placed.panel!!
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.HOTBAR_HEIGHT, panel.height)
        assertEquals(-1, placed.gridY)
        assertEquals(-1, placed.divider)
        val side = placed.side!!
        assertEquals(540 - ClusterLayout.HOTBAR_HEIGHT, side.y0)
        assertEquals(540, side.y1)
        assertEquals(placed.hotbarY, placed.petY)
        assertTrue(placed.armorY.all { it == placed.hotbarY })
        // The pet first, then head to feet, a slot apart.
        assertEquals(side.x0 + ClusterLayout.INSET, placed.petX)
        assertEquals(ClusterLayout.PITCH, placed.armorX[0] - placed.petX)
        for (i in 1 until 4) assertEquals(ClusterLayout.PITCH, placed.armorX[i] - placed.armorX[i - 1])
        assertEquals(side.x1 - ClusterLayout.INSET, placed.armorX[3] + 16)
    }

    @Test
    fun `bars placed freely leave the panel to the rows and the hotbar`() {
        val placed = lay(bars = false)
        assertEquals(-1, placed.barsY)
        val panel = placed.panel!!
        assertEquals(ClusterLayout.ROWS_HEIGHT + ClusterLayout.HOTBAR_HEIGHT, panel.height)
        assertEquals(panel.y0 + ClusterLayout.INSET, placed.gridY)
        // The pet keeps its slot on top of the armor.
        assertEquals(placed.armorY[0] - ClusterLayout.BARS_HEIGHT, placed.petY)
        val bare = lay(bars = false, inventory = false)
        assertEquals(ClusterLayout.HOTBAR_HEIGHT, bare.panel!!.height)
    }

    @Test
    fun `vanilla's hotbar kept, the panel ends a gap above it with an inset of its own`() {
        val placed = lay(hotbar = false)
        val panel = placed.panel!!
        // Vanilla's selection frame reaches a pixel above the hotbar; the panel stays clear of it.
        assertEquals(540 - ClusterLayout.HOTBAR_HEIGHT - ClusterLayout.GAP, panel.y1)
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.INVENTORY_HEIGHT, panel.height)
        // The last row ends as far from the panel's edge as the first item of a row from its side.
        assertEquals(panel.y1 - ClusterLayout.INSET, placed.gridY + 2 * ClusterLayout.PITCH + 16)
        assertEquals(-1, placed.divider)
        // The armor still stands next to its rows, and the boots next to the hotbar.
        for (i in 0 until 3) assertEquals(placed.gridY + i * ClusterLayout.PITCH, placed.armorY[i], "armor $i")
        assertEquals(placed.hotbarY, placed.armorY[3])

        val barsOnly = lay(hotbar = false, inventory = false)
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.INSET, barsOnly.panel!!.height)
        assertEquals(540 - ClusterLayout.HOTBAR_HEIGHT - ClusterLayout.GAP, barsOnly.panel!!.y1)

        val nothing = lay(hotbar = false, inventory = false, bars = false)
        assertNull(nothing.panel)
        assertEquals(540 - ClusterLayout.HOTBAR_HEIGHT, nothing.top)
    }

    @Test
    fun `no two parts overlap and nothing leaves the screen in any combination`() {
        for (width in intArrayOf(320, 384, 427, 640, 960)) for (reserved in intArrayOf(0, 24, 29)) for (bits in 0 until 32) {
            val placed = ClusterLayout.lay(
                width, 240, bits and 1 != 0, bits and 2 != 0, bits and 4 != 0, bits and 8 != 0, bits and 16 != 0, reserved,
            )
            // The card with a held item and three lines, as the column where the block is tall enough.
            val content = if (placed.infoColumn) ClusterLayout.columnHeight(4) else ClusterLayout.stripHeight(placed.infoBase, 3)
            val boxes = listOfNotNull(placed.panel, placed.side, placed.info(content, placed.infoColumn))
            for (a in boxes.indices) for (b in a + 1 until boxes.size) {
                assertFalse(boxes[a].overlaps(boxes[b]), "$width, $reserved, $bits: part $a over part $b")
            }
            for (box in boxes) {
                assertTrue(box.x0 >= 0 && box.x1 <= width && box.y0 >= 0 && box.y1 <= 240, "$width, $reserved, $bits: off screen")
            }
        }
    }

    @Test
    fun `every item lies inside the panel of its slot`() {
        for (width in intArrayOf(320, 960)) for (inventory in booleanArrayOf(true, false)) for (bars in booleanArrayOf(true, false)) {
            val placed = lay(width = width, inventory = inventory, bars = bars)
            val side = placed.side!!
            val xs = placed.armorX.toList() + placed.petX
            val ys = placed.armorY.toList() + placed.petY
            for (i in xs.indices) {
                assertTrue(xs[i] >= side.x0 + ClusterLayout.INSET && xs[i] + 16 <= side.x1 - ClusterLayout.INSET, "x of $i")
                assertTrue(ys[i] >= side.y0 + ClusterLayout.INSET && ys[i] + 16 <= side.y1 - ClusterLayout.INSET, "y of $i")
            }
            // No two slots on one place.
            assertEquals(xs.size, xs.indices.map { xs[it] to ys[it] }.toSet().size)
        }
    }

    @Test
    fun `the slots keep clear of what vanilla draws right of the hotbar`() {
        val right = 960 / 2 + 91
        for (inventory in booleanArrayOf(true, false)) {
            // Vanilla: the offhand slot's sprite is 29 wide from the hotbar's edge, the attack
            // indicator 18 wide and 6 away from it.
            val offhand = lay(inventory = inventory, reserved = ClusterLayout.OFFHAND_WIDTH)
            assertTrue(offhand.side!!.x0 >= right + 29)
            val indicator = lay(inventory = inventory, reserved = ClusterLayout.ATTACK_INDICATOR_WIDTH)
            assertTrue(indicator.side!!.x0 >= right + 6 + 18)
            // The panel does not move for it.
            assertEquals(lay(inventory = inventory).panel!!.x1, offhand.panel!!.x1)
        }
    }

    @Test
    fun `a screen too narrow for the row of slots gets the column`() {
        // 320 is the narrowest GUI vanilla allows.
        val placed = lay(width = 320, height = 240, inventory = false)
        val side = placed.side!!
        assertEquals(ClusterLayout.SLOT, side.width)
        assertTrue(side.x1 <= 320)
        assertEquals(placed.hotbarY, placed.armorY[3])
        for (i in 0 until 3) assertEquals(ClusterLayout.PITCH, placed.armorY[i + 1] - placed.armorY[i])
        assertEquals(placed.armorY[0] - ClusterLayout.PITCH, placed.petY)
        // Only the pet: one slot always fits.
        val pet = lay(width = 320, height = 240, inventory = false, armor = false)
        assertEquals(pet.hotbarY, pet.petY)
        assertEquals(-1, lay(pet = false).petX)
        assertNull(lay(pet = false, armor = false).side)
    }

    @Test
    fun `beside a block with everything on it the card is a column as tall as the block`() {
        val placed = lay()
        assertFalse(placed.infoAbove)
        assertTrue(placed.infoColumn)
        assertEquals(placed.side!!.x1 + ClusterLayout.GAP, placed.infoX)
        assertEquals(ClusterLayout.INFO_WIDTH, placed.infoWidth)
        // The frame is the block's height whatever stands in it: nothing in it moves for a line.
        for (rows in 0..6) {
            val card = placed.info(ClusterLayout.columnHeight(rows), true)
            assertEquals(placed.top, card.y0, "$rows rows")
            assertEquals(540, card.y1, "$rows rows")
        }
        // A name of two lines and four more.
        assertEquals(6, ClusterLayout.columnRows(placed.info(0, true).height))
        assertEquals(placed.info(0, true).height, placed.infoFrame)
        assertEquals(0, ClusterLayout.columnOver(placed.infoFrame, 6))
        // More lines than it holds go above the picture: the card grows upward by a line for each,
        // and its frame, measured from the bottom, stays where it is.
        assertEquals(2, ClusterLayout.columnOver(placed.infoFrame, 8))
        val tall = placed.info(placed.infoFrame + 2 * ClusterLayout.INFO_LINE, true)
        assertEquals(540, tall.y1)
        assertEquals(placed.top - 2 * ClusterLayout.INFO_LINE, tall.y0)
        assertEquals(placed.top, tall.y1 - placed.infoFrame)
        // Without the slots it stands beside the hotbar.
        assertEquals(lay(pet = false, armor = false).panel!!.x1 + ClusterLayout.GAP, lay(pet = false, armor = false).infoX)
        // Over a kept vanilla hotbar the block stands higher, and the column reaches down beside the hotbar.
        val kept = lay(hotbar = false)
        assertTrue(kept.infoColumn)
        assertEquals(kept.top, kept.info(0, true).y0)
        assertEquals(540, kept.info(0, true).y1)
    }

    @Test
    fun `beside a low block the card is a strip on the screen's bottom that grows upward`() {
        // Beside the bars on the hotbar the picture's row is as tall as the two, so they end on one line.
        val low = lay(inventory = false)
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.HOTBAR_HEIGHT, low.infoBase)
        assertEquals(low.top, low.info(ClusterLayout.stripHeight(low.infoBase, 0), false).y0)
        // So it is beside the bars over a kept vanilla hotbar, the gap between the two included.
        val kept = lay(hotbar = false, inventory = false)
        assertEquals(540 - kept.top, kept.infoBase)
        // Beside a block lower or much taller than the picture it is the picture's own height.
        assertEquals(ClusterLayout.INFO_BASE_HEIGHT, lay(inventory = false, bars = false).infoBase)
        assertEquals(ClusterLayout.INFO_BASE_HEIGHT, lay(bars = false).infoBase)
        for (placed in listOf(lay(inventory = false), lay(bars = false), kept)) {
            assertFalse(placed.infoAbove)
            assertFalse(placed.infoColumn)
            val bare = placed.info(ClusterLayout.stripHeight(placed.infoBase, 0), false)
            assertEquals(540, bare.y1)
            assertEquals(placed.infoBase, bare.height)
            // Lines go on top: the picture's row, at the bottom, stays where it is.
            val more = placed.info(ClusterLayout.stripHeight(placed.infoBase, 4), false)
            assertEquals(540, more.y1)
            assertEquals(bare.x0, more.x0)
            assertTrue(more.y0 < bare.y0)
        }
    }

    @Test
    fun `a screen without room beside the block has the card above it, as wide as the block`() {
        val placed = lay(width = 427, height = 240)
        assertTrue(placed.infoAbove)
        assertFalse(placed.infoColumn)
        val panel = placed.panel!!
        val card = placed.info(ClusterLayout.stripHeight(placed.infoBase, 0), false)
        assertEquals(panel.x0, card.x0)
        assertEquals(panel.x1, card.x1)
        assertEquals(placed.top - ClusterLayout.GAP, card.y1)
        assertEquals(ClusterLayout.INFO_BASE_HEIGHT, card.height)
        // It stands on the block and grows upward from there.
        assertEquals(card.y1, placed.info(ClusterLayout.stripHeight(placed.infoBase, 3), false).y1)
        // 640 wide - 1920x1080 at GUI scale 3 - has room beside the block only with the column of slots.
        assertFalse(lay(width = 640, height = 360).infoAbove)
        assertTrue(lay(width = 640, height = 360, inventory = false).infoAbove)
    }

    @Test
    fun `a message of several lines is not split between the name's side and the picture's`() {
        val frame = ClusterLayout.INFO_COLUMN_HEIGHT
        // One line a message: six rows fit, the seventh goes above the picture.
        assertEquals(5, ClusterLayout.columnUnder(frame, 10, 1, 5) { it })
        assertEquals(5, ClusterLayout.columnUnder(frame, 10, 1, 6) { it })
        assertEquals(4, ClusterLayout.columnUnder(frame, 10, 2, 5) { it })
        // The last message has two lines and only its first would fit: both go above.
        val wrapped = intArrayOf(0, 1, 2, 3, 4, 4)
        assertEquals(4, ClusterLayout.columnUnder(frame, 10, 1, 6) { wrapped[it] })
        // A message that fits whole stays under the name.
        val early = intArrayOf(0, 1, 1, 2, 3, 4)
        assertEquals(5, ClusterLayout.columnUnder(frame, 10, 1, 6) { early[it] })
        // Without the room above for the whole message it is split after all: nothing is left out.
        assertEquals(5, ClusterLayout.columnUnder(frame, 1, 1, 6) { wrapped[it] })
        // Never more above the picture than there is room for, given no more lines than fit.
        val placed = lay(height = 240)
        val most = placed.infoLines(true, 2, 0)
        assertTrue(most - ClusterLayout.columnUnder(placed.infoFrame, placed.infoSpare, 2, most) { it / 3 } <= placed.infoSpare)
    }

    @Test
    fun `the card never holds more lines than fit under the screen's top`() {
        // 320 by 240 is the smallest GUI vanilla allows.
        for (width in intArrayOf(320, 640, 960)) for (bits in 0 until 8) {
            val placed = ClusterLayout.lay(width, 240, bits and 1 != 0, bits and 2 != 0, bits and 4 != 0, true, true)
            for (base in intArrayOf(0, placed.infoBase)) {
                val lines = placed.infoLines(false, 0, base)
                assertTrue(lines > 0, "$width, $bits, $base")
                assertTrue(placed.info(ClusterLayout.stripHeight(base, lines), false).y0 >= 0, "$width, $bits, $base")
                assertTrue(placed.info(ClusterLayout.stripHeight(base, lines + 1), false).y0 < ClusterLayout.GAP, "$width, $bits, $base: one more would fit")
            }
            if (placed.infoColumn) for (name in 0..2) {
                val lines = placed.infoLines(true, name, 0)
                assertTrue(lines >= ClusterLayout.columnRows(ClusterLayout.INFO_COLUMN_HEIGHT) - name)
                val over = ClusterLayout.columnOver(placed.infoFrame, name + lines)
                assertTrue(placed.info(placed.infoFrame + over * ClusterLayout.INFO_LINE, true).y0 >= ClusterLayout.GAP, "$width, $bits, $name")
                val more = ClusterLayout.columnOver(placed.infoFrame, name + lines + 1)
                assertTrue(placed.info(placed.infoFrame + more * ClusterLayout.INFO_LINE, true).y0 < ClusterLayout.GAP, "$width, $bits, $name: one more would fit")
            }
        }
        // Where there is room, far more than a card ever has.
        assertTrue(lay().infoLines(true, 2, 0) > 20)
    }

    @Test
    fun `the card's heights add up from its parts`() {
        // The column: the picture under the top edge, a gap, the lines and the inset; six lines fit the full block.
        assertEquals(
            ClusterLayout.INFO_COLUMN_TOP + ClusterLayout.INFO_PICTURE + ClusterLayout.INFO_COLUMN_GAP + 6 * ClusterLayout.INFO_LINE - 1 + ClusterLayout.INSET,
            ClusterLayout.columnHeight(6),
        )
        assertTrue(ClusterLayout.columnHeight(6) <= ClusterLayout.INFO_COLUMN_HEIGHT)
        assertTrue(ClusterLayout.columnHeight(7) > ClusterLayout.INFO_COLUMN_HEIGHT)
        assertEquals(ClusterLayout.BARS_HEIGHT + ClusterLayout.ROWS_HEIGHT + ClusterLayout.HOTBAR_HEIGHT, ClusterLayout.INFO_COLUMN_HEIGHT)
        assertEquals(0, ClusterLayout.columnRows(ClusterLayout.columnHeight(0)))
        assertEquals(3, ClusterLayout.columnRows(ClusterLayout.columnHeight(3) + 9))
        // The strip: nothing without a picture or a line, the picture's row alone, lines over it.
        val base = ClusterLayout.INFO_BASE_HEIGHT
        assertEquals(ClusterLayout.INFO_PICTURE + 2 * ClusterLayout.INSET, base)
        assertEquals(0, ClusterLayout.stripHeight(0, 0))
        assertEquals(base, ClusterLayout.stripHeight(base, 0))
        assertEquals(ClusterLayout.INFO_LINE, ClusterLayout.stripHeight(base, 3) - ClusterLayout.stripHeight(base, 2))
        assertEquals(ClusterLayout.INFO_LINE, ClusterLayout.stripHeight(0, 3) - ClusterLayout.stripHeight(0, 2))
        assertTrue(ClusterLayout.stripHeight(0, 1) > ClusterLayout.INFO_LINE)
        // The picture is an item at a whole multiple of its size.
        assertEquals(0, ClusterLayout.INFO_PICTURE % 16)
        // The text is as wide as the card without its padding, the name as what the picture leaves.
        val beside = lay(inventory = false)
        assertEquals(ClusterLayout.INFO_WIDTH - 2 * ClusterLayout.INFO_PAD, beside.infoTextWidth)
        assertEquals(
            ClusterLayout.INFO_WIDTH,
            ClusterLayout.INSET + ClusterLayout.INFO_PICTURE + ClusterLayout.INFO_TEXT_GAP + beside.infoNameWidth + ClusterLayout.INFO_PAD,
        )
    }
}
