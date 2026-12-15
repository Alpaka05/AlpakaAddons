package net.alpaka.addons.features.slayer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Sven Packmaster V: which Alpha Chief counts as possessed. */
class AlphaChiefScoresTest {

    private val s = AlphaChiefScores()

    /** One tick with the boss's name tag over [chief]. */
    private fun tagOver(chief: Int) {
        s.tick()
        s.add(chief, AlphaChiefScores.NEAR_TAG)
        s.pick()
    }

    @Test
    fun oneTickIsNotEnough() {
        tagOver(1)
        assertEquals(-1, s.picked)
        tagOver(1)
        tagOver(1)
        assertEquals(1, s.picked)
    }

    @Test
    fun aSoulParticleCountsAtOnce() {
        s.add(2, AlphaChiefScores.SOUL_PARTICLE)
        assertEquals(2, s.pick())
    }

    @Test
    fun aChiefRunningPastDoesNotStealThePick() {
        repeat(10) { tagOver(1) }
        // Two ticks where another chief is closer to the tag.
        tagOver(3)
        tagOver(3)
        assertEquals(1, s.picked)
    }

    @Test
    fun thePickFollowsANewPossession() {
        repeat(10) { tagOver(1) }
        repeat(15) { tagOver(4) }
        assertEquals(4, s.picked)
    }

    @Test
    fun aStunnedChiefIsDropped() {
        repeat(5) { tagOver(1) }
        s.drop(1)
        assertEquals(-1, s.picked)
        assertEquals(-1, s.pick())
    }
}
