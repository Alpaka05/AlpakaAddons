package net.alpaka.addons.features.hitmarker;

import net.alpaka.addons.features.hitmarker.HitMarkerAnimation.Frame;
import net.alpaka.addons.features.hitmarker.HitMarkerAnimation.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The marker over time: how it pops and fades, and that a fast fight does not make it flicker. */
class HitMarkerAnimationTest {

    private static final long HIT_MS = 300;
    private static final float EPS = 1e-4f;

    @Test
    void nothingShowsBeforeAHit() {
        assertNull(new HitMarkerAnimation().frame(0, HIT_MS));
    }

    @Test
    void aHitPopsOutHoldsAndFades() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.HIT, 1000, HIT_MS);

        Frame start = marker.frame(1000, HIT_MS);
        assertNotNull(start);
        assertEquals(Kind.HIT, start.kind());
        assertEquals(1f, start.alpha(), EPS);
        assertTrue(start.push() > 1.5f, "the arms start pushed out");

        Frame snapped = marker.frame(1000 + (long) HitMarkerAnimation.POP_MS, HIT_MS);
        assertEquals(0f, snapped.push(), EPS);
        assertEquals(1f, snapped.alpha(), EPS);

        float lastAlpha = 1f;
        for (long t = 1000; t < 1000 + HIT_MS; t += 5) {
            float alpha = marker.frame(t, HIT_MS).alpha();
            assertTrue(alpha <= lastAlpha + EPS, "the marker only ever fades, at " + t);
            assertTrue(alpha > 0f);
            lastAlpha = alpha;
        }
        assertNull(marker.frame(1000 + HIT_MS, HIT_MS));
    }

    @Test
    void aStreamOfHitsNeitherFlickersNorShakes() {
        // A hit every 50 ms for a second, as with a fast dagger: the marker stays up, fully opaque,
        // and after the first pop each hit only nudges the arms.
        long first = 0;
        long last = 1000;
        HitMarkerAnimation replay = new HitMarkerAnimation();
        long nextHit = first;
        for (long t = first; t <= last; t++) {
            if (t == nextHit) {
                replay.trigger(Kind.HIT, t, HIT_MS);
                nextHit += 50;
            }
            Frame frame = replay.frame(t, HIT_MS);
            assertNotNull(frame, "the marker vanished at " + t);
            assertEquals(1f, frame.alpha(), EPS, "the marker faded at " + t);
            if (t > first + HitMarkerAnimation.POP_MS) {
                assertTrue(frame.push() <= HitMarkerAnimation.SMALL_KICK + EPS, "the arms jumped at " + t);
            }
        }
    }

    @Test
    void aCritTakesOverAHitAtOnce() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.HIT, 0, HIT_MS);
        marker.trigger(Kind.CRIT, 50, HIT_MS);
        Frame frame = marker.frame(50, HIT_MS);
        assertEquals(Kind.CRIT, frame.kind());
        assertTrue(frame.push() > 2f, "a crit pops out with its own, bigger kick");
    }

    @Test
    void aPlainHitRightAfterACritKeepsTheCrit() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.CRIT, 0, HIT_MS);
        marker.trigger(Kind.HIT, 60, HIT_MS);
        assertEquals(Kind.CRIT, marker.frame(60, HIT_MS).kind());
        // And it keeps the marker up from the new hit on.
        assertNotNull(marker.frame(60 + HIT_MS - 1, HIT_MS));
    }

    @Test
    void aPlainHitLaterShowsAsAHitAgain() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.CRIT, 0, HIT_MS);
        marker.trigger(Kind.HIT, 200, HIT_MS);
        assertEquals(Kind.HIT, marker.frame(200, HIT_MS).kind());
    }

    @Test
    void aKillFlashesBeatsTwiceAndStaysLonger() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.KILL, 0, HIT_MS);
        assertEquals(1f, marker.frame(0, HIT_MS).flash(), EPS);
        assertEquals(0f, marker.frame(150, HIT_MS).flash(), EPS);
        // The second beat swells the arms out again after the first pop has snapped back.
        assertTrue(marker.frame(72, HIT_MS).push() < 0.2f);
        assertEquals(1f, marker.frame(145, HIT_MS).push(), 0.05f);

        assertEquals(450, HitMarkerAnimation.duration(Kind.KILL, HIT_MS));
        assertNotNull(marker.frame(400, HIT_MS));
        assertNull(marker.frame(450, HIT_MS));
    }

    @Test
    void killsInOneSweepBeatOnce() {
        // Several mobs dying to one swing: the second beat is not started over for each of them.
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.KILL, 0, HIT_MS);
        marker.trigger(Kind.KILL, 50, HIT_MS);
        assertEquals(1f, marker.frame(145, HIT_MS).push(), 0.05f);
    }

    @Test
    void aHitAfterTheMarkerIsGoneStartsAfresh() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.KILL, 0, HIT_MS);
        marker.trigger(Kind.HIT, 1000, HIT_MS);
        Frame frame = marker.frame(1000, HIT_MS);
        assertEquals(Kind.HIT, frame.kind());
        assertEquals(0f, frame.flash(), EPS);
    }

    @Test
    void clearTakesTheMarkerAway() {
        HitMarkerAnimation marker = new HitMarkerAnimation();
        marker.trigger(Kind.HIT, 0, HIT_MS);
        marker.clear();
        assertNull(marker.frame(10, HIT_MS));
    }
}
