package net.alpaka.addons.features.chestvalue;

import net.alpaka.addons.features.market.Coins;
import net.alpaka.addons.features.market.MarketKind;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a whole menu is worth: every SkyBlock item in it at what {@link
 * net.alpaka.addons.features.itemvalue.ItemValue} says one is worth, the same items added up into
 * one line, and each line's share of the total.
 *
 * Kept free of the game, so the sums can be checked in tests: the panel hands over what it read
 * from the slots.
 */
public final class ChestValue {
    private ChestValue() {}

    /** How the lines are ordered. */
    public enum Sort {
        VALUE("Value"),
        EACH("Price Each"),
        AMOUNT("Amount");

        public final String title;

        Sort(String title) {
            this.title = title;
        }

        public Sort next() {
            return values()[(ordinal() + 1) % values().length];
        }

        public static Sort of(int index) {
            return values()[Math.floorMod(index, values().length)];
        }
    }

    /**
     * One slot's stack: its SkyBlock id, the name it shows, how many, and what one is worth - NaN for
     * no price. {@code estimated} when some part of it has no price, so it is worth at least this.
     * {@code market} is where the price comes from when the item is priced as a whole, null when it
     * was added up from its parts. {@code handle} is the game's stack, which the sums ignore.
     */
    public record Stack(int slot, String id, String name, int count, double each, boolean estimated,
                        MarketKind market, Object handle) {
        boolean priced() {
            return !Double.isNaN(each) && each > 0;
        }
    }

    /**
     * The SkyBlock menus that hold the player's own items, by their title: chests (placed ones, the
     * Ender Chest pages and the dungeon reward chests), backpacks, sacks, the bags, the wardrobe, pets,
     * minions, a trade and the crafting table. Every other SkyBlock menu - the SkyBlock Menu, skill,
     * collection and recipe pages, shops - only shows items as buttons and pictures, so its value
     * means nothing.
     */
    public static boolean holdsOwnItems(String title) {
        // Hypixel puts the page in front of some titles now: "(1/6) Accessory Bag".
        String t = PAGE_FIRST.matcher(title.trim()).replaceFirst("");
        if (t.endsWith("Chest") || t.startsWith("Ender Chest") || t.contains("Backpack") || t.contains("Sack")
                || t.contains("Minion") || t.startsWith("You ")) return true;
        for (String prefix : OWN_ITEM_MENUS) if (t.startsWith(prefix)) return true;
        return false;
    }

    private static final Pattern PAGE_FIRST = Pattern.compile("^\\(\\d{1,4}/\\d+\\) ");

    private static final List<String> OWN_ITEM_MENUS = List.of("Accessory Bag", "Fishing Bag", "Potion Bag", "Quiver",
            "Personal Vault", "Wardrobe", "Pets", "Your Equipment", "Craft Item");

    /** A sack's line for what it holds of an item: "Stored: 1,234/465.7k". */
    private static final Pattern STORED = Pattern.compile("^Stored: ([\\d,.]+[kKmMbB]?)/");

    /**
     * How many of an item a sack holds, read from the item's lore, or -1 when the lore has no such
     * line. A sack shows each item once, as a single item, whatever it holds; the lore says how many.
     */
    public static long sackCount(List<String> lore) {
        for (String line : lore) {
            Matcher m = STORED.matcher(line.trim());
            if (!m.find()) continue;
            Double count = Coins.parseInput(m.group(1));
            return count == null ? -1 : Math.round(count);
        }
        return -1;
    }

    /** "Sack of Sacks" and the "Sacks" menu, the menus that list the sacks themselves rather than what is in them. */
    private static final Pattern SACK_OVERVIEW = Pattern.compile("^(?:\\(\\d+/\\d+\\) )?(?:Sack of Sacks|Sacks)(?: \\(\\d+/\\d+\\))?$");

    /** Whether a menu lists the player's sacks, whose contents the panel can add up instead. */
    public static boolean listsSacks(String title) {
        return SACK_OVERVIEW.matcher(title.trim()).matches();
    }

    /** Whether a slot of such a menu is a sack, by its name: "Large Mining Sack", "Dungeon Sack". */
    public static boolean isSack(String name) {
        String n = name.trim();
        return n.endsWith(" Sack") && !n.equals("Sack of Sacks");
    }

    private static final Pattern SACK_SIZE = Pattern.compile("^(?:Small|Medium|Large|Jumbo) ");

    /**
     * What a sack and its menu have in common, to find what was seen in it: the sack in the Sack of
     * Sacks is "Large Gemstone Sack", its menu "Gemstones Sack". Size gone, each word without its
     * plural "s", lower case: "gemstone sack" for both.
     */
    public static String sackKey(String name) {
        String n = SACK_SIZE.matcher(name.trim()).replaceFirst("");
        StringBuilder out = new StringBuilder();
        for (String word : n.toLowerCase(java.util.Locale.ROOT).split("\\s+")) {
            if (word.isEmpty()) continue;
            if (word.length() > 3 && word.endsWith("s")) word = word.substring(0, word.length() - 1);
            if (!out.isEmpty()) out.append(' ');
            out.append(word);
        }
        return out.toString();
    }

    /**
     * Sacks whose menu has a name of its own, by {@link #sackKey}: the Dwarven Sack opens as the
     * "Dwarven Mines Sack". Others are learned when the player opens a sack from the Sack of Sacks.
     */
    private static final Map<String, String> KNOWN_MENUS = Map.of("dwarven sack", "dwarven mine sack");

    /**
     * The {@link #sackKey} of the menu a sack opens: what was learned for it, a known one, or its own.
     */
    public static String menuKey(String sackName, Map<String, String> learned) {
        String key = sackKey(sackName);
        String menu = learned.get(key);
        if (menu != null) return menu;
        return KNOWN_MENUS.getOrDefault(key, key);
    }

