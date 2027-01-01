package net.alpaka.addons.features.profittracker

/** One line of the "[Sacks]" message's hover text: "+12 Enchanted Coal (Mining Sack)". */
class SackChange private constructor(val delta: Long, val item: String) {
    companion object {
        private val LINE = Regex("^\\s*([+-][\\d,]+) (.+?) \\((.+)\\)\\s*$")

        /** The change a hover line names, or null for a line that is not one (the totals, the hint at the end). */
        fun parse(line: String): SackChange? {
            val match = LINE.find(line) ?: return null
            val delta = match.groupValues[1].replace(",", "").removePrefix("+").toLongOrNull() ?: return null
            return SackChange(delta, match.groupValues[2].trim())
        }
    }
}
