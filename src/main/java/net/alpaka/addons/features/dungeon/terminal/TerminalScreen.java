package net.alpaka.addons.features.dungeon.terminal;

import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.client.gui.AlpakaGuiElementSink;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.BlurRectRenderState;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.GuiItemFade;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.compliance.Outbound;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.alpaka.addons.features.market.MarketIcons;
import net.alpaka.addons.utils.DungeonState;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix3x2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

/**
 * The custom terminal window (design.md 5.2): the F7/M7 terminals in a compact window in one of
 * three styles, the solution drawn into it.
 *
 * <h2>Look</h2>
 *
 * Three styles ({@link TerminalGuiStyle}); the panel is in each only as wide as the grid or the
 * short header needs. Flat and Glass draw cells instead of items, Glass on a see-through panel
 * over the blurred world; Minecraft draws a chest-like window with sunken slots and the real
 * items, the solution behind them as the overlay on the vanilla chest does. In Flat and Glass each
 * play slot is a rounded cell: a cell the solution gives a color is filled with it (with its number, where it has one),
 * every other one gets the plain cell color, and with Hide Other Items those are left out. Empty
 * slots and Hypixel's filler draw nothing. Background, cell and text colors and the corners'
 * roundness are settings ({@link TerminalGuiPalette}). The window shows the items themselves only
 * where the cells alone would leave the player stuck, so the terminal stays playable: when the
 * solution marks nothing in a full terminal ({@link TerminalGuiPalette#marksNothing}), and when it
 * calls the terminal solved but the terminal stays open with no click pending for
 * {@link #STUCK_MS} (the solver missed an item). A refused click's note and the practice timer sit
 * in a strip under the panel.
 *
 * <h2>Only the look changes</h2>
 *
 * This is still Hypixel's chest: a vanilla chest screen whose drawing was replaced, on the menu
 * vanilla itself made from the server's packet; closing it is vanilla's own close (compliance.md C2). The play area is drawn as a fixed grid, each cell exactly one chest slot
 * at a place that follows from the slot index alone ({@link TerminalGuiLayout}). A press on a cell
 * is the click vanilla sends for that press on that slot - left or right, a quick move with Shift -
 * through {@link Outbound#menuClick}, at most one per press and in that press's own handler, or its
 * release when vanilla would wait for that ({@link TerminalGuiInput}). Before it goes out it passes
 * the terminal's guards ({@link TerminalClicks}); a refused click is not sent at all and only
 * shows a short red flash and a quiet local sound. Everything else - the middle button, drags,
 * scrolling, number and drop keys, clicks between cells or on filler - does nothing, so nothing
 * reaches the invisible vanilla slots underneath. Esc and the inventory key close it.
 *
 * What it never does: click by itself, remap a key or button to a click, queue or repeat a click,
 * lay cells out by the solution, or mark a moment to click. Every color is steady; Click the Button
 * on Time's button looks the same whether or not the pane is lined up.
 *
 * "Classic" in the header hands this terminal to the vanilla chest, the overlay's look, until the
 * game restarts.
 *
 * <h2>Practice</h2>
 *
 * With a {@link TerminalPractice} the same window plays a simulated terminal on a local chest: a
 * click goes to the practice instead of the server, closing does not close any container on the
 * server, and the header shows the time instead of Classic.
 */
public class TerminalScreen extends ContainerScreen implements net.alpaka.addons.client.gui.DrawsNoSlots {

    /** Terminals the player switched to the vanilla chest, for the rest of the session. */
    private static final EnumSet<TerminalKind> CLASSIC = EnumSet.noneOf(TerminalKind.class);

    private static final int BUTTON = 14;
    /** How long a refused cell flashes red. */
    private static final long FLASH_MS = 320L;
    /** How long the header explains a refused click. */
    private static final long HINT_MS = 1200L;
    /** The refusal sound at most this often, so a burst of refused clicks is one sound, not a rattle. */
    private static final long SOUND_GAP_MS = 150L;
    private static final long TIP_DELAY_MS = 300L;
    /**
     * How long a terminal may stay open, solved as far as the solver knows and no click pending,
     * before the items come back. Hypixel closes a solved terminal well within this, so only a
     * missed item waits that long.
     */
    private static final long STUCK_MS = 1000L;

    private final TerminalKind kind;
    private final String plainTitle;
    private final String argument;
    private final Inventory inventory;
    /** The terminal this window belongs to; null in a preview or practice, which never send anything. */
    private final TerminalSession session;
    /** Terminal practice, which takes the clicks instead of the server; null otherwise. */
    private final TerminalPractice practice;
    private final TerminalGuiInput input = new TerminalGuiInput();
    /**
     * The last stack seen in each slot. A click puts the item on the cursor until the server
     * answers; meanwhile the cell keeps showing it instead of going blank.
     */
    private final ItemStack[] shown = new ItemStack[TerminalSolution.MAX_SLOTS];

    // A preview solves its local chest itself, the way a session would.
    private final TerminalSession.State previewState;
    private List<TerminalItem> previewItems = List.of();
    private TerminalSolution previewSolution;
    private long previewSignature = Long.MIN_VALUE;

    /** This frame's style, read once per frame. */
    private TerminalGuiStyle style = TerminalGuiStyle.FLAT;

    /** The last frame's layout, which the mouse is tested against. */
    private TerminalGuiLayout layout;

    private int refusedSlot = -1;
    private long refusedAtMs = Long.MIN_VALUE / 2;
    private TerminalClicks.Verdict refusedVerdict = null;
    private long lastSoundMs = Long.MIN_VALUE / 2;

    /** Classic was pressed; it switches on the release, see {@link #mouseReleased}. */
    private boolean classicPressed = false;

    private Object tipKey = null;
    private long tipSince = 0L;

    /** Since when the solution has called the terminal solved with no click pending; -1 while not. */
    private long solvedIdleSinceMs = -1L;

