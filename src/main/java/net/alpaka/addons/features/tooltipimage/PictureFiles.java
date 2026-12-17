package net.alpaka.addons.features.tooltipimage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * What a picture is called and where it goes: {@code screenshots/alpaka/}, named after the item or
 * the menu and the moment it was taken, so a folder of them reads like a list.
 *
 * The name keeps the letters and digits of what the player sees and joins the words with
 * underscores; Hypixel's star and symbol glyphs, color codes and brackets drop out. "⚚ Heroic
 * Hyperion ✪✪✪✪✪➎" becomes {@code Heroic_Hyperion_2026-12-15_21.04.33.png}. Underscores rather than
 * spaces because Discord turns spaces in an upload's name into underscores anyway, and a name without
 * spaces survives being pasted into a command line.
 */
final class PictureFiles {
    private PictureFiles() {}

    /** The folder under the game's {@code screenshots} folder. */
    static final String FOLDER = "alpaka";

    /** Longest name part, in characters; the date follows it. */
    static final int MAX_NAME = 48;

    /** The same stamp vanilla gives its screenshots, so the two sort alike. */
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss", Locale.ROOT);

    /**
     * The letters and digits of {@code name}, every run of anything else turned into one underscore
     * between words. Formatting codes ({@code §} and the character after it) are dropped first.
     * {@code fallback} when nothing is left.
     */
    static String slug(String name, String fallback) {
        StringBuilder out = new StringBuilder();
        boolean gap = false;
        int count = 0;
        if (name != null) {
            for (int i = 0; i < name.length() && count < MAX_NAME; ) {
                int cp = name.codePointAt(i);
                i += Character.charCount(cp);
                if (cp == '§') {
                    // The code's own character is not part of the name.
                    if (i < name.length()) i += Character.charCount(name.codePointAt(i));
                    continue;
                }
                if (!Character.isLetterOrDigit(cp)) {
                    gap = true;
                    continue;
                }
                if (gap && out.length() > 0) {
                    if (count + 1 >= MAX_NAME) break;
                    out.append('_');
                    count++;
                }
                gap = false;
                out.appendCodePoint(cp);
                count++;
            }
        }
        return out.length() == 0 ? fallback : out.toString();
    }

    /** {@code Name_2026-12-15_21.04.33}, without the extension. */
    static String baseName(String name, String fallback, LocalDateTime time) {
        return slug(name, fallback) + "_" + STAMP.format(time);
    }

    /**
     * {@code dir/base.png}, or {@code base_2.png}, {@code base_3.png} and so on when pictures were
     * taken within the same second, as vanilla numbers its screenshots.
     */
    static Path uniquePath(Path dir, String base) {
        Path path = dir.resolve(base + ".png");
        for (int n = 2; Files.exists(path); n++) {
            path = dir.resolve(base + "_" + n + ".png");
        }
        return path;
    }
}
