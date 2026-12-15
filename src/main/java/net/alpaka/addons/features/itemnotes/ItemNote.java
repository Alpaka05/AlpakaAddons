package net.alpaka.addons.features.itemnotes;

import com.google.gson.JsonElement;
import net.alpaka.addons.utils.SkyblockUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * One player's note on one item, found again by the item's SkyBlock uuid.
 *
 * @param uuid    the item's uuid, as {@code ProtectedItems.uuidOf} reads it.
 * @param text    what the player wrote: one or more lines, never blank (see {@link ItemNotesFile#clean}).
 * @param tag     its colored tag, {@link NoteTag#NONE} for none.
 * @param created when the note was first written, in epoch milliseconds.
 * @param updated when its text or tag last changed.
 * @param item    what the note last saw of its item, for the list of all notes.
 */
public record ItemNote(String uuid, String text, NoteTag tag, long created, long updated, Item item) {

    /**
     * The item as it was last seen in a menu: enough for the list of all notes to name it and draw
     * it while the item itself is somewhere else.
     *
     * @param id    its SkyBlock id ("HYPERION"), or "".
     * @param name  its name with § codes, as it showed, or "".
     * @param stack the stack as the game's own codec writes it, or null; only read back in a world,
     *              where the registries it refers to are at hand. Never changed once made.
     */
    public record Item(String id, String name, JsonElement stack) {
        public static final Item NONE = new Item("", "", null);
    }

    /** The note with new text and tag, written now. */
    public ItemNote edited(String newText, NoteTag newTag, long now) {
        return new ItemNote(uuid, newText, newTag, created, now, item);
    }

    /** The note with what was seen of its item now; its text and times stay as they are. */
    public ItemNote withItem(Item seen) {
        return new ItemNote(uuid, text, tag, created, updated, seen);
    }

    /**
     * Whether every word of a search (lower case) is somewhere in the note, its item's name or id
     * (underscores read as spaces), or its tag's color.
     */
    public boolean matches(String[] words) {
        if (words.length == 0) return true;
        String haystack = (text + " " + SkyblockUtils.cleanColor(item.name()) + " " + item.id().replace('_', ' ')
                + " " + (tag == NoteTag.NONE ? "" : tag.label())).toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (!haystack.contains(word)) return false;
        }
        return true;
    }

    private static final DateTimeFormatter THIS_YEAR = DateTimeFormatter.ofPattern("MMM d", Locale.US);
    private static final DateTimeFormatter OTHER_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

    /** "Just now", "5m ago", "3h ago", "4d ago", then the date: how long ago {@code then} was. */
    public static String ago(long then, long now, ZoneId zone) {
        long seconds = Math.max(0, (now - then) / 1000);
        if (seconds < 60) return "Just now";
        if (seconds < 3600) return seconds / 60 + "m ago";
        if (seconds < 86_400) return seconds / 3600 + "h ago";
        if (seconds < 7 * 86_400) return seconds / 86_400 + "d ago";
        LocalDate date = Instant.ofEpochMilli(then).atZone(zone).toLocalDate();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        return (date.getYear() == today.getYear() ? THIS_YEAR : OTHER_YEAR).format(date);
    }
}
