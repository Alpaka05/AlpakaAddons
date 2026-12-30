package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.features.dopamine.MiningRhythm.Break;
import net.alpaka.addons.features.dopamine.MiningRhythm.Grade;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MiningComboTest {

    private static final long UNIT = 600;
    private static final long TIMEOUT = 8_000;

    private final List<String> heard = new ArrayList<>();
    private final MiningCombo combo = new MiningCombo(new MiningCombo.Listener() {
        @Override public void rankUp(int rank) { heard.add("rank " + rank); }
        @Override public void milestone(int count) { heard.add("milestone " + count); }
        @Override public void newBest(int count) { heard.add("best " + count); }
    });
    private long now = 1_000_000;

    private void mine(int blocks, Grade grade, boolean flick, int best) {
        for (int i = 0; i < blocks; i++) {
            for (int tick = 0; tick < UNIT / 50; tick++) combo.tick(UNIT, TIMEOUT, now += 50);
            combo.broke(new Break(grade, flick), best, now);
        }
    }

    @Test
    void countsBlocksAndEndsWithTheTime() {
        mine(3, Grade.PERFECT, true, 0);
        combo.spread("SPREAD", 0, now);
        assertEquals(4, combo.count());
        assertEquals(0, combo.tick(UNIT, TIMEOUT, now + TIMEOUT));
        assertEquals(4, combo.tick(UNIT, TIMEOUT, now + TIMEOUT + 50));
        assertEquals(0, combo.count());
        assertEquals(4, combo.endedCount(now + TIMEOUT + 100));
        assertEquals(0, combo.endedCount(now + TIMEOUT + 5_000));
    }

    @Test
    void otherBlocksDoNotStartACombo() {
        combo.spread("SPREAD", 0, now);
        combo.pristine(3, now);
        combo.ability("Mining Speed Boost", now);
        combo.letGo(now);
        assertEquals(0, combo.count());
        assertTrue(combo.feed().isEmpty());
    }

    @Test
    void perfectMiningReachesAndHoldsTheTop() {
        mine(60, Grade.PERFECT, true, 0);
        assertEquals("SSS", MiningCombo.RANKS[combo.rank()]);
        mine(100, Grade.PERFECT, true, 0);
        assertEquals("SSS", MiningCombo.RANKS[combo.rank()]);
    }

    @Test
    void lesserMiningSettlesLower() {
        mine(150, Grade.CLEAN, true, 0);
        int clean = combo.rank();
        combo.clear();
        mine(150, Grade.OK, false, 0);
        int ok = combo.rank();
        combo.clear();
        mine(150, Grade.SLOW, false, 0);
        assertEquals(0, combo.rank());
        assertTrue(clean < 6 && clean >= 3, "clean settles at " + clean);
        assertTrue(ok < clean && ok >= 1, "ok settles at " + ok);
    }

    @Test
    void eachRankIsAnnouncedOncePerCombo() {
        mine(30, Grade.PERFECT, true, 0);
        mine(30, Grade.SLOW, false, 0);
        mine(30, Grade.PERFECT, true, 0);
        List<String> ranks = heard.stream().filter(h -> h.startsWith("rank")).toList();
        assertEquals(ranks.stream().distinct().toList(), ranks);
        assertFalse(ranks.isEmpty());
    }

    @Test
    void milestonesAndNewBest() {
        mine(101, Grade.PERFECT, true, 60);
        List<String> events = heard.stream().filter(h -> !h.startsWith("rank")).toList();
        assertEquals(List.of("milestone 50", "best 61", "milestone 100"), events);
        assertTrue(combo.beatBest());
    }

    @Test
    void aSmallBestIsNothingToCelebrate() {
        mine(40, Grade.PERFECT, true, 10);
        assertFalse(combo.beatBest());
    }

    @Test
    void theFeedCountsUpInsteadOfRepeating() {
        mine(4, Grade.PERFECT, true, 0);
        assertEquals(2, combo.feed().size());
        assertEquals("PERFECT", combo.feed().getFirst().text);
        // The first line has been quiet for no longer than a block each time.
        assertEquals(4, combo.feed().getFirst().count);
        combo.pristine(2, now);
        assertEquals("PRISTINE 2x", combo.feed().getLast().text);
        combo.tick(UNIT, TIMEOUT, now + MiningCombo.FEED_MS + 50);
        assertTrue(combo.feed().isEmpty());
    }

    @Test
    void theFeedKeepsItsLength() {
        combo.broke(new Break(Grade.PERFECT, true), 0, now);
        for (int i = 1; i <= 8; i++) combo.pristine(i, now + i);
        assertEquals(MiningCombo.FEED_LINES, combo.feed().size());
        assertEquals("PRISTINE 8x", combo.feed().getLast().text);
    }
}
