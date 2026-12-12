package net.alpaka.addons.features.dungeonmobs

import net.alpaka.addons.features.dungeon.puzzle.HigherOrLowerTag
import net.alpaka.addons.utils.SkyblockUtils

/** Reads Hypixel's dungeon mob name tags, `✯ Zombie Commander 1.2M❤` for a starred one. */
object StarredMobs {

    private const val STAR = '✯'
    private const val HEART = '❤'

    /**
     * Minibosses are player NPCs by these names, Skyblocker's list; the Angry Archaeologist is
     * "Diamond Guy" underneath.
     */
    private val MINIBOSSES = setOf("Lost Adventurer", "Shadow Assassin", "Diamond Guy", "Frozen Adventurer")

    /** Whether [name] is the name tag of a starred mob. */
    @JvmStatic
    fun isStarredTag(name: String): Boolean {
        // Stripping colors only removes characters, so a raw name without the star or the heart
        // cannot have them after; most stands in a dungeon are other tags, skipped before scanning.
        val heartPos = name.lastIndexOf(HEART)
        if (heartPos < 0) return false
        val starPos = name.indexOf(STAR)
        if (starPos < 0) return false
        return endsWithHealth(name) && hasVisibleStar(name, starPos)
    }

    /**
     * Whether [name] is the name tag of a mob without a star, the kind Hide Non-Starred Name Tags hides.
     * The Higher Or Lower blazes keep theirs: their health is what the puzzle is solved by.
     */
    @JvmStatic
    fun isPlainMobTag(name: String): Boolean {
        val heartPos = name.lastIndexOf(HEART)
        if (heartPos < 0 || !endsWithHealth(name)) return false
        val starPos = name.indexOf(STAR)
        if (starPos >= 0 && hasVisibleStar(name, starPos)) return false
        return !hasAlwaysShownOrBlazePuzzle(name, heartPos)
    }

    /**
     * Backward check for `\d[\d,.]*[kKmMbB]?❤$` on `SkyblockUtils.cleanColor(raw)` without allocating.
     * Mirrors `cleanColor` (`§.` dropping surrogate pairs whole, leaving line terminators untouched,
     * followed by Java `String.trim()` stripping `<= ' '`) and Java regex `$` (allowing one trailing
     * Unicode line terminator `\u0085`/`\u2028`/`\u2029`).
     */
    private fun endsWithHealth(raw: String): Boolean {
        var i = raw.length - 1
        // 1. Skip trailing ASCII <= ' ' (Java String.trim()) and formatting codes.
        while (i >= 0) {
            val next = skipEscapedBackward(raw, i)
            if (next != i) {
                i = next
                continue
            }
            val c = raw[i]
            if (c <= ' ') {
                i--
                continue
            }
            // Java regex '$' matches before a single trailing line terminator (\n/\r were already trimmed).
            if (SkyblockUtils.isLineTerminator(c)) {
                i--
                break
            }
            break
        }
        // 2. The visible character immediately before trailing trim/terminator must be ❤.
        while (i >= 0) {
            val next = skipEscapedBackward(raw, i)
            if (next != i) {
                i = next
                continue
            }
            if (raw[i] != HEART) return false
            i--
            break
        }
        if (i < 0) return false

        // 3. Optional single [kKmMbB] suffix, then zero or more [\d,.] containing at least one digit.
        var suffixAllowed = true
        while (i >= 0) {
            val next = skipEscapedBackward(raw, i)
            if (next != i) {
                i = next
                continue
            }
            val c = raw[i]
            if (c in '0'..'9') return true
            if (c == ',' || c == '.') {
                suffixAllowed = false
                i--
                continue
            }
            if (suffixAllowed && (c == 'k' || c == 'K' || c == 'm' || c == 'M' || c == 'b' || c == 'B')) {
                suffixAllowed = false
                i--
                continue
            }
            return false
        }
        return false
    }

