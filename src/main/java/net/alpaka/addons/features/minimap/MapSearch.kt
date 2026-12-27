package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.features.waypoints.Islands
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import kotlin.math.floor

/**
 * The search on the full map: a field over its right end to write a name in, and under it the
 * NPCs that have it ([NpcSearch]). With nothing written it lists everyone on the island. [distance]
 * is how far an NPC of this island is from the player, [picked] what choosing one does.
 */
class MapSearch(private val distance: (Npc) -> Double, private val picked: (NpcSearch.Hit) -> Unit) {
    var open = false
        private set

    private val input = EditableText(32).filter { it >= 32 && it != 127 && it != '§'.code }
    private var hits: List<NpcSearch.Hit> = emptyList()
    private var searched: String? = null
    private var searchedOn: String? = null
    private var chosen = 0
    private var scroll = 0
    private var caretFrom = 0L
    /** Where the mouse was last: only a mouse that moves takes the choice from the arrow keys. */
    private var lastX = Double.NaN
    private var lastY = Double.NaN

    fun open() {
        if (open) return
        open = true
        input.setText("")
        searched = null
        caretFrom = System.currentTimeMillis()
    }

    fun close() {
        open = false
        hits = emptyList()
    }

    private fun right(l: MapSheet.Layout) = l.fieldX + MapSheet.FIELD_W
    /** The list is wider than the field, for names and islands. */
    private fun width(l: MapSheet.Layout) = minOf(LIST_W, right(l) - l.mapX - 4)
    private fun left(l: MapSheet.Layout) = right(l) - width(l)
    private fun listTop(l: MapSheet.Layout) = l.fieldY + MapSheet.FIELD_H + 6
    /** How many NPCs the list has room for. */
    private fun rows(l: MapSheet.Layout) = ((l.insideBottom - listTop(l)) / ROW).coerceIn(1, MOST_ROWS)
    private fun listHeight(l: MapSheet.Layout) = minOf(rows(l), maxOf(1, hits.size)) * ROW

    private fun onField(l: MapSheet.Layout, x: Double, y: Double) =
        x >= l.fieldX && x < right(l) && y >= l.fieldY && y < l.fieldY + MapSheet.FIELD_H

    private fun onList(l: MapSheet.Layout, x: Double, y: Double) =
        open && x >= left(l) - PAD && x < right(l) + PAD && y >= listTop(l) - PAD && y < listTop(l) + listHeight(l) + PAD

    /** Whether the search is what is under the mouse there, not the map. */
    fun covers(l: MapSheet.Layout, x: Double, y: Double) = onField(l, x, y) || onList(l, x, y)

    private fun rowAt(l: MapSheet.Layout, x: Double, y: Double): Int {
        if (!onList(l, x, y)) return -1
        val row = Math.floorDiv(floor(y - listTop(l)).toInt(), ROW)
        return if (row in 0 until rows(l) && scroll + row < hits.size) scroll + row else -1
    }

    /** Looks again when something else is written, or the island got its name or is another one. */
    private fun refresh() {
        val here = Islands.current()
        if (input.text == searched && here == searchedOn) return
        searched = input.text
        searchedOn = here
        hits = NpcSearch.find(input.text, here, NpcLocations.all(here), distance)
        chosen = 0
        scroll = 0
    }

    private fun choose(index: Int, l: MapSheet.Layout) {
        chosen = index.coerceIn(0, maxOf(0, hits.size - 1))
        scroll = scroll.coerceIn(maxOf(0, chosen - rows(l) + 1), chosen)
    }

    // ------------------------------------------------------------------------------- drawing

    fun draw(g: GuiGraphicsExtractor, font: Font, l: MapSheet.Layout, toScreen: Float, mx: Double, my: Double) {
        val hovered = onField(l, mx, my)
        MapSheet.field(g, l, hovered || open)
        val textX = l.fieldX + TEXT_X
        val textY = l.fieldY + 3
        if (input.isEmpty || !open) g.text(font, "Find an NPC", textX, textY, if (hovered && !open) MapSheet.WHITE else HINT, false)
        if (!open) return
        refresh()
        field(g, font, textX, textY, right(l) - 3)

        val x = left(l)
        val y = listTop(l)
        MapSheet.box(g, x, y, width(l), listHeight(l))
        if (hits.isEmpty()) {
            g.text(font, if (input.isEmpty) "No NPCs known here" else "No NPC by that name", x + 2, y + 2, MapSheet.GRAY, false)
            return
        }
        val moved = mx != lastX || my != lastY
        lastX = mx
        lastY = my
        val under = rowAt(l, mx, my)
        if (moved && under >= 0) chosen = under
        val shown = rows(l)
        scroll = scroll.coerceIn(0, maxOf(0, hits.size - shown))
        for (row in 0 until minOf(shown, hits.size)) row(g, font, l, y + row * ROW, hits[scroll + row], scroll + row == chosen, toScreen)
        if (hits.size > shown) {
            val track = shown * ROW
            val length = maxOf(10, track * shown / hits.size)
            MapSheet.scroller(g, right(l) - 3, y + (track - length) * scroll / (hits.size - shown), length)
        }
    }

