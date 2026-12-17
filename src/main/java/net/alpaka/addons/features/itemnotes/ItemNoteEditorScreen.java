package net.alpaka.addons.features.itemnotes;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaConfirmScreen;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.client.gui.NoticeHost;
import net.alpaka.addons.client.gui.TakesTypedText;
import net.alpaka.addons.features.itemprotection.ProtectedItems;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.InputQuirks;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.world.item.ItemStack;

import java.time.ZoneId;
import java.util.List;
import java.util.function.ToIntFunction;

import static net.alpaka.addons.client.gui.AlpakaStyle.inside;

/**
 * Where a note is written: a small window over the menu it was opened from, with the item's icon
 * and name on top, a box for a few lines of text and a row of tag colors.
 *
 * Enter saves and Shift+Enter starts a new line, as in a chat app; Escape and Cancel leave without
 * saving; Delete asks first. For an item without a uuid of its own (anything stackable, a menu's
 * buttons) the same window says kindly why it cannot take a note instead.
 *
 * The menu stays in sight behind it, dimmed and still, as {@link AlpakaConfirmScreen} keeps its
 * window; going back returns to the very same menu, which the server never saw close.
 */
public final class ItemNoteEditorScreen extends Screen implements TakesTypedText, NoticeHost {
    private static final int W = 264;
    /** Room inside the window's edge, a little more than the config's {@link AlpakaStyle#PAD}. */
    private static final int INSET = AlpakaStyle.PAD + 2;
    private static final int LINE_H = 10;
    /** Room above and below the text in the box. */
    private static final int FIELD_PAD = 4;
    private static final int TEXT_INSET = 5;
    private static final int MAX_VISIBLE = 6;
    private static final int MIN_VISIBLE = 3;
    private static final int CHIP = 12;
    private static final int CHIP_GAP = 5;
    private static final int BTN_W = 60;
    /** How long the window takes to pop open; a click on a button before then is the click that opened it. */
    private static final long CLICK_GUARD_MS = 220;
    private static final long FLASH_MS = 1800;

    private static final String HINT = "Enter saves, Shift+Enter adds a line";
    private static final String PLACEHOLDER = "Write a note, like “for Kuudra” or “don't sell”";
    private static final String NO_UUID_TITLE = "This item can't have a note.";
    private static final String NO_UUID_TEXT = "A note stays with one exact item through the id SkyBlock gives it. "
            + "This one has none (stackable items and menu buttons don't), so a note couldn't tell it apart from others. "
            + "Weapons, armor, tools, accessories and pets all have one.";

    private final Screen parent;
    /** The item's uuid; "" when it has none and cannot take a note. */
    private final String uuid;
    /** The item as it was hovered, or as it was last seen when opened from the list; may be EMPTY. */
    private final ItemStack stack;
    private final Component name;
    /** Opened with the key over the item, rather than from the list. */
    private final boolean fromItem;
    private final NoteText edit = new NoteText(ItemNotesFile.MAX_CHARS, ItemNotesFile.MAX_LINES);
    private NoteTag tag;

    private long openTimeMs;
    private long caretFrom;
    /**
     * Whether typed characters are taken. Not while the key that opened the window is still held:
     * once text input is on, a held N would start typing n's.
     */
    private boolean typingArmed;
    /** The first wrapped line in view. */
    private int scroll;
    /** A drag in the box that selects. */
    private boolean selecting;
    /** Something the hint line says for a moment instead of the hint, and until when. */
    private String flash;
    private long flashUntil;

    private record Layout(int x, int y, int w, int h, int fieldX, int fieldY, int fieldW, int fieldH, int visible,
                          int hintY, int tagY, int btnY, List<FormattedText> message) {}

    private Layout layout;

    // The box's wrapped lines and what they were wrapped for.
    private List<NoteText.Line> lines;
    private String linesText;
    private int linesWidth = -1;
    private int linesFontGeneration = -1;
    private Object linesStyle;

