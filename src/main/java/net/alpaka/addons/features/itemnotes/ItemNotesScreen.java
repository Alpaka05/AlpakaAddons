package net.alpaka.addons.features.itemnotes;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaConfirmScreen;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind;
import net.alpaka.addons.client.gui.EditableText;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.client.gui.NoticeHost;
import net.alpaka.addons.client.gui.TakesTypedText;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static net.alpaka.addons.client.gui.AlpakaStyle.inside;

/**
 * Every note in one list, opened from the config: newest first, each with its item's icon and name,
 * the note's first words and when it was last changed. Typing searches the notes, the items' names
 * and ids and the tags' colors; a click opens the note in {@link ItemNoteEditorScreen}, the bin
 * deletes it after asking.
 *
 * An item's icon shows once the item was seen in a menu: it is kept with the note, and read back in
 * a world, where the game knows what it refers to. Until then a little sheet of paper stands in.
 * Hovering the icon shows the item's whole tooltip as it was last seen.
 */
public final class ItemNotesScreen extends Screen implements TakesTypedText, NoticeHost {
    private static final int WIN_W = 460;
    private static final int WIN_H = 300;
    private static final int MIN_W = 300;
    private static final int MIN_H = 190;
    /** Space kept free around the window, as the config screen keeps. */
    private static final int MARGIN = 8;
    private static final int DONE_W = 56;
    private static final int SEARCH_H = 18;
    private static final int ITEM_H = 30;
    private static final int ITEM_GAP = 3;
    private static final int SMALL_BTN = 16;

    private final Screen parent;
    /** Typing always goes to the search: there is nothing else here to type into. */
    private final EditableText search = new EditableText(40);
    private long caretFrom;
    private long openTimeMs;

    private double scrollY;
    private double targetScrollY;
    private double maxScrollY;
    private long lastFrameMs = System.currentTimeMillis();
    /** What the control under the mouse does, for the line at the bottom; null when nothing says more. */
    private String hoverHint;

    // The notes shown, for which search and which state of the notes.
    private List<ItemNote> shown = List.of();
    private String shownFor;
    private int shownVersion = -1;

    private record Frame(int winX, int winY, int winW, int winH, int listX, int listY, int listW, int listH, int hintY) {}

    public ItemNotesScreen(Screen parent) {
        super(GuiFont.text("Item Notes"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis();
            caretFrom = openTimeMs;
        }
    }

    private Frame frame() {
        int winW = Math.max(MIN_W, Math.min(WIN_W, this.width - MARGIN * 2));
        int winH = Math.max(MIN_H, Math.min(WIN_H, this.height - MARGIN * 2));
        int winX = (this.width - winW) / 2;
        int winY = Math.max(MARGIN / 2, (this.height - winH) / 2);
        int listX = winX + AlpakaStyle.PAD + 4;
        int listY = winY + AlpakaStyle.HEADER_H + 6;
        int listW = winW - 2 * (AlpakaStyle.PAD + 4);
        int hintY = winY + winH - AlpakaStyle.PAD - 8;
        int listH = hintY - 8 - listY;
        return new Frame(winX, winY, winW, winH, listX, listY, listW, listH, hintY);
    }

    // ---- What is listed -------------------------------------------------------------------------

    private List<ItemNote> shown() {
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        if (!query.equals(shownFor) || shownVersion != ItemNotes.version()) {
            String[] words = query.isEmpty() ? new String[0] : query.split("\\s+");
            List<ItemNote> list = new ArrayList<>();
            for (ItemNote note : ItemNotes.all()) {
                if (note.matches(words)) list.add(note);
            }
            list.sort(Comparator.comparingLong(ItemNote::updated).reversed());
            shown = list;
            shownFor = query;
            shownVersion = ItemNotes.version();
        }
        return shown;
    }

    // ---- Drawing --------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.currentTimeMillis();
        float delta = Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;

        AlpakaStyle.backdrop(graphics, this.width, this.height);
        boolean pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height);
        Frame f = frame();
        AlpakaStyle.panel(graphics, f.winX(), f.winY(), f.winW(), f.winH());
        hoverHint = null;
        drawHeader(graphics, f, mouseX, mouseY);

