package net.alpaka.addons.features.itemnotes;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The notes file: what is written, what is read back, and what a damaged file leaves of it. */
class ItemNotesFileTest {
    private static final String HYPERION = "5b1c9f0e-3a47-4d2b-9c61-8e0f2d4a7b13";
    private static final String DRAGON = "c0ffee00-1234-4abc-9def-0123456789ab";

    private static ItemNote hyperion() {
        JsonObject stack = JsonParser.parseString("""
                {"id":"minecraft:iron_sword","count":1,"components":{"minecraft:custom_data":{"id":"HYPERION","uuid":"%s"}}}
                """.formatted(HYPERION)).getAsJsonObject();
        return new ItemNote(HYPERION, "for Kuudra\ndon't sell", NoteTag.GREEN, 1_765_800_000_000L, 1_765_810_000_000L,
                new ItemNote.Item("HYPERION", "§dHeroic Hyperion §6✪✪✪✪✪", stack));
    }

    private static ItemNote dragon() {
        return new ItemNote(DRAGON, "gift from Technoblade", NoteTag.NONE, 1_765_000_000_000L, 1_765_000_000_000L,
                ItemNote.Item.NONE);
    }

    @Test
    void notesComeBackAsTheyWereWritten() throws Exception {
        List<ItemNote> notes = List.of(hyperion(), dragon());
        ItemNotesFile.Parsed parsed = ItemNotesFile.parse(ItemNotesFile.serialize(notes));
        assertEquals(notes, parsed.notes());
        assertEquals(0, parsed.skipped());
    }

    @Test
    void theFileSaysItsVersionAndLeavesOutWhatIsEmpty() {
        JsonObject root = JsonParser.parseString(ItemNotesFile.serialize(List.of(dragon()))).getAsJsonObject();
        assertEquals(ItemNotesFile.VERSION, root.get("version").getAsInt());
        JsonObject note = root.getAsJsonArray("notes").get(0).getAsJsonObject();
        assertEquals(DRAGON, note.get("uuid").getAsString());
        assertFalse(note.has("tag"), "no tag is not written");
        assertFalse(note.has("item"), "an item never seen is not written");
    }

    @Test
    void colorCodesAndQuotesStayReadableInTheFile() {
        String json = ItemNotesFile.serialize(List.of(hyperion()));
        assertTrue(json.contains("§dHeroic Hyperion"), json);
        assertTrue(json.contains("don't sell"), json);
    }

    @Test
    void aFileThatIsNotANotesFileIsUnreadable() {
        assertThrows(ItemNotesFile.Unreadable.class, () -> ItemNotesFile.parse("{\"version\":1,\"notes\":[{\"uuid\":\"a"));
        assertThrows(ItemNotesFile.Unreadable.class, () -> ItemNotesFile.parse("[]"));
        assertThrows(ItemNotesFile.Unreadable.class, () -> ItemNotesFile.parse(""));
        assertThrows(ItemNotesFile.Unreadable.class, () -> ItemNotesFile.parse("\"notes\""));
        assertThrows(ItemNotesFile.Unreadable.class, () -> ItemNotesFile.parse("not json at all {"));
    }

    @Test
    void anObjectWithoutNotesHasNone() throws Exception {
        assertEquals(new ItemNotesFile.Parsed(List.of(), 0), ItemNotesFile.parse("{}"));
        assertEquals(new ItemNotesFile.Parsed(List.of(), 0), ItemNotesFile.parse("{\"version\":1,\"notes\":{}}"));
    }

    @Test
    void aDamagedNoteIsSkippedAndTheRestKept() throws Exception {
        String json = """
                {"version": 1, "notes": [
                  42,
                  {"text": "no uuid"},
                  {"uuid": "has space", "text": "bad uuid"},
                  {"uuid": "%s", "text": "   \\n  "},
                  {"uuid": "%s", "text": 7},
                  {"uuid": "%s", "text": "for Kuudra", "tag": "green", "created": 5, "updated": 9},
                  {"uuid": "%s", "text": "gift from Technoblade"}
                ]}
                """.formatted(HYPERION, HYPERION, HYPERION, DRAGON);
        ItemNotesFile.Parsed parsed = ItemNotesFile.parse(json);
        assertEquals(5, parsed.skipped());
        assertEquals(2, parsed.notes().size());
        assertEquals("for Kuudra", parsed.notes().get(0).text());
        assertEquals(NoteTag.GREEN, parsed.notes().get(0).tag());
        assertEquals("gift from Technoblade", parsed.notes().get(1).text());
    }

