package net.alpaka.addons.features.gearcompare;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.playermodel.CurrentEquipment;
import net.alpaka.addons.utils.ItemData;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gear Compare: hovering armor, equipment, a weapon or a tool on SkyBlock shows, right under its
 * stats, how they differ from the piece the player wears in that slot or the weapon or tool of the
 * same kind they hold - green where the hovered one gives more, red where it gives less.
 *
 * What is compared with:
 * <ul>
 *   <li>Armor: the armor slot, which the client always has.</li>
 *   <li>Equipment: what {@link CurrentEquipment} last saw worn in Stats &amp; Equipment, a loadout or
 *       the equipment wardrobe.</li>
 *   <li>Weapons and tools: the one in hand if it is of the same kind, else the one of that kind held
 *       last ({@link LastHeldGear}).</li>
 * </ul>
 * Nothing is shown when that is unknown, empty, the hovered item itself, or without stats, so a
 * number is never made up. Only reads items the client already has; nothing is sent.
 */
public final class GearCompareFeature {
    private GearCompareFeature() {
    }

    /** For the screenshot tour, which is not on SkyBlock: the stats are compared there too. */
    public static boolean devOnSkyblock;
    /** For the screenshot tour: what each slot is compared with instead of the player's gear. */
    private static final Map<GearText.Slot, ItemStack> DEV_COMPARED = new EnumMap<>(GearText.Slot.class);

    public static void devCompared(Map<GearText.Slot, ItemStack> items) {
        DEV_COMPARED.clear();
        if (items != null) DEV_COMPARED.putAll(items);
    }