        List<ItemNote> notes = shown();
        int content = notes.size() * (ITEM_H + ITEM_GAP) - ITEM_GAP;
        maxScrollY = Math.max(0, content - f.listH());
        targetScrollY = Math.max(0, Math.min(maxScrollY, targetScrollY));
        scrollY += (targetScrollY - scrollY) * Math.min(1.0, delta * 14.0);

        if (notes.isEmpty()) drawEmpty(graphics, f);
        boolean inList = inside(mouseX, mouseY, f.listX(), f.listY(), f.listW(), f.listH());
        ItemStack hoveredIcon = ItemStack.EMPTY;
        graphics.enableScissor(f.listX(), f.listY(), f.listX() + f.listW(), f.listY() + f.listH());
        for (int i = 0; i < notes.size(); i++) {
            int y = rowY(f, i);
            if (y + ITEM_H < f.listY() || y > f.listY() + f.listH()) continue;
            ItemStack icon = drawRow(graphics, notes.get(i), f.listX(), y, f.listW(), mouseX, mouseY, inList, now);
            if (!icon.isEmpty()) hoveredIcon = icon;
        }
        AlpakaStyle.scrollFades(graphics, f.listX(), f.listY(), f.listW(), f.listH(), scrollY > 0.5, scrollY < maxScrollY - 0.5);
        graphics.disableScissor();