    private static final Pattern GEM = Pattern.compile("^(Rough|Flawed|Fine|Flawless|Perfect) (\\w+) Gemstone$");

    /**
     * The SkyBlock id of one quality of a gemstone, by the name a sack's line is remembered under:
     * "Fine Ruby Gemstone" is FINE_RUBY_GEM. A gemstone sack shows each gemstone once with every
     * quality in its lore, so the slot's own id is only right for one of them. Null for other names.
     */
    public static String gemId(String name) {
        Matcher m = GEM.matcher(name.trim());
        if (!m.matches()) return null;
        return (m.group(1) + "_" + m.group(2) + "_GEM").toUpperCase(java.util.Locale.ROOT);
    }

    private static final Pattern RUNE_LEVEL = Pattern.compile(" (I{1,3})$");

    /** The level a rune sack's line names at its end, "Blood Rune II" is 2; 0 for no level. */
    public static int runeLevel(String name) {
        Matcher m = RUNE_LEVEL.matcher(name.trim());
        return m.find() ? m.group(1).length() : 0;
    }

    /** The same item from one or more slots, as one line of the list. */
    public static final class Entry {
        public final String id;
        public final String name;
        public final double each;
        public final MarketKind market;
        /** The first stack, for its icon and its colored name. */
        public final Object handle;
        public final List<Integer> slots = new ArrayList<>();
        public int count;
        public boolean estimated;

        Entry(Stack first) {
            this.id = first.id();
            this.name = first.name();
            this.each = first.each();
            this.market = first.market();
            this.handle = first.handle();
        }

        public boolean priced() {
            return !Double.isNaN(each) && each > 0;
        }

        public double total() {
            return priced() ? each * count : 0;
        }
    }

    /** The menu's lines, the priced ones in the chosen order, and what they come to. */
    public record Summary(List<Entry> priced, List<Entry> unpriced, double total, int stacks, int items) {
        public static final Summary EMPTY = new Summary(List.of(), List.of(), 0, 0, 0);

        /** Whether some item has no price, or is only partly priced, so the menu is worth at least the total. */
        public boolean incomplete() {
            if (!unpriced.isEmpty()) return true;
            for (Entry e : priced) if (e.estimated) return true;
            return false;
        }

        public double share(Entry entry) {
            return total > 0 ? entry.total() / total : 0;
        }

        /** The entry holding this slot, or null. */
        public Entry entryOf(int slot) {
            for (Entry e : priced) if (e.slots.contains(slot)) return e;
            for (Entry e : unpriced) if (e.slots.contains(slot)) return e;
            return null;
        }

        public boolean isEmpty() {
            return priced.isEmpty() && unpriced.isEmpty();
        }
    }

    /**
     * Adds the stacks up. Stacks are the same line when they are the same item under the same name
     * at the same price: sixty-four Enchanted Diamonds in five slots are one line, two Hyperions with
     * different upgrades are two.
     */
    public static Summary of(List<Stack> stacks, Sort sort) {
        Map<String, Entry> lines = new LinkedHashMap<>();
        int items = 0;
        for (Stack stack : stacks) {
            String key = stack.id() + '\u0000' + stack.name() + '\u0000'
                    + (stack.priced() ? Math.round(stack.each()) : "-");
            Entry entry = lines.computeIfAbsent(key, k -> new Entry(stack));
            entry.count += Math.max(1, stack.count());
            entry.estimated |= stack.estimated();
            entry.slots.add(stack.slot());
            items += Math.max(1, stack.count());
        }
        List<Entry> priced = new ArrayList<>();
        List<Entry> unpriced = new ArrayList<>();
        double total = 0;
        for (Entry e : lines.values()) {
            if (e.priced()) {
                priced.add(e);
                total += e.total();
            } else {
                unpriced.add(e);
            }
        }
        priced.sort(comparator(sort));
        unpriced.sort(Comparator.comparing((Entry e) -> -e.count).thenComparing(e -> e.name));
        return new Summary(List.copyOf(priced), List.copyOf(unpriced), total, stacks.size(), items);
    }

    static Comparator<Entry> comparator(Sort sort) {
        Comparator<Entry> byValue = Comparator.comparingDouble((Entry e) -> -e.total());
        Comparator<Entry> then = Comparator.comparing((Entry e) -> e.name).thenComparingInt(e -> e.slots.get(0));
        return switch (sort) {
            case VALUE -> byValue.thenComparing(then);
            case EACH -> Comparator.comparingDouble((Entry e) -> -e.each).thenComparing(byValue).thenComparing(then);
            case AMOUNT -> Comparator.comparingInt((Entry e) -> -e.count).thenComparing(byValue).thenComparing(then);
        };
    }

    /** The list as plain text, for the clipboard: a title line with the total, then one line per item. */
    public static String text(String title, Summary summary) {
        StringBuilder out = new StringBuilder();
        out.append(title).append(": ").append(summary.incomplete() ? "at least " : "")
                .append(Coins.full(Math.rint(summary.total()))).append(" coins (")
                .append(Coins.compact(summary.total())).append(")\n");
        for (Entry e : summary.priced()) {
            long percent = Math.round(summary.share(e) * 100);
            out.append(e.count > 1 ? e.count + "x " : "").append(e.name).append(" - ")
                    .append(e.estimated ? "~" : "").append(Coins.compact(e.total()))
                    .append(" (").append(percent < 1 ? "<1" : String.valueOf(percent)).append("%)\n");
        }
        for (Entry e : summary.unpriced()) {
            out.append(e.count > 1 ? e.count + "x " : "").append(e.name).append(" - no price\n");
        }
        return out.toString().stripTrailing();
    }
}
