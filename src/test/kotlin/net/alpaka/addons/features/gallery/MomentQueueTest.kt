package net.alpaka.addons.features.gallery

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MomentQueueTest {
    private fun drop(title: String, wanted: Boolean = true) = Moment(MomentKind.DROP, title, "Crazy Rare Drop",
        itemId = "ID", value = 5.0, timeMs = 42L, island = "The End", line = "line", stillWanted = { wanted })

    @Test
    fun oldestFirstAndNoMoreThanItHolds() {
        val queue = MomentQueue(2)
        assertTrue(queue.add("a", drop("A"), 1L))
        assertTrue(queue.add("b", drop("B"), 2L))
        assertFalse(queue.add("c", drop("C"), 3L))
        assertEquals("A", queue.removeFirst().moment.title)
        assertEquals("B", queue.removeFirst().moment.title)
        assertTrue(queue.isEmpty())
    }

    /** The RNG meter's line after the drop's: the drop is the meter's and no longer up to its price. */
    @Test
    fun aWaitingDropBecomesTheMeters() {
        val queue = MomentQueue(4)
        queue.add("a", drop("A"), 1L)
        queue.add("b", drop("Judgement Core", wanted = false), 2L)
        assertTrue(queue.amend("b") { it.with("RNG Meter · Voidgloom Seraph", { true }) })
        assertEquals("A", queue.removeFirst().moment.title)
        val meter = queue.removeFirst()
        assertEquals(2L, meter.atNanos)
        assertEquals("RNG Meter · Voidgloom Seraph", meter.moment.detail)
        assertTrue(meter.moment.stillWanted())
        assertEquals("Judgement Core", meter.moment.title)
        assertEquals("ID", meter.moment.itemId)
        assertEquals(5.0, meter.moment.value)
        assertEquals(42L, meter.moment.timeMs)
        assertEquals("The End", meter.moment.island)
        assertEquals("line", meter.moment.line)
    }

    @Test
    fun nothingToAmendLeavesTheQueueAlone() {
        val queue = MomentQueue(4)
        val moment = drop("A")
        queue.add("a", moment, 1L)
        assertFalse(queue.amend("b") { drop("B") })
        assertSame(moment, queue.first()?.moment)
    }
}
