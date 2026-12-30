package net.alpaka.addons.features.dopamine;

import java.util.ArrayDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads Hypixel's "PRISTINE!" lines: which gemstone, what it is worth, and how big the proc was.
 *
 * <p>Gemstone Spread rolls Pristine for every block of a swing and Hypixel adds the hits up in one
 * line, so a line is worth one, two, three... normal procs. What a normal one is depends on the
 * player's Gemstone Fortune and is taken from their own last procs: the smallest of them. In the
 * maintainer's logs that is 23 to 27 against 46 to 52 for a double and 72 to 75 for a triple.
 */
final class PristineProcs {

    /** @param size how many normal procs it is worth, from 1 */
    record Proc(String gemstone, int amount, int size, long coins) {}

    /** From the start of the line, so a player quoting one in chat does not count. */
    private static final Pattern LINE = Pattern.compile(
            "^PRISTINE! You found \\W*(Rough|Flawed|Fine|Flawless|Perfect) (\\w+) Gemstone x([\\d,]{1,12})!");

    /**
     * How many of the last procs the normal one is looked for in. Enough that a run of doubles is
     * not taken for the normal size, few enough that better gear is picked up within a vein or two.
     */
    private static final int WINDOW = 10;

    private final ArrayDeque<Integer> recent = new ArrayDeque<>();

    /** The proc in this chat line (color codes stripped), or null. */
    Proc read(String line) {
        Matcher m = LINE.matcher(line);
        if (!m.find()) return null;
        long parsed = Long.parseLong(m.group(3).replace(",", ""));
        if (parsed <= 0 || parsed > Integer.MAX_VALUE) return null;
        int amount = (int) parsed;
        return new Proc(m.group(2), amount, size(amount), amount * price(m.group(1), m.group(2)));
    }

    private int size(int amount) {
        recent.addLast(amount);
        if (recent.size() > WINDOW) recent.removeFirst();
        int normal = amount;
        for (int a : recent) normal = Math.min(normal, a);
        return Math.max(1, Math.round((float) amount / normal));
    }

    void reset() {
        recent.clear();
    }

    /** What an NPC pays for one, from Hypixel's item list: 80 of a tier make one of the next, at 80 times the price. */
    static long price(String tier, String gemstone) {
        long rough = switch (gemstone) {
            case "Ruby" -> 3;
            case "Amber", "Amethyst", "Jade", "Opal", "Sapphire" -> 4;
            case "Topaz" -> 5;
            default -> 6;
        };
        return switch (tier) {
            case "Rough" -> rough;
            case "Flawed" -> rough * 80;
            case "Fine" -> rough * 6_400;
            case "Flawless" -> rough * 512_000;
            default -> rough * 40_960_000;
        };
    }
}
