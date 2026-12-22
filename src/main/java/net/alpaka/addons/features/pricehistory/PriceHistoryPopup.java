package net.alpaka.addons.features.pricehistory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import com.mojang.serialization.JsonOps;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.client.gui.PloppAnimation;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.itemvalue.ItemPrices;
import net.alpaka.addons.features.itemvalue.ItemValue;
import net.alpaka.addons.features.market.ItemIcons;
import net.alpaka.addons.features.market.ItemTags;
import net.alpaka.addons.features.market.MarketIcons;
import net.alpaka.addons.features.market.MarketInk;
import net.alpaka.addons.features.market.MarketKind;
import net.alpaka.addons.features.market.Markets;
import net.alpaka.addons.features.market.PriceGraph;
import net.alpaka.addons.utils.ItemData;
import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.locale.Language;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.List;

/**
 * The Price History popup: a small window beside the item it was opened on, over the menu, with
 * SkyCofl's price graph of that item - the Bazaar's buy and sell price, or the Auction House's
 * average and lowest sale.
 *
 * Its header is a handle: held there, the popup can be moved like a window, and it stays where it
 * was put until it is opened on another item.
 *
 * It belongs to the menu it was opened in and goes with it. While it is open it takes the clicks
 * meant for it and every click beside it, which closes it, so nothing reaches a slot of the menu
 * by accident; the mouse over it hides the slots underneath from the menu, so they neither light
 * up nor show their tooltips through it.
 */
public final class PriceHistoryPopup {
    private PriceHistoryPopup() {}

    // ---- Layout, in GUI pixels ------------------------------------------------------------------

    /** Narrow enough to fit beside a chest at the usual GUI scales, so it covers none of the menu. */
    private static final int WIDTH = 220;
    private static final int PAD = AlpakaStyle.PAD;
    private static final int HEADER_H = AlpakaStyle.HEADER_H;
    /** The graph under the header, from the figures above its plot to the range picker below it. */
    private static final int GRAPH_H = 168;
    private static final int GRAPH_MIN_H = 120;
    /** Kept between the popup and the screen's edge. */
    private static final int EDGE = 4;
    /** Between the popup and the menu it sits beside. */
    private static final int GAP = 6;

    // ---- State ----------------------------------------------------------------------------------

    /** The menu it was opened in; null while closed. */
    private static Screen screen = null;
    private static ItemStack stack = ItemStack.EMPTY;
    /** The item's SkyBlock data as JSON, or null for an item without any. */
    private static JsonObject data = null;
    /** Which market the item trades on, once the prices tell; the Auction House until then. */
    private static MarketKind market = null;
    private static int marketFor = Integer.MIN_VALUE;

    private static int anchorX, anchorY;
    private static long openedAt = 0L;

    // The last frame's layout, for the mouse.
    private static int panelX, panelY, panelW, panelH;
    private static final List<Hit> hits = new ArrayList<>();
    private static Object tipKey = null;
    private static long tipSince = 0L;
    /** A mouse button whose press the popup took, so its release and drags are not the menu's either. */
    private static int heldButton = -1;
    /** The menu that press came in; a click beside the popup closes it, the menu stays. */
    private static Screen heldIn = null;

