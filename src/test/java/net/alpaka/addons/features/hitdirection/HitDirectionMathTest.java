package net.alpaka.addons.features.hitdirection;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hit Direction's arithmetic: world direction to ring angle (0 ahead, 90 right, -90 left, 180
 * behind), strength, the arc's life and shape, and the projectile and melee tests.
 * Minecraft's axes: x east, z south; yaw 0 faces south, 90 west, 180 north, -90 east.
 */
class HitDirectionMathTest {
    private static final double EPS = 1.0e-9;

    private static void assertAngle(double expected, double actual) {
        double difference = Math.abs(((expected - actual) % 360.0 + 540.0) % 360.0 - 180.0);
        assertTrue(difference < 1.0e-6, "expected " + expected + " but was " + actual);
    }

    @Test
    void facingSouthTheFourSidesLandWhereTheyShould() {
        assertAngle(0.0, HitDirectionMath.ringAngle(0.0, 1.0, 0.0));   // south: ahead
        assertAngle(180.0, HitDirectionMath.ringAngle(0.0, -1.0, 0.0)); // north: behind
        assertAngle(-90.0, HitDirectionMath.ringAngle(1.0, 0.0, 0.0));  // east: on the left
        assertAngle(90.0, HitDirectionMath.ringAngle(-1.0, 0.0, 0.0));  // west: on the right
    }

    @Test
    void eachWayOfFacingPutsTheSourceAhead() {
        // Facing west, north and east, a source in that direction is straight ahead.
        assertAngle(0.0, HitDirectionMath.ringAngle(-1.0, 0.0, 90.0));
        assertAngle(0.0, HitDirectionMath.ringAngle(0.0, -1.0, 180.0));
        assertAngle(0.0, HitDirectionMath.ringAngle(1.0, 0.0, -90.0));
        assertAngle(0.0, HitDirectionMath.ringAngle(1.0, 0.0, 270.0));
    }

    @Test
    void turningTheHeadTurnsTheArcTheOtherWay() {
        // A source east of the player: on the left facing south, behind facing west after turning
        // right by 90, on the right facing north.
        assertAngle(-90.0, HitDirectionMath.ringAngle(1.0, 0.0, 0.0));
        assertAngle(180.0, HitDirectionMath.ringAngle(1.0, 0.0, 90.0));
        assertAngle(90.0, HitDirectionMath.ringAngle(1.0, 0.0, 180.0));
        for (double yaw = -720.0; yaw <= 720.0; yaw += 7.5) {
            double before = HitDirectionMath.ringAngle(3.0, -2.0, yaw);
            double after = HitDirectionMath.ringAngle(3.0, -2.0, yaw + 10.0);
            assertAngle(before - 10.0, after);
        }
    }

    @Test
    void yawsAThousandTurnsApartAgree() {
        // Minecraft's yaw is not wrapped while the player turns; neither is the answer different.
        for (double yaw = -180.0; yaw <= 180.0; yaw += 15.0) {
            assertAngle(HitDirectionMath.ringAngle(-0.4, 0.9, yaw), HitDirectionMath.ringAngle(-0.4, 0.9, yaw + 360.0 * 1000.0));
        }
    }

    @Test
    void theDiagonalsLandHalfway() {
        assertAngle(-45.0, HitDirectionMath.ringAngle(1.0, 1.0, 0.0));   // south east: ahead left
        assertAngle(45.0, HitDirectionMath.ringAngle(-1.0, 1.0, 0.0));   // south west: ahead right
        assertAngle(-135.0, HitDirectionMath.ringAngle(1.0, -1.0, 0.0)); // north east: behind left
        assertAngle(135.0, HitDirectionMath.ringAngle(-1.0, -1.0, 0.0)); // north west: behind right
    }

    @Test
    void theLengthOfTheDirectionDoesNotMatter() {
        assertAngle(HitDirectionMath.ringAngle(2.0, 5.0, 33.0), HitDirectionMath.ringAngle(200.0, 500.0, 33.0));
        assertAngle(HitDirectionMath.ringAngle(2.0, 5.0, 33.0), HitDirectionMath.ringAngle(0.002, 0.005, 33.0));
    }

    @Test
    void theAngleStaysInsideMinusOneEightyToOneEighty() {
        for (double yaw = -400.0; yaw <= 400.0; yaw += 3.0) {
            for (double heading = 0.0; heading < 360.0; heading += 5.0) {
                double angle = HitDirectionMath.ringAngle(Math.cos(Math.toRadians(heading)), Math.sin(Math.toRadians(heading)), yaw);
                assertTrue(angle > -180.0 && angle <= 180.0, "out of range: " + angle);
            }
        }
        assertEquals(180.0, HitDirectionMath.ringAngle(0.0, -1.0, 0.0), EPS);
    }

