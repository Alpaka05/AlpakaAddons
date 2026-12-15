package net.alpaka.addons.features.playermodel

import net.alpaka.addons.features.playermodel.EquipmentText.Kind
import net.alpaka.addons.features.playermodel.EquipmentText.Menu
import net.alpaka.addons.features.playermodel.EquipmentText.SlotView
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Titles, lines and slots as SkyHanni's and Skyblocker's patterns record them. */
class EquipmentTextTest {

    private fun piece(name: String, type: String) = SlotView(name, listOf("§7Health: §a+20", "", "§6§lLEGENDARY $type"), false)
    private val pane = SlotView("Empty Equipment Slot", emptyList(), true)

    @Test
    fun menusByTitle() {
        assertEquals(Menu.STATS, EquipmentText.menu("Stats & Equipment"))
        assertEquals(Menu.STATS, EquipmentText.menu("Your Equipment and Stats"))
        assertEquals(Menu.LOADOUTS, EquipmentText.menu("(1/3) Loadouts"))
        assertEquals(Menu.LOADOUTS, EquipmentText.menu("Loadouts"))
        assertEquals(Menu.EQUIPMENT_SETS, EquipmentText.menu("(2/2) Equipment Sets"))
        assertNull(EquipmentText.menu("Wardrobe (1/2)"))
        assertNull(EquipmentText.menu("SkyBlock Menu"))
        assertEquals(2, EquipmentText.setsPage("(2/2) Equipment Sets"))
    }

    @Test
    fun kindFromTheTypeLine() {
        assertEquals(Kind.NECKLACE, EquipmentText.kind(listOf("§6§lLEGENDARY NECKLACE")))
        assertEquals(Kind.CLOAK, EquipmentText.kind(listOf("§5§lEPIC DUNGEON CLOAK")))
        assertEquals(Kind.GLOVES, EquipmentText.kind(listOf("RARE BRACELET")))
        assertEquals(Kind.GLOVES, EquipmentText.kind(listOf("§d§l§ka§r §d§lMYTHIC GLOVES §ka")))
        // A hint a menu added below the type line does not hide it.
        assertEquals(Kind.BELT, EquipmentText.kind(listOf("LEGENDARY BELT", "", "Click to unequip!")))
        assertNull(EquipmentText.kind(listOf("LEGENDARY SWORD")))
        assertNull(EquipmentText.kind(listOf("A necklace of pearls")))
    }

    @Test
    fun wornReadsPiecesAndEmptySlots() {
        val worn = EquipmentText.worn(listOf(piece("Molten Necklace", "NECKLACE"), pane, piece("Molten Belt", "BELT"),
            SlotView("Empty Gloves Slot", emptyList(), false)))
        assertArrayEquals(booleanArrayOf(true, false, true, false), worn)
        val placeholders = EquipmentText.worn(listOf(SlotView("Necklace Slot", emptyList(), false), pane, pane, pane))
        assertArrayEquals(booleanArrayOf(false, false, false, false), placeholders)
    }

    @Test
    fun wornWaitsForTheMenu() {
        assertNull(EquipmentText.worn(listOf(piece("Molten Necklace", "NECKLACE"), null, pane, pane)))
    }

    @Test
    fun wornRefusesAMovedMenu() {
        // A cloak in the necklace's slot: the layout is not the one known, so nothing is read.
        assertNull(EquipmentText.worn(listOf(piece("Molten Cloak", "CLOAK"), pane, pane, pane)))
    }

    @Test
    fun equippedSetColumn() {
        val buttons = (1..9).map { SlotView(if (it == 4) "Slot 4: Equipped" else "Slot $it: Ready", emptyList(), false) }
        assertEquals(3, EquipmentText.equippedColumn(buttons))
        val none = (1..9).map { SlotView("Slot $it: Ready", emptyList(), false) }
        assertEquals(-1, EquipmentText.equippedColumn(none))
        assertNull(EquipmentText.equippedColumn(List(9) { null }))
        assertEquals(1, EquipmentText.firstSetNumber(buttons))
        assertEquals(10, EquipmentText.firstSetNumber((10..18).map { SlotView("Slot $it: Empty", emptyList(), false) }))
        assertNull(EquipmentText.firstSetNumber(List(9) { null }))
    }

    @Test
    fun equipChat() {
        assertEquals("Snowy Gillsplash Cloak", EquipmentText.equippedName("You equipped a Snowy Gillsplash Cloak!"))
        assertNull(EquipmentText.equippedName("You equipped your Golden Dragon"))
        assertNull(EquipmentText.equippedName("[MVP+] Someone: You equipped a cloak!"))
    }

    @Test
    fun chatNameMatchesTheItem() {
        assertTrue(EquipmentText.sameName("Snowy Gillsplash Cloak", "Snowy Gillsplash Cloak"))
        assertTrue(EquipmentText.sameName("Withered Molten Necklace", "Withered Molten Necklace ✪✪✪"))
        assertFalse(EquipmentText.sameName("Molten Belt", "Molten Cloak"))
    }
}
