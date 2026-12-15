package net.alpaka.addons.features.gearcompare;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a SkyBlock item's lore says about it as gear: which slot it is worn in or which kind of
 * weapon or tool it is, and the stats at the top of its tooltip. Text only, so it can be tested
 * without a game.
 *
 * Hypixel writes the stats as the first block of the lore, one per line:
 * {@code Strength: +517 (+30) [+5] (+220) (+32) (+3,194.1)}. The first number is what the item gives
 * now; the brackets behind it only say where parts of it come from (hot potato books, Art of War,
 * the reforge, gemstones) and, dark gray at the end, what it gives inside a dungeon. Only the first
 * number is compared. The item's kind is the last line that names its rarity:
 * {@code a MYTHIC DUNGEON LONGSWORD a}, {@code SHINY LEGENDARY DUNGEON CHESTPLATE}.
 */
public final class GearText {
    private GearText() {
    }

    /** Where the item that is compared with a hovered one comes from. */
    public enum Source { ARMOR, EQUIPMENT, HELD }

    /** What a piece of gear is compared by: the slot it is worn in, or the kind of weapon or tool. */
    public enum Slot {
        HELMET(Source.ARMOR), CHESTPLATE(Source.ARMOR), LEGGINGS(Source.ARMOR), BOOTS(Source.ARMOR),
        // In the order of CurrentEquipment's four slots.
        NECKLACE(Source.EQUIPMENT), CLOAK(Source.EQUIPMENT), BELT(Source.EQUIPMENT), GLOVES(Source.EQUIPMENT),
        MELEE(Source.HELD), BOW(Source.HELD), WAND(Source.HELD), FISHING_ROD(Source.HELD),
        MINING_TOOL(Source.HELD), AXE(Source.HELD), FARMING_TOOL(Source.HELD), SHOVEL(Source.HELD);

        public final Source source;

        Slot(Source source) {
            this.source = source;
        }
    }

    /** One stat line: its name, the item's value, and "%" or "s" where Hypixel writes one. */
    public record Stat(String name, BigDecimal value, String unit) {
    }

    /** How much more (positive) or less (negative) of a stat the hovered item gives. */
    public record Delta(String name, BigDecimal change, String unit) {
        public boolean better() {
            return change.signum() > 0;
        }
    }

    /** The words Hypixel names an item's kind with, after its rarity. */
    private static final Map<String, Slot> KINDS = Map.ofEntries(
            Map.entry("HELMET", Slot.HELMET), Map.entry("CHESTPLATE", Slot.CHESTPLATE),
            Map.entry("LEGGINGS", Slot.LEGGINGS), Map.entry("BOOTS", Slot.BOOTS),
            Map.entry("NECKLACE", Slot.NECKLACE), Map.entry("CLOAK", Slot.CLOAK), Map.entry("BELT", Slot.BELT),
            Map.entry("GLOVES", Slot.GLOVES), Map.entry("BRACELET", Slot.GLOVES),
            Map.entry("SWORD", Slot.MELEE), Map.entry("LONGSWORD", Slot.MELEE),
            Map.entry("BOW", Slot.BOW), Map.entry("SHORTBOW", Slot.BOW), Map.entry("SHORT BOW", Slot.BOW),
            Map.entry("WAND", Slot.WAND),
            Map.entry("FISHING ROD", Slot.FISHING_ROD), Map.entry("FISHING WEAPON", Slot.FISHING_ROD),
            Map.entry("PICKAXE", Slot.MINING_TOOL), Map.entry("DRILL", Slot.MINING_TOOL), Map.entry("GAUNTLET", Slot.MINING_TOOL),
            Map.entry("AXE", Slot.AXE),
            Map.entry("HOE", Slot.FARMING_TOOL), Map.entry("FARMING TOOL", Slot.FARMING_TOOL),
            Map.entry("SHOVEL", Slot.SHOVEL));

    /**
     * The line naming the rarity and kind, with the recombobulator's scrambled letter on both sides
     * or not, "SHINY" in front of a shiny item, "DUNGEON" or "SLAYER" between, and the item id Hypixel
     * adds in some menus at the end.
     */
    private static final Pattern TYPE_LINE = Pattern.compile(
            "^(?:a )?(?:SHINY )?(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|VERY SPECIAL|SPECIAL|ULTIMATE|ADMIN)"
                    + "(?: DUNGEON| SLAYER)? ([A-Z][A-Z ]*?)(?: a)?(?: \\(ID \\w+\\))?$");

