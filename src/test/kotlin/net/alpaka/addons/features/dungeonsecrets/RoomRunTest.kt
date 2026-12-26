package net.alpaka.addons.features.dungeonsecrets

import net.minecraft.world.level.block.Rotation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RoomRunTest {
    private fun point(type: SecretType, x: Int, vararg groups: Int) = SecretPoint(type, x, 70, 0, groups.toSet())
    private fun step(type: SecretType, x: Int) = RouteStep(listOf(point(SecretType.OTHER, x - 2)), emptyList(), emptyList(), point(type, x))
    private fun route(vararg types: SecretType) = types.mapIndexed { i, type -> step(type, 10 * (i + 1)) }

    /** The block at a target goes at [tick], and stays away. */
    private fun RoomRun.vanish(id: Int, tick: Long) = (tick..tick + RoomRun.DUG_TICKS).forEach { see(id, Seen.AIR, it) }

    @Test
    fun `an opened chest moves the route on, once`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(0, Seen.UNLOADED, 1)
        run.see(0, Seen.CHEST, 2)
        assertEquals(0, run.step)
        assertEquals(SecretType.CHEST, run.kind(0))
        run.see(0, Seen.CHEST_OPEN, 3)
        assertEquals(1, run.step)
        // Its count, which comes with it, is not taken for the next chest the player stands at.
        run.counted(0, 5, 20.5, 70.5, 0.5, 3)
        run.counted(1, 5, 20.5, 70.5, 0.5, 4)
        for (tick in 5L..40L) run.counted(1, 5, 20.5, 70.5, 0.5, tick)
        assertEquals(1, run.step)
        // Back to it: the chest still stands open and must not close the step again at once.
        assertTrue(run.back())
        run.see(0, Seen.CHEST_OPEN, 41)
        assertEquals(0, run.step)
        assertTrue(run.skip())
        assertEquals(1, run.step)
    }

    @Test
    fun `a skull that goes and a lever that flips are found`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK, SecretType.EXIT), emptyList())
        run.see(0, Seen.SKULL, 1)
        run.see(1, Seen.LEVER_OFF, 1)
        assertEquals(SecretType.ESSENCE, run.kind(0))
        assertEquals(SecretType.LEVER, run.kind(1))
        run.vanish(0, 2)
        run.see(1, Seen.LEVER_ON, 2)
        assertEquals(2, run.step)
        run.reach(20.0, 70.5, 0.5)
        assertFalse(run.done)
        run.reach(30.0, 70.5, 0.5)
        assertTrue(run.done)
        assertFalse(run.skip())
    }

    @Test
    fun `air says nothing about a secret of unknown kind but a missing essence was taken`() {
        val run = RoomRun(null, listOf(point(SecretType.CLICK, 1), point(SecretType.ESSENCE, 5)))
        for (id in 0..1) run.see(id, Seen.AIR, 1)
        assertEquals(listOf(0), run.open())
    }

    @Test
    fun `a step done early is passed over`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.ITEM, SecretType.CLICK), emptyList())
        run.gone(SecretType.ITEM, 20.5, 70.5, 0.5, 2.5, 1)
        assertEquals(0, run.step)
        run.skip()
        assertEquals(2, run.step)
    }

    @Test
    fun `an item or a bat elsewhere is not the secret`() {
        val run = RoomRun(route(SecretType.ITEM, SecretType.BAT), emptyList())
        run.gone(SecretType.ITEM, 14.0, 70.5, 0.5, 2.5, 1)
        run.gone(SecretType.BAT, 11.0, 70.5, 0.5, 2.5, 1)
        assertEquals(0, run.step)
    }

    @Test
    fun `a count without anything seen is the secret the player stands at`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK, SecretType.CLICK), emptyList())
        run.counted(0, 9, 11.0, 70.5, 0.5, 1)
        run.counted(1, 9, 11.0, 70.5, 0.5, 2)
        assertEquals(0, run.step)
        // By then the player has walked on; it was still the first one.
        run.counted(1, 9, 20.0, 70.5, 0.5, 12)
        assertEquals(1, run.step)
        // A teammate's find, long after the player was at the route's secret.
        run.counted(1, 9, 60.0, 70.5, 0.5, 50)
        run.counted(2, 9, 60.0, 70.5, 0.5, 51)
        run.counted(2, 9, 20.0, 70.5, 0.5, 70)
        assertEquals(1, run.step)
    }

    @Test
    fun `a bat seen dying just after its count takes that count`() {
        val run = RoomRun(null, listOf(point(SecretType.CHEST, 0, 1), point(SecretType.BAT, 10, 2)))
        run.counted(0, 9, 0.5, 70.5, 0.5, 1)
        run.counted(1, 9, 0.5, 70.5, 0.5, 2)
        run.gone(SecretType.BAT, 8.0, 72.0, 0.5, 14.0, 4)
        run.counted(1, 9, 0.5, 70.5, 0.5, 40)
        assertEquals(listOf(0), run.open())
    }

    @Test
    fun `a found secret takes the marks that lead to it along`() {
        val run = RoomRun(null, listOf(point(SecretType.CHEST, 0, 1), point(SecretType.LEVER, 5, 1), point(SecretType.ENTRANCE, 8, 1, 2),
            point(SecretType.CHEST, 20, 2), point(SecretType.STONK, 30)))
        run.see(0, Seen.CHEST_OPEN, 1)
        assertEquals(listOf(2, 3, 4), run.open())
    }

    @Test
    fun `a finished room leaves only the way out`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.BAT, SecretType.EXIT), emptyList())
        run.counted(4, 5, 0.0, 70.0, 0.0, 1)
        run.counted(5, 5, 0.0, 70.0, 0.0, 2)
        assertEquals(2, run.step)
        // Which they took by leaving.
        run.entered()
        assertTrue(run.done)
    }

    @Test
    fun `a room that was finished when the player came leads nowhere`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.BAT, SecretType.EXIT), emptyList())
        run.counted(5, 5, 0.0, 70.0, 0.0, 1)
        assertTrue(run.done)
    }

    @Test
    fun `a step gone back to stays open in a finished room`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.BAT, SecretType.EXIT), emptyList())
        run.counted(4, 5, 0.0, 70.0, 0.0, 1)
        run.counted(5, 5, 0.0, 70.0, 0.0, 2)
        assertEquals(2, run.step)
        assertTrue(run.back())
        for (tick in 3L..40L) run.counted(5, 5, 0.0, 70.0, 0.0, tick)
        assertEquals(1, run.step)
        assertTrue(run.back())
        run.counted(5, 5, 0.0, 70.0, 0.0, 41)
        assertEquals(0, run.step)
    }

    @Test
    fun `an exit gone back to is reached again only after leaving it`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.EXIT), emptyList())
        run.skip()
        run.reach(20.5, 70.5, 0.5)
        assertTrue(run.done)
        // Standing at the exit, back twice: the exit must not close again in between.
        run.back()
        run.reach(20.5, 70.5, 0.5)
        assertEquals(1, run.step)
        run.back()
        assertEquals(0, run.step)
        run.skip()
        run.reach(10.5, 70.5, 0.5)
        run.reach(20.5, 70.5, 0.5)
        assertTrue(run.done)
    }

    @Test
    fun `a chest seen taken before the first count is in that count`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.ITEM, SecretType.CLICK), emptyList())
        run.see(0, Seen.CHEST, 1)
        run.see(0, Seen.CHEST_OPEN, 2)
        run.counted(1, 5, 10.0, 70.5, 0.5, 5)
        // The next one is found by the count alone.
        for (tick in 20L..40L) run.counted(2, 5, 20.0, 70.5, 0.5, tick)
        assertEquals(2, run.step)
    }

    @Test
    fun `what teammates found while the player was away is not taken for the mark they come back to`() {
        val run = RoomRun(null, listOf(point(SecretType.CHEST, 0, 1), point(SecretType.ITEM, 2, 2), point(SecretType.BAT, 60, 3)))
        run.counted(0, 5, 0.5, 70.5, 0.5, 1)
        run.entered()
        run.counted(null, 5, 0.5, 70.5, 0.5, 100)
        for (tick in 101L..130L) run.counted(2, 5, 0.5, 70.5, 0.5, tick)
        assertEquals(listOf(0, 1, 2), run.open())
        // A step gone back to in a finished room stays open after leaving it, too.
        val done = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        done.counted(5, 5, 0.0, 70.0, 0.0, 1)
        done.back()
        done.entered()
        done.counted(5, 5, 0.0, 70.0, 0.0, 9)
        assertEquals(1, done.step)
    }

    @Test
    fun `a teammate's find is not the closed chest the player stands at`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        for (tick in 1L..40L) {
            run.see(0, Seen.CHEST, tick)
            run.counted(if (tick < 5) 0 else 1, 5, 10.0, 70.5, 0.5, tick)
        }
        assertEquals(0, run.step)
    }

    @Test
    fun `a count belongs to the step it came in, not the one skipped to since`() {
        val run = RoomRun(listOf(step(SecretType.ITEM, 10), step(SecretType.ITEM, 12), step(SecretType.EXIT, 60)), emptyList())
        run.counted(0, 5, 10.0, 70.5, 0.5, 1)
        run.counted(1, 5, 10.0, 70.5, 0.5, 2)
        run.skip()
        for (tick in 3L..30L) run.counted(1, 5, 12.0, 70.5, 0.5, tick)
        assertEquals(1, run.step)
    }

    @Test
    fun `an item that is not there was taken before, if the count says so`() {
        fun wait(run: RoomRun, count: Int, ticks: LongRange) = ticks.forEach { tick ->
            run.missing(0, tick)
            run.counted(count, 5, 10.0, 70.5, 0.5, tick)
        }
        val taken = RoomRun(route(SecretType.ITEM, SecretType.CLICK), emptyList())
        wait(taken, 2, 1L..25L)
        assertEquals(0, taken.step)
        wait(taken, 2, 26L..50L)
        assertEquals(1, taken.step)
        // Gone back to, it stays open.
        taken.back()
        wait(taken, 2, 51L..200L)
        assertEquals(0, taken.step)
        // Nobody has found anything: its item has yet to appear.
        val early = RoomRun(route(SecretType.ITEM, SecretType.CLICK), emptyList())
        wait(early, 0, 1L..200L)
        assertEquals(0, early.step)
        // It only counts while the player stands there without a break.
        val passing = RoomRun(route(SecretType.ITEM, SecretType.CLICK), emptyList())
        for (start in listOf(1L, 100L, 200L)) wait(passing, 2, start..start + 20)
        assertEquals(0, passing.step)
    }

    @Test
    fun `a chest that shows up later, and one that is taken away once opened`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(0, Seen.OTHER, 1)
        run.see(0, Seen.AIR, 2)
        run.see(0, Seen.CHEST, 3)
        assertEquals(SecretType.CHEST, run.kind(0))
        assertEquals(0, run.step)
        run.vanish(0, 4)
        assertEquals(1, run.step)
    }

    @Test
    fun `a chest hit with a pickaxe is not found until it is opened`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.stand(10.0, Seen.CHEST, 0, 1L..5L)
        // Gone on the player's screen until the server puts it back, over and over.
        for (hit in listOf(6L, 14L, 22L)) {
            run.stand(10.0, Seen.AIR, 0, hit..hit + 4)
            run.stand(10.0, Seen.CHEST, 0, hit + 5..hit + 7)
        }
        assertEquals(0, run.step)
        run.stand(10.0, Seen.CHEST_OPEN, 0, 30L..30L)
        assertEquals(1, run.step)
    }

    @Test
    fun `the count of an essence out of turn waits until it is surely gone`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(1, Seen.ESSENCE, 1)
        run.counted(0, 5, 20.0, 70.5, 0.5, 1)
        for (tick in 2L..40L) {
            run.see(1, Seen.AIR, tick)
            run.counted(1, 5, 20.0, 70.5, 0.5, tick)
        }
        assertTrue(run.isFound(1))
        // So the next one is free for the step the player is at then.
        for (tick in 41L..45L) run.counted(1, 5, 10.0, 70.5, 0.5, tick)
        for (tick in 46L..70L) run.counted(2, 5, 10.0, 70.5, 0.5, tick)
        assertEquals(2, run.step)
    }

    /** The player stands at [x] and sees [seen] at the first target while the count is [count]. */
    private fun RoomRun.stand(x: Double, seen: Seen, count: Int, ticks: LongRange) = ticks.forEach { tick ->
        see(0, seen, tick, near = true)
        counted(count, 5, x, 70.5, 0.5, tick)
    }

    @Test
    fun `an essence taken before anybody looked is passed over once the player is there`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(0, Seen.AIR, 1)
        run.stand(10.0, Seen.AIR, 0, 2L..40L)
        assertEquals(0, run.step, "nobody has found anything, so it may still appear")
        run.stand(10.0, Seen.AIR, 1, 41L..60L)
        assertEquals(1, run.step)
    }

    @Test
    fun `a redstone skull is set down, and neither that nor picking it up is a find`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(0, Seen.KEY, 1)
        run.vanish(0, 2)
        assertEquals(1, run.step)
        // Its place stays open however many finds there are, and closes when the skull is there.
        for (tick in 3L..60L) {
            run.see(1, Seen.SOCKET, tick, near = true)
            run.counted(if (tick < 10) 0 else 1, 5, 60.0, 70.5, 0.5, tick)
        }
        assertEquals(1, run.step)
        run.see(1, Seen.KEY, 61, near = true)
        assertEquals(2, run.step)
        // The next count is the chest's, not one of theirs.
        for (tick in 62L..80L) run.counted(2, 5, 30.0, 70.5, 0.5, tick)
        assertTrue(run.done)
    }

    @Test
    fun `an essence that shows up is not a skull set down`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.see(0, Seen.AIR, 1, near = true)
        run.see(0, Seen.ESSENCE, 2, near = true)
        assertEquals(0, run.step)
        run.vanish(0, 3)
        assertEquals(1, run.step)
    }

    @Test
    fun `an essence still there is not what a teammate found`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.stand(10.0, Seen.ESSENCE, 0, 1L..5L)
        run.stand(10.0, Seen.ESSENCE, 1, 6L..40L)
        assertEquals(0, run.step)
    }

    @Test
    fun `a click on a chest claims the count that follows, unless it was locked`() {
        fun play(locked: Boolean) = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList()).also { run ->
            run.stand(10.0, Seen.CHEST, 0, 1L..5L)
            run.clicked(0, 5)
            if (locked) run.locked()
            run.stand(10.0, Seen.CHEST, 1, 6L..40L)
        }
        assertEquals(1, play(locked = false).step)
        assertEquals(0, play(locked = true).step)
    }

    @Test
    fun `a chest the chat says was searched is done, and takes no count`() {
        val run = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList())
        run.stand(10.0, Seen.CHEST, 1, 1L..5L)
        run.searched(0)
        assertEquals(1, run.step)
        for (tick in 6L..30L) run.counted(2, 5, 20.0, 70.5, 0.5, tick)
        assertTrue(run.done)
    }

    @Test
    fun `a count that comes late belongs to where the player just was`() {
        val run = RoomRun(route(SecretType.ITEM, SecretType.ITEM), emptyList())
        for (tick in 1L..5L) run.counted(0, 5, 10.0, 70.5, 0.5, tick)
        for (tick in 6L..20L) run.counted(0, 5, 10.0 + tick * 2, 70.5, 0.5, tick)
        for (tick in 21L..40L) run.counted(1, 5, 60.0, 70.5, 0.5, tick)
        assertEquals(1, run.step)
    }

    @Test
    fun `a skipped step is no find`() {
        val run = RoomRun(route(SecretType.ITEM, SecretType.ITEM), emptyList())
        run.skip()
        for (tick in 1L..60L) {
            run.missing(1, tick)
            run.counted(1, 5, 20.0, 70.5, 0.5, tick)
        }
        assertTrue(run.done)
    }

    @Test
    fun `two steps to the same secret take one count`() {
        val run = RoomRun(listOf(step(SecretType.CLICK, 10), step(SecretType.CLICK, 10), step(SecretType.CLICK, 20)), emptyList())
        run.counted(0, 5, 10.0, 70.5, 0.5, 1)
        for (id in 0..1) run.see(id, Seen.ESSENCE, 1)
        for (id in 0..1) run.vanish(id, 2)
        assertEquals(2, run.step)
        for (tick in 13L..16L) run.counted(1, 5, 20.0, 70.5, 0.5, tick)
        for (tick in 17L..40L) run.counted(2, 5, 20.0, 70.5, 0.5, tick)
        assertTrue(run.done)
    }

    @Test
    fun `another route through the room knows what was found on the first`() {
        val memory = RoomMemory()
        val first = RoomRun(route(SecretType.CLICK, SecretType.CLICK), emptyList(), memory)
        first.see(0, Seen.ESSENCE, 1)
        first.see(1, Seen.CHEST, 1)
        first.see(1, Seen.CHEST_OPEN, 2)
        assertFalse(first.begun)
        // Its essence goes while the player is away, and was seen by the run before.
        val second = RoomRun(listOf(step(SecretType.CLICK, 20), step(SecretType.CLICK, 10)), emptyList(), memory)
        assertEquals(1, second.step)
        assertFalse(second.begun)
        second.vanish(1, 90)
        assertTrue(second.done)
    }

    @Test
    fun `a Prince is visited even when every secret is found`() {
        val run = RoomRun(route(SecretType.ITEM, SecretType.PRINCE), emptyList())
        run.counted(0, 1, 60.0, 70.5, 0.5, 1)
        run.gone(SecretType.ITEM, 10.0, 70.5, 0.5, 8.0, 2)
        run.counted(1, 1, 60.0, 70.5, 0.5, 3)
        assertEquals(1, run.step)
        run.princeFell()
        assertTrue(run.done)
    }

    @Test
    fun `an item near a mark of an unknown kind has to be right there`() {
        val run = RoomRun(null, listOf(point(SecretType.SECRET, 0), point(SecretType.ITEM, 10)))
        assertEquals(1, run.nearest(SecretType.ITEM, 4.0, 70.5, 0.5, 8.0))
        assertEquals(null, run.nearest(SecretType.BAT, 4.0, 70.5, 0.5, 8.0))
        assertEquals(0, run.nearest(SecretType.BAT, 1.5, 70.5, 0.5, 8.0))
    }

    private fun way(vararg xs: Int, helpers: List<SecretPoint> = emptyList(), end: Int) =
        RouteStep(xs.map { point(SecretType.OTHER, it) }, helpers, emptyList(), point(SecretType.CLICK, end))

    @Test
    fun `the player is led along the way, point by point`() {
        val warps = listOf(SecretPoint(SecretType.ETHERWARP, 30, 69, 0), SecretPoint(SecretType.ETHERWARP, 60, 69, 0))
        val step = way(0, 5, 10, 30, 60, helpers = warps, end = 63)
        assertEquals(listOf(0, 5, 10, 30, 60, 63), step.way.map { it.x })
        assertEquals(setOf(3, 4), step.hops)
        val run = RoomRun(listOf(step, way(63, end = 63)), emptyList())
        fun at(x: Double) = run.reach(x, 70.5, 0.5)
        at(-20.0)
        assertEquals(0, run.along)
        at(0.5)
        assertEquals(1, run.along)
        // Past the second point without touching it.
        at(10.5)
        assertEquals(3, run.along)
        assertEquals(0, run.nextWarp)
        at(12.0)
        assertEquals(3, run.along)
        at(30.5)
        assertEquals(4, run.along)
        assertEquals(1, run.nextWarp)
        at(63.5)
        assertEquals(5, run.along, "the end stays the goal until the secret is found")
        run.skip()
        assertEquals(0, run.along)
        assertEquals(0, run.nextWarp)
        // A way that ends at the secret does not name it twice.
        assertEquals(1, run.route!![1].way.size)
    }

    @Test
    fun `no two lines lead to the next point`() {
        val run = RoomRun(listOf(way(0, 10, 20, end = 30)), emptyList())
        // Of the four points, the guide line leads to the first and the path on from it.
        assertEquals(1, run.pathFrom(guided = true))
        assertEquals(1, run.pathFrom(guided = false))
        run.reach(0.5, 70.5, 0.5)
        assertEquals(2, run.pathFrom(guided = true))
        assertEquals(1, run.pathFrom(guided = false))
        // On the way to the end there is only the guide line left.
        run.reach(20.5, 70.5, 0.5)
        assertEquals(run.route!![0].way.size, run.pathFrom(guided = true))
        assertEquals(3, run.pathFrom(guided = false))
    }

    @Test
    fun `a way that comes back past its start is not cut short there`() {
        val run = RoomRun(listOf(way(0, 10, 20, 30, 20, 10, 0, end = 50)), emptyList())
        run.reach(0.5, 70.5, 0.5)
        assertEquals(1, run.along)
        // One who took a way of their own is picked up where they are.
        run.reach(50.5, 70.5, 0.5)
        assertEquals(7, run.along)
    }

    @Test
    fun `tells a secret's item from what mobs drop`() {
        for (name in listOf("Spirit Leap", "Healing VIII Splash Potion", "Dungeon Chest Key", "Inflatable Jerry", "Architect's First Draft"))
            assertTrue(SecretItems.isSecret(name), name)
        for (name in listOf("Rotten Flesh", "Arrow", "Bone", "Heavy Helmet", "Air", "")) assertFalse(SecretItems.isSecret(name), name)
    }

    @Test
    fun `the route that starts where the player came in is taken`() {
        val near = route(SecretType.CLICK)
        val far = listOf(step(SecretType.CLICK, 60))
        assertSame(far, RoomRun.nearestRoute(listOf(near, far), 55.0, 70.0, 0.0))
        assertSame(near, RoomRun.nearestRoute(listOf(near, far), 0.0, 70.0, 0.0))
        assertEquals(null, RoomRun.nearestRoute(emptyList(), 0.0, 0.0, 0.0))
    }

    @Test
    fun `a pearl's yaw turns with the room`() {
        assertEquals(91.25f, SecretRenderer.worldYaw(91.25f, Rotation.NONE))
        assertEquals(-178.75f, SecretRenderer.worldYaw(91.25f, Rotation.CLOCKWISE_90))
        assertEquals(1.25f, SecretRenderer.worldYaw(91.25f, Rotation.COUNTERCLOCKWISE_90))
    }
}