        ModernGuiUtils.drawRect(graphics, f.winX() + AlpakaStyle.PAD, f.hintY() - 6, f.winW() - AlpakaStyle.PAD * 2, 1, AlpakaStyle.LINE);
        String hint = hoverHint != null ? hoverHint : ItemNotesFeature.howToAdd();
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, hint, f.listW())), f.listX(), f.hintY(),
                AlpakaStyle.TEXT_MUTED, false);
        AlpakaStyle.endOpen(graphics, pushed);

        // The item as it was last seen, its note included, over everything else.
        if (!hoveredIcon.isEmpty()) graphics.setTooltipForNextFrame(this.font, hoveredIcon, mouseX, mouseY);
        if (this.minecraft != null && this.minecraft.gui.screen() == this) AlpakaNotifications.renderOverScreen(graphics);
    }

    /** The title and how many notes there are on the left; the search and Done on the right. */
    private void drawHeader(GuiGraphicsExtractor graphics, Frame f, int mouseX, int mouseY) {
        AlpakaStyle.header(graphics, this.font, "Item Notes", f.winX(), f.winY(), f.winW());
        int doneX = doneX(f);
        int doneY = AlpakaStyle.headerButtonY(f.winY());
        AlpakaStyle.button(graphics, this.font, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H, "Done",
                inside(mouseX, mouseY, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY);

        int titleEnd = f.winX() + AlpakaStyle.PAD + 2 + GuiFont.width(this.font, "Item Notes");
        int sx = searchX(f);
        int count = ItemNotes.count();
        String counted = count == 1 ? "1 note" : count + " notes";
        int countX = titleEnd + 8;
        if (count > 0 && countX + GuiFont.width(this.font, counted) + 8 <= sx) {
            graphics.text(this.font, GuiFont.text(counted), countX, f.winY() + (AlpakaStyle.HEADER_H - 8) / 2, AlpakaStyle.TEXT_MUTED, false);
        }
        drawSearch(graphics, f, mouseX, mouseY);
    }

    /** The search: a pill as over the config's feature list, with a clear button once it has text. */
    private void drawSearch(GuiGraphicsExtractor graphics, Frame f, int mouseX, int mouseY) {
        int sx = searchX(f);
        int sw = searchW(f);
        int sy = AlpakaStyle.headerButtonY(f.winY());
        ModernGuiUtils.drawRoundedRect(graphics, sx, sy, sw, SEARCH_H, SEARCH_H / 2, AlpakaStyle.FIELD);
        ModernGuiUtils.drawRoundedOutline(graphics, sx, sy, sw, SEARCH_H, SEARCH_H / 2, AlpakaStyle.accentDim());
        int tx = sx + 9;
        int ty = sy + (SEARCH_H - 8) / 2;
        int iconX = sx + sw - 16;
        int room = iconX - 4 - tx;
        String text = search.getText();
        if (text.isEmpty()) {
            graphics.text(this.font, GuiFont.text("Search…"), tx, ty, AlpakaStyle.TEXT_MUTED, false);
            if ((System.currentTimeMillis() - caretFrom) / 500 % 2 == 0) {
                ModernGuiUtils.drawRect(graphics, tx, ty - 1, 1, 10, AlpakaStyle.TEXT);
            }
        } else {
            int caretPx = GuiFont.width(this.font, text.substring(0, search.getCaret()));
            int ox = tx - Math.max(0, caretPx - room + 1);
            graphics.enableScissor(tx, sy, tx + room + 1, sy + SEARCH_H);
            if (search.hasSelection()) {
                int from = ox + GuiFont.width(this.font, text.substring(0, search.getSelectionStart()));
                int to = ox + GuiFont.width(this.font, text.substring(0, search.getSelectionEnd()));
                ModernGuiUtils.drawRect(graphics, from, ty - 1, to - from, 10, AlpakaStyle.accentDim());
            }
            graphics.text(this.font, GuiFont.text(text), ox, ty, AlpakaStyle.TEXT, false);
            if ((System.currentTimeMillis() - caretFrom) / 500 % 2 == 0) {
                ModernGuiUtils.drawRect(graphics, ox + caretPx, ty - 1, 1, 10, AlpakaStyle.TEXT);
            }
            graphics.disableScissor();
        }
        if (!text.isEmpty()) {
            boolean hoverClear = inside(mouseX, mouseY, iconX - 3, sy + 2, 14, 14);
            int gw = GuiFont.width(this.font, "✕");
            graphics.text(this.font, GuiFont.text("✕"), iconX - 3 + (14 - gw) / 2, sy + 5,
                    hoverClear ? AlpakaStyle.accent() : AlpakaStyle.TEXT_MUTED, false);
            if (hoverClear) hoverHint = "Clear the search.";
        } else {
            searchIcon(graphics, iconX + 2, sy + 4, AlpakaStyle.accent());
        }
    }

    /** A magnifying glass, as on the config's search. */
    private static void searchIcon(GuiGraphicsExtractor graphics, int x, int y, int color) {
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, 7, 7, 3, color);
        ModernGuiUtils.drawRect(graphics, x + 6, y + 6, 1, 1, color);
        ModernGuiUtils.drawRect(graphics, x + 7, y + 7, 1, 1, color);
        ModernGuiUtils.drawRect(graphics, x + 8, y + 8, 1, 1, color);
    }

    private void drawEmpty(GuiGraphicsExtractor graphics, Frame f) {
        int cx = f.listX() + f.listW() / 2;
        int cy = f.listY() + f.listH() / 2;
        if (ItemNotes.count() == 0) {
            drawPaper(graphics, cx - 8, cy - 30, NoteTag.NONE);
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("No notes yet."), cx, cy - 6, AlpakaStyle.TEXT_SOFT);
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, ItemNotesFeature.howToAdd(), f.listW())),
                    cx, cy + 6, AlpakaStyle.TEXT_MUTED);
        } else {
            String query = AlpakaStyle.ellipsize(this.font, search.getText().trim(), f.listW() / 2);
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("No notes match “" + query + "”."), cx, cy - 4,
                    AlpakaStyle.TEXT_MUTED);
        }
    }

    /**
     * One note: its item's icon and name, the note's first words below, when it was changed and its
     * tag on the right, and the bin while the row is hovered. Returns the icon when the mouse is on
     * it, for its tooltip.
     */
    private ItemStack drawRow(GuiGraphicsExtractor graphics, ItemNote note, int x, int y, int w,
                              int mouseX, int mouseY, boolean inList, long now) {
        boolean hovered = inList && inside(mouseX, mouseY, x, y, w, ITEM_H);
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, ITEM_H, AlpakaStyle.CARD_RADIUS, hovered ? AlpakaStyle.ROW_HOVER : AlpakaStyle.ROW);

        int iconX = x + 7;
        int iconY = y + (ITEM_H - 16) / 2;
        ItemStack icon = ItemNotes.icon(note);
        if (!icon.isEmpty()) graphics.item(icon, iconX, iconY);
        else drawPaper(graphics, iconX, iconY, note.tag());
        boolean onIcon = hovered && inside(mouseX, mouseY, iconX, iconY, 16, 16);

        int trashX = rowTrashX(x, w);
        String when = ItemNote.ago(note.updated(), now, ZoneId.systemDefault());
        int whenW = GuiFont.width(this.font, when);
        int whenX = trashX - 6 - whenW;
        int textX = iconX + 16 + 8;
        int nameY = y + 6;
        int tagRoom = note.tag() == NoteTag.NONE ? 0 : 10;
        ItemNoteEditorScreen.drawName(this.font, graphics, ItemNoteEditorScreen.displayName(note), textX, nameY,
                whenX - 8 - tagRoom - textX);
        if (note.tag() != NoteTag.NONE) {
            ModernGuiUtils.drawRoundedRect(graphics, whenX - 12, nameY + 1, 6, 6, 3, note.tag().color());
        }
        graphics.text(this.font, GuiFont.text(when), whenX, nameY, AlpakaStyle.TEXT_MUTED, false);
        String preview = note.text().replace("\n", "  ·  ");
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, preview, trashX - 6 - textX)), textX, y + 17,
                AlpakaStyle.TEXT_SOFT, false);

        if (hovered) {
            int btnY = y + (ITEM_H - SMALL_BTN) / 2;
            boolean onTrash = inside(mouseX, mouseY, trashX, btnY, SMALL_BTN, SMALL_BTN);
            AlpakaStyle.trashButton(graphics, trashX, btnY, SMALL_BTN, onTrash);
            hoverHint = onTrash ? "Delete this note." : onIcon && !icon.isEmpty() ? null : "Click to edit this note.";
            if (onIcon && icon.isEmpty()) {
                hoverHint = "The item's picture shows once it was seen in a menu.";
            }
        }
        return onIcon ? icon : ItemStack.EMPTY;
    }

    /**
     * A sheet of paper with its corner folded and a few lines on it, standing in for an item not
     * seen yet; a band across its top in the tag's color. 16 by 16, on whole pixels.
     */
    static void drawPaper(GuiGraphicsExtractor g, int x, int y, NoteTag tag) {
        int paper = 0xFFE9E3D3;
        int fold = 0xFFB9B2A2;
        int ink = 0xFF948C7C;
        g.fill(x + 4, y + 3, x + 14, y + 16, 0x55000000);
        g.fill(x + 3, y + 2, x + 10, y + 15, paper);
        g.fill(x + 10, y + 5, x + 13, y + 15, paper);
        g.fill(x + 10, y + 2, x + 11, y + 5, fold);
        g.fill(x + 11, y + 3, x + 12, y + 5, fold);
        g.fill(x + 12, y + 4, x + 13, y + 5, fold);
        g.fill(x + 5, y + 7, x + 11, y + 8, ink);
        g.fill(x + 5, y + 9, x + 11, y + 10, ink);
        g.fill(x + 5, y + 11, x + 9, y + 12, ink);
        if (tag != NoteTag.NONE) g.fill(x + 3, y + 2, x + 10, y + 4, tag.color());
    }

    // Positions shared by drawing and clicking.
    private int rowY(Frame f, int index) {
        return f.listY() + index * (ITEM_H + ITEM_GAP) - (int) Math.round(scrollY);
    }

    private static int rowTrashX(int x, int w) {
        return x + w - SMALL_BTN - 6;
    }

    private static int doneX(Frame f) {
        return f.winX() + f.winW() - AlpakaStyle.PAD - DONE_W;
    }

    private int searchW(Frame f) {
        int titleW = GuiFont.width(this.font, "Item Notes");
        return Math.max(90, Math.min(160, f.winW() - titleW - DONE_W - 3 * AlpakaStyle.PAD - 70));
    }

    private int searchX(Frame f) {
        return doneX(f) - 8 - searchW(f);
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();
        Frame f = frame();
        int headerY = AlpakaStyle.headerButtonY(f.winY());
        if (inside(mx, my, doneX(f), headerY, DONE_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click();
            onClose();
            return true;
        }
        int sx = searchX(f);
        int sw = searchW(f);
        if (!search.getText().isEmpty() && inside(mx, my, sx + sw - 19, headerY + 2, 14, 14)) {
            search.setText("");
            targetScrollY = 0;
            return true;
        }
        if (inside(mx, my, sx, headerY, sw, SEARCH_H)) {
            caretFrom = System.currentTimeMillis();
            int tx = sx + 9;
            int room = sx + sw - 16 - 4 - tx;
            int caretPx = GuiFont.width(this.font, search.getText().substring(0, search.getCaret()));
            int scrolled = Math.max(0, caretPx - room + 1);
            search.setCaretFromX((int) mx - tx + scrolled, s -> GuiFont.width(this.font, s), event.hasShiftDown());
            return true;
        }
        if (inside(mx, my, f.listX(), f.listY(), f.listW(), f.listH())) {
            List<ItemNote> notes = shown();
            for (int i = 0; i < notes.size(); i++) {
                int y = rowY(f, i);
                if (!inside(mx, my, f.listX(), y, f.listW(), ITEM_H)) continue;
                ItemNote note = notes.get(i);
                int trashX = rowTrashX(f.listX(), f.listW());
                if (inside(mx, my, trashX, y + (ITEM_H - SMALL_BTN) / 2, SMALL_BTN, SMALL_BTN)) askDelete(note);
                else open(note);
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void open(ItemNote note) {
        AlpakaStyle.click();
        this.minecraft.gui.setScreen(ItemNoteEditorScreen.forNote(this, note));
    }

    private void askDelete(ItemNote note) {
        AlpakaStyle.click();
        String name = SkyblockUtils.cleanColor(note.item().name()).trim();
        this.minecraft.gui.setScreen(new AlpakaConfirmScreen(this, "Delete Note",
                "Delete the note on " + (name.isEmpty() ? "this item" : name) + "? This can't be undone.", "Delete", true,
                () -> ItemNotes.remove(note.uuid())));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollAmount) {
        if (scrollAmount != 0) {
            targetScrollY = Math.max(0, Math.min(maxScrollY, targetScrollY - scrollAmount * 24.0));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollAmount);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (search.insert(event.codepoint())) {
            targetScrollY = 0;
            caretFrom = System.currentTimeMillis();
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            // Escape first empties the search, then closes.
            if (!search.getText().isEmpty()) {
                search.setText("");
                targetScrollY = 0;
            } else {
                onClose();
            }
            return true;
        }
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            // The note the search found first, as a search box that picks.
            List<ItemNote> notes = shown();
            if (!search.getText().isBlank() && !notes.isEmpty()) open(notes.get(0));
            return true;
        }
        String before = search.getText();
        if (search.keyPressed(event)) {
            if (!before.equals(search.getText())) targetScrollY = 0;
            caretFrom = System.currentTimeMillis();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) this.minecraft.gui.setScreen(parent);
    }
}
