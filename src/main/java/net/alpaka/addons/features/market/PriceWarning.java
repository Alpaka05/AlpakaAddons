package net.alpaka.addons.features.market;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

/**
 * How {@link PriceGuard}'s warning looks, the same beside the sign and in the input bar: what is
 * wrong as a red title, then the two prices under each other, right-aligned so that the longer number
 * is the bigger one at a glance. Only the title and the cost are red.
 */
final class PriceWarning {
    private PriceWarning() {}

    static final int TITLE_H = 20;
    private static final int LINE_H = 12;
    /** Between a label and its number, at least. */
    private static final int GAP = 10;

    /** The comparison as it fits: with {@code stacked}, each number goes under its label. */
    record Table(List<PriceCheck.Row> rows, boolean stacked) {
        int height() {
            return rows.size() * LINE_H * (stacked ? 2 : 1);
        }
    }

    /**
     * The comparison for this much room, never broken within a line: with shorter labels where the
     * full ones do not fit, then with the numbers on lines of their own, and only a number too long
     * even for that is rounded, "127b".
     */
    static Table fit(PriceCheck.Warning warning, ToIntFunction<String> width, int room) {
        for (boolean brief : new boolean[] {false, true}) {
            List<PriceCheck.Row> rows = warning.rows(brief);
            if (rows.stream().allMatch(r -> width.applyAsInt(r.label()) + GAP + width.applyAsInt(r.value()) <= room)) {
                return new Table(rows, false);
            }
        }
        return new Table(warning.rows(true).stream().map(r -> width.applyAsInt(r.value()) <= room ? r
                : new PriceCheck.Row(r.label(), Coins.compact(Coins.parseInput(r.value())).toLowerCase(Locale.ROOT), r.cost())).toList(), true);
    }

    static void drawTitle(GuiGraphicsExtractor graphics, Font font, PriceCheck.Warning warning, int x, int y, int room) {
        Component large = GuiFont.title(warning.title());
        if (large != null && font.width(large) <= room) {
            // Its letters reach above the line they are drawn at.
            graphics.text(font, large, x, y + 3, AlpakaStyle.DANGER, false);
            return;
        }
        // Vanilla's font has no larger size, and a narrow place no room for one.
        Component title = GuiFont.text(warning.title()).withStyle(ChatFormatting.BOLD);
        if (font.width(title) > room) title = GuiFont.text(AlpakaStyle.ellipsize(font, warning.verdict(), room));
        graphics.text(font, title, x, y + 2, AlpakaStyle.DANGER, false);
    }

    static void drawTable(GuiGraphicsExtractor graphics, Font font, Table table, int x, int y, int w) {
        for (PriceCheck.Row row : table.rows()) {
            graphics.text(font, GuiFont.text(row.label()), x, y, AlpakaStyle.TEXT_MUTED, false);
            if (table.stacked()) y += LINE_H - 2;
            graphics.text(font, GuiFont.text(row.value()), x + w - GuiFont.width(font, row.value()), y,
                    row.cost() ? AlpakaStyle.DANGER : AlpakaStyle.TEXT, false);
            y += table.stacked() ? LINE_H + 2 : LINE_H;
        }
    }

    /** How to keep the typed price, in the longest wording there is room for. */
    static String keep(Font font, PriceCheck.Warning warning, boolean held, int room) {
        List<String> ways = warning.keep(held);
        return GuiFont.width(font, ways.get(0)) <= room ? ways.get(0) : ways.get(1);
    }
}
