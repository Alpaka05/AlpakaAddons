package net.alpaka.addons.features.market;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.Optional;

/**
 * The colors of prices and rarities - coins, item names, the price lines - are bright, made for the
 * dark menu. On a light Menu Theme they would fade into the panel, so there they are drawn darker.
 */
public final class MarketInk {
    private MarketInk() {}

    /** Whether the menus are light: their panel is brighter than mid-gray. */
    public static boolean light() {
        int c = AlpakaStyle.PANEL;
        int r = (c >> 16) & 0xFF;
        int g = (c >> 8) & 0xFF;
        int b = c & 0xFF;
        return r * 299 + g * 587 + b * 114 > 128 * 1000;
    }

    /** The color as it reads on the current panel: unchanged on a dark one, darker on a light one. */
    public static int ink(int argb) {
        if (!light()) return argb;
        int a = argb & 0xFF000000;
        int r = ((argb >> 16) & 0xFF) * 55 / 100;
        int g = ((argb >> 8) & 0xFF) * 55 / 100;
        int b = (argb & 0xFF) * 55 / 100;
        return a | r << 16 | g << 8 | b;
    }

    /** The color of an item name's first visible part: Hypixel colors it by the item's rarity. */
    public static int nameColor(Component name) {
        int[] found = {0xFFFFFF};
        name.visit((style, text) -> {
            if (text.isBlank()) return Optional.empty();
            int legacy = text.indexOf('§');
            if (legacy >= 0 && legacy + 1 < text.length()) {
                ChatFormatting format = ChatFormatting.getByCode(text.charAt(legacy + 1));
                TextColor color = format == null ? null : TextColor.fromLegacyFormat(format);
                if (color != null) {
                    found[0] = color.getValue();
                    return Optional.of(Boolean.TRUE);
                }
            }
            if (style.getColor() != null) found[0] = style.getColor().getValue();
            return Optional.of(Boolean.TRUE);
        }, Boolean.TRUE, Style.EMPTY);
        return found[0];
    }

    /** A rarity color as it reads on the panel: Minecraft's flat chat colors, made a little softer. */
    public static int vivid(int rgb) {
        return ink(vividOnDark(rgb));
    }

    private static int vividOnDark(int rgb) {
        return switch (rgb & 0xFFFFFF) {
            case 0xFFFFFF -> light() ? AlpakaStyle.TEXT : 0xFFD8D8D8;
            case 0x55FF55 -> 0xFF5BE38A;
            case 0x5555FF -> 0xFF6E8BFF;
            case 0xAA00AA -> 0xFFC264F2;
            case 0xFFAA00 -> 0xFFFFB347;
            case 0xFF55FF -> 0xFFFF73E3;
            case 0x55FFFF -> 0xFF5CE1F0;
            case 0xFF5555 -> 0xFFFF6B6B;
            case 0xAA0000 -> 0xFFE04848;
            default -> rgb | 0xFF000000;
        };
    }
}
