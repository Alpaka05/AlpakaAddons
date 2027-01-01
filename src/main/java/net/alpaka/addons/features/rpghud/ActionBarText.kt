package net.alpaka.addons.features.rpghud

import java.util.Optional
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.util.StringDecomposer

/**
 * An overlay message taken apart: its plain text for [ActionBarParser], and the style of every
 * stretch of it, so any part can be cut out again as Hypixel colored it.
 *
 * Hypixel writes most of the action bar as old formatting codes inside one text; those are turned
 * into styles here, so the plain text holds no codes and a cut part needs none.
 */
class ActionBarText private constructor(val plain: String, private val runs: List<Run>) {

    private class Run(val start: Int, val end: Int, val style: Style)

    /** The characters [start] until [end] with their styles. */
    fun slice(start: Int, end: Int): MutableComponent {
        val out = Component.empty()
        for (run in runs) {
            val from = maxOf(run.start, start)
            val to = minOf(run.end, end)
            if (from < to) out.append(Component.literal(plain.substring(from, to)).withStyle(run.style))
        }
        return out
    }

    /** The text color at [index] as RGB, or null where the text has none of its own. */
    fun colorAt(index: Int): Int? = runs.firstOrNull { index >= it.start && index < it.end }?.style?.color?.value

    companion object {
        @JvmStatic
        fun of(message: Component): ActionBarText {
            val plain = StringBuilder()
            val runs = ArrayList<Run>()
            var runStart = 0
            var runStyle: Style? = null
            message.visitWithoutResult({ style, text ->
                StringDecomposer.iterateFormatted(text, style) { _, charStyle, codePoint ->
                    if (charStyle != runStyle) {
                        runStyle?.let { if (plain.length > runStart) runs += Run(runStart, plain.length, it) }
                        runStart = plain.length
                        runStyle = charStyle
                    }
                    plain.appendCodePoint(codePoint)
                    true
                }
                Optional.empty()
            }, Style.EMPTY)
            runStyle?.let { if (plain.length > runStart) runs += Run(runStart, plain.length, it) }
            return ActionBarText(plain.toString(), runs)
        }
    }
}