    private TerminalScreen(ChestMenu menu, Inventory inventory, Component title, TerminalKind kind, String plainTitle,
                           TerminalSession session, TerminalPractice practice) {
        super(menu, inventory, title);
        this.kind = kind;
        this.plainTitle = plainTitle;
        this.argument = TerminalGuiText.argument(kind, plainTitle);
        this.inventory = inventory;
        this.session = session;
        this.practice = practice;
        this.previewState = practice != null ? practice.state() : new TerminalSession.State();
    }

    /**
     * From MenuScreensMixin, for every chest Hypixel opens, after the market screens had their
     * turn; only called while the Terminal Solvers master is on, and after
     * {@link TerminalSession#beforeMenuOpens}. Opens the custom window and returns true for a
     * terminal it handles: Custom Terminal GUI on, the terminal's own switch on, not switched to
     * Classic, in a Catacombs run. The menu is made from the packet exactly as vanilla makes it and
     * set as the player's open menu, as vanilla does; the session starts (or carries on, when
     * Hypixel replaced the same terminal's window) with {@link TerminalSession#open}. False leaves
     * the chest to vanilla, which then starts the session itself.
     */
    public static boolean tryOpen(MenuType<?> type, Minecraft mc, int containerId, Component title) {
        if (mc.player == null || !isChest(type)) return false;
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (!cfg.terminalSolversEnabled || !cfg.terminalCustomGui) return false;
        String plain = SkyblockUtils.cleanColor(title.getString());
        TerminalKind kind = TerminalKind.byTitle(plain);
        if (kind == null || CLASSIC.contains(kind) || !kind.enabled(cfg) || !DungeonState.inDungeon()) return false;
        if (!(type.create(containerId, mc.player.getInventory()) instanceof ChestMenu menu)) return false;

        Screen open = mc.gui.screen();
        mc.player.containerMenu = menu;
        TerminalSession session = TerminalSession.open(kind, menu, plain);
        TerminalScreen screen = new TerminalScreen(menu, mc.player.getInventory(), title, kind, plain, session, null);
        if (open instanceof TerminalScreen previous && previous.kind == kind && session.continued()) {
            screen.continueFrom(previous);
        }
        mc.gui.setScreen(screen);
        return true;
    }

    private static boolean isChest(MenuType<?> type) {
        return type == MenuType.GENERIC_9x1 || type == MenuType.GENERIC_9x2 || type == MenuType.GENERIC_9x3
                || type == MenuType.GENERIC_9x4 || type == MenuType.GENERIC_9x5 || type == MenuType.GENERIC_9x6;
    }

    /**
     * Takes over from the window Hypixel replaced with this one, so the same terminal does not look
     * like a new one: a refusal still showing stays.
     */
    private void continueFrom(TerminalScreen previous) {
        refusedSlot = previous.refusedSlot;
        refusedAtMs = previous.refusedAtMs;
        refusedVerdict = previous.refusedVerdict;
        lastSoundMs = previous.lastSoundMs;
    }

    /** The custom window on a locally filled chest, for the screenshot tour; sends nothing. Null without a world. */
    public static Screen preview(TerminalKind kind) {
        return TerminalScreenPreview.screen(kind);
    }

    /** The vanilla chest with the terminal overlay on a locally filled chest, for the screenshot tour; sends nothing. */
    public static Screen previewVanilla(TerminalKind kind) {
        return TerminalScreenPreview.vanilla(kind);
    }

    /** A preview on {@code menu}, which is not the player's open menu, so no click could go anywhere. */
    static TerminalScreen preview(ChestMenu menu, Inventory inventory, String title, TerminalKind kind) {
        return new TerminalScreen(menu, inventory, Component.literal(title), kind, title, null, null);
    }

    /** Terminal practice on {@code menu}, a local chest that is not the player's open menu. */
    static TerminalScreen practice(ChestMenu menu, Inventory inventory, String title, TerminalKind kind,
                                   TerminalPractice practice) {
        return new TerminalScreen(menu, inventory, Component.literal(title), kind, title, null, practice);
    }

    // ---- The terminal as it is now --------------------------------------------------------------

    private TerminalSolution solution() {
        if (session != null) return session.solution();
        // Practice shows the solution as a run would: only where that terminal's solver is on.
        if (practice != null && !kind.enabled()) return TerminalSolution.empty(kind);
        solvePreview();
        return previewSolution;
    }

    private List<TerminalItem> items() {
        if (session != null) return session.items();
        solvePreview();
        return previewItems;
    }

    private boolean pending(int slot, long nowMs) {
        return session != null ? session.pending(slot, nowMs) : previewState.isPending(slot);
    }

    /** The chest part's size as the client has it; slots from here on are the player's inventory. */
    private int chestSize() {
        return Math.min(menu.getRowCount() * 9, menu.slots.size());
    }

    /** A preview's solution, worked out again only when an item changed, as the session does it. */
    private void solvePreview() {
        long signature = 17L;
        int size = chestSize();
        for (int i = 0; i < size; i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            signature = signature * 31 + System.identityHashCode(stack);
            signature = signature * 31 + stack.getCount();
        }
        signature = signature * 31 + previewState.version();
        if (previewSolution != null && signature == previewSignature) return;
        List<TerminalItem> read = new ArrayList<>(size);
        for (int i = 0; i < size; i++) read.add(TerminalItem.of(i, menu.getSlot(i).getItem()));
        previewItems = Collections.unmodifiableList(read);
        previewSolution = TerminalSolver.solve(kind, plainTitle, previewItems, previewState);
        previewSignature = signature;
    }

