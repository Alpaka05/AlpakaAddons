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
    fun loadoutChat() {
        assertEquals("Loadout 7", EquipmentText.equippedLoadout("You equipped Loadout 7!"))
        assertEquals("fishing", EquipmentText.equippedLoadout("You equipped fishing!"))
        assertEquals("fishing", EquipmentText.equippedLoadout("You equipped fishing! (x2)"))
        assertEquals("FB FISHING", EquipmentText.equippedLoadout("You equipped FB FISHING!"))
        assertNull(EquipmentText.equippedLoadout("Loadout 8 needs to be customized before you can equip it!"))
        assertNull(EquipmentText.equippedLoadout("Autopet equipped your [Lvl 100] Jellyfish ✦! VIEW RULE"))
        assertNull(EquipmentText.equippedLoadout("[MVP+] Someone: You equipped fishing!"))
        // No piece: those have an article.
        assertNull(EquipmentText.equippedName("You equipped fishing!"))
    }

    @Test
    fun loadoutPages() {
        assertEquals(1, EquipmentText.loadoutsPage("Loadouts"))
        assertEquals(3, EquipmentText.loadoutsPage("(3/3) Loadouts"))
    }

    @Test
    fun loadoutListsItsPieces() {
        val lore = listOf("§7Helmet: §6Divan Helmet", "", "§7Necklace: §9Royal Titanium Necklace", "§7Cloak: §8None",
            "§7Belt: §6\uE068 Bloodshot Adaptive Belt §6✪✪✪✪✪§c➎", "§7Gloves/Bracelet: §8Empty", "", "§7Pet: §6Scatha")
        assertEquals(listOf("Royal Titanium Necklace", null, "\uE068 Bloodshot Adaptive Belt ✪✪✪✪✪➎", null),
            EquipmentText.loadoutPieces(lore))
        assertNull(EquipmentText.loadoutPieces(listOf("§7Unlock more slots from:")))
    }

    @Test
    fun loadoutsOfOneNameHaveToAgree() {
        val a = listOf("Molten Necklace", "Molten Cloak", null, "Molten Bracelet")
        val b = listOf("Molten Necklace ✪", "Ender Cloak", "Molten Belt", null)
        assertEquals(listOf("Molten Necklace", null, null, null), EquipmentText.agreed(listOf(a, b)))
        assertEquals(listOf(null, null, null, null), EquipmentText.agreed(emptyList()))
        // One with no set chosen says nothing about what is worn after it.
        assertEquals(listOf(null, null, null, null), EquipmentText.agreed(listOf(a, listOf(null, null, null, null))))
    }

    @Test
    fun loadoutBringsAWholeSet() {
        // A slot its set leaves empty is empty; with nothing listed at all no set is chosen.
        val a = listOf("Molten Necklace", null, "Molten Belt", null)
        assertEquals(listOf("Molten Necklace", "", "Molten Belt", ""), EquipmentText.agreed(listOf(a)))
        assertFalse(EquipmentText.keepsWorn(listOf(a)))
        assertTrue(EquipmentText.keepsWorn(listOf(listOf(null, null, null, null))))
        assertFalse(EquipmentText.keepsWorn(emptyList()))
    }

    @Test
    fun loadoutsFollowTheirSet() {
        val a = listOf("Molten Necklace", null, null, null)
        val b = listOf("Ender Necklace", null, null, null)
        val c = listOf("Rift Necklace", null, null, null)
        val none = listOf<String?>(null, null, null, null)
        // Set 1 went from a to b and set 2 from b to c at once: each loadout follows its own only.
        assertEquals(listOf(b, c, null, null), EquipmentText.followSets(listOf(a, b, c, none), listOf(a to b, b to c, none to a), emptyList()))
        // Another set of the same names: which one the loadout brings is not known.
        assertEquals(listOf(null), EquipmentText.followSets(listOf(a), listOf(a to b), listOf(a)))
        assertEquals(listOf(null), EquipmentText.followSets(listOf(a), listOf(a to b, a to c), emptyList()))
    }

    @Test
    fun plainNamesLeaveOutTheReforge() {
        assertEquals(listOf("Waxed Shadow Assassin Cloak", "Shadow Assassin Cloak", "Assassin Cloak", "Cloak"),
            EquipmentText.plainNames("\uE068 Waxed Shadow Assassin Cloak ✪✪✪✪✪➎"))
        assertEquals("David's Cloak", EquipmentText.plainNames("Menacing David's Cloak")[1])
    }

    @Test
    fun editedLoadoutByItsRenameItem() {
        val rename = SlotView("§aRename Loadout", listOf("§7Give it a name!", "", "§7Current Name: §afishing", "", "§eClick to rename!"), false)
        assertEquals("fishing", EquipmentText.editedLoadout(rename))
        assertNull(EquipmentText.editedLoadout(SlotView("Rename Pet", listOf("Current Name: Bob"), false)))
        assertNull(EquipmentText.editedLoadout(null))
    }

    @Test
    fun pickingALoadoutsSetIsNotTheWornOne() {
        val worn = SlotView("Slot 1: Equipped", listOf("This slot contains your current set."), false)
        val picked = SlotView("Slot 1: Equipped", listOf("§7This slot contains this loadout's", "§7currently selected set."), false)
        assertFalse(EquipmentText.picksForLoadout(listOf(worn, null)))
        assertTrue(EquipmentText.picksForLoadout(listOf(null, picked)))
    }

    @Test
    fun samePiecesWhateverTheirStars() {
        assertTrue(EquipmentText.samePieces(listOf("Molten Belt ✪✪", null), listOf("Molten Belt", null)))
        assertFalse(EquipmentText.samePieces(listOf("Molten Belt", null), listOf("Molten Belt", "Molten Cloak")))
    }

    @Test
    fun pieceKeyLeavesOutStars() {
        assertEquals(EquipmentText.pieceKey(Kind.BELT, "Bloodshot Adaptive Belt"),
            EquipmentText.pieceKey(Kind.BELT, "\uE068 Bloodshot Adaptive Belt ✪✪✪✪✪➎"))
    }

    @Test
    fun chatNameMatchesTheItem() {
        assertTrue(EquipmentText.sameName("Snowy Gillsplash Cloak", "Snowy Gillsplash Cloak"))
        assertTrue(EquipmentText.sameName("Withered Molten Necklace", "Withered Molten Necklace ✪✪✪"))
        assertFalse(EquipmentText.sameName("Molten Belt", "Molten Cloak"))
    }
}
