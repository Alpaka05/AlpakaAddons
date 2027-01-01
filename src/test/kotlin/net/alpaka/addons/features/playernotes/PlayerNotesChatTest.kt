package net.alpaka.addons.features.playernotes

import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Optional

class PlayerNotesChatTest {
    @TempDir
    lateinit var dir: File

    @BeforeEach
    fun setUp() {
        PlayerNotesStore.useFile(File(dir, "notes.json"))
    }

    private fun noteOn(name: String, text: String, vararg tags: String) {
        val note = PlayerNote("", name)
        note.text = text
        note.tags.addAll(tags)
        PlayerNotesStore.keep(note)
    }

    /** Every piece of the line with the style it ends up with. */
    private fun pieces(line: Component): List<Pair<String, Style>> {
        val out = ArrayList<Pair<String, Style>>()
        line.visitWithoutResult({ style, text -> out.add(text to style); Optional.empty() }, Style.EMPTY)
        return out
    }

    private fun hoverText(style: Style): String? = (style.hoverEvent as? HoverEvent.ShowText)?.value()?.string

    private fun plain(text: String) = text.replace(Regex("§."), "")

    /** A player chat line the way Hypixel builds it: the name piece opens the social options and shows a card. */
    private fun playerLine(name: String, message: String): Component =
        Component.empty()
            .append(Component.literal("[178] ").withColor(0xAAAAAA))
            .append(Component.literal("§b[MVP§c+§b] $name").withStyle(Style.EMPTY
                .withClickEvent(ClickEvent.RunCommand("/socialoptions $name"))
                .withHoverEvent(HoverEvent.ShowText(Component.literal("SkyBlock Level: 178")))))
            .append(Component.literal("§f: $message"))

    @Test
    fun `the note goes below Hypixel's own hover on the name`() {
        noteOn("SeraphinaHoly", "Great healer, ask her again", "good_healer")
        val line = playerLine("SeraphinaHoly", "come")
        val out = PlayerNotesChat.rewrite(line)
        assertNotNull(out)
        assertEquals(line.string, out!!.string)
        val name = pieces(out).first { it.first.contains("SeraphinaHoly") }
        val hover = hoverText(name.second)!!
        assertTrue(hover.startsWith("SkyBlock Level: 178"), hover)
        assertTrue(hover.contains("Your Note on SeraphinaHoly"), hover)
        assertTrue(hover.contains("Good Healer"), hover)
        assertTrue(hover.contains("Great healer, ask her again"), hover)
        // The message itself gets nothing.
        assertNull(pieces(out).first { it.first.contains("come") }.second.hoverEvent)
        // And the stored line is left as it was.
        assertEquals("SkyBlock Level: 178", hoverText(pieces(line).first { it.first.contains("SeraphinaHoly") }.second))
    }

    @Test
    fun `lines without a noted player stay as they are`() {
        noteOn("SomeoneElse", "x")
        assertNull(PlayerNotesChat.rewrite(playerLine("SeraphinaHoly", "come")))
        assertNull(PlayerNotesChat.rewrite(Component.literal("§eYou have 3 unclaimed rewards!")))
    }

    @Test
    fun `a join line without click events gets the note on the name's letters`() {
        noteOn("FP5DROP", "Rage quits", "leaver")
        val line = Component.literal("§b[MVP§c++§b] FP5DROP §ejoined the party.")
        val out = PlayerNotesChat.rewrite(line)
        assertNotNull(out)
        // Reads the same; the colors carry on into the parts after the cut.
        assertEquals(plain(line.string), plain(out!!.string))
        val parts = pieces(out)
        val name = parts.single { it.second.hoverEvent != null }
        assertEquals("§bFP5DROP", name.first)
        assertTrue(hoverText(name.second)!!.contains("Rage quits"))
        assertTrue(parts.last().first.startsWith("§b §ejoined"), parts.last().first)
    }

    @Test
    fun `party finder joins and guild lines are found too`() {
        noteOn("Tigerente10", "Good tank")
        noteOn("OhSoaki", "Guild officer")
        val finder = PlayerNotesChat.rewrite(Component.literal("§dParty Finder §f> §bTigerente10 §ejoined the dungeon group! (§bTank Level 28§e)"))
        assertTrue(hoverText(pieces(finder!!).single { it.second.hoverEvent != null }.second)!!.contains("Good tank"))
        val guild = PlayerNotesChat.rewrite(Component.literal("§2Guild > §b[MVP§f+§b] OhSoaki §e[Lemon]§f: whats the name"))
        assertTrue(hoverText(pieces(guild!!).single { it.second.hoverEvent != null }.second)!!.contains("Guild officer"))
    }

    @Test
    fun `a name inside a longer word is not the name`() {
        assertEquals(-1, PlayerNotesChat.wordIndex("XFP5DROP joined the party.", "FP5DROP"))
        assertEquals(-1, PlayerNotesChat.wordIndex("FP5DROPS joined the party.", "FP5DROP"))
        assertEquals(2, PlayerNotesChat.wordIndex("§bFP5DROP §ejoined", "FP5DROP"))
        assertEquals(7, PlayerNotesChat.wordIndex("[MVP+] bob: hi", "Bob"))
    }

    @Test
    fun `the formatting in effect at a cut`() {
        assertEquals("§b", PlayerNotesChat.legacyState("§b[MVP§c+§b] "))
        assertEquals("§a§l", PlayerNotesChat.legacyState("§a§lHi "))
        assertEquals("", PlayerNotesChat.legacyState("§a§l x §r"))
        assertEquals("", PlayerNotesChat.legacyState("plain"))
    }
}
