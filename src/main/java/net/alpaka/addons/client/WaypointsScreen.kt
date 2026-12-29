package net.alpaka.addons.client

import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.features.notification.AlpakaNotifications
import net.alpaka.addons.features.waypoints.Islands
import net.alpaka.addons.features.waypoints.Routes
import net.alpaka.addons.features.waypoints.Waypoint
import net.alpaka.addons.features.waypoints.WaypointFormats
import net.alpaka.addons.features.waypoints.WaypointGroup
import net.alpaka.addons.features.waypoints.WaypointStore
import net.alpaka.addons.features.waypoints.WaypointsFeature
import net.alpaka.addons.utils.MouseButtons
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The Waypoints menu: every group of waypoints, listed by island with the one the player is on
 * first, and behind each group its waypoints.
 *
 * A group is switched on and off, renamed, recolored and deleted in the list; opening it shows its
 * island, whether it is a route, and its waypoints with their coordinates, all edited in place.
 * The grip at the left of a waypoint drags it to another place, which is how a route's stops are
 * put in a new order.
 * Import reads what Coleweight, Skytils or SoopyV2 put on the clipboard. Drawn with [AlpakaStyle],
 * like the Command Shortcuts editor.
 */
class WaypointsScreen(private val parent: Screen?) : Screen(GuiFont.text("Waypoints")),
    net.alpaka.addons.client.gui.NoticeHost, net.alpaka.addons.client.gui.TakesTypedText {

    private enum class Kind { SECTION, HINT, GROUP, ADD_GROUP, NAME, ISLAND, ROUTE, COLOR, TARGET, POINT, ADD_POINT }

    /** One line of the list, positioned relative to the top of the scrolling content. */
    private class Row(val kind: Kind, val index: Int, val y: Int, val height: Int, val text: String = "",
                      val group: WaypointGroup? = null)

    /** The cell being typed into: a row, and for a waypoint its column (name, x, y, z). */
    private data class Cell(val kind: Kind, val index: Int, val column: Int)

    /** The group whose waypoints are shown, or null for the list of groups. */
    private var detail: WaypointGroup? = null

    private var focus: Cell? = null
    /** The text, caret and selection of the focused cell while it is edited; written back on every change. */
    private var edit: EditableText? = null
    private var clickedFrom: Cell? = null
    private var clickShift = false
    /** Whether something was typed since the last save; names are not written to disk letter by letter. */
    private var dirty = false

    private var islandPickerOpen = false
    private var pickerScroll = 0

    // Dragging a waypoint by its grip. A press on the grip arms it; it becomes a drag once the mouse
    // has moved a little, so a plain click on the grip moves nothing.
    /** The waypoint pressed on, by its place in the group, or -1. */
    private var pressIndex = -1
    private var pressX = 0.0
    private var pressY = 0.0
    private var dragging = false
    private var dragGrabOffsetY = 0
    /** Where the dragged waypoint would land: its place in the list without it. */
    private var dropIndex = -1

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L
    private var caretFrom = 0L

    private var rows: List<Row> = emptyList()
    private var contentHeight = 0
    private val here: String = WaypointsFeature.currentIsland()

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

    /** The islands that have groups, the player's own first, then the groups shown everywhere. */
    private fun sections(): List<String> {
        val islands = WaypointStore.groups.map { it.island }.distinct()
        val rest = islands.filter { it != here && it != Islands.EVERYWHERE }.sortedBy { it.lowercase() }
        return (listOf(here, Islands.EVERYWHERE).distinct().filter { it in islands }) + rest
    }

    private fun sectionTitle(island: String) = when {
        island == Islands.EVERYWHERE -> "Every Island"
        island == here -> "$island (Here)"
        else -> island
    }

    private fun buildRows() {
        val list = ArrayList<Row>()
        var y = 2
        fun add(kind: Kind, index: Int, h: Int, text: String = "", group: WaypointGroup? = null) {
            list.add(Row(kind, index, y, h, text, group))
            y += h
        }
        val group = detail
        if (group == null) {
            if (WaypointStore.groups.isEmpty()) {
                add(Kind.HINT, 0, HINT_H, "No waypoints yet. Add a group here, or bind the Add Waypoint key")
                add(Kind.HINT, 1, HINT_H + 4, "in the settings and press it in the world.")
            }
            for (island in sections()) {
                add(Kind.SECTION, 0, SECTION_H, sectionTitle(island))
                WaypointStore.groups.forEachIndexed { i, g ->
                    if (g.island == island) { add(Kind.GROUP, i, ITEM_H, group = g); y += ITEM_GAP }
                }
                y += SECTION_GAP
            }
            add(Kind.ADD_GROUP, 0, ITEM_H)
        } else {
            add(Kind.NAME, 0, ITEM_H, "Name"); y += ITEM_GAP
            add(Kind.ISLAND, 0, ITEM_H, "Island"); y += ITEM_GAP
            add(Kind.COLOR, 0, ITEM_H, "Color"); y += ITEM_GAP
            add(Kind.ROUTE, 0, ITEM_H, "Route"); y += ITEM_GAP
            add(Kind.TARGET, 0, ITEM_H, "Add New Waypoints Here")
            y += SECTION_GAP
            add(Kind.SECTION, 0, SECTION_H, if (group.route) "Stops (${group.waypoints.size})" else "Waypoints (${group.waypoints.size})")
            // While a waypoint is dragged it is left out, so the list closes up around it.
            for (i in group.waypoints.indices) {
                if (dragging && i == pressIndex) continue
                add(Kind.POINT, i, ITEM_H); y += ITEM_GAP
            }
            add(Kind.ADD_POINT, 0, ITEM_H)
            // The dragged row's room stays at the end, so a list scrolled to its end does not
            // jump by a row the moment the drag begins.
            if (dragging) y += ITEM_H + ITEM_GAP
        }
        y += 4
        rows = list
        contentHeight = y
    }

    // Positions within a row, shared by drawing and clicking.
    private fun delX(rowX: Int, rowW: Int) = rowX + rowW - SMALL_BTN - 3
    private fun openX(rowX: Int, rowW: Int) = delX(rowX, rowW) - SMALL_BTN - 2
    private fun swatchX(rowX: Int, rowW: Int) = openX(rowX, rowW) - SWATCH_W - 6
    private fun infoRight(rowX: Int, rowW: Int) = swatchX(rowX, rowW) - 6
    private fun groupNameX(rowX: Int) = rowX + 3 + TOGGLE_W + 6
    private fun groupNameW(rowX: Int, rowW: Int) = infoRight(rowX, rowW) - INFO_W - 4 - groupNameX(rowX)

    private fun coordX(rowX: Int, rowW: Int, column: Int): Int {
        val right = delX(rowX, rowW) - 5
        return when (column) {
            3 -> right - COORD_W
            2 -> right - COORD_W - 3 - Y_W
            else -> right - COORD_W - 3 - Y_W - 3 - COORD_W
        }
    }
    private fun coordW(column: Int) = if (column == 2) Y_W else COORD_W
    private fun numberX(rowX: Int) = rowX + GRIP_W
    private fun pointNameX(rowX: Int) = numberX(rowX) + NUMBER_W + 3
    private fun pointNameW(rowX: Int, rowW: Int) = coordX(rowX, rowW, 1) - 3 - pointNameX(rowX)

    private fun controlRight(rowX: Int, rowW: Int) = rowX + rowW - 4

    private fun rightBtnX(f: Frame) = f.winX + f.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun leftBtnX(f: Frame) = rightBtnX(f) - HEADER_BTN_W - 4
    private fun headerBtnY(f: Frame) = AlpakaStyle.headerButtonY(f.winY)

    private fun inside(mx: Int, my: Int, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx.toDouble(), my.toDouble(), x, y, w, h)

    private fun playPloppSound() = AlpakaStyle.click()

    // -------------------------------------------------------------- rendering

    override fun init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor) {
        val mouseX = graphics.mouseX()
        val mouseY = graphics.mouseY()
        val now = System.currentTimeMillis()
        val deltaSec = min(0.1f, (now - lastFrameMs) / 1000f)
        lastFrameMs = now
        // A group deleted from under the detail view, by a command while the menu was closed over.
        detail?.let { if (it !in WaypointStore.groups) detail = null }

        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)

        val f = frame()
        val group = detail
        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        val title = if (group == null) "Waypoints"
        else AlpakaStyle.ellipsize(this.font, group.name.ifEmpty { "Unnamed Group" }, leftBtnX(f) - f.winX - 2 * AlpakaStyle.PAD - 4)
        AlpakaStyle.header(graphics, this.font, title, f.winX, f.winY, f.winW)
        val by = headerBtnY(f)
        AlpakaStyle.button(graphics, this.font, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H,
            if (group == null) "Import" else "Export", inside(mouseX, mouseY, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        AlpakaStyle.button(graphics, this.font, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H,
            if (group == null) "Done" else "Back", inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        if (dragging && (group == null || pressIndex !in group.waypoints.indices)) endDrag()
        buildRows()
        maxScrollY = max(0.0, (contentHeight - f.listH).toDouble())
        if (dragging) {
            autoScroll(f, mouseY, deltaSec)
            updateDropTarget(f, mouseY)
        }
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        val inList = !islandPickerOpen && !dragging && inside(mouseX, mouseY, f.listX, f.listY, f.listW, f.listH)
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
                Kind.GROUP -> drawGroupRow(graphics, row, rowX, y, rowW, mouseX, mouseY, inList, hovered)
                Kind.POINT -> drawPointRow(graphics, row, rowX, y, rowW, mouseX, mouseY, inList, hovered)
                Kind.ADD_GROUP -> {
                    val half = (rowW - 4) / 2
                    addButton(graphics, rowX, y, half, row.height, "New Group", inList && inside(mouseX, mouseY, rowX, y, half, row.height))
                    addButton(graphics, rowX + half + 4, y, rowW - half - 4, row.height, "New Route",
                        inList && inside(mouseX, mouseY, rowX + half + 4, y, rowW - half - 4, row.height))
                }
                Kind.ADD_POINT -> addButton(graphics, rowX, y, rowW, row.height,
                    if (this.minecraft?.player != null) (if (group?.route == true) "Add Stop Here" else "Add Waypoint Here") else "Add Waypoint", hovered)
                else -> drawSettingRow(graphics, row, group ?: continue, rowX, y, rowW, mouseX, mouseY, inList, hovered)
            }
        }
        // Where the dragged waypoint would go: an accent line between the rows.
        if (dragging) {
            val markerY = dropMarkerY()
            if (markerY >= 0) ModernGuiUtils.drawRoundedRect(graphics, rowX + 4, f.listY + markerY - scrollY.toInt(), rowW - 8, 2, 1,
                ModernGuiUtils.getAccentColor())
        }
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        if (dragging && group != null) drawDragged(graphics, f, group, mouseY)
        if (islandPickerOpen && group != null) drawIslandPicker(graphics, f, group, mouseX, mouseY)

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

    private fun info(group: WaypointGroup): String {
        val n = group.waypoints.size
        return if (group.route) "Route, $n ${if (n == 1) "Stop" else "Stops"}" else "$n ${if (n == 1) "Waypoint" else "Waypoints"}"
    }

    private fun drawGroupRow(graphics: GuiGraphicsExtractor, row: Row, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int,
                             inList: Boolean, hovered: Boolean) {
        val group = row.group ?: return
        rowBackground(graphics, x, y, w, row.height, hovered)
        AlpakaStyle.toggle(graphics, x + 5, y + (row.height - TOGGLE_H) / 2, TOGGLE_W, TOGGLE_H, if (group.enabled) 1f else 0f)

        val fieldY = y + (row.height - FIELD_H) / 2
        val nameX = groupNameX(x)
        val nameW = groupNameW(x, w)
        drawField(graphics, nameX, fieldY, nameW, group.name, "Name", Cell(Kind.GROUP, row.index, 0),
            inList && inside(mouseX, mouseY, nameX, fieldY, nameW, FIELD_H))

        val text = AlpakaStyle.ellipsize(this.font, info(group), INFO_W)
        graphics.text(this.font, GuiFont.text(text), infoRight(x, w) - GuiFont.width(this.font, text), y + (row.height - 8) / 2,
            if (WaypointStore.target === group) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT_SOFT, false)

        AlpakaStyle.swatch(graphics, swatchX(x, w), y + (row.height - SWATCH_H) / 2, SWATCH_W, SWATCH_H, group.color)
        val btnY = y + (row.height - SMALL_BTN) / 2
        AlpakaStyle.chevronButton(graphics, openX(x, w), btnY, SMALL_BTN, false,
            inList && inside(mouseX, mouseY, openX(x, w), btnY, SMALL_BTN, SMALL_BTN), true)
        AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, inList && inside(mouseX, mouseY, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
    }

    private fun drawSettingRow(graphics: GuiGraphicsExtractor, row: Row, group: WaypointGroup, x: Int, y: Int, w: Int,
                               mouseX: Int, mouseY: Int, inList: Boolean, hovered: Boolean) {
        rowBackground(graphics, x, y, w, row.height, hovered)
        graphics.text(this.font, GuiFont.text(row.text), x + 6, y + (row.height - 8) / 2, AlpakaStyle.TEXT, false)
        val right = controlRight(x, w)
        val fieldY = y + (row.height - FIELD_H) / 2
        when (row.kind) {
            Kind.NAME -> drawField(graphics, right - CONTROL_W, fieldY, CONTROL_W, group.name, "Name", Cell(Kind.NAME, 0, 0),
                inList && inside(mouseX, mouseY, right - CONTROL_W, fieldY, CONTROL_W, FIELD_H))
            Kind.ISLAND -> AlpakaStyle.selectField(graphics, this.font, right - CONTROL_W, fieldY, CONTROL_W, FIELD_H,
                islandLabel(group.island), islandPickerOpen)
            Kind.COLOR -> AlpakaStyle.swatch(graphics, right - SWATCH_W - 12, y + (row.height - SWATCH_H) / 2, SWATCH_W + 12, SWATCH_H, group.color)
            Kind.ROUTE -> {
                hintLeftOf(graphics, "Walked in order, only the next stops shown", x, right - TOGGLE_W - 8, y, row)
                AlpakaStyle.toggle(graphics, right - TOGGLE_W, y + (row.height - TOGGLE_H) / 2, TOGGLE_W, TOGGLE_H, if (group.route) 1f else 0f)
            }
            Kind.TARGET -> {
                hintLeftOf(graphics, "For the Add Waypoint key", x, right - TOGGLE_W - 8, y, row)
                AlpakaStyle.toggle(graphics, right - TOGGLE_W, y + (row.height - TOGGLE_H) / 2, TOGGLE_W, TOGGLE_H,
                    if (WaypointStore.target === group) 1f else 0f)
            }
            else -> {}
        }
    }

    /** A soft note between a setting's name and its switch, as far as there is room for it. */
    private fun hintLeftOf(graphics: GuiGraphicsExtractor, text: String, x: Int, right: Int, y: Int, row: Row) {
        val left = x + 6 + GuiFont.width(this.font, row.text) + 10
        val shown = AlpakaStyle.ellipsize(this.font, text, right - left)
        if (shown.length < 8) return
        graphics.text(this.font, GuiFont.text(shown), right - GuiFont.width(this.font, shown), y + (row.height - 8) / 2, AlpakaStyle.TEXT_MUTED, false)
    }

    private fun drawPointRow(graphics: GuiGraphicsExtractor, row: Row, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int,
                             inList: Boolean, hovered: Boolean) {
        val group = detail ?: return
        val waypoint = group.waypoints.getOrNull(row.index) ?: return
        rowBackground(graphics, x, y, w, row.height, hovered)
        if (group.waypoints.size > 1) {
            val onGrip = inList && inside(mouseX, mouseY, x, y, GRIP_W, row.height)
            drawGrip(graphics, x, y, row.height, if (onGrip) AlpakaStyle.TEXT else if (hovered) AlpakaStyle.TEXT_MUTED else AlpakaStyle.DIVIDER)
        }
        // A route's next stop carries the accent; a click on a number makes that stop the next one.
        val next = group.route && Routes.target(group) == row.index
        val number = shownNumber(row.index).toString()
        graphics.text(this.font, GuiFont.text(number), numberX(x) + NUMBER_W - GuiFont.width(this.font, number), y + (row.height - 8) / 2,
            if (next) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT_MUTED, false)

        val fieldY = y + (row.height - FIELD_H) / 2
        drawField(graphics, pointNameX(x), fieldY, pointNameW(x, w), waypoint.name, if (group.route) "Stop ${shownNumber(row.index)}" else "Name",
            Cell(Kind.POINT, row.index, 0), inList && inside(mouseX, mouseY, pointNameX(x), fieldY, pointNameW(x, w), FIELD_H))
        for (column in 1..3) {
            val cx = coordX(x, w, column)
            val value = when (column) { 1 -> waypoint.x; 2 -> waypoint.y; else -> waypoint.z }
            drawField(graphics, cx, fieldY, coordW(column), value.toString(), "xyz"[column - 1].toString(), Cell(Kind.POINT, row.index, column),
                inList && inside(mouseX, mouseY, cx, fieldY, coordW(column), FIELD_H))
        }
        val btnY = y + (row.height - SMALL_BTN) / 2
        AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, inList && inside(mouseX, mouseY, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
    }

    /** Three short lines, the usual sign for "drag here", as the Command Wheel editor has them. */
    private fun drawGrip(graphics: GuiGraphicsExtractor, x: Int, y: Int, h: Int, color: Int) {
        for (k in 0..2) ModernGuiUtils.drawRect(graphics, x + 5, y + h / 2 - 3 + k * 3, 6, 1, color)
    }

    /**
     * The number a waypoint shows: its place in the group, and while one is dragged the place it
     * will have once it is dropped where the marker is, so the numbers already read as they will be.
     */
    private fun shownNumber(index: Int): Int {
        if (!dragging) return index + 1
        val place = if (index > pressIndex) index - 1 else index
        return if (place >= dropIndex) place + 2 else place + 1
    }

    // ------------------------------------------------------------------- drag

    /** The place before the first waypoint row whose middle lies below the mouse. */
    private fun updateDropTarget(f: Frame, mouseY: Int) {
        val contentY = mouseY - f.listY + scrollY.toInt()
        dropIndex = rows.count { it.kind == Kind.POINT && it.y + it.height / 2 < contentY }
    }

    /** The y (relative to the content) of the line that marks [dropIndex], or -1. */
    private fun dropMarkerY(): Int {
        var y = -1
        var seen = 0
        for (row in rows) {
            if (row.kind == Kind.SECTION) y = row.y + row.height - 1
            if (row.kind != Kind.POINT) continue
            if (seen == dropIndex) return row.y - ITEM_GAP / 2 - 1
            seen++
            y = row.y + row.height + ITEM_GAP / 2 - 1
        }
        return y
    }

    /**
     * Held near the top or bottom edge of the list, a drag scrolls it, faster the closer to the
     * edge: a route has a hundred stops and more, far more than the window shows.
     */
    private fun autoScroll(f: Frame, mouseY: Int, deltaSec: Float) {
        val top = f.listY + AUTO_SCROLL_EDGE - mouseY
        val bottom = mouseY - (f.listY + f.listH - AUTO_SCROLL_EDGE)
        val depth = when {
            top > 0 -> -min(top, AUTO_SCROLL_EDGE * 2)
            bottom > 0 -> min(bottom, AUTO_SCROLL_EDGE * 2)
            else -> return
        }
        // Straight to the new place, past the smoothing: eased, the list would only creep along.
        scrollY = (scrollY + depth.toDouble() / AUTO_SCROLL_EDGE * AUTO_SCROLL_SPEED * deltaSec).coerceIn(0.0, maxScrollY)
        targetScrollY = scrollY
    }

    /** The dragged waypoint follows the mouse as a copy of its row, kept within the list. */
    private fun drawDragged(graphics: GuiGraphicsExtractor, f: Frame, group: WaypointGroup, mouseY: Int) {
        val waypoint = group.waypoints.getOrNull(pressIndex) ?: return
        val x = f.listX
        val w = f.listW
        val y = (mouseY - dragGrabOffsetY).coerceIn(f.listY, f.listY + f.listH - ITEM_H)
        val accent = ModernGuiUtils.getAccentColor()
        ModernGuiUtils.drawPanelShadow(graphics, x, y, w, ITEM_H, AlpakaStyle.CARD_RADIUS, 0.8f)
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, ITEM_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.ROW_SELECTED)
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, ITEM_H, AlpakaStyle.CARD_RADIUS, AlpakaStyle.accentDim())
        drawGrip(graphics, x, y, ITEM_H, accent)
        val textY = y + (ITEM_H - 8) / 2
        val number = (dropIndex + 1).toString()
        graphics.text(this.font, GuiFont.text(number), numberX(x) + NUMBER_W - GuiFont.width(this.font, number), textY, accent, false)
        val name = waypoint.name.ifEmpty { if (group.route) "Stop ${dropIndex + 1}" else "" }
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, name, pointNameW(x, w) - 4)),
            pointNameX(x) + 4, textY, if (waypoint.name.isEmpty()) AlpakaStyle.TEXT_MUTED else AlpakaStyle.TEXT, false)
        for (column in 1..3) {
            val value = when (column) { 1 -> waypoint.x; 2 -> waypoint.y; else -> waypoint.z }.toString()
            graphics.text(this.font, GuiFont.text(value), coordX(x, w, column) + 4, textY, AlpakaStyle.TEXT_SOFT, false)
        }
    }

    private fun endDrag() {
        pressIndex = -1
        dragging = false
        dropIndex = -1
    }

    /** A text cell: the caret and selection while it is edited. */
    private fun drawField(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, text: String, placeholder: String,
                          cell: Cell, hover: Boolean) {
        val e = edit
        if (focus == cell && e != null) AlpakaStyle.textField(graphics, this.font, x, y, w, FIELD_H, e, null, placeholder, true, hover, caretFrom)
        else AlpakaStyle.textField(graphics, this.font, x, y, w, FIELD_H, text, placeholder, false, hover, caretFrom)
    }

    // ---------------------------------------------------------- island picker

    private fun islandLabel(island: String) = when {
        island == Islands.EVERYWHERE -> "Every Island"
        island == here -> "$island (Here)"
        else -> island
    }

    /** Every island, the one the player is on first, and whatever island the group has that the list does not know. */
    private fun islandChoices(group: WaypointGroup): List<String> {
        val list = ArrayList<String>()
        list.add(Islands.EVERYWHERE)
        if (here != Islands.EVERYWHERE) list.add(here)
        for (name in Islands.names) if (name !in list) list.add(name)
        if (Islands.OUTSIDE !in list) list.add(Islands.OUTSIDE)
        if (group.island !in list) list.add(group.island)
        return list
    }

    private fun islandRowY(f: Frame): Int {
        val row = rows.firstOrNull { it.kind == Kind.ISLAND } ?: return f.listY
        return f.listY + row.y - scrollY.toInt()
    }

    /** The open list's box, under its field and as tall as the window leaves room for. */
    private fun pickerBox(f: Frame, group: WaypointGroup): IntArray {
        val top = islandRowY(f) + ITEM_H
        val room = f.winY + f.winH - AlpakaStyle.PAD - top - 2 * PICKER_PAD
        val visible = islandChoices(group).size.coerceAtMost(max(3, room / AlpakaStyle.ROW_H))
        return intArrayOf(controlRight(f.listX, f.listW) - CONTROL_W, top, CONTROL_W, visible * AlpakaStyle.ROW_H + 2 * PICKER_PAD)
    }

    private fun drawIslandPicker(graphics: GuiGraphicsExtractor, f: Frame, group: WaypointGroup, mouseX: Int, mouseY: Int) {
        graphics.nextStratum()
        val box = pickerBox(f, group)
        val choices = islandChoices(group)
        val visible = (box[3] - 2 * PICKER_PAD) / AlpakaStyle.ROW_H
        pickerScroll = pickerScroll.coerceIn(0, max(0, choices.size - visible))
        AlpakaStyle.popover(graphics, box[0], box[1], box[2], box[3])
        graphics.enableScissor(box[0], box[1] + PICKER_PAD, box[0] + box[2], box[1] + box[3] - PICKER_PAD)
        for (i in 0 until visible) {
            val choice = choices.getOrNull(pickerScroll + i) ?: break
            val y = box[1] + PICKER_PAD + i * AlpakaStyle.ROW_H
            val hover = inside(mouseX, mouseY, box[0] + PICKER_PAD, y, box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H)
            AlpakaStyle.choiceEntry(graphics, this.font, box[0] + PICKER_PAD, y, box[2] - 2 * PICKER_PAD, AlpakaStyle.ROW_H,
                islandLabel(choice), choice == group.island, hover)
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
        val group = detail

        if (islandPickerOpen && group != null) {
            val box = pickerBox(f, group)
            islandPickerOpen = false
            if (inside(mouseX, mouseY, box[0], box[1], box[2], box[3])) {
                val index = pickerScroll + (mouseY - box[1] - PICKER_PAD) / AlpakaStyle.ROW_H
                islandChoices(group).getOrNull(index)?.takeIf { mouseY >= box[1] + PICKER_PAD }?.let {
                    playPloppSound()
                    group.island = it
                    WaypointStore.changed()
                }
            }
            // A click beside the list only closes it.
            return true
        }

        val by = headerBtnY(f)
        if (inside(mouseX, mouseY, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            playPloppSound()
            if (group == null) this.onClose() else showList()
            return true
        }
        if (inside(mouseX, mouseY, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            playPloppSound()
            endEditing()
            if (group == null) importGroups() else exportGroup(group)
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
                Kind.GROUP -> clickGroupRow(row, rowX, y, rowW, fieldY, btnY, mouseX, mouseY, event.x())
                Kind.ADD_GROUP -> {
                    playPloppSound()
                    val route = mouseX >= rowX + (rowW - 4) / 2 + 2
                    val created = if (route) WaypointsFeature.newRoute("")
                    else WaypointGroup(WaypointStore.freeName("Waypoints"), here).also {
                        WaypointStore.groups.add(it)
                        WaypointStore.changed()
                    }
                    showDetail(created)
                }
                Kind.NAME -> if (group != null && inside(mouseX, mouseY, controlRight(rowX, rowW) - CONTROL_W, fieldY, CONTROL_W, FIELD_H)) {
                    focus(Cell(Kind.NAME, 0, 0), controlRight(rowX, rowW) - CONTROL_W, CONTROL_W, event.x())
                }
                Kind.ISLAND -> if (inside(mouseX, mouseY, controlRight(rowX, rowW) - CONTROL_W, fieldY, CONTROL_W, FIELD_H)) {
                    playPloppSound()
                    islandPickerOpen = true
                    pickerScroll = 0
                }
                Kind.COLOR -> if (group != null && mouseX >= controlRight(rowX, rowW) - SWATCH_W - 16) pickColor(group)
                Kind.ROUTE -> if (group != null && mouseX >= controlRight(rowX, rowW) - TOGGLE_W - 4) {
                    playPloppSound()
                    group.route = !group.route
                    WaypointStore.changed()
                }
                Kind.TARGET -> if (group != null && mouseX >= controlRight(rowX, rowW) - TOGGLE_W - 4) {
                    playPloppSound()
                    WaypointStore.target = if (WaypointStore.target === group) null else group
                    WaypointStore.changed()
                }
                Kind.POINT -> if (group != null) {
                    if (mouseX < numberX(rowX) && group.waypoints.size > 1) {
                        pressIndex = row.index
                        pressX = event.x()
                        pressY = event.y()
                        dragGrabOffsetY = mouseY - y
                    } else clickPointRow(group, row, rowX, rowW, fieldY, btnY, mouseX, mouseY, event.x())
                }
                Kind.ADD_POINT -> if (group != null) {
                    playPloppSound()
                    val pos = WaypointsFeature.standingOn()
                    group.waypoints.add(Waypoint(pos?.x ?: 0, pos?.y ?: 64, pos?.z ?: 0))
                    WaypointStore.changed()
                    // Down to the new row, which is where the eye goes next.
                    targetScrollY = Double.MAX_VALUE
                }
                else -> {}
            }
            return true
        }
        return true
    }

    private fun clickGroupRow(row: Row, rowX: Int, y: Int, rowW: Int, fieldY: Int, btnY: Int, mouseX: Int, mouseY: Int, exactX: Double) {
        val group = row.group ?: return
        when {
            inside(mouseX, mouseY, delX(rowX, rowW), btnY, SMALL_BTN, SMALL_BTN) -> {
                playPloppSound()
                deleteGroup(group)
            }
            inside(mouseX, mouseY, openX(rowX, rowW), btnY, SMALL_BTN, SMALL_BTN) -> {
                playPloppSound()
                showDetail(group)
            }
            inside(mouseX, mouseY, swatchX(rowX, rowW) - 2, y, SWATCH_W + 4, row.height) -> pickColor(group)
            mouseX < groupNameX(rowX) - 2 -> {
                playPloppSound()
                group.enabled = !group.enabled
                WaypointStore.changed()
            }
            inside(mouseX, mouseY, groupNameX(rowX), fieldY, groupNameW(rowX, rowW), FIELD_H) ->
                focus(Cell(Kind.GROUP, row.index, 0), groupNameX(rowX), groupNameW(rowX, rowW), exactX)
            // The count beside the name opens the group too: it is what the count is of.
            mouseX > groupNameX(rowX) + groupNameW(rowX, rowW) && mouseX < swatchX(rowX, rowW) - 2 -> {
                playPloppSound()
                showDetail(group)
            }
        }
    }

    private fun clickPointRow(group: WaypointGroup, row: Row, rowX: Int, rowW: Int, fieldY: Int, btnY: Int,
                              mouseX: Int, mouseY: Int, exactX: Double) {
        when {
            inside(mouseX, mouseY, delX(rowX, rowW), btnY, SMALL_BTN, SMALL_BTN) -> {
                playPloppSound()
                group.waypoints.removeAt(row.index)
                WaypointStore.changed()
            }
            mouseX in numberX(rowX) until pointNameX(rowX) - 1 -> if (group.route) {
                playPloppSound()
                Routes.setTarget(group, row.index)
            }
            inside(mouseX, mouseY, pointNameX(rowX), fieldY, pointNameW(rowX, rowW), FIELD_H) ->
                focus(Cell(Kind.POINT, row.index, 0), pointNameX(rowX), pointNameW(rowX, rowW), exactX)
            else -> for (column in 1..3) {
                val cx = coordX(rowX, rowW, column)
                if (inside(mouseX, mouseY, cx, fieldY, coordW(column), FIELD_H)) {
                    focus(Cell(Kind.POINT, row.index, column), cx, coordW(column), exactX)
                    break
                }
            }
        }
    }

    private fun showDetail(group: WaypointGroup) {
        endEditing()
        detail = group
        scrollY = 0.0
        targetScrollY = 0.0
    }

    private fun showList() {
        endEditing()
        islandPickerOpen = false
        detail = null
        scrollY = 0.0
        targetScrollY = 0.0
    }

    private fun pickColor(group: WaypointGroup) {
        playPloppSound()
        this.minecraft?.gui?.setScreen(ColorPickerScreen(this, "Waypoint Color", group.color, WaypointGroup.DEFAULT_COLOR) { color ->
            group.color = color
            WaypointStore.changed()
        })
    }

    /** A group with waypoints in it is only deleted after asking: a route is hours of work. */
    private fun deleteGroup(group: WaypointGroup) {
        val remove = Runnable {
            WaypointStore.groups.remove(group)
            WaypointStore.changed()
        }
        if (group.waypoints.isEmpty()) return remove.run()
        val n = group.waypoints.size
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete ${group.name.ifEmpty { "Group" }}",
            "Its $n ${if (n == 1) "waypoint is" else "waypoints are"} deleted with it. This cannot be undone.", "Delete", true, remove))
    }

    private fun importGroups() {
        val groups = WaypointsFeature.importClipboard("")
        if (groups.isEmpty()) {
            AlpakaNotifications.send("Nothing to Import", "Copy a Coleweight, Skytils or SoopyV2 export first")
            return
        }
        val count = groups.sumOf { it.waypoints.size }
        AlpakaNotifications.send("Waypoints Imported",
            if (groups.size == 1) "${groups[0].name}: $count on ${WaypointsFeature.islandName(groups[0].island)}" else "${groups.size} groups, $count waypoints")
        if (groups.size == 1) showDetail(groups[0])
    }

    private fun exportGroup(group: WaypointGroup) {
        WaypointsFeature.exportToClipboard(group)
        AlpakaNotifications.send("Copied to Clipboard", "${group.name}, in Coleweight's format")
    }

    /**
     * Starts editing a cell, or moves the caret of the one being edited to the click at [mouseX]
     * (Shift selects up to it). Without a click the caret starts at the end.
     */
    private fun focus(cell: Cell, fieldX: Int = 0, fieldW: Int = 0, mouseX: Double = Double.NaN) {
        caretFrom = System.currentTimeMillis()
        val wasEditing = edit != null && clickedFrom == cell
        focus = cell
        if (!wasEditing) {
            val number = cell.column > 0
            edit = EditableText(if (number) 9 else WaypointFormats.MAX_NAME)
                .filter { if (number) it in '0'.code..'9'.code || it == '-'.code else it >= 32 && it != 127 && it != '§'.code }
                .also { it.setText(cellText(cell) ?: "") }
        }
        if (!mouseX.isNaN()) AlpakaStyle.clickTextField(this.font, edit, null, fieldX, fieldW, mouseX, wasEditing, clickShift)
    }

    private fun endEditing() {
        focus = null
        if (dirty) {
            dirty = false
            WaypointStore.changed()
        }
    }

    private fun cellText(cell: Cell): String? = when (cell.kind) {
        Kind.GROUP -> WaypointStore.groups.getOrNull(cell.index)?.name
        Kind.NAME -> detail?.name
        Kind.POINT -> detail?.waypoints?.getOrNull(cell.index)?.let {
            when (cell.column) { 0 -> it.name; 1 -> it.x.toString(); 2 -> it.y.toString(); else -> it.z.toString() }
        }
        else -> null
    }

    /** Writes the edited text back. A coordinate that is no number yet ("-", "") leaves the old one. */
    private fun writeBack() {
        val cell = focus ?: return
        val text = edit?.text ?: return
        when (cell.kind) {
            Kind.GROUP -> WaypointStore.groups.getOrNull(cell.index)?.name = text
            Kind.NAME -> detail?.name = text
            Kind.POINT -> detail?.waypoints?.getOrNull(cell.index)?.let {
                if (cell.column == 0) it.name = text
                else {
                    val value = text.toIntOrNull() ?: return
                    when (cell.column) { 1 -> it.x = value; 2 -> it.y = value; else -> it.z = value }
                }
            }
            else -> return
        }
        dirty = true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (focus != null) {
            val e = edit ?: return true
            if (e.insert(event.codepoint())) writeBack()
            caretFrom = System.currentTimeMillis()
            return true
        }
        return super.charTyped(event)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        // Escape drops a dragged waypoint back where it was.
        if (pressIndex >= 0) {
            if (event.key() == InputConstants.KEY_ESCAPE) endDrag()
            return true
        }
        if (islandPickerOpen) {
            if (event.key() == InputConstants.KEY_ESCAPE) islandPickerOpen = false
            return true
        }
        val cell = focus
        if (cell != null) {
            val e = edit
            if (e != null) {
                val before = e.text
                if (e.keyPressed(event)) {
                    if (e.text != before) writeBack()
                    caretFrom = System.currentTimeMillis()
                    return true
                }
            }
            when (event.key()) {
                InputConstants.KEY_TAB -> {
                    // Through a waypoint's cells, name to z, then out of the field.
                    if (cell.kind == Kind.POINT && cell.column < 3) {
                        clickedFrom = null
                        focus(cell.copy(column = cell.column + 1))
                        edit?.selectAll()
                    } else endEditing()
                }
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_ESCAPE -> endEditing()
            }
            return true
        }
        // Escape leaves a group for the list before it leaves the menu.
        if (event.key() == InputConstants.KEY_ESCAPE && detail != null) {
            showList()
            return true
        }
        return super.keyPressed(event)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        if (pressIndex >= 0) {
            if (!dragging && (abs(event.x() - pressX) > DRAG_THRESHOLD || abs(event.y() - pressY) > DRAG_THRESHOLD)) dragging = true
            return true
        }
        return super.mouseDragged(event, deltaX, deltaY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() == MouseButtons.LEFT && pressIndex >= 0) {
            val group = detail
            if (dragging && group != null && dropIndex >= 0 && Routes.move(group, pressIndex, dropIndex)) {
                playPloppSound()
                WaypointStore.changed()
            }
            endDrag()
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        if (islandPickerOpen) {
            pickerScroll -= if (scrollY > 0) 1 else -1
            return true
        }
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(this.parent)
    }

    override fun removed() {
        endDrag()
        endEditing()
        super.removed()
    }

    /**
     * For the screenshot tour, which clicks as a player would: the middle of a control on screen.
     * [row] is "group", "point", "add" or a setting ("name", "island", "color", "route", "target"),
     * [index] its place among rows of that kind, [part] the control in it.
     */
    fun devPoint(row: String, index: Int, part: String): IntArray {
        buildRows()
        val f = frame()
        val kinds = when (row) {
            "group" -> listOf(Kind.GROUP)
            "point" -> listOf(Kind.POINT)
            "add" -> listOf(Kind.ADD_GROUP, Kind.ADD_POINT)
            else -> listOf(Kind.valueOf(row.uppercase()))
        }
        val found = rows.filter { it.kind in kinds }.getOrNull(index) ?: return intArrayOf(0, 0)
        val x = f.listX
        val w = f.listW
        val y = f.listY + found.y - scrollY.toInt() + found.height / 2
        val px = when (part) {
            "toggle" -> if (found.kind == Kind.GROUP) x + 12 else controlRight(x, w) - TOGGLE_W / 2
            "name" -> when (found.kind) {
                Kind.GROUP -> groupNameX(x) + 30
                Kind.POINT -> pointNameX(x) + 30
                else -> controlRight(x, w) - CONTROL_W / 2
            }
            "open" -> openX(x, w) + SMALL_BTN / 2
            "delete" -> delX(x, w) + SMALL_BTN / 2
            "grip" -> x + GRIP_W / 2
            "number" -> numberX(x) + NUMBER_W / 2
            "x" -> coordX(x, w, 1) + COORD_W / 2
            "y" -> coordX(x, w, 2) + Y_W / 2
            "z" -> coordX(x, w, 3) + COORD_W / 2
            "left" -> x + w / 4
            "right" -> x + 3 * w / 4
            else -> controlRight(x, w) - 10
        }
        return intArrayOf(px, y)
    }

    /** For the screenshot tour: the menu on one group's waypoints. */
    fun devShow(group: WaypointGroup): WaypointsScreen {
        detail = group
        return this
    }

    /** For the screenshot tour: the group's island list, open. */
    fun devOpenIslandPicker(): WaypointsScreen {
        islandPickerOpen = true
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

        private const val SECTION_H = 19
        private const val HINT_H = 13
        private const val SECTION_GAP = 4
        private const val ITEM_H = 20
        private const val ITEM_GAP = 3
        private const val FIELD_H = 16
        private const val SMALL_BTN = 14
        private const val TOGGLE_W = 20
        private const val TOGGLE_H = 10
        private const val SWATCH_W = 14
        private const val SWATCH_H = 10
        /** Room for "Route, 128 Stops". */
        private const val INFO_W = 82
        private const val CONTROL_W = 150
        private const val NUMBER_W = 20
        /** The grip a waypoint is dragged by, left of its number. */
        private const val GRIP_W = 14
        /** How far the mouse moves on the grip before the press becomes a drag. */
        private const val DRAG_THRESHOLD = 4.0
        /** How close to the list's edge a drag starts scrolling it, and how fast it goes at the edge, per second. */
        private const val AUTO_SCROLL_EDGE = 16
        private const val AUTO_SCROLL_SPEED = 320.0
        private const val COORD_W = 42
        private const val Y_W = 32
        private const val PICKER_PAD = 4
    }
}