    private ItemNoteEditorScreen(Screen parent, String uuid, ItemStack stack, Component name, boolean fromItem) {
        super(Component.literal("Item Note"));
        this.parent = parent;
        this.uuid = uuid;
        this.stack = stack;
        this.name = name;
        this.fromItem = fromItem;
        ItemNote existing = uuid.isEmpty() ? null : ItemNotes.get(uuid);
        edit.setText(existing != null ? existing.text() : "");
        tag = existing != null ? existing.tag() : NoteTag.NONE;
        typingArmed = !fromItem;
    }

    /** The editor for the item under the mouse in a menu. */
    public static ItemNoteEditorScreen forItem(Screen parent, ItemStack stack) {
        return new ItemNoteEditorScreen(parent, ProtectedItems.uuidOf(stack), stack, stack.getHoverName(), true);
    }

    /** The editor for a note picked in the list. */
    public static ItemNoteEditorScreen forNote(Screen parent, ItemNote note) {
        return new ItemNoteEditorScreen(parent, note.uuid(), ItemNotes.icon(note), displayName(note), false);
    }

    /** The name the note kept of its item, in its colors, or a gray "Unknown Item" before it was seen. */
    static Component displayName(ItemNote note) {
        String name = note.item().name();
        if (name.isEmpty()) return Component.literal("Unknown Item").withStyle(ChatFormatting.GRAY);
        return Component.literal(name);
    }

    private boolean noUuid() {
        return uuid.isEmpty();
    }

    @Override
    public Component getNarrationMessage() {
        return CommonComponents.joinForNarration(this.title, name);
    }

    @Override
    protected void init() {
        if (openTimeMs == 0L) {
            openTimeMs = System.currentTimeMillis();
            caretFrom = openTimeMs;
        }
        layout = computeLayout();
        ensureCaretVisible();
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        if (parent != null) parent.resize(width, height);
    }

    private Layout computeLayout() {
        int w = Math.min(W, this.width - 16);
        int x = (this.width - w) / 2;
        int fieldX = x + INSET;
        int fieldW = w - 2 * INSET;
        if (noUuid()) {
            List<FormattedText> message = GuiFont.splitLines(this.font, NO_UUID_TEXT, fieldW);
            int h = AlpakaStyle.HEADER_H + 12 + LINE_H + 4 + message.size() * LINE_H + 12 + AlpakaStyle.BUTTON_H + INSET;
            int y = Math.max(8, (this.height - h) / 2);
            int btnY = y + h - INSET - AlpakaStyle.BUTTON_H;
            return new Layout(x, y, w, h, fieldX, y + AlpakaStyle.HEADER_H + 12, fieldW, 0, 0, 0, 0, btnY, message);
        }
        // Everything but the box's lines; the box takes as many lines as the screen has room for.
        int fixed = AlpakaStyle.HEADER_H + 10 + 2 * FIELD_PAD + 5 + 8 + 10 + CHIP + 12 + AlpakaStyle.BUTTON_H + INSET;
        int visible = Math.max(MIN_VISIBLE, Math.min(MAX_VISIBLE, (this.height - 16 - fixed) / LINE_H));
        int fieldH = visible * LINE_H + 2 * FIELD_PAD;
        int h = fixed + visible * LINE_H;
        int y = Math.max(8, (this.height - h) / 2);
        int fieldY = y + AlpakaStyle.HEADER_H + 10;
        int hintY = fieldY + fieldH + 5;
        int tagY = hintY + 8 + 10;
        int btnY = tagY + CHIP + 12;
        return new Layout(x, y, w, h, fieldX, fieldY, fieldW, fieldH, visible, hintY, tagY, btnY, List.of());
    }