    /**
     * A stat line: a name, a signed number and its unit. Lines without a sign ("Gear Score: 713") are
     * not stats. Whatever follows the number is left alone: the brackets, or the stat's symbol that
     * another mod may have put behind it.
     */
    private static final Pattern STAT_LINE = Pattern.compile(
            "^([A-Z][A-Za-z]*(?: [A-Za-z]+)*): ([+-]\\d[\\d,]*(?:\\.\\d+)?)(%|s)?(?![\\w.,])");

    /** Lines that look like stats but describe something else. */
    private static final Set<String> NOT_STATS = Set.of("Piece Bonus");

    /**
     * How many lines may come before the stats: a header such as "Breaking Power 10" or "Farming
     * Tool" and the empty line under it, or a dungeon item's "Gear Score". Anything further down is
     * the item's description, which can hold lines that look like stats.
     */
    private static final int MAX_LINES_BEFORE_STATS = 4;

    /**
     * The item's slot or kind, by the last line of its plain lore that names its rarity; null for
     * anything that is not gear.
     */
    public static Slot slot(List<String> lore) {
        for (int i = lore.size() - 1; i >= 0; i--) {
            Matcher m = TYPE_LINE.matcher(stripColor(lore.get(i)).trim());
            if (m.matches()) return KINDS.get(m.group(1));
        }
        return null;
    }

    /** The stats at the top of the plain lore, in their order; empty when it does not start with any. */
    public static List<Stat> stats(List<String> lore) {
        int first = -1;
        for (int i = 0; i < lore.size() && i <= MAX_LINES_BEFORE_STATS; i++) {
            if (stat(lore.get(i)) != null) {
                first = i;
                break;
            }
        }
        if (first < 0) return List.of();
        Map<String, Stat> stats = new LinkedHashMap<>();
        // The block ends at the first empty line; the gemstone slots line and "Gear Score" inside it are passed over.
        for (int i = first; i < lore.size(); i++) {
            String line = stripColor(lore.get(i));
            if (line.isBlank()) break;
            Stat stat = stat(line);
            if (stat != null) stats.putIfAbsent(stat.name(), stat);
        }
        return List.copyOf(stats.values());
    }

    /** The stat a line gives, or null for any other line. */
    static Stat stat(String line) {
        Matcher m = STAT_LINE.matcher(stripColor(line));
        if (!m.find()) return null;
        String name = m.group(1);
        if (NOT_STATS.contains(name)) return null;
        BigDecimal value;
        try {
            value = new BigDecimal(m.group(2).replace(",", "").replace("+", ""));
        } catch (NumberFormatException e) {
            return null;
        }
        return new Stat(name, value, m.group(3) == null ? "" : m.group(3));
    }

    /** The name of the first stat, to find the stats among the lines of a tooltip; null without stats. */
    public static String firstStatName(List<Stat> stats) {
        return stats.isEmpty() ? null : stats.get(0).name();
    }

    /**
     * What changes when {@code other} is swapped for {@code hovered}: each stat the two give
     * different amounts of, a stat only one of them has counting as nothing on the other. In the
     * hovered item's order, then the ones only {@code other} has. Equal stats are left out.
     */
    public static List<Delta> diff(List<Stat> hovered, List<Stat> other) {
        Map<String, Stat> left = new LinkedHashMap<>();
        for (Stat stat : other) left.putIfAbsent(key(stat), stat);
        List<Delta> out = new ArrayList<>();
        for (Stat stat : hovered) {
            Stat was = left.remove(key(stat));
            add(out, stat.name(), stat.value().subtract(was == null ? BigDecimal.ZERO : was.value()), stat.unit());
        }
        for (Stat was : left.values()) add(out, was.name(), was.value().negate(), was.unit());
        return Collections.unmodifiableList(out);
    }

    private static void add(List<Delta> out, String name, BigDecimal change, String unit) {
        // Hypixel shows two decimals at most; anything finer is rounding, not a difference.
        BigDecimal rounded = change.setScale(2, RoundingMode.HALF_UP);
        if (rounded.signum() != 0) out.add(new Delta(name, rounded, unit));
    }

    /** A stat given as a percentage is not the same stat as a flat one of the same name. */
    private static String key(Stat stat) {
        return stat.name() + "|" + stat.unit();
    }

    /** "+25", "-10%", "+1,250.5": the change as the lore writes numbers. */
    public static String amount(Delta delta) {
        DecimalFormat format = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));
        return (delta.change().signum() > 0 ? "+" : "-") + format.format(delta.change().abs()) + delta.unit();
    }

    /** The text without Minecraft's § color codes, for lore that carries them inside its text. */
    static String stripColor(String text) {
        if (text.indexOf('§') < 0) return text;
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '§' && i + 1 < text.length()) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }
}
