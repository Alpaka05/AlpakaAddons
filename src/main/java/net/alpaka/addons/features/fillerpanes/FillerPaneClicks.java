package net.alpaka.addons.features.fillerpanes;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.terminal.TerminalKind;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.StainedGlassPaneBlock;

import java.util.regex.Pattern;

/**
 * Ignore Filler Panes: SkyBlock menus fill their empty cells with glass panes that have no name:
 * black in most, colored around the Bazaar's and Auction House's categories, on the sides of the
 * anvils and in the level rewards. A click that misses a button by a few pixels lands on one, and
 * the client picks the pane up until the server puts it back. Such a click is dropped before
 * anything is sent, so the menu stays as it is. Only ever sends less.
 *
 * A pane that does something (a locked page, a milestone, an empty equipment slot) says so in its
 * name or lore, so the color doesn't matter. The exception are the minigames played on a chest,
 * whose nameless colored panes are the board; there only the black ones count as filler.
 */
public final class FillerPaneClicks {
    private static final Pattern FORMATTING = Pattern.compile("§.");

    /** Titles of the chest minigames, besides the F7 terminals ({@link TerminalKind}). */
    private static final Pattern MINIGAME = Pattern.compile(
            // The running experiments; "Ultrasequencer ➜ Stakes" and the like are plain menus.
            "(?:Chronomatron|Ultrasequencer|Superpairs) ?\\(.*"
                    + "|Fossil Excavator"
                    // The Moonglade Beacon.
                    + "|Tune Frequency|Upgrade Signal Strength"
                    // Melody's Harp; "Harpy ➜ Instant Buy" is the Bazaar.
                    + "|Harp - .*"
                    // The Abiphone's games. Snake shows its goal as the title at first.
                    + "|Snake|Eat \\d+ apples to win!|Tic Tac Toe"
                    + "|Navigate the maze.*",
            Pattern.CASE_INSENSITIVE);

    private FillerPaneClicks() {}

    /** Whether a click on this slot of a menu titled {@code title} should be ignored. */
    public static boolean ignores(Slot slot, Component title) {
        if (!AlpakaConfig.instance.ignoreFillerPanesEnabled || slot == null || !slot.hasItem()) return false;
        // The player's own inventory holds real items, even a pane the player owns.
        if (slot.container instanceof Inventory) return false;
        ItemStack stack = slot.getItem();
        if (!(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof StainedGlassPaneBlock pane)) return false;
        if (!isFiller(pane.getColor() == DyeColor.BLACK, stack.getHoverName().getString(), hasLore(stack), title.getString())) return false;
        return SkyblockUtils.isOnSkyblock();
    }

    static boolean isFiller(boolean black, String name, boolean hasLore, String title) {
        if (!isBlankName(name)) return false;
        return black || !hasLore && !isMinigame(title);
    }

    /** Hypixel names its fillers " " (sometimes with color codes only); a plain pane keeps its item name. */
    static boolean isBlankName(String name) {
        return FORMATTING.matcher(name).replaceAll("").isBlank();
    }

    /** Whether the menu is a game whose colored panes are clicked although they have no name. */
    static boolean isMinigame(String title) {
        String plain = SkyblockUtils.cleanColor(title).trim();
        return MINIGAME.matcher(plain).matches() || TerminalKind.byTitle(plain) != null;
    }

    private static boolean hasLore(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return false;
        for (Component line : lore.lines()) {
            if (!isBlankName(line.getString())) return true;
        }
        return false;
    }
}
