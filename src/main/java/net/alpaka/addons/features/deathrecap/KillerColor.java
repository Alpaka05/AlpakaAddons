package net.alpaka.addons.features.deathrecap;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The color of a name inside a chat line, for drawing the killer the way Hypixel wrote it.
 *
 * <p>The color can come two ways: as the style of a component part, or as a legacy {@code §} code
 * inside the text, which some lines still carry. Both are followed: the text is walked character by
 * character with the code in effect, the name looked up in what remains without the codes.
 */
public final class KillerColor {
    private KillerColor() {}

    /** The RGB the last occurrence of {@code name} starts in, or null when it has none or is not there. */
    public static Integer of(Component message, String name) {
        if (name == null || name.isEmpty()) return null;
        StringBuilder plain = new StringBuilder();
        List<Integer> colors = new ArrayList<>();
        message.visit((Style style, String text) -> {
            Integer legacy = null;
            boolean legacySet = false;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '§' && i + 1 < text.length()) {
                    ChatFormatting format = ChatFormatting.getByCode(text.charAt(++i));
                    TextColor color = format == null ? null : TextColor.fromLegacyFormat(format);
                    if (format == ChatFormatting.RESET) {
                        legacy = null;
                        legacySet = false;
                    } else if (color != null) {
                        legacy = color.getValue();
                        legacySet = true;
                    }
                    continue;
                }
                plain.append(c);
                TextColor styled = style.getColor();
                colors.add(legacySet ? legacy : styled == null ? null : styled.getValue());
            }
            return Optional.empty();
        }, Style.EMPTY);
        int at = plain.lastIndexOf(name);
        return at < 0 ? null : colors.get(at);
    }
}
