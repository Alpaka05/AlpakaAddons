package net.alpaka.addons.features.itemvalue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.alpaka.addons.features.market.ItemIcons;
import net.alpaka.addons.features.market.MarketKind;
import net.alpaka.addons.utils.SkyblockUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * What an item is worth, part by part: the item itself at its lowest BIN or Bazaar price, and every
 * thing put on it since - enchantments, stars, gemstones, books, scrolls, the reforge stone - at what
 * each costs now. The parts add up to the item's value; nothing is discounted.
 *
 * Works from the item's SkyBlock data, the attributes Hypixel keeps on it (in 1.21 the custom data
 * component), handed over as JSON, so the arithmetic can be checked without the game.
 */
public final class ItemValue {
    private ItemValue() {}

    /** What the parts are grouped by, in the order they are listed when two are worth the same. */
    public enum Group {
        BASE("Base Item"),
        STARS("Stars"),
        ENCHANTMENTS("Enchantments"),
        GEMSTONES("Gemstones"),
        UPGRADES("Upgrades"),
        DRILL_PARTS("Drill Parts"),
        ROD_PARTS("Rod Parts"),
        REFORGE("Reforge"),
        COSMETICS("Cosmetics");

        public final String title;

        Group(String title) {
            this.title = title;
        }
    }

    /**
     * One part: what it is, how many, and what one costs now on which market - NaN and null when
     * there is no price for it. {@code id} is the item behind it, whose price history can be shown;
     * null for a part made of several things, such as opening gemstone slots. {@code note} says how a
     * price was worked out where that is not simply the market's.
     */
    public record Part(Group group, String label, String id, double count, double unit, MarketKind market,
                       boolean estimated, String note) {
        public double total() {
            return unit * count;
        }

        public boolean priced() {
            return !Double.isNaN(unit);
        }
    }

    /** An item's parts, the item itself first, and what they come to. */
    public record Breakdown(List<Part> parts) {
        public double total() {
            double sum = 0;
            for (Part part : parts) if (part.priced()) sum += part.total();
            return sum;
        }

        public double total(Group group) {
            double sum = 0;
            for (Part part : parts) if (part.group() == group && part.priced()) sum += part.total();
            return sum;
        }

        /**
         * Whether some part has no price, so the item is worth more than the total. Enchantments do
         * not count: one without a book on sale comes from the enchanting table, or is no longer
         * sold at all, and adds next to nothing either way.
         */
        public boolean incomplete() {
            for (Part part : parts) if (!part.priced() && part.group() != Group.ENCHANTMENTS) return true;
            return false;
        }
    }

    /** Where prices come from: {@link ItemPrices} in the game, a table in the tests. */
    public interface Prices {
        ItemPrices.Quote quote(String id);
    }

    /** What Hypixel's item list says about an item: {@link ItemIcons} in the game. */
    public interface Catalog {
        String name(String id);

        ItemIcons.Upgrades upgrades(String id);
    }

    // ---- What the data means --------------------------------------------------------------------

    /** Reforges that need a stone, by name in lower case without spaces or marks; the stone is used up. */
    private static final Map<String, String> REFORGE_STONES = Map.ofEntries(
            Map.entry("ambered", "AMBER_MATERIAL"),
            Map.entry("ancient", "PRECURSOR_GEAR"),
            Map.entry("auspicious", "ROCK_GEMSTONE"),
            Map.entry("beady", "BEADY_EYES"),
            Map.entry("blazing", "BLAZEN_SPHERE"),
            Map.entry("blessed", "BLESSED_FRUIT"),
            Map.entry("bloodshot", "SHRIVELED_CORNEA"),
            Map.entry("bloodsoaked", "PRESUMED_GALLON_OF_RED_PAINT"),
            Map.entry("blooming", "FLOWERING_BOUQUET"),
            Map.entry("bountiful", "GOLDEN_BALL"),
            Map.entry("bulky", "BULKY_STONE"),
            Map.entry("bustling", "SKYMART_BROCHURE"),
            Map.entry("buzzing", "CLIPPED_WINGS"),
            Map.entry("calcified", "CALCIFIED_HEART"),
            Map.entry("candied", "CANDY_CORN"),
            Map.entry("chomp", "KUUDRA_MANDIBLE"),
            Map.entry("coldfused", "ENTROPY_SUPPRESSOR"),
            Map.entry("cubic", "MOLTEN_CUBE"),
            Map.entry("deepfried", "HASHBROWN"),
            Map.entry("dimensional", "TITANIUM_TESSERACT"),
            Map.entry("dirty", "DIRT_BOTTLE"),
            Map.entry("earthy", "LARGE_WALNUT"),
            Map.entry("empowered", "SADAN_BROOCH"),
            Map.entry("erudite", "DAEDALUS_NOTES"),
            Map.entry("fabled", "DRAGON_CLAW"),
            Map.entry("fanged", "FULL_JAW_FANGING_KIT"),
            Map.entry("festive", "FROZEN_BAUBLE"),
            Map.entry("fleet", "DIAMONITE"),
            Map.entry("fortified", "METEOR_SHARD"),
            Map.entry("fruitful", "ONYX"),
            Map.entry("geometric", "GEOMETRIC_ODDITY"),
            Map.entry("giant", "GIANT_TOOTH"),
            Map.entry("gilded", "MIDAS_JEWEL"),
            Map.entry("glacial", "FRIGID_HUSK"),
            Map.entry("glistening", "SHINY_PRISM"),
            Map.entry("greaterspook", "BOO_STONE"),
            Map.entry("groovy", "MANGROVE_GEM"),
            Map.entry("headstrong", "SALMON_OPAL"),
            Map.entry("heated", "HOT_STUFF"),
            Map.entry("hyper", "ENDSTONE_GEODE"),
            Map.entry("jaded", "JADERALD"),
            Map.entry("jerrys", "JERRY_STONE"),
            Map.entry("loving", "RED_SCARF"),
            Map.entry("lucky", "LUCKY_DICE"),
            Map.entry("lunar", "MOONSTONE"),
            Map.entry("lustrous", "GLEAMING_CRYSTAL"),
            Map.entry("magnetic", "LAPIS_CRYSTAL"),
            Map.entry("majestic", "MORNING_DEW"),
            Map.entry("mantid", "MANTID_CLAW"),
            Map.entry("marshy", "MARSHROOM"),
            Map.entry("mithraic", "PURE_MITHRIL"),
            Map.entry("moil", "MOIL_LOG"),
            Map.entry("moonglade", "MOONGLADE_JEWEL"),
            Map.entry("mossy", "OVERGROWN_GRASS"),
            Map.entry("necrotic", "NECROMANCER_BROOCH"),
            Map.entry("overpriced", "OVERPRICED_DRINK"),
            Map.entry("perfect", "DIAMOND_ATOM"),
            Map.entry("pitchin", "PITCHIN_KOI"),
            Map.entry("precise", "OPTICAL_LENS"),
            Map.entry("refined", "REFINED_AMBER"),
            Map.entry("reinforced", "RARE_DIAMOND"),
            Map.entry("renowned", "DRAGON_HORN"),
            Map.entry("ridiculous", "RED_NOSE"),
            Map.entry("rooted", "BURROWING_SPORES"),
            Map.entry("royal", "DWARVEN_TREASURE"),
            Map.entry("salty", "SALT_CUBE"),
            Map.entry("scraped", "POCKET_ICEBERG"),
            Map.entry("snowy", "TERRY_SNOWGLOBE"),
            Map.entry("spiked", "DRAGON_SCALE"),
            Map.entry("spiritual", "SPIRIT_DECOY"),
            Map.entry("squeaky", "SQUEAKY_TOY"),
            Map.entry("stellar", "PETRIFIED_STARFALL"),
            Map.entry("sticky", "EXTREMELY_MILD_ADHESIVE"),
            Map.entry("stiff", "HARDENED_WOOD"),
            Map.entry("strengthened", "SEARING_STONE"),
            Map.entry("submerged", "DEEP_SEA_ORB"),
            Map.entry("sunny", "SUNSTONE"),
            Map.entry("suspicious", "SUSPICIOUS_VIAL"),
            Map.entry("thorny", "BLOOMING_THORNS"),
            Map.entry("toil", "TOIL_LOG"),
            Map.entry("trashy", "OVERFLOWING_TRASH_CAN"),
            Map.entry("treacherous", "RUSTY_ANCHOR"),
            Map.entry("undead", "PREMIUM_FLESH"),
            Map.entry("warped", "AOTE_STONE"),
            Map.entry("waxed", "BLAZE_WAX"),
            Map.entry("withered", "WITHER_BLOOD"));