    /** Whether the header is held and the popup follows the mouse, like a window by its title bar. */
    private static boolean dragging = false;
    /** Where the mouse took hold, from the popup's corner. */
    private static int grabX, grabY;
    /** Whether it was moved; then it stays where it was put rather than beside the item. */
    private static boolean moved = false;
    private static int movedX, movedY;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return AlpakaStyle.inside(mx, my, x, y, w, h);
        }
    }

    // ---- Opening and closing --------------------------------------------------------------------

    public static boolean isOpen() {
        return screen != null;
    }

    static boolean isOpenIn(Screen in) {
        return screen != null && screen == in;
    }

    /** Whether the popup is open in this menu and shows this item. */
    static boolean shows(Screen in, ItemStack item) {
        return screen == in && ItemStack.isSameItemSameComponents(stack, item);
    }

    /**
     * Whether the item's own tooltip is to stay hidden: the popup is open on it, beside the mouse
     * that is still on the item, and the tooltip would cover it.
     */
    public static boolean hidesTooltipOf(Screen in, ItemStack item) {
        return screen != null && !item.isEmpty() && shows(in, item);
    }

    /** Opens the popup on an item of a menu, beside the mouse. */
    public static void open(Screen in, ItemStack item, double mouseX, double mouseY) {
        screen = in;
        stack = item.copy();
        data = skyblockData(item);
        market = null;
        marketFor = Integer.MIN_VALUE;
        anchorX = (int) Math.round(mouseX);
        anchorY = (int) Math.round(mouseY);
        openedAt = System.currentTimeMillis();
        tipKey = null;
        panelW = 0;
        dragging = false;
        moved = false;
    }

    public static void close() {
        screen = null;
        stack = ItemStack.EMPTY;
        data = null;
        market = null;
        hits.clear();
        heldButton = -1;
        panelW = 0;
        dragging = false;
        moved = false;
    }

    /** The menu closed or was replaced: the popup goes with it. */
    static void screenRemoved(Screen removed) {
        if (removed == screen) close();
        // Its release never comes, and must not take the first one in the next menu.
        if (removed == heldIn) {
            heldIn = null;
            heldButton = -1;
        }
    }

    /**
     * The item's SkyBlock data, as JSON; null for one without, such as a menu's display item - the
     * Bazaar's products above all - whose id is then found by its name ({@link #idByName}).
     */
    private static JsonObject skyblockData(ItemStack item) {
        CustomData custom = item.get(DataComponents.CUSTOM_DATA);
        if (custom != null) {
            JsonElement json = NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, ItemData.view(custom));
            // Only a SkyBlock id (a string); anything else under "id" is another server's, found by name.
            if (json.isJsonObject() && json.getAsJsonObject().get("id") instanceof JsonPrimitive id && id.isString()) {
                return json.getAsJsonObject();
            }
        }
        return null;
    }

    /**
     * The item's id found by its name, for one that carries no data; null while unknown. Asked several
     * times a frame: once SkyCofl's names have answered for this popup's item, the answer is kept.
     */
    private static String idByName() {
        if (idByNameStack == stack && idByNameScreen == screen) return idByName;
        MarketKind kind = Markets.context(screen);
        String name = SkyblockUtils.cleanColor(stack.getHoverName().getString());
        ItemTags.Tag tag = ItemTags.of(stack, name, kind == null ? MarketKind.BAZAAR : kind);
        // A name not found is only final once the names are in; a failed load is tried again.
        if (tag.lookup() == ItemTags.Lookup.FOUND || tag.lookup() == ItemTags.Lookup.UNKNOWN && ItemTags.namesLoaded()) {
            idByNameStack = stack;
            idByNameScreen = screen;
            idByName = tag.tag();
        }
        return tag.tag();
    }

    /** What {@link #idByName} answered, and for which item and menu. */
    private static ItemStack idByNameStack;
    private static Screen idByNameScreen;
    private static String idByName;

    // ---- The market -----------------------------------------------------------------------------

    private static final ItemValue.Prices PRICES = ItemPrices::quote;
    private static final ItemValue.Catalog CATALOG = new ItemValue.Catalog() {
        @Override
        public String name(String id) {
            return ItemIcons.name(id);
        }

        @Override
        public ItemIcons.Upgrades upgrades(String id) {
            return ItemIcons.upgrades(id);
        }
    };

    /**
     * Which market the item itself trades on: the one its base price comes from, worked out the way
     * every price in the mod is, so a pet or a rune finds the market of its own variant. Worked out
     * again only when the prices or the item list changed.
     */
    private static MarketKind market() {
        if (!AlpakaConfig.instance.allowApiCalls) return MarketKind.AUCTION_HOUSE;
        ItemPrices.refresh();
        int key = (ItemPrices.version() << 1) | (ItemIcons.ready() ? 1 : 0);
        if (key == marketFor) return market == null ? MarketKind.AUCTION_HOUSE : market;
        JsonObject source = data;
        if (source == null) {
            String id = idByName();
            if (id == null) return MarketKind.AUCTION_HOUSE;
            source = new JsonObject();
            source.addProperty("id", id);
        }
        marketFor = key;
        market = null;
        for (ItemValue.Part part : ItemValue.of(source, PRICES, CATALOG).parts()) {
            if (part.group() == ItemValue.Group.BASE && part.market() != null) {
                market = part.market();
                break;
            }
        }
        return market == null ? MarketKind.AUCTION_HOUSE : market;
    }

    // ---- Drawing --------------------------------------------------------------------------------

    /** Draws the popup over its menu, after the menu and before the tooltips. */
    public static void render(GuiGraphicsExtractor graphics) {
        if (screen == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != screen) {
            close();
            return;
        }
        long now = System.currentTimeMillis();
        Font font = mc.font;
        int screenW = graphics.guiWidth();
        int screenH = graphics.guiHeight();
        int mx = (int) Math.floor(cursorX());
        int my = (int) Math.floor(cursorY());
        hits.clear();

        int w = Math.min(WIDTH, screenW - 2 * EDGE);
        int maxH = screenH - 2 * EDGE;
        int graphH = Math.max(GRAPH_MIN_H, Math.min(GRAPH_H, maxH - HEADER_H - PAD));
        int h = Math.min(maxH, HEADER_H + PAD + graphH + PAD);

        // Beside the menu where there is room, so none of its slots are covered; else beside the item.
        int x;
        int y;
        int[] beside = besideMenu(w, h, screenW, screenH);
        if (beside != null) {
            x = beside[0];
            y = beside[1];
        } else {
            x = anchorX + 12;
            if (x + w > screenW - EDGE) x = anchorX - 12 - w;
            x = Math.max(EDGE, Math.min(screenW - EDGE - w, x));
            y = Math.max(EDGE, Math.min(screenH - EDGE - h, anchorY - 16));
        }
        if (dragging) {
            moved = true;
            movedX = mx - grabX;
            movedY = my - grabY;
            graphics.requestCursor(CursorTypes.RESIZE_ALL);
        }
        if (moved) {
            x = Math.max(EDGE, Math.min(screenW - EDGE - w, movedX));
            y = Math.max(EDGE, Math.min(screenH - EDGE - h, movedY));
        }
        panelX = x;
        panelY = y;
        panelW = w;
        panelH = h;

        MarketKind kind = market();

        graphics.nextStratum();
        float scale = PloppAnimation.getOpenScale(openedAt);
        boolean scaling = scale < 0.999f;
        if (scaling) {
            graphics.pose().pushMatrix();
            graphics.pose().scaleAround(scale, scale, Math.max(x, Math.min(x + w, anchorX)), Math.max(y, Math.min(y + h, anchorY)));
        }
        // Items are never drawn under a fractional scale, where some of their texels come out one
        // pixel wide and others two: the icon fills its well once the pop-in (a fifth of a second) ends.
        AlpakaStyle.popover(graphics, x, y, w, h);
        // The header in its own tone, as every window has it, and the edge again over the band.
        AlpakaStyle.headerBand(graphics, x, y, w);
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.PANEL_RADIUS, AlpakaStyle.LINE);
        AlpakaStyle.headerLine(graphics, x, y, w);
        drawHeader(graphics, font, kind, x, y, w, mx, my, scaling);
        String tip = drawGraph(graphics, font, kind, x + PAD, y + HEADER_H + PAD, w - 2 * PAD, graphH, mx, my, !scaling);
        if (scaling) graphics.pose().popMatrix();

        drawTooltip(graphics, font, screenW, screenH, mx, my, tip, now);
    }

    /**
     * Where the popup goes beside its menu: on the side of the item it was opened on, else the other
     * side, its top level with the menu's. Null when neither side has room.
     */
    private static int[] besideMenu(int w, int h, int screenW, int screenH) {
        if (!(screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> menu)) return null;
        net.alpaka.addons.mixin.AbstractContainerScreenAccessor at = (net.alpaka.addons.mixin.AbstractContainerScreenAccessor) menu;
        int left = at.alpaka$leftPos();
        int right = left + at.alpaka$imageWidth();
        int y = Math.max(EDGE, Math.min(screenH - EDGE - h, at.alpaka$topPos()));
        boolean rightFits = right + GAP + w <= screenW - EDGE;
        boolean leftFits = left - GAP - w >= EDGE;
        boolean preferRight = anchorX >= (left + right) / 2;
        if (rightFits && (preferRight || !leftFits)) return new int[] {right + GAP, y};
        if (leftFits) return new int[] {left - GAP - w, y};
        return null;
    }

    /** The item, its name and the market it trades on, and the close button. */
    private static void drawHeader(GuiGraphicsExtractor graphics, Font font, MarketKind kind, int x, int y, int w,
                                   int mx, int my, boolean iconHidden) {
        int rarity = MarketInk.vivid(MarketInk.nameColor(stack.getHoverName()));
        int well = 22;
        int wx = x + PAD;
        int wy = y + (HEADER_H - well) / 2;
        ModernGuiUtils.drawRoundedRect(graphics, wx, wy, well, well, 5, MarketIcons.fade(rarity, 0.14f));
        if (!iconHidden) {
            graphics.item(stack, wx + 3, wy + 3);
            graphics.itemDecorations(font, stack, wx + 3, wy + 3);
        }

        int close = 14;
        int closeX = x + w - PAD - close;
        int closeY = y + (HEADER_H - close) / 2;
        boolean hoverClose = AlpakaStyle.inside(mx, my, closeX, closeY, close, close);
        if (hoverClose) ModernGuiUtils.drawRoundedRect(graphics, closeX, closeY, close, close, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.ROW_SELECTED);
        MarketIcons.draw(graphics, MarketIcons.Glyph.CLOSE, closeX + 3, closeY + 3, 8, hoverClose ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_MUTED);
        hits.add(new Hit(closeX, closeY, close, close, () -> {
            AlpakaStyle.click();
            close();
        }));

        int tx = wx + well + 6;
        int room = closeX - 4 - tx;
        styled(graphics, font, stack.getHoverName(), tx, y + 7, room);
        String where = kind == MarketKind.BAZAAR ? "Bazaar" : "Auction House";
        graphics.text(font, GuiFont.text(AlpakaStyle.ellipsize(font, where, room)), tx, y + 19, AlpakaStyle.TEXT_MUTED, false);
    }

    /** The item's price history. Returns a tooltip for the control under the mouse. */
    private static String drawGraph(GuiGraphicsExtractor graphics, Font font, MarketKind kind, int x, int y, int w, int h,
                                    int mx, int my, boolean interactive) {
        ItemTags.Tag tag = AlpakaConfig.instance.allowApiCalls
                ? ItemTags.of(stack, SkyblockUtils.cleanColor(stack.getHoverName().getString()), kind)
                : new ItemTags.Tag(ItemTags.Lookup.UNKNOWN, null);
        String[] tip = {null};
        PriceGraph.draw(graphics, font, kind, tag, x, y, w, h, interactive ? mx : -10000, interactive ? my : -10000,
                (hx, hy, hw, hh, action, tipText) -> {
                    if (!interactive) return;
                    hits.add(new Hit(hx, hy, hw, hh, () -> {
                        AlpakaStyle.click();
                        action.run();
                    }));
                    if (tipText != null && AlpakaStyle.inside(mx, my, hx, hy, hw, hh)) {
                        tip[0] = tipText;
                        hovered = "graph:" + hx + ":" + hy;
                    }
                });
        return tip[0];
    }

    // ---- Tooltips -------------------------------------------------------------------------------

    private static Object hovered = null;

    private static void drawTooltip(GuiGraphicsExtractor graphics, Font font, int screenW, int screenH, int mx, int my,
                                    String tip, long now) {
        Object key = tip == null ? null : hovered;
        hovered = null;
        if (key == null || !key.equals(tipKey)) {
            tipKey = key;
            tipSince = now;
        }
        if (tip != null && now - tipSince >= AlpakaStyle.TOOLTIP_DELAY_MS) {
            AlpakaStyle.tooltip(graphics, font, screenW, screenH, mx, my, tip);
        }
    }

    // ---- Input ----------------------------------------------------------------------------------

    /** Whether the mouse is over the open popup in this menu, which then hides what is under it. */
    public static boolean coversMouse(Screen in) {
        if (screen == null || in != screen || panelW <= 0) return false;
        return AlpakaStyle.inside(cursorX(), cursorY(), panelX, panelY, panelW, panelH);
    }

    /**
     * A click in the menu while the popup is open: on the popup it does what it hits; beside it, it
     * closes the popup. Either way the menu does not get it. False when the popup is not open there.
     */
    static boolean mouseClicked(Screen in, double mx, double my, int button) {
        if (screen == null || in != screen) return false;
        heldButton = button;
        heldIn = in;
        if (!AlpakaStyle.inside(mx, my, panelX, panelY, panelW, panelH)) {
            close();
            heldButton = button;
            heldIn = in;
            return true;
        }
        if (button != MouseButtons.LEFT) return true;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (hit.contains(mx, my)) {
                hit.action().run();
                return true;
            }
        }
        // The header, where nothing else answers, is the handle to move the popup by.
        if (my < panelY + HEADER_H) {
            dragging = true;
            grabX = (int) Math.floor(mx) - panelX;
            grabY = (int) Math.floor(my) - panelY;
        }
        return true;
    }

    /** The release of a press the popup took. */
    static boolean mouseReleased(Screen in, int button) {
        if (heldButton < 0 || button != heldButton || in != heldIn) return false;
        heldButton = -1;
        heldIn = null;
        dragging = false;
        return true;
    }

    /** A drag that began on the popup, or beside it while it was open. */
    static boolean mouseDragged(Screen in, int button) {
        return heldButton >= 0 && button == heldButton && in == heldIn;
    }

    /** The wheel over the popup goes nowhere, so the menu under it does not scroll either. */
    static boolean mouseScrolled(Screen in, double mx, double my) {
        return screen != null && in == screen && AlpakaStyle.inside(mx, my, panelX, panelY, panelW, panelH);
    }

    /** For the dev screenshot tour: a point on the plot, a fraction of the way across it. */
    public static int[] devPlotPoint(float across) {
        return new int[] {panelX + PAD + Math.round((panelW - 2 * PAD - 30) * across), panelY + HEADER_H + PAD + 80};
    }

    // ---- Helpers --------------------------------------------------------------------------------

    // The cursor in GUI coordinates, one axis at a time: asked several times every frame, so no array.
    private static double cursorX() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.getScaledXPos(mc.getWindow());
    }

    private static double cursorY() {
        Minecraft mc = Minecraft.getInstance();
        return mc.mouseHandler.getScaledYPos(mc.getWindow());
    }

    /** Text in its own colors and the menu font, cut with an ellipsis to fit. */
    private static void styled(GuiGraphicsExtractor graphics, Font font, Component text, int x, int y, int maxW) {
        Component restyled = GuiFont.restyle(text);
        if (font.width(restyled) <= maxW) {
            graphics.text(font, restyled, x, y, 0xFFFFFFFF, false);
            return;
        }
        Component dots = GuiFont.text("…");
        FormattedText cut = font.substrByWidth(restyled, Math.max(0, maxW - font.width(dots)));
        graphics.text(font, Language.getInstance().getVisualOrder(cut), x, y, 0xFFFFFFFF, false);
        graphics.text(font, dots, x + font.width(cut), y, AlpakaStyle.TEXT_MUTED, false);
    }
}
