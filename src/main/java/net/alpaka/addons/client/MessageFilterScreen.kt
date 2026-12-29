package net.alpaka.addons.client

import net.alpaka.addons.utils.MouseButtons
import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.MenuAnimations
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.chat.CustomMessageFilter
import net.alpaka.addons.features.chat.CustomMessageFilter.Alert
import net.alpaka.addons.features.chat.CustomMessageFilter.Mode
import net.alpaka.addons.features.chat.MessageAlerts
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.sound.CustomSoundFeature
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the Message Filter's own filters are made: paste a message copied from the chat, pick how
 * it is compared, add it.
 *
 * A row at rest has its switch, the text and tags that say what the filter does, plus a delete
 * button that shows while the row is hovered. A click opens the row into its editor: the text and
 * how it is compared, whether the message is hidden, and the alert with its words and its sound.
 * One row is open at a time, and what is changed in it counts at once.
 *
 * Drawn with [AlpakaStyle], the config menu's look, like the command wheel editor.
 */
class MessageFilterScreen(private val parent: Screen) : Screen(GuiFont.text("Custom Message Filters")),
    net.alpaka.addons.client.gui.NoticeHost, net.alpaka.addons.client.gui.TakesTypedText {

    /** The text fields: the new filter's in the footer, and the open row's two. */
    private enum class Field { NEW, MATCH, TITLE }

    /** The open row's lists. */
    private enum class Picker { MODE, SOUND }

    private val input = EditableText(MAX_TEXT)
    private var newMode = Mode.EQUALS

    /** The row that is open, or null. */
    private var open: CustomMessageFilter? = null
    private val matchEdit = EditableText(MAX_TEXT)
    private val titleEdit = EditableText(MAX_TITLE)
    /** The open filter's text as it was, put back when its field is left empty. */
    private var matchBefore = ""

    private var focus: Field? = Field.NEW
    /** The field the mouse was pressed in, while the button is down: dragging selects in it. */
    private var pressedField: Field? = null
    private var picker: Picker? = null

    /** How far each row is unfolded, 0 to 1; only rows that are open or still moving are in it. */
    private val unfolded = IdentityHashMap<CustomMessageFilter, Float>()

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L
    private var caretFrom = 0L
    /** Set when a row opens: the list then follows it until it is wholly in view. */
    private var revealOpen = false
    /** What the control under the mouse does, shown in the hint line; null when it is self-explanatory. */
    private var hoverHint: String? = null

    private val filters: MutableList<CustomMessageFilter>
        get() = AlpakaConfig.instance.messageFilterCustom

    // ----------------------------------------------------------------- layout

    private class Frame(
        val winX: Int, val winY: Int, val winW: Int, val winH: Int,
        val listX: Int, val listY: Int, val listW: Int, val listH: Int,
        val hintY: Int, val inputY: Int, val inputW: Int,
    )

    /** The window clamped to the screen; the list takes whatever height the footer leaves. */
    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val listX = winX + AlpakaStyle.PAD + 4
        val listY = winY + AlpakaStyle.HEADER_H + 6
        val listW = winW - 2 * (AlpakaStyle.PAD + 4)
        val inputY = winY + winH - AlpakaStyle.PAD - AlpakaStyle.BUTTON_H
        val hintY = inputY - 8 - 14
        val listH = hintY - 6 - listY
        val inputW = listW - MODE_W - ADD_W - 12
        return Frame(winX, winY, winW, winH, listX, listY, listW, listH, hintY, inputY, inputW)
    }

    /** A row's height when wholly open; the line with the alert's words is only there for an alert. */
    private fun openHeight(filter: CustomMessageFilter): Int =
        ITEM_H + (if (filter.alert() == Alert.OFF) 3 else 4) * LINE_H + 4

    private fun rowHeight(filter: CustomMessageFilter): Int {
        val part = unfolded[filter] ?: return ITEM_H
        return ITEM_H + ((openHeight(filter) - ITEM_H) * part).roundToInt()
    }

    /** Where the open row's controls sit, from the row's place: shared by drawing and clicking. */
    private class Editor(x: Int, y: Int, w: Int) {
        val labelX = x + 10
        val left = x + 62
        val right = x + w - 8
        val matchY = y + ITEM_H + 2
        val chatY = matchY + LINE_H
        val alertY = chatY + LINE_H
        val titleY = alertY + LINE_H
        val caseX = right - CTRL_H
        val modeX = caseX - 4 - ROW_MODE_W
        val matchW = modeX - 4 - left
        val playX = right - PLAY_W
        val soundX = playX - 4 - SOUND_W
        val titleW = soundX - 18 - left
        fun alertX(alert: Alert): Int = left + ALERT_W.take(alert.ordinal).sumOf { it + 3 }
    }

    /** The open row's controls, or null while no row is open or it is still unfolding. */
    private fun editor(f: Frame): Editor? {
        val filter = open ?: return null
        if ((unfolded[filter] ?: 0f) < 0.95f) return null
        return Editor(f.listX, rowY(f, filters.indexOfFirst { it === filter }), f.listW)
    }

    private fun playPloppSound() = AlpakaStyle.click()

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
    }

    override fun onClose() {
        close()
        AlpakaConfig.save()
        this.minecraft?.gui?.setScreen(this.parent)
    }

    // -------------------------------------------------------------- rendering

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)

        val f = frame()
        unfold(deltaSec)
        scroll(f, deltaSec)

        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, "Custom Message Filters", f.winX, f.winY, f.winW)

        // Under an open list nothing else reacts to the mouse.
        val mx = if (picker != null) -1 else mouseX
        val my = if (picker != null) -1 else mouseY
        val hoverDone = inside(mx, my, doneX(f), doneY(f), DONE_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, doneX(f), doneY(f), DONE_W, AlpakaStyle.BUTTON_H, "Done", hoverDone, ButtonKind.PRIMARY)

        if (filters.isEmpty()) {
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("No filters yet."),
                f.listX + f.listW / 2, f.listY + f.listH / 2 - 10, AlpakaStyle.TEXT_SOFT)
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("Paste a copied message below and press Add."),
                f.listX + f.listW / 2, f.listY + f.listH / 2 + 2, AlpakaStyle.TEXT_MUTED)
        }

        val inList = inside(mx, my, f.listX, f.listY, f.listW, f.listH)
        hoverHint = null
        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        var y = rowY(f, 0)
        for (filter in filters) {
            val h = rowHeight(filter)
            if (y + h >= f.listY && y <= f.listY + f.listH) {
                drawRow(graphics, filter, f.listX, y, f.listW, h, if (inList) mx else -1, if (inList) my else -1)
            }
            y += h + ITEM_GAP
        }
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        drawFooter(graphics, f, mx, my)
        if (picker != null) drawPicker(graphics, f, mouseX, mouseY)

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun unfold(deltaSec: Float) {
        open?.let { unfolded.putIfAbsent(it, 0f) }
        val moving = unfolded.entries.iterator()
        while (moving.hasNext()) {
            val row = moving.next()
            val target = if (row.key === open) 1f else 0f
            val next = MenuAnimations.damp(row.value, target, deltaSec, UNFOLD_LAMBDA)
            if (target == 0f && next < 0.01f) moving.remove() else row.setValue(if (next > 0.99f) 1f else next)
        }
    }

    private fun scroll(f: Frame, deltaSec: Float) {
        val contentHeight = filters.sumOf { rowHeight(it) + ITEM_GAP } - ITEM_GAP
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        val filter = open
        if (revealOpen && filter != null) {
            val top = filters.takeWhile { it !== filter }.sumOf { rowHeight(it) + ITEM_GAP }.toDouble()
            // The top wins where the window is too low for the whole row.
            targetScrollY = targetScrollY.coerceAtLeast(top + rowHeight(filter) + REVEAL_GAP - f.listH).coerceAtMost(top)
            if (unfolded[filter] == 1f) revealOpen = false
        }
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY = (scrollY + (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)).coerceIn(0.0, maxScrollY)
    }

    /** What the filter's comparison or the hovered control does, then the field, the comparison and add. */
    private fun drawFooter(graphics: GuiGraphicsExtractor, f: Frame, mouseX: Int, mouseY: Int) {
        val hoverMode = inside(mouseX, mouseY, modeBtnX(f), f.inputY, MODE_W, AlpakaStyle.BUTTON_H)
        if (hoverMode) hoverHint = "Click to change. ${newMode.hint}"
        val hint = hoverHint ?: when {
            filters.isEmpty() || !input.isEmpty -> newMode.hint
            else -> "Click a filter to choose what it does: hide the message, alert you, or both."
        }
        ModernGuiUtils.drawRect(graphics, f.winX + AlpakaStyle.PAD, f.hintY - 6, f.winW - AlpakaStyle.PAD * 2, 1, AlpakaStyle.LINE)
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, hint, f.listW)), f.listX, f.hintY + 3, AlpakaStyle.TEXT_MUTED, false)

        drawField(graphics, Field.NEW, f.listX, f.inputY, f.inputW, AlpakaStyle.BUTTON_H,
            if (newMode == Mode.REGEX) "Regex" else "Paste a message from chat", mouseX, mouseY)
        AlpakaStyle.button(graphics, this.font, modeBtnX(f), f.inputY, MODE_W, AlpakaStyle.BUTTON_H, newMode.label, hoverMode, ButtonKind.PLAIN)
        val hoverAdd = inside(mouseX, mouseY, addBtnX(f), f.inputY, ADD_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, addBtnX(f), f.inputY, ADD_W, AlpakaStyle.BUTTON_H, "Add", hoverAdd, ButtonKind.PRIMARY)
    }

    private fun drawRow(graphics: GuiGraphicsExtractor, filter: CustomMessageFilter, x: Int, y: Int, w: Int, h: Int, mouseX: Int, mouseY: Int) {
        val hovered = inside(mouseX, mouseY, x, y, w, ITEM_H)
        val selected = filter === open
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS,
            when {
                selected -> AlpakaStyle.ROW_SELECTED
                hovered -> AlpakaStyle.ROW_HOVER
                else -> AlpakaStyle.ROW
            })
        if (selected) ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, AlpakaStyle.accentDim())

        if (hovered) hoverHint = if (selected) "Click to close this filter." else "Click to edit this filter."
        val switchY = y + (ITEM_H - SWITCH_H) / 2
        AlpakaStyle.toggle(graphics, x + 6, switchY, SWITCH_W, SWITCH_H, if (filter.enabled) 1f else 0f)
        if (hovered && mouseX <= x + 6 + SWITCH_W + 4) {
            hoverHint = if (filter.enabled) "Switch this filter off without deleting it." else "Switch this filter back on."
        }

        // The bin stays out of the way until the row is hovered, as in the command wheel editor; the
        // tags make room for it.
        var right = x + w - 6
        if (hovered) {
            val delX = rowDelX(x, w)
            val delY = y + (ITEM_H - CTRL_H) / 2
            val delHover = inside(mouseX, mouseY, delX, delY, CTRL_H, CTRL_H)
            AlpakaStyle.trashButton(graphics, delX, delY, CTRL_H, delHover)
            if (delHover) hoverHint = "Delete this filter."
            right = delX - 3
        }
        val tagY = y + (ITEM_H - TAG_H) / 2
        val alert = filter.alert()
        if (alert != Alert.OFF) right = drawTag(graphics, right, tagY, alert.label, true, filter.sound >= 0, selected) - 3
        if (filter.hide) right = drawTag(graphics, right, tagY, "Hidden", false, false, selected) - 3
        if (alert == Alert.OFF && !filter.hide) right = drawTag(graphics, right, tagY, "No Action", false, false, selected) - 3
        // Open, the comparison is in the editor below.
        if (filter.mode != null && filter.mode != Mode.EQUALS && !selected) {
            right = drawTag(graphics, right, tagY, filter.mode.label, false, false, false) - 3
        }

        val textX = x + 6 + SWITCH_W + 8
        val valid = filter.isValid
        val label = if (valid) filter.text else "${filter.text}  (invalid regex)"
        val color = when {
            !valid -> AlpakaStyle.DANGER
            filter.enabled -> AlpakaStyle.TEXT
            else -> AlpakaStyle.TEXT_MUTED
        }
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, label, right - 6 - textX)), textX, y + (ITEM_H - 8) / 2, color, false)

        if (h > ITEM_H) {
            graphics.enableScissor(x, y + ITEM_H, x + w, y + h)
            drawEditor(graphics, filter, Editor(x, y, w), x, w, mouseX, if (mouseY < y + h) mouseY else -1)
            graphics.disableScissor()
        }
    }

    /** The open row's controls, one line per question: what it matches, the chat, the alert. */
    private fun drawEditor(graphics: GuiGraphicsExtractor, filter: CustomMessageFilter, e: Editor, x: Int, w: Int, mouseX: Int, mouseY: Int) {
        val selected = filter === open
        ModernGuiUtils.drawRect(graphics, x + 8, e.matchY - 3, w - 16, 1, AlpakaStyle.LINE)

        label(graphics, "Match", e, e.matchY)
        if (selected) drawField(graphics, Field.MATCH, e.left, e.matchY, e.matchW, CTRL_H, "", mouseX, mouseY)
        else AlpakaStyle.textField(graphics, this.font, e.left, e.matchY, e.matchW, CTRL_H, filter.text, "", false, false, 0L)
        AlpakaStyle.selectField(graphics, this.font, e.modeX, e.matchY, ROW_MODE_W, CTRL_H, filter.mode?.label ?: "", selected && picker == Picker.MODE)
        if (inside(mouseX, mouseY, e.modeX, e.matchY, ROW_MODE_W, CTRL_H)) hoverHint = filter.mode?.hint
        val caseHover = inside(mouseX, mouseY, e.caseX, e.matchY, CTRL_H, CTRL_H)
        if (caseHover) {
            hoverHint = if (filter.ignoreCase) "Ignores upper and lower case. Click to match case exactly."
                else "Matches case exactly. Click to ignore upper and lower case."
        }
        if (filter.ignoreCase && !caseHover) {
            val gw = GuiFont.width(this.font, "Aa")
            graphics.text(this.font, GuiFont.text("Aa"), e.caseX + (CTRL_H - gw) / 2, e.matchY + (CTRL_H - 8) / 2, AlpakaStyle.accent(), false)
        } else {
            AlpakaStyle.iconButton(graphics, this.font, e.caseX, e.matchY, CTRL_H, "Aa", caseHover, true, false)
        }

        label(graphics, "Chat", e, e.chatY)
        AlpakaStyle.toggle(graphics, e.left, e.chatY + (CTRL_H - SWITCH_H) / 2, SWITCH_W, SWITCH_H, if (filter.hide) 1f else 0f)
        graphics.text(this.font, GuiFont.text(HIDE_LABEL), e.left + SWITCH_W + 6, e.chatY + (CTRL_H - 8) / 2, AlpakaStyle.TEXT_SOFT, false)
        if (inside(mouseX, mouseY, e.left, e.chatY, hideW(), CTRL_H)) {
            hoverHint = if (filter.hide) "The message does not show up in chat." else "The message stays in chat."
        }

        label(graphics, "Alert", e, e.alertY)
        if (filter.alert() != Alert.OFF) {
            val sx = messageX(e)
            AlpakaStyle.toggle(graphics, sx, e.alertY + (CTRL_H - SWITCH_H) / 2, SWITCH_W, SWITCH_H, if (filter.showMessage) 1f else 0f)
            if (messageLabelFits(e)) {
                graphics.text(this.font, GuiFont.text(MESSAGE_LABEL), sx + SWITCH_W + 6, e.alertY + (CTRL_H - 8) / 2, AlpakaStyle.TEXT_SOFT, false)
            }
            if (inside(mouseX, mouseY, sx, e.alertY, e.right - sx, CTRL_H)) {
                hoverHint = if (filter.showMessage) "The alert shows the message. Click to show only your own title."
                    else "The alert shows only your own title. Click to show the message too."
            }
        }
        for (alert in Alert.entries) {
            val bx = e.alertX(alert)
            val bw = ALERT_W[alert.ordinal]
            val hover = inside(mouseX, mouseY, bx, e.alertY, bw, CTRL_H)
            AlpakaStyle.button(graphics, this.font, bx, e.alertY, bw, CTRL_H, alert.label, hover,
                if (alert == filter.alert()) ButtonKind.PRIMARY else ButtonKind.PLAIN)
            if (hover) hoverHint = when (alert) {
                Alert.OFF -> "No alert when the message arrives."
                Alert.TITLE -> "Shows up big in the middle of the screen."
                Alert.NOTIFICATION -> "Shows up as a notification, where the others slide in."
            }
        }

        if (filter.alert() == Alert.OFF) return
        label(graphics, "Title", e, e.titleY)
        val placeholder = if (filter.alert() == Alert.TITLE && filter.showMessage) "Only the message" else MessageAlerts.DEFAULT_HEADING
        if (selected) drawField(graphics, Field.TITLE, e.left, e.titleY, e.titleW, CTRL_H, placeholder, mouseX, mouseY)
        else AlpakaStyle.textField(graphics, this.font, e.left, e.titleY, e.titleW, CTRL_H, filter.title(), placeholder, false, false, 0L)
        if (inside(mouseX, mouseY, e.left, e.titleY, e.titleW, CTRL_H)) {
            hoverHint = if (filter.showMessage) "Your own words above the message." else "Your own words, shown without the message."
        }
        drawSpeaker(graphics, e.soundX - 12, e.titleY + (CTRL_H - 7) / 2, AlpakaStyle.TEXT_MUTED)
        AlpakaStyle.selectField(graphics, this.font, e.soundX, e.titleY, SOUND_W, CTRL_H, soundName(filter.sound), selected && picker == Picker.SOUND)
        if (inside(mouseX, mouseY, e.soundX, e.titleY, SOUND_W, CTRL_H)) hoverHint = "The sound that goes with the alert."
        AlpakaStyle.button(graphics, this.font, e.playX, e.titleY, PLAY_W, CTRL_H, "Play",
            inside(mouseX, mouseY, e.playX, e.titleY, PLAY_W, CTRL_H), ButtonKind.PLAIN, filter.sound >= 0)
    }

    private fun label(graphics: GuiGraphicsExtractor, text: String, e: Editor, lineY: Int) =
        AlpakaStyle.groupLabel(graphics, this.font, text, e.labelX, lineY + (CTRL_H - 8) / 2)

    /** One of the fields, with its caret and selection while it is being typed in. */
    private fun drawField(graphics: GuiGraphicsExtractor, field: Field, x: Int, y: Int, w: Int, h: Int, placeholder: String, mouseX: Int, mouseY: Int) =
        AlpakaStyle.textField(graphics, this.font, x, y, w, h, editOf(field), null, placeholder, focus == field,
            inside(mouseX, mouseY, x, y, w, h), caretFrom)

    /** A small box with a word on what the filter does, ending at [right]; returns where it starts. */
    private fun drawTag(graphics: GuiGraphicsExtractor, right: Int, y: Int, text: String, accent: Boolean, sound: Boolean, onOpenRow: Boolean): Int {
        val w = GuiFont.width(this.font, text) + 8 + if (sound) 11 else 0
        val x = right - w
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, TAG_H, 3,
            if (accent) (AlpakaStyle.accent() and 0xFFFFFF) or 0x2E000000 else if (onOpenRow) AlpakaStyle.ROW else AlpakaStyle.ROW_SELECTED)
        val color = if (accent) AlpakaStyle.accent() else AlpakaStyle.TEXT_SOFT
        graphics.text(this.font, GuiFont.text(text), x + 4, y + (TAG_H - 8) / 2, color, false)
        if (sound) drawSpeaker(graphics, x + w - 12, y + (TAG_H - 7) / 2, color)
        return x
    }

    /** A small speaker drawn from rectangles: the menu fonts have no glyph for it. */
    private fun drawSpeaker(graphics: GuiGraphicsExtractor, x: Int, y: Int, color: Int) {
        ModernGuiUtils.drawRect(graphics, x, y + 2, 2, 3, color)
        ModernGuiUtils.drawRect(graphics, x + 2, y + 1, 1, 5, color)
        ModernGuiUtils.drawRect(graphics, x + 3, y, 1, 7, color)
        ModernGuiUtils.drawRect(graphics, x + 5, y + 2, 1, 3, color)
        ModernGuiUtils.drawRect(graphics, x + 7, y + 1, 1, 5, color)
    }

    private fun soundName(sound: Int): String = AlpakaNotifications.SOUND_NAMES.getOrNull(sound) ?: "No Sound"

    // ------------------------------------------------------------------ lists

    private fun pickerNames(which: Picker): List<String> = when (which) {
        Picker.MODE -> Mode.entries.map { it.label }
        Picker.SOUND -> listOf(soundName(CustomMessageFilter.NO_SOUND)) + AlpakaNotifications.SOUND_NAMES
    }

    /** The list's box under its field, or over it where the screen ends: x, y, width, height. */
    private fun pickerBox(f: Frame): IntArray? {
        val which = picker ?: return null
        val e = editor(f) ?: return null
        val names = pickerNames(which)
        val right = if (which == Picker.MODE) e.modeX + ROW_MODE_W else e.soundX + SOUND_W
        val fieldY = if (which == Picker.MODE) e.matchY else e.titleY
        val w = maxOf(right - (if (which == Picker.MODE) e.modeX else e.soundX), names.maxOf { GuiFont.width(this.font, it) } + 2 * PICKER_PAD + 24)
        val h = names.size * AlpakaStyle.ROW_H + 2 * PICKER_PAD
        val below = fieldY + CTRL_H + 2
        val y = if (below + h <= this.height - 2) below else fieldY - 2 - h
        // On the lowest screens it fits neither way and stays on screen, over its field.
        return intArrayOf(right - w, y.coerceIn(2, max(2, this.height - 2 - h)), w, h)
    }

    /** The entry of the open list under the mouse, or -1. */
    private fun pickerEntry(box: IntArray, count: Int, mouseX: Int, mouseY: Int): Int =
        (0 until count).firstOrNull {
            inside(mouseX, mouseY, box[0] + PICKER_PAD, box[1] + PICKER_PAD + it * AlpakaStyle.ROW_H, box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H)
        } ?: -1

    private fun drawPicker(graphics: GuiGraphicsExtractor, f: Frame, mouseX: Int, mouseY: Int) {
        val which = picker ?: return
        val filter = open ?: return
        val box = pickerBox(f) ?: return
        val names = pickerNames(which)
        val current = if (which == Picker.MODE) (filter.mode?.ordinal ?: -1) else filter.sound + 1
        val hovered = pickerEntry(box, names.size, mouseX, mouseY)
        graphics.nextStratum()
        AlpakaStyle.popover(graphics, box[0], box[1], box[2], box[3])
        for ((i, name) in names.withIndex()) {
            AlpakaStyle.choiceEntry(graphics, this.font, box[0] + PICKER_PAD, box[1] + PICKER_PAD + i * AlpakaStyle.ROW_H,
                box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H, name, i == current, i == hovered)
        }
    }

    private fun pick(which: Picker, filter: CustomMessageFilter, index: Int) {
        when (which) {
            Picker.MODE -> {
                filter.mode = Mode.entries[index]
                playPloppSound()
            }
            Picker.SOUND -> {
                filter.sound = index - 1
                // Heard right away; the click would only sit on top of it.
                if (filter.sound >= 0) CustomSoundFeature.playNotificationSound(filter.sound) else playPloppSound()
            }
        }
        AlpakaConfig.save()
    }

    // --------------------------------------------------------------- open row

    private fun editOf(field: Field): EditableText = when (field) {
        Field.NEW -> input
        Field.MATCH -> matchEdit
        Field.TITLE -> titleEdit
    }

    private fun open(filter: CustomMessageFilter) {
        close()
        open = filter
        revealOpen = true
        matchBefore = filter.text ?: ""
        matchEdit.setText(matchBefore)
        titleEdit.setText(filter.title())
    }

    private fun close() {
        if (focus != Field.NEW) unfocus()
        picker = null
        open = null
    }

    /** Leaves the field being typed in. A filter needs a text, so an emptied one gets its old one back. */
    private fun unfocus() {
        focus?.let { editOf(it).clearSelection() }
        if (focus == Field.MATCH) {
            if (matchEdit.text.isBlank()) {
                matchEdit.setText(matchBefore)
                applyFields()
            }
            matchBefore = matchEdit.text
        }
        if (focus == Field.MATCH || focus == Field.TITLE) AlpakaConfig.save()
        focus = null
    }

    /** The open row's fields count as they are typed. */
    private fun applyFields() {
        val filter = open ?: return
        filter.text = matchEdit.text
        filter.title = titleEdit.text
    }

    private fun focusField(field: Field, x: Int, w: Int, event: MouseButtonEvent) {
        val was = focus == field
        if (!was) unfocus()
        focus = field
        pressedField = field
        caretFrom = System.currentTimeMillis()
        AlpakaStyle.clickTextField(this.font, editOf(field), null, x, w, event.x(), was, event.hasShiftDown())
    }

    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    // Positions shared by drawing and clicking.
    private fun rowY(f: Frame, index: Int): Int {
        var y = f.listY - scrollY.toInt()
        for (i in 0 until min(index, filters.size)) y += rowHeight(filters[i]) + ITEM_GAP
        return y
    }
    private fun hideW() = SWITCH_W + 6 + GuiFont.width(this.font, HIDE_LABEL)
    private fun messageLabelW() = SWITCH_W + 6 + GuiFont.width(this.font, MESSAGE_LABEL)
    /** In the narrowest window only the switch fits beside the alert's buttons; its hint says what it does. */
    private fun messageLabelFits(e: Editor) = e.right - messageLabelW() >= e.alertX(Alert.NOTIFICATION) + ALERT_W.last() + 8
    private fun messageX(e: Editor) = e.right - if (messageLabelFits(e)) messageLabelW() else SWITCH_W
    private fun doneX(f: Frame) = f.winX + f.winW - DONE_W - AlpakaStyle.PAD
    private fun doneY(f: Frame) = f.winY + (AlpakaStyle.HEADER_H - AlpakaStyle.BUTTON_H) / 2
    private fun modeBtnX(f: Frame) = f.listX + f.inputW + 6
    private fun addBtnX(f: Frame) = modeBtnX(f) + MODE_W + 6
    private fun rowDelX(x: Int, w: Int) = x + w - CTRL_H - 3

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mouseX = event.x().toInt()
        val mouseY = event.y().toInt()
        val f = frame()

        picker?.let { which ->
            // A click beside the open list only closes it.
            val filter = open
            val box = pickerBox(f)
            picker = null
            if (filter != null && box != null) {
                val entry = pickerEntry(box, pickerNames(which).size, mouseX, mouseY)
                if (entry >= 0) pick(which, filter, entry)
            }
            return true
        }

        if (inside(mouseX, mouseY, doneX(f), doneY(f), DONE_W, AlpakaStyle.BUTTON_H)) {
            playPloppSound()
            onClose()
            return true
        }
        if (inside(mouseX, mouseY, f.listX, f.inputY, f.inputW, AlpakaStyle.BUTTON_H)) {
            focusField(Field.NEW, f.listX, f.inputW, event)
            return true
        }
        if (inside(mouseX, mouseY, modeBtnX(f), f.inputY, MODE_W, AlpakaStyle.BUTTON_H)) {
            playPloppSound()
            newMode = newMode.next()
            return true
        }
        if (inside(mouseX, mouseY, addBtnX(f), f.inputY, ADD_W, AlpakaStyle.BUTTON_H)) {
            submit()
            return true
        }
        if (inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH) && clickList(f, mouseX, mouseY, event)) return true

        unfocus()
        return super.mouseClicked(event, isDoubleClick)
    }

    private fun clickList(f: Frame, mouseX: Int, mouseY: Int, event: MouseButtonEvent): Boolean {
        for ((i, filter) in filters.withIndex()) {
            val y = rowY(f, i)
            if (!inside(mouseX, mouseY, f.listX, y, f.listW, rowHeight(filter))) continue
            if (mouseY >= y + ITEM_H) {
                val e = editor(f)
                if (filter === open && e != null) clickEditor(filter, e, mouseX, mouseY, event)
                return true
            }
            when {
                inside(mouseX, mouseY, rowDelX(f.listX, f.listW), y + (ITEM_H - CTRL_H) / 2, CTRL_H, CTRL_H) -> {
                    if (filter === open) close()
                    unfolded.remove(filter)
                    filters.removeAt(i)
                }
                mouseX <= f.listX + 6 + SWITCH_W + 4 -> filter.enabled = !filter.enabled
                filter === open -> close()
                else -> open(filter)
            }
            playPloppSound()
            AlpakaConfig.save()
            return true
        }
        return false
    }

    private fun clickEditor(filter: CustomMessageFilter, e: Editor, mouseX: Int, mouseY: Int, event: MouseButtonEvent) {
        val alerts = filter.alert() != Alert.OFF
        if (inside(mouseX, mouseY, e.left, e.matchY, e.matchW, CTRL_H)) return focusField(Field.MATCH, e.left, e.matchW, event)
        if (alerts && inside(mouseX, mouseY, e.left, e.titleY, e.titleW, CTRL_H)) return focusField(Field.TITLE, e.left, e.titleW, event)
        unfocus()
        if (alerts && inside(mouseX, mouseY, e.playX, e.titleY, PLAY_W, CTRL_H)) {
            if (filter.sound >= 0) CustomSoundFeature.playNotificationSound(filter.sound)
            return
        }
        val chosen = Alert.entries.firstOrNull { inside(mouseX, mouseY, e.alertX(it), e.alertY, ALERT_W[it.ordinal], CTRL_H) }
        when {
            inside(mouseX, mouseY, e.modeX, e.matchY, ROW_MODE_W, CTRL_H) -> picker = Picker.MODE
            alerts && inside(mouseX, mouseY, e.soundX, e.titleY, SOUND_W, CTRL_H) -> picker = Picker.SOUND
            inside(mouseX, mouseY, e.caseX, e.matchY, CTRL_H, CTRL_H) -> filter.ignoreCase = !filter.ignoreCase
            inside(mouseX, mouseY, e.left, e.chatY, hideW(), CTRL_H) -> filter.hide = !filter.hide
            alerts && inside(mouseX, mouseY, messageX(e), e.alertY, e.right - messageX(e), CTRL_H) -> filter.showMessage = !filter.showMessage
            chosen != null -> {
                filter.alert = chosen
                // The row grew or shrank by a line.
                revealOpen = true
            }
            else -> return
        }
        playPloppSound()
        AlpakaConfig.save()
    }

    /** Adds the field's text as a filter and opens it, to choose what it does; it hides until then. */
    private fun submit() {
        val text = input.text.trim()
        if (text.isEmpty()) return
        playPloppSound()
        val filter = CustomMessageFilter(text, newMode)
        filters.add(filter)
        open(filter)
        input.setText("")
        AlpakaConfig.save()
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val field = pressedField ?: return super.mouseDragged(event, deltaX, deltaY)
        val f = frame()
        val e = editor(f)
        val (x, w) = when (field) {
            Field.NEW -> f.listX to f.inputW
            Field.MATCH -> (e ?: return true).left to e.matchW
            Field.TITLE -> (e ?: return true).left to e.titleW
        }
        AlpakaStyle.clickTextField(this.font, editOf(field), null, x, w, event.x(), true, true)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        pressedField = null
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY != 0.0) {
            // An open list stays where its field is.
            if (picker != null) return true
            revealOpen = false
            targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val field = focus ?: return super.charTyped(event)
        editOf(field).insert(event.codepoint())
        typed(field)
        return true
    }

    private fun typed(field: Field) {
        if (field != Field.NEW) applyFields()
        caretFrom = System.currentTimeMillis()
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val field = focus
        when (event.key()) {
            InputConstants.KEY_ESCAPE -> {
                // Esc closes the list, then leaves the field, then closes the row, and only then the screen.
                when {
                    picker != null -> picker = null
                    field != null -> unfocus()
                    open != null -> close()
                    else -> return super.keyPressed(event)
                }
                return true
            }
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> if (field != null) {
                if (field == Field.NEW) submit() else unfocus()
                return true
            }
        }
        if (field != null && editOf(field).keyPressed(event)) {
            typed(field)
            return true
        }
        return super.keyPressed(event)
    }

    // --------------------------------------------------------------- dev only

    /** For the screenshot tour: the filter at this place opened, as a click on its row does. */
    fun devOpen(index: Int): MessageFilterScreen {
        open(filters[index])
        return this
    }

    /** For the screenshot tour: the open row's sound list. */
    fun devPickSound() {
        picker = Picker.SOUND
    }

    companion object {
        private const val WIN_W = 520
        private const val WIN_H = 320
        private const val MIN_W = 320
        private const val MIN_H = 200
        /** Space kept free around the window, as the config screen keeps. */
        private const val MARGIN = 8
        private const val DONE_W = 56
        private const val MODE_W = 76
        private const val ADD_W = 50

        private const val ITEM_H = 24
        private const val ITEM_GAP = 3
        /** One line of the open row, and the controls in it. */
        private const val LINE_H = 22
        private const val CTRL_H = 16
        private const val TAG_H = 12
        private const val ROW_MODE_W = 76
        private const val SOUND_W = 74
        private const val PLAY_W = 36
        /** The alert buttons' widths, in the order of [Alert]. */
        private val ALERT_W = listOf(36, 44, 76)
        private const val SWITCH_W = 20
        private const val SWITCH_H = 11
        private const val PICKER_PAD = 4
        private const val HIDE_LABEL = "Hide From Chat"
        private const val MESSAGE_LABEL = "Show Message"
        private const val UNFOLD_LAMBDA = 14.0f
        /** What stays free under a row scrolled into view, so its edge is clear of the fade there. */
        private const val REVEAL_GAP = 6

        /** Long enough for any chat line Hypixel sends, and for a regex written around one. */
        private const val MAX_TEXT = 512
        /** A title is a few words; a longer one would not fit across the screen. */
        private const val MAX_TITLE = 32
    }
}
