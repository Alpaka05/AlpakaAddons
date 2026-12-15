package net.alpaka.addons.client.hud

import net.alpaka.addons.utils.MouseButtons
import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaConfigScreen
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.gui.AlpakaStyle
import net.alpaka.addons.client.gui.AlpakaStyle.ButtonKind
import net.alpaka.addons.client.gui.GuiFont
import net.alpaka.addons.client.gui.ModernGuiUtils
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.hudlayouts.HudLayoutFields
import net.alpaka.addons.features.hudlayouts.HudLayoutProfile
import net.alpaka.addons.features.hudlayouts.HudLayouts
import net.alpaka.addons.features.hudlayouts.HudLayoutsScreen
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Style

/**
 * One editor for every HUD the mod draws: drag to reposition, scroll to resize, arrow keys to
 * nudge by a pixel.
 *
 * The screen is deliberately ignorant of individual features - it walks [HudRegistry] and talks to
 * each [HudElement] through its interface - so a new HUD becomes editable without touching this
 * file.
 *
 * Edits are applied to [AlpakaConfig.instance] immediately but only written to disk once an
 * interaction ends, so dragging does not serialize the whole config file every frame.
 *
 * The controls sit in one bar at the top, in the config menu's look: the title and the HUD layout
 * being edited on the left, Hide, Reset, Reset All and Done on the right, and a pill below it with
 * the selection and where it is while something is selected. HUDs show their name on a pill of
 * their own while under the mouse or selected. A right click on a HUD opens its feature's settings
 * in the config menu.
 *
 * The editor edits one HUD layout at a time ([HudLayouts]): the one shown when it opens, which is
 * the one for where the player is, or another picked from the layout field's list. Every change
 * goes into that layout; Hide takes the selected HUD out of it.
 */
class HudEditorScreen(private val parent: Screen?) : Screen(GuiFont.text("HUD Editor")), net.alpaka.addons.client.gui.NoticeHost {

    private var selected: HudElement? = null

    /** Whether the list of layouts under the layout field is open. */
    private var layoutsOpen = false
    /** The layout the rules pick where the player is, marked in the open list; read when it opens. */
    private var layoutHere: HudLayoutProfile? = null

    private var dragging: HudElement? = null
    /** Where the drag started, and whether it has moved past [DRAG_THRESHOLD] yet. */
    private var pressX = 0.0
    private var pressY = 0.0
    private var dragMoved = false
    private var dragOffsetX = 0.0
    private var dragOffsetY = 0.0

    /** Set by drag/scroll/nudge/reset edits, flushed to disk on release, close, or reset. */
    private var dirty = false

    // Status line cache, rebuilt only when the selected element's values actually change.
    private var cachedStatus: String? = null
    private var cachedElement: HudElement? = null
    private var cachedX = Int.MIN_VALUE
    private var cachedY = Int.MIN_VALUE
    private var cachedScale = Float.NaN

    // The status line as drawn, shortened to fit: measured again only when its text, the room for it
    // or the menu font changes, rather than measured (and on a narrow screen shortened a character at
    // a time) every frame. init() clears it, so a resize or resource reload measures afresh.
    private var fittedSource: String? = null
    private var fittedMaxW = -1
    private var fittedStyle: Style? = null
    private var fitted = ""

    private var openTimeMs = 0L

    override fun init() {
        // Once only: back from the Reset All dialog the bar is simply there again.
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis()
        fittedSource = null
        // Back from the layouts window, whose name or rules may have changed.
        layoutStatus = null
    }

    /** The bar at the top and its buttons, shared by drawing and clicking. */
    private class Bar(val x: Int, val y: Int, val w: Int, val doneX: Int, val resetAllX: Int, val resetX: Int,
                      val hideX: Int, val layoutX: Int, val layoutW: Int, val showTitle: Boolean)

