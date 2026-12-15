package net.alpaka.addons.features.gearcompare;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * The comparison's lines and where they go in a tooltip: right under the hovered item's stats.
 *
 * <pre>
 * Strength: +65 (+35)
 * Crit Chance: +15% (+15%)
 *  [⚔] [⚔]
 *
 * vs. Terror Chestplate
 * Strength +65 · Crit Chance +15% · Crit Damage +3%
 * Health +137 · Defense +52 · Intelligence +25
 *
 * Growth VI
 * </pre>
 */
public final class GearTooltip {
    private GearTooltip() {
    }

    private static final Component SEPARATOR = Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY);

    /**
     * How wide a line of changes may always get, even in a tooltip narrower than this: two or three
     * changes, rather than one per line down a tooltip of short stats.
     */
    static final int MIN_WIDTH = 200;

    /** The plain lines of an item's lore; empty for an item without any. */
    public static List<String> plainLore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        return lore == null ? List.of() : plain(lore);
    }

    static List<String> plain(ItemLore lore) {
        List<Component> lines = lore.lines();
        List<String> out = new ArrayList<>(lines.size());
        for (Component line : lines) out.add(line.getString());
        return out;
    }

    /**
     * The lines that compare an item with {@code otherName}: a header naming it, then the changes,
     * as many on a line as fit in {@code maxWidth}. One line when nothing differs.
     */
    public static List<Component> lines(Component otherName, List<GearText.Delta> deltas, int maxWidth,
                                        ToIntFunction<Component> width) {
        List<Component> out = new ArrayList<>();
        if (deltas.isEmpty()) {
            out.add(Component.literal("Same stats as ").withStyle(ChatFormatting.DARK_GRAY).append(otherName));
            return out;
        }
        out.add(Component.literal("vs. ").withStyle(ChatFormatting.DARK_GRAY).append(otherName));
        int limit = Math.max(maxWidth, MIN_WIDTH);
        int separator = width.applyAsInt(SEPARATOR);
        MutableComponent line = null;
        int used = 0;
        for (GearText.Delta delta : deltas) {
            MutableComponent entry = Component.literal(delta.name() + " ").withStyle(ChatFormatting.GRAY)
                    .append(Component.literal(GearText.amount(delta))
                            .withStyle(delta.better() ? ChatFormatting.GREEN : ChatFormatting.RED));
            int w = width.applyAsInt(entry);
            if (line != null && used + separator + w > limit) {
                out.add(line);
                line = null;
            }
            if (line == null) {
                line = Component.empty().append(entry);
                used = w;
            } else {
                line.append(SEPARATOR).append(entry);
                used += separator + w;
            }
        }
        out.add(line);
        return out;
    }

    /**
     * Puts {@code block} into a tooltip under the stats, which start at the line naming
     * {@code firstStat} and end at the next empty line, with an empty line above it. At the end of
     * the tooltip when the stats are not found, as when another mod rewrote those lines.
     */
    public static void insert(List<Component> tooltip, List<Component> block, String firstStat) {
        int at = tooltip.size();
        if (firstStat != null) {
            String prefix = firstStat + ":";
            // The stats come first, so the first line naming that stat is theirs, also when another
            // mod has put lines above them.
            for (int i = 1; i < tooltip.size(); i++) {
                if (GearText.stripColor(tooltip.get(i).getString()).startsWith(prefix)) {
                    at = i + 1;
                    while (at < tooltip.size() && !tooltip.get(at).getString().isBlank()) at++;
                    break;
                }
            }
        }
        tooltip.add(at, Component.empty());
        tooltip.addAll(at + 1, block);
    }
}
