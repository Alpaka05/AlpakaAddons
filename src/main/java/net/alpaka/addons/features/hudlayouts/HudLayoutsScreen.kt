package net.alpaka.addons.features.hudlayouts

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.client.gui.NoticeHost
import net.alpaka.addons.client.gui.TakesTypedText
import net.alpaka.addons.client.hud.HudEditorScreen
import net.alpaka.addons.client.hud.HudElement
import net.alpaka.addons.client.hud.HudRegistry
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.utils.MouseButtons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/**
 * The HUD Layouts window: every layout in the order their rules are checked, and behind each one
 * its name, where it is used, which HUDs it shows, and the way into the HUD editor to place them.
 *
 * Opened from the HUD editor's layout list and from the settings. Drawn with [AlpakaStyle] like
 * the Waypoints menu, whose list-and-detail shape it shares.
 */
class HudLayoutsScreen(private val parent: Screen?) : Screen(GuiFont.text("HUD Layouts")), NoticeHost, TakesTypedText {

    private enum class Kind { HINT, SECTION, LAYOUT, ADD_LAYOUT, NAME, POSITIONS, RULE, ADD_RULE, HUD, DELETE }

    /** One line of the list, positioned relative to the top of the scrolling content. */
    private class Row(val kind: Kind, val index: Int, val y: Int, val height: Int, val text: String = "",
                      val layout: HudLayoutProfile? = null, val element: HudElement? = null)

    /** The layout whose details are shown, or null for the list of layouts. */
    private var detail: HudLayoutProfile? = null

    /** The text field being typed into: the name (-1) or a zone rule (its index); null for none. */
    private var focus: Int? = null
    private var edit: EditableText? = null
    private var clickedFrom: Int? = null
    private var clickShift = false
    private var caretFrom = 0L

    /** The rule whose island list is open, or -1. */
    private var pickerFor = -1
    private var pickerScroll = 0

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L

    private var rows: List<Row> = emptyList()
    private var contentHeight = 0

    /** Where the player is, read once: new rules start out with it, and the island list puts it first. */
    private val place: LayoutPlace = HudLayouts.here(true)
    private var pickedHere: HudLayoutProfile = HudLayouts.pickedHere()

    /** Opens on [layout]'s details, as a new layout does. */
    fun showing(layout: HudLayoutProfile): HudLayoutsScreen {
        detail = layout
        return this
    }