    /**
     * The slot if a click there may be sent, else -1: inside the chest part, holding an item the
     * server sent that is not the filler (compliance.md C6). A slot whose item went onto the cursor
     * with the last click still counts, as vanilla would put it back with the next.
     */
    private int clickable(int slot, List<TerminalItem> items) {
        if (slot < 0 || slot >= chestSize() || slot >= items.size()) return -1;
        TerminalItem item = items.get(slot);
        return item.empty() || item.filler() ? -1 : slot;
    }

    /** What to draw in a slot: the item there, or while its click is pending the one it held. */
    private ItemStack stackToDraw(int slot, long nowMs) {
        if (slot < 0 || slot >= chestSize()) return ItemStack.EMPTY;
        ItemStack stack = menu.getSlot(slot).getItem();
        if (!stack.isEmpty()) {
            shown[slot] = stack;
            return stack;
        }
        if (pending(slot, nowMs) && shown[slot] != null) return shown[slot];
        shown[slot] = null;
        return ItemStack.EMPTY;
    }

    private boolean carrying() {
        return !menu.getCarried().isEmpty();
    }

    // ---- Geometry of the header -----------------------------------------------------------------

    /** How wide the header's content needs the panel: the short name, the argument, the buttons. */
    private int minPanelWidth() {
        int width = TerminalGuiLayout.PAD + 1 + txtWidth(TerminalGuiText.title(kind));
        if (argument != null) width += 4 + txtWidth(argument);
        int buttons = practice == null ? BUTTON + 2 + BUTTON : BUTTON;
        return width + 8 + buttons + BUTTON_INSET;
    }

    /** The buttons' distance from the panel's right edge. */
    private static final int BUTTON_INSET = 3;

    private static TerminalGuiLayout.Rect closeButton(TerminalGuiLayout l) {
        TerminalGuiLayout.Rect panel = l.panel();
        return new TerminalGuiLayout.Rect(panel.x() + panel.w() - BUTTON_INSET - BUTTON,
                panel.y() + (TerminalGuiLayout.HEADER_H - BUTTON) / 2, BUTTON, BUTTON);
    }

    private static TerminalGuiLayout.Rect classicButton(TerminalGuiLayout l) {
        TerminalGuiLayout.Rect close = closeButton(l);
        return new TerminalGuiLayout.Rect(close.x() - 2 - BUTTON, close.y(), BUTTON, BUTTON);
    }

