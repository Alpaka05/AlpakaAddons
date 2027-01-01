package net.alpaka.addons.features.playernotes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Party Finder groups read from their item, as the menu shows them (color codes taken out). */
class PartyFinderNotesTest {

    /** A group's lore as it came in a recording of the Party Finder (November 2026). */
    private val prinses = listOf(
        "Dungeon: Master Mode The Catacombs",
        "Floor: Floor I",
        "Note: 41",
        "Dungeon Level Required: 40",
        "",
        "Members: ",
        " Prinses: Archer (37)",
        " Empty",
        " Empty",
        " Empty",
        " Empty",
        "",
        "Click to join!",
    )

    @Test
    fun `a group with only its leader`() {
        val group = PartyFinderNotes.parse("Prinses's Party", prinses)
        assertEquals(PartyFinderNotes.Group("Prinses", listOf("Prinses")), group)
    }

    @Test
    fun `every member in the lore's order, and nothing after the list`() {
        val lore = listOf(
            "Dungeon: The Catacombs", "Floor: Floor VII", "Note: carry", "", "Members: ",
            " Spacy_v2: Mage (40)", " DctrBean: Healer (35)", " FP5DROP: Tank (42)", " Empty", " Empty",
            "", " Someone: not a member line",
        )
        val group = PartyFinderNotes.parse("Spacy_v2's Party", lore)
        assertEquals(listOf("Spacy_v2", "DctrBean", "FP5DROP"), group?.members)
    }

    @Test
    fun `the leader counts as a member even when the list leaves them out`() {
        val lore = listOf("Members: ", " DctrBean: Healer (35)", "")
        assertEquals(listOf("Spacy_v2", "DctrBean"), PartyFinderNotes.parse("Spacy_v2's Party", lore)?.members)
    }

    @Test
    fun `items that are no group`() {
        assertNull(PartyFinderNotes.parse("Create Party", listOf("Members: ", " Alpakaa: Mage (40)")))
        assertNull(PartyFinderNotes.parse("Prinses's Party", listOf("Click to join!")))
    }
}