    /**
     * The title, the layout field and the buttons side by side. Where the screen is too narrow for
     * all of them, the title goes first and the layout field narrows, so every control stays.
     */
    private fun bar(): Bar {
        val titleW = 2 + GuiFont.width(this.font, "HUD Editor") + 10
        val buttons = HIDE_W + RESET_W + RESET_ALL_W + DONE_W + 16
        val room = this.width - 16
        val showTitle = AlpakaStyle.PAD + titleW + LAYOUT_W + 8 + buttons <= room
        val layoutW = if (showTitle) LAYOUT_W
        else (room - AlpakaStyle.PAD - 8 - buttons).coerceIn(LAYOUT_MIN_W, LAYOUT_W)
        val content = AlpakaStyle.PAD + (if (showTitle) titleW else 0) + layoutW + 8 + buttons
        val w = minOf(room, content)
        val x = (this.width - w) / 2
        val y = BAR_Y
        val doneX = x + w - 4 - DONE_W
        val resetAllX = doneX - 4 - RESET_ALL_W
        val resetX = resetAllX - 4 - RESET_W
        val hideX = resetX - 4 - HIDE_W
        val layoutX = x + AlpakaStyle.PAD + (if (showTitle) titleW else 0)
        return Bar(x, y, w, doneX, resetAllX, resetX, hideX, layoutX, layoutW, showTitle)
    }

    private fun buttonY(bar: Bar) = bar.y + (BAR_H - AlpakaStyle.BUTTON_H) / 2

    /** For the screenshot tour: the middle of the Reset All button, to click it as a player would. */
    fun devResetAllPoint(): IntArray {
        val bar = bar()
        return intArrayOf(bar.resetAllX + RESET_ALL_W / 2, buttonY(bar) + AlpakaStyle.BUTTON_H / 2)
    }

