package net.alpaka.addons.utils;

import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A SkyBlock item's rarity, read from the line at the end of its lore that names it: "LEGENDARY
 * SWORD", "VERY SPECIAL", or "a MYTHIC DUNGEON BOW a" with the recombobulator's scrambled letters.
 */
public final class ItemRarity {
    private ItemRarity() {}

    /** Capitals only, so a sentence that happens to hold the word is not taken for the line. */
    private static final Pattern LINE = Pattern.compile(
            "^(?:\\S\\s+)?(?:SHINY\\s+)?(VERY SPECIAL|SPECIAL|ULTIMATE|ADMIN|DIVINE|MYTHIC|LEGENDARY|EPIC|RARE|UNCOMMON|COMMON)"
                    + "(?:\\s+[A-Z][A-Z' &-]*?)?(?:\\s+\\S)?$");

    /** The color SkyBlock writes the item's rarity in, ARGB, or 0 for an item without one. */
    public static int color(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return 0;
        // From the bottom: the line is the last one, unless something added more under it.
        List<Component> lines = lore.lines();
        for (int i = lines.size() - 1; i >= 0; i--) {
            int color = colorOfLine(lines.get(i).getString());
            if (color != 0) return color;
        }
        return 0;
    }

    /** The color of the rarity that a lore line names, or 0 for any other line. */
    static int colorOfLine(String line) {
        String text = ChatFormatting.stripFormatting(line);
        if (text == null) return 0;
        Matcher matcher = LINE.matcher(text.trim());
        if (!matcher.matches()) return 0;
        return switch (matcher.group(1)) {
            case "COMMON" -> 0xFFFFFFFF;
            case "UNCOMMON" -> 0xFF55FF55;
            case "RARE" -> 0xFF5555FF;
            case "EPIC" -> 0xFFAA00AA;
            case "LEGENDARY" -> 0xFFFFAA00;
            case "MYTHIC" -> 0xFFFF55FF;
            case "DIVINE" -> 0xFF55FFFF;
            case "SPECIAL", "VERY SPECIAL" -> 0xFFFF5555;
            default -> 0xFFAA0000;
        };
    }
}
