package net.alpaka.addons.features.itemprotection;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.alpaka.addons.utils.DungeonState;
import net.alpaka.addons.utils.SkyblockUtils;
import net.alpaka.addons.utils.TextInputFocus;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * Item Protection: the key, pressed over an item in any menu, protects it (or lifts the
 * protection). A protected item is kept from the ways it can be lost by a slip:
 * <ul>
 *   <li>dropped with the drop key, from the hotbar or out of a menu, or by clicking it outside the menu;</li>
 *   <li>clicked into a menu that takes it for good: an NPC shop (which buys it at once), Trades,
 *       Salvage, and the Auction House's auction creation.</li>
 * </ul>
 *
 * Entirely on the client, and it only ever withholds: a refused click or drop is dropped before
 * vanilla handles it, so nothing reaches the server and the menu stays as it is. Nothing is sent
 * in its place. The messages and the sound are local.
 */
public final class ItemProtectionFeature {
    private ItemProtectionFeature() {}

    public static KeyMapping KEY;

    /** One "is protected" line per this many milliseconds, however often the player tries. */
    private static final long MESSAGE_GAP_MS = 1500;
    private static long lastBlockedMessage;

    /** How often a protection that couldn't be written to disk is tried again: every 30 seconds. */
    private static final int RETRY_SAVE_TICKS = 600;
    private static int ticks;

    // The padlock drawn in a protected item's slot corner.
    private static final int LOCK_BODY = 0xFFFFC233;
    private static final int LOCK_SHACKLE = 0xFFE6E6E6;
    private static final int LOCK_HOLE = 0xFF5C3B00;
    private static final int LOCK_SHADOW = 0xC0000000;

    /** The menu and mouse button of a key press kept from the menu, whose release is kept from it too. */
    private static Screen swallowedIn = null;
    private static int swallowedButton = -1;