    public static void register() {
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            // Vanilla also builds tooltips on background threads (search trees); this reads the player's gear.
            if (!Minecraft.getInstance().isSameThread()) return;
            append(stack, lines);
        });
        ClientTickEvents.END_CLIENT_TICK.register(GearCompareFeature::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> LastHeldGear.stop());
    }

    /** Whether {@link CurrentEquipment} has to keep track of the worn equipment for this. */
    public static boolean tracksEquipment() {
        return AlpakaConfig.instance.gearCompareEnabled;
    }

    // ---- The tooltip ----------------------------------------------------------------------------

    private static void append(ItemStack stack, List<Component> lines) {
        AlpakaConfig config = AlpakaConfig.instance;
        if (!config.gearCompareEnabled || stack.isEmpty() || lines.isEmpty()) return;
        if (!devOnSkyblock && !SkyblockUtils.isOnSkyblock()) return;
        Minecraft mc = Minecraft.getInstance();
        if (config.gearCompareShiftOnly && !mc.hasShiftDown()) return;

        ItemLore lore = stack.get(DataComponents.LORE);
        Info hovered = info(lore);
        if (hovered == null || hovered.slot == null || hovered.stats.isEmpty()) return;
        if (hovered.slot.source == GearText.Source.HELD && !config.gearCompareHeld) return;
        ItemStack other = compared(mc, hovered.slot);
        if (other == null || other.isEmpty()) return;

        List<Component> block = block(stack, lore, hovered, other, mc.font);
        if (block != null) GearTooltip.insert(lines, block, GearText.firstStatName(hovered.stats));
    }

    /** The item the hovered one in {@code slot} is compared with; null or empty when there is none to compare with. */
    private static ItemStack compared(Minecraft mc, GearText.Slot slot) {
        ItemStack dev = DEV_COMPARED.get(slot);
        if (dev != null) return dev;
        LocalPlayer player = mc.player;
        if (player == null) return null;
        return switch (slot.source) {
            case ARMOR -> player.getItemBySlot(switch (slot) {
                case HELMET -> EquipmentSlot.HEAD;
                case CHESTPLATE -> EquipmentSlot.CHEST;
                case LEGGINGS -> EquipmentSlot.LEGS;
                default -> EquipmentSlot.FEET;
            });
            case EQUIPMENT -> {
                ItemStack[] worn = CurrentEquipment.items();
                int index = slot.ordinal() - GearText.Slot.NECKLACE.ordinal();
                yield worn == null || index >= worn.length ? null : worn[index];
            }
            case HELD -> held(player, slot);
        };
    }

    /** The weapon or tool of {@code slot}'s kind in hand, or the one held last. */
    private static ItemStack held(LocalPlayer player, GearText.Slot slot) {
        ItemStack hand = player.getMainHandItem();
        Info inHand = hand.isEmpty() ? null : info(hand.get(DataComponents.LORE));
        if (inHand != null && inHand.slot == slot && !inHand.stats.isEmpty()) return hand;
        String place = CurrentEquipment.currentPlace();
        return place == null ? null : LastHeldGear.get(place, slot);
    }

    // The last block, by what it was made from: the hovered item is asked for every frame, and its
    // lore and the compared item's stay the same objects until the server sends them anew.
    private static ItemLore memoHovered;
    private static ItemLore memoOther;
    private static Component memoOtherName;
    private static int memoFont = -1;
    private static List<Component> memoBlock;

    /** The comparison's lines; null when there is nothing to show. */
    private static List<Component> block(ItemStack stack, ItemLore lore, Info hovered, ItemStack other, Font font) {
        ItemLore otherLore = other.get(DataComponents.LORE);
        Component otherName = other.getHoverName();
        if (lore == memoHovered && otherLore == memoOther && otherName == memoOtherName && memoFont == AlpakaStyle.fontGeneration) {
            return memoBlock;
        }
        memoHovered = lore;
        memoOther = otherLore;
        memoOtherName = otherName;
        memoFont = AlpakaStyle.fontGeneration;
        memoBlock = null;

        Info against = info(otherLore);
        // Worn items are compared by their stats whatever they are, a hat in the helmet slot too;
        // one without any can't be told apart from one whose stats could not be read.
        if (against == null || against.stats.isEmpty() || sameItem(stack, other)) return null;
        List<GearText.Delta> deltas = GearText.diff(hovered.stats, against.stats);
        memoBlock = GearTooltip.lines(otherName, deltas, widest(stack, lore, font), font::width);
        return memoBlock;
    }

    /** The hovered item and the compared one are the same piece: its own tooltip in the armor slot, say. */
    private static boolean sameItem(ItemStack a, ItemStack b) {
        if (a == b) return true;
        String uuidA = ItemData.string(a, "uuid");
        String uuidB = ItemData.string(b, "uuid");
        if (!uuidA.isEmpty() || !uuidB.isEmpty()) return uuidA.equals(uuidB);
        return ItemStack.isSameItemSameComponents(a, b);
    }

    /** The widest of the item's name and lore lines: the comparison does not make the tooltip wider than that. */
    private static int widest(ItemStack stack, ItemLore lore, Font font) {
        int widest = font.width(stack.getHoverName());
        for (Component line : lore.lines()) widest = Math.max(widest, font.width(line));
        return widest;
    }

    // ---- What an item is ------------------------------------------------------------------------

    /** What an item's lore says: its slot or kind (null for anything else) and the stats it starts with. */
    private record Info(GearText.Slot slot, List<GearText.Stat> stats) {
    }

    /** By lore object; thrown away when it grows past {@link #INFOS_KEPT}. Client thread only. */
    private static final Map<ItemLore, Info> INFOS = new IdentityHashMap<>();
    private static final int INFOS_KEPT = 512;

    private static Info info(ItemLore lore) {
        if (lore == null || lore.lines().isEmpty()) return null;
        Info info = INFOS.get(lore);
        if (info == null) {
            if (INFOS.size() >= INFOS_KEPT) INFOS.clear();
            List<String> plain = GearTooltip.plain(lore);
            info = new Info(GearText.slot(plain), GearText.stats(plain));
            INFOS.put(lore, info);
        }
        return info;
    }

    // ---- Last held ------------------------------------------------------------------------------

    /** The main hand's stack when it was last looked at; a new stack in the slot is a new object. */
    private static ItemStack lastHand;

    private static void tick(Minecraft mc) {
        LastHeldGear.tick();
        AlpakaConfig config = AlpakaConfig.instance;
        if (!config.gearCompareEnabled || !config.gearCompareHeld || mc.player == null) {
            lastHand = null;
            return;
        }
        ItemStack hand = mc.player.getMainHandItem();
        if (hand == lastHand) return;
        Info info = hand.isEmpty() ? null : info(hand.get(DataComponents.LORE));
        if (info == null || info.slot == null || info.slot.source != GearText.Source.HELD || info.stats.isEmpty()) {
            lastHand = hand;
            return;
        }
        String place = CurrentEquipment.currentPlace();
        // Asked again next tick, until SkyBlock has named the profile.
        if (place == null) return;
        lastHand = hand;
        LastHeldGear.remember(place, info.slot, hand, info.stats);
    }
}
