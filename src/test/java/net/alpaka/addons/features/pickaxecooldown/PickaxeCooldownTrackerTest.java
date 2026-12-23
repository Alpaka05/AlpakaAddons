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
        assertFalse(t.pollReady(59_999));
        assertTrue(t.pollReady(60_000));
        assertFalse(t.pollReady(60_050));
        assertEquals(1.0f, t.progress(60_000));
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
        assertFalse(t.pollReady(39_999));
        assertTrue(t.pollReady(40_000));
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
        assertFalse(t.pollReady(48_900));
        assertTrue(t.pollReady(49_000));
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
        assertTrue(t.pollReady(50_000));
        t.onTabList(tab("Pickobulus: 1s"), 50_300);
        assertFalse(t.isCooling());
        t.onTabList(tab("Pickobulus: Available"), 50_900);
        assertFalse(t.pollReady(51_000));
    }

    @Test
    void availableMessageCountsOnlyWithoutTheWidget() {
        PickaxeCooldownTracker t = new PickaxeCooldownTracker();
        t.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        t.onChat("Mining Speed Boost is now available!", 90_000, true);
        assertFalse(t.isCooling());
        assertTrue(t.pollReady(90_000));

        PickaxeCooldownTracker w = new PickaxeCooldownTracker();
        w.onChat("You used your Mining Speed Boost Pickaxe Ability!", 0, true);
        w.onTabList(tab("Mining Speed Boost: 31s"), 89_000);
        w.onChat("Mining Speed Boost is now available!", 90_000, true);
        assertTrue(w.isCooling());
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