    /** For the screenshot tour: the middle of the layout field, which opens the list of layouts. */
    fun devLayoutFieldPoint(): IntArray {
        val bar = bar()
        return intArrayOf(bar.layoutX + bar.layoutW / 2, buttonY(bar) + AlpakaStyle.BUTTON_H / 2)
    }

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        // The config menu's backdrop instead of the standard game background.
        AlpakaStyle.backdrop(graphics, this.width, this.height)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        // The backdrop is deliberately NOT drawn here. Vanilla already calls extractBackground for
        // us, and drawing it here as well both doubled its opacity and - because GUI animation mods
        // such as SmoothGui wrap extractRenderState in their open transform while explicitly
        // exempting extractBackground - let the full-screen darkening slide with the animation
        // instead of sitting still behind it.
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)

        // Only the element actually being dragged should count as hovered, so the highlight does
        // not jump to a HUD that happens to slide under the cursor mid-drag. Nothing is under the
        // mouse while the list of layouts covers the HUDs.
        val active = dragging ?: if (layoutsOpen) null
        else HudRegistry.topmostAt(mouseX.toDouble(), mouseY.toDouble(), this.width, this.height)

        for (element in HudRegistry.ELEMENTS) {
            drawElement(graphics, element, element === active)
        }

        // Over the HUDs, so a HUD parked at the top never hides the controls.
        graphics.nextStratum()
        drawBar(graphics, mouseX.toDouble(), mouseY.toDouble())
        if (layoutsOpen) {
            graphics.nextStratum()
            drawLayouts(graphics, mouseX.toDouble(), mouseY.toDouble())
        }
        // Notices over the editor, not dimmed under its backdrop with the HUD.
        net.alpaka.addons.features.notification.AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun drawBar(graphics: GuiGraphicsExtractor, mouseX: Double, mouseY: Double) {
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, BAR_Y * 2 + BAR_H)
        val bar = bar()
        AlpakaStyle.panel(graphics, bar.x, bar.y, bar.w, BAR_H)

        val textY = bar.y + (BAR_H - 8) / 2
        if (bar.showTitle) {
            graphics.text(this.font, GuiFont.text("HUD Editor"), bar.x + AlpakaStyle.PAD + 2, textY, AlpakaStyle.TEXT, false)
        }

        val by = buttonY(bar)
        // The layout being edited, named in the accent as what is chosen; its list opens below.
        AlpakaStyle.selectField(graphics, this.font, bar.layoutX, by, bar.layoutW, AlpakaStyle.BUTTON_H, "", layoutsOpen)
        val layoutName = AlpakaStyle.ellipsize(this.font, HudLayouts.shown.name, bar.layoutW - 16)
        graphics.text(this.font, GuiFont.text(layoutName), bar.layoutX + 4, by + (AlpakaStyle.BUTTON_H - 8) / 2,
            ModernGuiUtils.getAccentColor(), false)

        val hideable = selected?.let { HudLayouts.canHide(it) } == true
        val hidden = selected?.let { HudLayouts.hides(it) } == true
        AlpakaStyle.button(graphics, this.font, bar.hideX, by, HIDE_W, AlpakaStyle.BUTTON_H, if (hidden) "Show" else "Hide",
            hideable && inside(mouseX, mouseY, bar.hideX, by, HIDE_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN, hideable)

        val canReset = selected != null
        val hoverReset = canReset && inside(mouseX, mouseY, bar.resetX, by, RESET_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, bar.resetX, by, RESET_W, AlpakaStyle.BUTTON_H, "Reset", hoverReset,
            ButtonKind.PLAIN, canReset)
        val hoverAll = inside(mouseX, mouseY, bar.resetAllX, by, RESET_ALL_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, bar.resetAllX, by, RESET_ALL_W, AlpakaStyle.BUTTON_H,
            "Reset All", hoverAll, ButtonKind.DANGER)
        val hoverDone = inside(mouseX, mouseY, bar.doneX, by, DONE_W, AlpakaStyle.BUTTON_H)
        AlpakaStyle.button(graphics, this.font, bar.doneX, by, DONE_W, AlpakaStyle.BUTTON_H, "Done", hoverDone, ButtonKind.PRIMARY)

        // Below the bar, on a pill of its own so it reads over any world: the selection and where
        // it is, or with nothing selected where the layout being edited is used. Nothing at all
        // for a player without layouts, as before there were any.
        if (selected != null || HudLayouts.hasLayouts()) {
            val line = statusText()
            val pill = statusPill(bar)
            ModernGuiUtils.drawRoundedRect(graphics, pill[0], pill[1], pill[2], STATUS_H, STATUS_H / 2, PILL_COLOR)
            ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(line), this.width / 2,
                pill[1] + (STATUS_H - 8) / 2, AlpakaStyle.TEXT_SOFT)
        }
        AlpakaStyle.endOpen(graphics, pushed)
    }

    // ---------------------------------------------------------------- the list of layouts

    /** What the open list holds: each layout, then the two actions under a line. */
    private fun layoutEntries(): List<HudLayoutProfile> = HudLayouts.all()

    /** The open list's box: x, y, width and height, under the layout field. */
    private fun layoutsBox(bar: Bar): IntArray {
        val rows = layoutEntries().size
        val w = maxOf(bar.layoutW, LAYOUTS_MIN_W).coerceAtMost(this.width - 8)
        val x = bar.layoutX.coerceAtMost(this.width - 4 - w)
        val h = LIST_PAD * 2 + rows * AlpakaStyle.ROW_H + DIVIDER_GAP + 2 * AlpakaStyle.ROW_H
        return intArrayOf(x, buttonY(bar) + AlpakaStyle.BUTTON_H + 3, w, h)
    }

    private fun drawLayouts(graphics: GuiGraphicsExtractor, mouseX: Double, mouseY: Double) {
        val box = layoutsBox(bar())
        AlpakaStyle.popover(graphics, box[0], box[1], box[2], box[3])
        val x = box[0] + LIST_PAD
        val w = box[2] - 2 * LIST_PAD
        var y = box[1] + LIST_PAD
        for (layout in layoutEntries()) {
            val hover = inside(mouseX, mouseY, x, y, w, AlpakaStyle.ROW_H)
            // The layout used where the player stands carries a quiet "Here", its name cut to make room.
            val here = layout === layoutHere
            val hereW = if (here) GuiFont.width(this.font, "Here") + 6 else 0
            val name = if (here) AlpakaStyle.ellipsize(this.font, layout.name, w - 24 - hereW) else layout.name
            AlpakaStyle.choiceEntry(graphics, this.font, x, y, w, AlpakaStyle.ROW_H, name, layout === HudLayouts.shown, hover)
            if (here) {
                graphics.text(this.font, GuiFont.text("Here"), x + w - hereW, y + (AlpakaStyle.ROW_H - 8) / 2,
                    AlpakaStyle.TEXT_MUTED, false)
            }
            y += AlpakaStyle.ROW_H
        }
        ModernGuiUtils.drawRect(graphics, x + 4, y + DIVIDER_GAP / 2, w - 8, 1, AlpakaStyle.LINE)
        y += DIVIDER_GAP
        drawLayoutAction(graphics, x, y, w, "New Layout", true, inside(mouseX, mouseY, x, y, w, AlpakaStyle.ROW_H))
        y += AlpakaStyle.ROW_H
        drawLayoutAction(graphics, x, y, w, "Manage Layouts", false, inside(mouseX, mouseY, x, y, w, AlpakaStyle.ROW_H))
    }

    private fun drawLayoutAction(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, label: String, plus: Boolean, hover: Boolean) {
        if (hover) ModernGuiUtils.drawRoundedRect(graphics, x, y, w, AlpakaStyle.ROW_H, AlpakaStyle.ROW_RADIUS, AlpakaStyle.ROW)
        val color = if (hover) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT_SOFT
        if (plus) AlpakaStyle.plus(graphics, x + 7f, y + AlpakaStyle.ROW_H / 2f, 2.5f, color)
        else AlpakaStyle.sideChevron(graphics, x + 7, y + AlpakaStyle.ROW_H / 2, false, color)
        graphics.text(this.font, GuiFont.text(label), x + 14, y + (AlpakaStyle.ROW_H - 8) / 2, color, false)
    }

    /** A click while the list is open: on a layout, an action, or beside the list, which closes it. */
    private fun clickLayouts(mx: Double, my: Double) {
        val box = layoutsBox(bar())
        layoutsOpen = false
        if (!inside(mx, my, box[0], box[1], box[2], box[3])) return
        val x = box[0] + LIST_PAD
        val w = box[2] - 2 * LIST_PAD
        var y = box[1] + LIST_PAD
        for (layout in layoutEntries()) {
            if (inside(mx, my, x, y, w, AlpakaStyle.ROW_H)) {
                AlpakaStyle.click()
                edit(layout)
                return
            }
            y += AlpakaStyle.ROW_H
        }
        y += DIVIDER_GAP
        if (inside(mx, my, x, y, w, AlpakaStyle.ROW_H)) {
            AlpakaStyle.click()
            // A new layout is named and given its rules first; Edit Positions comes back here.
            flush()
            val created = HudLayouts.create()
            minecraft.gui.setScreen(HudLayoutsScreen(this).showing(created))
        } else if (inside(mx, my, x, y + AlpakaStyle.ROW_H, w, AlpakaStyle.ROW_H)) {
            AlpakaStyle.click()
            flush()
            minecraft.gui.setScreen(HudLayoutsScreen(this))
        }
    }

    /** Edits [layout] from now on: what was edited so far stays in its own layout. */
    private fun edit(layout: HudLayoutProfile) {
        flush()
        HudLayouts.show(layout, AlpakaConfig.instance.hudLayoutsAnimate)
    }

    private fun fitted(text: String, maxW: Int): String {
        val style = GuiFont.style()
        if (text == fittedSource && maxW == fittedMaxW && style === fittedStyle) return fitted
        val line = AlpakaStyle.ellipsize(this.font, text, maxW)
        fittedSource = text
        fittedMaxW = maxW
        fittedStyle = style
        fitted = line
        return line
    }

    private fun statusText(): String = fitted(statusLine(), this.width - 32)

    /** The status pill under the bar: x, y and width, shared by drawing and clicking. */
    private fun statusPill(bar: Bar): IntArray {
        val w = GuiFont.width(this.font, statusText()) + 16
        return intArrayOf((this.width - w) / 2, bar.y + BAR_H + 4, w)
    }

    /** A click on the bar's buttons; true when the click landed on the bar at all. */
    private fun clickBar(mx: Double, my: Double): Boolean {
        val bar = bar()
        // The status pill under the bar is part of it: a click there must not grab a HUD behind it.
        if (selected != null || HudLayouts.hasLayouts()) {
            val pill = statusPill(bar)
            if (inside(mx, my, pill[0], pill[1], pill[2], STATUS_H)) return true
        }
        if (!inside(mx, my, bar.x, bar.y, bar.w, BAR_H)) return false
        val by = buttonY(bar)
        when {
            inside(mx, my, bar.layoutX, by, bar.layoutW, AlpakaStyle.BUTTON_H) -> {
                AlpakaStyle.click()
                layoutsOpen = true
                layoutHere = HudLayouts.pickedHere()
            }
            inside(mx, my, bar.hideX, by, HIDE_W, AlpakaStyle.BUTTON_H) -> selected?.let {
                if (!HudLayouts.canHide(it)) return@let
                AlpakaStyle.click()
                HudLayouts.setHidden(HudLayouts.shown, it.id, !HudLayouts.hides(it))
            }
            inside(mx, my, bar.doneX, by, DONE_W, AlpakaStyle.BUTTON_H) -> {
                AlpakaStyle.click()
                onClose()
            }
            inside(mx, my, bar.resetAllX, by, RESET_ALL_W, AlpakaStyle.BUTTON_H) -> {
                AlpakaStyle.click()
                // Reset All puts every HUD back, so it asks first, in the dialog every such action uses.
                val message = if (HudLayouts.hasLayouts())
                    "Puts every HUD in the ${HudLayouts.shown.name} layout back to its default position and size."
                else "Puts every HUD back to its default position and size."
                minecraft.gui.setScreen(AlpakaConfirmScreen(this, "Reset All HUDs", message, "Reset All", true) {
                    HudRegistry.ELEMENTS.forEach { it.reset() }
                    selected = null
                    dirty = true
                    flush()
                })
            }
            inside(mx, my, bar.resetX, by, RESET_W, AlpakaStyle.BUTTON_H) -> selected?.let {
                AlpakaStyle.click()
                it.reset()
                dirty = true
                flush()
            }
        }
        return true
    }

    private fun drawElement(graphics: GuiGraphicsExtractor, element: HudElement, isHovered: Boolean) {
        // Draw the HUD exactly as it appears in-game, then annotate it.
        val placement = element.visiblePlacement(this.width, this.height)
        element.render(graphics, placement.anchorX, placement.anchorY)

        val box = element.outlineBounds(placement.box)
        val disabled = !element.isFeatureEnabled
        val hidden = HudLayouts.hides(element)

        if (disabled || hidden) {
            // Grey out the preview of a feature that is switched off. Submitted after the preview
            // and overlapping it, which is what makes GuiRenderState place it in a higher layer -
            // so this lands on top of the HUD, including the player model's 3D render.
            graphics.fill(box.x0, box.y0, box.x1, box.y1, DISABLED_SCRIM_COLOR)
        }

        val guideColor = when {
            element === selected -> ModernGuiUtils.getAccentColor()
            isHovered -> AlpakaStyle.TEXT
            disabled || hidden -> AlpakaStyle.DIVIDER
            else -> GUIDE_COLOR
        }
        ModernGuiUtils.drawRoundedOutline(graphics, box.x0, box.y0, box.width, box.height, AlpakaStyle.ROW_RADIUS, guideColor)

        // The name only for the HUD under the mouse and the selected one, on a pill like the status
        // line's: names on every box ran into each other where HUDs sit close together.
        if (element !== selected && !isHovered) return
        val label = label(element, disabled, hidden)
        val pillW = GuiFont.width(this.font, label) + 12
        val pillX = (box.x0 + (box.width - pillW) / 2).coerceIn(2, maxOf(2, this.width - pillW - 2))
        // Above the box by default, below it when that would run into the bar and its status line.
        val pillY = if (box.y0 - LABEL_GAP - 4 >= HEADER_BOTTOM) box.y0 - LABEL_GAP - 4 else box.y1 + 3
        ModernGuiUtils.drawRoundedRect(graphics, pillX, pillY, pillW, LABEL_H, LABEL_H / 2, PILL_COLOR)
        graphics.text(this.font, GuiFont.text(label), pillX + 6, pillY + (LABEL_H - 8) / 2,
            if (element === selected) ModernGuiUtils.getAccentColor() else AlpakaStyle.TEXT, false)
    }

    /**
     * The name on a HUD's pill, with why it is greyed out: its feature is off, or the layout being
     * edited hides it. A HUD that is the same in every layout says so while another one is edited.
     */
    private fun label(element: HudElement, disabled: Boolean, hidden: Boolean): String {
        val notes = ArrayList<String>(2)
        if (disabled) notes.add("disabled")
        if (hidden) notes.add("hidden in ${HudLayouts.shown.name}")
        if (!HudLayouts.shown.isDefault && !HudLayoutFields.isPerLayout(element.id)) notes.add("same in every layout")
        return if (notes.isEmpty()) element.name else "${element.name} (${notes.joinToString(", ")})"
    }

    /** With nothing selected: the layout being edited and where it is used. Kept per layout. */
    private var layoutStatus: String? = null
    private var layoutStatusOf: HudLayoutProfile? = null

    private fun layoutLine(): String {
        val layout = HudLayouts.shown
        val cached = layoutStatus
        if (cached != null && layout === layoutStatusOf) return cached
        val where = when {
            layout.isDefault -> "Used where no other layout applies"
            layout.rules.none { it.value.isNotEmpty() } -> "No rules yet: used only while picked here"
            else -> "Used on ${layout.rulesSummary()}"
        }
        return "Editing ${layout.name}  ·  $where".also {
            layoutStatus = it
            layoutStatusOf = layout
        }
    }

    private fun statusLine(): String {
        val element = selected ?: return layoutLine()

        val placement = element.visiblePlacement(this.width, this.height)
        val x = placement.anchorX
        val y = placement.anchorY
        val scale = element.scaleValue()

        var status = cachedStatus
        if (status == null || element !== cachedElement || x != cachedX || y != cachedY || scale != cachedScale) {
            status = "${element.name}  ·  X $x  Y $y  ·  ${element.scaleLabel()}  ·  Arrow keys nudge"
            cachedStatus = status
            cachedElement = element
            cachedX = x
            cachedY = y
            cachedScale = scale
        }
        return status
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        // The open list of layouts takes any click: a pick, or one beside it that closes it.
        if (layoutsOpen) {
            if (event.button() == MouseButtons.LEFT) clickLayouts(event.x(), event.y()) else layoutsOpen = false
            return true
        }
        // The bar first: a HUD parked under it must not take its clicks.
        if (event.button() == MouseButtons.LEFT && clickBar(event.x(), event.y())) return true

        if (event.button() == MouseButtons.LEFT) {
            // A HUD still sliding into its layout is grabbed where it ends up, not mid-way.
            HudGlide.settle()
            val hit = HudRegistry.topmostAt(event.x(), event.y(), this.width, this.height)
            if (hit != null) {
                select(hit)
                dragging = hit
                dragMoved = false
                pressX = event.x()
                pressY = event.y()
                // Grabbed relative to where it is actually drawn, so a clamped element does not
                // jump back to its stored off-screen position on the first pixel of movement.
                dragOffsetX = event.x() - hit.visibleAnchorX(this.width, this.height)
                dragOffsetY = event.y() - hit.visibleAnchorY(this.width, this.height)
                return true
            }
        }

        // A right click on a HUD opens its feature's settings; leaving them comes back here.
        if (event.button() == MouseButtons.RIGHT && !inside(event.x(), event.y(), bar().x, bar().y, bar().w, BAR_H)) {
            val hit = HudRegistry.topmostAt(event.x(), event.y(), this.width, this.height)
            val screen = hit?.settingsOptionId?.let { AlpakaConfigScreen.openOnOption(this, it) }
            if (screen != null) {
                AlpakaStyle.click()
                minecraft.gui.setScreen(screen)
                return true
            }
        }

        if (event.button() == MouseButtons.LEFT) select(null)
        return false
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (event.button() == MouseButtons.LEFT && dragging != null) {
            dragging = null
            flush()
        }
        return super.mouseReleased(event)
    }

    override fun mouseDragged(event: MouseButtonEvent, deltaX: Double, deltaY: Double): Boolean {
        val element = dragging ?: return super.mouseDragged(event, deltaX, deltaY)

        // A few pixels of travel before anything moves, so selecting an element - or clicking the
        // attached inventory HUD - cannot nudge it or detach it from the hotbar.
        if (!dragMoved) {
            val dx = event.x() - pressX
            val dy = event.y() - pressY
            if (dx * dx + dy * dy < DRAG_THRESHOLD * DRAG_THRESHOLD) return true
            dragMoved = true
        }

        val x = (event.x() - dragOffsetX).toInt()
        val y = (event.y() - dragOffsetY).toInt()
        element.anchorX = x
        element.anchorY = y
        // Kept on screen: the stored position is clamped to where the box is actually visible, so a
        // drag past an edge does not store a position the game will never show.
        val box = element.bounds()
        val shiftX = clampShift(box.x0, box.x1, this.width)
        val shiftY = clampShift(box.y0, box.y1, this.height)
        if (shiftX != 0) element.anchorX = x + shiftX
        if (shiftY != 0) element.anchorY = y + shiftY
        dirty = true
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (layoutsOpen) return true
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

        // Resize whatever is under the cursor; fall back to the selection so the wheel still works
        // while pointing at empty space.
        val element = HudRegistry.topmostAt(mouseX, mouseY, this.width, this.height)
            ?: selected
            ?: return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

        select(element)
        element.adjustScale(scrollY)
        dirty = true
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            // The list of layouts first, then a selection, the editor after.
            if (layoutsOpen) layoutsOpen = false
            else if (selected != null) selected = null
            else onClose()
            return true
        }
        if (layoutsOpen) return true

        // Pixel-precise nudging, which a mouse drag cannot do.
        val element = selected
        if (element != null) {
            val dx = when (event.key()) {
                InputConstants.KEY_LEFT -> -1
                InputConstants.KEY_RIGHT -> 1
                else -> 0
            }
            val dy = when (event.key()) {
                InputConstants.KEY_UP -> -1
                InputConstants.KEY_DOWN -> 1
                else -> 0
            }
            if (dx != 0 || dy != 0) {
                element.anchorX += dx
                element.anchorY += dy
                dirty = true
                return true
            }
        }

        return super.keyPressed(event)
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(parent)
    }

    /** Also runs when another screen replaces this one, which skips onClose. */
    override fun removed() {
        flush()
        super.removed()
    }

    private fun select(element: HudElement?) {
        selected = element
    }

    private fun flush() {
        if (dirty) {
            dirty = false
            AlpakaConfig.save()
            for (element in HudRegistry.ELEMENTS) element.flushEdits()
            // Into the layout being edited, and its file when that is not the Default layout.
            HudLayouts.captureShown()
        }
    }

    private companion object {
        /** Travel in GUI pixels before a press on an element starts moving it. */
        const val DRAG_THRESHOLD = 3.0
        /** A box's outline at rest: the menu's soft text color, half see-through over the world. */
        val GUIDE_COLOR get() = (AlpakaStyle.TEXT_SOFT and 0x00FFFFFF) or (0x80 shl 24)
        /** Behind the status line and the names: the window color, nearly opaque. */
        val PILL_COLOR get() = (AlpakaStyle.PANEL and 0x00FFFFFF) or (0xE6 shl 24)
        const val STATUS_H = 14
        const val LABEL_H = 13

        /** Dark wash over a HUD whose feature is switched off. */
        const val DISABLED_SCRIM_COLOR = 0xAA0A0A0A.toInt()

        /** Vertical gap between a box and its label, and the y below which labels must not go. */
        const val LABEL_GAP = 10
        const val BAR_Y = 6
        /** The config menu's header height, so the bar matches every other window's header. */
        const val BAR_H = AlpakaStyle.HEADER_H
        const val HEADER_BOTTOM = BAR_Y + BAR_H + 4 + STATUS_H + 2
        const val DONE_W = 44
        const val RESET_W = 40
        const val RESET_ALL_W = 52
        const val HIDE_W = 40
        /** The layout field: wide enough for most names, never narrower than a short one. */
        const val LAYOUT_W = 100
        const val LAYOUT_MIN_W = 56
        /** The open list of layouts: at least this wide, so "Manage Layouts" fits. */
        const val LAYOUTS_MIN_W = 132
        const val LIST_PAD = 4
        const val DIVIDER_GAP = 7
    }
}
