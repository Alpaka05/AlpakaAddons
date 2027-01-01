package net.alpaka.addons.features.minimap

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScanQueueTest {
    private fun ScanQueue.drain(chunkX: Int, chunkZ: Int): List<Pair<Int, Int>> {
        val taken = ArrayList<Pair<Int, Int>>()
        while (true) {
            val key = pollNearest(chunkX, chunkZ)
            if (key == ScanQueue.NONE) return taken
            taken += ScanQueue.keyX(key) to ScanQueue.keyZ(key)
        }
    }

    @Test
    fun `keys hold negative chunks`() {
        for ((x, z) in listOf(0 to 0, -1 to 5, 7 to -9, -30000 to -30000)) {
            val key = ScanQueue.key(x, z)
            assertEquals(x, ScanQueue.keyX(key))
            assertEquals(z, ScanQueue.keyZ(key))
        }
    }

    @Test
    fun `chunks are taken nearest first`() {
        val queue = ScanQueue()
        queue.addChunk(5, 0)
        queue.addChunk(0, 1)
        queue.addChunk(-3, -3)
        queue.addChunk(0, 0)
        assertEquals(listOf(0 to 0, 0 to 1, -3 to -3, 5 to 0), queue.drain(0, 0))
        assertTrue(queue.isEmpty())
    }

    @Test
    fun `the order follows the player into another chunk`() {
        val queue = ScanQueue()
        queue.addChunk(0, 0)
        queue.addChunk(10, 0)
        queue.addChunk(11, 0)
        assertEquals(0, ScanQueue.keyX(queue.pollNearest(0, 0)))
        assertEquals(11, ScanQueue.keyX(queue.pollNearest(12, 0)))
        assertEquals(10, ScanQueue.keyX(queue.pollNearest(12, 0)))
    }

    @Test
    fun `a chunk queued again later still comes in order`() {
        val queue = ScanQueue()
        queue.addChunk(4, 0)
        assertEquals(4, ScanQueue.keyX(queue.pollNearest(0, 0)))
        queue.addChunk(9, 0)
        queue.addChunk(1, 0)
        assertEquals(listOf(1 to 0, 9 to 0), queue.drain(0, 0))
    }

    @Test
    fun `an unloaded chunk is not scanned`() {
        val queue = ScanQueue()
        queue.addChunk(1, 0)
        queue.addChunk(2, 0)
        queue.pollNearest(0, 0)
        queue.removeChunk(ScanQueue.key(2, 0))
        assertEquals(ScanQueue.NONE, queue.pollNearest(0, 0))
    }

    @Test
    fun `changed columns are gathered per chunk`() {
        val queue = ScanQueue()
        queue.addColumn(17, 33)
        queue.addColumn(18, 33)
        queue.addColumn(-1, -1)
        val columns = queue.takeColumns()
        assertEquals(2, columns.size)
        val mask = columns.getValue(ScanQueue.key(1, 2))
        assertTrue(ScanQueue.has(mask, 1 * 16 + 1))
        assertTrue(ScanQueue.has(mask, 1 * 16 + 2))
        assertFalse(ScanQueue.has(mask, 1 * 16 + 3))
        assertTrue(ScanQueue.has(columns.getValue(ScanQueue.key(-1, -1)), 255))
        assertTrue(queue.takeColumns().isEmpty())
    }

    @Test
    fun `a chunk queued whole covers its columns`() {
        val queue = ScanQueue()
        queue.addColumn(3, 3)
        queue.addChunk(0, 0)
        queue.addColumn(4, 4)
        assertTrue(queue.takeColumns().isEmpty())
        assertTrue(queue.hasChunks())
    }

    // ------------------------------------------------------------------- the view

    @Test
    fun `the first look decides at once`() {
        val chooser = ViewChooser()
        assertTrue(chooser.update(true, 100, 0))
        assertEquals(100, chooser.view)
        chooser.reset()
        assertTrue(chooser.update(false, 100, 50))
        assertEquals(Column.SURFACE, chooser.view)
    }

    @Test
    fun `a moment under a roof does not switch the view`() {
        val chooser = ViewChooser(holdTicks = 20)
        chooser.update(false, 70, 0)
        assertFalse(chooser.update(true, 70, 4))
        assertFalse(chooser.update(true, 70, 16))
        // Out again before the hold is over: it starts over.
        assertFalse(chooser.update(false, 70, 20))
        assertFalse(chooser.update(true, 70, 24))
        assertFalse(chooser.update(true, 70, 40))
        assertTrue(chooser.update(true, 70, 44))
        assertEquals(70, chooser.view)
    }

    @Test
    fun `underground the view follows the player up and down`() {
        val chooser = ViewChooser(drift = 3)
        chooser.update(true, 100, 0)
        assertFalse(chooser.update(true, 102, 4))
        assertTrue(chooser.update(true, 97, 8))
        assertEquals(97, chooser.view)
    }

    @Test
    fun `out from under the roof the sky view comes back after the hold`() {
        val chooser = ViewChooser(holdTicks = 20)
        chooser.update(true, 100, 0)
        assertFalse(chooser.update(false, 100, 4))
        assertTrue(chooser.update(false, 100, 24))
        assertEquals(Column.SURFACE, chooser.view)
    }
}
