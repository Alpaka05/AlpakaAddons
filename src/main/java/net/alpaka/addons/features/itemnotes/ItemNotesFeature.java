package net.alpaka.addons.features.itemnotes;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.utils.PhysicalInput;
import net.alpaka.addons.utils.TextInputFocus;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Item Notes: a private note on one item, like "for Kuudra" or "don't sell".
 *
 * The key, pressed over an item in any menu, opens {@link ItemNoteEditorScreen} for it. The note
 * is found again by the item's SkyBlock uuid (the one Item Protection uses), so it follows that
 * exact item through storage, trades and reforges, and never lands on its twin. It shows as lines
 * of its own in the item's tooltip and as a small dot in its slot's corner, in the note's tag
 * color. {@link ItemNotesScreen} lists every note.
 *
 * Only reads what the game already shows and draws on the player's own screen; nothing is sent.
 */
public final class ItemNotesFeature {
    private ItemNotesFeature() {}

    public static NoteKey KEY;

    /** {@link AlpakaConfig#itemNotesTooltipPosition}: the note right under the item's name, or under everything. */
    public static final String[] POSITIONS = {"Under Name", "At Bottom"};
    private static final int AT_BOTTOM = 1;

    /** The note's lines wrap at this width, about as wide as SkyBlock's own lore runs. */
    private static final int TOOLTIP_WIDTH = 180;
    /** A warm paper white, apart from the grays and stat colors of Hypixel's lore. */
    private static final int NOTE_TEXT = 0xEFE4CC;
    private static final String BAR = "│ ";
    /**
     * The dot of a note without a tag: dark ink. The tag-less gray of the tooltip's bar would
     * vanish on the light gray of a chest's slots.
     */
    private static final int INK_DOT = 0xFF3A3A44;