    // ----------------------------------------------------------------- layout

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val listX: Int, val listY: Int, val listW: Int, val listH: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = maxOf(MARGIN / 2, (this.height - winH) / 2)
        val listX = winX + AlpakaStyle.PAD + 4
        val listY = winY + AlpakaStyle.HEADER_H + 2
        val listW = winW - 2 * (AlpakaStyle.PAD + 4)
        val listH = winY + winH - AlpakaStyle.PAD - listY
        return Frame(winX, winY, winW, winH, listX, listY, listW, listH)
    }

    /** The HUDs a layout can hide: all but the chat. */
    private fun hideable(): List<HudElement> = HudRegistry.ELEMENTS.filter { HudLayouts.canHide(it) }

    private fun buildRows() {
        val list = ArrayList<Row>()
        var y = 2
        fun add(kind: Kind, index: Int, h: Int, text: String = "", layout: HudLayoutProfile? = null, element: HudElement? = null) {
            list.add(Row(kind, index, y, h, text, layout, element))
            y += h
        }
        val layout = detail
        if (layout == null) {
            add(Kind.HINT, 0, HINT_H, "The first layout whose rules match where you are is used,")
            add(Kind.HINT, 1, HINT_H + 6, "and the Default layout everywhere else.")
            HudLayouts.all().forEachIndexed { i, it -> add(Kind.LAYOUT, i, ITEM_H, layout = it); y += ITEM_GAP }
            add(Kind.ADD_LAYOUT, 0, ITEM_H)
        } else {
            add(Kind.NAME, 0, ITEM_H, "Name"); y += ITEM_GAP
            add(Kind.POSITIONS, 0, ITEM_H, "Positions and Sizes")
            y += SECTION_GAP
            add(Kind.SECTION, 0, SECTION_H, "Used On")
            if (layout.isDefault) {
                add(Kind.HINT, 0, HINT_H + 4, "Wherever no other layout's rules match.")
            } else {
                if (layout.rules.isEmpty()) add(Kind.HINT, 0, HINT_H + 4, "Nowhere yet: add the islands or zones it is for.")
                for (i in layout.rules.indices) { add(Kind.RULE, i, ITEM_H); y += ITEM_GAP }
                add(Kind.ADD_RULE, 0, ITEM_H)
            }
            y += SECTION_GAP
            add(Kind.SECTION, 0, SECTION_H, "Shown HUDs")
            for (element in hideable()) { add(Kind.HUD, 0, ITEM_H, element.name, element = element); y += ITEM_GAP }
            if (!layout.isDefault) {
                y += SECTION_GAP
                add(Kind.DELETE, 0, ITEM_H)
            }
        }
        y += 4
        rows = list
        contentHeight = y
    }

    // Positions within a row, shared by drawing and clicking.
    private fun delX(rowX: Int, rowW: Int) = rowX + rowW - SMALL_BTN - 3
    private fun openX(rowX: Int, rowW: Int) = delX(rowX, rowW) - SMALL_BTN - 2
    private fun downX(rowX: Int, rowW: Int) = openX(rowX, rowW) - SMALL_BTN - 6
    private fun upX(rowX: Int, rowW: Int) = downX(rowX, rowW) - SMALL_BTN - 1
    private fun controlRight(rowX: Int, rowW: Int) = rowX + rowW - 4
    private fun ruleControlX(rowX: Int) = rowX + RULE_LABEL_W
    private fun ruleControlW(rowX: Int, rowW: Int) = delX(rowX, rowW) - 6 - ruleControlX(rowX)

    private fun rightBtnX(f: Frame) = f.winX + f.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun leftBtnX(f: Frame) = rightBtnX(f) - DUPLICATE_W - 4
    private fun headerBtnY(f: Frame) = AlpakaStyle.headerButtonY(f.winY)

    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    // -------------------------------------------------------------- rendering

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
        // Back from the HUD editor, the layout shown may be another one.
        pickedHere = HudLayouts.pickedHere()
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        detail?.let { if (it !in HudLayouts.all()) detail = null }

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)

        val f = frame()
        val layout = detail
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        val title = if (layout == null) "HUD Layouts"
        else AlpakaStyle.ellipsize(this.font, layout.name, leftBtnX(f) - f.winX - 2 * AlpakaStyle.PAD - 4)
        AlpakaStyle.header(graphics, this.font, title, f.winX, f.winY, f.winW)
        val by = headerBtnY(f)
        if (layout != null) {
            AlpakaStyle.button(graphics, this.font, leftBtnX(f), by, DUPLICATE_W, AlpakaStyle.BUTTON_H, "Duplicate",
                inside(mouseX, mouseY, leftBtnX(f), by, DUPLICATE_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        }
        AlpakaStyle.button(graphics, this.font, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H,
            if (layout == null) "Done" else "Back", inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H),
            ButtonKind.PRIMARY)

        buildRows()
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        val inList = pickerFor < 0 && inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH)
        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        val rowX = f.listX
        val rowW = f.listW
        for (row in rows) {
            val y = f.listY + row.y - scrollY.toInt()
            if (y + row.height < f.listY || y > f.listY + f.listH) continue
            val hovered = inList && inside(mouseX, mouseY, rowX, y, rowW, row.height)
            when (row.kind) {
                Kind.SECTION -> AlpakaStyle.groupLabel(graphics, this.font, row.text, rowX + 4, y + 8)
                Kind.HINT -> graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, row.text, rowW - 8)),
                    rowX + 4, y + 3, AlpakaStyle.TEXT_SOFT, false)
                Kind.LAYOUT -> drawLayoutRow(graphics, row, rowX, y, rowW, mouseX, mouseY, inList, hovered)
                Kind.ADD_LAYOUT -> addButton(graphics, rowX, y, rowW, row.height, "New Layout", hovered)
                Kind.ADD_RULE -> {
                    val half = (rowW - 4) / 2
                    addButton(graphics, rowX, y, half, row.height, "Add Island", inList && inside(mouseX, mouseY, rowX, y, half, row.height))
                    addButton(graphics, rowX + half + 4, y, rowW - half - 4, row.height, "Add Zone",
                        inList && inside(mouseX, mouseY, rowX + half + 4, y, rowW - half - 4, row.height))
                }
                Kind.DELETE -> AlpakaStyle.button(graphics, this.font, rowX, y + 1, rowW, AlpakaStyle.BUTTON_H, "Delete Layout",
                    hovered, ButtonKind.DANGER)
                else -> drawSettingRow(graphics, row, layout ?: continue, rowX, y, rowW, mouseX, mouseY, inList, hovered)
            }
        }
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        if (pickerFor >= 0 && layout != null) drawIslandPicker(graphics, f, layout, mouseX, mouseY)

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun addButton(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, label: String, hovered: Boolean) {
        val accent = ModernGuiUtils.getAccentColor()
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, if (hovered) accent else AlpakaStyle.DIVIDER)
        val color = if (hovered) accent else AlpakaStyle.TEXT_MUTED
        val lw = GuiFont.width(this.font, label)
        val cx = x + w / 2
        AlpakaStyle.plus(graphics, (cx - lw / 2 - 6).toFloat(), y + h / 2f, 3f, color)
        graphics.text(this.font, GuiFont.text(label), cx - lw / 2 + 2, y + (h - 8) / 2, color, false)
    }

    private fun rowBackground(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, hovered: Boolean) =
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)

    /**
     * A layout in the list: the one shown right now marked with a dot and its name in the accent,
     * as the settings' sidebar marks its page; "Here" on the one the rules pick where the player
     * is; where it is used; and its buttons. The Default layout stays last and cannot be moved.
     */
    private fun drawLayoutRow(graphics: GuiGraphicsExtractor, row: Row, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int,
                              inList: Boolean, hovered: Boolean) {
        val layout = row.layout ?: return
        rowBackground(graphics, x, y, w, row.height, hovered)
        val shown = layout === HudLayouts.shown
        val color = if (shown) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT
        val textY = y + (row.height - 8) / 2
        if (shown) ModernGuiUtils.drawRoundedRect(graphics, x + 6, y + row.height / 2 - 1, 2, 2, 1, color)

        val btnY = y + (row.height - SMALL_BTN) / 2
        val buttonsX = if (layout.isDefault) openX(x, w) else upX(x, w)
        val nameX = x + 12
        val room = buttonsX - 8 - nameX
        val here = layout === pickedHere
        val hereW = if (here) GuiFont.width(this.font, "Here") + 8 else 0
        val name = AlpakaStyle.ellipsize(this.font, layout.name, min(room - hereW, room * 3 / 5))
        graphics.text(this.font, GuiFont.text(name), nameX, textY, color, false)
        var afterName = nameX + GuiFont.width(this.font, name) + 8
        if (here) {
            graphics.text(this.font, GuiFont.text("Here"), afterName, textY, AlpakaStyle.TEXT_MUTED, false)
            afterName += hereW
        }
        val summary = AlpakaStyle.ellipsize(this.font, layout.rulesSummary(), buttonsX - 8 - afterName)
        if (summary.length >= 4) {
            graphics.text(this.font, GuiFont.text(summary), buttonsX - 8 - GuiFont.width(this.font, summary), textY,
                AlpakaStyle.TEXT_MUTED, false)
        }

        if (!layout.isDefault) {
            val index = HudLayouts.all().indexOf(layout)
            val last = HudLayouts.all().size - 2
            arrowButton(graphics, upX(x, w), btnY, true, inList && inside(mouseX, mouseY, upX(x, w), btnY, SMALL_BTN, SMALL_BTN), index > 0)
            arrowButton(graphics, downX(x, w), btnY, false, inList && inside(mouseX, mouseY, downX(x, w), btnY, SMALL_BTN, SMALL_BTN), index < last)
            AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, inList && inside(mouseX, mouseY, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
        }
        AlpakaStyle.chevronButton(graphics, openX(x, w), btnY, SMALL_BTN, false,
            inList && inside(mouseX, mouseY, openX(x, w), btnY, SMALL_BTN, SMALL_BTN), true)
    }

    /** Moves a layout up or down the order: the menu's side chevron, turned to point that way. */
    private fun arrowButton(graphics: GuiGraphicsExtractor, x: Int, y: Int, up: Boolean, hover: Boolean, enabled: Boolean) {
        if (hover && enabled) ModernGuiUtils.drawRoundedRect(graphics, x, y, SMALL_BTN, SMALL_BTN, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.ROW_SELECTED)
        val color = if (!enabled) AlpakaStyle.DIVIDER else if (hover) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT_MUTED
        val cx = x + SMALL_BTN / 2
        val cy = y + SMALL_BTN / 2
        graphics.pose().pushMatrix()
        graphics.pose().rotateAbout((if (up) -PI / 2 else PI / 2).toFloat(), cx.toFloat(), cy.toFloat())
        AlpakaStyle.sideChevron(graphics, cx, cy, false, color)
        graphics.pose().popMatrix()
    }

    private fun drawSettingRow(graphics: GuiGraphicsExtractor, row: Row, layout: HudLayoutProfile, x: Int, y: Int, w: Int,
                               mouseX: Int, mouseY: Int, inList: Boolean, hovered: Boolean) {
        rowBackground(graphics, x, y, w, row.height, hovered)
        val textY = y + (row.height - 8) / 2
        val right = controlRight(x, w)
        val fieldY = y + (row.height - FIELD_H) / 2
        when (row.kind) {
            Kind.NAME -> {
                graphics.text(this.font, GuiFont.text(row.text), x + 6, textY, AlpakaStyle.TEXT, false)
                if (layout.isDefault) {
                    // The fallback keeps its name, so it is always clear which one that is.
                    val text = "Default"
                    graphics.text(this.font, GuiFont.text(text), right - GuiFont.width(this.font, text) - 5, textY, AlpakaStyle.TEXT_MUTED, false)
                } else {
                    drawField(graphics, right - CONTROL_W, fieldY, CONTROL_W, layout.name, "Name", NAME_FIELD,
                        inList && inside(mouseX, mouseY, right - CONTROL_W, fieldY, CONTROL_W, FIELD_H))
                }
            }
            Kind.POSITIONS -> {
                graphics.text(this.font, GuiFont.text(row.text), x + 6, textY, AlpakaStyle.TEXT, false)
                val by = y + (row.height - AlpakaStyle.BUTTON_H) / 2
                AlpakaStyle.button(graphics, this.font, right - CONTROL_W, by, CONTROL_W, AlpakaStyle.BUTTON_H, "Edit in HUD Editor",
                    inList && inside(mouseX, mouseY, right - CONTROL_W, by, CONTROL_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
            }
            Kind.RULE -> {
                val rule = layout.rules.getOrNull(row.index) ?: return
                graphics.text(this.font, GuiFont.text(rule.kind.label), x + 6, textY, AlpakaStyle.TEXT_SOFT, false)
                val cx = ruleControlX(x)
                val cw = ruleControlW(x, w)
                if (rule.kind == LayoutRule.Kind.ISLAND) {
                    AlpakaStyle.selectField(graphics, this.font, cx, fieldY, cw, FIELD_H, islandLabel(rule.value), pickerFor == row.index)
                } else {
                    drawField(graphics, cx, fieldY, cw, rule.value, "Part of the zone's name, like Plot", row.index,
                        inList && inside(mouseX, mouseY, cx, fieldY, cw, FIELD_H))
                }
                val btnY = y + (row.height - SMALL_BTN) / 2
                AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, inList && inside(mouseX, mouseY, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
            }
            Kind.HUD -> {
                val element = row.element ?: return
                graphics.text(this.font, GuiFont.text(row.text), x + 6, textY, AlpakaStyle.TEXT, false)
                val note = if (element.isFeatureEnabled) "" else "Feature Off"
                if (note.isNotEmpty()) {
                    graphics.text(this.font, GuiFont.text(note), right - TOGGLE_W - 8 - GuiFont.width(this.font, note), textY,
                        AlpakaStyle.TEXT_MUTED, false)
                }
                AlpakaStyle.toggle(graphics, right - TOGGLE_W, y + (row.height - TOGGLE_H) / 2, TOGGLE_W, TOGGLE_H,
                    if (element.id in layout.hidden) 0f else 1f)
            }
            else -> {}
        }
    }

    /** A text field: the caret and selection while it is edited. */
    private fun drawField(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, text: String, placeholder: String,
                          cell: Int, hover: Boolean) {
        val e = edit
        if (focus == cell && e != null) AlpakaStyle.textField(graphics, this.font, x, y, w, FIELD_H, e, null, placeholder, true, hover, caretFrom)
        else AlpakaStyle.textField(graphics, this.font, x, y, w, FIELD_H, text, placeholder, false, hover, caretFrom)
    }

    // ---------------------------------------------------------- island picker

    private fun islandLabel(island: String) = if (island == place.island) "$island (Here)" else island

    /** The island the player is on first, then every island, and one the rule has that the list does not know. */
    private fun islandChoices(current: String): List<String> {
        val list = ArrayList<String>()
        place.island?.let { list.add(it) }
        for (name in Islands.names) if (name !in list) list.add(name)
        if (current.isNotEmpty() && current !in list) list.add(current)
        return list
    }

    private fun ruleRowY(f: Frame, index: Int): Int {
        val row = rows.firstOrNull { it.kind == Kind.RULE && it.index == index } ?: return f.listY
        return f.listY + row.y - scrollY.toInt()
    }

    /** The open list's box, under its field and as tall as the window leaves room for. */
    private fun pickerBox(f: Frame, layout: HudLayoutProfile): IntArray {
        val rule = layout.rules.getOrNull(pickerFor)
        val choices = islandChoices(rule?.value ?: "").size
        val below = ruleRowY(f, pickerFor) + ITEM_H
        val room = f.winY + f.winH - AlpakaStyle.PAD - below - 2 * PICKER_PAD
        val visible = choices.coerceAtMost(max(3, room / AlpakaStyle.ROW_H))
        val x = ruleControlX(f.listX)
        return intArrayOf(x, below, ruleControlW(f.listX, f.listW), visible * AlpakaStyle.ROW_H + 2 * PICKER_PAD)
    }

    private fun drawIslandPicker(graphics: GuiGraphicsExtractor, f: Frame, layout: HudLayoutProfile, mouseX: Int, mouseY: Int) {
        val rule = layout.rules.getOrNull(pickerFor) ?: return
        graphics.nextStratum()
        val box = pickerBox(f, layout)
        val choices = islandChoices(rule.value)
        val visible = (box[3] - 2 * PICKER_PAD) / AlpakaStyle.ROW_H
        pickerScroll = pickerScroll.coerceIn(0, max(0, choices.size - visible))
        AlpakaStyle.popover(graphics, box[0], box[1], box[2], box[3])
        graphics.enableScissor(box[0], box[1] + PICKER_PAD, box[0] + box[2], box[1] + box[3] - PICKER_PAD)
        for (i in 0 until visible) {
            val choice = choices.getOrNull(pickerScroll + i) ?: break
            val y = box[1] + PICKER_PAD + i * AlpakaStyle.ROW_H
            val hover = inside(mouseX, mouseY, box[0] + PICKER_PAD, y, box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H)
            AlpakaStyle.choiceEntry(graphics, this.font, box[0] + PICKER_PAD, y, box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H,
                islandLabel(choice), choice == rule.value, hover)
        }
        AlpakaStyle.scrollFades(graphics, box[0] + 1, box[1] + PICKER_PAD, box[2] - 2, visible * AlpakaStyle.ROW_H,
            pickerScroll > 0, pickerScroll + visible < choices.size)
        graphics.disableScissor()
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mouseX = event.x().toInt()
        val mouseY = event.y().toInt()
        val f = frame()
        val layout = detail

        if (pickerFor >= 0 && layout != null) {
            val box = pickerBox(f, layout)
            val rule = layout.rules.getOrNull(pickerFor)
            pickerFor = -1
            if (rule != null && inside(mouseX, mouseY, box[0], box[1], box[2], box[3])) {
                val index = pickerScroll + (mouseY - box[1] - PICKER_PAD) / AlpakaStyle.ROW_H
                islandChoices(rule.value).getOrNull(index)?.takeIf { mouseY >= box[1] + PICKER_PAD }?.let {
                    AlpakaStyle.click()
                    rule.value = it
                    HudLayouts.rulesChanged()
                }
            }
            // A click beside the list only closes it.
            return true
        }

        val by = headerBtnY(f)
        if (inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            if (layout == null) onClose() else showList()
            return true
        }
        if (layout != null && inside(mouseX, mouseY, leftBtnX(f), by, DUPLICATE_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            endEditing()
            val copy = HudLayouts.duplicate(layout)
            AlpakaNotifications.send("Layout Duplicated", "${copy.name}: ${layout.name}'s positions, without its rules")
            showDetail(copy)
            return true
        }

        clickedFrom = focus
        clickShift = event.hasShiftDown()
        endEditing()
        if (!inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH)) return super.mouseClicked(event, isDoubleClick)

        val rowX = f.listX
        val rowW = f.listW
        for (row in rows) {
            val y = f.listY + row.y - scrollY.toInt()
            if (!inside(mouseX, mouseY, rowX, y, rowW, row.height)) continue
            val fieldY = y + (row.height - FIELD_H) / 2
            val btnY = y + (row.height - SMALL_BTN) / 2
            when (row.kind) {
                Kind.LAYOUT -> clickLayoutRow(row, rowX, rowW, btnY, mouseX, mouseY)
                Kind.ADD_LAYOUT -> {
                    AlpakaStyle.click()
                    showDetail(HudLayouts.create())
                }
                Kind.NAME -> if (layout != null && !layout.isDefault
                    && inside(mouseX, mouseY, controlRight(rowX, rowW) - CONTROL_W, fieldY, CONTROL_W, FIELD_H)) {
                    focus(NAME_FIELD, controlRight(rowX, rowW) - CONTROL_W, CONTROL_W, event.x())
                }
                Kind.POSITIONS -> if (layout != null && mouseX >= controlRight(rowX, rowW) - CONTROL_W) {
                    AlpakaStyle.click()
                    editPositions(layout)
                }
                Kind.RULE -> if (layout != null) clickRuleRow(layout, row, rowX, rowW, fieldY, btnY, mouseX, mouseY, event.x())
                Kind.ADD_RULE -> if (layout != null) {
                    AlpakaStyle.click()
                    addRule(layout, if (mouseX >= rowX + (rowW - 4) / 2 + 2) LayoutRule.Kind.ZONE else LayoutRule.Kind.ISLAND)
                }
                Kind.HUD -> if (layout != null && row.element != null) {
                    AlpakaStyle.click()
                    HudLayouts.setHidden(layout, row.element.id, row.element.id !in layout.hidden)
                }
                Kind.DELETE -> if (layout != null) {
                    AlpakaStyle.click()
                    delete(layout)
                }
                else -> {}
            }
            return true
        }
        return true
    }

    private fun clickLayoutRow(row: Row, rowX: Int, rowW: Int, btnY: Int, mouseX: Int, mouseY: Int) {
        val layout = row.layout ?: return
        fun hit(x: Int) = inside(mouseX, mouseY, x, btnY, SMALL_BTN, SMALL_BTN)
        when {
            !layout.isDefault && hit(delX(rowX, rowW)) -> {
                AlpakaStyle.click()
                delete(layout)
            }
            !layout.isDefault && hit(upX(rowX, rowW)) -> {
                AlpakaStyle.click()
                HudLayouts.move(layout, -1)
            }
            !layout.isDefault && hit(downX(rowX, rowW)) -> {
                AlpakaStyle.click()
                HudLayouts.move(layout, 1)
            }
            // The arrows' gaps and edges do nothing, so a near miss does not open the layout.
            !layout.isDefault && mouseX >= upX(rowX, rowW) - 2 && mouseX < openX(rowX, rowW) -> {}
            else -> {
                AlpakaStyle.click()
                showDetail(layout)
            }
        }
    }

    private fun clickRuleRow(layout: HudLayoutProfile, row: Row, rowX: Int, rowW: Int, fieldY: Int, btnY: Int,
                             mouseX: Int, mouseY: Int, exactX: Double) {
        val rule = layout.rules.getOrNull(row.index) ?: return
        val cx = ruleControlX(rowX)
        val cw = ruleControlW(rowX, rowW)
        when {
            inside(mouseX, mouseY, delX(rowX, rowW), btnY, SMALL_BTN, SMALL_BTN) -> {
                AlpakaStyle.click()
                layout.rules.removeAt(row.index)
                HudLayouts.rulesChanged()
            }
            inside(mouseX, mouseY, cx, fieldY, cw, FIELD_H) -> if (rule.kind == LayoutRule.Kind.ISLAND) {
                AlpakaStyle.click()
                pickerFor = row.index
                pickerScroll = 0
            } else {
                focus(row.index, cx, cw, exactX)
            }
        }
    }

    /**
     * A new rule, filled in with where the player is when that is not a rule of this layout yet:
     * making a layout for the island one stands on takes one click. A zone rule with nothing to
     * fill in opens its field for typing.
     */
    private fun addRule(layout: HudLayoutProfile, kind: LayoutRule.Kind) {
        val here = if (kind == LayoutRule.Kind.ISLAND) place.island else place.zone
        val fresh = here?.takeIf { value -> layout.rules.none { it.kind == kind && it.value.equals(value, ignoreCase = true) } }
        val rule = LayoutRule(kind, fresh ?: if (kind == LayoutRule.Kind.ISLAND) Islands.names.first() else "")
        layout.rules.add(rule)
        HudLayouts.rulesChanged()
        val index = layout.rules.size - 1
        when {
            kind == LayoutRule.Kind.ISLAND && fresh == null -> {
                pickerFor = index
                pickerScroll = 0
            }
            kind == LayoutRule.Kind.ZONE -> {
                clickedFrom = null
                focus(index)
            }
        }
        // Down to the new rule, where the eye goes next.
        targetScrollY = max(targetScrollY, (rows.firstOrNull { it.kind == Kind.ADD_RULE }?.y ?: 0) - frame().listH / 2.0)
    }

    /** The layout in the HUD editor: the one this window came from, or a new one that returns here. */
    private fun editPositions(layout: HudLayoutProfile) {
        endEditing()
        HudLayouts.show(layout, AlpakaConfig.instance.hudLayoutsAnimate)
        val editor = parent as? HudEditorScreen
        this.minecraft?.gui?.setScreen(editor ?: HudEditorScreen(this))
    }

    private fun delete(layout: HudLayoutProfile) {
        endEditing()
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete ${layout.name}",
            "Its positions, sizes, hidden HUDs and rules are deleted with it. Where it was used, the next matching layout or Default takes over. This cannot be undone.",
            "Delete", true) {
            HudLayouts.delete(layout)
            if (detail === layout) showList()
        })
    }

    private fun showDetail(layout: HudLayoutProfile) {
        endEditing()
        pickerFor = -1
        detail = layout
        scrollY = 0.0
        targetScrollY = 0.0
    }

    private fun showList() {
        endEditing()
        pickerFor = -1
        // A zone rule left empty matches nothing; it goes rather than sit there as a blank row.
        detail?.let { layout -> if (layout.rules.removeIf { it.value.isEmpty() }) HudLayouts.rulesChanged() }
        detail = null
        scrollY = 0.0
        targetScrollY = 0.0
    }

    /**
     * Starts editing a field, or moves the caret of the one being edited to the click at [mouseX]
     * (Shift selects up to it). Without a click the caret starts at the end.
     */
    private fun focus(cell: Int, fieldX: Int = 0, fieldW: Int = 0, mouseX: Double = Double.NaN) {
        caretFrom = System.currentTimeMillis()
        val wasEditing = edit != null && clickedFrom == cell
        focus = cell
        if (!wasEditing) {
            val max = if (cell == NAME_FIELD) HudLayoutProfile.MAX_NAME else MAX_ZONE
            edit = EditableText(max)
                .filter { it >= 32 && it != 127 && it != '§'.code }
                .also { it.setText(cellText(cell) ?: "") }
        }
        if (!mouseX.isNaN()) AlpakaStyle.clickTextField(this.font, edit, null, fieldX, fieldW, mouseX, wasEditing, clickShift)
    }

    private fun cellText(cell: Int): String? {
        val layout = detail ?: return null
        return if (cell == NAME_FIELD) layout.name else layout.rules.getOrNull(cell)?.value
    }

    /** Ends typing: a new name is taken (made unique) or, if nothing is left of it, the old one stays. */
    private fun endEditing() {
        val cell = focus ?: return
        focus = null
        val layout = detail ?: return
        val text = edit?.text ?: return
        if (cell == NAME_FIELD) {
            HudLayouts.rename(layout, text)
        } else {
            layout.rules.getOrNull(cell)?.let {
                it.value = text
                HudLayouts.rulesChanged()
            }
        }
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (focus != null) {
            edit?.insert(event.codepoint())
            caretFrom = System.currentTimeMillis()
            return true
        }
        return super.charTyped(event)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (pickerFor >= 0) {
            if (event.key() == InputConstants.KEY_ESCAPE) pickerFor = -1
            return true
        }
        if (focus != null) {
            val e = edit
            if (e != null && e.keyPressed(event)) {
                caretFrom = System.currentTimeMillis()
                return true
            }
            when (event.key()) {
                InputConstants.KEY_TAB, InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_ESCAPE -> endEditing()
            }
            return true
        }
        // Escape leaves a layout for the list before it leaves the window.
        if (event.key() == InputConstants.KEY_ESCAPE && detail != null) {
            showList()
            return true
        }
        return super.keyPressed(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (pickerFor >= 0) {
            pickerScroll -= if (scrollY > 0) 1 else -1
            return true
        }
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        showList()
        this.minecraft?.gui?.setScreen(this.parent)
    }

    override fun removed() {
        endEditing()
        super.removed()
    }

    // ------------------------------------------------------- screenshot tour

    /**
     * For the screenshot tour, which clicks as a player would: the middle of a control. [row] is
     * "layout", "rule", "hud", "add", "addrule", "name" or "positions", [index] its place among rows
     * of that kind, [part] the control in it.
     */
    fun devPoint(row: String, index: Int, part: String): IntArray {
        buildRows()
        val f = frame()
        val kind = when (row) {
            "add" -> Kind.ADD_LAYOUT
            "addrule" -> Kind.ADD_RULE
            else -> Kind.valueOf(row.uppercase())
        }
        val found = rows.filter { it.kind == kind }.getOrNull(index) ?: return intArrayOf(0, 0)
        val x = f.listX
        val w = f.listW
        val y = f.listY + found.y - scrollY.toInt() + found.height / 2
        val px = when (part) {
            "up" -> upX(x, w) + SMALL_BTN / 2
            "down" -> downX(x, w) + SMALL_BTN / 2
            "open" -> openX(x, w) + SMALL_BTN / 2
            "delete" -> delX(x, w) + SMALL_BTN / 2
            "field" -> if (kind == Kind.RULE) ruleControlX(x) + 20 else controlRight(x, w) - CONTROL_W / 2
            "left" -> x + w / 4
            "right" -> x + 3 * w / 4
            else -> controlRight(x, w) - 10
        }
        return intArrayOf(px, y)
    }

    /** For the screenshot tour: the island list of rule [index], open. */
    fun devOpenIslandPicker(index: Int): HudLayoutsScreen {
        pickerFor = index
        return this
    }

    companion object {
        private const val WIN_W = 400
        private const val WIN_H = 300
        private const val MIN_W = 300
        private const val MIN_H = 180
        /** Space kept free around the window, as the config screen keeps. */
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44
        private const val DUPLICATE_W = 58

        private const val SECTION_H = 19
        private const val HINT_H = 13
        private const val SECTION_GAP = 4
        private const val ITEM_H = 20
        private const val ITEM_GAP = 3
        private const val FIELD_H = 16
        private const val SMALL_BTN = 14
        private const val TOGGLE_W = 20
        private const val TOGGLE_H = 10
        private const val CONTROL_W = 150
        private const val RULE_LABEL_W = 44
        private const val PICKER_PAD = 4
        private const val MAX_ZONE = 32

        /** The name field's cell; rules use their index. */
        private const val NAME_FIELD = -1
    }
}
