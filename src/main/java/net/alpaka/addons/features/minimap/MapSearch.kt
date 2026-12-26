package net.alpaka.addons.features.minimap

import com.mojang.blaze3d.platform.InputConstants
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.EditableText
import net.alpaka.addons.features.waypoints.Islands
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent

/**
 * The search on the full map: a slip of paper in its upper right corner to write a name on, and under it
 * the NPCs that have it ([NpcSearch]). With nothing written it lists everyone on the island. [distance]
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

    private fun right(l: MapSheet.Layout) = l.closeX - 5
    private fun width(l: MapSheet.Layout) = if (open) minOf(LIST_W, right(l) - l.stampX - MapSheet.STAMP - 6) else FIELD_W
    private fun left(l: MapSheet.Layout) = right(l) - width(l)
    private fun top(l: MapSheet.Layout) = l.stampY(0) + (MapSheet.STAMP - MapSheet.LABEL_H) / 2
    private fun listTop(l: MapSheet.Layout) = top(l) + MapSheet.LABEL_H + 2
    /** How many NPCs the list has room for. */
    private fun rows(l: MapSheet.Layout) = ((l.mapY + l.mapH - 6 - listTop(l) - 2 * PAD) / ROW).coerceIn(1, MOST_ROWS)
    private fun listHeight(l: MapSheet.Layout) = minOf(rows(l), maxOf(1, hits.size)) * ROW + 2 * PAD

    private fun onField(l: MapSheet.Layout, x: Double, y: Double) =
        x >= left(l) && x < right(l) && y >= top(l) && y < top(l) + MapSheet.LABEL_H

    private fun onList(l: MapSheet.Layout, x: Double, y: Double) =
        open && x >= left(l) && x < right(l) && y >= listTop(l) && y < listTop(l) + listHeight(l)

    /** Whether the search is what is under the mouse there, not the map. */
    fun covers(l: MapSheet.Layout, x: Double, y: Double) = onField(l, x, y) || onList(l, x, y)

    private fun rowAt(l: MapSheet.Layout, x: Double, y: Double): Int {
        if (!onList(l, x, y)) return -1
        val row = Math.floorDiv((y - listTop(l) - PAD).toInt(), ROW)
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

    fun draw(g: GuiGraphicsExtractor, sink: AlpakaGuiElementSink, font: Font, l: MapSheet.Layout, toScreen: Float, mx: Double, my: Double) {
        val x = left(l)
        val y = top(l)
        val hovered = onField(l, mx, my)
        MapSheet.slip(g, sink, x, y, width(l), MapSheet.LABEL_H, toScreen)
        MapSheet.icon(g, MapSheet.Icon.SEARCH, x + 3f, y + 2f, 9f, if (hovered || open) MapSheet.RED else MapSheet.INK)
        val textX = x + TEXT_X
        if (input.isEmpty || !open) g.text(font, MapSheet.text("Find an NPC"), textX, y + 3, if (hovered && !open) MapSheet.INK else MapSheet.INK_FAINT, false)
        if (!open) return
        refresh()
        field(g, font, textX, y, right(l) - 5)

        val listY = listTop(l)
        MapSheet.slip(g, sink, x, listY, width(l), listHeight(l), toScreen)
        if (hits.isEmpty()) {
            val text = if (input.isEmpty) "No NPCs known here" else "No NPC by that name"
            g.text(font, MapSheet.text(text), x + PAD + 4, listY + PAD + 2, MapSheet.INK_FAINT, false)
            return
        }
        val moved = mx != lastX || my != lastY
        lastX = mx
        lastY = my
        val under = rowAt(l, mx, my)
        if (moved && under >= 0) chosen = under
        val shown = rows(l)
        scroll = scroll.coerceIn(0, maxOf(0, hits.size - shown))
        for (row in 0 until minOf(shown, hits.size)) row(g, font, l, listY + PAD + row * ROW, hits[scroll + row], scroll + row == chosen, toScreen)
        if (hits.size > shown) {
            val track = shown * ROW
            val length = maxOf(6, track * shown / hits.size)
            val at = listY + PAD + (track - length) * scroll / (hits.size - shown)
            g.fill(right(l) - 4, at, right(l) - 3, at + length, MapSheet.INK_FAINT)
        }
    }

    private fun field(g: GuiGraphicsExtractor, font: Font, x: Int, y: Int, end: Int) {
        val text = input.text
        val caret = width(font, text.substring(0, input.caret))
        // Longer than the slip, it is shown from where the caret still is on it.
        val shift = maxOf(0, caret + 2 - (end - x))
        g.enableScissor(x, y, end, y + MapSheet.LABEL_H)
        if (input.hasSelection()) {
            g.fill(x - shift + width(font, text.substring(0, input.selectionStart)), y + 2,
                x - shift + width(font, text.substring(0, input.selectionEnd)), y + MapSheet.LABEL_H - 2, SELECTED)
        }
        if (text.isNotEmpty()) g.text(font, MapSheet.text(text), x - shift, y + 3, MapSheet.INK, false)
        if ((System.currentTimeMillis() - caretFrom) / 500 % 2 == 0L) g.fill(x - shift + caret, y + 2, x - shift + caret + 1, y + MapSheet.LABEL_H - 2, MapSheet.RED)
        g.disableScissor()
    }

    private fun row(g: GuiGraphicsExtractor, font: Font, l: MapSheet.Layout, y: Int, hit: NpcSearch.Hit, chosen: Boolean, toScreen: Float) {
        val x = left(l) + PAD
        val end = right(l) - PAD - 4
        if (chosen) g.fill(x, y, end + 2, y + ROW, SELECTED)
        NpcHeads.draw(g, hit.npc.head, x + 7f, y + ROW / 2f, maxOf(1, Math.round(toScreen)), toScreen, if (chosen) MapSheet.RED else MapSheet.INK)
        val here = hit.island == searchedOn
        // The name goes first; an island is known by its beginning too.
        val room = end - (x + 15) - 5
        val name = MapSheet.fit(font, hit.npc.name, room - 40)
        val where = MapSheet.fit(font, if (here) "${distance(hit.npc).toInt()}m" else hit.island, room - font.width(name))
        g.text(font, where, end - font.width(where), y + 2, MapSheet.INK_FAINT, false)
        g.text(font, name, x + 15, y + 2, if (chosen) MapSheet.RED else MapSheet.INK, false)
    }

    private fun width(font: Font, text: String) = if (text.isEmpty()) 0 else font.width(MapSheet.text(text))

    // --------------------------------------------------------------------------------- input

    /** Whether the click was the search's; one beside it closes it and goes on to the map. */
    fun clicked(l: MapSheet.Layout, font: Font, x: Double, y: Double, shift: Boolean): Boolean {
        if (onField(l, x, y)) {
            if (!open) open()
            else input.setCaretFromX((x - left(l) - TEXT_X).toInt(), { width(font, it) }, shift)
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
        if (row < 0) intArrayOf((left(l) + right(l)) / 2, top(l) + 6) else intArrayOf((left(l) + right(l)) / 2, listTop(l) + PAD + row * ROW + ROW / 2)

    private companion object {
        const val FIELD_W = 84
        const val LIST_W = 172
        const val TEXT_X = 15
        const val ROW = 13
        const val PAD = 3
        const val MOST_ROWS = 14
        const val SELECTED = 0x309E2A21
    }
}