    /** An item that takes an enchantment one level past what books go to, from {@code from} on. */
    private record Raise(String item, int from) {}

    private static final Map<String, Raise> RAISES = Map.of(
            "efficiency", new Raise("SIL_EX", 6),
            "scavenger", new Raise("GOLDEN_BOUNTY", 6),
            "pesterminator", new Raise("PESTHUNTING_GUIDE", 6),
            "luck_of_the_sea", new Raise("GOLD_BOTTLE_CAP", 7),
            "piscary", new Raise("TROUBLED_BUBBLE", 7),
            "frail", new Raise("SEVERED_PINCER", 7),
            "spiked_hook", new Raise("OCTOPUS_TENDRIL", 7),
            "charm", new Raise("CHAIN_END_TIMES", 6),
            "smite", new Raise("SEVERED_HAND", 7),
            "bane_of_arthropods", new Raise("ENSNARED_SNAIL", 7));

    /** Enchantments that gain their levels by use: only the first level was bought. */
    private static final Set<String> STACKING = Set.of("expertise", "compact", "cultivating", "champion", "hecatomb",
            "toxophilite", "absorb");

    /** Items whose Efficiency grows by use, so no Silex went into it. */
    private static final Set<String> EFFICIENCY_BY_USE = Set.of("PROMISING_SPADE");

    private static final String[] MASTER_STARS = {"FIRST_MASTER_STAR", "SECOND_MASTER_STAR", "THIRD_MASTER_STAR",
            "FOURTH_MASTER_STAR", "FIFTH_MASTER_STAR"};

    private static final Set<String> GEM_TYPES = Set.of("RUBY", "AMBER", "TOPAZ", "JADE", "SAPPHIRE", "AMETHYST",
            "JASPER", "OPAL", "ONYX", "AQUAMARINE", "CITRINE", "PERIDOT");

    private static final String[] RARITIES = {"COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC"};

    /** Upgrades counted by a number on the item, and the item each one is. */
    private static final String[][] COUNTED = {
            {"rarity_upgrades", "RECOMBOBULATOR_3000"},
            {"art_of_war_count", "THE_ART_OF_WAR"},
            {"artOfPeaceApplied", "THE_ART_OF_PEACE"},
            {"wood_singularity_count", "WOOD_SINGULARITY"},
            {"tuned_transmission", "TRANSMISSION_TUNER"},
            {"mana_disintegrator_count", "MANA_DISINTEGRATOR"},
            {"farming_for_dummies_count", "FARMING_FOR_DUMMIES"},
            {"polarvoid", "POLARVOID_BOOK"},
            {"bookworm_books", "BOOKWORM_BOOK"},
            {"jalapeno_count", "JALAPENO_BOOK"},
            {"ethermerge", "ETHERWARP_CONDUIT"},
            {"ethermerge", "ETHERWARP_MERGER"},
            {"wet_book_count", "WET_BOOK"},
            {"levelable_overclocks", "OVERCLOCKER_3000"},
            {"mithril_infusion", "MITHRIL_INFUSION"},
            {"free_will", "FREE_WILL"},
            {"divan_powder_coating", "DIVAN_POWDER_COATING"},
            {"sack_pss", "POCKET_SACK_IN_A_SACK"},
    };

    /** Maps each COUNTED JSON key to its bitmask in COUNTED so adding a row stays automatically in sync. */
    private static final Map<String, Integer> COUNTED_KEY_MASK;

    static {
        Map<String, Integer> map = new HashMap<>(COUNTED.length * 2);
        for (int i = 0; i < COUNTED.length; i++) {
            map.merge(COUNTED[i][0], 1 << i, (a, b) -> a | b);
        }
        COUNTED_KEY_MASK = Map.copyOf(map);
    }

