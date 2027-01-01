package net.alpaka.addons.features.playernotes

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.client.gui.TakesTypedText
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * The note on one player: their tags, picked from the player's own list, and a few lines of text.
 *
 * Opened on a name in chat, on a Party Finder group (then with a tab for every member) or with
 * "/anote <player>". A note is kept the moment it gets a tag or text and goes again once it has
 * neither, so there is nothing to save and nothing left behind by just looking.
 */
class PlayerNoteScreen(private val parent: Screen?, private val targets: List<PlayerNotesFeature.Target>) :
    Screen(GuiFont.text("Player Note")), NoticeHost, TakesTypedText {

    private var shown = 0
    private var note: PlayerNote
    private val edit = EditableText(PlayerNote.MAX_TEXT).filter { it >= 32 && it != 127 && it != '§'.code }
    private var editing = false
    /** Whether the mouse went down in the text and is held there, selecting as it moves. */
    private var selecting = false
    /** Whether text was typed since the file was last written; a note is not saved letter by letter. */
    private var dirty = false
    /** Whether any note changed, so the chat is re-wrapped with the new hovers when the window goes. */
    private var touched = false
    private var caretFrom = 0L
    private var openTimeMs = 0L
    private var lastFrameMs = System.currentTimeMillis()
    private var firstLine = 0
    private var wrappedText: String? = null
    private var wrappedWidth = 0
    private var wrapped = intArrayOf(0)

    init {
        // A player the game knows: the note found by name learns the account now, not at the next tick.
        for (target in targets) target.id?.let { PlayerNotesStore.observe(target.name, it, null, null) }
        note = noteFor(targets[0])
        edit.setText(note.text)
        editing = true
    }

    private fun target() = targets[shown]

    private fun noteFor(target: PlayerNotesFeature.Target): PlayerNote =
        PlayerNotesStore.find(target.id, target.name) ?: PlayerNote(target.id?.toString() ?: "", target.name)

    private fun kept(): Boolean = PlayerNotesStore.all().any { it === note }

    private fun shownName(): String = note.name.ifEmpty { target().name }

    // ----------------------------------------------------------------- layout

    private class Chip(val tag: NoteTag?, val x: Int, val y: Int, val w: Int)

    private class Layout(
        val winX: Int, val winY: Int, val winW: Int, val winH: Int,
        val x: Int, val w: Int,
        val tabsY: Int, val infoY: Int, val tagsY: Int, val chips: List<Chip>,
        val noteY: Int, val areaY: Int, val areaH: Int, val footerY: Int,
    )

    private fun layout(): Layout {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val x = AlpakaStyle.PAD + 4
        val w = winW - 2 * (AlpakaStyle.PAD + 4)
        // Laid out from the window's top, then the whole window is centred.
        var y = AlpakaStyle.HEADER_H + 6
        val tabsY = if (targets.size > 1) y.also { y += TAB_H + 8 } else -1
        val infoY = y
        y += INFO_H + 8
        val tagsY = y
        y += LABEL_H
        val chips = chips(x, y, w)
        y = (chips.maxOfOrNull { it.y } ?: y) + CHIP_H + 10
        val noteY = y
        y += LABEL_H
        val areaY = y
        val fixed = areaY + AREA_PAD * 2 + 8 + AlpakaStyle.BUTTON_H + AlpakaStyle.PAD
        val lines = ((this.height - MARGIN * 2 - fixed) / LINE_H).coerceIn(MIN_LINES, LINES)
        val areaH = lines * LINE_H + AREA_PAD * 2
        val footerY = areaY + areaH + 8
        val winH = footerY + AlpakaStyle.BUTTON_H + AlpakaStyle.PAD
        val winX = (this.width - winW) / 2
        val winY = max(MARGIN / 2, (this.height - winH) / 2)
        return Layout(winX, winY, winW, winH, winX + x, w, if (tabsY < 0) -1 else winY + tabsY, winY + infoY, winY + tagsY,
            chips.map { Chip(it.tag, winX + it.x, winY + it.y, it.w) }, winY + noteY, winY + areaY, areaH, winY + footerY)
    }

    /** The tag chips, as many to a line as fit, and the chip that opens the tag list last. */
    private fun chips(x0: Int, y0: Int, w: Int): List<Chip> {
        val out = ArrayList<Chip>()
        var x = x0
        var y = y0
        fun place(tag: NoteTag?, label: String) {
            val cw = min(w, CHIP_PAD * 2 + CHIP_MARK + GuiFont.width(this.font, label))
            if (x > x0 && x + cw > x0 + w) {
                x = x0
                y += CHIP_H + CHIP_GAP
            }
            out.add(Chip(tag, x, y, cw))
            x += cw + CHIP_GAP
        }
        for (tag in PlayerNotesStore.tags) place(tag, tag.name)
        place(null, EDIT_TAGS)
        return out
    }

    private fun doneX(l: Layout) = l.winX + l.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun deleteW() = 80
    private fun listW() = 72
    private fun listX(l: Layout) = l.x + l.w - listW()

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    // ------------------------------------------------------------ the text, wrapped

    /** Where each line of the note starts, broken between words where it can be. Kept until the text or width changes. */
    private fun lines(text: String, width: Int): IntArray {
        if (text == wrappedText && width == wrappedWidth) return wrapped
        val starts = ArrayList<Int>()
        starts.add(0)
        var start = 0
        while (start < text.length && GuiFont.width(this.font, text.substring(start)) > width) {
            var fit = start + 1
            while (fit < text.length && GuiFont.width(this.font, text.substring(start, fit + 1)) <= width) fit++
            val next = when {
                // A space right after the fit: the line ends with it.
                text[fit] == ' ' -> fit + 1
                else -> {
                    val space = text.lastIndexOf(' ', fit - 1)
                    if (space > start) space + 1 else fit
                }
            }
            if (next >= text.length) break
            starts.add(next)
            start = next
        }
        wrappedText = text
        wrappedWidth = width
        wrapped = starts.toIntArray()
        return wrapped
    }

    private fun lineOf(starts: IntArray, position: Int): Int {
        var line = 0
        while (line + 1 < starts.size && starts[line + 1] <= position) line++
        return line
    }

    private fun lineEnd(starts: IntArray, line: Int, length: Int) = if (line + 1 < starts.size) starts[line + 1] else length

    /**
     * Puts the caret on [line] where [x] is, measured from the line's start. The field measures from
     * one left edge only, so every line is set [FAR] further right than the one before it: the
     * nearest position is then always one on the line asked for.
     */
    private fun placeCaret(line: Int, x: Int, extend: Boolean, textW: Int) {
        val text = edit.text
        val starts = lines(text, textW)
        val l = line.coerceIn(0, starts.size - 1)
        edit.setCaretFromX(l * FAR + x, { prefix ->
            val p = prefix.length
            val pl = lineOf(starts, p)
            pl * FAR + GuiFont.width(this.font, text.substring(starts[pl], p))
        }, extend)
        caretFrom = System.currentTimeMillis()
    }

    private fun textW(l: Layout) = l.w - AREA_PAD * 2 - 2

    // -------------------------------------------------------------- rendering

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
        // Deleted from the list behind this window: what is shown here is a new, empty note again.
        if (!kept() && !note.isEmpty()) {
            note = noteFor(target())
            edit.setText(note.text)
        }
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        lastFrameMs = System.currentTimeMillis()
        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val l = layout()
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()

        AlpakaStyle.panel(graphics, l.winX, l.winY, l.winW, l.winH)
        AlpakaStyle.header(graphics, this.font, "Player Note", l.winX, l.winY, l.winW)
        val by = AlpakaStyle.headerButtonY(l.winY)
        AlpakaStyle.button(graphics, this.font, doneX(l), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H, "Done",
            inside(mx, my, doneX(l), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        if (l.tabsY >= 0) drawTabs(graphics, l, mx, my)
        drawInfo(graphics, l)

        AlpakaStyle.groupLabel(graphics, this.font, "Tags", l.x, l.tagsY)
        for (chip in l.chips) drawChip(graphics, chip, inside(mx, my, chip.x, chip.y, chip.w, CHIP_H))

        AlpakaStyle.groupLabel(graphics, this.font, "Note", l.x, l.noteY)
        if (editing) {
            val count = "${edit.text.length}/${PlayerNote.MAX_TEXT}"
            graphics.text(this.font, GuiFont.text(count), l.x + l.w - GuiFont.width(this.font, count), l.noteY, AlpakaStyle.TEXT_MUTED, false)
        }
        drawArea(graphics, l, inside(mx, my, l.x, l.areaY, l.w, l.areaH))

        val kept = kept()
        AlpakaStyle.button(graphics, this.font, l.x, l.footerY, deleteW(), AlpakaStyle.BUTTON_H, "Delete Note",
            kept && inside(mx, my, l.x, l.footerY, deleteW(), AlpakaStyle.BUTTON_H), ButtonKind.DANGER, kept)
        AlpakaStyle.button(graphics, this.font, listX(l), l.footerY, listW(), AlpakaStyle.BUTTON_H, "All Notes",
            inside(mx, my, listX(l), l.footerY, listW(), AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    /** One name per member of a Party Finder group: the shown one marked with a dot and the accent. */
    private fun drawTabs(graphics: GuiGraphicsExtractor, l: Layout, mx: Double, my: Double) {
        val segW = l.w / targets.size
        val accent = ModernGuiUtils.getAccentColor()
        targets.forEachIndexed { i, target ->
            val sx = l.x + i * segW
            val current = i == shown
            val hover = !current && inside(mx, my, sx, l.tabsY, segW, TAB_H)
            val noted = if (current) note.takeIf { kept() } else PlayerNotesStore.find(target.id, target.name)
            val iconW = if (noted != null) 8 else 0
            val name = AlpakaStyle.ellipsize(this.font, noted?.name?.ifEmpty { null } ?: target.name, segW - 14 - iconW)
            val ty = l.tabsY + (TAB_H - 8) / 2
            if (current) ModernGuiUtils.drawRoundedRect(graphics, sx + 1, ty + 2, 4, 4, 2, accent)
            graphics.text(this.font, GuiFont.text(name), sx + 9, ty,
                if (current) accent else if (hover) AlpakaStyle.TEXT else AlpakaStyle.TEXT_SOFT, false)
            if (noted != null) {
                graphics.text(this.font, NoteText.icon(NoteText.color(noted)), sx + 9 + GuiFont.width(this.font, name) + 3, ty, -1, false)
            }
        }
        ModernGuiUtils.drawRect(graphics, l.x, l.tabsY + TAB_H + 3, l.w, 1, AlpakaStyle.LINE)
    }

    /** The player's face and name, the names the account had before and when the note last changed. */
    private fun drawInfo(graphics: GuiGraphicsExtractor, l: Layout) {
        val target = target()
        NoteHeads.draw(graphics, shownName(), note.id() ?: target.id, note.takeIf { kept() }, l.x, l.infoY + 1, HEAD)
        val textX = l.x + HEAD + 7
        val changed = changedText(note.updated.takeIf { kept() } ?: 0L)
        val changedW = if (changed.isEmpty()) 0 else GuiFont.width(this.font, changed) + 8
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, shownName(), l.w - HEAD - 7 - changedW)),
            textX, l.infoY, AlpakaStyle.TEXT, false)
        if (changed.isNotEmpty()) {
            graphics.text(this.font, GuiFont.text(changed), l.x + l.w - GuiFont.width(this.font, changed), l.infoY, AlpakaStyle.TEXT_MUTED, false)
        }
        val sub = when {
            note.formerNames.isNotEmpty() -> "Formerly " + note.formerNames.reversed().joinToString(", ")
            note.nameTaken -> "This name belongs to another account now"
            note.id() == null && target.id == null -> "Matched by name until seen in a lobby"
            else -> ""
        }
        if (sub.isNotEmpty()) {
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, sub, l.w - HEAD - 7)), textX, l.infoY + 10,
                AlpakaStyle.TEXT_MUTED, false)
        }
    }

    private fun drawChip(graphics: GuiGraphicsExtractor, chip: Chip, hover: Boolean) {
        val tag = chip.tag
        if (tag == null) {
            // The way into the tag list: an outline with a plus, like the menus' other "add" rows.
            val color = if (hover) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT_MUTED
            ModernGuiUtils.drawRoundedOutline(graphics, chip.x, chip.y, chip.w, CHIP_H, AlpakaStyle.ROW_RADIUS,
                if (hover) color else AlpakaStyle.DIVIDER)
            AlpakaStyle.plus(graphics, chip.x + CHIP_PAD + 2f, chip.y + CHIP_H / 2f, 2.5f, color)
            graphics.text(this.font, GuiFont.text(EDIT_TAGS), chip.x + CHIP_PAD + CHIP_MARK, chip.y + (CHIP_H - 8) / 2, color, false)
            return
        }
        val on = tag.id in note.tags
        val color = tag.color or 0xFF000000.toInt()
        val fill = when {
            on -> (color and 0x00FFFFFF) or (if (hover) 0x55000000 else 0x3A000000)
            hover -> AlpakaStyle.ROW_HOVER
            else -> AlpakaStyle.ROW
        }
        ModernGuiUtils.drawRoundedRect(graphics, chip.x, chip.y, chip.w, CHIP_H, AlpakaStyle.ROW_RADIUS, fill)
        if (on) ModernGuiUtils.drawRoundedOutline(graphics, chip.x, chip.y, chip.w, CHIP_H, AlpakaStyle.ROW_RADIUS, color)
        ModernGuiUtils.drawRoundedRect(graphics, chip.x + CHIP_PAD, chip.y + (CHIP_H - 5) / 2, 5, 5, 2,
            if (on || hover) color else AlpakaStyle.fade(color, 0.7f))
        val label = AlpakaStyle.ellipsize(this.font, tag.name, chip.w - CHIP_PAD * 2 - CHIP_MARK)
        graphics.text(this.font, GuiFont.text(label), chip.x + CHIP_PAD + CHIP_MARK, chip.y + (CHIP_H - 8) / 2,
            if (on || hover) AlpakaStyle.TEXT else AlpakaStyle.TEXT_SOFT, false)
    }

    /** The note's text over several lines, with the caret and the selection while it is edited. */
    private fun drawArea(graphics: GuiGraphicsExtractor, l: Layout, hover: Boolean) {
        val x = l.x
        val y = l.areaY
        val w = l.w
        val h = l.areaH
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.FIELD_RADIUS,
            if (hover && !editing) AlpakaStyle.ROW_HOVER else AlpakaStyle.FIELD)
        AlpakaStyle.fieldEdge(graphics, x, y, w, h, hover && !editing)
        AlpakaStyle.fieldUnderline(graphics, x, y, w, h, editing)
        val tx = x + AREA_PAD
        val ty = y + AREA_PAD
        val text = edit.text
        if (text.isEmpty() && !editing) {
            graphics.text(this.font, GuiFont.text("What should you remember about them?"), tx, ty, AlpakaStyle.TEXT_MUTED, false)
            return
        }
        val starts = lines(text, textW(l))
        val visible = (h - AREA_PAD * 2) / LINE_H
        val caretLine = lineOf(starts, edit.caret)
        if (editing) {
            if (caretLine < firstLine) firstLine = caretLine
            if (caretLine >= firstLine + visible) firstLine = caretLine - visible + 1
        }
        firstLine = firstLine.coerceIn(0, max(0, starts.size - visible))
        graphics.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1)
        for (line in firstLine until min(starts.size, firstLine + visible)) {
            val from = starts[line]
            val to = lineEnd(starts, line, text.length)
            val ly = ty + (line - firstLine) * LINE_H
            if (editing && edit.hasSelection()) {
                val s = max(from, edit.selectionStart)
                val e = min(to, edit.selectionEnd)
                if (s < e) {
                    val sx = tx + GuiFont.width(this.font, text.substring(from, s))
                    val ex = tx + GuiFont.width(this.font, text.substring(from, e))
                    ModernGuiUtils.drawRect(graphics, sx, ly - 1, ex - sx, LINE_H, AlpakaStyle.accentDim())
                }
            }
            graphics.text(this.font, GuiFont.text(text.substring(from, to)), tx, ly, AlpakaStyle.TEXT, false)
        }
        if (editing && caretLine in firstLine until firstLine + visible && (System.currentTimeMillis() - caretFrom) / 500 % 2 == 0L) {
            val cx = tx + GuiFont.width(this.font, text.substring(starts[caretLine], edit.caret))
            ModernGuiUtils.drawRect(graphics, cx, ty + (caretLine - firstLine) * LINE_H - 1, 1, 10, AlpakaStyle.TEXT)
        }
        AlpakaStyle.scrollFades(graphics, x + 1, y + 1, w - 2, h - 2, firstLine > 0, firstLine + visible < starts.size, AlpakaStyle.FIELD)
        graphics.disableScissor()
    }

    private fun changedText(ms: Long): String {
        if (ms <= 0L) return ""
        val then = LocalDate.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())
        val days = ChronoUnit.DAYS.between(then, LocalDate.now()).toInt()
        return when {
            days <= 0 -> "Changed Today"
            days == 1 -> "Changed Yesterday"
            days < 60 -> "Changed $days Days Ago"
            else -> "Changed " + DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US).format(then)
        }
    }

    // ---------------------------------------------------------------- changes

    /**
     * After the player changed the note: kept once it holds something, dropped once it holds
     * nothing. Typed text is written to the file when the typing ends, not with every letter.
     */
    private fun commit(save: Boolean) {
        note.updated = System.currentTimeMillis()
        touched = true
        if (note.isEmpty()) {
            if (kept()) PlayerNotesStore.remove(note)
            dirty = false
            return
        }
        if (!kept()) {
            val held = PlayerNotesStore.keep(note)
            if (held !== note) {
                // There was a note on the player after all (found under another name): this is it now.
                note = held
                edit.setText(note.text)
            }
            dirty = false
            return
        }
        if (save) {
            PlayerNotesStore.changed()
            dirty = false
        } else {
            dirty = true
        }
    }

    private fun toggle(tag: NoteTag) {
        AlpakaStyle.click()
        if (!note.tags.remove(tag.id)) note.tags.add(tag.id)
        commit(true)
    }

    private fun textChanged() {
        note.text = edit.text
        caretFrom = System.currentTimeMillis()
        commit(false)
    }

    private fun beginEditing() {
        if (editing) return
        editing = true
        caretFrom = System.currentTimeMillis()
    }

    private fun endEditing() {
        selecting = false
        if (!editing) return
        editing = false
        edit.clearSelection()
        val trimmed = edit.text.trim()
        if (trimmed != note.text || dirty) {
            note.text = trimmed
            if (trimmed != edit.text) edit.setText(trimmed)
            commit(true)
        }
    }

    private fun show(index: Int) {
        if (index == shown || index !in targets.indices) return
        endEditing()
        shown = index
        note = noteFor(targets[index])
        edit.setText(note.text)
        firstLine = 0
        editing = true
        caretFrom = System.currentTimeMillis()
    }

    private fun deleteNote() {
        val name = shownName()
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete Note",
            "Your note on $name, its tags and its text, is deleted. This cannot be undone.", "Delete", true) {
            PlayerNotesStore.remove(note)
            note = PlayerNote(note.uuid, note.name.ifEmpty { target().name })
            edit.setText("")
            editing = false
            touched = true
        })
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mx = event.x()
        val my = event.y()
        val l = layout()

        if (inside(mx, my, doneX(l), AlpakaStyle.headerButtonY(l.winY), HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        if (inside(mx, my, l.x, l.areaY, l.w, l.areaH)) {
            val wasEditing = editing
            beginEditing()
            val line = firstLine + ((my - l.areaY - AREA_PAD) / LINE_H).toInt().coerceAtLeast(0)
            placeCaret(line, (mx - l.x - AREA_PAD).toInt(), wasEditing && event.hasShiftDown(), textW(l))
            selecting = true
            return true
        }
        endEditing()
        if (l.tabsY >= 0 && inside(mx, my, l.x, l.tabsY, l.w, TAB_H)) {
            val index = ((mx - l.x) / (l.w / targets.size)).toInt()
            if (index != shown && index in targets.indices) {
                AlpakaStyle.click()
                show(index)
            }
            return true
        }
        for (chip in l.chips) {
            if (!inside(mx, my, chip.x, chip.y, chip.w, CHIP_H)) continue
            val tag = chip.tag
            if (tag != null) toggle(tag)
            else {
                AlpakaStyle.click()
                this.minecraft?.gui?.setScreen(PlayerNotesScreen(this, "", true))
            }
            return true
        }
        if (kept() && inside(mx, my, l.x, l.footerY, deleteW(), AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            deleteNote()
            return true
        }
        if (inside(mx, my, listX(l), l.footerY, listW(), AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            this.minecraft?.gui?.setScreen(PlayerNotesScreen(this, "", false))
            return true
        }
        return super.mouseClicked(event, isDoubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        if (selecting && editing) {
            val l = layout()
            val line = firstLine + ((event.y() - l.areaY - AREA_PAD) / LINE_H).toInt()
            placeCaret(line.coerceAtLeast(0), (event.x() - l.x - AREA_PAD).toInt(), true, textW(l))
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        selecting = false
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY != 0.0) firstLine -= if (scrollY > 0) 1 else -1
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        // The key that opened this window can still arrive as a typed letter: it is not the note's first.
        if (System.currentTimeMillis() - openTimeMs < OPEN_GRACE_MS) return true
        if (!editing) return super.charTyped(event)
        if (edit.insert(event.codepoint())) textChanged()
        caretFrom = System.currentTimeMillis()
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val key = event.key()
        if (key == InputConstants.KEY_ESCAPE) {
            onClose()
            return true
        }
        if (!editing) {
            // Tab steps through a Party Finder group's members.
            if (key == InputConstants.KEY_TAB && targets.size > 1) {
                show((shown + if (event.hasShiftDown()) targets.size - 1 else 1) % targets.size)
                return true
            }
            return super.keyPressed(event)
        }
        when (key) {
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                endEditing()
                return true
            }
            InputConstants.KEY_TAB -> {
                endEditing()
                if (targets.size > 1) show((shown + if (event.hasShiftDown()) targets.size - 1 else 1) % targets.size)
                return true
            }
            InputConstants.KEY_UP, InputConstants.KEY_DOWN -> {
                val l = layout()
                val text = edit.text
                val starts = lines(text, textW(l))
                val line = lineOf(starts, edit.caret)
                val x = GuiFont.width(this.font, text.substring(starts[line], edit.caret))
                val to = line + if (key == InputConstants.KEY_UP) -1 else 1
                if (to in starts.indices) placeCaret(to, x, event.hasShiftDown(), textW(l))
                else edit.keyPressed(if (to < 0) InputConstants.KEY_HOME else InputConstants.KEY_END, false, event.hasShiftDown())
                caretFrom = System.currentTimeMillis()
                return true
            }
        }
        val before = edit.text
        if (edit.keyPressed(event)) {
            if (edit.text != before) textChanged()
            caretFrom = System.currentTimeMillis()
            return true
        }
        return true
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(PlayerNotesFeature.returnTo(parent))
    }

    override fun removed() {
        endEditing()
        if (touched) {
            touched = false
            PlayerNotesFeature.notesChanged()
        }
        super.removed()
    }

    companion object {
        private const val WIN_W = 340
        private const val MIN_W = 260
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44
        private const val TAB_H = 14
        private const val INFO_H = 18
        private const val HEAD = 16
        private const val LABEL_H = 13
        private const val CHIP_H = 14
        private const val CHIP_GAP = 4
        private const val CHIP_PAD = 6
        /** Room for the dot (or plus) in front of a chip's name. */
        private const val CHIP_MARK = 9
        private const val LINE_H = 10
        private const val LINES = 6
        private const val MIN_LINES = 2
        private const val AREA_PAD = 5
        private const val FAR = 100_000
        private const val OPEN_GRACE_MS = 150L
        private const val EDIT_TAGS = "Edit Tags"
    }
}
