package net.alpaka.addons.features.dopamine;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Which blocks Hypixel's mining islands are mined for, by the vanilla block that stands in for them,
 * and what is left of one once it is broken.
 */
final class MiningBlocks {

    /** The groups the player picks from in the settings. */
    enum Group { GEMSTONES, MITHRIL, GLACITE, ORES, HARD_STONE }

    /** @param name what breaks at the same pace: every gemstone and ore has a strength of its own */
    record Kind(String name, Group group) {}

    private static final Map<String, String> GEMSTONES = Map.ofEntries(
            Map.entry("red", "Ruby"), Map.entry("orange", "Amber"), Map.entry("purple", "Amethyst"),
            Map.entry("lime", "Jade"), Map.entry("light_blue", "Sapphire"), Map.entry("yellow", "Topaz"),
            Map.entry("magenta", "Jasper"), Map.entry("white", "Opal"), Map.entry("black", "Onyx"),
            Map.entry("blue", "Aquamarine"), Map.entry("brown", "Citrine"), Map.entry("green", "Peridot"));

    private static final Map<String, Kind> OTHERS = Map.ofEntries(
            Map.entry("gray_wool", new Kind("Gray Mithril", Group.MITHRIL)),
            Map.entry("cyan_terracotta", new Kind("Gray Mithril", Group.MITHRIL)),
            Map.entry("prismarine", new Kind("Green Mithril", Group.MITHRIL)),
            Map.entry("prismarine_bricks", new Kind("Green Mithril", Group.MITHRIL)),
            Map.entry("dark_prismarine", new Kind("Green Mithril", Group.MITHRIL)),
            Map.entry("light_blue_wool", new Kind("Blue Mithril", Group.MITHRIL)),
            Map.entry("polished_diorite", new Kind("Titanium", Group.MITHRIL)),
            Map.entry("terracotta", new Kind("Umber", Group.GLACITE)),
            Map.entry("brown_terracotta", new Kind("Umber", Group.GLACITE)),
            Map.entry("smooth_red_sandstone", new Kind("Umber", Group.GLACITE)),
            Map.entry("clay", new Kind("Tungsten", Group.GLACITE)),
            Map.entry("infested_cobblestone", new Kind("Tungsten", Group.GLACITE)),
            Map.entry("cobblestone", new Kind("Tungsten", Group.GLACITE)),
            Map.entry("packed_ice", new Kind("Glacite", Group.GLACITE)),
            Map.entry("coal_block", new Kind("Pure Coal", Group.ORES)),
            Map.entry("iron_block", new Kind("Pure Iron", Group.ORES)),
            Map.entry("gold_block", new Kind("Pure Gold", Group.ORES)),
            Map.entry("lapis_block", new Kind("Pure Lapis", Group.ORES)),
            Map.entry("redstone_block", new Kind("Pure Redstone", Group.ORES)),
            Map.entry("emerald_block", new Kind("Pure Emerald", Group.ORES)),
            Map.entry("diamond_block", new Kind("Pure Diamond", Group.ORES)),
            Map.entry("quartz_block", new Kind("Pure Quartz", Group.ORES)),
            Map.entry("stone", new Kind("Hard Stone", Group.HARD_STONE)),
            Map.entry("infested_stone", new Kind("Hard Stone", Group.HARD_STONE)));

    /** Asked for every block the server changes near the player, so each block is looked up by name once. */
    private static final Map<Block, Optional<Kind>> BY_BLOCK = new IdentityHashMap<>();

    private MiningBlocks() {
    }

    /** What this block is mined as, or null for one that is not mined. */
    static Kind of(BlockState state) {
        if (state.isAir()) return null;
        return BY_BLOCK.computeIfAbsent(state.getBlock(),
                block -> Optional.ofNullable(byPath(BuiltInRegistries.BLOCK.getKey(block).getPath()))).orElse(null);
    }

    static Kind byPath(String path) {
        int glass = path.indexOf("_stained_glass");
        if (glass > 0) {
            String gemstone = GEMSTONES.get(path.substring(0, glass));
            return gemstone == null ? null : new Kind(gemstone, Group.GEMSTONES);
        }
        if (path.endsWith("_ore")) return new Kind(path, Group.ORES);
        return OTHERS.get(path);
    }

    /**
     * Whether {@code was} is broken now that this block stands there. One mining block turning into
     * another is Hypixel growing the vein back or a Titanium coming up in Mithril, not a break.
     */
    static boolean isBroken(Kind was, BlockState now) {
        return now.isAir() || isBroken(was, BuiltInRegistries.BLOCK.getKey(now.getBlock()).getPath());
    }

    static boolean isBroken(Kind was, String nowPath) {
        // The older mines leave stone and cobblestone behind, which are mined elsewhere.
        if (nowPath.equals("cobblestone")) return true;
        Kind now = byPath(nowPath);
        return now == null || was.group() == Group.ORES && now.group() != Group.ORES;
    }
}
