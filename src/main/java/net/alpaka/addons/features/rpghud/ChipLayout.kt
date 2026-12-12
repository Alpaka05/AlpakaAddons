package net.alpaka.addons.features.rpghud

/**
 * Where the chips stand: three groups in rows that count upward from the bars.
 *
 * The first row has three anchors - one group from the left edge, one from the right, one centered.
 * Whatever does not fit there goes into rows above: a side group too long for the row is broken
 * into lines, a right line that would run into the left one waits for the next row, and the center
 * group's first line stays in the first row as long as it fits between the two sides - moved off
 * the middle as far as it must, since a row more costs the held item's name its line. Every chip
 * gets a place inside the width; none is dropped, cut or laid over another.
 */
internal object ChipLayout {

    /** For every chip of a group its left edge and its row, and how many rows stand above the first. */
    class Result(
        val leftX: IntArray, val leftRow: IntArray,
        val centerX: IntArray, val centerRow: IntArray,
        val rightX: IntArray, val rightRow: IntArray,
        val rowsAbove: Int,
    )

    private class Line(val from: Int, val to: Int, val width: Int)

    /**
     * @param left chip widths from the left edge inward
     * @param right chip widths from the right edge inward
     * @param width the row's width; no chip is wider
     */
    fun lay(left: IntArray, center: IntArray, right: IntArray, width: Int, gap: Int): Result {
        val result = Result(
            IntArray(left.size), IntArray(left.size), IntArray(center.size), IntArray(center.size),
            IntArray(right.size), IntArray(right.size), 0,
        )
        val leftLines = wrap(left, width, gap)
        val rightLines = wrap(right, width, gap)
        var used = 0
        var firstRowLeft = 0
        var firstRowRight = 0
        var l = 0
        var r = 0
        while (l < leftLines.size || r < rightLines.size) {
            val leftLine = leftLines.getOrNull(l)
            var rightLine = rightLines.getOrNull(r)
            if (leftLine != null && rightLine != null && leftLine.width + gap + rightLine.width > width) rightLine = null
            if (leftLine != null) {
                var x = 0
                for (i in leftLine.from until leftLine.to) {
                    result.leftX[i] = x
                    result.leftRow[i] = used
                    x += left[i] + gap
                }
                l++
            }
            if (rightLine != null) {
                var x = width
                for (i in rightLine.from until rightLine.to) {
                    x -= right[i]
                    result.rightX[i] = x
                    result.rightRow[i] = used
                    x -= gap
                }
                r++
            }
            if (used == 0) {
                firstRowLeft = leftLine?.width ?: 0
                firstRowRight = rightLine?.width ?: 0
            }
            used++
        }
        for ((n, line) in wrap(center, width, gap).withIndex()) {
            val from = if (firstRowLeft > 0) firstRowLeft + gap else 0
            val to = (if (firstRowRight > 0) width - firstRowRight - gap else width) - line.width
            val inFirstRow = n == 0 && from <= to
            val row = if (inFirstRow) 0 else used
            var x = (width - line.width) / 2
            if (inFirstRow) x = x.coerceIn(from, to)
            for (i in line.from until line.to) {
                result.centerX[i] = x
                result.centerRow[i] = row
                x += center[i] + gap
            }
            used = if (inFirstRow) maxOf(used, 1) else used + 1
        }
        return Result(
            result.leftX, result.leftRow, result.centerX, result.centerRow, result.rightX, result.rightRow,
            maxOf(used - 1, 0),
        )
    }

    /** Lines of as many chips as fit into [room], in order. */
    private fun wrap(widths: IntArray, room: Int, gap: Int): List<Line> {
        val lines = ArrayList<Line>()
        var from = 0
        while (from < widths.size) {
            var to = from
            var width = 0
            while (to < widths.size && (to == from || width + gap + widths[to] <= room)) {
                width += (if (to == from) 0 else gap) + widths[to]
                to++
            }
            lines += Line(from, to, width)
            from = to
        }
        return lines
    }
}