    /**
     * Where a drill keeps its engine, fuel tank and upgrade module: as {"id": ...} under the first
     * name, and on drills from before that as the id in lower case under the second. Most drills
     * carry both, some only one of them.
     */
    private static final String[][] DRILL_PART_SLOTS = {
            {"engine", "drill_part_engine"},
            {"fuel_tank", "drill_part_fuel_tank"},
            {"upgrade_module", "drill_part_upgrade_module"},
    };

    /** Where a fishing rod keeps its hook, line and sinker. */
    private static final String[] ROD_PART_SLOTS = {"hook", "line", "sinker"};

    // ---- The breakdown --------------------------------------------------------------------------

    /** The item with this SkyBlock data, part by part. */
    public static Breakdown of(JsonObject data, Prices prices, Catalog catalog) {
        // Single pass over data's entries avoids ~45 separate Gson LinkedTreeMap BST lookups per item.
        String id = "";
        JsonElement petInfoEl = null;
        int upgradeLevel = 0;
        int dungeonItemLevel = 0;
        JsonObject enchantments = null;
        JsonObject gems = null;
        int hotPotatoCount = 0;
        int countedMask = 0;
        boolean hasStatsBook = false;
        JsonArray abilityScroll = null;
        JsonArray boosters = null;
        String powerAbilityScroll = "";
        String talismanEnrichment = "";
        boolean hasDrillPart = false;
        boolean hasRodPart = false;
        String modifier = "";
        String dyeItem = "";
        String skin = "";
        JsonObject runes = null;

        for (Map.Entry<String, JsonElement> e : data.entrySet()) {
            String key = e.getKey();
            JsonElement v = e.getValue();
            switch (key) {
                case "id" -> { if (v.isJsonPrimitive()) id = v.getAsString(); }
                case "petInfo" -> petInfoEl = v;
                case "upgrade_level" -> upgradeLevel = integer(v);
                case "dungeon_item_level" -> dungeonItemLevel = integer(v);
                case "enchantments" -> { if (v.isJsonObject()) enchantments = v.getAsJsonObject(); }
                case "gems" -> { if (v.isJsonObject()) gems = v.getAsJsonObject(); }
                case "hot_potato_count" -> hotPotatoCount = integer(v);
                case "stats_book" -> hasStatsBook = true;
                case "ability_scroll" -> { if (v.isJsonArray()) abilityScroll = v.getAsJsonArray(); }
                case "boosters" -> { if (v.isJsonArray()) boosters = v.getAsJsonArray(); }
                case "power_ability_scroll" -> { if (v.isJsonPrimitive()) powerAbilityScroll = v.getAsString(); }
                case "talisman_enrichment" -> { if (v.isJsonPrimitive()) talismanEnrichment = v.getAsString(); }
                case "engine", "drill_part_engine", "fuel_tank", "drill_part_fuel_tank",
                        "upgrade_module", "drill_part_upgrade_module" -> hasDrillPart = true;
                case "hook", "line", "sinker" -> hasRodPart = true;
                case "modifier" -> { if (v.isJsonPrimitive()) modifier = v.getAsString(); }
                case "dye_item" -> { if (v.isJsonPrimitive()) dyeItem = v.getAsString(); }
                case "skin" -> { if (v.isJsonPrimitive()) skin = v.getAsString(); }
                case "runes" -> { if (v.isJsonObject()) runes = v.getAsJsonObject(); }
                default -> {
                    Integer bit = COUNTED_KEY_MASK.get(key);
                    if (bit != null) countedMask |= bit;
                }
            }
        }

        Builder b = new Builder(prices, catalog);
        ItemIcons.Upgrades upgrades = id.isEmpty() ? null : catalog.upgrades(id);
        JsonObject pet = petInfoEl == null ? null : parsePetInfo(petInfoEl);
        if (pet != null) {
            pet(b, pet);
        } else {
            base(b, data, id, runes);
        }
        int starLevel = Math.max(upgradeLevel, dungeonItemLevel);
        if (starLevel > 0) stars(b, starLevel, upgrades);
        if (enchantments != null) enchantments(b, enchantments, id, upgrades);
        if (gems != null) gemstones(b, gems, upgrades);
        upgrades(b, data, hotPotatoCount, countedMask, hasStatsBook, abilityScroll, boosters, powerAbilityScroll, talismanEnrichment);
        if (hasDrillPart) drillParts(b, data);
        if (hasRodPart) rodParts(b, data);
        if (!modifier.isEmpty()) reforge(b, modifier);
        cosmetics(b, id, dyeItem, skin, runes);
        return new Breakdown(Collections.unmodifiableList(b.parts));
    }

    private static void base(Builder b, JsonObject data, String id, JsonObject runes) {
        if (id.isEmpty()) return;
        // A book is worth what is written in it, which the enchantments below count.
        if (id.equals("ENCHANTED_BOOK")) return;
        if (id.equals("RUNE") || id.equals("UNIQUE_RUNE")) {
            if (runes != null) {
                for (Map.Entry<String, JsonElement> e : runes.entrySet()) {
                    b.item(Group.BASE, runeId(e.getKey(), integer(e.getValue())), 1, "Base Item", null);
                }
            }
            return;
        }
        Variant variant = variant(id, data);
        if (variant != null) {
            ItemPrices.Quote q = b.prices.quote(variant.key());
            if (q != null) {
                b.parts.add(new Part(Group.BASE, "Base Item", id, 1, q.price(), q.market(), false, variant.note()));
                return;
            }
            // None sold lately: the ordinary item's price, which the rare form is worth far more than.
            ItemPrices.Quote plain = b.prices.quote(id);
            b.parts.add(new Part(Group.BASE, "Base Item", id, 1, plain == null ? Double.NaN : plain.price(),
                    plain == null ? null : plain.market(), true, variant.unpricedNote()));
            return;
        }
        b.item(Group.BASE, id, 1, "Base Item", null);
    }