    @Test
    void whatThisVersionDoesNotKnowIsForgiven() throws Exception {
        String json = """
                {"version": 9, "future": true, "notes": [
                  {"uuid": "%s", "text": "for Kuudra", "tag": "magenta", "updated": 1765810000000,
                   "pinned": true, "item": {"id": "HYPERION", "stack": "not an object"}}
                ]}
                """.formatted(HYPERION);
        ItemNote note = ItemNotesFile.parse(json).notes().get(0);
        assertEquals(NoteTag.NONE, note.tag(), "an unknown tag is no tag");
        assertEquals(1_765_810_000_000L, note.created(), "a missing time is taken from the other one");
        assertEquals(1_765_810_000_000L, note.updated());
        assertEquals("HYPERION", note.item().id());
        assertNull(note.item().stack(), "a stack that is not an object is left out");
    }

    @Test
    void anItemWithTwoNotesKeepsTheLaterOne() throws Exception {
        String json = """
                {"notes": [
                  {"uuid": "%1$s", "text": "old"},
                  {"uuid": "%2$s", "text": "pet"},
                  {"uuid": "%1$s", "text": "new"}
                ]}
                """.formatted(HYPERION, DRAGON);
        ItemNotesFile.Parsed parsed = ItemNotesFile.parse(json);
        assertEquals(1, parsed.skipped());
        assertEquals(List.of("pet", "new"), parsed.notes().stream().map(ItemNote::text).toList());
    }

    @Test
    void textIsCleanedAsItIsKept() {
        assertEquals("for Kuudra\ndon't sell", ItemNotesFile.clean("for Kuudra\r\ndon't sell"));
        assertEquals("a\nb", ItemNotesFile.clean("a\rb"));
        assertEquals("a b", ItemNotesFile.clean("a\tb"));
        // Only the § goes: what it would have colored stays as written.
        assertEquals("cred text", ItemNotesFile.clean("§cred text"));
        assertEquals("ab", ItemNotesFile.clean("a\u0007\u0085b"));
        assertEquals("evil", ItemNotesFile.clean("‮evil⁦"));
        assertEquals("line one\nline two", ItemNotesFile.clean("  \n\nline one   \nline two  \n\n "));
        assertEquals("indented", ItemNotesFile.clean("\n  indented"));
        assertEquals("a  b", ItemNotesFile.clean("a  b"), "spaces inside a line stay");
        assertEquals("", ItemNotesFile.clean(" \n \t "));
        assertEquals("", ItemNotesFile.clean(null));
        assertEquals("gift from X ❤", ItemNotesFile.clean("gift from X ❤"));
    }

    @Test
    void textKeepsAtMostSixLines() {
        String cleaned = ItemNotesFile.clean("1\n2\n3\n4\n5\n6\n7\n8");
        assertEquals("1\n2\n3\n4\n5\n6 7 8", cleaned);
        assertEquals(ItemNotesFile.MAX_LINES, cleaned.split("\n").length);
        assertEquals("a\nb", ItemNotesFile.clean("\n\n\n\n\n\n\na\nb"), "blank lines at the start don't count");
    }

    @Test
    void textIsCutToTheLimitWithoutSplittingACharacter() {
        assertEquals(ItemNotesFile.MAX_CHARS, ItemNotesFile.clean("x".repeat(300)).length());
        String emoji = "🐉";  // a dragon, two chars
        String cut = ItemNotesFile.clean("x".repeat(ItemNotesFile.MAX_CHARS - 1) + emoji);
        assertEquals(ItemNotesFile.MAX_CHARS - 1, cut.length());
        assertFalse(Character.isHighSurrogate(cut.charAt(cut.length() - 1)));
    }

    @Test
    void onlyARealUuidIsOne() {
        assertTrue(ItemNotesFile.isUuid(HYPERION));
        assertFalse(ItemNotesFile.isUuid(""));
        assertFalse(ItemNotesFile.isUuid("two words"));
        assertFalse(ItemNotesFile.isUuid("line\nbreak"));
        assertFalse(ItemNotesFile.isUuid("x".repeat(ItemNotesFile.MAX_UUID + 1)));
    }

    @Test
    void tagsByTheirKey() {
        for (NoteTag tag : NoteTag.values()) assertEquals(tag, NoteTag.byKey(tag.key()));
        assertEquals(NoteTag.NONE, NoteTag.byKey(null));
        assertEquals(NoteTag.NONE, NoteTag.byKey(""));
        assertEquals(NoteTag.RED, NoteTag.byKey("RED"));
    }
}
