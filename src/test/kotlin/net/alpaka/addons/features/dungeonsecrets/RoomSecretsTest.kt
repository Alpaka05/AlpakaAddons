package net.alpaka.addons.features.dungeonsecrets

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What a route leaves out, taken from the room's own list. The rooms are made up. */
class RoomSecretsTest {
    private fun point(type: SecretType, x: Int, vararg groups: Int) = SecretPoint(type, x, 70, 0, groups.toSet())
    private fun step(type: SecretType, x: Int) = RouteStep(listOf(point(SecretType.OTHER, x - 2)), emptyList(), emptyList(), point(type, x))
    private fun ends(steps: List<RouteStep>) = steps.map { it.target.type to it.target.x }

    private val list = listOf(
        point(SecretType.CHEST, 10, 1), point(SecretType.ITEM, 60, 2), point(SecretType.LEVER, 55, 2), point(SecretType.FAIRY_SOUL, 56, 2),
        point(SecretType.BAT, 40, 3), point(SecretType.ENTRANCE, 38, 3, 4), point(SecretType.ESSENCE, 100, 4),
    )

    @Test
    fun `what a route leaves out follows before the way out, the nearest first`() {
        val route = listOf(step(SecretType.CLICK, 10), step(SecretType.EXIT, 90))
        val steps = RoomSecrets(list, listOf(route)).completed(route, 4)
        assertEquals(listOf(SecretType.CLICK to 10, SecretType.BAT to 40, SecretType.ITEM to 60, SecretType.ESSENCE to 100, SecretType.EXIT to 90), ends(steps))
        assertEquals(listOf(SecretType.ENTRANCE), steps[1].helpers.map { it.type })
        assertEquals(listOf(SecretType.LEVER), steps[2].helpers.map { it.type })
        assertSame(route[0], steps[0])
        assertSame(route[1], steps[4])
    }

    @Test
    fun `a route with every secret, or a room without a list, stays as it is`() {
        val route = listOf(step(SecretType.CLICK, 10), step(SecretType.BAT, 75))
        // As many as the room has, even if the list has the bat elsewhere.
        assertSame(route, RoomSecrets(list, listOf(route)).completed(route, 2))
        assertSame(route, RoomSecrets(emptyList(), listOf(route)).completed(route, 4))
    }

    @Test
    fun `the same secret noted a few blocks off is not left out`() {
        // Where the author stood for the item, where the bat died, and the chest's other half.
        val route = listOf(step(SecretType.CLICK, 11), step(SecretType.ITEM, 66), step(SecretType.BAT, 52))
        assertEquals(listOf(SecretType.ESSENCE to 100), ends(RoomSecrets(list, listOf(route)).completed(route, 4)).drop(3))
    }

    @Test
    fun `two items close together are two secrets`() {
        val items = listOf(point(SecretType.ITEM, 10), point(SecretType.ITEM, 14))
        val route = listOf(step(SecretType.ITEM, 13))
        assertEquals(listOf(SecretType.ITEM to 13, SecretType.ITEM to 10), ends(RoomSecrets(items, listOf(route)).completed(route, 2)))
    }

    @Test
    fun `an added step is walked like any other`() {
        val route = listOf(step(SecretType.CLICK, 10), step(SecretType.EXIT, 90))
        val run = RoomRun(RoomSecrets(list, listOf(route)).completed(route, 4), list)
        run.see(0, Seen.CHEST, 1)
        run.see(0, Seen.CHEST_OPEN, 2)
        assertEquals(1, run.step)
        run.reach(5.0, 70.5, 0.5)
        run.gone(SecretType.BAT, 45.0, 71.0, 0.5, RoomSecrets.BAT_REACH, 3)
        run.gone(SecretType.ITEM, 60.5, 70.5, 0.5, RoomSecrets.ITEM_REACH, 4)
        assertEquals(3, run.step)
        // The room is done: what was left is, too, and only the way out remains.
        run.counted(4, 4, 60.0, 70.5, 0.5, 5)
        assertEquals(4, run.step)
        run.reach(90.5, 70.5, 0.5)
        assertTrue(run.done)
    }
}
