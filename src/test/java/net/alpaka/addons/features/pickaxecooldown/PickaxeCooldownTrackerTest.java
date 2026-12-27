package net.alpaka.addons.features.pickaxecooldown;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PickaxeCooldownTrackerTest {

    private static final List<String> PICKOBULUS_LORE = List.of(
            "Breaking Power 9",
            "",
            "⦾ Ability: Pickobulus  RIGHT CLICK",
            "Throw your pickaxe to create an",
            "explosion mining all ores in a 3 block radius.",
            "Cooldown: 50s",
            "",
            "a LEGENDARY PICKAXE a");

    private static List<String> tab(String line) {
        return List.of("Area: Dwarven Mines", "Pickaxe Ability:", line, "Powders:");
    }

    @Test
    void readyByDefaultOnceTheAbilityIsKnown() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        assertFalse(t.knowsAbility());
        t.onHeldLore(PICKOBULUS_LORE);
        assertTrue(t.knowsAbility());
        assertEquals("Pickobulus", t.abilityName());
        assertEquals(1.0f, t.progress(0));
        assertFalse(t.pollReady(0));
    }

    @Test
    void useEmptiesAndTheLoreCooldownFillsIt() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 10_000, true);
        assertEquals(0.0f, t.progress(10_000));
        assertEquals(0.5f, t.progress(35_000), 0.001f);
        assertFalse(t.pollReady(60_000));
        assertTrue(t.progress(60_000) < 1.0f, "full only once Hypixel says so");
        t.onChat("Pickobulus is now available!", 60_300, true);
        assertTrue(t.pollReady(60_300));
        assertFalse(t.pollReady(60_350));
        assertEquals(1.0f, t.progress(60_300));
    }

    @Test
    void widgetPinsTheWholeSecondWhenTheLoreWasWrong() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        // Stale "Available" right after the use is ignored.
        t.onTabList(tab("Pickobulus: Available"), 300);
        assertTrue(t.isCooling());
        // The real cooldown is 40 s (Sky Mall the lore knew nothing of): "40s" just after the use,
        // then "39s" a second later.
        t.onTabList(tab("Pickobulus: 40s"), 700);
        t.onTabList(tab("Pickobulus: 39s"), 1_700);
        assertEquals(40_000, t.readyAt());
        assertFalse(t.pollReady(40_000));
        t.onTabList(tab("Pickobulus: Available"), 40_700);
        assertTrue(t.pollReady(40_700));
    }

    /** The tab list as it really arrives: a hash set, so other widgets' lines sit after the header. */
    @Test
    void widgetIsFoundWhereverItsLineIs() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onTabList(List.of(" Pickobulus: 14s", "Powders:", "Pickaxe Ability:", " Ends In: 13h", "Ends in: 16m"), 35_000);
        assertEquals("Pickobulus", t.abilityName());
        assertEquals(49_000, t.readyAt());
        t.onTabList(List.of("Ends in: 15m", "Pickaxe Ability:", " Snowstorm: Available", " Pickobulus: 5s"), 44_100);
        assertTrue(t.isCooling());
        assertEquals(49_000, t.readyAt());
        assertFalse(t.pollReady(49_000));
        t.onTabList(List.of(" Pickobulus: Available", "Pickaxe Ability:"), 49_500);
        assertTrue(t.pollReady(49_500));
    }

    @Test
    void otherWidgetsAreNeverTakenForTheAbility() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onTabList(List.of("Pickaxe Ability:", " Ends In: 13h", " Mithril Miner: 23.3%"), 0);
        assertFalse(t.knowsAbility());
        assertFalse(t.isCooling());
    }

    @Test
    void unchangedWidgetLineIsNotANewReading() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        t.onTabList(tab("Mining Speed Boost: 120s"), 500);
        long ready = t.readyAt();
        for (long now = 550; now < 1_400; now += 50) t.onTabList(tab("Mining Speed Boost: 120s"), now);
        assertEquals(ready, t.readyAt());
        assertEquals(120_000, ready);
    }

    @Test
    void widgetAloneStartsACooldownJoinedMidway() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onTabList(tab("Mining Speed Boost: 106s"), 1_000);
        assertTrue(t.isCooling());
        assertTrue(t.readyAt() > 1_000 + 105_000 - 300 && t.readyAt() <= 1_000 + 106_050);
        float p = t.progress(1_000);
        assertTrue(p > 0.1f && p < 0.15f, "about 14 of 120 seconds gone: " + p);
    }

    @Test
    void widgetAvailableEndsACooldownEarly() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        t.onTabList(tab("Mining Speed Boost: 50s"), 70_000);
        t.onTabList(tab("Mining Speed Boost: Available"), 80_000);
        assertFalse(t.isCooling());
        assertTrue(t.pollReady(80_000));
    }

    @Test
    void lastSecondAfterReadyDoesNotRestartIt() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onTabList(tab("Pickobulus: 50s"), 200);
        t.onTabList(tab("Pickobulus: 3s"), 47_900);
        t.onChat("Pickobulus is now available!", 50_000, true);
        assertTrue(t.pollReady(50_000));
        // A lagging lobby's widget is seconds behind the chat.
        t.onTabList(tab("Pickobulus: 2s"), 50_300);
        t.onTabList(tab("Pickobulus: 1s"), 52_600);
        assertFalse(t.isCooling());
        t.onTabList(tab("Pickobulus: Available"), 53_900);
        assertFalse(t.pollReady(54_000));
    }

    @Test
    void availableMessageEndsTheCooldownWithAndWithoutTheWidget() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        t.onChat("Mining Speed Boost is now available!", 90_000, true);
        assertFalse(t.isCooling());
        assertTrue(t.pollReady(90_000));

        PickaxeCooldownTracker w = new PickaxeCooldownTracker();
        w.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        w.onTabList(tab("Mining Speed Boost: 31s"), 89_000);
        w.onChat("Mining Speed Boost is now available!", 90_000, true);
        assertFalse(w.isCooling());
        assertTrue(w.pollReady(90_000));
    }

    /**
     * As in the maintainer's game on 2026-12-25, 21:18:24: used the moment it was ready, with the
     * widget still at "1s". It took that second for the new cooldown's, showed the ability as ready
     * a second later and sent the notice, and the ring stayed full until the widget was at "45s".
     */
    @Test
    void usedWhileTheWidgetStillCountsTheLastSecond() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onTabList(tab("Pickobulus: 50s"), 700);
        t.onTabList(tab("Pickobulus: 2s"), 48_700);
        t.onTabList(tab("Pickobulus: 1s"), 49_700);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 50_100, true);
        for (long now = 50_100; now < 100_100; now += 50) {
            long left = 100_100 - now;
            String line = now < 50_700 ? "Pickobulus: 1s" : now < 51_300 ? "Pickobulus: Available"
                    : "Pickobulus: " + (left + 999) / 1000 + "s";
            t.onTabList(tab(line), now);
            // The first cooldown's chat line, late.
            if (now == 53_300) t.onChat("Pickobulus is now available!", now, true);
            assertFalse(t.pollReady(now), "ready at " + now);
            assertTrue(t.isCooling(), "not cooling at " + now);
            assertEquals(100_100, t.readyAt());
        }
        t.onChat("Pickobulus is now available!", 100_200, true);
        assertTrue(t.pollReady(100_200));
    }

    @Test
    void lateLineOfTheLastCooldownIsIgnoredWithoutTheWidgetToo() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 50_000, true);
        t.onChat("Pickobulus is now available!", 55_000, true);
        assertTrue(t.isCooling());
        // Only the one that was missing: the next is about this cooldown (a Mineshaft resets it).
        t.onChat("Pickobulus is now available!", 58_000, true);
        assertTrue(t.pollReady(58_000));
    }

    @Test
    void noNoticeWhenUsedInTheMomentItComesReady() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onChat("Pickobulus is now available!", 50_000, true);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 50_010, true);
        assertFalse(t.pollReady(50_050));
        assertTrue(t.isCooling());
    }

    @Test
    void readyWithoutAWordFromHypixelAfterAWhile() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        assertFalse(t.pollReady(51_999));
        assertTrue(t.pollReady(52_000));
    }

    /** Whatever part of its second the widget changes at, a cooldown joined midway is never early. */
    @Test
    void joinedMidwayIsNeverEarly() {
        for (long phase = 0; phase < 1_000; phase += 100) {
            PickaxeCooldownTracker t = new PickaxeCooldownTracker();
            for (int s = 45; s > 0; s--) t.onTabList(tab("Pickobulus: " + s + "s"), 45_000 - s * 1_000L + phase);
            assertTrue(t.readyAt() >= 45_000, "phase " + phase + ": " + t.readyAt());
            assertTrue(t.readyAt() <= 46_000, "phase " + phase + ": " + t.readyAt());
        }
    }

    @Test
    void aCooldownThatIsNoWholeSecondStays() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.setSkyMallApplies(true);
        t.onHeldLore(List.of("Ability: Pickobulus  RIGHT CLICK", "Cooldown: 48s", "LEGENDARY DRILL"));
        t.onChat("New buff: -20% Pickaxe Ability cooldowns.", 0, false);
        t.onChat("You used your Pickobulus Pickaxe Ability!", 0, true);
        t.onTabList(tab("Pickobulus: 38s"), 900);
        t.onTabList(tab("Pickobulus: 37s"), 1_900);
        assertEquals(38_400, t.readyAt());
    }

    @Test
    void onCooldownMessageNeedsAToolInHand() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onHeldLore(PICKOBULUS_LORE);
        t.onChat("This ability is on cooldown for 12s.", 1_000, false);
        assertFalse(t.isCooling());
        t.onChat("This ability is on cooldown for 12s.", 1_000, true);
        assertTrue(t.isCooling());
        assertTrue(t.readyAt() >= 1_000 + 11_000 - 200 && t.readyAt() <= 1_000 + 13_000);
    }

    @Test
    void skyMallBuffShortensOnlyOnItsIslands() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("New buff: -20% Pickaxe Ability cooldowns.", 0, false);
        t.setSkyMallApplies(false);
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        assertEquals(120_000, t.readyAt());
        t.setSkyMallApplies(true);
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 200_000, true);
        assertEquals(296_000, t.readyAt());
        t.onChat("New buff: Gain +100 Mining Speed.", 300_000, false);
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 400_000, true);
        assertEquals(520_000, t.readyAt());
    }

    @Test
    void recognizesMiningTools() {
        assertTrue(PickaxeCooldownTracker.isMiningTool(PICKOBULUS_LORE));
        assertTrue(PickaxeCooldownTracker.isMiningTool(List.of("Fuel: 3,000/3,000", "MYTHIC DRILL")));
        assertTrue(PickaxeCooldownTracker.isMiningTool(List.of("EPIC GAUNTLET")));
        assertFalse(PickaxeCooldownTracker.isMiningTool(List.of("LEGENDARY SWORD")));
        assertFalse(PickaxeCooldownTracker.isMiningTool(List.of("Used to craft a drill")));
    }

    @Test
    void parsesDurations() {
        assertEquals(106_000, PickaxeCooldownTracker.parseDuration("106s"));
        assertEquals(106_000, PickaxeCooldownTracker.parseDuration("1m 46s"));
    }

    @Test
    void clockFollowsServerTicksAndNeverGoesBack() {
        PaceClock c = new PaceClock();
        assertEquals(0, c.read(100, 0, true, 0));
        // Smooth within a tick, but not past it.
        assertEquals(30, c.read(100, 0, true, 30));
        assertEquals(50, c.read(100, 0, true, 80));
        // A lagging server: one ping in 200 ms is one tick, 50 ms.
        assertEquals(50, c.read(101, 200, true, 200));
        // A ping arriving late cannot move the clock back.
        assertEquals(100, c.read(102, 260, true, 260));
        // No pings: the wall clock.
        assertEquals(1_100, c.read(102, 260, false, 1_260));
        assertEquals(1_100, c.read(103, 1_300, true, 1_300));
        assertEquals(1_150, c.read(104, 1_350, true, 1_350));
    }

    @Test
    void morePingsThanTicksDoNotSpeedUpTheClock() {
        PaceClock c = new PaceClock();
        c.read(0, 0, true, 0);
        long value = 0;
        // 25 pings a second for 48 seconds, read every 10 ms.
        for (long now = 10; now <= 48_000; now += 10) {
            long pings = now / 40;
            value = c.read(pings, pings * 40, true, now);
            assertTrue(value <= now + PaceClock.MS_PER_TICK, value + " at " + now);
        }
        assertTrue(value >= 47_900, "and it does not fall behind: " + value);
    }

    @Test
    void pingsHeldUpOnTheWayStillCount() {
        PaceClock c = new PaceClock();
        c.read(0, 0, true, 0);
        assertEquals(50, c.read(0, 0, true, 990));
        assertEquals(1_000, c.read(20, 1_000, true, 1_000));
    }
}
