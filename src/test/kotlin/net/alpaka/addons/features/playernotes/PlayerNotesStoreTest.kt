package net.alpaka.addons.features.playernotes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

class PlayerNotesStoreTest {
    @TempDir
    lateinit var dir: File
    private lateinit var file: File

    private val alpakaId = UUID.fromString("8f16a1b2-3c4d-4e5f-8a9b-0c1d2e3f4a5b")
    private val otherId = UUID.fromString("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d")

    @BeforeEach
    fun setUp() {
        file = File(dir, "notes.json")
        PlayerNotesStore.useFile(file)
    }

    private fun note(name: String, id: UUID? = null, text: String = "", vararg tags: String): PlayerNote {
        val note = PlayerNote(id?.toString() ?: "", name)
        note.text = text
        note.tags.addAll(tags)
        note.updated = 1_765_000_000_000L
        return PlayerNotesStore.keep(note)
    }

    /** Reads the file back the way a start of the game does. */
    private fun reload() {
        PlayerNotesStore.useFile(file)
        PlayerNotesStore.load()
    }

    @Test
    fun `a first start has the default tags and no notes`() {
        PlayerNotesStore.load()
        assertEquals(listOf("Friend", "Good Healer", "Carry", "Leaver", "Toxic", "Scammer"), PlayerNotesStore.tags.map { it.name })
        assertTrue(PlayerNotesStore.isEmpty())
        assertFalse(file.exists())
    }

    @Test
    fun `notes and tags come back from the file as they were`() {
        note("Alpakaa", alpakaId, "Healed the whole run", "good_healer", "friend")
        note("Throwpo", null, "", "toxic")
        PlayerNotesStore.tags.first { it.id == "carry" }.color = 0xFF123456.toInt()
        PlayerNotesStore.changed()

        reload()
        val alpakaa = PlayerNotesStore.find(alpakaId, null)
        assertNotNull(alpakaa)
        assertEquals("Alpakaa", alpakaa!!.name)
        assertEquals("Healed the whole run", alpakaa.text)
        assertEquals(listOf("good_healer", "friend"), alpakaa.tags)
        assertEquals(1_765_000_000_000L, alpakaa.updated)
        val throwpo = PlayerNotesStore.findByName("throwpo")
        assertEquals(listOf("toxic"), throwpo?.tags)
        assertEquals("", throwpo?.uuid)
        assertEquals(0xFF123456.toInt(), PlayerNotesStore.tag("carry")?.color)
    }

    @Test
    fun `the file is plain readable json`() {
        note("Alpakaa", alpakaId, "ok", "friend")
        val json = file.readText()
        assertTrue(json.contains("\"name\": \"Alpakaa\""), json)
        assertTrue(json.contains("\"uuid\": \"$alpakaId\""), json)
        assertTrue(json.contains("\"version\": 1"), json)
    }

    @Test
    fun `a broken file is put aside, not overwritten`() {
        file.writeText("{\"tags\": [ this is not json")
        PlayerNotesStore.load()
        assertTrue(PlayerNotesStore.isEmpty())
        assertEquals(6, PlayerNotesStore.tags.size)
        assertFalse(file.exists())
        assertEquals(1, dir.listFiles { f -> f.name.startsWith("notes.json.corrupt-") }!!.size)
    }

    @Test
    fun `an old or hand-edited file is cleaned up on reading`() {
        file.writeText("""
            {
              "tags": [
                {"id": "friend", "name": "Friend", "color": 5294335},
                {"id": "friend", "name": "Friend Again", "color": -1},
                {"name": "", "color": -1},
                {"id": "nice", "name": "§aNice", "color": -16711936}
              ],
              "players": [
                {"uuid": "$alpakaId", "name": "Alpakaa", "tags": ["friend", "gone", "friend"], "text": "§cline\none"},
                {"uuid": "${alpakaId.toString().replace("-", "")}", "name": "Alpakaa", "tags": ["nice"], "text": "two"},
                {"name": "Nobody", "tags": ["gone"], "text": "  "},
                {"name": "Not a name!", "tags": ["friend"]},
                {"name": "Throwpo", "text": "kept"},
                null
              ]
            }
        """.trimIndent())
        PlayerNotesStore.load()

        assertEquals(listOf("Friend", "Friend Again", "Nice"), PlayerNotesStore.tags.map { it.name })
        assertEquals(3, PlayerNotesStore.tags.map { it.id }.toSet().size)
        // A color without its alpha would draw nothing.
        assertEquals(0xFF50C8FF.toInt(), PlayerNotesStore.tag("friend")?.color)
        assertEquals(2, PlayerNotesStore.all().size)
        val alpakaa = PlayerNotesStore.find(alpakaId, "Alpakaa")!!
        assertEquals(listOf("friend", "nice"), alpakaa.tags)
        assertEquals("line one / two", alpakaa.text)
        assertEquals("kept", PlayerNotesStore.findByName("Throwpo")?.text)
        assertNull(PlayerNotesStore.findByName("Nobody"))
    }