    public static void register() {
        KEY = AlpakaKeyBinds.register(new KeyMapping("key.alpaka.item_protection", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), AlpakaKeyCategory.CATEGORY));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> !KEY.matches(event) || !keyPressed(s));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
                if (!KEY.matchesMouse(event) || !keyPressed(s)) return true;
                swallowedIn = s;
                swallowedButton = event.button();
                return false;
            });
            // The key on a mouse button: its release is kept from the menu too, which never saw the
            // press; a release on its own would put a carried item down in the slot under the mouse.
            ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> {
                if (s != swallowedIn || event.button() != swallowedButton) return true;
                swallowedIn = null;
                swallowedButton = -1;
                return false;
            });
            ScreenEvents.remove(screen).register(s -> {
                if (s == swallowedIn) swallowedIn = null;
            });
        });
        // A list that couldn't be read leaves every item unprotected: read it on joining and say so
        // in chat, instead of the player finding out when a weapon is sold.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (enabled()) ProtectedItems.count();
        });
        // A change that couldn't be written is tried again until it is on disk, and once more on quitting.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ProtectedItems.retrySave());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (++ticks % RETRY_SAVE_TICKS == 0) ProtectedItems.retrySave();
            if (client.player == null) return;
            String problem = ProtectedItems.takeProblem();
            if (problem != null) message(Component.literal(problem).withStyle(ChatFormatting.RED));
        });
    }

    private static boolean enabled() {
        return AlpakaConfig.instance.itemProtectionEnabled;
    }

    /** Whether a key repeating is the Item Protection key held in a menu, which acts once per press only. */
    public static boolean swallowsRepeat(KeyEvent event) {
        if (KEY == null || !enabled() || !KEY.matches(event)) return false;
        Screen screen = Minecraft.getInstance().gui.screen();
        return screen instanceof AbstractContainerScreen<?> && !TextInputFocus.isTyping(screen);
    }

    /** The key in a menu. True when it protected or unprotected an item, so the menu does not get it too. */
    static boolean keyPressed(Screen screen) {
        if (!enabled() || TextInputFocus.isTyping(screen)) return false;
        if (!(screen instanceof AbstractContainerScreen<?> container)) return false;
        Slot slot = ((AbstractContainerScreenAccessor) container).alpaka$hoveredSlot();
        if (slot == null || !slot.hasItem()) return false;
        ItemStack stack = slot.getItem();
        String uuid = ProtectedItems.uuidOf(stack);
        if (uuid.isEmpty()) {
            message(Component.literal("Only items with an id of their own (weapons, armor, tools, accessories, pets) can be protected.")
                    .withStyle(ChatFormatting.GRAY));
            return true;
        }
        boolean now = ProtectedItems.toggle(uuid);
        MutableComponent text = Component.empty();
        if (now) {
            text.append(Component.literal("Protected ").withStyle(ChatFormatting.GREEN));
            text.append(stack.getHoverName());
            text.append(Component.literal(". It can't be dropped, sold or salvaged now.").withStyle(ChatFormatting.GRAY));
        } else {
            text.append(Component.literal("Removed the protection from ").withStyle(ChatFormatting.YELLOW));
            text.append(stack.getHoverName());
            text.append(Component.literal(".").withStyle(ChatFormatting.GRAY));
        }
        String unsaved = ProtectedItems.notSavedReason();
        if (unsaved != null) text.append(Component.literal(" " + unsaved).withStyle(ChatFormatting.RED));
        message(text);
        play(now ? 1.6f : 0.9f, SoundEvents.NOTE_BLOCK_PLING.value());
        return true;
    }

    /**
     * Every click of a menu passes here before vanilla handles it. False keeps a protected item
     * from being thrown, dropped outside the menu, or clicked into a menu that takes it.
     */
    public static boolean allowSlotClick(AbstractContainerScreen<?> screen, Slot slot, int slotId, int button, ContainerInput input) {
        if (!enabled() || ProtectedItems.count() == 0) return true;
        AbstractContainerMenu menu = screen.getMenu();
        ItemStack clicked = slot != null ? slot.getItem() : ItemStack.EMPTY;
        ItemStack carried = menu.getCarried();

        // Thrown with the drop key, or put down outside the menu: both drop it on the ground.
        if (input == ContainerInput.THROW && ProtectedItems.isProtected(clicked)) return refuse(clicked);
        if (slotId == AbstractContainerMenu.SLOT_CLICKED_OUTSIDE && input == ContainerInput.PICKUP
                && ProtectedItems.isProtected(carried)) return refuse(carried);

        // Menus where a click hands the item over for good. Only the player's own items count; an
        // item already in the menu (a shop's buyback, the salvage slot) may always be taken back.
        boolean ownProtected = slot != null && slot.container instanceof Inventory && ProtectedItems.isProtected(clicked);
        ItemStack swapped = swappedHotbarItem(input, button);
        boolean swapProtected = ProtectedItems.isProtected(swapped);
        boolean placesProtected = slot != null && !(slot.container instanceof Inventory) && ProtectedItems.isProtected(carried);
        if (!ownProtected && !swapProtected && !placesProtected) return true;
        if (!takesItems(screen)) return true;
        return refuse(ownProtected ? clicked : swapProtected ? swapped : carried);
    }

    /**
     * The drop key outside a menu: false keeps the selected hotbar item when it is protected. In a
     * dungeon run the same key is the class ability and drops nothing, so there it goes through.
     */
    public static boolean allowDrop(LocalPlayer player) {
        if (!enabled() || player == null) return true;
        if (AlpakaConfig.instance.itemProtectionDungeonAbilities && DungeonState.inDungeon()) return true;
        ItemStack selected = player.getInventory().getSelectedItem();
        return !ProtectedItems.isProtected(selected) || refuse(selected);
    }

    /** The hotbar item a number key would swap into the hovered slot, or empty. */
    private static ItemStack swappedHotbarItem(ContainerInput input, int button) {
        if (input != ContainerInput.SWAP) return ItemStack.EMPTY;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || button < 0 || button >= player.getInventory().getContainerSize()) return ItemStack.EMPTY;
        return player.getInventory().getItem(button);
    }

    /** Whether the open SkyBlock menu takes an item clicked into it for good. */
    static boolean takesItems(AbstractContainerScreen<?> screen) {
        if (!SkyblockUtils.isOnSkyblock()) return false;
        if (takesItems(SkyblockUtils.cleanColor(screen.getTitle().getString()))) return true;
        // An NPC shop has no title of its own (it is the NPC's name), but always its "Sell Item"
        // slot, which turns into the buyback slot once something is sold.
        for (Slot s : screen.getMenu().slots) {
            if (s.container instanceof Inventory || !s.hasItem()) continue;
            if (isShopSlot(SkyblockUtils.cleanColor(s.getItem().getHoverName().getString()), loreOf(s.getItem()))) return true;
        }
        return false;
    }

    /**
     * Menus known by their title: Trades, Salvage, the Auction House and its "Create Auction" and
     * "Create BIN Auction" (which put it up for sale) and the trade with another player, titled "You",
     * a run of spaces and the other player's name. The menus for browsing and buying ("Auctions
     * Browser", "BIN Auction View") take nothing, so the player's items stay free to move there.
     */
    static boolean takesItems(String title) {
        String t = title.trim();
        // Trimming only touches the ends, so the spaces between "You" and the name are still there.
        return t.equals("Trades") || t.startsWith("Salvage") || t.endsWith("Auction House")
                || t.startsWith("Create ") && t.endsWith("Auction") || t.startsWith("You    ");
    }

    static boolean isShopSlot(String name, java.util.List<String> lore) {
        if (name.trim().equals("Sell Item")) return true;
        for (String line : lore) {
            if (line.contains("them to this Shop!") || line.contains("Click to buyback!")) return true;
        }
        return false;
    }

    private static java.util.List<String> loreOf(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>(lore.lines().size());
        for (Component line : lore.lines()) out.add(SkyblockUtils.cleanColor(line.getString()));
        return out;
    }

    /** Always false, for {@code return refuse(...)}: tells the player why nothing happened. */
    private static boolean refuse(ItemStack stack) {
        play(0.6f, SoundEvents.NOTE_BLOCK_BASS.value());
        long now = System.currentTimeMillis();
        if (now - lastBlockedMessage < MESSAGE_GAP_MS) return false;
        lastBlockedMessage = now;
        MutableComponent text = Component.empty().append(stack.getHoverName())
                .append(Component.literal(" is protected.").withStyle(ChatFormatting.RED));
        if (KEY != null && !KEY.isUnbound()) {
            text.append(Component.literal(" Press " + KEY.getTranslatedKeyMessage().getString()
                    + " over it in a menu to remove the protection.").withStyle(ChatFormatting.GRAY));
        }
        message(text);
        return false;
    }

    /** After vanilla drew a slot's item: a small padlock in its top left corner when it is protected. */
    public static void drawLock(GuiGraphicsExtractor graphics, Slot slot) {
        if (!enabled() || !AlpakaConfig.instance.itemProtectionShowLock || slot == null || !slot.hasItem()) return;
        if (!ProtectedItems.isProtected(slot.getItem())) return;
        int x = slot.x;
        int y = slot.y;
        // 5 wide, 6 tall: a shackle of 3 rows over a body of 3, with a shadow one pixel down right.
        lockShape(graphics, x + 1, y + 1, LOCK_SHADOW, LOCK_SHADOW, LOCK_SHADOW);
        lockShape(graphics, x, y, LOCK_SHACKLE, LOCK_BODY, LOCK_HOLE);
    }

    private static void lockShape(GuiGraphicsExtractor g, int x, int y, int shackle, int body, int hole) {
        g.fill(x + 1, y, x + 4, y + 1, shackle);
        g.fill(x + 1, y + 1, x + 2, y + 3, shackle);
        g.fill(x + 3, y + 1, x + 4, y + 3, shackle);
        g.fill(x, y + 3, x + 5, y + 6, body);
        if (hole != body) g.fill(x + 2, y + 4, x + 3, y + 5, hole);
    }

    private static void message(Component text) {
        AlpakaPrefix.send(text);
    }

    private static void play(float pitch, net.minecraft.sounds.SoundEvent sound) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, 0.6f));
    }
}
