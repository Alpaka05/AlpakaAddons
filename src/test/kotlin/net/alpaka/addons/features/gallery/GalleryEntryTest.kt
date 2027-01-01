package net.alpaka.addons.features.gallery

import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZoneOffset

/** The JSON next to each picture, and the pictures' file names. */
class GalleryEntryTest {

    private val full = GalleryEntry(
        base = "2026-12-15_21.04.33_judgement-core",
        kind = MomentKind.DROP,
        title = "Judgement Core",
        detail = "Pray to RNGesus · Voidgloom Seraph",
        itemId = "JUDGEMENT_CORE",
        icon = null,
        value = 1_234_567_890.5,
        timeMs = 1_797_368_673_000L,
        island = "The End",
        line = "PRAY TO RNGESUS DROP! (Judgement Core) (+412% ✯ Magic Find)",
        hud = false,
        width = 2560,
        height = 1440,
    )

    @Test
    fun roundTrip() {
        val json = full.toJson()
        assertEquals(full, GalleryEntry.fromJson(full.base, json, 0L))
        // Readable by hand: the date spelled out, the version stamped, no escaped characters.
        val obj = JsonParser.parseString(json).asJsonObject
        assertEquals(GalleryEntry.VERSION, obj.get("version").asInt)
        assertEquals("drop", obj.get("kind").asString)
        assertEquals("2026-12-15T21:04:33Z", obj.get("date").asString)
        assertTrue(json.contains("✯"))
        assertTrue(json.contains("·"))
    }

    @Test
    fun emptyFieldsAreLeftOut() {
        val bare = GalleryEntry("2026-12-15_10.00.00_combat-50", MomentKind.LEVEL_UP, "Combat 50", timeMs = 5_000L)
        val obj = JsonParser.parseString(bare.toJson()).asJsonObject
        assertFalse(obj.has("detail"))
        assertFalse(obj.has("item"))
        assertFalse(obj.has("value"))
        assertFalse(obj.has("island"))
        assertFalse(obj.has("width"))
        assertEquals(bare, GalleryEntry.fromJson(bare.base, bare.toJson(), 0L))
    }

    @Test
    fun missingOrBrokenJsonGivesTheBarePicture() {
        for (text in listOf(null, "", "   ", "{not json", "[1, 2, 3]", "\"just a string\"", "null")) {
            val entry = GalleryEntry.fromJson("my-picture", text, 42L)
            assertNull(entry.kind, "for $text")
            assertEquals("my-picture", entry.title)
            assertEquals(42L, entry.timeMs)
            assertTrue(entry.hud)
        }
    }

    @Test
    fun wrongTypesFallBackFieldByField() {
        val text = """
            {"kind": "selfie", "title": 7, "detail": ["x"], "item": "", "value": "a lot",
             "time": "yesterday", "island": "Hub", "hud": "no", "width": -5, "height": 1080}
        """.trimIndent()
        val entry = GalleryEntry.fromJson("base", text, 99L)
        assertNull(entry.kind)
        assertEquals("base", entry.title)
        assertEquals("", entry.detail)
        assertNull(entry.itemId)
        assertNull(entry.value)
        assertEquals(99L, entry.timeMs)
        assertEquals("Hub", entry.island)
        assertTrue(entry.hud)
        assertEquals(0, entry.width)
        assertEquals(1080, entry.height)
    }

    @Test
    fun impossibleValuesAreDropped() {
        assertNull(GalleryEntry.fromJson("b", """{"value": -5}""", 0L).value)
        assertNull(GalleryEntry.fromJson("b", """{"value": "NaN"}""", 0L).value)
        assertEquals(7L, GalleryEntry.fromJson("b", """{"time": 0}""", 7L).timeMs)
    }

    @Test
    fun newerFilesAreReadForWhatIsKnown() {
        val text = """{"version": 9, "kind": "personal_best", "title": "Voidgloom Seraph IV", "time": 1000, "mood": "great"}"""
        val entry = GalleryEntry.fromJson("b", text, 0L)
        assertEquals(MomentKind.PERSONAL_BEST, entry.kind)
        assertEquals("Voidgloom Seraph IV", entry.title)
        assertEquals(1000L, entry.timeMs)
    }

    @Test
    fun baseNamesSortByTimeAndNeverCollide() {
        val utc: ZoneId = ZoneOffset.UTC
        val time = 1_797_368_673_000L
        assertEquals("2026-12-15_21.04.33_judgement-core", GalleryEntry.baseName(time, "Judgement Core", utc) { false })
        val taken = setOf("2026-12-15_21.04.33_judgement-core", "2026-12-15_21.04.33_judgement-core_2")
        assertEquals("2026-12-15_21.04.33_judgement-core_3", GalleryEntry.baseName(time, "Judgement Core", utc) { it in taken })
        assertEquals("2026-12-15_21.04.33", GalleryEntry.baseName(time, "☠☠☠", utc) { false })
        // The player's own clock names the file.
        assertEquals("2026-12-15_22.04.33_x", GalleryEntry.baseName(time, "x", ZoneId.of("Europe/Berlin")) { false })
    }

    @Test
    fun slugs() {
        assertEquals("judgement-core", GalleryEntry.slug("Judgement Core"))
        assertEquals("enchanted-book-chimera-i", GalleryEntry.slug("Enchanted Book (Chimera I)"))
        assertEquals("4x-hamster-wheel", GalleryEntry.slug("4x Hamster Wheel"))
        assertEquals("b-se-drop", GalleryEntry.slug("Böse ☠ Drop"))
        val long = GalleryEntry.slug("Maxor, Storm, Goldor, and Necron Master Mode Floor VII")
        assertTrue(long.length <= 40)
        assertFalse(long.endsWith("-"))
        assertEquals("", GalleryEntry.slug("!!!"))
    }

    @Test
    fun kindsById() {
        for (kind in MomentKind.entries) assertEquals(kind, MomentKind.byId(kind.id))
        assertNull(MomentKind.byId("selfie"))
        assertNull(MomentKind.byId(null))
    }
}