    @Test
    fun `a note known by name gets its account once the player is seen`() {
        val note = note("Throwpo", null, "Leaves after the first death", "leaver")
        assertTrue(PlayerNotesStore.observe("Throwpo", otherId, "skin-value", "skin-signature"))
        assertSame(note, PlayerNotesStore.find(otherId, null))
        assertEquals(otherId.toString(), note.uuid)
        assertEquals("skin-value", note.skin)
        // Seeing the same again changes nothing and writes nothing.
        val version = PlayerNotesStore.version
        assertFalse(PlayerNotesStore.observe("Throwpo", otherId, "skin-value", "skin-signature"))
        assertEquals(version, PlayerNotesStore.version)
    }

    @Test
    fun `a name change follows the account and keeps the old name`() {
        val note = note("OldName", alpakaId, "Good mage")
        assertTrue(PlayerNotesStore.observe("NewName", alpakaId, null, null))
        assertEquals("NewName", note.name)
        assertEquals(listOf("OldName"), note.formerNames)
        assertSame(note, PlayerNotesStore.findByName("NewName"))
        assertNull(PlayerNotesStore.findByName("OldName"))

        reload()
        assertEquals(listOf("OldName"), PlayerNotesStore.findByName("NewName")?.formerNames)
    }

    @Test
    fun `a name taken by another account no longer finds the old note`() {
        val note = note("Bob", alpakaId, "Carried me", "carry")
        PlayerNotesStore.observe("Bob", otherId, null, null)
        assertTrue(note.nameTaken)
        assertNull(PlayerNotesStore.findByName("Bob"))
        assertNull(PlayerNotesStore.find(otherId, "Bob"))
        assertSame(note, PlayerNotesStore.find(alpakaId, "Bob"))

        // Its own account turns up under a new name: found by that again.
        PlayerNotesStore.observe("Robert", alpakaId, null, null)
        assertFalse(note.nameTaken)
        assertSame(note, PlayerNotesStore.findByName("Robert"))
        assertEquals(listOf("Bob"), note.formerNames)
    }

    @Test
    fun `a note written by name joins the account's note when they turn out to be one player`() {
        val account = note("Robert", alpakaId, "Healer main", "good_healer")
        note("Bob", null, "Owes me 2m", "scammer")
        // Robert renamed himself to Bob, and Bob is who the second note was about.
        PlayerNotesStore.observe("Bob", alpakaId, null, null)
        assertEquals(1, PlayerNotesStore.all().size)
        assertSame(account, PlayerNotesStore.findByName("Bob"))
        assertEquals(listOf("good_healer", "scammer"), account.tags)
        assertEquals("Healer main / Owes me 2m", account.text)
        assertTrue("Robert" in account.formerNames)
    }

    @Test
    fun `keeping a second note on a player adds it to the first`() {
        val first = note("Alpakaa", alpakaId, "one", "friend")
        val second = PlayerNote(alpakaId.toString(), "Alpakaa").also { it.tags.add("carry") }
        assertSame(first, PlayerNotesStore.keep(second))
        assertEquals(listOf("friend", "carry"), first.tags)
        assertEquals(1, PlayerNotesStore.all().size)
    }

    @Test
    fun `deleting a tag takes it off every note and drops the notes left with nothing`() {
        note("Alpakaa", alpakaId, "", "toxic")
        note("Throwpo", null, "still here", "toxic")
        val toxic = PlayerNotesStore.tag("toxic")!!
        assertEquals(2, PlayerNotesStore.uses(toxic))
        PlayerNotesStore.removeTag(toxic)
        assertNull(PlayerNotesStore.tag("toxic"))
        assertNull(PlayerNotesStore.find(alpakaId, "Alpakaa"))
        assertEquals(emptyList<String>(), PlayerNotesStore.findByName("Throwpo")?.tags)
    }

    @Test
    fun `new tags get free names and ids, and the list can be reordered`() {
        val first = PlayerNotesStore.addTag(PlayerNotesStore.freeTagName("New Tag"), NoteTag.DEFAULT_COLOR)
        val second = PlayerNotesStore.addTag(PlayerNotesStore.freeTagName("New Tag"), NoteTag.DEFAULT_COLOR)
        assertEquals("New Tag", first.name)
        assertEquals("New Tag 2", second.name)
        assertEquals("new_tag", first.id)
        assertEquals("new_tag_2", second.id)
        PlayerNotesStore.moveTag(PlayerNotesStore.tags.indexOf(second), 0)
        assertSame(second, PlayerNotesStore.tags[0])
    }

    @Test
    fun `the first tag of the list colors a note`() {
        val note = note("Alpakaa", alpakaId, "", "carry", "friend")
        // Friend comes before Carry in the list, whatever order they were given in.
        assertEquals("friend", PlayerNotesStore.leadingTag(note)?.id)
        assertEquals(listOf("friend", "carry"), PlayerNotesStore.tagsOf(note).map { it.id })
    }

    @Test
    fun `typed text loses formatting codes and line breaks`() {
        assertEquals("a b", PlayerNotesStore.cleanText("§ca\nb", 200))
        assertEquals("abc", PlayerNotesStore.cleanText("  abcdef ", 3))
    }
}