    @Test
    void itAgreesWithVanillasHurtDirection() {
        // The server tilts the camera by hurtDir = atan2(dz, dx) - yaw, in degrees; seen from the
        // ring that is the same direction turned by a quarter: ahead is a hurtDir of 90.
        for (double yaw = -180.0; yaw <= 180.0; yaw += 20.0) {
            for (double heading = 0.0; heading < 360.0; heading += 30.0) {
                double dx = Math.cos(Math.toRadians(heading));
                double dz = Math.sin(Math.toRadians(heading));
                double hurtDir = Math.toDegrees(Math.atan2(dz, dx)) - yaw;
                assertAngle(hurtDir - 90.0, HitDirectionMath.ringAngle(dx, dz, yaw));
            }
        }
    }

    @Test
    void worldDirectionIsTheWayBack() {
        double[] out = new double[2];
        for (double yaw = -360.0; yaw <= 360.0; yaw += 22.5) {
            for (double angle = -180.0; angle < 180.0; angle += 15.0) {
                HitDirectionMath.worldDirection(angle, yaw, out);
                assertEquals(1.0, Math.hypot(out[0], out[1]), 1.0e-9);
                assertAngle(angle, HitDirectionMath.ringAngle(out[0], out[1], yaw));
            }
        }
    }

    @Test
    void strengthGrowsWithTheShareAndIsFullFromAQuarter() {
        assertEquals(0.0f, HitDirectionMath.strength(0.0));
        assertEquals(0.0f, HitDirectionMath.strength(-0.1));
        assertEquals(0.0f, HitDirectionMath.strength(Double.NaN));
        assertEquals(1.0f, HitDirectionMath.strength(0.25), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.strength(3.0), 1.0e-6f);
        float previous = 0.0f;
        for (double share = 0.01; share <= 0.25; share += 0.01) {
            float strength = HitDirectionMath.strength(share);
            assertTrue(strength > previous, "not growing at " + share);
            previous = strength;
        }
        // An everyday hit of 4 percent still shows clearly, not as a sixth of a full one.
        assertTrue(HitDirectionMath.strength(0.04) > 0.35f);
    }

    @Test
    void minimumDamageLetsThroughWhatReachesIt() {
        assertTrue(HitDirectionMath.passes(0.0, 0.0), "0 shows every hit, even one of unknown damage");
        assertTrue(HitDirectionMath.passes(0.05, 5.0));
        assertTrue(HitDirectionMath.passes(0.3, 5.0));
        assertFalse(HitDirectionMath.passes(0.049, 5.0));
        assertFalse(HitDirectionMath.passes(0.0, 1.0));
    }

    @Test
    void anArcFadesInHoldsAndIsGoneAtItsDuration() {
        long duration = 1000L;
        assertEquals(0.0f, HitDirectionMath.opacity(0L, duration), 1.0e-6f);
        assertTrue(HitDirectionMath.opacity(40L, duration) > 0.5f, "fades in quickly");
        assertEquals(1.0f, HitDirectionMath.opacity(200L, duration), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.opacity(HitDirectionMath.fadeStart(duration), duration), 1.0e-6f);
        float previous = 1.0f;
        for (long age = HitDirectionMath.fadeStart(duration); age < duration; age += 10L) {
            float opacity = HitDirectionMath.opacity(age, duration);
            assertTrue(opacity <= previous + 1.0e-6f, "fading out is not monotonic at " + age);
            previous = opacity;
        }
        assertTrue(HitDirectionMath.opacity(duration - 10L, duration) < 0.01f);
        assertEquals(0.0f, HitDirectionMath.opacity(duration, duration));
        assertEquals(0.0f, HitDirectionMath.opacity(-5L, duration));
    }

    @Test
    void aShortDurationStillSlidesInBeforeFading() {
        assertEquals(HitDirectionMath.SLIDE_MS, HitDirectionMath.fadeStart(400L));
        assertEquals(900L, HitDirectionMath.fadeStart(3000L));
    }

    @Test
    void anArcSlidesOntoTheRingAndUnfolds() {
        assertEquals(1.0f, HitDirectionMath.slide(0L), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.slide(HitDirectionMath.SLIDE_MS), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.slide(5000L), 1.0e-6f);
        assertEquals(0.6f, HitDirectionMath.spanScale(0L, 1000L), 1.0e-6f);
        float peak = 0.0f;
        for (long age = 0L; age <= 300L; age += 5L) peak = Math.max(peak, HitDirectionMath.spanScale(age, 1000L));
        assertTrue(peak > 1.0f && peak < 1.1f, "a slight overshoot, not a wobble: " + peak);
        assertEquals(1.0f, HitDirectionMath.spanScale(300L, 1000L), 1.0e-6f);
        assertTrue(HitDirectionMath.spanScale(990L, 1000L) < 0.9f);
        assertEquals(1.4f, HitDirectionMath.thicknessScale(0L), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.thicknessScale(240L), 1.0e-6f);
    }

