package net.alpaka.addons.features.itemnotes;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The notes file's format, apart from reading and writing the disk so it can be tested.
 *
 * <pre>{@code
 * {
 *   "version": 1,
 *   "notes": [
 *     {"uuid": "…", "text": "for Kuudra\ndon't sell", "tag": "green",
 *      "created": 1765800000000, "updated": 1765800000000,
 *      "item": {"id": "HYPERION", "name": "§dHeroic Hyperion", "stack": {…}}}
 *   ]
 * }
 * }</pre>
 *
 * Reading is forgiving one note at a time: a note that is damaged or was edited by hand into
 * something unusable is skipped and the rest are kept, an unknown tag is no tag, a missing time is
 * taken from the other one, fields this version does not know are ignored. Only a file that is not
 * a JSON object at all counts as unreadable.
 */
public final class ItemNotesFile {
    private ItemNotesFile() {}

    public static final int VERSION = 1;
    /** Enough for a few short lines; a note is a reminder, not a diary. */
    public static final int MAX_CHARS = 200;
    /** Lines the player can start with Enter; longer lines still wrap. */
    public static final int MAX_LINES = 6;
    /** Hypixel's uuids are 36 characters; anything much longer is not one. */
    static final int MAX_UUID = 64;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** The file was not a notes file at all: not JSON, or not the object the notes are kept in. */
    public static final class Unreadable extends Exception {
        Unreadable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** The notes read, and how many entries had to be skipped. */
    public record Parsed(List<ItemNote> notes, int skipped) {}

    public static Parsed parse(String json) throws Unreadable {
        JsonElement root;
        try {
            root = JsonParser.parseString(json);
        } catch (JsonParseException | IllegalStateException e) {
            throw new Unreadable("not JSON", e);
        }
        if (root == null || !root.isJsonObject()) throw new Unreadable("not a JSON object", null);
        JsonElement list = root.getAsJsonObject().get("notes");
        if (list == null || !list.isJsonArray()) return new Parsed(List.of(), 0);

        // By uuid: an item has one note, and should one appear twice the later one wins.
        Map<String, ItemNote> notes = new LinkedHashMap<>();
        int skipped = 0;
        for (JsonElement entry : list.getAsJsonArray()) {
            ItemNote note = entry.isJsonObject() ? note(entry.getAsJsonObject()) : null;
            if (note == null) {
                skipped++;
                continue;
            }
            if (notes.remove(note.uuid()) != null) skipped++;
            notes.put(note.uuid(), note);
        }
        return new Parsed(List.copyOf(notes.values()), skipped);
    }

    private static ItemNote note(JsonObject o) {
        String uuid = string(o, "uuid").trim();
        if (!isUuid(uuid)) return null;
        String text = clean(string(o, "text"));
        if (text.isEmpty()) return null;
        long created = number(o, "created");
        long updated = number(o, "updated");
        if (created <= 0) created = updated;
        if (updated <= 0) updated = created;
        return new ItemNote(uuid, text, NoteTag.byKey(string(o, "tag")), created, updated, item(o.get("item")));
    }

    private static ItemNote.Item item(JsonElement element) {
        if (element == null || !element.isJsonObject()) return ItemNote.Item.NONE;
        JsonObject o = element.getAsJsonObject();
        JsonElement stack = o.get("stack");
        if (stack != null && !stack.isJsonObject()) stack = null;
        return new ItemNote.Item(string(o, "id").trim(), string(o, "name"), stack);
    }

    public static String serialize(Collection<ItemNote> notes) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        JsonArray list = new JsonArray();
        for (ItemNote note : notes) {
            JsonObject o = new JsonObject();
            o.addProperty("uuid", note.uuid());
            o.addProperty("text", note.text());
            if (note.tag() != NoteTag.NONE) o.addProperty("tag", note.tag().key());
            o.addProperty("created", note.created());
            o.addProperty("updated", note.updated());
            ItemNote.Item item = note.item();
            if (item != null && !item.equals(ItemNote.Item.NONE)) {
                JsonObject i = new JsonObject();
                if (!item.id().isEmpty()) i.addProperty("id", item.id());
                if (!item.name().isEmpty()) i.addProperty("name", item.name());
                if (item.stack() != null) i.add("stack", item.stack());
                o.add("item", i);
            }
            list.add(o);
        }
        root.add("notes", list);
        return GSON.toJson(root);
    }

    /** Whether the text can be an item's uuid: not blank, not absurdly long, no line breaks. */
    static boolean isUuid(String uuid) {
        if (uuid.isEmpty() || uuid.length() > MAX_UUID) return false;
        for (int i = 0; i < uuid.length(); i++) {
            if (Character.isWhitespace(uuid.charAt(i)) || Character.isISOControl(uuid.charAt(i))) return false;
        }
        return true;
    }

    /**
     * A note's text as it is kept: Windows and old Mac line breaks made plain, tabs made spaces,
     * control characters and § dropped (the game would read § as a color code and eat the letter
     * after it), spaces at the ends of lines and empty lines at the ends of the note removed, at most
     * {@link #MAX_LINES} lines (later breaks become spaces) and {@link #MAX_CHARS} characters. ""
     * when nothing is left, which is no note.
     */
    public static String clean(String text) {
        if (text == null || text.isEmpty()) return "";
        String plain = text.replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ');
        StringBuilder kept = new StringBuilder(plain.length());
        plain.codePoints().filter(cp -> cp == '\n' || allowed(cp)).forEach(kept::appendCodePoint);

        // Blank ends first, so that empty lines at the start don't count against the limit.
        String[] lines = kept.toString().split("\n", -1);
        StringBuilder trimmed = new StringBuilder(kept.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) trimmed.append('\n');
            trimmed.append(lines[i].stripTrailing());
        }
        StringBuilder out = new StringBuilder(stripBlankEnds(trimmed.toString()));
        int breaks = 0;
        for (int i = 0; i < out.length(); i++) {
            if (out.charAt(i) == '\n' && ++breaks >= MAX_LINES) out.setCharAt(i, ' ');
        }
        String result = out.toString();
        if (result.length() > MAX_CHARS) {
            int end = MAX_CHARS;
            if (Character.isHighSurrogate(result.charAt(end - 1))) end--;
            result = stripBlankEnds(result.substring(0, end));
        }
        return result;
    }

    /** Whether a character may be typed into a note. */
    public static boolean allowed(int codePoint) {
        if (codePoint < 32 || codePoint == 127 || codePoint == '§') return false;
        // The C1 controls, and the marks that would flip the direction of the text around them.
        if (codePoint >= 0x80 && codePoint <= 0x9F) return false;
        return !(codePoint >= 0x202A && codePoint <= 0x202E) && !(codePoint >= 0x2066 && codePoint <= 0x2069);
    }

    /** Without the empty lines and spaces at the start and the end; spaces inside a line stay. */
    private static String stripBlankEnds(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && (text.charAt(start) == ' ' || text.charAt(start) == '\n')) start++;
        while (end > start && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\n')) end--;
        return text.substring(start, end);
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e instanceof JsonPrimitive p && p.isString() ? p.getAsString() : "";
    }

    private static long number(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (!(e instanceof JsonPrimitive p) || !p.isNumber()) return 0;
        try {
            return p.getAsLong();
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
