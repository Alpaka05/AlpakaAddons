package net.alpaka.addons.features.fillerpanes;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;

import java.util.regex.Pattern;

/**
 * Ignore Filler Panes: SkyBlock menus fill their empty cells with glass panes that have no name,
 * black in most and colored in some, like around the Bazaar's categories. A click that misses a
 * button by a few pixels lands on one, and the client picks the pane up until the server puts it
 * back. Such a click is dropped before anything is sent, so the menu stays as it is. Only ever
 * sends less.
 *
 * Black ones count in every menu. Colored ones only in the menus listed here, where they are known
 * to be decoration: elsewhere they can be the board of a minigame (terminals, experiments, the
 * Fossil Excavator), and a menu missing from the list only means a pane is picked up as before,
 * while a click lost in a game would cost it.
 */
public final class FillerPaneClicks {
    private static final Pattern FORMATTING = Pattern.compile("§.");

    /**
     * Titles of the menus with nameless colored panes, as the SkyBlock wiki's copies of the menus
     * show them. Hypixel cuts long titles off, so the ones with a variable end are left open.
     */
    private static final Pattern COLORED_FILLER_MENU = Pattern.compile(
            // Paged menus carry their page before or after the title.
            "(?:\\(\\d+/\\d+\\) )?(?:"
                    // Markets: the frame has the color of the category.
                    + "Bazaar ➜ .*|Special Bazaar|Auctions Browser|Auctions: .*"
                    // Anvils and blacksmiths: red or lime on the sides or in the last row.
                    + "|Anvil|Drill Anvil|Midas Anvil|Reforge Item|Upgrade Item|Convert to Dungeon Item"
                    + "|Salvage Items?|Attribute Transfer|Kuudra Armor Type Transfer|Fishing Rod Parts|The Forge"
                    + "|Runic Pedestal|Rune Removal|Extract Ability|Reset Ability|Transfuse Speed Boost"
                    // Picking an experiment, not playing it: that one is "Ultrasequencer (Supreme)".
                    + "|Experimentation Table|(?:Chronomatron|Ultrasequencer|Superpairs) ➜ Stakes"
                    // SkyBlock Leveling's tasks and the guide.
                    + "|(?:Tasks|Core|Event|Dungeon|Essence Shop|Slaying|Miscellaneous|Story|Guide) ➜ .*"
                    + "|Rosetta's Starter Gear"
                    + ")(?: \\(\\d+/\\d+\\))?");

    private FillerPaneClicks() {}

    /** Whether a click on this slot of a menu titled {@code title} should be ignored. */
    public static boolean ignores(Slot slot, Component title) {
        if (!AlpakaConfig.instance.ignoreFillerPanesEnabled || slot == null || !slot.hasItem()) return false;
        // The player's own inventory holds real items, even a pane the player owns.
        if (slot.container instanceof Inventory) return false;
        ItemStack stack = slot.getItem();
        if (!(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof StainedGlassPaneBlock pane)) return false;
        if (!isFiller(pane == Blocks.STAINED_GLASS_PANE.black(), stack.getHoverName().getString(), hasLore(stack), title.getString())) return false;
        return SkyblockUtils.isOnSkyblock();
    }

    static boolean isFiller(boolean black, String name, boolean hasLore, String title) {
        if (!isBlankName(name)) return false;
        return black || !hasLore && hasColoredFillers(title);
    }

    /** Hypixel names its fillers " " (sometimes with color codes only); a plain pane keeps its item name. */
    static boolean isBlankName(String name) {
        return FORMATTING.matcher(name).replaceAll("").isBlank();
    }

    /** Whether the nameless colored panes of the menu with this title are known to be decoration. */
    static boolean hasColoredFillers(String title) {
        return COLORED_FILLER_MENU.matcher(SkyblockUtils.cleanColor(title).trim()).matches();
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