    private fun field(g: GuiGraphicsExtractor, font: Font, x: Int, y: Int, end: Int) {
        val text = input.text
        val caret = font.width(text.substring(0, input.caret))
        // Longer than the field, it is shown from where the caret still is in it.
        val shift = maxOf(0, caret + 2 - (end - x))
        g.enableScissor(x, y - 2, end, y + 10)
        if (input.hasSelection()) {
            g.fill(x - shift + font.width(text.substring(0, input.selectionStart)), y - 1,
                x - shift + font.width(text.substring(0, input.selectionEnd)), y + 9, SELECTED)
        }
        if (text.isNotEmpty()) g.text(font, text, x - shift, y, TYPED, false)
        if ((System.currentTimeMillis() - caretFrom) / 300 % 2 == 0L) {
            // As in the game's own fields: a line under the next letter, or between two.
            if (input.caret == text.length) g.text(font, "_", x - shift + caret, y, TYPED, false)
            else g.fill(x - shift + caret - 1, y - 1, x - shift + caret, y + 9, TYPED)
        }
        g.disableScissor()
    }

    private fun row(g: GuiGraphicsExtractor, font: Font, l: MapSheet.Layout, y: Int, hit: NpcSearch.Hit, chosen: Boolean, toScreen: Float) {
        val x = left(l)
        val end = right(l) - 5
        NpcHeads.draw(g, hit.npc.head, x + 5f, y + ROW / 2f, maxOf(1, Math.round(toScreen)), toScreen, MapSheet.BLACK)
        val here = hit.island == searchedOn
        // The name goes first; an island is known by its beginning too.
        val room = end - (x + NAME_X) - 6
        val name = MapSheet.fit(font, hit.npc.name, room - 40)
        val where = MapSheet.fit(font, if (here) "${distance(hit.npc).toInt()}m" else hit.island, room - font.width(name))
        g.text(font, where, end - font.width(where), y + 2, HINT, true)
        g.text(font, name, x + NAME_X, y + 2, if (chosen) MapSheet.YELLOW else MapSheet.WHITE, true)
    }

    // --------------------------------------------------------------------------------- input

    /** Whether the click was the search's; one beside it closes it and goes on to the map. */
    fun clicked(l: MapSheet.Layout, font: Font, x: Double, y: Double, shift: Boolean): Boolean {
        if (onField(l, x, y)) {
            if (!open) open()
            else input.setCaretFromX((x - l.fieldX - TEXT_X).toInt(), font::width, shift)
            caretFrom = System.currentTimeMillis()
            return true
        }
        if (!open) return false
        if (onList(l, x, y)) {
            rowAt(l, x, y).let { if (it >= 0) pick(it) }
            return true
        }
        close()
        return false
    }

    fun scrolled(l: MapSheet.Layout, x: Double, y: Double, by: Double): Boolean {
        if (!covers(l, x, y)) return false
        // The row under a mouse that stays where it is changes, so it is looked for again.
        lastX = Double.NaN
        scroll = (scroll - Math.signum(by).toInt() * 2).coerceIn(0, maxOf(0, hits.size - rows(l)))
        return true
    }

    fun typed(codePoint: Int): Boolean {
        if (!open) return false
        input.insert(codePoint)
        caretFrom = System.currentTimeMillis()
        return true
    }

    /** While it is open every key is the search's: the letters are typed, whatever they do elsewhere. */
    fun key(l: MapSheet.Layout, event: KeyEvent): Boolean {
        if (!open) return false
        // A name typed and confirmed within one frame has not been looked for yet.
        refresh()
        when (event.key()) {
            InputConstants.KEY_ESCAPE -> close()
            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> pick(chosen)
            InputConstants.KEY_DOWN -> choose(chosen + 1, l)
            InputConstants.KEY_UP -> choose(chosen - 1, l)
            InputConstants.KEY_PAGEDOWN -> choose(chosen + rows(l), l)
            InputConstants.KEY_PAGEUP -> choose(chosen - rows(l), l)
            else -> {
                input.keyPressed(event)
                caretFrom = System.currentTimeMillis()
            }
        }
        return true
    }

    private fun pick(index: Int) {
        val hit = hits.getOrNull(index) ?: return
        close()
        picked(hit)
    }

    /** For the screenshot tour: the middle of the field, or of row [row] of the list. */
    fun devPoint(l: MapSheet.Layout, row: Int): IntArray =
        if (row < 0) intArrayOf(l.fieldX + MapSheet.FIELD_W / 2, l.fieldY + 6) else intArrayOf((left(l) + right(l)) / 2, listTop(l) + row * ROW + ROW / 2)

    private companion object {
        const val LIST_W = 206
        const val TEXT_X = 17
        const val NAME_X = 14
        const val ROW = 12
        /** How far the box reaches past the list. */
        const val PAD = 3
        const val MOST_ROWS = 14
        // The game's own colors for what is typed, what is not yet, and what is marked.
        const val TYPED = 0xFFE0E0E0.toInt()
        const val HINT = 0xFF808080.toInt()
        const val SELECTED = 0xFF0000FF.toInt()
    }
}