    /**
     * An item Hypixel handed out in a rare form under the ordinary item's id, told apart by an
     * attribute only the rare form has. Its price is kept under {@code key}, worked out from what
     * items with that attribute sold for ({@code coflFilter} is SkyCofl's filter for them), since
     * the lowest BIN of the id is the ordinary item's.
     */
    public record Variant(String id, String attribute, String key, String coflFilter, String note, String unpricedNote) {}

    public static final List<Variant> VARIANTS = List.of(
            // Dctr's own Space Helmets carry an edition number and who he gave them to; the many
            // Space Helmets without one sell for a few percent of their price.
            new Variant("DCTR_SPACE_HELM", "edition", "DCTR_SPACE_HELM;PERSONALIZED", "Edition=1-100000",
                    "A personalized Space Helmet from Dctr, with an edition number: priced by what those sold for"
                            + " on the Auction House, not by the ordinary Space Helmet's lowest BIN.",
                    "A personalized Space Helmet from Dctr, but none sold lately: priced as an ordinary Space Helmet,"
                            + " so it is worth a lot more."));

    /** The rare form this item is, or null for an ordinary one. */
    static Variant variant(String id, JsonObject data) {
        for (Variant v : VARIANTS) {
            if (v.id().equals(id) && data.has(v.attribute())) return v;
        }
        return null;
    }

    /** A pet: the cheapest of its kind and rarity, its held item and its skin. */
    private static void pet(Builder b, JsonObject pet) {
        String type = string(pet, "type");
        String tier = string(pet, "tier");
        int rarity = rarityIndex(tier);
        if (!type.isEmpty() && rarity >= 0) {
            String key = type + ";" + rarity;
            String note = "The cheapest " + titleCase(tier) + " " + titleCase(type) + " on the Auction House, at any level.";
            b.item(Group.BASE, key, 1, "Base Item", note);
        }
        String held = string(pet, "heldItem");
        if (!held.isEmpty()) b.item(Group.UPGRADES, held, 1, null, null);
        String skin = string(pet, "skin");
        if (!skin.isEmpty()) b.item(Group.COSMETICS, "PET_SKIN_" + skin, 1, null, null);
    }

    private static int rarityIndex(String tier) {
        for (int i = 0; i < RARITIES.length; i++) {
            if (RARITIES[i].equals(tier)) return i;
        }
        return -1;
    }

    /**
     * Stars: the essence and items each star took, as the item list prices them, after what made it
     * a dungeon item where it had to become one first; then master stars past the fifth.
     */
    private static void stars(Builder b, int level, ItemIcons.Upgrades upgrades) {
        List<List<ItemIcons.Cost>> costs = upgrades == null ? List.of() : upgrades.stars();
        if (!costs.isEmpty()) {
            // Fast path: most items only spend a single essence type across conversion and stars.
            String singleItem = null;
            long singleAmount = 0;
            Map<String, Long> items = null;
            long coins = 0;
            long conversion = 0;
            List<ItemIcons.Cost> conv = upgrades.conversion();
            for (int i = 0; i < conv.size(); i++) {
                ItemIcons.Cost cost = conv.get(i);
                if (cost.coins()) {
                    coins += cost.amount();
                } else {
                    String item = cost.item();
                    long amt = cost.amount();
                    conversion += amt;
                    if (items != null) {
                        items.merge(item, amt, Long::sum);
                    } else if (singleItem == null || singleItem.equals(item)) {
                        singleItem = item;
                        singleAmount += amt;
                    } else {
                        items = new LinkedHashMap<>();
                        items.put(singleItem, singleAmount);
                        items.put(item, amt);
                    }
                }
            }
            int limit = Math.min(level, costs.size());
            for (int star = 0; star < limit; star++) {
                List<ItemIcons.Cost> starCosts = costs.get(star);
                for (int i = 0; i < starCosts.size(); i++) {
                    ItemIcons.Cost cost = starCosts.get(i);
                    if (cost.coins()) {
                        coins += cost.amount();
                    } else {
                        String item = cost.item();
                        long amt = cost.amount();
                        if (items != null) {
                            items.merge(item, amt, Long::sum);
                        } else if (singleItem == null || singleItem.equals(item)) {
                            singleItem = item;
                            singleAmount += amt;
                        } else {
                            items = new LinkedHashMap<>();
                            items.put(singleItem, singleAmount);
                            items.put(item, amt);
                        }
                    }
                }
            }
            String conversionId = conv.isEmpty() ? null : conv.get(0).item();
            if (items != null) {
                for (Map.Entry<String, Long> e : items.entrySet()) {
                    String note = e.getKey().equals(conversionId) && conversion > 0
                            ? "Includes " + conversion + " for turning it into a dungeon item first." : null;
                    b.item(Group.STARS, e.getKey(), e.getValue(), null, note);
                }
            } else if (singleItem != null) {
                String note = singleItem.equals(conversionId) && conversion > 0
                        ? "Includes " + conversion + " for turning it into a dungeon item first." : null;
                b.item(Group.STARS, singleItem, singleAmount, null, note);
            }
            if (coins > 0) b.coins(Group.STARS, "Coins", coins);
        }
        // Dungeon items take five stars of essence and up to five master stars after them. Without
        // the item list there is no telling, so master stars count from the sixth star on.
        if (costs.isEmpty() || costs.size() == 5) {
            for (int star = 5; star < Math.min(level, 10); star++) {
                b.item(Group.STARS, MASTER_STARS[star - 5], 1, null, null);
            }
        }
    }

    private static void enchantments(Builder b, JsonObject enchantments, String id, ItemIcons.Upgrades upgrades) {
        Map<String, Integer> ownMap = upgrades == null ? null : upgrades.enchantments();
        boolean hasOwn = ownMap != null && !ownMap.isEmpty();
        for (Map.Entry<String, JsonElement> e : enchantments.entrySet()) {
            String name = asciiLowerFast(e.getKey());
            int level = integer(e.getValue());
            if (level <= 0) continue;
            Integer own = hasOwn ? ownMap.get(name) : null;
            // What the item comes with cost nothing.
            if (own != null && own >= level) continue;
            enchantment(b, id, name, level, own == null ? 0 : own);
        }
    }

