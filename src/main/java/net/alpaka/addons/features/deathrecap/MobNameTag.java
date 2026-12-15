package net.alpaka.addons.features.deathrecap;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A SkyBlock mob's name from the name tag over it, without the level, the marks and the health.
 *
 * <p>Hypixel draws a mob's name on an invisible armor stand above it, the health last:
 * <pre>
 * [Lv88] Pack Enforcer 50k/500k❤
 * [Lv1]  Graveyard Zombie 100/100❤
 * [Lv655] ☠ Voidgloom Seraph IV 143.2M/210M❤
 * ✯ Zombie Commander 1.2M❤
 * Bloodfiend III 312/1,800❤ ҉
 * </pre>
 * The health is what tells a mob from a player, an NPC or a hologram, none of which carry one. A tag
 * at zero health belongs to a mob that is dying, and is left out.
 */
public final class MobNameTag {
    private MobNameTag() {}

    /** The health at the end: "50k/500k❤", "1.2M❤", with whatever marks follow it. */
    private static final Pattern HEALTH = Pattern.compile("\\s(\\d[\\d,.]*[kKmMbB]?)(?:/\\d[\\d,.]*[kKmMbB]?)?❤.*$");

    /** "[Lv88] " in front. */
    private static final Pattern LEVEL = Pattern.compile("^\\s*\\[Lv\\d+]\\s*");

    /** The mob's name, or null when the tag is not a living mob's. */
    public static String name(String plain) {
        if (plain == null || plain.indexOf('❤') < 0) return null;
        Matcher health = HEALTH.matcher(plain);
        if (!health.find()) return null;
        if (isZero(health.group(1))) return null;
        String rest = LEVEL.matcher(plain.substring(0, health.start())).replaceFirst("");
        // Marks in front of the name - ☠ for a slayer boss, ✯ for a starred mob - are not part of it.
        int start = 0;
        while (start < rest.length() && !Character.isLetterOrDigit(rest.charAt(start))) start++;
        String name = rest.substring(start).strip();
        return name.isEmpty() ? null : name;
    }

    private static boolean isZero(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '1' && c <= '9') return false;
        }
        return true;
    }
}
