package net.alpaka.addons.features.gearcompare;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.alpaka.addons.features.gearcompare.GearText.Delta;
import net.alpaka.addons.features.gearcompare.GearText.Slot;
import net.alpaka.addons.features.gearcompare.GearText.Stat;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Gear Compare on items as Hypixel sends them: {@code gearcompare/hypixel-items.json} holds the
 * name and lore components of real SkyBlock items, part for part with their colors. Most were
 * recorded in Firmament's test data (CC-BY-4.0, Linnea Gräf and Firmament contributors) and
 * Skyblocker's {@code ItemUtilsTest}; the chestplates were hovered in the Auction House, so their
 * lore ends in the seller and price lines Hypixel adds there.
 */
class GearCompareTest {
    private static final Map<String, ItemStack> ITEMS = new HashMap<>();

    /** Items need their components bound, which normally happens when a world loads. */
    @BeforeAll
    static void bootstrap() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BuiltInRegistries.ITEM.listElements().forEach(holder -> {
            if (!holder.areComponentsBound()) {
                holder.bindComponents(DataComponentMap.builder()
                        .set(DataComponents.MAX_STACK_SIZE, 1)
                        .set(DataComponents.ITEM_NAME, Component.literal(holder.key().identifier().getPath()))
                        .build());
            }
        });
        try (InputStream in = GearCompareTest.class.getResourceAsStream("/gearcompare/hypixel-items.json")) {
            assertNotNull(in, "gearcompare/hypixel-items.json is missing");
            JsonObject all = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> entry : all.entrySet()) ITEMS.put(entry.getKey(), stack(entry.getValue().getAsJsonObject()));
        }
    }

    private static ItemStack stack(JsonObject item) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(item.get("item").getAsString())));
        stack.set(DataComponents.CUSTOM_NAME, component(item.get("name")));
        List<Component> lore = new ArrayList<>();
        for (JsonElement line : item.getAsJsonArray("lore")) lore.add(component(line));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        CompoundTag data = new CompoundTag();
        if (item.get("id").isJsonPrimitive()) data.putString("id", item.get("id").getAsString());
        if (item.get("uuid").isJsonPrimitive()) data.putString("uuid", item.get("uuid").getAsString());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return stack;
    }

    private static Component component(JsonElement json) {
        return ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    private static ItemStack item(String key) {
        ItemStack stack = ITEMS.get(key);
        assertNotNull(stack, key + " is not in the fixtures");
        return stack;
    }

    private static List<String> lore(String key) {
        return GearTooltip.plainLore(item(key));
    }

    private static Slot slot(String key) {
        return GearText.slot(lore(key));
    }

    private static List<Stat> stats(String key) {
        return GearText.stats(lore(key));
    }

    private static Stat stat(String name, String value, String unit) {
        return new Stat(name, new BigDecimal(value), unit);
    }

    private static Delta delta(String name, String change, String unit) {
        return new Delta(name, new BigDecimal(change).setScale(2), unit);
    }

    // ---- Stats ----------------------------------------------------------------------------------

    @Test
    void dungeonArmorGivesItsFirstNumbers() {
        // "Strength: +79 (+35) (+333.75)": 35 is the reforge's part, 333.75 the value in a dungeon.
        assertEquals(List.of(
                stat("Strength", "79", ""),
                stat("Crit Chance", "15", "%"),
                stat("Crit Damage", "71", "%"),
                stat("Health", "241.5", ""),
                stat("Defense", "120.5", ""),
                stat("Intelligence", "36", "")), stats("necron_boots"));
    }

    @Test
    void everyKindOfBracketIsLeftOut() {
        // Hot potato books (yellow), Art of War [gold], reforge (blue), gemstones (pink), dungeon (gray).
        assertEquals(List.of(
                stat("Damage", "580", ""),
                stat("Strength", "517", ""),
                stat("Crit Damage", "133", "%"),
                stat("Bonus Attack Speed", "50", "%"),
                stat("Magic Find", "30", ""),
                stat("Ferocity", "5", ""),
                stat("Swing Range", "2", "")), stats("dark_claymore"));
    }

    @Test
    void toolsWithAHeaderAboveTheirStats() {
        // "Breaking Power 10" and an empty line come first; the "Grants +50 ☘ Mining Fortune" lines
        // of the drill's parts further down are not stats.
        assertEquals(List.of(
                stat("Damage", "75", ""),
                stat("Mining Speed", "1810", ""),
                stat("Mining Fortune", "273", ""),
                stat("Pristine", "7", ""),
                stat("Mining Wisdom", "4", "")), stats("titanium_drill"));
        assertEquals(List.of(stat("Damage", "30", ""), stat("Mining Speed", "220", "")), stats("diamond_pickaxe"));
    }

    @Test
    void equipmentWithOneStat() {
        assertEquals(List.of(stat("Defense", "70", "")), stats("implosion_belt"));
    }

    @Test
    void auctionLinesAreNotStats() {
        List<Stat> crimson = stats("crimson_chestplate_auction");
        assertEquals(10, crimson.size());
        assertEquals(stat("Bonus Pest Chance", "2", "%"), crimson.get(crimson.size() - 1));
    }

    @Test
    void lineShapes() {
        assertEquals(stat("Strength", "74", ""), GearText.stat("§7Strength: §c+74"));
        assertEquals(stat("Rift Time", "60", "s"), GearText.stat("Rift Time: +60s"));
        assertEquals(stat("Health", "1010.15", ""), GearText.stat("Health: +1,010.15 (+7)"));
        assertEquals(stat("Speed", "-5", ""), GearText.stat("Speed: -5"));
        // The symbol another mod puts behind the number, and the colon-less "Breaking Power 10".
        assertEquals(stat("Strength", "79", ""), GearText.stat("Strength: +79❁ (+35)"));
        assertNull(GearText.stat("Breaking Power 10"));
        assertNull(GearText.stat("Gear Score: 713 (2753)"));
        assertNull(GearText.stat("Piece Bonus: +10"));
        assertNull(GearText.stat("Buy it now: 21,000,000 coins"));
        assertNull(GearText.stat("Grants +50 ☘ Mining Fortune, but fuel"));
    }

    // ---- Slots ----------------------------------------------------------------------------------

    @Test
    void slotsFromTheRarityLine() {
        assertEquals(Slot.BOOTS, slot("necron_boots"));
        assertEquals(Slot.BELT, slot("implosion_belt"));
        // Seller and price lines under the type line in the Auction House; a shiny item.
        assertEquals(Slot.CHESTPLATE, slot("crimson_chestplate_auction"));
        assertEquals(Slot.CHESTPLATE, slot("wither_chestplate_auction"));
        assertEquals(Slot.CHESTPLATE, slot("aurora_chestplate"));
        // Longswords are compared with swords; drills, gauntlets and pickaxes with each other.
        assertEquals(Slot.MELEE, slot("dark_claymore"));
        assertEquals(Slot.MELEE, slot("hyperion"));
        assertEquals(Slot.MELEE, slot("aspect_of_the_void"));
        assertEquals(Slot.MINING_TOOL, slot("titanium_drill"));
        assertEquals(Slot.MINING_TOOL, slot("gemstone_gauntlet"));
        assertEquals(Slot.MINING_TOOL, slot("diamond_pickaxe"));
    }

    @Test
    void notGear() {
        // A pet lists stats too, a hatcessory is worn on the head, neither has a slot to compare in.
        assertNull(slot("wither_skeleton_pet"));
        assertNull(slot("balloon_hat"));
        assertNull(GearText.slot(List.of("Feather Falling X", "", "MYTHIC")));
        assertNull(GearText.slot(List.of()));
    }

    // ---- Differences ----------------------------------------------------------------------------

    @Test
    void chestplateAgainstChestplate() {
        List<Delta> deltas = GearText.diff(stats("crimson_chestplate_auction"), stats("terror_chestplate_auction"));
        assertEquals(List.of(
                delta("Strength", "65", ""),
                delta("Crit Chance", "15", "%"),
                delta("Crit Damage", "3", "%"),
                delta("Health", "137", ""),
                delta("Defense", "52", ""),
                delta("Intelligence", "25", ""),
                delta("True Defense", "5", ""),
                delta("Farming Fortune", "1", ""),
                delta("Health Regen", "10", ""),
                delta("Bonus Pest Chance", "2", "%"),
                // Only the Terror Chestplate gives Speed: it is lost.
                delta("Speed", "-12", "")), deltas);
    }

    @Test
    void equalStatsAreLeftOut() {
        // Hyperion and Astraea give the same Strength, Crit Damage, Attack Speed and Ferocity.
        assertEquals(List.of(
                delta("Damage", "-22", ""),
                delta("Intelligence", "378", ""),
                delta("Defense", "-405", ""),
                delta("True Defense", "-22", "")), GearText.diff(stats("hyperion"), stats("astraea")));
        assertEquals(List.of(), GearText.diff(stats("hyperion"), stats("hyperion")));
    }

    @Test
    void decimalsAreExact() {
        List<Delta> deltas = GearText.diff(
                List.of(stat("Health", "241.5", ""), stat("Pristine", "2.7", ""), stat("Defense", "0.1", "")),
                List.of(stat("Health", "229", ""), stat("Pristine", "2.6", ""), stat("Defense", "0.1", "")));
        assertEquals(List.of(delta("Health", "12.5", ""), delta("Pristine", "0.1", "")), deltas);
    }

    @Test
    void amountsAreWrittenLikeTheLore() {
        assertEquals("+25", GearText.amount(delta("Strength", "25", "")));
        assertEquals("-10%", GearText.amount(delta("Crit Damage", "-10", "%")));
        assertEquals("+1,250.5", GearText.amount(delta("Health", "1250.5", "")));
        assertEquals("+60s", GearText.amount(delta("Rift Time", "60", "s")));
    }

    // ---- The tooltip ----------------------------------------------------------------------------

    /** About the default font's width: six pixels a character. */
    private static final ToIntFunction<Component> WIDTH = c -> c.getString().length() * 6;

    /** A tooltip as vanilla builds it for a Hypixel item: the name, then the lore. */
    private static List<Component> tooltip(ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        lines.add(stack.getHoverName());
        lines.addAll(stack.get(DataComponents.LORE).lines());
        return lines;
    }

    @Test
    void theComparisonGoesUnderTheStats() {
        ItemStack crimson = item("crimson_chestplate_auction");
        ItemStack terror = item("terror_chestplate_auction");
        List<Delta> deltas = GearText.diff(stats("crimson_chestplate_auction"), stats("terror_chestplate_auction"));
        List<Component> block = GearTooltip.lines(terror.getHoverName(), deltas, 300, WIDTH);
        List<Component> lines = tooltip(crimson);
        int before = lines.size();
        GearTooltip.insert(lines, block, GearText.firstStatName(stats("crimson_chestplate_auction")));

        assertEquals(before + 1 + block.size(), lines.size());
        // Name, ten stats and the gemstone slots, then an empty line and the comparison, then the
        // empty line that was there before the enchantments.
        assertEquals(" [⚔] [⚔]", lines.get(11).getString());
        assertEquals("", lines.get(12).getString());
        assertEquals("vs. Terror Chestplate", lines.get(13).getString());
        assertEquals("Strength +65 · Crit Chance +15% · Crit Damage +3%", lines.get(14).getString());
        int after = 13 + block.size();
        assertEquals("", lines.get(after).getString());
        assertEquals("Growth VI", lines.get(after + 1).getString());
        // Each line of changes fits the width it was given.
        for (Component line : block.subList(1, block.size())) assertTrue(WIDTH.applyAsInt(line) <= 300, line.getString());
        assertEquals("Speed -12", block.get(block.size() - 1).getString().replaceAll(".* · ", ""));
    }

    @Test
    void betterIsGreenWorseIsRed() {
        List<Component> block = GearTooltip.lines(Component.literal("Astraea"),
                GearText.diff(stats("hyperion"), stats("astraea")), 400, WIDTH);
        List<TextColor> colors = new ArrayList<>();
        block.get(1).visit((style, text) -> {
            if (text.startsWith("+") || text.startsWith("-")) colors.add(style.getColor());
            return Optional.empty();
        }, net.minecraft.network.chat.Style.EMPTY);
        assertEquals(List.of(
                TextColor.fromLegacyFormat(ChatFormatting.RED),
                TextColor.fromLegacyFormat(ChatFormatting.GREEN),
                TextColor.fromLegacyFormat(ChatFormatting.RED),
                TextColor.fromLegacyFormat(ChatFormatting.RED)), colors);
    }

    @Test
    void sameStatsIsOneLine() {
        List<Component> block = GearTooltip.lines(item("hyperion").getHoverName(), List.of(), 200, WIDTH);
        assertEquals(1, block.size());
        assertEquals("Same stats as Heroic Hyperion ✪✪✪✪✪", block.get(0).getString());
    }

    @Test
    void linesAnotherModPutAboveTheStatsAreLeftAlone() {
        List<Component> lines = tooltip(item("implosion_belt"));
        lines.add(1, Component.literal("§8Another mod's line"));
        lines.add(1, Component.literal("§8And one more"));
        GearTooltip.insert(lines, List.of(Component.literal("vs. Molten Belt")), GearText.firstStatName(stats("implosion_belt")));
        assertEquals(List.of("Implosion Belt", "And one more", "Another mod's line", "Defense: +70", "", "vs. Molten Belt", "", "Dominance I ✖"),
                lines.subList(0, 8).stream().map(c -> GearText.stripColor(c.getString())).toList());
    }

    @Test
    void anUnknownLayoutGetsTheComparisonAtTheEnd() {
        List<Component> lines = new ArrayList<>(List.of(Component.literal("Necron's Boots"), Component.literal("Something else")));
        GearTooltip.insert(lines, List.of(Component.literal("vs. X")), "Strength");
        assertEquals(List.of("Necron's Boots", "Something else", "", "vs. X"), lines.stream().map(Component::getString).toList());
    }

    @Test
    void aNarrowTooltipStillGetsSeveralChangesALine() {
        List<Delta> deltas = List.of(delta("Strength", "5", ""), delta("Speed", "5", ""), delta("Health", "5", ""));
        List<Component> block = GearTooltip.lines(Component.literal("Belt"), deltas, 40, WIDTH);
        // 200 pixels at least: "Strength +5 · Speed +5" is 132, with "Health +5" it would be 204.
        assertEquals(List.of("vs. Belt", "Strength +5 · Speed +5", "Health +5"), block.stream().map(Component::getString).toList());
    }
}
