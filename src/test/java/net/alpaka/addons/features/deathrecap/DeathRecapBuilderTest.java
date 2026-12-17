package net.alpaka.addons.features.deathrecap;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeathRecapBuilderTest {
    private static final long DEATH = 100_000L;
    private static final DeathLine MUTT = DeathLine.parse(" ☠ You were killed by Glacite Mutt.");

    /** One sample per tick from {@code fromMs} to {@code toMs}, health from {@code at}. */
    private interface Health {
        float at(long timeMs);
    }

    private static HealthHistory ticks(long fromMs, long toMs, float max, int flags, Health health) {
        HealthHistory history = new HealthHistory(512);
        for (long t = fromMs; t <= toMs; t += 50L) history.add(t, health.at(t), max, flags, HitTag.NONE);
        return history;
    }

    private static DeathRecap build(HealthHistory history) {
        return build(history, HitTag.NONE);
    }

    private static DeathRecap build(HealthHistory history, HitTag fatalTag) {
        return DeathRecapBuilder.build(history.window(DEATH - DeathRecapBuilder.WINDOW_MS, DEATH + 5_000L), DEATH,
                MUTT, 0, fatalTag, "Glacite Tunnels", null, 0);
    }

    @Test
    void stepsHitsAndTheFatalOne() {
        HealthHistory history = ticks(DEATH - 10_000L, DEATH - 50L, 5_000.0f, HealthHistory.SKYBLOCK, t -> {
            if (t >= DEATH - 1_000L) return 1_000.0f;
            if (t >= DEATH - 4_000L) return 3_300.0f;
            if (t >= DEATH - 8_000L) return 4_620.0f;
            return 5_000.0f;
        });
        DeathRecap recap = build(history);

        assertTrue(recap.absolute());
        assertTrue(recap.hasHealth());
        assertEquals(5_000.0f, recap.maxHealth());
        assertEquals(5_000.0f, recap.top());
        assertEquals(List.of(
                new DeathRecap.Step(-10_000L, 5_000.0f),
                new DeathRecap.Step(-8_000L, 4_620.0f),
                new DeathRecap.Step(-4_000L, 3_300.0f),
                new DeathRecap.Step(-1_000L, 1_000.0f),
                new DeathRecap.Step(0L, 0.0f)), recap.steps());
        // Biggest three; the -380 nibble is the fourth and left out.
        assertEquals(List.of(
                new DeathRecap.Hit(-1_000L, 2_300.0f, HitTag.NONE, false),
                new DeathRecap.Hit(-4_000L, 1_320.0f, HitTag.NONE, false),
                new DeathRecap.Hit(0L, 1_000.0f, HitTag.NONE, true)), recap.hits());
        assertEquals(5_000.0f, recap.peak());
        assertEquals(8_000L, recap.fallMs());
        assertEquals("Glacite Tunnels", recap.place());
    }

    @Test
    void theTagBeforeTheBarDropBelongsToThatHit() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 3_000L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        // The burn's damage event comes a tick before the action bar shows the lower health.
        history.add(DEATH - 2_050L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.FIRE);
        history.add(DEATH - 2_000L, 4_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 1_000L, 2_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        DeathRecap recap = build(history);

        assertEquals(HitTag.NONE, hitAt(recap, -1_000L).tag());
        assertEquals(HitTag.FIRE, hitAt(recap, -2_000L).tag());
        assertEquals(HitTag.NONE, hitAt(recap, 0L).tag());
    }

    @Test
    void theFatalHitTakesTheEventNoSampleSaw() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 2_000L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 50L, 600.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.FALL);

        // The fall was the last hit the samples saw; what came after it is not known from them.
        assertEquals(HitTag.NONE, hitAt(build(history), 0L).tag());
        assertEquals(HitTag.LAVA, hitAt(build(history, HitTag.LAVA), 0L).tag());
        assertEquals(HitTag.FALL, hitAt(build(history, HitTag.LAVA), -50L).tag());
    }

    @Test
    void aTagAfterTheLastDropIsTheFatalOne() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 2_000L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 1_000L, 900.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 50L, 900.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.VOID);

        assertEquals(HitTag.VOID, hitAt(build(history, HitTag.LAVA), 0L).tag());
    }

    @Test
    void theRespawnRefillIsCutOff() {
        // Hypixel fills the health back up at spawn; the action bar can show that before the line.
        HealthHistory history = ticks(DEATH - 10_000L, DEATH, 5_000.0f, HealthHistory.SKYBLOCK, t -> {
            if (t >= DEATH - 200L) return 5_000.0f;
            if (t >= DEATH - 600L) return 300.0f;
            return 5_000.0f;
        });
        DeathRecap recap = build(history);

        DeathRecap.Step last = recap.steps().get(recap.steps().size() - 1);
        assertEquals(new DeathRecap.Step(0L, 0.0f), last);
        assertEquals(new DeathRecap.Step(-600L, 300.0f), recap.steps().get(recap.steps().size() - 2));
        assertEquals(new DeathRecap.Hit(0L, 300.0f, HitTag.NONE, true), hitAt(recap, 0L));
        assertEquals(new DeathRecap.Hit(-600L, 4_700.0f, HitTag.NONE, false), recap.hits().get(0));
    }

    @Test
    void aBigHealLongerBeforeIsKept() {
        HealthHistory history = ticks(DEATH - 10_000L, DEATH - 50L, 5_000.0f, HealthHistory.SKYBLOCK, t -> {
            if (t >= DEATH - 2_000L) return 1_500.0f;
            if (t >= DEATH - 5_000L) return 5_000.0f;
            if (t >= DEATH - 7_000L) return 800.0f;
            return 5_000.0f;
        });
        DeathRecap recap = build(history);

        assertTrue(recap.steps().contains(new DeathRecap.Step(-5_000L, 5_000.0f)));
        assertEquals(new DeathRecap.Hit(0L, 1_500.0f, HitTag.NONE, true), hitAt(recap, 0L));
        assertEquals(2_000L, recap.fallMs());
    }

    @Test
    void vanillaHealthGoesInPercent() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 3_000L, 20.0f, 20.0f, 0, HitTag.NONE);
        history.add(DEATH - 2_000L, 10.0f, 20.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 1_000L, 4.0f, 20.0f, 0, HitTag.NONE);
        DeathRecap recap = build(history);

        assertFalse(recap.absolute());
        assertEquals(100.0f, recap.maxHealth());
        assertEquals(new DeathRecap.Step(-3_000L, 100.0f), recap.steps().get(0));
        assertEquals(new DeathRecap.Hit(-2_000L, 50.0f, HitTag.NONE, false), hitAt(recap, -2_000L));
        assertEquals(new DeathRecap.Hit(0L, 20.0f, HitTag.NONE, true), hitAt(recap, 0L));
    }

    @Test
    void regenerationNoiseIsNoHit() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 3_000L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 2_000L, 4_980.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 1_000L, 4_950.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        DeathRecap recap = build(history);

        assertEquals(List.of(
                new DeathRecap.Hit(0L, 4_950.0f, HitTag.NONE, true),
                new DeathRecap.Hit(-1_000L, 30.0f, HitTag.NONE, false)), recap.hits());
        assertEquals(4, recap.steps().size());
    }

    @Test
    void ofTwoTheSameTheLaterComesFirst() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 3_000L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 2_000L, 4_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH - 1_000L, 3_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        DeathRecap recap = build(history);

        assertEquals(List.of(0L, -1_000L, -2_000L), recap.hits().stream().map(DeathRecap.Hit::offsetMs).toList());
    }

    @Test
    void killedAtOnceFromFullHealth() {
        HealthHistory history = ticks(DEATH - 10_000L, DEATH - 50L, 5_000.0f, HealthHistory.SKYBLOCK, t -> 5_000.0f);
        DeathRecap recap = build(history);

        assertEquals(0L, recap.fallMs());
        assertEquals(List.of(new DeathRecap.Hit(0L, 5_000.0f, HitTag.NONE, true)), recap.hits());
    }

    @Test
    void samplesAfterTheLineAreLeftOut() {
        HealthHistory history = new HealthHistory(16);
        history.add(DEATH - 1_000L, 2_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        history.add(DEATH + 50L, 5_000.0f, 5_000.0f, HealthHistory.SKYBLOCK, HitTag.NONE);
        DeathRecap recap = build(history);

        assertEquals(2_000.0f, recap.peak());
        assertEquals(new DeathRecap.Hit(0L, 2_000.0f, HitTag.NONE, true), hitAt(recap, 0L));
    }

    @Test
    void noHealthSeen() {
        DeathRecap recap = build(new HealthHistory(16));

        assertFalse(recap.hasHealth());
        assertTrue(recap.hits().isEmpty());
        assertEquals(List.of(new DeathRecap.Step(0L, 0.0f)), recap.steps());
        assertNull(recap.mobs());
    }

    @Test
    void theSampleCardIsARealOne() {
        DeathRecap recap = DeathRecapSample.recap(DEATH);

        assertTrue(recap.absolute());
        assertEquals("Killed by Glacite Mutt", recap.line().title());
        assertEquals(3, recap.hits().size());
        // The heavy hit, the burn and the fatal one; the two nibbles are left out.
        assertEquals(new DeathRecap.Hit(-1_200L, 2_140.0f, HitTag.NONE, false), recap.hits().get(0));
        assertEquals(new DeathRecap.Hit(-2_600L, 1_460.0f, HitTag.FIRE, false), recap.hits().get(1));
        assertTrue(recap.hits().get(2).fatal());
        assertEquals(8_200L, recap.fallMs());
    }

    private static DeathRecap.Hit hitAt(DeathRecap recap, long offsetMs) {
        return recap.hits().stream().filter(h -> h.offsetMs() == offsetMs).findFirst()
                .orElseThrow(() -> new AssertionError("no hit at " + offsetMs + " in " + recap.hits()));
    }
}
