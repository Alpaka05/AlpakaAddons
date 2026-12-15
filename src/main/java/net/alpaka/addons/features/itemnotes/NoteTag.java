package net.alpaka.addons.features.itemnotes;

import java.util.Locale;

/**
 * The colored tag a note can carry: none, or one of a few colors. The color marks the item's slot
 * and the note's lines in the tooltip, so a "sell" pile and a "keep" pile can be told apart at a
 * glance. A handful of fixed colors rather than a picker: they have to read on the light slots of a
 * vanilla menu and on the dark tooltip alike, and few enough to remember what each one meant.
 */
public enum NoteTag {
    NONE("No Tag", 0xFFC4C4C4),
    RED("Red", 0xFFFF5F57),
    ORANGE("Orange", 0xFFFFA53D),
    YELLOW("Yellow", 0xFFFFDC4A),
    GREEN("Green", 0xFF5AD36B),
    BLUE("Blue", 0xFF4FA8FF),
    PURPLE("Purple", 0xFFC47DFF);

    private final String label;
    private final int color;

    NoteTag(String label, int color) {
        this.label = label;
        this.color = color;
    }

    /** The name the editor shows for it. */
    public String label() {
        return label;
    }

    /** Opaque ARGB. */
    public int color() {
        return color;
    }

    /** How the file names it. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The tag the file names; an unknown or missing name is no tag rather than an unreadable note. */
    public static NoteTag byKey(String key) {
        if (key == null) return NONE;
        for (NoteTag tag : values()) {
            if (tag.key().equalsIgnoreCase(key.trim())) return tag;
        }
        return NONE;
    }
}
