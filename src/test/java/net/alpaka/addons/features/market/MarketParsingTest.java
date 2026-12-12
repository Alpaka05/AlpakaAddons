package net.alpaka.addons.features.market;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketParsingTest {

    // ---- Titles ---------------------------------------------------------------------------------

    @Test
    void recognisesTheMarketsByTitle() {
        assertEquals(MarketKind.AUCTION_HOUSE, MarketTitles.classify("Auctions Browser", null));
        assertEquals(MarketKind.AUCTION_HOUSE, MarketTitles.classify("Auctions: \"hyperion\"", null));
        assertEquals(MarketKind.AUCTION_HOUSE, MarketTitles.classify("BIN Auction View", null));
        assertEquals(MarketKind.BAZAAR, MarketTitles.classify("Bazaar ➜ Farming", null));
        assertEquals(MarketKind.BAZAAR, MarketTitles.classify("How many do you want?", null));
        assertEquals(MarketKind.BAZAAR, MarketTitles.classify("Are you sure?", MarketKind.BAZAAR));
        assertNull(MarketTitles.classify("Are you sure?", null));
        assertNull(MarketTitles.classify("Are you sure?", MarketKind.AUCTION_HOUSE));
    }

    @Test
    void leavesOtherMenusAlone() {
        assertNull(MarketTitles.classify("SkyBlock Menu", null));
        assertNull(MarketTitles.classify("Confirm Purchase", null));
        assertNull(MarketTitles.classify("Farming ➜ Wheat & Seeds", null));
        // Museum pages use the same arrow, even when reached from the Bazaar.
        assertNull(MarketTitles.classify("Museum ➜ Weapons", MarketKind.BAZAAR));
        assertNull(MarketTitles.classify("SkyBlock Menu", MarketKind.AUCTION_HOUSE));
    }

    @Test
    void genericTitlesCountOnlyFromInsideTheMarket() {
        assertEquals(MarketKind.AUCTION_HOUSE, MarketTitles.classify("Confirm Purchase", MarketKind.AUCTION_HOUSE));
        assertEquals(MarketKind.BAZAAR, MarketTitles.classify("Farming ➜ Wheat & Seeds", MarketKind.BAZAAR));
        assertNull(MarketTitles.classify("Confirm Purchase", MarketKind.BAZAAR));
    }

    // ---- Coins ----------------------------------------------------------------------------------

    @Test
    void readsCoinsAsPlayersTypeThem() {
        assertEquals(1_500_000.0, Coins.parseInput("1.5m"));
        assertEquals(250_000.0, Coins.parseInput("250k"));
        assertEquals(2_000_000_000.0, Coins.parseInput("2B"));
        assertEquals(12_000.0, Coins.parseInput("12,000"));
        assertEquals(64.0, Coins.parseInput(" 64 "));
        assertNull(Coins.parseInput("abc"));
        assertNull(Coins.parseInput("k"));
        assertNull(Coins.parseInput(""));
    }

    @Test
    void readsADecimalCommaAsAPoint() {
        assertEquals(1_500_000.0, Coins.parseInput("1,5m"));
        assertEquals(2_250.0, Coins.parseInput("2,25k"));
        assertEquals(1.5, Coins.parseInput("1,5"));
        assertEquals(2_500_000_000.0, Coins.parseInput("2,5B"));
        // Three digits after a comma separate thousands.
        assertEquals(1_500_000.0, Coins.parseInput("1,500,000"));
        assertEquals(1_500.0, Coins.parseInput("1,500"));
        assertEquals(1_500_000.0, Coins.parseInput("1,500k"));
    }

    @Test
    void writesCoinsShort() {
        assertEquals("950", Coins.compact(950));
        assertEquals("5.3", Coins.compact(5.3));
        assertEquals("12.5k", Coins.compact(12_500));
        assertEquals("1.25M", Coins.compact(1_250_000));
        assertEquals("1M", Coins.compact(999_700));
        assertEquals("3.1B", Coins.compact(3_100_000_000.0));
        assertEquals("1,500,000", Coins.full(1_500_000));
    }

    // ---- Sign prompts ---------------------------------------------------------------------------

    @Test
    void recognisesHypixelsSignPrompts() {
        // The Auction House's and the Bazaar's search: two lines for the answer.
        SignPrompt search = SignPrompt.of(new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"});
        assertEquals(SignPrompt.Type.SEARCH, search.type());
        assertEquals(2, search.inputLines());
        assertEquals("Enter query", search.question());
        assertEquals("Search the Bazaar", search.heading(MarketKind.BAZAAR, null));

        SignPrompt oneLine = SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Enter query", ""});
        assertEquals(SignPrompt.Type.SEARCH, oneLine.type());
        assertEquals(1, oneLine.inputLines());

        assertEquals(SignPrompt.Type.PRICE, SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Your bid", ""}).type());
        assertEquals(SignPrompt.Type.AMOUNT, SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Enter amount", "to order"}).type());
        assertEquals(SignPrompt.Type.PRICE, SignPrompt.of(new String[] {"", "^^Flipping^^", "Enter price", "per unit"}).type());
        assertNull(SignPrompt.of(new String[] {"Welcome", "to my", "island", ""}));
    }

    /** Six pixels a character and fifteen to a line, roughly the vanilla font on a sign. */
    private static int width(String text) {
        return text.length() * 6;
    }

    @Test
    void splitsALongSearchAtASpace() {
        SignPrompt search = SignPrompt.of(new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"});
        assertArrayEquals(new String[] {"hyperion", ""}, search.split("hyperion", MarketParsingTest::width, 90));
        assertArrayEquals(new String[] {"withered dark", "claymore"},
                search.split("withered dark claymore", MarketParsingTest::width, 90));
        // A word longer than a line would come back as two words, so it does not fit.
        assertNull(search.split("abcdefghijklmnopq", MarketParsingTest::width, 90));
        assertNull(search.split("one two three four five six seven", MarketParsingTest::width, 90));
    }

    @Test
    void aPriceHasOneLine() {
        SignPrompt price = SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Your bid", ""});
        assertArrayEquals(new String[] {"1.5m"}, price.split("1.5m", MarketParsingTest::width, 90));
        assertNull(price.split("1000000000000000", MarketParsingTest::width, 90));
    }

    /** The Auction House's price sign, the same for a Buy It Now auction and one taking bids. */
    private static final String[] AUCTION_PRICE = {"", "^^^^^^^^^^^^^^^", "Your auction", "starting bid"};

    @Test
    void theAuctionPriceIsHeadedByTheMenuItCameFrom() {
        SignPrompt price = SignPrompt.of(AUCTION_PRICE);
        assertEquals(SignPrompt.Type.PRICE, price.type());
        assertEquals(1, price.inputLines());
        assertEquals("Buy It Now Price", price.heading(MarketKind.AUCTION_HOUSE, "Create BIN Auction"));
        assertEquals("Starting Bid", price.heading(MarketKind.AUCTION_HOUSE, "Create Auction"));
        assertEquals("Set Your Price", price.heading(null, null));
        assertEquals("Confirm", price.confirmLabel());
        assertEquals("Your auction starting bid", price.subtitle("Create Auction"));
        assertEquals("Buyers pay this at once", price.subtitle("Create BIN Auction"));

        SignPrompt bid = SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Your bid", ""});
        assertEquals("Place Your Bid", bid.heading(MarketKind.AUCTION_HOUSE, "BIN Auction View"));
        assertEquals("Bid", bid.confirmLabel());
    }

    @Test
    void numbersGoOnTheSignInPlainDigits() {
        SignPrompt price = SignPrompt.of(AUCTION_PRICE);
        assertEquals("4000000", price.answer("4m"));
        assertEquals("1500000", price.answer("1.5M"));
        assertEquals("1100000", price.answer("1.1m"));
        assertEquals("12000", price.answer("12,000"));
        assertEquals("3.25", price.answer("3.25"));
        assertEquals("2000000000", price.answer("2b"));
        // Not a number: as typed, for Hypixel to answer.
        assertEquals("abc", price.answer("abc"));

        SignPrompt amount = SignPrompt.of(new String[] {"", "^^^^^^^^^^^^^^^", "Enter amount", "to order"});
        assertEquals("1500", amount.answer("1.5k"));
        assertEquals("64", amount.answer("64"));

        SignPrompt search = SignPrompt.of(new String[] {"", "", "^^^^^^^^^^^^^^^", "Enter query"});
        assertEquals("4m", search.answer("4m"));
    }

    @Test
    void writesPlainDigits() {
        assertEquals("4000000", Coins.plain(4_000_000, true));
        assertEquals("0.1", Coins.plain(0.1, true));
        assertEquals("153420.2", Coins.plain(153_420.2, true));
        assertEquals("1500", Coins.plain(1499.6, false));
    }

    // ---- Price history --------------------------------------------------------------------------

    @Test
    void readsSkyCoflsBazaarHistoryOldestFirst() {
        List<PriceHistory.Point> points = PriceHistory.parseBazaar("""
                [{"buy":153227.1,"sell":149916.5,"timestamp":"2026-10-22T17:35:22.805"},
                 {"buy":0,"sell":149000.0,"timestamp":"2026-10-22T17:30:22.799"},
                 {"buy":0,"sell":0,"timestamp":"2026-10-22T17:25:22.799"}]""");
        assertEquals(2, points.size());
        assertTrue(points.get(0).timeMs() < points.get(1).timeMs());
        // No orders means no price, not a price of zero.
        assertTrue(Double.isNaN(points.get(0).first()));
        assertEquals(153227.1, points.get(1).first());
        assertEquals(1792690522805L, points.get(1).timeMs());
    }

    @Test
    void readsSkyCoflsAuctionHistory() {
        List<PriceHistory.Point> points = PriceHistory.parseAuction("""
                [{"min":750000000.0,"max":1.0222222E+09,"avg":920407407.3,"volume":3,"time":"2026-10-15T19:00:00"},
                 {"min":990000000.0,"max":1.5E+09,"avg":1085416666.3,"volume":6,"time":"2026-10-15T20:00:00"}]""");
        assertEquals(2, points.size());
        assertEquals(920407407.3, points.get(0).first());
        assertEquals(750000000.0, points.get(0).second());
    }

    @Test
    void asksSkyCoflForTheRightRange() {
        long now = 1792690522805L;
        assertEquals("https://sky.coflnet.com/api/bazaar/ENCHANTED_HAY_BALE/history/week",
                PriceHistory.url(MarketKind.BAZAAR, "ENCHANTED_HAY_BALE", PriceHistory.Range.WEEK, now));
        assertEquals("https://sky.coflnet.com/api/bazaar/COAL/history?start=2026-09-22T17:00:00&end=2026-10-22T17:00:00",
                PriceHistory.url(MarketKind.BAZAAR, "COAL", PriceHistory.Range.MONTH, now));
        assertEquals("https://sky.coflnet.com/api/item/price/HYPERION/history/full",
                PriceHistory.url(MarketKind.AUCTION_HOUSE, "HYPERION", PriceHistory.Range.ALL, now));
    }

    @Test
    void averagesALongHistoryDown() {
        List<PriceHistory.Point> points = new ArrayList<>();
        for (int i = 0; i < 1000; i++) points.add(new PriceHistory.Point(i, i, Double.NaN));
        List<PriceHistory.Point> small = PriceGraph.downsample(points, 100);
        assertEquals(100, small.size());
        assertEquals(4.5, small.get(0).first());
        assertTrue(Double.isNaN(small.get(0).second()));
    }

    @Test
    void findsSkyCoflsTagForAnItem() {
        assertEquals("PET_LION", ItemTags.petTag("{\"type\":\"LION\",\"tier\":\"LEGENDARY\"}"));
        assertEquals("HYPERION", ItemTags.expand("HYPERION", ""));
        assertNull(ItemTags.expand("RUNE", ""));
        ItemTags.index("""
                [{"name":"Enchanted Hay Bale","tag":"ENCHANTED_HAY_BALE","flags":"BAZAAR, GLOWING"},
                 {"name":"null","tag":"LOG_2:2","flags":"AUCTION"},
                 {"name":"Hyperion","tag":"HYPERION","flags":"AUCTION"}]""");
        assertEquals("ENCHANTED_HAY_BALE", ItemTags.lookup("Enchanted Hay Bale", MarketKind.BAZAAR));
        assertEquals("HYPERION", ItemTags.lookup("hyperion", MarketKind.AUCTION_HOUSE));
        assertNull(ItemTags.lookup("null", MarketKind.AUCTION_HOUSE));
    }

    @Test
    void namesEnchantmentsAsTheBazaarFindsThem() {
        assertEquals("Chimera IV", ItemTags.enchantmentName("chimera 4 enchant", "ENCHANTMENT_ULTIMATE_CHIMERA_4"));
        assertEquals("Luck of the Sea III", ItemTags.enchantmentName("luck of the sea 3 enchant", "ENCHANTMENT_LUCK_OF_THE_SEA_3"));
        assertEquals("Bobbin' Time V", ItemTags.enchantmentName("bobbin' time 5 enchant", "ENCHANTMENT_ULTIMATE_BOBBIN_TIME_5"));
        assertEquals("Turbo-Wheat V", ItemTags.enchantmentName("turbo wheat 5 enchant", "ENCHANTMENT_TURBO_WHEAT_5"));
        assertEquals("Sharpness VII", ItemTags.enchantmentName("sharpness 7 enchant", "ENCHANTMENT_SHARPNESS_7"));
        assertEquals("Fortune X", ItemTags.enchantmentName("fortune 10 enchant", "ENCHANTMENT_FORTUNE_10"));
        assertEquals("Enchantment Table", ItemTags.enchantmentName("Enchantment Table", "ENCHANTMENT_TABLE"));
        assertEquals("Counter-Strike V", ItemTags.enchantmentName("counter strike 5 enchant", "ENCHANTMENT_COUNTER_STRIKE_5"));
        assertEquals("Looting VII", ItemTags.enchantmentName("looting new 7 enchant", "ENCHANTMENT_LOOTING_NEW_7"));
        assertEquals("One For All I", ItemTags.enchantmentName("one for all 1 enchant", "ENCHANTMENT_ULTIMATE_ONE_FOR_ALL_1"));
        // Runes without their level, ids and grey-marked copies not at all.
        assertEquals("Tidal Rune", ItemTags.searchName("Tidal Rune I", "Tidal Rune I", "RUNE_TIDAL"));
        assertEquals("Turkey Rune", ItemTags.searchName("◆ Turkey Rune III", "◆ Turkey Rune III", "RUNE_TURKEY"));
        assertNull(ItemTags.searchName("FACTION_RABBIT_SUNSET", "FACTION_RABBIT_SUNSET", "FACTION_RABBIT_SUNSET"));
        assertNull(ItemTags.searchName("Booster Cookie §8(Untradable)", "Booster Cookie (Untradable)", "BOOSTER_COOKIE"));
        assertEquals("X", ItemTags.searchName("X", "X", "X"));
        ItemTags.index("""
                [{"name":"chimera 4 enchant","tag":"ENCHANTMENT_ULTIMATE_CHIMERA_4","flags":"BAZAAR"}]""");
        assertEquals(List.of("Chimera IV"), ItemTags.names(MarketKind.BAZAAR));
        assertEquals("ENCHANTMENT_ULTIMATE_CHIMERA_4", ItemTags.lookup("Chimera IV", MarketKind.BAZAAR));
        assertEquals("ENCHANTMENT_ULTIMATE_CHIMERA_4", ItemTags.lookup("chimera 4 enchant", MarketKind.BAZAAR));
    }

    @Test
    void theAuctionHousesSuggestionsLeaveOutPlainMinecraftItems() {
        ItemIcons.Catalog catalog = ItemIcons.index(com.google.gson.JsonParser.parseString("""
                {"items":[
                 {"id":"DIAMOND_SWORD","material":"DIAMOND_SWORD","name":"Diamond Sword"},
                 {"id":"WOOL:6","material":"WOOL","durability":6,"name":"Pink Wool"},
                 {"id":"HYPERION","material":"IRON_SWORD","name":"Hyperion"},
                 {"id":"DRAGON_EGG","material":"PAPER","name":"Dragon Egg"},
                 {"id":"NETHER_STAR","material":"NETHER_STAR","name":"Nether Star","museum":true},
                 {"id":"ENCHANTED_BOOK","material":"ENCHANTED_BOOK","name":"Enchanted Book"},
                 {"id":"CACTUS","material":"CACTUS","name":"Cactus"},
                 {"id":"BUILDER_CACTUS","material":"SKULL_ITEM","durability":3,"name":"Cactus"}]}"""));
        assertTrue(catalog.vanilla("DIAMOND_SWORD"));
        assertTrue(catalog.vanilla("WOOL:6"));
        // Not in Hypixel's list, but a damage value: a plain item.
        assertTrue(catalog.vanilla("WOOL:0"));
        assertFalse(catalog.vanilla("HYPERION"));
        // Named like a block, made of paper: SkyBlock's own.
        assertFalse(catalog.vanilla("DRAGON_EGG"));
        assertFalse(catalog.vanilla("NETHER_STAR"));
        assertFalse(catalog.vanilla("ENCHANTED_BOOK"));
        // SkyCofl's own tags, which Hypixel's list does not have.
        assertFalse(catalog.vanilla("PET_LION"));

        ItemTags.index("""
                [{"name":"Diamond Sword","tag":"DIAMOND_SWORD","flags":"AUCTION"},
                 {"name":"Wool","tag":"WOOL:0","flags":"AUCTION"},
                 {"name":"Hyperion","tag":"HYPERION","flags":"AUCTION"},
                 {"name":"Cactus","tag":"CACTUS","flags":"AUCTION"},
                 {"name":"Cactus","tag":"BUILDER_CACTUS","flags":"AUCTION"}]""");
        // The cactus head is SkyBlock's, so the name stays.
        assertEquals(List.of("Hyperion", "Cactus"), ItemTags.withoutVanilla(ItemTags.auctionTags(), catalog::vanilla));
    }

    @Test
    void anOddEntryInHypixelsItemListIsSkippedNotTheWholeList() {
        ItemIcons.Catalog catalog = ItemIcons.index(com.google.gson.JsonParser.parseString("""
                {"items":[
                 {"id":"ODD_DURABILITY","material":"PAPER","name":"Odd","durability":{"x":1}},
                 {"id":"ODD_MUSEUM","material":"PAPER","name":"Odder","museum":{"donated":true}},
                 {"id":"ODD_GLOW","material":"PAPER","name":"Oddest","glowing":{}},
                 {"id":"HYPERION","material":"IRON_SWORD","name":"Hyperion"}]}"""));
        assertNotNull(catalog.byId().get("HYPERION"));
        assertEquals("Hyperion", catalog.names().get("HYPERION"));
        assertNull(catalog.byId().get("ODD_DURABILITY"));
        assertFalse(catalog.ids().contains("ODD_MUSEUM"));
        assertNull(catalog.byId().get("ODD_GLOW"));
    }

    @Test
    void suggestionIconsGoByTagNotByName() {
        ItemIcons.Catalog catalog = ItemIcons.index(com.google.gson.JsonParser.parseString("""
                {"items":[
                 {"id":"STARRED_BONZO_MASK","material":"SKULL_ITEM","durability":3,"name":"Bonzo's Mask","glowing":true},
                 {"id":"BONZO_MASK","material":"SKULL_ITEM","durability":3,"name":"Bonzo's Mask"},
                 {"id":"PET_SKIN_SHEEP_LIGHT_GREEN","material":"SKULL_ITEM","durability":3,"name":"Light Green Sheep Skin"},
                 {"id":"LUMBERJACK_RING","material":"PAPER","name":"Lumberjack Ring",
                  "item_model":"hypixel_skyblock:item/accessories/lumberjack/lumberjack_ring"}]}"""));
        assertEquals("hypixel_skyblock:item/accessories/lumberjack/lumberjack_ring", catalog.byId().get("LUMBERJACK_RING").model());
        assertNull(catalog.byId().get("BONZO_MASK").model());
        // Two items of one name: by name the first wins, by tag each is itself.
        assertTrue(catalog.byName().get("bonzo's mask").glowing());
        assertFalse(catalog.byId().get("BONZO_MASK").glowing());
        assertNotNull(catalog.byId().get("PET_SKIN_SHEEP_LIGHT_GREEN"));

        assertEquals("enchanted_book", ItemIcons.plain("ENCHANTMENT_SMOLDERING_5", "Smoldering V").material());
        assertEquals("splash_potion", ItemIcons.plain("POTION_damage", "Damage IV Splash Potion").material());
        assertEquals("potion", ItemIcons.plain("POTION_burning", "Burning I Potion").material());
        ItemIcons.Info wool = ItemIcons.plain("WOOL:6", "Pink Wool");
        assertEquals("WOOL", wool.material());
        assertEquals(6, wool.damage());
        assertNull(ItemIcons.plain("PET_GRIFFIN", "Griffin"));
    }

    @Test
    void keepsTheNeuRepositorysAnswersOnDiskForAWhile() {
        long now = 100L * 24 * 3_600_000L;
        long day = 24 * 3_600_000L;
        NeuItems.readKept("""
                {"items":{
                  "TEST_KEPT_FRESH":{"at":%d,"look":{"material":"player_head","damage":3,"skin":"ewogIA==","glowing":true,"model":"hypixel:x"}},
                  "TEST_KEPT_STALE":{"at":%d,"look":{"material":"stone"}},
                  "TEST_KEPT_MISSING":{"at":%d},
                  "TEST_KEPT_MISSING_OLD":{"at":%d}}}""".formatted(now - day, now - 20 * day, now - day, now - 5 * day), now);
        assertTrue(NeuItems.missing("TEST_KEPT_MISSING"));
        // Too old: asked for again.
        assertFalse(NeuItems.missing("TEST_KEPT_MISSING_OLD"));
        String written = NeuItems.keptJson(now);
        assertTrue(written.contains("TEST_KEPT_FRESH") && written.contains("TEST_KEPT_MISSING"), written);
        assertFalse(written.contains("TEST_KEPT_STALE") || written.contains("TEST_KEPT_MISSING_OLD"), written);
        // What was written reads back the same.
        assertTrue(written.contains("\"skin\":\"ewogIA==\"") && written.contains("\"model\":\"hypixel:x\""), written);

        // After failures GitHub gets a minute, then longer, never more than a quarter of an hour.
        assertEquals(60_000L, NeuItems.pause(1));
        assertEquals(120_000L, NeuItems.pause(2));
        assertEquals(15 * 60_000L, NeuItems.pause(50));
    }

    @Test
    void findsPetsRunesAndShardsInTheNeuRepository() {
        List<String> pet = NeuItems.candidates("PET_GRIFFIN", null);
        assertEquals("GRIFFIN;4", pet.get(0));
        assertTrue(pet.contains("GRIFFIN;0"));
        assertEquals("PET_GRIFFIN", pet.get(pet.size() - 1));
        assertEquals(List.of("PET_SKIN_TIGER_TWILIGHT"), NeuItems.candidates("PET_SKIN_TIGER_TWILIGHT", null));
        assertEquals(List.of("PET_ITEM_BIG_TEETH_COMMON"), NeuItems.candidates("PET_ITEM_BIG_TEETH_COMMON", null));
        assertEquals(List.of("TIDAL_RUNE;1", "TIDAL_RUNE;2", "TIDAL_RUNE;3", "RUNE_TIDAL"), NeuItems.candidates("RUNE_TIDAL", null));
        assertEquals("SMITTEN_RUNE;3", NeuItems.candidates("UNIQUE_RUNE_SMITTEN", null).get(0));
        assertEquals(List.of("FIERY_BURST_RUNE;1", "RUNE_FIERY_BURST_1"), NeuItems.candidates("RUNE_FIERY_BURST_1", null));

        Map<String, String> shards = NeuItems.shardIds("""
                [{"stock":"SHARD_CRETAN_BULL","id":"ATTRIBUTE_SHARD_MYTHOLOGICAL_RESISTANCE;1"},
                 {"stock":"ENCHANTMENT_SHARPNESS_5","id":"SHARPNESS;5"}]""");
        assertEquals(Map.of("SHARD_CRETAN_BULL", "ATTRIBUTE_SHARD_MYTHOLOGICAL_RESISTANCE;1"), shards);
        assertEquals("ATTRIBUTE_SHARD_MYTHOLOGICAL_RESISTANCE;1", NeuItems.candidates("SHARD_CRETAN_BULL", shards).get(0));

        ItemIcons.Info head = NeuItems.parse("""
                {"itemid":"minecraft:skull","damage":3,
                 "nbttag":"{ExtraAttributes:{id:\\"REKINDLED_EMBER_BURNING\\"},ItemModel:\\"minecraft:player_head\\",SkullOwner:{Properties:{textures:[0:{Name:\\"textures\\",Value:\\"ewogIA==\\"}]}}}"}""");
        assertEquals("player_head", head.material());
        assertEquals("ewogIA==", head.skin());
        assertFalse(head.glowing());

        ItemIcons.Info boots = NeuItems.parse("""
                {"itemid":"minecraft:leather_boots","damage":0,"nbttag":"{display:{color:16711680},ench:[]}"}""");
        assertEquals("leather_boots", boots.material());
        assertEquals("255,0,0", boots.color());
        assertTrue(boots.glowing());

        // A model from Hypixel's resource pack stays apart from the paper underneath.
        ItemIcons.Info ring = NeuItems.parse("""
                {"itemid":"minecraft:paper","damage":0,
                 "nbttag":"{ExtraAttributes:{id:\\"LUMBERJACK_RING\\"},ItemModel:\\"hypixel_skyblock:item/accessories/lumberjack/lumberjack_ring\\"}"}""");
        assertEquals("paper", ring.material());
        assertEquals("hypixel_skyblock:item/accessories/lumberjack/lumberjack_ring", ring.model());

        // Without today's model the 1.8 skull stays a skull, turned into a player head by its damage.
        ItemIcons.Info old = NeuItems.parse("""
                {"itemid":"minecraft:skull","damage":3,"nbttag":"{}"}""");
        assertEquals("player_head", LegacyItems.modernId(old.material(), old.damage()));
    }

    @Test
    void skyCoflItemNames() throws Exception {
        String json = "[{\"name\":\"Pestilence Rune I\",\"tag\":\"RUNE_ZOMBIE_SLAYER\",\"flags\":\"AUCTION\"},"
                + "{\"name\":\"null\",\"tag\":\"LOG_2:2\",\"flags\":\"AUCTION\"},"
                + "{\"name\":\"Necron Dye\",\"tag\":\"DYE_NECRON\",\"flags\":\"AUCTION\"}]";
        Map<String, String> names = ItemNames.parse(new java.io.StringReader(json));
        assertEquals(Map.of("RUNE_ZOMBIE_SLAYER", "Pestilence Rune I", "DYE_NECRON", "Necron Dye"), names);
    }

    @Test
    void oneWildSaleDoesNotSetTheScale() {
        List<PriceHistory.Point> points = new ArrayList<>();
        for (int i = 0; i < 100; i++) points.add(new PriceHistory.Point(i, 500 + i % 10, 450));
        points.set(50, new PriceHistory.Point(50, 2_000_000, 1));
        double[] scale = PriceGraph.scale(points);
        assertTrue(scale[1] < 1_000, "max " + scale[1]);
        assertTrue(scale[0] > 100, "min " + scale[0]);
    }

    @Test
    void theChangeComparesTheEndsOfTheRange() {
        List<PriceHistory.Point> points = new ArrayList<>();
        for (int i = 0; i < 20; i++) points.add(new PriceHistory.Point(i, i < 10 ? 100 : 110, Double.NaN));
        double[] ends = PriceGraph.trend(points);
        assertEquals(100.0, ends[0]);
        assertEquals(110.0, ends[1]);
    }

    // ---- Search suggestions ---------------------------------------------------------------------

    private static final List<String> NAMES = List.of("Aspect of the Void", "Aspect of the Dragons", "Aspect of the End",
            "Dark Claymore", "Hyperion", "Enchanted Hay Bale", "Hay Bale", "Mithril Hay", "Giant's Sword");

    private static List<String> suggest(String query) {
        return SearchSuggestions.rank(query, NAMES, 5).stream().map(SearchSuggestions.Match::name).toList();
    }

    @Test
    void suggestsNamesStartingWithTheSearchFirst() {
        // Equally good matches: the shorter name first.
        assertEquals(List.of("Hay Bale", "Mithril Hay", "Enchanted Hay Bale"), suggest("hay"));
        assertEquals(List.of("Aspect of the End", "Aspect of the Void", "Aspect of the Dragons"), suggest("aspect"));
    }

    @Test
    void suggestsByWordStartsAndInitials() {
        assertEquals(List.of("Dark Claymore"), suggest("dark clay"));
        assertEquals(List.of("Enchanted Hay Bale"), suggest("ench hay"));
        assertEquals(List.of("Aspect of the Dragons"), suggest("aotd"));
        assertEquals(List.of("Giant's Sword"), suggest("giant"));
        assertTrue(suggest("zzz").isEmpty());
    }

    @Test
    void marksWhatMatched() {
        SearchSuggestions.Match match = SearchSuggestions.rank("ench hay", List.of("Enchanted Hay Bale"), 1).get(0);
        assertArrayEquals(new int[] {0, 4, 10, 13}, match.ranges());
        SearchSuggestions.Match initials = SearchSuggestions.rank("aotd", List.of("Aspect of the Dragons"), 1).get(0);
        assertArrayEquals(new int[] {0, 1, 7, 8, 10, 11, 14, 15}, initials.ranges());
    }

    @Test
    void findsRomanLevelsByTheirNumber() {
        List<String> books = List.of("Chimera I", "Chimera IV", "Chimera V", "Personal Compactor 5000");
        assertEquals("Chimera IV", SearchSuggestions.rank("chimera 4", books, 5).get(0).name());
        assertEquals("Chimera I", SearchSuggestions.rank("chimera 1", books, 5).get(0).name());
        assertEquals("Personal Compactor 5000", SearchSuggestions.rank("compactor 5000", books, 5).get(0).name());
        assertArrayEquals(new int[] {0, 10}, SearchSuggestions.rank("chimera 4", books, 1).get(0).ranges());
    }


    @Test
    void readsSkyCoflsAuctionHistoryWithVolume() {
        List<PriceHistory.Point> points = PriceHistory.parseAuction("""
                [{"min":505911000.0,"max":998000000.0,"avg":879382200.0,"volume":5,"time":"2026-10-16T20:00:00"},
                 {"min":465000000.0,"max":1.45E+09,"avg":880412000.0,"volume":0,"time":"2026-10-16T21:00:00"}]""");
        assertEquals(2, points.size());
        assertEquals(998_000_000.0, points.get(0).high());
        assertEquals(5.0, points.get(0).volume());
        assertEquals(0.0, points.get(1).volume());
    }
}