    /**
     * One enchantment: its book on the Bazaar if there is one at that level. Past the books, the item
     * that raises it a level at a time on top of the highest book; for one that grows by use, the
     * first level; otherwise two books of the level below for each level missing, which is how an
     * anvil gets there.
     */
    private static void enchantment(Builder b, String itemId, String name, int level, int own) {
        EnchantStrings es = enchantStrings(name);
        String label = es.displayName(level);
        String book = es.bookId(level);
        ItemPrices.Quote exact = b.prices.quote(book);
        if (exact != null) {
            b.parts.add(new Part(Group.ENCHANTMENTS, label, book, 1, exact.price(), exact.market(), false, null));
            return;
        }
        Raise raise = RAISES.get(name);
        if (raise != null && level >= raise.from() && !(name.equals("efficiency") && EFFICIENCY_BY_USE.contains(itemId))) {
            int start = Math.max(raise.from() - 1, own);
            int steps = level - start;
            ItemPrices.Quote item = b.prices.quote(raise.item());
            // The level it was raised from: a book, or one from the enchanting table, which is free.
            double[] below = start > own ? bookPrice(b, es, start) : new double[] {0, 0};
            boolean estimated = item == null || below[1] > 0;
            double total = below[0] + (item == null ? 0 : item.price() * steps);
            String note = (below[0] > 0 ? es.displayName(start) + " and " : "") + steps + " × " + b.name(raise.item()) + ".";
            b.parts.add(new Part(Group.ENCHANTMENTS, label, raise.item(), 1, item == null && below[0] == 0 ? Double.NaN : total,
                    item == null ? null : item.market(), estimated, note));
            return;
        }
        if (STACKING.contains(name) && level > 1) {
            String firstBook = es.bookId(1);
            ItemPrices.Quote first = b.prices.quote(firstBook);
            b.parts.add(new Part(Group.ENCHANTMENTS, label, firstBook, 1, first == null ? Double.NaN : first.price(),
                    first == null ? null : first.market(), false, "Gains its levels by use; counted as the first level's book."));
            return;
        }
        for (int lower = level - 1; lower >= 1; lower--) {
            String lowerBook = es.bookId(lower);
            ItemPrices.Quote q = b.prices.quote(lowerBook);
            if (q == null) continue;
            int books = 1 << Math.min(20, level - lower);
            b.parts.add(new Part(Group.ENCHANTMENTS, label, lowerBook, 1, q.price() * books, q.market(), true,
                    "No " + label + " on the Bazaar: counted as " + books + " × " + es.displayName(lower) + "."));
            return;
        }
        b.parts.add(new Part(Group.ENCHANTMENTS, label, null, 1, Double.NaN, null, false,
                "No book of it on the Bazaar right now; the low levels come from the enchanting table."));
    }

    /**
     * The price of the book at this level, or what the anvil makes of lower ones, and whether it had
     * to be made: {price, 1} then. A level no book is sold at comes from the enchanting table: 0.
     */
    private static double[] bookPrice(Builder b, EnchantStrings es, int level) {
        for (int lower = level; lower >= 1; lower--) {
            ItemPrices.Quote q = b.prices.quote(es.bookId(lower));
            if (q != null) return new double[] {q.price() * (1 << Math.min(20, level - lower)), lower < level ? 1 : 0};
        }
        return new double[] {0, 0};
    }

    /** Returns the index of '_' if {@code slot} matches [A-Z]+_\d+, otherwise -1. */
    private static int gemSlotSplit(String slot) {
        int len = slot.length();
        int under = slot.lastIndexOf('_');
        if (under <= 0 || under >= len - 1) return -1;
        for (int i = 0; i < under; i++) {
            char c = slot.charAt(i);
            if (c < 'A' || c > 'Z') return -1;
        }
        for (int i = under + 1; i < len; i++) {
            char c = slot.charAt(i);
            if (c < '0' || c > '9') return -1;
        }
        return under;
    }

    /** The gemstones in the item's slots, and what opening the slots that had to be opened cost. */
    private static void gemstones(Builder b, JsonObject gems, ItemIcons.Upgrades upgrades) {
        String singleGem = null;
        int singleCount = 0;
        Map<String, Integer> found = null;
        for (Map.Entry<String, JsonElement> e : gems.entrySet()) {
            String slot = e.getKey();
            int under = gemSlotSplit(slot);
            if (under < 0) continue;
            String quality = gemQuality(e.getValue());
            if (quality == null) continue;
            String prefix = slot.substring(0, under);
            // A slot of one kind holds that kind; a combat or mining slot says what it holds beside it.
            String type = GEM_TYPES.contains(prefix) ? prefix : string(gems, slot + "_gem");
            if (type.isEmpty()) continue;
            String gemId = quality + "_" + type + "_GEM";
            if (found != null) {
                found.merge(gemId, 1, Integer::sum);
            } else if (singleGem == null || singleGem.equals(gemId)) {
                singleGem = gemId;
                singleCount++;
            } else {
                found = new TreeMap<>();
                found.put(singleGem, singleCount);
                found.put(gemId, 1);
            }
        }
        if (found != null) {
            for (Map.Entry<String, Integer> e : found.entrySet()) b.item(Group.GEMSTONES, e.getKey(), e.getValue(), null, null);
        } else if (singleGem != null) {
            b.item(Group.GEMSTONES, singleGem, singleCount, null, null);
        }

        JsonElement unlockedEl = gems.get("unlocked_slots");
        JsonArray unlocked = unlockedEl != null && unlockedEl.isJsonArray() ? unlockedEl.getAsJsonArray() : null;
        if (unlocked == null || unlocked.isEmpty() || upgrades == null) return;
        // The item list names slots by kind in order: the second Jade slot is JADE_1.
        Map<String, List<ItemIcons.Cost>> bySlot = upgrades.gemSlotsByKey();
        if (bySlot.isEmpty()) return;
        List<ItemIcons.Cost> costs = new ArrayList<>();
        int slots = 0;
        for (JsonElement element : unlocked) {
            if (!element.isJsonPrimitive()) continue;
            List<ItemIcons.Cost> unlock = bySlot.get(element.getAsString());
            if (unlock == null || unlock.isEmpty()) continue;
            costs.addAll(unlock);
            slots++;
        }
        if (slots > 0) b.composite(Group.GEMSTONES, slots == 1 ? "Unlocked Slot" : "Unlocked Slots (" + slots + ")", costs);
    }

