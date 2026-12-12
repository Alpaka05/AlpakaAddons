package net.alpaka.addons.features.rpghud

import java.util.Random
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChipLayoutTest {

    private val width = 182
    private val gap = 2

    private fun lay(left: IntArray, center: IntArray, right: IntArray) = ChipLayout.lay(left, center, right, width, gap)

    @Test
    fun threeGroupsThatFitShareTheFirstRow() {
        val placed = lay(intArrayOf(27), intArrayOf(40), intArrayOf(62))
        assertEquals(0, placed.rowsAbove)
        assertEquals(0, placed.leftX[0])
        assertEquals(71, placed.centerX[0], "centered on the bars, not between its neighbors")
        assertEquals(120, placed.rightX[0])
    }

    @Test
    fun aCenterGroupMovesAsideBeforeItMovesUp() {
        // A dungeon run: stacks, Secrets, tickers. Centered, Secrets would start at 60 and touch
        // the tickers; four pixels to the left it fits, and the item name keeps its line.
        val placed = lay(intArrayOf(27), intArrayOf(62), intArrayOf(62))
        assertEquals(0, placed.rowsAbove)
        assertEquals(0, placed.centerRow[0])
        assertEquals(56, placed.centerX[0])
    }

    @Test
    fun aCenterGroupWithoutRoomBetweenTheSidesGoesUp() {
        val placed = lay(intArrayOf(60), intArrayOf(62), intArrayOf(62))
        assertEquals(1, placed.rowsAbove)
        assertEquals(1, placed.centerRow[0])
        assertEquals(60, placed.centerX[0], "centered again in a row of its own")
        assertEquals(0, placed.leftRow[0])
        assertEquals(0, placed.rightRow[0])
    }

    @Test
    fun aLongCenterGroupStartsInTheFirstRowWhenItIsFree() {
        val placed = lay(intArrayOf(), intArrayOf(95, 108), intArrayOf())
        assertArrayEquals(intArrayOf(0, 1), placed.centerRow)
        assertEquals(1, placed.rowsAbove)
    }

    @Test
    fun aSideGroupLongerThanTheRowIsBrokenIntoLines() {
        // Tickers, air and "Not Enough Mana" at once: 62 + 50 + 92 is more than the row holds.
        val placed = lay(intArrayOf(), intArrayOf(), intArrayOf(62, 50, 92))
        assertArrayEquals(intArrayOf(0, 0, 1), placed.rightRow)
        assertArrayEquals(intArrayOf(120, 68, 90), placed.rightX)
        assertEquals(1, placed.rowsAbove)
    }

    @Test
    fun aRightGroupThatWouldRunIntoTheLeftOneWaitsForTheNextRow() {
        val placed = lay(intArrayOf(100), intArrayOf(30), intArrayOf(92))
        assertEquals(0, placed.leftRow[0])
        assertEquals(1, placed.rightRow[0])
        assertEquals(0, placed.centerRow[0], "beside the left group, where the right one found no room")
        assertEquals(102, placed.centerX[0])
        assertEquals(1, placed.rowsAbove)
    }

    @Test
    fun noChipsNeedNoRows() {
        assertEquals(0, lay(intArrayOf(), intArrayOf(), intArrayOf()).rowsAbove)
    }

    @Test
    fun everyChipStaysInsideTheRowAndClearOfTheOthers() {
        val random = Random(26_3)
        repeat(2_000) {
            fun group() = IntArray(random.nextInt(5)) { 12 + random.nextInt(width - 11) }
            val left = group()
            val center = group()
            val right = group()
            val placed = lay(left, center, right)
            val spans = ArrayList<IntArray>()
            for (i in left.indices) spans += intArrayOf(placed.leftRow[i], placed.leftX[i], placed.leftX[i] + left[i])
            for (i in center.indices) spans += intArrayOf(placed.centerRow[i], placed.centerX[i], placed.centerX[i] + center[i])
            for (i in right.indices) spans += intArrayOf(placed.rightRow[i], placed.rightX[i], placed.rightX[i] + right[i])
            for (span in spans) {
                assertTrue(span[1] >= 0 && span[2] <= width, "chip at ${span[1]}..${span[2]} leaves the row")
                assertTrue(span[0] in 0..placed.rowsAbove, "row ${span[0]} of ${placed.rowsAbove}")
            }
            for (a in spans.indices) for (b in a + 1 until spans.size) {
                if (spans[a][0] != spans[b][0]) continue
                assertTrue(
                    spans[a][2] + gap <= spans[b][1] || spans[b][2] + gap <= spans[a][1],
                    "chips ${spans[a].toList()} and ${spans[b].toList()} touch",
                )
            }
        }
    }
}
