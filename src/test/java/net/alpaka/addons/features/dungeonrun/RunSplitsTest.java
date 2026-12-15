package net.alpaka.addons.features.dungeonrun;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Splits, sections and the best run, on the runs RunRecorderTest builds from the real game log. */
class RunSplitsTest {

    private static List<String> labels(List<RunSplits.Split> splits) {
        return splits.stream().map(RunSplits.Split::label).toList();
    }

    private static DungeonRun run(String floor, long startedAt, int officialSeconds, boolean completed, boolean partial) {
        DungeonRun run = new DungeonRun();
        run.floor = floor;
        run.startedAt = startedAt;
        run.id = Long.toString(startedAt, 36);
        run.officialSeconds = officialSeconds;
        run.durationMs = Math.max(0, officialSeconds) * 1000L;
        run.completed = completed;
        run.partial = partial;
        run.events.add(new RunEvent(0, RunEvent.Kind.START, null, null));
        return run;
    }

    private static void end(DungeonRun run) {
        run.events.add(new RunEvent(run.durationMs, RunEvent.Kind.END, null, null));
    }

    @Test
    void theSlowRunAgainstTheFastOne() {
        DungeonRun fast = RunRecorderTest.fastF5();
        DungeonRun slow = RunRecorderTest.slowF5();
        List<RunSplits.Split> splits = RunSplits.compare(slow, fast);
        assertEquals(List.of("Blood Open", "Watcher Done", "Blood Clear", "Boss Entry", RunSplits.BOSS_DOWN), labels(splits));
        assertEquals(List.of(53_000L, 143_000L, 213_000L, 295_000L, 317_000L), splits.stream().map(RunSplits.Split::t).toList());
        // Each split later than in the 3:10 run...
        assertEquals(List.of(19_000L, 23_000L, 49_000L, 126_000L, 127_000L), splits.stream().map(RunSplits.Split::delta).toList());
        // ...and where the time went: the rest of the clear after the blood room, 82s against 5s.
        assertEquals(List.of(53_000L, 90_000L, 70_000L, 82_000L, 22_000L), splits.stream().map(RunSplits.Split::segment).toList());
        assertEquals(List.of(19_000L, 4_000L, 26_000L, 77_000L, 1_000L), splits.stream().map(RunSplits.Split::segmentDelta).toList());
    }

    @Test
    void theFastRunAgainstTheSlowOneIsFasterEverywhere() {
        List<RunSplits.Split> splits = RunSplits.compare(RunRecorderTest.fastF5(), RunRecorderTest.slowF5());
        for (RunSplits.Split split : splits) {
            assertTrue(split.delta() < 0, split.label());
            assertTrue(split.segmentDelta() < 0, split.label());
        }
    }

    @Test
    void withoutAReferenceThereIsNothingToCompare() {
        List<RunSplits.Split> splits = RunSplits.compare(RunRecorderTest.fastF5(), null);
        assertEquals(5, splits.size());
        for (RunSplits.Split split : splits) {
            assertNull(split.delta());
            assertNull(split.segmentDelta());
        }
    }

    @Test
    void aSegmentIsComparedOnlyWhereBothRunsHaveItsTwoSplits() {
        DungeonRun run = RunRecorderTest.slowF5();
        DungeonRun reference = RunRecorderTest.fastF5();
        // The reference missed the Watcher's line (another mod hid it, or the player was elsewhere).
        reference.events.removeIf(event -> event.kind == RunEvent.Kind.WATCHER_DONE);
        List<RunSplits.Split> splits = RunSplits.compare(run, reference);
        RunSplits.Split watcher = splits.get(1);
        assertEquals("Watcher Done", watcher.label());
        assertNull(watcher.delta());
        RunSplits.Split clear = splits.get(2);
        assertEquals("Blood Clear", clear.label());
        assertEquals(49_000L, clear.delta());
        // Its segment starts at Watcher Done, which the reference lacks.
        assertNull(clear.segmentDelta());
    }

    @Test
    void theBossDownSplitIsHypixelsTime() {
        DungeonRun run = run("F5", 1_000L, 190, true, false);
        run.durationMs = 191_200;
        end(run);
        List<RunSplits.Checkpoint> checkpoints = RunSplits.checkpoints(run);
        assertEquals(RunSplits.BOSS_DOWN, checkpoints.get(checkpoints.size() - 1).label());
        assertEquals(190_000, checkpoints.get(checkpoints.size() - 1).t());
        // A run the boss was not defeated in has no such split.
        DungeonRun failed = run("F5", 2_000L, -1, false, false);
        failed.durationMs = 400_000;
        end(failed);
        assertTrue(RunSplits.checkpoints(failed).isEmpty());
    }

    @Test
    void bandsOfAnF5Run() {
        List<RunSplits.Band> bands = RunSplits.bands(RunRecorderTest.fastF5());
        assertEquals(4, bands.size());
        assertBand(bands.get(0), RunSplits.Section.CLEAR, 0, 34_000);
        assertBand(bands.get(1), RunSplits.Section.BLOOD, 34_000, 164_000);
        assertBand(bands.get(2), RunSplits.Section.CLEAR, 164_000, 169_000);
        assertBand(bands.get(3), RunSplits.Section.BOSS, 169_000, 190_000);
    }