    private static final Set<String> GEM_QUALITIES = Set.of("ROUGH", "FLAWED", "FINE", "FLAWLESS", "PERFECT");

    /** A gemstone's quality, written plainly or, for one with an id of its own, inside an object. */
    private static String gemQuality(JsonElement value) {
        String quality = value.isJsonPrimitive() ? value.getAsString()
                : value.isJsonObject() ? string(value.getAsJsonObject(), "quality") : "";
        return GEM_QUALITIES.contains(quality) ? quality : null;
    }

    /** Books, scrolls and the other things applied to the item. */
    private static void upgrades(
            Builder b, JsonObject data, int potatoes, int countedMask, boolean hasStatsBook,
            JsonArray abilityScroll, JsonArray boosters, String powerAbilityScroll, String enrichment) {
        if (potatoes > 0) {
            b.item(Group.UPGRADES, "HOT_POTATO_BOOK", Math.min(potatoes, 10), null, null);
            if (potatoes > 10) b.item(Group.UPGRADES, "FUMING_POTATO_BOOK", potatoes - 10, null, null);
        }
        for (int mask = countedMask; mask != 0; mask &= mask - 1) {
            int idx = Integer.numberOfTrailingZeros(mask);
            String[] counted = COUNTED[idx];
            int count = integer(data, counted[0]);
            if (count > 0) b.item(Group.UPGRADES, counted[1], count, null, null);
        }
        // The book counts kills from the moment it is applied.
        if (hasStatsBook) b.item(Group.UPGRADES, "BOOK_OF_STATS", 1, null, null);
        if (abilityScroll != null) {
            for (JsonElement scroll : abilityScroll) {
                if (scroll.isJsonPrimitive()) b.item(Group.UPGRADES, scroll.getAsString(), 1, null, null);
            }
        }
        // Foraging boosters, written as "sweep" for the item SWEEP_BOOSTER.
        if (boosters != null) {
            for (JsonElement booster : boosters) {
                if (booster.isJsonPrimitive() && !booster.getAsString().isBlank()) {
                    b.item(Group.UPGRADES, booster.getAsString().toUpperCase(Locale.ROOT) + "_BOOSTER", 1, null, null);
                }
            }
        }
        if (!powerAbilityScroll.isEmpty()) {
            b.item(Group.UPGRADES, powerAbilityScroll.toUpperCase(Locale.ROOT), 1, null, null);
        }
        if (!enrichment.isEmpty()) {
            b.item(Group.UPGRADES, "TALISMAN_ENRICHMENT_" + enrichment.toUpperCase(Locale.ROOT), 1, null, null);
        }
    }

    /** The engine, fuel tank and upgrade module in a drill; they come out again, so they keep their price. */
    private static void drillParts(Builder b, JsonObject data) {
        for (String[] slot : DRILL_PART_SLOTS) {
            JsonElement value = data.get(slot[0]);
            String part = value != null && value.isJsonObject() ? string(value.getAsJsonObject(), "id") : "";
            if (part.isEmpty()) part = string(data, slot[1]);
            if (!part.isEmpty()) b.item(Group.DRILL_PARTS, part.toUpperCase(Locale.ROOT), 1, null, null);
        }
    }

    /**
     * The hook, line and sinker on a fishing rod. Each is kept as an object whose "part" is the
     * part's id in lower case, "titan_line"; they come off the rod again, so they keep their price.
     */
    private static void rodParts(Builder b, JsonObject data) {
        for (String slot : ROD_PART_SLOTS) {
            JsonElement value = data.get(slot);
            String part = value == null ? ""
                    : value.isJsonObject() ? string(value.getAsJsonObject(), "part")
                    : value.isJsonPrimitive() ? value.getAsString() : "";
            if (!part.isEmpty()) b.item(Group.ROD_PARTS, part.toUpperCase(Locale.ROOT), 1, null, null);
        }
    }

    /** The reforge stone, for a reforge that takes one; a reforge from the Blacksmith leaves nothing to sell. */
    private static void reforge(Builder b, String modifier) {
        String stone = REFORGE_STONES.get(asciiLettersLower(modifier));
        if (stone == null) return;
        b.item(Group.REFORGE, stone, 1, titleCase(modifier) + " Reforge", "Applied with " + b.name(stone) + ".");
    }