    @Test
    void theCrescentIsFullInTheMiddleAndNothingAtTheTips() {
        assertEquals(1.0f, HitDirectionMath.taper(0.0f), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.taper(1.0f), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.taper(-1.0f), 1.0e-6f);
        assertEquals(HitDirectionMath.taper(0.4f), HitDirectionMath.taper(-0.4f), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.tip(0.0f), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.tip(HitDirectionMath.TIP_WIDTH), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.tip(0.8f), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.endFade(0.0f), 1.0e-6f);
        assertEquals(1.0f, HitDirectionMath.endFade(0.45f), 1.0e-6f);
        assertEquals(0.0f, HitDirectionMath.endFade(1.0f), 1.0e-6f);
    }

    @Test
    void aProjectileFlyingIntoTheBoxEntersIt() {
        // The player's box, a block wide around x and z = 0, two high.
        double[] box = {-0.5, 0.0, -0.5, 0.5, 2.0, 0.5};
        assertTrue(enters(box, -3.0, 1.0, 0.0, 0.0, 1.0, 0.0), "straight in from the west");
        assertTrue(enters(box, 2.0, 1.5, 2.0, -1.0, 1.4, -1.0), "diagonally from the south east");
        assertFalse(enters(box, -3.0, 1.0, 0.0, -1.0, 1.0, 0.0), "stops short");
        assertFalse(enters(box, -3.0, 1.0, 2.0, 3.0, 1.0, 2.0), "passes beside");
        assertFalse(enters(box, -3.0, 3.0, 0.0, 3.0, 3.0, 0.0), "passes over");
        assertFalse(enters(box, 0.0, 1.5, 0.0, 3.0, 1.5, 0.0), "our own arrow, leaving the box");
        assertTrue(enters(box, 0.0, 4.0, 0.0, 0.0, 1.0, 0.0), "straight down onto the head");
    }

    private static boolean enters(double[] box, double x0, double y0, double z0, double x1, double y1, double z1) {
        return HitDirectionMath.pathEnters(x0, y0, z0, x1, y1, z1, box[0], box[1], box[2], box[3], box[4], box[5]);
    }

    @Test
    void theGapBetweenBoxesIsTheShortestWay() {
        assertEquals(0.0, HitDirectionMath.boxGap(0, 0, 0, 1, 1, 1, 0.5, 0.5, 0.5, 2, 2, 2), EPS);
        assertEquals(2.0, HitDirectionMath.boxGap(0, 0, 0, 1, 1, 1, 3, 0, 0, 4, 1, 1), EPS);
        assertEquals(Math.sqrt(2.0), HitDirectionMath.boxGap(0, 0, 0, 1, 1, 1, 2, 2, 0, 3, 3, 1), EPS);
        assertEquals(HitDirectionMath.boxGap(0, 0, 0, 1, 1, 1, -4, 0, 0, -3, 1, 1),
                HitDirectionMath.boxGap(-4, 0, 0, -3, 1, 1, 0, 0, 0, 1, 1, 1), EPS);
    }

    @Test
    void theLikeliestAttackerIsCloseSwingingAndFacingUs() {
        assertTrue(Double.isNaN(HitDirectionMath.meleeScore(3.5, true, 1.0, true, false)), "out of reach");
        double near = HitDirectionMath.meleeScore(0.5, false, 0.0, false, false);
        double far = HitDirectionMath.meleeScore(2.0, false, 0.0, false, false);
        assertTrue(near < far);
        assertTrue(HitDirectionMath.meleeScore(1.8, true, 0.0, false, false) < near, "a swing outweighs a little distance");
        assertTrue(HitDirectionMath.meleeScore(1.0, false, 1.0, false, false) < HitDirectionMath.meleeScore(1.0, false, -1.0, false, false));
        assertEquals(HitDirectionMath.meleeScore(1.0, false, -1.0, false, false), HitDirectionMath.meleeScore(1.0, false, 0.0, false, false), EPS,
                "looking away is no worse than looking past");
    }

    @Test
    void aMonsterIsLikelierThanAnAnimalButAnAnimalStillCounts() {
        // A zombie a little further off beats a pig right next to us; on SkyBlock the pig may be a
        // fighter too, so it is never ruled out.
        assertTrue(HitDirectionMath.meleeScore(1.2, false, 0.0, true, false) < HitDirectionMath.meleeScore(0.8, false, 0.0, false, false));
        assertFalse(Double.isNaN(HitDirectionMath.meleeScore(0.8, false, 0.0, false, false)));
        // A swinging animal right next to us still beats an idle monster further away.
        assertTrue(HitDirectionMath.meleeScore(0.5, true, 0.0, false, false) < HitDirectionMath.meleeScore(1.5, false, 0.0, true, false));
    }

    @Test
    void whileTheWorldMayHaveDoneItOnlyACloseSwingCounts() {
        assertTrue(Double.isNaN(HitDirectionMath.meleeScore(0.5, false, 1.0, true, true)), "standing next to us while we burn");
        assertTrue(Double.isNaN(HitDirectionMath.meleeScore(2.8, true, 1.0, true, true)), "swinging, but not close");
        assertFalse(Double.isNaN(HitDirectionMath.meleeScore(1.0, true, 0.0, false, true)));
    }
}
