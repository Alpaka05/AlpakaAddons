package net.alpaka.addons.features.playernotes

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.AlpakaConfirmScreen
import net.alpaka.addons.client.ColorPickerScreen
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
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Every note at a glance, newest first, with a search over names, former names, tags and text; and
 * behind "Tags" the player's own list of tags, renamed, recolored, reordered and deleted in place.
 *
 * [tagsOnly] opens straight on the tag list, for the editor's "Edit Tags"; Done then goes back to it.
 */
class PlayerNotesScreen(private val parent: Screen?, search: String, private val tagsOnly: Boolean) :
    Screen(GuiFont.text("Player Notes")), NoticeHost, TakesTypedText {

    private var showTags = tagsOnly
    private val search = EditableText(32).filter { it >= 32 && it != 127 && it != '§'.code }.also { it.setText(search) }
    private var searchFocused = !tagsOnly
    /** The tag whose name is being typed, by its place in the list. */
    private var renaming = -1
    private var rename: EditableText? = null
    /** The tag held by its grip, being dragged to another place in the list. */
    private var dragging = -1
    private var touched = false

    private var scrollY = 0.0
    private var targetScrollY = 0.0
    private var maxScrollY = 0.0
    private var lastFrameMs = System.currentTimeMillis()
    private var openTimeMs = 0L
    private var caretFrom = 0L

    private var shownNotes: List<PlayerNote> = emptyList()
    private var shownFor: String? = null
    private var shownVersion = -1

    // ----------------------------------------------------------------- layout

    private class Frame(val winX: Int, val winY: Int, val winW: Int, val winH: Int,
                        val listX: Int, val listY: Int, val listW: Int, val listH: Int, val searchY: Int)

    private fun frame(): Frame {
        val winW = (this.width - MARGIN * 2).coerceIn(MIN_W, WIN_W)
        val winH = (this.height - MARGIN * 2).coerceIn(MIN_H, WIN_H)
        val winX = (this.width - winW) / 2
        val winY = max(MARGIN / 2, (this.height - winH) / 2)
        val listX = winX + AlpakaStyle.PAD + 4
        val listW = winW - 2 * (AlpakaStyle.PAD + 4)
        val searchY = winY + AlpakaStyle.HEADER_H + 6
        val listY = if (showTags) winY + AlpakaStyle.HEADER_H + 2 else searchY + FIELD_H + 6
        val listH = winY + winH - AlpakaStyle.PAD - listY
        return Frame(winX, winY, winW, winH, listX, listY, listW, listH, searchY)
    }

    private fun rightBtnX(f: Frame) = f.winX + f.winW - HEADER_BTN_W - AlpakaStyle.PAD
    private fun leftBtnX(f: Frame) = rightBtnX(f) - HEADER_BTN_W - 4
    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) = AlpakaStyle.inside(mx, my, x, y, w, h)

    // Positions within a row, shared by drawing and clicking.
    private fun delX(rowX: Int, rowW: Int) = rowX + rowW - SMALL_BTN - 3
    private fun openX(rowX: Int, rowW: Int) = delX(rowX, rowW) - SMALL_BTN - 2
    private fun gripX(rowX: Int) = rowX + 4
    private fun swatchX(rowX: Int) = gripX(rowX) + GRIP_W + 6
    private fun tagNameX(rowX: Int) = swatchX(rowX) + SWATCH_W + 8
    private fun tagNameW(rowX: Int, rowW: Int) = delX(rowX, rowW) - USES_W - 8 - tagNameX(rowX)

    /** The notes the search finds, newest first; worked out again only when the search or the notes change. */
    private fun notes(): List<PlayerNote> {
        val query = search.text.trim().lowercase(Locale.ROOT)
        if (query == shownFor && shownVersion == PlayerNotesStore.version) return shownNotes
        shownFor = query
        shownVersion = PlayerNotesStore.version
        val all = PlayerNotesStore.all().sortedByDescending { it.updated }
        shownNotes = if (query.isEmpty()) all else all.filter { matches(it, query) }
        return shownNotes
    }

    private fun matches(note: PlayerNote, query: String): Boolean =
        note.name.lowercase(Locale.ROOT).contains(query)
            || note.formerNames.any { it.lowercase(Locale.ROOT).contains(query) }
            || note.text.lowercase(Locale.ROOT).contains(query)
            || PlayerNotesStore.tagsOf(note).any { it.name.lowercase(Locale.ROOT).contains(query) }

    /** The name typed into the search, when it could be a player without a note yet: offered as a new note. */
    private fun newName(): String? {
        val typed = search.text.trim()
        if (!PlayerNames.isName(typed) || PlayerNotesStore.findByName(typed) != null) return null
        return typed
    }

    private fun contentHeight(): Int =
        if (showTags) TAG_HINT_H + PlayerNotesStore.tags.size * (TAG_H + GAP) + ADD_H + 4
        else {
            val n = notes().size
            val add = if (newName() != null) ADD_H + GAP else 0
            add + (if (n == 0) EMPTY_H else n * (NOTE_H + GAP)) + 4
        }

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
        AlpakaStyle.backdrop(graphics, this.width, this.height)
        val pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height)
        val f = frame()
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()

        AlpakaStyle.panel(graphics, f.winX, f.winY, f.winW, f.winH)
        AlpakaStyle.header(graphics, this.font, if (showTags) "Note Tags" else "Player Notes", f.winX, f.winY, f.winW)
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (!tagsOnly) {
            AlpakaStyle.button(graphics, this.font, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H,
                if (showTags) "Notes" else "Tags", inside(mx, my, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PLAIN)
        }
        AlpakaStyle.button(graphics, this.font, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H, "Done",
            inside(mx, my, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H), ButtonKind.PRIMARY)

        if (!showTags) {
            AlpakaStyle.textField(graphics, this.font, f.listX, f.searchY, f.listW, FIELD_H, search, null,
                "Search Names, Tags and Notes", searchFocused, inside(mx, my, f.listX, f.searchY, f.listW, FIELD_H), caretFrom)
        }

        maxScrollY = max(0.0, (contentHeight() - f.listH).toDouble())
        targetScrollY = targetScrollY.coerceIn(0.0, maxScrollY)
        scrollY += (targetScrollY - scrollY) * min(1.0, deltaSec * 14.0)

        val inList = inside(mx, my, f.listX, f.listY, f.listW, f.listH)
        graphics.enableScissor(f.listX, f.listY, f.listX + f.listW, f.listY + f.listH)
        if (showTags) drawTags(graphics, f, mx, my, inList) else drawNotes(graphics, f, mx, my, inList)
        AlpakaStyle.scrollFades(graphics, f.listX, f.listY, f.listW, f.listH, scrollY > 0.5, scrollY < maxScrollY - 0.5)
        graphics.disableScissor()

        AlpakaStyle.endOpen(graphics, pushed)
        AlpakaNotifications.renderOverScreen(graphics)
    }

    private fun top(f: Frame) = f.listY + 2 - scrollY.toInt()

    private fun drawNotes(graphics: GuiGraphicsExtractor, f: Frame, mx: Double, my: Double, inList: Boolean) {
        var y = top(f)
        val x = f.listX
        val w = f.listW
        newName()?.let { name ->
            addRow(graphics, x, y, w, ADD_H, "Note on $name", inList && inside(mx, my, x, y, w, ADD_H))
            y += ADD_H + GAP
        }
        val notes = notes()
        if (notes.isEmpty()) {
            val lines = if (PlayerNotesStore.isEmpty()) listOf(
                "No notes yet. Right-click a name in chat, press the Player Notes",
                "key over a Party Finder group, or type /anote <player>.")
            else listOf("No note matches the search.")
            lines.forEachIndexed { i, line ->
                graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, line, w - 8)), x + 4, y + 4 + i * 11,
                    AlpakaStyle.TEXT_SOFT, false)
            }
            return
        }
        for (note in notes) {
            if (y + NOTE_H >= f.listY && y <= f.listY + f.listH) {
                drawNoteRow(graphics, note, x, y, w, mx, my, inList && inside(mx, my, x, y, w, NOTE_H))
            }
            y += NOTE_H + GAP
        }
    }

    private fun drawNoteRow(graphics: GuiGraphicsExtractor, note: PlayerNote, x: Int, y: Int, w: Int,
                            mx: Double, my: Double, hovered: Boolean) {
        ModernGuiUtils.drawRoundedRect(graphics, x, y, w, NOTE_H, AlpakaStyle.CARD_RADIUS,
            if (hovered) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
        NoteHeads.draw(graphics, note.name, note.id(), note, x + 6, y + (NOTE_H - HEAD) / 2, HEAD)
        val textX = x + 6 + HEAD + 7
        val right = openX(x, w) - 6
        val name = note.name.ifEmpty { "Unknown" }
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, name, right - textX)), textX, y + 5, AlpakaStyle.TEXT, false)
        // The tags after the name, in their colors, as far as there is room.
        var tx = textX + GuiFont.width(this.font, name) + 8
        for (tag in PlayerNotesStore.tagsOf(note)) {
            val label = tag.name
            val lw = GuiFont.width(this.font, label)
            if (tx + 7 + lw > right) break
            ModernGuiUtils.drawRoundedRect(graphics, tx, y + 7, 4, 4, 2, tag.color or 0xFF000000.toInt())
            graphics.text(this.font, GuiFont.text(label), tx + 7, y + 5, AlpakaStyle.TEXT_SOFT, false)
            tx += 7 + lw + 8
        }
        val sub = when {
            note.text.isNotBlank() -> note.text.trim()
            note.formerNames.isNotEmpty() -> "Formerly " + note.formerNames.reversed().joinToString(", ")
            else -> ""
        }
        if (sub.isNotEmpty()) {
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, sub, right - textX)), textX, y + 16,
                AlpakaStyle.TEXT_MUTED, false)
        }
        val btnY = y + (NOTE_H - SMALL_BTN) / 2
        AlpakaStyle.chevronButton(graphics, openX(x, w), btnY, SMALL_BTN, false, hovered && inside(mx, my, openX(x, w), btnY, SMALL_BTN, SMALL_BTN), true)
        AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, hovered && inside(mx, my, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
    }

    private fun drawTags(graphics: GuiGraphicsExtractor, f: Frame, mx: Double, my: Double, inList: Boolean) {
        var y = top(f)
        val x = f.listX
        val w = f.listW
        graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font,
            "The first tag of a note in this list colors its symbol. Drag to reorder.", w - 8)), x + 4, y + 3, AlpakaStyle.TEXT_SOFT, false)
        y += TAG_HINT_H
        PlayerNotesStore.tags.forEachIndexed { i, tag ->
            val hovered = inList && inside(mx, my, x, y, w, TAG_H)
            ModernGuiUtils.drawRoundedRect(graphics, x, y, w, TAG_H, AlpakaStyle.CARD_RADIUS,
                if (hovered || dragging == i) AlpakaStyle.ROW_HOVER else AlpakaStyle.ROW)
            drawGrip(graphics, gripX(x), y + TAG_H / 2, if (dragging == i) ModernGuiUtils.getAccentColor()
                else if (hovered && mx < swatchX(x) - 2) AlpakaStyle.TEXT_SOFT else AlpakaStyle.TEXT_MUTED)
            AlpakaStyle.swatch(graphics, swatchX(x), y + (TAG_H - SWATCH_H) / 2, SWATCH_W, SWATCH_H, tag.color)
            val fieldY = y + (TAG_H - FIELD_H) / 2
            val editing = renaming == i
            val field = rename
            if (editing && field != null) {
                AlpakaStyle.textField(graphics, this.font, tagNameX(x), fieldY, tagNameW(x, w), FIELD_H, field, null, "Name", true, false, caretFrom)
            } else {
                AlpakaStyle.textField(graphics, this.font, tagNameX(x), fieldY, tagNameW(x, w), FIELD_H, tag.name, "Name", false,
                    hovered && inside(mx, my, tagNameX(x), fieldY, tagNameW(x, w), FIELD_H), caretFrom)
            }
            val uses = PlayerNotesStore.uses(tag)
            val count = if (uses == 1) "1 Note" else "$uses Notes"
            graphics.text(this.font, GuiFont.text(count), delX(x, w) - 6 - GuiFont.width(this.font, count), y + (TAG_H - 8) / 2,
                AlpakaStyle.TEXT_MUTED, false)
            val btnY = y + (TAG_H - SMALL_BTN) / 2
            AlpakaStyle.trashButton(graphics, delX(x, w), btnY, SMALL_BTN, hovered && inside(mx, my, delX(x, w), btnY, SMALL_BTN, SMALL_BTN))
            y += TAG_H + GAP
        }
        if (PlayerNotesStore.tags.size < MAX_TAGS) addRow(graphics, x, y, w, ADD_H, "New Tag", inList && inside(mx, my, x, y, w, ADD_H))
    }

    /** Six dots to hold a tag by. */
    private fun drawGrip(graphics: GuiGraphicsExtractor, x: Int, cy: Int, color: Int) {
        for (row in -1..1) for (col in 0..1) ModernGuiUtils.drawRect(graphics, x + col * 3, cy + row * 3 - 1, 2, 2, color)
    }

    private fun addRow(graphics: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, label: String, hovered: Boolean) {
        val accent = ModernGuiUtils.getAccentColor()
        ModernGuiUtils.drawRoundedOutline(graphics, x, y, w, h, AlpakaStyle.CARD_RADIUS, if (hovered) accent else AlpakaStyle.DIVIDER)
        val color = if (hovered) accent else AlpakaStyle.TEXT_MUTED
        val shown = AlpakaStyle.ellipsize(this.font, label, w - 30)
        val lw = GuiFont.width(this.font, shown)
        val cx = x + w / 2
        AlpakaStyle.plus(graphics, (cx - lw / 2 - 6).toFloat(), y + h / 2f, 3f, color)
        graphics.text(this.font, GuiFont.text(shown), cx - lw / 2 + 2, y + (h - 8) / 2, color, false)
    }

    // ------------------------------------------------------------------ input

    override fun mouseClicked(event: MouseButtonEvent, isDoubleClick: Boolean): Boolean {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick)
        val mx = event.x()
        val my = event.y()
        val f = frame()
        val by = AlpakaStyle.headerButtonY(f.winY)
        if (inside(mx, my, rightBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            onClose()
            return true
        }
        if (!tagsOnly && inside(mx, my, leftBtnX(f), by, HEADER_BTN_W, AlpakaStyle.BUTTON_H)) {
            AlpakaStyle.click()
            endRename()
            showTags = !showTags
            searchFocused = !showTags
            scrollY = 0.0
            targetScrollY = 0.0
            return true
        }
        if (!showTags && inside(mx, my, f.listX, f.searchY, f.listW, FIELD_H)) {
            val was = searchFocused
            searchFocused = true
            caretFrom = System.currentTimeMillis()
            AlpakaStyle.clickTextField(this.font, search, null, f.listX, f.listW, mx, was, event.hasShiftDown())
            return true
        }
        if (!inside(mx, my, f.listX, f.listY, f.listW, f.listH)) {
            endRename()
            return super.mouseClicked(event, isDoubleClick)
        }
        if (showTags) clickTags(f, mx, my, event.hasShiftDown()) else clickNotes(f, mx, my)
        return true
    }

    private fun clickNotes(f: Frame, mx: Double, my: Double) {
        var y = top(f)
        val x = f.listX
        val w = f.listW
        newName()?.let { name ->
            if (inside(mx, my, x, y, w, ADD_H)) {
                AlpakaStyle.click()
                PlayerNotesFeature.openEditor(this, listOf(name))
                return
            }
            y += ADD_H + GAP
        }
        for (note in notes()) {
            if (inside(mx, my, x, y, w, NOTE_H)) {
                val btnY = y + (NOTE_H - SMALL_BTN) / 2
                AlpakaStyle.click()
                if (inside(mx, my, delX(x, w), btnY, SMALL_BTN, SMALL_BTN)) deleteNote(note)
                else this.minecraft?.gui?.setScreen(PlayerNoteScreen(this,
                    listOf(PlayerNotesFeature.Target(note.name, note.id() ?: PlayerNotesFeature.accountOf(note.name)))))
                return
            }
            y += NOTE_H + GAP
        }
    }

    private fun deleteNote(note: PlayerNote) {
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete Note",
            "Your note on ${note.name.ifEmpty { "this player" }}, its tags and its text, is deleted. This cannot be undone.", "Delete", true) {
            PlayerNotesStore.remove(note)
            touched = true
        })
    }

    private fun clickTags(f: Frame, mx: Double, my: Double, shift: Boolean) {
        var y = top(f) + TAG_HINT_H
        val x = f.listX
        val w = f.listW
        val clickedFrom = renaming
        endRename()
        for ((i, tag) in PlayerNotesStore.tags.withIndex()) {
            if (inside(mx, my, x, y, w, TAG_H)) {
                val btnY = y + (TAG_H - SMALL_BTN) / 2
                val fieldY = y + (TAG_H - FIELD_H) / 2
                when {
                    inside(mx, my, delX(x, w), btnY, SMALL_BTN, SMALL_BTN) -> {
                        AlpakaStyle.click()
                        deleteTag(tag)
                    }
                    mx < swatchX(x) - 2 -> dragging = i
                    inside(mx, my, swatchX(x) - 2, y, SWATCH_W + 4, TAG_H) -> {
                        AlpakaStyle.click()
                        this.minecraft?.gui?.setScreen(ColorPickerScreen(this, "Tag Color", tag.color, NoteTag.DEFAULT_COLOR) { color ->
                            tag.color = color or 0xFF000000.toInt()
                            PlayerNotesStore.changed()
                            touched = true
                        })
                    }
                    inside(mx, my, tagNameX(x), fieldY, tagNameW(x, w), FIELD_H) -> {
                        val was = clickedFrom == i
                        renaming = i
                        caretFrom = System.currentTimeMillis()
                        val field = if (was) rename ?: newRename(tag) else newRename(tag)
                        rename = field
                        AlpakaStyle.clickTextField(this.font, field, null, tagNameX(x), tagNameW(x, w), mx, was, shift)
                    }
                }
                return
            }
            y += TAG_H + GAP
        }
        if (PlayerNotesStore.tags.size < MAX_TAGS && inside(mx, my, x, y, w, ADD_H)) {
            AlpakaStyle.click()
            val tag = PlayerNotesStore.addTag(PlayerNotesStore.freeTagName("New Tag"), NoteTag.DEFAULT_COLOR)
            renaming = PlayerNotesStore.tags.indexOf(tag)
            rename = newRename(tag).also { it.selectAll() }
            caretFrom = System.currentTimeMillis()
            targetScrollY = Double.MAX_VALUE
        }
    }

    private fun newRename(tag: NoteTag) = EditableText(NoteTag.MAX_NAME)
        .filter { it >= 32 && it != 127 && it != '§'.code }
        .also { it.setText(tag.name) }

    /** Writes the typed name back; an emptied name keeps the old one. */
    private fun endRename() {
        val i = renaming
        val field = rename
        renaming = -1
        rename = null
        if (i < 0 || field == null) return
        val tag = PlayerNotesStore.tags.getOrNull(i) ?: return
        val name = PlayerNotesStore.cleanText(field.text, NoteTag.MAX_NAME)
        if (name.isEmpty() || name == tag.name) return
        tag.name = name
        PlayerNotesStore.changed()
        touched = true
    }

    /** A tag on notes is only deleted after asking: notes left with nothing go with it. */
    private fun deleteTag(tag: NoteTag) {
        val remove = Runnable {
            PlayerNotesStore.removeTag(tag)
            touched = true
        }
        val uses = PlayerNotesStore.uses(tag)
        if (uses == 0) return remove.run()
        this.minecraft?.gui?.setScreen(AlpakaConfirmScreen(this, "Delete ${tag.name}",
            "It is taken off ${if (uses == 1) "1 note" else "$uses notes"}; a note left without tags or text is deleted with it. This cannot be undone.",
            "Delete", true, remove))
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        if (dragging >= 0 && showTags) {
            val f = frame()
            val to = ((event.y() - (top(f) + TAG_HINT_H)) / (TAG_H + GAP)).toInt().coerceIn(0, PlayerNotesStore.tags.size - 1)
            if (to != dragging) {
                PlayerNotesStore.moveTag(dragging, to)
                dragging = to
                touched = true
            }
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        dragging = -1
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (scrollY == 0.0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        targetScrollY = (targetScrollY - scrollY * 24.0).coerceIn(0.0, maxScrollY)
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val field = if (renaming >= 0) rename else if (!showTags && searchFocused) search else null
        if (field != null) {
            if (field.insert(event.codepoint())) onTyped()
            caretFrom = System.currentTimeMillis()
            return true
        }
        return super.charTyped(event)
    }

    private fun onTyped() {
        if (renaming < 0) {
            scrollY = 0.0
            targetScrollY = 0.0
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val key = event.key()
        if (renaming >= 0) {
            when (key) {
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_TAB -> endRename()
                InputConstants.KEY_ESCAPE -> {
                    // Escape leaves the name as it was.
                    renaming = -1
                    rename = null
                }
                else -> rename?.keyPressed(event)
            }
            caretFrom = System.currentTimeMillis()
            return true
        }
        if (key == InputConstants.KEY_ESCAPE && showTags && !tagsOnly) {
            showTags = false
            searchFocused = true
            return true
        }
        if (!showTags && searchFocused && key != InputConstants.KEY_ESCAPE) {
            if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                // Enter opens what the search found: the one note, or a new note on the typed name.
                val notes = notes()
                val name = newName()
                when {
                    notes.size == 1 && name == null -> this.minecraft?.gui?.setScreen(PlayerNoteScreen(this,
                        listOf(PlayerNotesFeature.Target(notes[0].name, notes[0].id() ?: PlayerNotesFeature.accountOf(notes[0].name)))))
                    name != null && notes.isEmpty() -> PlayerNotesFeature.openEditor(this, listOf(name))
                }
                return true
            }
            val before = search.text
            if (search.keyPressed(event)) {
                if (search.text != before) onTyped()
                caretFrom = System.currentTimeMillis()
                return true
            }
        }
        return super.keyPressed(event)
    }

    override fun onClose() {
        this.minecraft?.gui?.setScreen(PlayerNotesFeature.returnTo(parent))
    }

    override fun removed() {
        endRename()
        if (touched) {
            touched = false
            PlayerNotesFeature.notesChanged()
        }
        super.removed()
    }

    companion object {
        private const val WIN_W = 380
        private const val WIN_H = 300
        private const val MIN_W = 280
        private const val MIN_H = 180
        private const val MARGIN = 8
        private const val HEADER_BTN_W = 44
        private const val FIELD_H = 16
        private const val NOTE_H = 28
        private const val TAG_H = 20
        private const val ADD_H = 20
        private const val GAP = 3
        private const val EMPTY_H = 30
        private const val TAG_HINT_H = 15
        private const val HEAD = 16
        private const val SMALL_BTN = 14
        private const val GRIP_W = 5
        private const val SWATCH_W = 14
        private const val SWATCH_H = 10
        private const val USES_W = 50
        /** Enough for any sensible list; past it, chips stop fitting in the editor. */
        private const val MAX_TAGS = 24
    }
}