    /** Strips everything outside a-z after Locale.ROOT lowercasing without compiling a regex on ASCII. */
    private static String asciiLettersLower(String s) {
        int len = s.length();
        boolean alreadyClean = true;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 128) return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
            if (c < 'a' || c > 'z') {
                alreadyClean = false;
            }
        }
        if (alreadyClean) return s;
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') sb.append(c);
            else if (c >= 'A' && c <= 'Z') sb.append((char) (c + 32));
        }
        return sb.toString();
    }

    private static void cosmetics(Builder b, String id, String dye, String skin, JsonObject runes) {
        if (!dye.isEmpty()) b.item(Group.COSMETICS, dye, 1, null, null);
        if (!skin.isEmpty()) {
            // Written as the skin item's id, or without the _SKIN it ends in.
            ItemPrices.Quote q = b.prices.quote(skin);
            String skinId = skin;
            if (q == null) {
                String withSuffix = skin + "_SKIN";
                ItemPrices.Quote suffixed = b.prices.quote(withSuffix);
                if (suffixed != null) {
                    skinId = withSuffix;
                    q = suffixed;
                }
            }
            b.itemWithQuote(Group.COSMETICS, skinId, q, 1, null, null);
        }
        if (runes != null && !id.equals("RUNE") && !id.equals("UNIQUE_RUNE")) {
            for (Map.Entry<String, JsonElement> e : runes.entrySet()) {
                int lvl = integer(e.getValue());
                b.item(Group.COSMETICS, runeId(e.getKey(), lvl), 1, runeName(e.getKey(), lvl), null);
            }
        }
    }

    // ---- Names ----------------------------------------------------------------------------------

    /**
     * What an id is called: a book by its enchantment, "Champion I"; anything else by its name in
     * Hypixel's list, or one made from the id.
     */
    public static String nameOf(String id, Catalog catalog) {
        if (id.startsWith("ENCHANTMENT_")) {
            int lastUnder = id.lastIndexOf('_');
            int len = id.length();
            if (lastUnder > 12 && lastUnder < len - 1
                    && !hasLineTerminator(id, 12, lastUnder)
                    && isAllAsciiDigits(id, lastUnder + 1, len)) {
                int level = Integer.parseInt(id, lastUnder + 1, len, 10);
                return enchantmentName(asciiLowerFast(id.substring(12, lastUnder)), level);
            }
        }
        return catalogName(id, catalog);
    }

    private static boolean hasLineTerminator(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (SkyblockUtils.isLineTerminator(s.charAt(i))) return true;
        }
        return false;
    }

    private static boolean isAllAsciiDigits(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return from < to;
    }

    private static String asciiLowerFast(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 128) return s.toLowerCase(Locale.ROOT);
            if (c >= 'A' && c <= 'Z') {
                char[] out = s.toCharArray();
                for (int k = i; k < len; k++) {
                    char ch = out[k];
                    if (ch >= 128) return s.toLowerCase(Locale.ROOT);
                    if (ch >= 'A' && ch <= 'Z') out[k] = (char) (ch + 32);
                }
                return new String(out);
            }
        }
        return s;
    }

    private static final String[] ROMAN_TENS = {"", "X", "XX", "XXX"};
    private static final String[] ROMAN_ONES = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX"};
    private static final int ENCHANT_CACHE_LIMIT = 256;
    private static final int ENCHANT_MAX_CACHED_LEVEL = 12;

    private static final class EnchantStrings {
        final String upperPrefix;
        final String title;
        final AtomicReferenceArray<String> bookIds =
                new AtomicReferenceArray<>(ENCHANT_MAX_CACHED_LEVEL + 1);
        final AtomicReferenceArray<String> names =
                new AtomicReferenceArray<>(ENCHANT_MAX_CACHED_LEVEL + 1);

        EnchantStrings(String name) {
            this.upperPrefix = "ENCHANTMENT_" + name.toUpperCase(Locale.ROOT) + "_";
            String n = asciiLowerFast(name);
            // Ultimate enchantments are written without the word, but for the two named after it.
            if (n.startsWith("ultimate_") && !n.equals("ultimate_wise") && !n.equals("ultimate_jerry")) n = n.substring(9);
            this.title = switch (n) {
                case "pristine" -> "Prismatic";
                case "triple_strike" -> "Triple-Strike";
                default -> n.startsWith("turbo_") ? "Turbo-" + titleCase(n.substring(6)) : titleCase(n);
            };
        }

        String bookId(int level) {
            if (level >= 0 && level <= ENCHANT_MAX_CACHED_LEVEL) {
                String cached = bookIds.get(level);
                if (cached == null) {
                    cached = upperPrefix + level;
                    if (!bookIds.compareAndSet(level, null, cached)) {
                        cached = bookIds.get(level);
                    }
                }
                return cached;
            }
            return upperPrefix + level;
        }

        String displayName(int level) {
            if (level >= 0 && level <= ENCHANT_MAX_CACHED_LEVEL) {
                String cached = names.get(level);
                if (cached == null) {
                    cached = title + " " + roman(level);
                    if (!names.compareAndSet(level, null, cached)) {
                        cached = names.get(level);
                    }
                }
                return cached;
            }
            return title + " " + roman(level);
        }
    }

    private static final ConcurrentHashMap<String, EnchantStrings> ENCHANT_CACHE = new ConcurrentHashMap<>();

    private static EnchantStrings enchantStrings(String name) {
        EnchantStrings cached = ENCHANT_CACHE.get(name);
        if (cached != null) return cached;
        EnchantStrings built = new EnchantStrings(name);
        if (ENCHANT_CACHE.size() < ENCHANT_CACHE_LIMIT) {
            EnchantStrings existing = ENCHANT_CACHE.putIfAbsent(name, built);
            if (existing != null) return existing;
        }
        return built;
    }

    /** "ENCHANTMENT_ULTIMATE_WISE_5", the Bazaar's name for a book. */
    static String bookId(String name, int level) {
        return enchantStrings(name).bookId(level);
    }

    /** "Ultimate Wise V", "Soul Eater V", "Prismatic V": how the game writes an enchantment. */
    static String enchantmentName(String name, int level) {
        return enchantStrings(name).displayName(level);
    }

    private static String runeId(String type, int level) {
        return "RUNE_" + type.toUpperCase(Locale.ROOT) + "_" + level;
    }

    /** "Blood Rune III" for the rune BLOOD_2 at level 3; the number in its type only tells versions apart. */
    private static String runeName(String type, int level) {
        int end = type.length();
        if (end > 0 && SkyblockUtils.isLineTerminator(type.charAt(end - 1))) {
            return titleCase(type.replaceAll("_\\d+$", "").replace('_', ' ')) + " Rune " + roman(level);
        }
        int idx = end - 1;
        while (idx >= 0 && type.charAt(idx) >= '0' && type.charAt(idx) <= '9') idx--;
        if (idx >= 0 && idx < end - 1 && type.charAt(idx) == '_') {
            end = idx;
        }
        return titleCase(end == type.length() ? type : type.substring(0, end)) + " Rune " + roman(level);
    }

    static String roman(int n) {
        if (n <= 0 || n >= 40) return Integer.toString(n);
        return ROMAN_TENS[n / 10] + ROMAN_ONES[n % 10];
    }

    private static final int TITLE_CASE_CACHE_LIMIT = 512;
    private static final ConcurrentHashMap<String, String> TITLE_CASE_CACHE = new ConcurrentHashMap<>();

    /** "THE_ART_OF_WAR" or "art of war" as "The Art of War". */
    static String titleCase(String text) {
        String cached = TITLE_CASE_CACHE.get(text);
        if (cached != null) return cached;
        int len = text.length();
        // Fall back to exact Locale.ROOT splitting when non-ASCII or control characters (<= 0x1F)
        // are present, since String.trim() strips leading/trailing control characters too.
        for (int i = 0; i < len; i++) {
            char ch = text.charAt(i);
            if (ch < 0x20 || ch >= 0x7F) return titleCaseUnicode(text);
        }
        StringBuilder out = new StringBuilder(len);
        int wordIndex = 0;
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '_' || SkyblockUtils.isRegexSpace(c)) {
                i++;
                continue;
            }
            int start = i;
            while (i < len) {
                char ch = text.charAt(i);
                if (ch == '_' || SkyblockUtils.isRegexSpace(ch)) break;
                i++;
            }
            int wLen = i - start;
            if (out.length() > 0) out.append(' ');
            boolean small = wordIndex > 0 && isSmallTitleWord(text, start, wLen);
            for (int k = start; k < i; k++) {
                char ch = text.charAt(k);
                char lower = (ch >= 'A' && ch <= 'Z') ? (char) (ch + 32) : ch;
                if (k == start && !small) {
                    out.append((lower >= 'a' && lower <= 'z') ? (char) (lower - 32) : lower);
                } else {
                    out.append(lower);
                }
            }
            wordIndex++;
        }
        String result = out.toString();
        if (len <= 64 && TITLE_CASE_CACHE.size() < TITLE_CASE_CACHE_LIMIT) {
            TITLE_CASE_CACHE.putIfAbsent(text, result);
        }
        return result;
    }

    private static String titleCaseUnicode(String text) {
        String[] words = text.replace('_', ' ').trim().toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            boolean small = i > 0 && (w.equals("of") || w.equals("the") || w.equals("a") || w.equals("and") || w.equals("in"));
            if (small) out.append(w);
            else out.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return out.toString();
    }

    private static boolean isSmallTitleWord(String s, int start, int len) {
        return switch (len) {
            case 1 -> lowerAscii(s.charAt(start)) == 'a';
            case 2 -> (lowerAscii(s.charAt(start)) == 'o' && lowerAscii(s.charAt(start + 1)) == 'f')
                    || (lowerAscii(s.charAt(start)) == 'i' && lowerAscii(s.charAt(start + 1)) == 'n');
            case 3 -> (lowerAscii(s.charAt(start)) == 't' && lowerAscii(s.charAt(start + 1)) == 'h' && lowerAscii(s.charAt(start + 2)) == 'e')
                    || (lowerAscii(s.charAt(start)) == 'a' && lowerAscii(s.charAt(start + 1)) == 'n' && lowerAscii(s.charAt(start + 2)) == 'd');
            default -> false;
        };
    }

    private static char lowerAscii(char c) {
        return (c >= 'A' && c <= 'Z') ? (char) (c + 32) : c;
    }

    private static String catalogName(String id, Catalog catalog) {
        String name = catalog.name(id);
        if (name != null && !name.isBlank()) return name;
        if (id.startsWith("ESSENCE_")) return titleCase(id.substring(8)) + " Essence";
        if (id.startsWith("PET_SKIN_")) return titleCase(id.substring(9)) + " Skin";
        int semi = id.indexOf(';');
        if (semi >= 0) return titleCase(id.substring(0, semi));
        return titleCase(id);
    }

    // ---- Reading the data -----------------------------------------------------------------------

    /** The pet's own data, which Hypixel keeps as a JSON text inside the item's. */
    private static JsonObject parsePetInfo(JsonElement info) {
        try {
            if (info.isJsonPrimitive()) info = JsonParser.parseString(info.getAsString());
        } catch (RuntimeException e) {
            return null;
        }
        return info.isJsonObject() ? info.getAsJsonObject() : null;
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private static int integer(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null ? 0 : integer(e);
    }

    private static int integer(JsonElement e) {
        if (!e.isJsonPrimitive()) return 0;
        try {
            return e.getAsJsonPrimitive().isNumber() ? e.getAsInt() : Integer.parseInt(e.getAsString().trim());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    /** Collects the parts as they are priced. */
    private static final class Builder {
        final Prices prices;
        final Catalog catalog;
        final List<Part> parts = new ArrayList<>(16);

        Builder(Prices prices, Catalog catalog) {
            this.prices = prices;
            this.catalog = catalog;
        }

        /** {@code count} of one item at its price now, under its own name unless given another. */
        void item(Group group, String id, double count, String label, String note) {
            itemWithQuote(group, id, prices.quote(id), count, label, note);
        }

        void itemWithQuote(Group group, String id, ItemPrices.Quote q, double count, String label, String note) {
            parts.add(new Part(group, label != null ? label : name(id), id, count,
                    q == null ? Double.NaN : q.price(), q == null ? null : q.market(), false, note));
        }

        void coins(Group group, String label, long amount) {
            parts.add(new Part(group, label, null, 1, amount, null, false, null));
        }

        /** One part made of several costs, such as opening slots; what has no price is left out of it. */
        void composite(Group group, String label, List<ItemIcons.Cost> costs) {
            double total = 0;
            boolean missing = false;
            Map<String, Long> items = new LinkedHashMap<>();
            long coins = 0;
            for (ItemIcons.Cost cost : costs) {
                if (cost.coins()) {
                    coins += cost.amount();
                    continue;
                }
                items.merge(cost.item(), cost.amount(), Long::sum);
            }
            StringBuilder note = new StringBuilder();
            if (coins > 0) {
                total += coins;
                note.append(net.alpaka.addons.features.market.Coins.full(coins)).append(" coins");
            }
            for (Map.Entry<String, Long> e : items.entrySet()) {
                ItemPrices.Quote q = prices.quote(e.getKey());
                if (q == null) missing = true;
                else total += q.price() * e.getValue();
                if (note.length() > 0) note.append(", ");
                note.append(e.getValue()).append(" × ").append(name(e.getKey()));
            }
            note.append('.');
            parts.add(new Part(group, label, null, 1, total, null, missing, note.toString()));
        }

        /** The item's name in Hypixel's list, or one made from its id. */
        String name(String id) {
            return catalogName(id, catalog);
        }
    }
}