    // ---- Drawing --------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        // Glass lets more of the world through, which is what its panel shows blurred.
        AlpakaStyle.backdrop(graphics, this.width, this.height, TerminalGuiStyle.current() == TerminalGuiStyle.GLASS ? 0.5f : 1.0f);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        long now = Util.getMillis();
        // One refresh of the session for the whole frame instead of one per slot read.
        TerminalSession held = session;
        if (held != null) held.holdForFrame(now);
        try {
            extractFrame(graphics, mouseX, mouseY, now);
        } finally {
            if (held != null) held.releaseFrame();
        }
    }

    private void extractFrame(GuiGraphicsExtractor graphics, int mouseX, int mouseY, long now) {
        if (practice != null) practice.update(now);
        TerminalSettings settings = TerminalSettings.current();
        style = TerminalGuiStyle.current();
        TerminalGuiPalette palette = style == TerminalGuiStyle.MINECRAFT
                ? TerminalGuiPalette.minecraft() : TerminalGuiPalette.current();
        TerminalSolution solution = solution();
        List<TerminalItem> items = items();
        TerminalGuiLayout l = TerminalGuiLayout.of(kind, settings.guiScale(), this.width, this.height, minPanelWidth(),
                showsTimer(), !style.drawsCells());
        layout = l;

        TerminalGuiLayout.Rect panel = l.panel();
        int panelRadius = palette.panelRadius(palette.cellRadius(l.cell()), TerminalGuiLayout.PAD);
        drawPanel(graphics, panel, panelRadius, palette, 1.0f);

        String tip = drawHeader(graphics, l, palette, mouseX, mouseY);
        drawGrid(graphics, l, palette, settings, solution, items, mouseX, mouseY, now);
        drawStatus(graphics, l, palette, panelRadius, now);

        if (tip == null) {
            tipKey = null;
        } else {
            if (!tip.equals(tipKey)) {
                tipKey = tip;
                tipSince = now;
            }
            if (now - tipSince >= TIP_DELAY_MS) {
                AlpakaStyle.tooltip(graphics, this.font, this.width, this.height, mouseX, mouseY, tip);
            }
        }
    }

    /** The header: the terminal's short name and what it asks for, Classic and close. Returns a tooltip or null. */
    private String drawHeader(GuiGraphicsExtractor graphics, TerminalGuiLayout l, TerminalGuiPalette palette,
                              int mouseX, int mouseY) {
        TerminalGuiLayout.Rect panel = l.panel();
        int textY = panel.y() + (TerminalGuiLayout.HEADER_H - 8) / 2;
        int x = panel.x() + TerminalGuiLayout.PAD + 1;
        String title = TerminalGuiText.title(kind);
        // With an argument that is what matters ("Starts With 'S'"), so the name steps back; a
        // chest's title is one grey, as vanilla's.
        int titleColor = argument != null && style.drawsCells() ? palette.mutedText() : palette.text();
        graphics.text(this.font, txt(title), x, textY, titleColor, false);
        if (argument != null) {
            graphics.text(this.font, txt(argument), x + txtWidth(title) + 4, textY, palette.text(), false);
        }

        TerminalGuiLayout.Rect close = closeButton(l);
        TerminalGuiLayout.Rect classic = classicButton(l);
        boolean hoverClose = close.contains(mouseX, mouseY);
        boolean hoverClassic = practice == null && classic.contains(mouseX, mouseY);
        if (practice == null) glyphButton(graphics, classic, MarketIcons.Glyph.CLASSIC, hoverClassic, palette, false);
        glyphButton(graphics, close, MarketIcons.Glyph.CLOSE, hoverClose, palette, true);

        if (hoverClose) return "Close";
        if (hoverClassic) return "Classic View: show Hypixel's own chest for this terminal instead, until you restart the game.";
        return null;
    }

    /**
     * The strip under the panel: a refused click's note for a moment after the fact, or in
     * practice the time so far and the best, then the final time.
     */
    private void drawStatus(GuiGraphicsExtractor graphics, TerminalGuiLayout l, TerminalGuiPalette palette,
                            int panelRadius, long now) {
        String text;
        int color;
        float fade = 1.0f;
        if (practice != null) {
            if (!showsTimer()) return;
            long best = practice.bestMs(kind);
            if (practice.solved()) {
                text = "Solved in " + seconds(practice.elapsedMs(now)) + (practice.newBest() ? "  New Best!" : "");
                // On the chest's grey the bright colors would not read; vanilla's darker green does.
                color = style == TerminalGuiStyle.MINECRAFT ? 0xFF00AA00 : palette.solution();
            } else {
                text = seconds(practice.elapsedMs(now)) + (best >= 0 ? "  Best " + seconds(best) : "");
                color = palette.text();
            }
            if (practice.pingMs() > 0) text = practice.pingMs() + " ms  " + text;
        } else {
            text = TerminalGuiText.refusal(refusedVerdict);
            long since = now - refusedAtMs;
            if (text == null || since < 0 || since >= HINT_MS) return;
            if (since >= HINT_MS - 300) fade = (HINT_MS - since) / 300.0f;
            color = style == TerminalGuiStyle.MINECRAFT ? 0xFFAA0000 : AlpakaStyle.DANGER;
        }
        int w = txtWidth(text);
        TerminalGuiLayout.Rect strip = l.status(w, this.height);
        int stripRadius = Math.min(panelRadius, strip.h() / 2);
        if (style == TerminalGuiStyle.FLAT) {
            // A plain strip, without the window's shadow and edge.
            ModernGuiUtils.drawRoundedRect(graphics, strip.x(), strip.y(), strip.w(), strip.h(), stripRadius,
                    TerminalGuiPalette.scaleAlpha(palette.background(), fade));
        } else {
            drawPanel(graphics, strip, stripRadius, palette, fade);
        }
        graphics.text(this.font, txt(text), strip.x() + (strip.w() - w) / 2, strip.y() + (strip.h() - 8) / 2,
                TerminalGuiPalette.scaleAlpha(color, fade), false);
    }

    /** Whether this is practice with its timer under the window (Practice Timer). */
    private boolean showsTimer() {
        return practice != null && AlpakaConfig.instance.terminalPracticeTimer;
    }

    /** Text in the menu font, or in Minecraft's own for the Minecraft style. */
    private Component txt(String text) {
        return style.drawsCells() ? GuiFont.text(text) : Component.literal(text);
    }

    private int txtWidth(String text) {
        return this.font.width(txt(text));
    }

    /**
     * A panel in this frame's style: the window, and the status strip under it. Flat: solid with a
     * soft shadow. Glass: the blurred world behind it under the background color at about half its
     * strength, and a light edge. Minecraft: vanilla's grey window with its light and dark bevel.
     */
    private void drawPanel(GuiGraphicsExtractor graphics, TerminalGuiLayout.Rect r, int radius,
                           TerminalGuiPalette palette, float fade) {
        if (fade <= 0.0f) return;
        switch (style) {
            case FLAT -> {
                ModernGuiUtils.drawPanelShadow(graphics, r.x(), r.y(), r.w(), r.h(), radius, fade);
                ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                        TerminalGuiPalette.scaleAlpha(palette.background(), fade));
                ModernGuiUtils.drawRoundedOutline(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                        TerminalGuiPalette.scaleAlpha(palette.neutral(0x14), fade));
            }
            case GLASS -> {
                // Enough of the tint that faded text still reads over a bright sky.
                int tint = TerminalGuiPalette.scaleAlpha(palette.background(), 0.6f);
                boolean blurred = false;
                if (graphics instanceof AlpakaGuiElementSink sink) {
                    float toScreen = (float) Minecraft.getInstance().getWindow().getGuiScale();
                    Matrix3x2f pose = new Matrix3x2f(graphics.pose());
                    BlurRectRenderState glass = new BlurRectRenderState(pose, r.x(), r.y(), r.x() + r.w(), r.y() + r.h(),
                            Math.round(radius * toScreen), tint, toScreen, fade, Math.round(10 * toScreen),
                            sink.alpaka$currentScissor());
                    if (ChatBlurFeature.request(glass.bounds())) {
                        sink.alpaka$submitElement(glass);
                        blurred = true;
                    }
                }
                if (!blurred) {
                    // No blur (Blur Strength at 0): the full background, or the text would sit on the bare world.
                    ModernGuiUtils.drawPanelShadow(graphics, r.x(), r.y(), r.w(), r.h(), radius, fade);
                    ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                            TerminalGuiPalette.scaleAlpha(palette.background(), fade));
                }
                ModernGuiUtils.drawRoundedOutline(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                        TerminalGuiPalette.scaleAlpha(palette.neutral(0x30), fade));
            }
            case MINECRAFT -> drawBevel(graphics, r, fade);
        }
    }

    /**
     * Vanilla's window: a black outline with its corners cut, a white bevel top and left, a dark
     * one bottom and right, and the grey in between.
     */
    private static void drawBevel(GuiGraphicsExtractor graphics, TerminalGuiLayout.Rect r, float fade) {
        int x0 = r.x(), y0 = r.y(), x1 = r.x() + r.w(), y1 = r.y() + r.h();
        int black = TerminalGuiPalette.scaleAlpha(0xFF000000, fade);
        int light = TerminalGuiPalette.scaleAlpha(0xFFFFFFFF, fade);
        int dark = TerminalGuiPalette.scaleAlpha(0xFF555555, fade);
        graphics.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, TerminalGuiPalette.scaleAlpha(TerminalGuiPalette.MC_PANEL, fade));
        graphics.fill(x0 + 2, y0, x1 - 2, y0 + 1, black);
        graphics.fill(x0 + 2, y1 - 1, x1 - 2, y1, black);
        graphics.fill(x0, y0 + 2, x0 + 1, y1 - 2, black);
        graphics.fill(x1 - 1, y0 + 2, x1, y1 - 2, black);
        graphics.fill(x0 + 1, y0 + 1, x0 + 2, y0 + 2, black);
        graphics.fill(x1 - 2, y0 + 1, x1 - 1, y0 + 2, black);
        graphics.fill(x0 + 1, y1 - 2, x0 + 2, y1 - 1, black);
        graphics.fill(x1 - 2, y1 - 2, x1 - 1, y1 - 1, black);
        graphics.fill(x0 + 2, y0 + 1, x1 - 3, y0 + 3, light);
        graphics.fill(x0 + 1, y0 + 2, x0 + 3, y1 - 3, light);
        graphics.fill(x0 + 3, y1 - 3, x1 - 2, y1 - 1, dark);
        graphics.fill(x1 - 3, y0 + 3, x1 - 1, y1 - 2, dark);
    }

    /** A sunken vanilla slot: dark edge top and left, white bottom and right, {@code inside} within. */
    private static void drawSlot(GuiGraphicsExtractor graphics, TerminalGuiLayout.Rect r, int inside) {
        // A chest slot scaled as a whole: its one-pixel edge grows with the slot, so the inside
        // stays exactly the item's 16, 32 or 48 pixels.
        int b = slotEdge(r);
        int x0 = r.x(), y0 = r.y(), x1 = r.x() + r.w(), y1 = r.y() + r.h();
        graphics.fill(x0, y0, x1 - b, y0 + b, 0xFF373737);
        graphics.fill(x0, y0 + b, x0 + b, y1 - b, 0xFF373737);
        graphics.fill(x0 + b, y1 - b, x1, y1, 0xFFFFFFFF);
        graphics.fill(x1 - b, y0 + b, x1, y1 - b, 0xFFFFFFFF);
        graphics.fill(x1 - b, y0, x1, y0 + b, TerminalGuiPalette.MC_SLOT);
        graphics.fill(x0, y1 - b, x0 + b, y1, TerminalGuiPalette.MC_SLOT);
        graphics.fill(x0 + b, y0 + b, x1 - b, y1 - b, inside);
    }

    /** A slot's edge: one pixel per 18 of the slot, as vanilla's 18-pixel slot has one. */
    private static int slotEdge(TerminalGuiLayout.Rect r) {
        return Math.max(1, r.w() / TerminalGuiLayout.SLOT_PITCH);
    }

    private static String seconds(long ms) {
        return String.format(java.util.Locale.ROOT, "%.2f s", ms / 1000.0);
    }

    private void glyphButton(GuiGraphicsExtractor graphics, TerminalGuiLayout.Rect r, MarketIcons.Glyph glyph,
                             boolean hover, TerminalGuiPalette palette, boolean danger) {
        if (hover) {
            int back = danger ? TerminalGuiPalette.withAlpha(AlpakaStyle.DANGER, 0x40) : palette.neutral(0x22);
            ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(),
                    style.drawsCells() ? AlpakaStyle.FIELD_RADIUS : 0, back);
        }
        float size = r.w() * 0.5f;
        int color = hover ? (danger ? AlpakaStyle.DANGER : palette.text()) : palette.mutedText();
        MarketIcons.draw(graphics, glyph, r.x() + (r.w() - size) / 2f, r.y() + (r.h() - size) / 2f, size, color);
    }

    /**
     * The cells. First every cell's fill (or, as the fallback, its item), then over them what goes
     * on top: the pending mark, the hover ring, a refusal's flash and the numbers.
     */
    private void drawGrid(GuiGraphicsExtractor graphics, TerminalGuiLayout l, TerminalGuiPalette palette,
                          TerminalSettings settings, TerminalSolution solution, List<TerminalItem> items,
                          int mouseX, int mouseY, long now) {
        if (style == TerminalGuiStyle.MINECRAFT) {
            drawMinecraftGrid(graphics, l, palette, settings, solution, items, mouseX, mouseY, now);
            return;
        }
        int radius = palette.cellRadius(l.cell());
        int hovered = clickable(l.slotAt(mouseX, mouseY), items);
        int[] slots = kind.playSlots();
        // First and every frame, so its timer never keeps a start from an earlier stretch.
        boolean stuck = stuckSolved(solution, slots, now);
        boolean showItems = stuck || palette.marksNothing(solution, items);
        if (kind.isMelody()) drawMelodyBands(graphics, l, palette, solution, radius);

        for (int slot : slots) {
            if (clickable(slot, items) < 0) continue;
            TerminalGuiLayout.Rect r = l.cell(slot);
            int fill = palette.fill(solution, slot);
            if (hidden(fill, settings, solution, showItems)) continue;
            ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius, fill != 0 ? fill : palette.cell());
            if (showItems) {
                ItemStack stack = stackToDraw(slot, now);
                if (!stack.isEmpty()) drawItem(graphics, stack, r, pending(slot, now) ? 0.5f : 1.0f, false);
            }
        }

        graphics.nextStratum();
        for (int slot : slots) {
            if (clickable(slot, items) < 0) continue;
            TerminalGuiLayout.Rect r = l.cell(slot);
            int fill = palette.fill(solution, slot);
            boolean hidden = hidden(fill, settings, solution, showItems);
            if (!hidden && pending(slot, now)) {
                // Neutral, and the same for a right or a wrong click: only "the server has not answered yet".
                ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                        TerminalGuiPalette.withAlpha(palette.background(), 0x90));
                ModernGuiUtils.drawRoundedOutline(graphics, r.x(), r.y(), r.w(), r.h(), radius, palette.neutral(0xB0));
            }
            if (slot == hovered && !hidden) {
                ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius, palette.neutral(0x20));
                ModernGuiUtils.drawRoundedOutline(graphics, r.x(), r.y(), r.w(), r.h(), radius, palette.neutral(0xA0));
            }
            if (slot == refusedSlot) {
                long since = now - refusedAtMs;
                if (since >= 0 && since < FLASH_MS) {
                    float t = 1.0f - since / (float) FLASH_MS;
                    ModernGuiUtils.drawRoundedRect(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                            TerminalGuiPalette.withAlpha(AlpakaStyle.DANGER, Math.round(0x90 * t)));
                    ModernGuiUtils.drawRoundedOutline(graphics, r.x(), r.y(), r.w(), r.h(), radius,
                            TerminalGuiPalette.scaleAlpha(AlpakaStyle.DANGER, t));
                }
            }
            if (hidden) continue;
            if (showItems) {
                ItemStack stack = stackToDraw(slot, now);
                String count = TerminalGuiText.itemCount(kind, stack.getCount());
                if (count != null) drawCount(graphics, count, r, palette.text());
                continue;
            }
            String label = solution.label(slot);
            if (label != null && !label.isEmpty()) {
                drawLabel(graphics, label, r, fill != 0 ? TerminalGuiPalette.labelOn(fill) : palette.text());
            } else if (kind == TerminalKind.NUMBERS && fill == 0 && solution.mark(slot) != TerminalSolution.Mark.DONE) {
                // A pane of Click in Order further down the line: its number, quieter, so the
                // whole order can be read ahead as in the chest.
                ItemStack stack = stackToDraw(slot, now);
                if (!stack.isEmpty()) drawLabel(graphics, Integer.toString(stack.getCount()), r, palette.mutedText());
            }
        }
    }

    /**
     * The Minecraft style's grid: a sunken slot per play slot with the real item in it (faded where
     * the solution does not ask for it), and on top the pending veil, vanilla's hover highlight, a
     * refusal's flash and the numbers. The colors are fixed ({@link TerminalGuiPalette#minecraft}):
     * a glass pane the solution colors is drawn as the vanilla pane of that color instead
     * ({@link #solutionPane}); any other item it colors gets the color inside its slot, behind it. Empty slots and filler are empty slots, as in the chest; Hide Other Items leaves
     * the items the solution does not color out.
     */
    private void drawMinecraftGrid(GuiGraphicsExtractor graphics, TerminalGuiLayout l, TerminalGuiPalette palette,
                                   TerminalSettings settings, TerminalSolution solution, List<TerminalItem> items,
                                   int mouseX, int mouseY, long now) {
        int hovered = clickable(l.slotAt(mouseX, mouseY), items);
        int[] slots = kind.playSlots();
        // Where the solution leaves the player stuck, Hide Other Items must not hide the items
        // either: the same fallback as the cell styles.
        boolean stuck = stuckSolved(solution, slots, now);
        boolean showAll = stuck || palette.marksNothing(solution, items);
        for (int slot : slots) {
            boolean real = clickable(slot, items) >= 0;
            int fill = real ? palette.fill(solution, slot) : 0;
            boolean inSlot = fill != 0 && solutionPane(stackToDraw(slot, now), fill) == null;
            drawSlot(graphics, l.cell(slot), inSlot ? fill : TerminalGuiPalette.MC_SLOT);
        }
        // Over the slots, under the items: the items draw above every fill of their stratum.
        if (kind.isMelody()) drawMelodyBands(graphics, l, palette, solution, 0);
        for (int slot : slots) {
            if (clickable(slot, items) < 0) continue;
            int fill = palette.fill(solution, slot);
            if (hidden(fill, settings, solution, showAll)) continue;
            ItemStack stack = stackToDraw(slot, now);
            if (stack.isEmpty()) continue;
            TerminalSolution.Mark mark = solution.mark(slot);
            // Faded where the solution does not want them, unless they are all the player has to go by.
            float alpha = fill != 0 || showAll ? 1.0f
                    : mark == TerminalSolution.Mark.DONE ? 0.5f
                    : solution.loaded() ? 0.45f : 1.0f;
            if (pending(slot, now)) alpha = Math.min(alpha, 0.5f);
            ItemStack pane = fill != 0 ? solutionPane(stack, fill) : null;
            if (pane != null) stack = pane;
            // Click in Order's numbers are drawn as labels below, 1 included, which the count is not.
            drawItem(graphics, stack, l.cell(slot), alpha, kind != TerminalKind.NUMBERS);
        }

        graphics.nextStratum();
        for (int slot : slots) {
            if (clickable(slot, items) < 0) continue;
            TerminalGuiLayout.Rect r = l.cell(slot);
            int b = slotEdge(r);
            int x0 = r.x() + b, y0 = r.y() + b, x1 = r.x() + r.w() - b, y1 = r.y() + r.h() - b;
            int fill = palette.fill(solution, slot);
            boolean hidden = hidden(fill, settings, solution, showAll);
            if (!hidden && pending(slot, now)) graphics.fill(x0, y0, x1, y1, 0xA0707070);
            if (slot == hovered) graphics.fill(x0, y0, x1, y1, 0x80FFFFFF);
            if (slot == refusedSlot) {
                long since = now - refusedAtMs;
                if (since >= 0 && since < FLASH_MS) {
                    float t = 1.0f - since / (float) FLASH_MS;
                    graphics.fill(x0, y0, x1, y1, TerminalGuiPalette.withAlpha(AlpakaStyle.DANGER, Math.round(0x90 * t)));
                }
            }
            if (hidden) continue;
            String label = solution.label(slot);
            if (label != null && !label.isEmpty()) {
                drawLabel(graphics, label, r, 0xFFFFFFFF);
            } else if (kind == TerminalKind.NUMBERS && solution.mark(slot) != TerminalSolution.Mark.DONE) {
                ItemStack stack = stackToDraw(slot, now);
                if (!stack.isEmpty()) drawLabel(graphics, Integer.toString(stack.getCount()), r, 0xFFE0E0E0);
            }
        }
    }

    /**
     * The vanilla stained glass panes the Minecraft style draws solution panes as, by dye name;
     * made on first use, as an ItemStack cannot be made before the game's components are bound.
     */
    private static java.util.Map<String, ItemStack> panes;

    private static java.util.Map<String, ItemStack> panes() {
        if (panes == null) {
            panes = java.util.Map.of(
                    "lime", new ItemStack(Items.STAINED_GLASS_PANE.lime()),
                    "light_blue", new ItemStack(Items.STAINED_GLASS_PANE.lightBlue()),
                    "purple", new ItemStack(Items.STAINED_GLASS_PANE.purple()),
                    "orange", new ItemStack(Items.STAINED_GLASS_PANE.orange()),
                    "magenta", new ItemStack(Items.STAINED_GLASS_PANE.magenta()));
        }
        return panes;
    }

    /**
     * The vanilla pane a glass pane the solution colors {@code fill} is drawn as, or null for an
     * item that is no glass pane, which keeps the color in its slot instead. Only the drawing
     * changes; the slot still holds, and a click still goes to, the server's item.
     */
    private static ItemStack solutionPane(ItemStack stack, int fill) {
        if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("glass_pane")) return null;
        String color = TerminalGuiPalette.paneColor(fill);
        return color != null ? panes().get(color) : null;
    }

    /** Hide Other Items leaves out every cell the solution gives no color, once it knows the terminal. */
    private static boolean hidden(int fill, TerminalSettings settings, TerminalSolution solution, boolean showItems) {
        return fill == 0 && !showItems && settings.hideOtherItems() && solution.loaded();
    }

    /**
     * Whether the solution has called the terminal solved, with no click pending, for
     * {@link #STUCK_MS} while it is still open: then the solver missed something, and the items
     * show what is left.
     */
    private boolean stuckSolved(TerminalSolution solution, int[] slots, long now) {
        // Practice stays open on purpose once solved, to show the time.
        boolean idle = practice == null && solution.solved();
        for (int i = 0; idle && i < slots.length; i++) idle = !pending(slots[i], now);
        if (!idle) {
            solvedIdleSinceMs = -1L;
            return false;
        }
        if (solvedIdleSinceMs < 0) solvedIdleSinceMs = now;
        return now - solvedIdleSinceMs >= STUCK_MS;
    }

    /**
     * Click the Button on Time: a band down the target column, from its top pane to its bottom one,
     * and a faint band along the active row up to its button, so where to look reads at a glance.
     * Both stay where they are until the terminal itself moves on.
     */
    private void drawMelodyBands(GuiGraphicsExtractor graphics, TerminalGuiLayout l, TerminalGuiPalette palette,
                                 TerminalSolution solution, int radius) {
        int inflate = Math.max(1, l.gap() / 2);
        int row = solution.activeRow();
        if (row >= 1 && row <= 3) {
            TerminalGuiLayout.Rect band = l.span(row * 9 + 1, row * 9 + 7).inflate(inflate);
            ModernGuiUtils.drawRoundedRect(graphics, band.x(), band.y(), band.w(), band.h(), radius + inflate, palette.neutral(0x12));
        }
        int target = solution.columnTarget();
        if (target >= 1 && target <= 5) {
            TerminalGuiLayout.Rect band = l.span(target, 4 * 9 + target).inflate(inflate);
            ModernGuiUtils.drawRoundedRect(graphics, band.x(), band.y(), band.w(), band.h(), radius + inflate,
                    TerminalGuiPalette.scaleAlpha(palette.melody(), 0.3f));
        }
    }

    /** The item centred in its cell; with {@code decorations} its count and bar as the chest draws them. */
    private void drawItem(GuiGraphicsExtractor graphics, ItemStack stack, TerminalGuiLayout.Rect r, float alpha,
                          boolean decorations) {
        // 16 px or a whole multiple, placed on whole pixels: any other size or offset draws some of
        // the item's texels one pixel wide and others two.
        int scale = itemScale(r);
        int size = 16 * scale;
        graphics.pose().pushMatrix();
        graphics.pose().translate(r.x() + (r.w() - size) / 2, r.y() + (r.h() - size) / 2);
        if (scale != 1) graphics.pose().scale(scale, scale);
        if (alpha < 1.0f) GuiItemFade.begin(alpha);
        graphics.item(stack, 0, 0);
        if (decorations) graphics.itemDecorations(this.font, stack, 0, 0);
        GuiItemFade.end();
        graphics.pose().popMatrix();
    }

    private void drawLabel(GuiGraphicsExtractor graphics, String label, TerminalGuiLayout.Rect r, int color) {
        Component text = txt(label);
        float scale = Math.max(1.0f, Math.min(2.5f, r.h() / 18.0f));
        if (!style.drawsCells()) {
            // Minecraft's bitmap font on whole screen pixels, or some of its pixels come out wider.
            int guiScale = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
            scale = Math.max(1, Math.round(scale * guiScale)) / (float) guiScale;
        }
        graphics.pose().pushMatrix();
        // The bitmap font also needs its origin on a whole pixel; the smooth font is centred exactly.
        if (style.drawsCells()) graphics.pose().translate(r.x() + r.w() / 2.0f, r.y() + r.h() / 2.0f);
        else graphics.pose().translate(r.x() + r.w() / 2, r.y() + r.h() / 2);
        graphics.pose().scale(scale, scale);
        // A shadow only under light text; under dark text on a light cell it would smudge it.
        graphics.text(this.font, text, -this.font.width(text) / 2, -4, color, TerminalGuiPalette.light(color));
        graphics.pose().popMatrix();
    }

    /**
     * An item's count in the fallback, in the cell's bottom right corner as the chest draws it, and
     * as large as the item is drawn, so Click in Order's numbers stay readable in big cells.
     */
    private void drawCount(GuiGraphicsExtractor graphics, String count, TerminalGuiLayout.Rect r, int color) {
        Component text = txt(count);
        int scale = itemScale(r);
        graphics.pose().pushMatrix();
        graphics.pose().translate(r.x() + r.w() - 1, r.y() + r.h() - 1);
        if (scale != 1) graphics.pose().scale(scale, scale);
        graphics.text(this.font, text, -1 - this.font.width(text), -8, color, true);
        graphics.pose().popMatrix();
    }

    /**
     * In whole multiples of 16 px (see {@link #drawItem}): about 78% of a cell, and all of a
     * Minecraft slot's inside, as a chest fills its slots.
     */
    private int itemScale(TerminalGuiLayout.Rect r) {
        if (!style.drawsCells()) return Math.max(1, (r.w() - 2 * slotEdge(r)) / 16);
        return Math.max(1, Math.round(r.w() * 0.78f / 16.0f));
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        TerminalGuiLayout l = layout;
        if (l == null) return true;
        // From here on a container click button: left 0, right 1.
        int button = MouseButtons.containerButton(event.button());
        classicPressed = false;
        if (button == 0 || button == 1) {
            if (closeButton(l).contains(event.x(), event.y())) {
                AlpakaStyle.click();
                onClose();
                return true;
            }
            if (practice == null && classicButton(l).contains(event.x(), event.y())) {
                AlpakaStyle.click();
                input.reset();
                classicPressed = true;
                return true;
            }
        }
        int slot = clickable(l.slotAt(event.x(), event.y()), items());
        send(input.press(slot, button, event.hasShiftDown(), carrying()));
        // Handled whatever it was: nothing here may fall through to the vanilla slots underneath.
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        TerminalGuiLayout l = layout;
        if (classicPressed) {
            // On the release, not the press: the vanilla screen must not get this release, which
            // with an item on the cursor it would send as a click on whatever slot lies under it.
            classicPressed = false;
            if (l != null && classicButton(l).contains(event.x(), event.y())) switchToClassic();
            return true;
        }
        if (l != null) {
            int slot = clickable(l.slotAt(event.x(), event.y()), items());
            send(input.release(slot, MouseButtons.containerButton(event.button()), event.hasShiftDown(), carrying()));
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Keys only close the window. Vanilla's number keys, drop key and pick key would act on the
        // slot under the mouse, which here is not the one drawn there. Any other key is left to the
        // game, so a screenshot or fullscreen still works.
        if (event.isEscape() || (this.minecraft != null && this.minecraft.options.keyInventory.matches(event))) {
            onClose();
            return true;
        }
        return false;
    }

    /**
     * Sends one click the player just made, if the guards let it through: exactly the click vanilla
     * sends for it, and the session hears of it only once it really went out.
     */
    private void send(TerminalGuiInput.Click click) {
        if (click == null) return;
        long now = Util.getMillis();
        if (practice != null) {
            // Practice: the click goes to the simulated terminal and nowhere else.
            practice.click(click.slot(), click.button(), now);
            return;
        }
        if (session == null) return;
        TerminalClicks.Verdict verdict = TerminalClicks.check(session, click.slot(), click.button(), now);
        if (verdict != TerminalClicks.Verdict.ALLOW) {
            refused(click.slot(), verdict, now);
            return;
        }
        ContainerInput kindOfClick = click.quickMove() ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP;
        if (Outbound.menuClick(menu, click.slot(), click.button(), kindOfClick, Outbound.Cause.MENU_CLICK)) {
            session.onClickSent(click.slot(), click.button(), now);
        }
    }

    /** Local feedback for a refused click, and only that: a flash of its cell, a note, a quiet thud. */
    private void refused(int slot, TerminalClicks.Verdict verdict, long now) {
        refusedSlot = slot;
        refusedAtMs = now;
        refusedVerdict = verdict;
        if (now - lastSoundMs >= SOUND_GAP_MS && this.minecraft != null) {
            lastSoundMs = now;
            this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.7f, 0.3f));
        }
    }

    /**
     * Hands this terminal to the vanilla chest screen, on the same menu: nothing is closed or sent,
     * only the screen showing it changes, and the solver's overlay and guards take over there.
     * Terminals of this kind open in the vanilla chest from then on, until the game restarts.
     */
    private void switchToClassic() {
        CLASSIC.add(kind);
        input.reset();
        if (this.minecraft != null) this.minecraft.gui.setScreen(new ContainerScreen(menu, inventory, getTitle()));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (practice != null) practice.nextIfDue(Util.getMillis(), showsTimer());
    }

    /** Practice closes only the window: vanilla's close would tell the server a container closed. */
    @Override
    public void onClose() {
        if (practice != null) {
            if (this.minecraft != null) this.minecraft.gui.setScreen(null);
            return;
        }
        super.onClose();
    }

    /** The menu's own slots are not shown here, so none is under the mouse or has the keyboard's focus. */
    @Override
    protected SlotWidget getHoveredSlot() {
        return null;
    }

    @Override
    protected SlotWidget getFocusedSlotWidget() {
        return null;
    }

    /**
     * Never a vanilla slot click: every click this window sends goes through {@link #send}. Nothing
     * here calls vanilla's mouse handling, so this only matters should something still reach it -
     * in practice it would otherwise click the player's own inventory on the server.
     */
    @Override
    protected void slotClicked(SlotWidget slot, int slotId, int button, ContainerInput input) {
    }

    @Override
    public void removed() {
        input.reset();
        if (practice != null) practice.saveBests();
        super.removed();
    }
}
