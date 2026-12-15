package net.alpaka.addons.features.deathrecap;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The player's SkyBlock health from the action bar, which Hypixel opens with it:
 * {@code "§66,171/4,422❤  §6§l10ᝐ§r     §a1,295§a❈ Defense     §b525/1,355✎ §3400ʬ"}, red while it
 * is at most the maximum and gold above it (absorption). Read from the text without formatting.
 *
 * @param health the current health, absorption included
 * @param max    the maximum health
 */
public record ActionBarHealth(float health, float max) {

    /** "6,171/4,422❤". A suffix is allowed in case a very large pool is ever shortened ("1.2M"). */
    private static final Pattern HEALTH = Pattern.compile("(\\d[\\d,.]*[kKmM]?)/(\\d[\\d,.]*[kKmM]?)❤");

    /** The health an action bar's plain text shows, or null when it shows none. */
    public static ActionBarHealth parse(String plain) {
        if (plain == null || plain.indexOf('❤') < 0) return null;
        Matcher m = HEALTH.matcher(plain);
        if (!m.find()) return null;
        float health = number(m.group(1));
        float max = number(m.group(2));
        if (!(health >= 0.0f) || !(max > 0.0f)) return null;
        return new ActionBarHealth(health, max);
    }

    /** "6,171" as 6171, "1.2M" as 1200000; NaN for anything else. */
    static float number(String text) {
        float factor = 1.0f;
        char last = text.charAt(text.length() - 1);
        if (last == 'k' || last == 'K') factor = 1_000.0f;
        else if (last == 'm' || last == 'M') factor = 1_000_000.0f;
        String digits = (factor == 1.0f ? text : text.substring(0, text.length() - 1)).replace(",", "");
        // Without a suffix a dot can only be a thousands separator ("1.234" in some locales' style).
        if (factor == 1.0f) digits = digits.replace(".", "");
        try {
            return Float.parseFloat(digits) * factor;
        } catch (NumberFormatException e) {
            return Float.NaN;
        }
    }
}
