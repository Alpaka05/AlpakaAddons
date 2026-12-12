package net.alpaka.addons.features.rpghud

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ClusterLayoutTest {

    private fun lay(
        width: Int = 427, height: Int = 240, hotbar: Boolean = true, inventory: Boolean = true,
        armor: Boolean = true, pet: Boolean = true,
    ) = ClusterLayout.lay(width, height, hotbar, inventory, armor, pet)

    @Test
    fun `the hotbar's items stay where vanilla draws them`() {
        for (width in intArrayOf(427, 480, 640, 961)) {
            val placed = lay(width = width)
            // Vanilla: guiWidth / 2 - 90 + slot * 20 + 2, and guiHeight - 16 - 3.
            assertEquals(width / 2 - 88, placed.itemsX)
            assertEquals(240 - 19, placed.hotbarY)
        }
    }

    @Test
    fun `the inventory's rows continue the hotbar's grid upward`() {
        val placed = lay()
        assertEquals(placed.hotbarY - 3 * ClusterLayout.PITCH, placed.gridY)
        val panel = placed.panel!!
        assertEquals(240, panel.y1)
        assertEquals(placed.gridY - ClusterLayout.INSET, panel.y0)
        assertEquals(ClusterLayout.HOTBAR_WIDTH, panel.width)
        // The line between the rows and the hotbar is where vanilla's hotbar begins.
        assertEquals(240 - ClusterLayout.HOTBAR_HEIGHT, placed.divider)
    }

    @Test
    fun `the armor stands next to the rows it belongs to`() {
        val placed = lay()
        for (i in 0 until 3) assertEquals(placed.gridY + i * ClusterLayout.PITCH, placed.armorY[i], "armor $i")
        assertEquals(placed.hotbarY, placed.armorY[3])
        assertTrue(placed.armorX.all { it == placed.armorX[0] })
    }

    @Test
    fun `with the inventory the block is one rectangle with even gaps`() {
        val placed = lay()
        val panel = placed.panel!!
        val armor = placed.armor!!
        val pet = placed.pet!!
        assertEquals(panel.y0, armor.y0)
        assertEquals(panel.y1, armor.y1)
        assertEquals(placed.bars.y0, pet.y0)
        assertEquals(placed.bars.y1, pet.y1)
        assertEquals(armor.x0, pet.x0)
        assertEquals(armor.x1, pet.x1)
        assertEquals(ClusterLayout.GAP, armor.x0 - panel.x1)
        assertEquals(ClusterLayout.GAP, panel.y0 - placed.bars.y1)
        assertEquals(ClusterLayout.GAP, armor.y0 - pet.y1)
        assertEquals(ClusterLayout.BARS_HEIGHT, placed.bars.height)
    }

    @Test
    fun `without the inventory the bars come down onto the hotbar and the armor lies beside it`() {
        val placed = lay(inventory = false)
        val panel = placed.panel!!
        assertEquals(ClusterLayout.HOTBAR_HEIGHT, panel.height)
        assertEquals(-1, placed.gridY)
        assertEquals(-1, placed.divider)
        assertEquals(panel.y0 - ClusterLayout.GAP, placed.bars.y1)
        val armor = placed.armor!!
        assertEquals(panel.y0, armor.y0)
        assertEquals(panel.y1, armor.y1)
        assertTrue(placed.armorY.all { it == placed.hotbarY })
        for (i in 1 until 4) assertEquals(ClusterLayout.PITCH, placed.armorX[i] - placed.armorX[i - 1])
    }

    @Test
    fun `no two parts overlap in any combination`() {
        for (bits in 0 until 16) {
            val placed = lay(hotbar = bits and 1 != 0, inventory = bits and 2 != 0, armor = bits and 4 != 0, pet = bits and 8 != 0)
            val boxes = listOfNotNull(placed.panel, placed.bars, placed.armor, placed.pet)
            for (a in boxes.indices) for (b in a + 1 until boxes.size) {
                assertFalse(boxes[a].overlaps(boxes[b]), "combination $bits: part $a over part $b")
            }
        }
    }

    @Test
    fun `every item lies inside the panel of its slot`() {
        for (inventory in booleanArrayOf(true, false)) {
            val placed = lay(inventory = inventory)
            val armor = placed.armor!!
            for (i in 0 until 4) {
                assertTrue(placed.armorX[i] >= armor.x0 + ClusterLayout.INSET && placed.armorX[i] + 16 <= armor.x1 - ClusterLayout.INSET)
                assertTrue(placed.armorY[i] >= armor.y0 + ClusterLayout.INSET && placed.armorY[i] + 16 <= armor.y1 - ClusterLayout.INSET)
            }
            val pet = placed.pet!!
            assertEquals(pet.x0 + ClusterLayout.INSET, placed.petX)
            assertEquals(pet.y0 + ClusterLayout.INSET, placed.petY)
            assertEquals(pet.x1 - ClusterLayout.INSET, placed.petX + 16)
            assertEquals(pet.y1 - ClusterLayout.INSET, placed.petY + 16)
        }
    }

    @Test
    fun `vanilla's hotbar kept, the inventory is a panel of its own a gap above it`() {
        val placed = lay(hotbar = false)
        val panel = placed.panel!!
        // Vanilla's selection frame reaches a pixel above the hotbar; the panel stays clear of it.
        assertEquals(240 - ClusterLayout.HOTBAR_HEIGHT - ClusterLayout.GAP, panel.y1)
        assertEquals(ClusterLayout.INVENTORY_HEIGHT, panel.height)
        assertEquals(panel.y0 + ClusterLayout.INSET, placed.gridY)
        // The last row ends as far from the panel's edge as the first begins.
        assertEquals(panel.y1 - ClusterLayout.INSET, placed.gridY + 2 * ClusterLayout.PITCH + 16)
        assertEquals(-1, placed.divider)
        assertEquals(panel.y0 - ClusterLayout.GAP, placed.bars.y1)
        // The armor still stands next to its rows, and the boots next to the hotbar.
        val armor = placed.armor!!
        assertEquals(panel.y0, armor.y0)
        assertEquals(240, armor.y1)
        for (i in 0 until 3) assertEquals(placed.gridY + i * ClusterLayout.PITCH, placed.armorY[i], "armor $i")
        assertEquals(placed.hotbarY, placed.armorY[3])
        assertNull(lay(hotbar = false, inventory = false).panel)
    }

    @Test
    fun `the slots keep clear of what vanilla draws right of the hotbar`() {
        val right = 427 / 2 + 91
        for (inventory in booleanArrayOf(true, false)) {
            // Vanilla: the offhand slot's sprite is 29 wide from the hotbar's edge, the attack
            // indicator 18 wide and 6 away from it.
            val offhand = ClusterLayout.lay(427, 240, true, inventory, true, true, ClusterLayout.OFFHAND_WIDTH)
            assertTrue(offhand.armor!!.x0 >= right + 29)
            assertTrue(offhand.pet!!.x0 >= right + 29)
            val indicator = ClusterLayout.lay(427, 240, true, inventory, true, true, ClusterLayout.ATTACK_INDICATOR_WIDTH)
            assertTrue(indicator.armor!!.x0 >= right + 6 + 18)
            assertEquals(indicator.armor!!.x0 + ClusterLayout.INSET, indicator.armorX[0])
            // The bars and the panel do not move for it.
            assertEquals(lay(inventory = inventory).bars.x0, offhand.bars.x0)
            assertEquals(lay(inventory = inventory).panel!!.x1, offhand.panel!!.x1)
        }
    }

    @Test
    fun `a screen too narrow for the armor's row gets the column, and nothing leaves the screen`() {
        // 320 is the narrowest GUI vanilla allows; 384 with a left-handed player's offhand slot.
        for ((width, reserved) in listOf(320 to 0, 320 to ClusterLayout.OFFHAND_WIDTH, 384 to ClusterLayout.OFFHAND_WIDTH)) {
            for (inventory in booleanArrayOf(true, false)) for (hotbar in booleanArrayOf(true, false)) {
                val placed = ClusterLayout.lay(width, 240, hotbar, inventory, true, true, reserved)
                val armor = placed.armor!!
                val pet = placed.pet!!
                assertTrue(armor.x1 <= width, "armor at $width, $reserved")
                assertTrue(pet.x1 <= width, "pet at $width, $reserved")
                assertTrue(placed.armorX.all { it == armor.x0 + ClusterLayout.INSET })
                assertEquals(placed.hotbarY, placed.armorY[3])
                // The pet stands on the column, the block's gap above it.
                assertEquals(armor.y0 - ClusterLayout.GAP, pet.y1)
                assertFalse(armor.overlaps(pet))
                assertFalse(placed.bars.overlaps(armor))
                assertFalse(placed.bars.overlaps(pet))
            }
        }
        // Where the row fits it stays a row.
        val wide = ClusterLayout.lay(427, 240, true, false, true, true, ClusterLayout.OFFHAND_WIDTH)
        assertTrue(wide.armor!!.x1 <= 427)
        assertEquals(ClusterLayout.PITCH, wide.armorX[1] - wide.armorX[0])
    }

    @Test
    fun `the bars' place is as tall as the two rows of bars`() {
        assertEquals(RpgHud.TOP_HEIGHT + RpgHud.BAR_GAP + RpgHud.HEALTH_HEIGHT, ClusterLayout.BARS_HEIGHT)
        assertEquals(ClusterLayout.HOTBAR_WIDTH, RpgHud.WIDTH)
        assertEquals(RpgHud.WIDTH, RpgHud.MANA_X + RpgHud.HALF_WIDTH)
    }
}