    public static void register() {
        KEY = AlpakaKeyBinds.register(new NoteKey());
        ItemNotes.load();
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> !KEY.matches(event) || !keyPressed(s));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !KEY.matchesMouse(event) || !keyPressed(s));
        });
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            // Vanilla builds tooltips on background threads too (search trees); notes are for the eye.
            if (!Minecraft.getInstance().isSameThread()) return;
            addTooltip(stack, lines);
        });
        ClientTickEvents.END_CLIENT_TICK.register(ItemNotes::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ItemNotes.leftServer());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ItemNotes.flush());
    }

    private static boolean enabled() {
        return AlpakaConfig.instance.itemNotesEnabled;
    }

    /** The key in a menu. True when it opened the editor, so the menu does not get it too. */
    static boolean keyPressed(Screen screen) {
        if (!enabled() || TextInputFocus.isTyping(screen)) return false;
        if (!(screen instanceof AbstractContainerScreen<?> container)) return false;
        Slot slot = ((AbstractContainerScreenAccessor) container).alpaka$hoveredSlot();
        if (slot == null || !slot.hasItem()) return false;
        // An item held on the cursor would hang in the air behind the editor.
        if (!container.getMenu().getCarried().isEmpty()) return false;
        AlpakaStyle.click();
        Minecraft.getInstance().gui.setScreen(ItemNoteEditorScreen.forItem(screen, slot.getItem().copy()));
        return true;
    }

    /** Whether the Item Notes key is held down right now, read from the device. */
    static boolean keyHeld() {
        return KEY != null && KEY.isHeld();
    }

    /** "Press M over an item in a menu", with the key bound now; or how to get one. */
    static String howToAdd() {
        if (KEY == null || KEY.isUnbound()) return "Bind the Item Notes key in the settings, then press it over an item in a menu.";
        return "Press " + KEY.getTranslatedKeyMessage().getString() + " over an item in a menu to write one.";
    }

    // ---- Tooltip --------------------------------------------------------------------------------

    private static void addTooltip(ItemStack stack, List<Component> lines) {
        if (!enabled() || lines.isEmpty()) return;
        ItemNote note = ItemNotes.of(stack);
        if (note == null) return;
        List<Component> noteLines = tooltipLines(note);
        if (AlpakaConfig.instance.itemNotesTooltipPosition == AT_BOTTOM) {
            lines.add(Component.empty());
            lines.addAll(noteLines);
            return;
        }
        // Under the name, apart from the lore below by one empty line (unless the lore starts with one).
        int after = 1 + noteLines.size();
        lines.addAll(1, noteLines);
        if (lines.size() > after && !lines.get(after).getString().isEmpty()) lines.add(after, Component.empty());
    }

    private static ItemNote linesFor;
    private static int linesFontGeneration = -1;
    private static List<Component> linesCache = List.of();

    /**
     * The note as tooltip lines: each behind a thin bar in the tag's color, the text in a warm white
     * and slanted, wrapped to {@link #TOOLTIP_WIDTH}. Built again only when the note or the font
     * changed; vanilla asks for the tooltip anew every frame.
     */
    static List<Component> tooltipLines(ItemNote note) {
        if (note == linesFor && linesFontGeneration == AlpakaStyle.fontGeneration) return linesCache;
        Font font = Minecraft.getInstance().font;
        Style bar = Style.EMPTY.withColor(TextColor.fromRgb(note.tag().color() & 0xFFFFFF));
        Style text = Style.EMPTY.withColor(TextColor.fromRgb(NOTE_TEXT)).withItalic(true);
        int room = TOOLTIP_WIDTH - font.width(FormattedText.of(BAR, bar));
        String all = note.text();
        List<Component> out = new ArrayList<>();
        for (NoteText.Line line : NoteText.wrap(all, room, s -> font.width(FormattedText.of(s, text)))) {
            out.add(Component.empty()
                    .append(Component.literal(BAR).withStyle(bar))
                    .append(Component.literal(all.substring(line.start(), line.end())).withStyle(text)));
        }
        linesFor = note;
        linesFontGeneration = AlpakaStyle.fontGeneration;
        linesCache = List.copyOf(out);
        return linesCache;
    }

    // ---- The dot in the slot --------------------------------------------------------------------

    /**
     * Before vanilla draws a slot's item: a small dot on the slot's top right corner when the item
     * has a note. It sits mostly on the slot's frame and is drawn first, so the item always stays
     * on top of the few pixels it shares with it.
     */
    public static void drawMark(GuiGraphicsExtractor graphics, Slot slot) {
        if (!enabled() || slot == null || !slot.hasItem()) return;
        ItemStack stack = slot.getItem();
        ItemNote note = ItemNotes.of(stack);
        if (note == null) return;
        ItemNotes.seen(stack, note);
        if (!AlpakaConfig.instance.itemNotesShowMark) return;
        dot(graphics, slot.x + 14, slot.y - 2, note.tag() == NoteTag.NONE ? INK_DOT : note.tag().color());
    }

    /**
     * A round dot, 4 pixels across, on whole GUI pixels: its corners cut, a light pixel up left and
     * a darker edge down right so it reads as a bead on the frame's light and dark lines alike.
     * Drawn at (slot x + 14, slot y - 2) it covers the corner of the slot's frame and only three
     * pixels of the item's 16 by 16, the item's outermost corner.
     */
    static void dot(GuiGraphicsExtractor g, int x, int y, int color) {
        g.fill(x + 1, y, x + 3, y + 1, color);
        g.fill(x, y + 1, x + 4, y + 3, color);
        g.fill(x + 1, y + 3, x + 3, y + 4, color);
        g.fill(x + 1, y + 1, x + 2, y + 2, mix(color, 0xFFFFFFFF, 0.45f));
        int edge = mix(color, 0xFF000000, 0.3f);
        g.fill(x + 3, y + 2, x + 4, y + 3, edge);
        g.fill(x + 2, y + 3, x + 3, y + 4, edge);
    }

    /** {@code from} moved {@code t} of the way towards {@code to}, opaque. */
    static int mix(int from, int to, float t) {
        int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int gr = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return 0xFF000000 | (r << 16) | (gr << 8) | b;
    }

    // ---- The key --------------------------------------------------------------------------------

    /**
     * The Item Notes key, M unless changed: N would be the note's letter, but vanilla keeps it for
     * F3+N. A subclass only so the bound key can be read for holding.
     */
    public static final class NoteKey extends KeyMapping {
        NoteKey() {
            super("key.alpaka.item_notes", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, AlpakaKeyCategory.CATEGORY);
        }

        /** Whether the bound key is physically down: a key mapping hears nothing while a menu is open. */
        boolean isHeld() {
            return PhysicalInput.isDown(this.key);
        }
    }
}
