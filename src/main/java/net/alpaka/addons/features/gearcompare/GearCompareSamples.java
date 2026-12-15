package net.alpaka.addons.features.gearcompare;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

import java.util.Arrays;
import java.util.Map;

/**
 * A menu of SkyBlock gear for the screenshot tour, which is not on Hypixel; dev only. The lore is
 * real items' lore as Hypixel sends it, cut down to the stats so the tooltips fit the tour's small
 * window.
 */
public final class GearCompareSamples {
    private GearCompareSamples() {
    }

    /** Slots of the six-row menu: a chestplate, a longsword, and a copy of the worn chestplate. */
    public static final int CHESTPLATE_SLOT = 20;
    public static final int WEAPON_SLOT = 22;
    public static final int WORN_SLOT = 24;

    /** Wears the Terror Chestplate, holds the Hyperion, and opens the menu. */
    public static Screen open() {
        LocalPlayer player = Minecraft.getInstance().player;
        ItemStack worn = item(Items.LEATHER_CHESTPLATE, "TERROR_CHESTPLATE", "§6Terror Chestplate",
                "§7Crit Damage: §c+50%",
                "§7Health: §a+230",
                "§7Defense: §a+65",
                "§7Speed: §a+12",
                "§7Intelligence: §a+5",
                " §8[§8⚔§8] §8[§8⚔§8]",
                "",
                "§8This item can be reforged!",
                "§6§lLEGENDARY CHESTPLATE");
        ItemStack held = item(Items.IRON_SWORD, "HYPERION", "§dHeroic Hyperion §6✪✪✪✪✪",
                "§7Gear Score: §d1145 §8(4271)",
                "§7Damage: §c+355 §e(+30) §8(+1,490.37)",
                "§7Strength: §c+250 §e(+30) §6[+5] §9(+50) §8(+1,064.55)",
                "§7Crit Damage: §c+70% §8(+317.1%)",
                "§7Bonus Attack Speed: §c+7% §9(+7%) §8(+10.5%)",
                "§7Intelligence: §a+588 §9(+125) §8(+2,505.09)",
                "§7Ferocity: §a+33 §8(+45)",
                " §8[§8✎§8] §8[§8⚔§8]",
                "",
                "§d§k§la §d§lMYTHIC DUNGEON SWORD §d§k§la");
        GearCompareFeature.devOnSkyblock = true;
        GearCompareFeature.devCompared(Map.of(GearText.Slot.CHESTPLATE, worn, GearText.Slot.MELEE, held));

        SimpleContainer chest = new SimpleContainer(54);
        chest.setItem(CHESTPLATE_SLOT, item(Items.LEATHER_CHESTPLATE, "CRIMSON_CHESTPLATE", "§dAncient Crimson Chestplate",
                "§7Strength: §c+65 §9(+35)",
                "§7Crit Chance: §c+15% §9(+15%)",
                "§7Crit Damage: §c+53% §9(+33%)",
                "§7Health: §a+367 §e(+40) §9(+7)",
                "§7Defense: §a+117 §e(+20) §9(+7)",
                "§7Intelligence: §a+30 §9(+25)",
                "§7True Defense: §a+5",
                "§7Farming Fortune: §a+1",
                "§7Health Regen: §a+10",
                "§7Bonus Pest Chance: §a+2%",
                " §8[§8⚔§8] §8[§8⚔§8]",
                "",
                "§9Ancient Bonus",
                "§7Grants §a+1 §9☠ Crit Damage §7per",
                "§cCatacombs §7level.",
                "",
                "§d§k§la §d§lMYTHIC CHESTPLATE §d§k§la"));
        chest.setItem(WEAPON_SLOT, item(Items.STONE_SWORD, "DARK_CLAYMORE", "§dWithered Dark Claymore §6✪§6✪§6✪§6✪§6✪§c➎",
                "§7Gear Score: §d1561 §8(5000)",
                "§7Damage: §c+580 §e(+30) §8(+3,339)",
                "§7Strength: §c+517 §e(+30) §6[+5] §9(+220) §d(+32) §8(+3,194.1)",
                "§7Crit Damage: §c+133% §8(+819%)",
                "§7Bonus Attack Speed: §c+50% §8(+77.5%)",
                "§7Magic Find: §a+30 §8(+46.5)",
                "§7Ferocity: §a+5 §8(+7.75)",
                "§7Swing Range: §a+2 §8(+2.1)",
                " §6[§d❁§6] §6[§d❁§6]",
                "",
                "§9Withered Bonus",
                "§7Grants §a+1 §c❁ Strength §7per",
                "§cCatacombs §7level.",
                "",
                "§d§k§la §d§lMYTHIC DUNGEON LONGSWORD §d§k§la"));
        // The worn piece itself: its tooltip stays as it is.
        chest.setItem(WORN_SLOT, worn.copy());

        ChestMenu menu = ChestMenu.sixRows(0, player.getInventory(), chest);
        return new ContainerScreen(menu, player.getInventory(), Component.literal("Auctions Browser"));
    }

    /** An item as Hypixel sends it: its name, lore and id, and no vanilla attribute lines. */
    private static ItemStack item(Item item, String id, String name, String... lore) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.LORE, new ItemLore(Arrays.stream(lore).map(line -> (Component) Component.literal(line)).toList()));
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        CompoundTag data = new CompoundTag();
        data.putString("id", id);
        data.putString("uuid", "00000000-0000-4000-8000-" + String.format("%012x", id.hashCode() & 0xffffffffL));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        return stack;
    }
}
