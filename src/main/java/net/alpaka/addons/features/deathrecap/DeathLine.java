package net.alpaka.addons.features.deathrecap;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Hypixel's death line says about the player's own death.
 *
 * <p>The lines, without formatting, as the Mac's game logs had them in December 2026:
 * <pre>
 *  ☠ You were killed by Glacite Mutt.
 *  ☠ You froze to death.
 *  ☠ You fell into the void.
 * </pre>
 * and in a dungeon with " and became a ghost" before the full stop
 * ({@code " ☠ You died to a mob and became a ghost."}, the forms SkyHanni's tests list). Another
 * player's death reads {@code " ☠ k3nato was killed by Bladesoul."} and is not ours. Player chat can
 * carry a ☠ too ({@code "[534] ☠ [MVP+] Name: ty!"}), and a guild member may paste a death line into
 * chat, so the line has to start with the skull. A trailing " (x2)" is a chat stacking mod's count.
 *
 * @param reason the words after "You", without the full stop or the ghost part:
 *               "were killed by Glacite Mutt", "froze to death"
 * @param killer whoever the line names after "by" (or "with help from"), or null
 * @param ghost  whether it was a dungeon death, after which the player goes on as a ghost
 */
public record DeathLine(String reason, String killer, boolean ghost) {

    /** The skull, the player as "You", and the rest. */
    private static final Pattern OWN = Pattern.compile("^\\s*☠ You (.+?)\\s*$");

    /** A chat stacking mod's repeat count at the end. */
    private static final Pattern STACKED = Pattern.compile("\\s*\\(x\\d+\\)$");

    /** "were killed by X", "were digested by X", or "fell to your death with help from X". */
    private static final Pattern BY = Pattern.compile("^(?:(?:were|was) \\w+ by|.+? with help from) (.+)$");

    private static final String GHOST = " and became a ghost";

    /** The line read as the player's own death, or null for any other line. */
    public static DeathLine parse(String plain) {
        if (plain == null || plain.indexOf('☠') < 0) return null;
        String text = STACKED.matcher(plain).replaceFirst("");
        Matcher own = OWN.matcher(text);
        if (!own.matches()) return null;
        String rest = own.group(1);
        if (rest.endsWith(".")) rest = rest.substring(0, rest.length() - 1);
        boolean ghost = rest.endsWith(GHOST);
        if (ghost) rest = rest.substring(0, rest.length() - GHOST.length());
        rest = rest.strip();
        // "You: ..." would be a player called You talking; a death line goes on with a word.
        if (rest.isEmpty() || !Character.isLetter(rest.charAt(0))) return null;
        Matcher by = BY.matcher(rest);
        String killer = by.matches() ? by.group(1).strip() : null;
        if (killer != null && killer.isEmpty()) killer = null;
        return new DeathLine(rest, killer, ghost);
    }

    /**
     * The line as the card's title: "Killed by Glacite Mutt", "Froze to death", "Crushed". The
     * "were" of the first person goes, so the words read as a caption rather than a sentence.
     */
    public String title() {
        String words = reason.startsWith("were ") ? reason.substring("were ".length()) : reason;
        if (words.isEmpty()) return "Died";
        return words.substring(0, 1).toUpperCase(Locale.ROOT) + words.substring(1);
    }

    /** The title up to the killer ("Killed by "), the whole title when the line names none. */
    public String titleLead() {
        String title = title();
        if (killer == null || !title.endsWith(killer)) return title;
        return title.substring(0, title.length() - killer.length());
    }
}