    /**
     * If `raw[i]` is part of one or more `§.` codes stripped by [SkyblockUtils.cleanColor], returns
     * the index before the contiguous stripped run; otherwise returns `i`.
     */
    private fun skipEscapedBackward(raw: String, i: Int): Int {
        val c = raw[i]
        if (c == '§') {
            var start = i
            while (start > 0 && raw[start - 1] == '§') start--
            // Even contiguous runs of '§' pair completely into (§, §) and are stripped in one step;
            // an odd run leaves the trailing '§' literal.
            return if (((i - start + 1) and 1) == 0) start - 1 else i
        }
        if (i > 0 && raw[i - 1] == '§' && !SkyblockUtils.isLineTerminator(c)) {
            var start = i - 1
            while (start > 0 && raw[start - 1] == '§') start--
            if (((i - start) and 1) == 1) return start - 1
        }
        if (Character.isLowSurrogate(c) && i >= 2 && Character.isHighSurrogate(raw[i - 1]) && raw[i - 2] == '§') {
            var start = i - 2
            while (start > 0 && raw[start - 1] == '§') start--
            if (((i - 1 - start) and 1) == 1) return start - 1
        }
        return i
    }

    private fun oddSectionRunBefore(raw: String, pos: Int): Boolean {
        var run = 0
        var p = pos - 1
        while (p >= 0 && raw[p] == '§') {
            run++
            p--
        }
        return (run and 1) == 1
    }

    private fun hasVisibleStar(raw: String, firstPos: Int): Boolean {
        var pos = firstPos
        while (pos >= 0) {
            if (pos == 0 || raw[pos - 1] != '§' || !oddSectionRunBefore(raw, pos)) return true
            pos = raw.indexOf(STAR, pos + 1)
        }
        return false
    }

    /**
     * Checks the five always-shown miniboss/mimic names and Higher Or Lower blaze tags without
     * allocating on non-Blaze mobs.
     */
    private fun hasAlwaysShownOrBlazePuzzle(raw: String, endExclusive: Int): Boolean {
        var sawBlaze = false
        var i = 0
        while (i < endExclusive) {
            val c = raw[i]
            if (c == '§' && i + 1 < raw.length) {
                val next = raw[i + 1]
                if (!SkyblockUtils.isLineTerminator(next)) {
                    val pair = Character.isHighSurrogate(next) && i + 2 < raw.length && Character.isLowSurrogate(raw[i + 2])
                    i += if (pair) 3 else 2
                    continue
                }
            }
            when (c) {
                'L' -> if (matchesIgnoringFormatting(raw, i + 1, "ost Adventurer")) return true
                'S' -> if (matchesIgnoringFormatting(raw, i + 1, "hadow Assassin")) return true
                'A' -> if (matchesIgnoringFormatting(raw, i + 1, "ngry Archaeologist")) return true
                'F' -> if (matchesIgnoringFormatting(raw, i + 1, "rozen Adventurer")) return true
                'M' -> if (matchesIgnoringFormatting(raw, i + 1, "imic")) return true
                'B' -> if (!sawBlaze && matchesIgnoringFormatting(raw, i + 1, "laze")) sawBlaze = true
            }
            i++
        }
        return sawBlaze && HigherOrLowerTag.parse(SkyblockUtils.cleanColor(raw)) != null
    }

    /** Matches [rest] against [text] starting at [from], ignoring legacy '§.' pairs identically to cleanColor. */
    private fun matchesIgnoringFormatting(text: String, from: Int, rest: String): Boolean {
        val tLen = text.length
        val rLen = rest.length
        var at = from
        var matched = 0
        while (at < tLen) {
            val c = text[at]
            if (c == '§' && at + 1 < tLen) {
                val next = text[at + 1]
                if (!SkyblockUtils.isLineTerminator(next)) {
                    val pair = Character.isHighSurrogate(next) && at + 2 < tLen && Character.isLowSurrogate(text[at + 2])
                    at += if (pair) 3 else 2
                    continue
                }
            }
            if (c != rest[matched]) return false
            at++
            if (++matched == rLen) return true
        }
        return false
    }

    @JvmStatic
    fun isMiniboss(profileName: String?): Boolean = profileName in MINIBOSSES
}