    @Test
    void bandsWhenTheBloodLinesAreMissing() {
        DungeonRun run = run("F7", 1_000L, 300, true, false);
        run.events.add(new RunEvent(200_000, RunEvent.Kind.BOSS_ENTER, null, null));
        end(run);
        List<RunSplits.Band> bands = RunSplits.bands(run);
        assertEquals(2, bands.size());
        assertBand(bands.get(0), RunSplits.Section.CLEAR, 0, 200_000);
        assertBand(bands.get(1), RunSplits.Section.BOSS, 200_000, 300_000);

        // The blood room was opened but never cleared before the boss.
        DungeonRun open = run("F5", 2_000L, 300, true, false);
        open.events.add(new RunEvent(40_000, RunEvent.Kind.BLOOD_OPEN, null, null));
        open.events.add(new RunEvent(250_000, RunEvent.Kind.BOSS_ENTER, null, null));
        end(open);
        List<RunSplits.Band> openBands = RunSplits.bands(open);
        assertEquals(3, openBands.size());
        assertBand(openBands.get(1), RunSplits.Section.BLOOD, 40_000, 250_000);
    }

    @Test
    void theProfessorsPhases() {
        List<RunSplits.Band> phases = RunSplits.bossPhases(RunRecorderTest.f3());
        assertEquals(List.of("Guardians", "Professor", "Transformed"), phases.stream().map(RunSplits.Band::label).toList());
        assertBand(phases.get(0), RunSplits.Section.BOSS, 323_000, 335_000);
        assertBand(phases.get(1), RunSplits.Section.BOSS, 335_000, 344_000);
        assertBand(phases.get(2), RunSplits.Section.BOSS, 344_000, 363_000);
        assertTrue(RunSplits.bossPhases(RunRecorderTest.fastF5()).isEmpty(), "F5 has one phase only");
    }

    @Test
    void floorSevenPhasesAndSections() {
        DungeonRun run = run("F7", 1_000L, 360, true, false);
        run.events.add(new RunEvent(100_000, RunEvent.Kind.BOSS_ENTER, null, null));
        String[] labels = {"Maxor Down", "Storm Down", "Section 1", "Section 2", "Section 3", RunChat.TERMINALS_DONE, "Goldor Down"};
        long[] times = {140_000, 190_000, 210_000, 230_000, 250_000, 270_000, 300_000};
        for (int i = 0; i < labels.length; i++) run.events.add(new RunEvent(times[i], RunEvent.Kind.BOSS_PHASE, null, labels[i]));
        end(run);
        List<RunSplits.Band> phases = RunSplits.bossPhases(run);
        assertEquals(List.of("Maxor", "Storm", "Section 1", "Section 2", "Section 3", "Section 4", "Goldor", "Necron"),
                phases.stream().map(RunSplits.Band::label).toList());
        assertBand(phases.get(7), RunSplits.Section.BOSS, 300_000, 360_000);

        DungeonRun master = run("M7", 2_000L, 420, true, false);
        master.events.add(new RunEvent(100_000, RunEvent.Kind.BOSS_ENTER, null, null));
        master.events.add(new RunEvent(380_000, RunEvent.Kind.BOSS_PHASE, null, "Necron Down"));
        end(master);
        List<RunSplits.Band> masterPhases = RunSplits.bossPhases(master);
        assertEquals("Wither King", masterPhases.get(masterPhases.size() - 1).label());
    }

    @Test
    void theBestRun() {
        DungeonRun slow = run("F5", 1_000L, 317, true, false);
        DungeonRun fast = run("F5", 2_000L, 190, true, false);
        DungeonRun lateJoin = run("F5", 3_000L, 150, true, true);
        DungeonRun failed = run("F5", 4_000L, -1, false, false);
        failed.durationMs = 100_000;
        List<DungeonRun> runs = List.of(slow, fast, lateJoin, failed);
        assertSame(fast, RunSplits.best(runs, null));
        assertSame(slow, RunSplits.best(runs, fast));
        // The same run read again from the file is the same run.
        DungeonRun fastAgain = run("F5", 2_000L, 190, true, false);
        assertSame(slow, RunSplits.best(runs, fastAgain));
        assertNull(RunSplits.best(List.of(lateJoin, failed), null));
    }

    @Test
    void aTieOfWholeSecondsGoesToTheMeasuredTime() {
        DungeonRun a = run("F5", 1_000L, 190, true, false);
        a.durationMs = 190_400;
        DungeonRun b = run("F5", 2_000L, 190, true, false);
        b.durationMs = 189_900;
        assertTrue(b.fasterThan(a));
        assertSame(b, RunSplits.best(List.of(a, b), null));
    }

    private static void assertBand(RunSplits.Band band, RunSplits.Section section, long from, long to) {
        assertEquals(section, band.section(), band.toString());
        assertEquals(from, band.from(), band.toString());
        assertEquals(to, band.to(), band.toString());
    }
}
