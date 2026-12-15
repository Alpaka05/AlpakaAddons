package net.alpaka.addons.features.dps

import net.minecraft.world.phys.AABB
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Which numbers Your Targets counts: the ones at your mob. Positions as on the Blaze slayer, where
 * the numbers of your hits came up within two or three blocks of the boss.
 */
class DpsAttributionTest {

    /** A blaze-sized mob (0.6 wide, 1.8 tall) standing at [x], [z]. */
    private fun blaze(x: Double, z: Double, yours: Boolean) =
        DpsAttribution.Mob(AABB(x - 0.3, 64.0, z - 0.3, x + 0.3, 65.8, z + 0.3), yours)

    @Test
    fun aNumberNextToYourMobCounts() {
        val mobs = listOf(blaze(0.0, 0.0, yours = true))
        assertTrue(DpsAttribution.onYourMob(1.2, 65.0, 0.8, mobs))
    }

    @Test
    fun aNumberAboveYourMobsHeadCounts() {
        // Numbers float up like a name tag: a block over the head is still the mob's.
        val mobs = listOf(blaze(0.0, 0.0, yours = true))
        assertTrue(DpsAttribution.onYourMob(0.5, 67.2, 0.0, mobs))
    }

    @Test
    fun aNumberOnAnotherMobDoesNotCount() {
        // The other player's boss ten blocks away, as in the log's numbers at nine to ten blocks.
        val mobs = listOf(blaze(0.0, 0.0, yours = true), blaze(9.5, 0.0, yours = false))
        assertFalse(DpsAttribution.onYourMob(9.8, 65.0, 0.4, mobs))
    }

    @Test
    fun aNumberFarFromEveryMobDoesNotCount() {
        val mobs = listOf(blaze(0.0, 0.0, yours = true))
        assertFalse(DpsAttribution.onYourMob(4.0, 65.0, 0.0, mobs))
    }

    @Test
    fun theNearestMobDecides() {
        // Two mobs two and a half blocks apart: a number right at the other one is the other one's.
        val mobs = listOf(blaze(0.0, 0.0, yours = true), blaze(2.5, 0.0, yours = false))
        assertFalse(DpsAttribution.onYourMob(2.6, 65.0, 0.0, mobs))
        assertTrue(DpsAttribution.onYourMob(0.4, 65.0, 0.0, mobs))
    }

    @Test
    fun aCrowdAroundYourMobDoesNotSwallowYourHits() {
        // A number halfway between your mob and one pressed against it goes to yours.
        val mobs = listOf(blaze(0.0, 0.0, yours = true), blaze(1.0, 0.0, yours = false))
        assertTrue(DpsAttribution.onYourMob(0.5, 65.0, 0.0, mobs))
    }

    @Test
    fun aMobGoneWithTheKillingBlowStillTakesItsNumber() {
        // DpsMeter passes the last box of a mob of yours that has already been removed.
        val mobs = listOf(blaze(0.0, 0.0, yours = true))
        assertTrue(DpsAttribution.onYourMob(0.0, 66.0, 1.5, mobs))
    }

    @Test
    fun distanceIsZeroInsideAndGrowsOutside() {
        val box = AABB(0.0, 0.0, 0.0, 1.0, 2.0, 1.0)
        assertEquals(0.0, DpsAttribution.distance(0.5, 1.0, 0.5, box), 1e-9)
        assertEquals(0.0, DpsAttribution.distance(0.5, 3.4, 0.5, box), 1e-9, "the head room above counts as inside")
        assertEquals(2.0, DpsAttribution.distance(3.0, 1.0, 0.5, box), 1e-9)
        assertEquals(5.0, DpsAttribution.distance(4.0, 1.0, 5.0, box), 1e-9)
    }
}