    // ---- Drawing --------------------------------------------------------------------------------

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // Only the window on top draws notices and holds them back while its parent draws; under a
        // confirmation it is the confirmation's turn.
        boolean top = this.minecraft != null && this.minecraft.gui.screen() == this;
        if (parent != null && parent.width == this.width && parent.height == this.height) {
            if (top) AlpakaNotifications.suppressOverScreen(true);
            try {
                parent.extractBackground(graphics, -1, -1, partialTick);
                parent.extractRenderState(graphics, -1, -1, partialTick);
            } finally {
                if (top) AlpakaNotifications.suppressOverScreen(false);
            }
            graphics.nextStratum();
        }
        AlpakaStyle.backdrop(graphics, this.width, this.height);
        boolean pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height);
        Layout l = layout;
        AlpakaStyle.panel(graphics, l.x(), l.y(), l.w(), l.h());
        drawHeader(graphics, l);
        // A dark header would melt into the dimmed menu behind; a hairline rim keeps the edge, as on
        // the confirmation.
        if (AlpakaStyle.HEADER != AlpakaStyle.PANEL) {
            ModernGuiUtils.drawRoundedOutline(graphics, l.x(), l.y(), l.w(), l.h(), AlpakaStyle.PANEL_RADIUS, AlpakaStyle.LINE);
        }
        if (noUuid()) {
            drawNoUuid(graphics, l, mouseX, mouseY);
        } else {
            drawField(graphics, l);
            drawHint(graphics, l);
            drawTags(graphics, l, mouseX, mouseY);
            drawButtons(graphics, l, mouseX, mouseY);
        }
        AlpakaStyle.endOpen(graphics, pushed);
        if (top) AlpakaNotifications.renderOverScreen(graphics);
    }

    /** The item's icon and name, and on the right when the note was last changed. */
    private void drawHeader(GuiGraphicsExtractor graphics, Layout l) {
        AlpakaStyle.headerBand(graphics, l.x(), l.y(), l.w());
        int iconX = l.x() + INSET;
        int iconY = l.y() + (AlpakaStyle.HEADER_H - 16) / 2;
        if (!stack.isEmpty()) graphics.item(stack, iconX, iconY);
        else ItemNotesScreen.drawPaper(graphics, iconX, iconY, tag);
        String right = headerLabel();
        int rightW = GuiFont.width(this.font, right);
        int rightX = l.x() + l.w() - INSET - rightW;
        int textY = l.y() + (AlpakaStyle.HEADER_H - 8) / 2;
        int nameX = iconX + 16 + 6;
        drawName(this.font, graphics, name, nameX, textY, rightX - 10 - nameX);
        graphics.text(this.font, GuiFont.text(right), rightX, textY, AlpakaStyle.TEXT_MUTED, false);
        AlpakaStyle.headerLine(graphics, l.x(), l.y(), l.w());
    }

    private String headerLabel() {
        if (noUuid()) return "";
        ItemNote note = ItemNotes.get(uuid);
        if (note == null) return "New Note";
        String ago = ItemNote.ago(note.updated(), System.currentTimeMillis(), ZoneId.systemDefault());
        return "Edited " + (ago.equals("Just now") ? "just now" : ago);
    }

    /** An item's name in the menu font and its own colors, cut with an ellipsis to fit. */
    static void drawName(net.minecraft.client.gui.Font font, GuiGraphicsExtractor graphics, Component text, int x, int y, int room) {
        if (room <= 0) return;
        Component styled = GuiFont.restyle(text);
        if (font.width(styled) <= room) {
            graphics.text(font, styled, x, y, AlpakaStyle.TEXT, false);
            return;
        }
        int dots = GuiFont.width(font, "…");
        FormattedText cut = font.substrByWidth(styled, Math.max(0, room - dots));
        graphics.text(font, Language.getInstance().getVisualOrder(FormattedText.composite(cut, GuiFont.text("…"))),
                x, y, AlpakaStyle.TEXT, false);
    }

    private void drawField(GuiGraphicsExtractor graphics, Layout l) {
        int x = l.fieldX();
        int y = l.fieldY();
        int w = l.fieldW();
        int h = l.fieldH();
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.FIELD);
        AlpakaStyle.fieldEdge(graphics, x, y, w, h, false);
        AlpakaStyle.fieldUnderline(graphics, x, y, w, h, true);

        List<NoteText.Line> wrapped = lines();
        clampScroll(wrapped.size(), l.visible());
        String text = edit.text();
        ToIntFunction<String> measure = measure();
        int tx = x + TEXT_INSET;
        int top = y + FIELD_PAD + 1;
        graphics.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        if (text.isEmpty()) {
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, PLACEHOLDER, textWidth())),
                    tx + 1, top, AlpakaStyle.TEXT_MUTED, false);
        }
        int last = Math.min(wrapped.size(), scroll + l.visible());
        for (int i = scroll; i < last; i++) {
            NoteText.Line line = wrapped.get(i);
            int ly = top + (i - scroll) * LINE_H;
            if (edit.hasSelection()) drawSelection(graphics, text, line, i < wrapped.size() - 1, tx, ly, measure);
            if (line.end() > line.start()) {
                graphics.text(this.font, GuiFont.text(text.substring(line.start(), line.end())), tx, ly, AlpakaStyle.TEXT, false);
            }
        }
        if ((System.currentTimeMillis() - caretFrom) / 500 % 2 == 0) {
            int li = NoteText.lineOf(wrapped, edit.caret());
            if (li >= scroll && li < scroll + l.visible()) {
                int cx = tx + NoteText.xOf(text, wrapped.get(li), edit.caret(), measure);
                ModernGuiUtils.drawRect(graphics, cx, top + (li - scroll) * LINE_H - 1, 1, 10, AlpakaStyle.TEXT);
            }
        }
        graphics.disableScissor();

        // A slim thumb at the right while the note is longer than the box.
        if (wrapped.size() > l.visible()) {
            int track = h - 6;
            int thumb = Math.max(6, track * l.visible() / wrapped.size());
            int maxScroll = wrapped.size() - l.visible();
            int thumbY = y + 3 + (track - thumb) * scroll / Math.max(1, maxScroll);
            ModernGuiUtils.drawRoundedRect(graphics, x + w - 4, thumbY, 2, thumb, 1, AlpakaStyle.DIVIDER);
        }
    }

    /** The selected part of one line; a selected break or wrap after it shows as a little more. */
    private void drawSelection(GuiGraphicsExtractor graphics, String text, NoteText.Line line, boolean hasNext,
                               int tx, int ly, ToIntFunction<String> measure) {
        int from = Math.max(edit.selectionStart(), line.start());
        int to = Math.min(edit.selectionEnd(), line.end());
        boolean runsOn = hasNext && edit.selectionStart() <= line.end() && edit.selectionEnd() > line.end();
        if (from > to || (from == to && !runsOn)) return;
        int sx = tx + NoteText.xOf(text, line, from, measure);
        int ex = tx + NoteText.xOf(text, line, to, measure) + (runsOn ? 3 : 0);
        ModernGuiUtils.drawRect(graphics, sx, ly - 1, ex - sx, 10, AlpakaStyle.accentDim());
    }

    private void drawHint(GuiGraphicsExtractor graphics, Layout l) {
        boolean flashing = flash != null && System.currentTimeMillis() < flashUntil;
        int length = edit.text().length();
        String counter = length + "/" + ItemNotesFile.MAX_CHARS;
        int counterW = GuiFont.width(this.font, counter);
        int counterX = l.fieldX() + l.fieldW() - counterW;
        boolean nearFull = length >= ItemNotesFile.MAX_CHARS - 20;
        graphics.text(this.font, GuiFont.text(counter), counterX, l.hintY(), nearFull ? AlpakaStyle.DANGER_SOFT : AlpakaStyle.TEXT_MUTED, false);
        String hint = flashing ? flash : HINT;
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, hint, counterX - 8 - l.fieldX())),
                l.fieldX(), l.hintY(), flashing ? AlpakaStyle.DANGER_SOFT : AlpakaStyle.TEXT_MUTED, false);
    }

    private void drawTags(GuiGraphicsExtractor graphics, Layout l, int mouseX, int mouseY) {
        int y = l.tagY();
        int labelY = y + (CHIP - 8) / 2;
        graphics.text(this.font, GuiFont.text("Tag"), l.fieldX(), labelY, AlpakaStyle.TEXT_MUTED, false);
        NoteTag hovered = null;
        for (NoteTag t : NoteTag.values()) {
            int cx = chipX(l, t);
            boolean hover = inside(mouseX, mouseY, cx - 2, y - 2, CHIP + 4, CHIP + 4);
            if (hover) hovered = t;
            if (t == tag) {
                ModernGuiUtils.drawRoundedOutline(graphics, cx - 2, y - 2, CHIP + 4, CHIP + 4, (CHIP + 4) / 2, AlpakaStyle.TEXT);
            } else if (hover) {
                ModernGuiUtils.drawRoundedOutline(graphics, cx - 2, y - 2, CHIP + 4, CHIP + 4, (CHIP + 4) / 2, AlpakaStyle.DIVIDER);
            }
            if (t == NoteTag.NONE) {
                // No color: an empty ring crossed out, as a color picker shows "none".
                ModernGuiUtils.drawRoundedOutline(graphics, cx, y, CHIP, CHIP, CHIP / 2, AlpakaStyle.TEXT_MUTED);
                for (int i = 2; i < CHIP - 2; i++) {
                    ModernGuiUtils.drawRect(graphics, cx + CHIP - 1 - i, y + i, 1, 1, AlpakaStyle.TEXT_MUTED);
                }
            } else {
                ModernGuiUtils.drawRoundedRect(graphics, cx, y, CHIP, CHIP, CHIP / 2, t.color());
            }
        }
        // The name of the tag under the mouse, or of the one picked.
        NoteTag named = hovered != null ? hovered : tag;
        int nameX = chipX(l, NoteTag.values()[NoteTag.values().length - 1]) + CHIP + 10;
        graphics.text(this.font, GuiFont.text(named.label()), nameX, labelY,
                hovered != null ? AlpakaStyle.TEXT_SOFT : AlpakaStyle.TEXT_MUTED, false);
    }

    private int chipX(Layout l, NoteTag t) {
        int start = l.fieldX() + GuiFont.width(this.font, "Tag") + 10;
        return start + t.ordinal() * (CHIP + CHIP_GAP);
    }

    private void drawButtons(GuiGraphicsExtractor graphics, Layout l, int mouseX, int mouseY) {
        int y = l.btnY();
        int h = AlpakaStyle.BUTTON_H;
        boolean canSave = canSave();
        AlpakaStyle.button(graphics, this.font, saveX(l), y, BTN_W, h, "Save",
                canSave && inside(mouseX, mouseY, saveX(l), y, BTN_W, h), ButtonKind.PRIMARY, canSave);
        AlpakaStyle.button(graphics, this.font, cancelX(l), y, BTN_W, h, "Cancel",
                inside(mouseX, mouseY, cancelX(l), y, BTN_W, h), ButtonKind.PLAIN);
        if (ItemNotes.get(uuid) != null) {
            AlpakaStyle.button(graphics, this.font, l.fieldX(), y, BTN_W, h, "Delete",
                    inside(mouseX, mouseY, l.fieldX(), y, BTN_W, h), ButtonKind.DANGER);
        }
    }

    private void drawNoUuid(GuiGraphicsExtractor graphics, Layout l, int mouseX, int mouseY) {
        int y = l.fieldY();
        graphics.text(this.font, GuiFont.text(NO_UUID_TITLE), l.fieldX(), y, AlpakaStyle.TEXT, false);
        y += LINE_H + 4;
        for (FormattedText line : l.message()) {
            graphics.text(this.font, Language.getInstance().getVisualOrder(line), l.fieldX(), y, AlpakaStyle.TEXT_SOFT, false);
            y += LINE_H;
        }
        AlpakaStyle.button(graphics, this.font, saveX(l), l.btnY(), BTN_W, AlpakaStyle.BUTTON_H, "Got It",
                inside(mouseX, mouseY, saveX(l), l.btnY(), BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY);
    }

    private int saveX(Layout l) {
        return l.x() + l.w() - INSET - BTN_W;
    }

    private int cancelX(Layout l) {
        return saveX(l) - 6 - BTN_W;
    }

    // ---- The text's lines -----------------------------------------------------------------------

    private ToIntFunction<String> measure() {
        return s -> GuiFont.width(this.font, s);
    }

    /** Room for text in the box, with a pixel kept for the caret at the end of a full line. */
    private int textWidth() {
        return layout.fieldW() - 2 * TEXT_INSET - 1;
    }

    /** The note wrapped for the box; worked out again only when the text, the width or the font changed. */
    private List<NoteText.Line> lines() {
        int width = textWidth();
        Object style = GuiFont.style();
        if (lines == null || !edit.text().equals(linesText) || width != linesWidth
                || linesFontGeneration != AlpakaStyle.fontGeneration || style != linesStyle) {
            lines = NoteText.wrap(edit.text(), width, measure());
            linesText = edit.text();
            linesWidth = width;
            linesFontGeneration = AlpakaStyle.fontGeneration;
            linesStyle = style;
        }
        return lines;
    }

    private void clampScroll(int lineCount, int visible) {
        scroll = Math.max(0, Math.min(scroll, lineCount - visible));
    }

    /** Scrolls the box so the caret's line is in view, after an edit or a move. */
    private void ensureCaretVisible() {
        if (layout == null || noUuid()) return;
        List<NoteText.Line> wrapped = lines();
        int li = NoteText.lineOf(wrapped, edit.caret());
        if (li < scroll) scroll = li;
        if (li >= scroll + layout.visible()) scroll = li - layout.visible() + 1;
        clampScroll(wrapped.size(), layout.visible());
    }

    /** The text position under a point in the box: the nearest line, then the nearest spot on it. */
    private int indexAt(double mouseX, double mouseY) {
        Layout l = layout;
        List<NoteText.Line> wrapped = lines();
        int top = l.fieldY() + FIELD_PAD + 1;
        int row = scroll + Math.floorDiv((int) Math.floor(mouseY) - (top - 1), LINE_H);
        row = Math.max(0, Math.min(wrapped.size() - 1, row));
        return NoteText.indexAt(edit.text(), wrapped.get(row), (int) Math.round(mouseX) - (l.fieldX() + TEXT_INSET), measure());
    }

    // ---- Saving ---------------------------------------------------------------------------------

    private boolean canSave() {
        return !ItemNotesFile.clean(edit.text()).isEmpty();
    }

    private void save() {
        String text = ItemNotesFile.clean(edit.text());
        ItemNote existing = ItemNotes.get(uuid);
        if (text.isEmpty()) {
            flash(existing != null ? "Write something, or use Delete to remove the note." : "Write something first.");
            return;
        }
        long now = System.currentTimeMillis();
        ItemNote note;
        if (existing == null) note = new ItemNote(uuid, text, tag, now, now, ItemNote.Item.NONE);
        else if (existing.text().equals(text) && existing.tag() == tag) note = existing;
        else note = existing.edited(text, tag, now);
        if (fromItem) {
            ItemNote.Item seen = ItemNotes.describe(stack);
            // Outside a world the stack cannot be written; the one kept before stays.
            if (seen.stack() == null && note.item().stack() != null) {
                seen = new ItemNote.Item(seen.id(), seen.name(), note.item().stack());
            }
            note = note.withItem(seen);
        }
        if (!note.equals(existing)) ItemNotes.put(note);
        AlpakaStyle.click();
        close();
    }

    private void askDelete() {
        AlpakaStyle.click();
        String plain = SkyblockUtils.cleanColor(name.getString()).trim();
        this.minecraft.gui.setScreen(new AlpakaConfirmScreen(this, "Delete Note",
                "Delete the note on " + (plain.isEmpty() ? "this item" : plain) + "? This can't be undone.", "Delete", true,
                () -> {
                    ItemNotes.remove(uuid);
                    this.minecraft.gui.setScreen(parent);
                }));
    }

    private void flash(String message) {
        flash = message;
        flashUntil = System.currentTimeMillis() + FLASH_MS;
    }

    private void close() {
        if (this.minecraft != null) this.minecraft.gui.setScreen(parent);
    }

    @Override
    public void onClose() {
        close();
    }

    // ---- Input ----------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, doubleClick);
        double mx = event.x();
        double my = event.y();
        Layout l = layout;
        boolean settled = System.currentTimeMillis() - openTimeMs >= CLICK_GUARD_MS;
        int h = AlpakaStyle.BUTTON_H;
        if (noUuid()) {
            if (settled && inside(mx, my, saveX(l), l.btnY(), BTN_W, h)) {
                AlpakaStyle.click();
                close();
            }
            return true;
        }
        if (inside(mx, my, l.fieldX(), l.fieldY(), l.fieldW(), l.fieldH())) {
            int index = indexAt(mx, my);
            if (doubleClick) edit.selectWord(index);
            else edit.place(index, event.hasShiftDown());
            selecting = !doubleClick;
            caretFrom = System.currentTimeMillis();
            return true;
        }
        for (NoteTag t : NoteTag.values()) {
            if (inside(mx, my, chipX(l, t) - 2, l.tagY() - 2, CHIP + 4, CHIP + 4)) {
                if (tag != t) AlpakaStyle.click();
                tag = t;
                return true;
            }
        }
        if (settled) {
            if (inside(mx, my, saveX(l), l.btnY(), BTN_W, h)) {
                if (canSave()) save();
                return true;
            }
            if (inside(mx, my, cancelX(l), l.btnY(), BTN_W, h)) {
                AlpakaStyle.click();
                close();
                return true;
            }
            if (ItemNotes.get(uuid) != null && inside(mx, my, l.fieldX(), l.btnY(), BTN_W, h)) {
                askDelete();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!selecting) return super.mouseDragged(event, dx, dy);
        Layout l = layout;
        // Past the box's top or bottom, the text scrolls along a line at a time.
        if (event.y() < l.fieldY()) scroll = Math.max(0, scroll - 1);
        else if (event.y() > l.fieldY() + l.fieldH()) scroll++;
        clampScroll(lines().size(), l.visible());
        edit.place(indexAt(event.x(), Math.max(l.fieldY(), Math.min(l.fieldY() + l.fieldH() - 1, event.y()))), true);
        caretFrom = System.currentTimeMillis();
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        selecting = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!noUuid() && scrollY != 0 && inside(mouseX, mouseY, layout.fieldX(), layout.fieldY(), layout.fieldW(), layout.fieldH())) {
            scroll -= (int) Math.signum(scrollY);
            clampScroll(lines().size(), layout.visible());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (noUuid()) return true;
        if (!typingArmed) {
            if (ItemNotesFeature.keyHeld()) return true;
            typingArmed = true;
        }
        if (!edit.type(event.codepoint()) && edit.text().length() >= ItemNotesFile.MAX_CHARS) {
            flash("The note is full.");
        }
        caretFrom = System.currentTimeMillis();
        ensureCaretVisible();
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = shortcutKey(event);
        if (noUuid()) {
            if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                close();
                return true;
            }
            return super.keyPressed(event);
        }
        boolean mac = InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY;
        boolean shortcut = event.hasControlDownWithQuirk();
        boolean shift = event.hasShiftDown();
        // As in every text box of the platform: Option jumps by word on a Mac and Cmd to the line's
        // ends; elsewhere Ctrl jumps by word, and with Home and End to the note's ends.
        NoteText.Step step = (mac ? event.hasAltDown() : event.hasControlDown()) ? NoteText.Step.WORD : NoteText.Step.CHAR;
        boolean line = mac && shortcut;
        switch (key) {
            case InputConstants.KEY_ESCAPE -> {
                close();
                return true;
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (!shift) {
                    save();
                    return true;
                }
                if (!edit.newline()) {
                    flash(edit.lineCount() >= ItemNotesFile.MAX_LINES
                            ? "A note has at most " + ItemNotesFile.MAX_LINES + " lines." : "The note is full.");
                }
            }
            case InputConstants.KEY_A -> {
                if (!shortcut) return super.keyPressed(event);
                edit.selectAll();
            }
            case InputConstants.KEY_C -> {
                if (!shortcut) return super.keyPressed(event);
                if (edit.hasSelection()) this.minecraft.keyboardHandler.setClipboard(edit.selected());
            }
            case InputConstants.KEY_X -> {
                if (!shortcut) return super.keyPressed(event);
                String cut = edit.cut();
                if (!cut.isEmpty()) this.minecraft.keyboardHandler.setClipboard(cut);
            }
            case InputConstants.KEY_V -> {
                if (!shortcut) return super.keyPressed(event);
                String clip = this.minecraft.keyboardHandler.getClipboard();
                if (!edit.paste(clip) && clip != null && !clip.isEmpty()) flash("The note is full.");
            }
            case InputConstants.KEY_Z -> {
                if (!shortcut) return super.keyPressed(event);
                if (shift) edit.redo();
                else edit.undo();
            }
            case InputConstants.KEY_Y -> {
                // Ctrl+Y redoes on Windows and Linux; on a Mac it is Cmd+Shift+Z alone.
                if (!shortcut || mac) return super.keyPressed(event);
                edit.redo();
            }
            case InputConstants.KEY_BACKSPACE -> edit.backspace(line ? NoteText.Step.LINE : step);
            case InputConstants.KEY_DELETE -> edit.delete(line ? NoteText.Step.LINE : step);
            case InputConstants.KEY_LEFT -> {
                if (line) edit.lineStart(lines(), shift);
                else edit.left(step, shift);
            }
            case InputConstants.KEY_RIGHT -> {
                if (line) edit.lineEnd(lines(), shift);
                else edit.right(step, shift);
            }
            case InputConstants.KEY_UP -> {
                if (line) edit.start(shift);
                else edit.up(lines(), measure(), shift);
            }
            case InputConstants.KEY_DOWN -> {
                if (line) edit.end(shift);
                else edit.down(lines(), measure(), shift);
            }
            case InputConstants.KEY_HOME -> {
                if (event.hasControlDown()) edit.start(shift);
                else edit.lineStart(lines(), shift);
            }
            case InputConstants.KEY_END -> {
                if (event.hasControlDown()) edit.end(shift);
                else edit.lineEnd(lines(), shift);
            }
            // Tab would move the focus to nothing; the box keeps it.
            case InputConstants.KEY_TAB -> {
                return true;
            }
            default -> {
                return super.keyPressed(event);
            }
        }
        caretFrom = System.currentTimeMillis();
        ensureCaretVisible();
        return true;
    }

    /**
     * The key of an event as a text box reads it: a letter as it is on the player's keyboard layout
     * (so undo is the key that says Z on a German keyboard too), every other key as the physical one.
     */
    private static int shortcutKey(KeyEvent event) {
        int typed = event.shortcutKey();
        if (typed >= 'a' && typed <= 'z') return InputConstants.KEY_A + (typed - 'a');
        return event.key();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
