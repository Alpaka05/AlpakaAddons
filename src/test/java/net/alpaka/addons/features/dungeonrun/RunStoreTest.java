package net.alpaka.addons.features.dungeonrun;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The saved runs: one file per floor, the latest runs and the best, and what happens to a bad file. */
class RunStoreTest {

    @TempDir
    File dir;

    @BeforeEach
    void useTempDir() {
        RunStore.useDirectory(dir);
    }

    @AfterEach
    void forget() {
        RunStore.useDirectory(null);
    }

    /** Reads everything from the files again, as after a restart. */
    private void reload() {
        RunStore.useDirectory(dir);
    }

    private static DungeonRun run(String floor, long startedAt, int seconds) {
        DungeonRun run = new DungeonRun();
        run.floor = floor;
        run.startedAt = startedAt;
        run.id = Long.toString(startedAt, 36);
        run.officialSeconds = seconds;
        run.durationMs = seconds * 1000L;
        run.completed = true;
        run.party.add(new DungeonRun.Teammate("Alpakaa", "Berserk", true));
        run.events.add(new RunEvent(0, RunEvent.Kind.START, null, null));
        run.events.add(new RunEvent(34_000, RunEvent.Kind.BLOOD_OPEN, null, null));
        run.events.add(new RunEvent(13_000L, RunEvent.Kind.DEATH, "Alpakaa", "Killed by Skeletor"));
        run.events.sort((a, b) -> Long.compare(a.t, b.t));
        run.events.add(new RunEvent(run.durationMs, RunEvent.Kind.END, null, null));
        return run;
    }

    private void write(String name, String json) throws IOException {
        Files.writeString(new File(dir, name).toPath(), json, StandardCharsets.UTF_8);
    }

    @Test
    void aRunIsSavedAndReadBack() {
        DungeonRun recorded = RunRecorderTest.fastF5();
        RunStore.Added added = RunStore.add(recorded, 20);
        assertNull(added.previousBest());
        assertTrue(added.newBest());
        assertTrue(new File(dir, "F5.json").isFile());

        reload();
        RunStore.Floor floor = RunStore.floor("F5");
        assertEquals(1, floor.runs.size());
        DungeonRun read = floor.runs.get(0);
        assertEquals(recorded.id, read.id);
        assertEquals(recorded.startedAt, read.startedAt);
        assertEquals(190_000, read.durationMs);
        assertEquals("S+", read.rank);
        assertEquals(recorded.events.size(), read.events.size());
        assertEquals(RunEvent.Kind.BOSS_ENTER, read.events.stream().filter(e -> e.t == 169_000).findFirst().orElseThrow().kind);
        assertEquals("Berserk", read.teammate("Alpakaa").dungeonClass);
        // The best is the same object as its copy among the latest runs.
        assertSame(read, floor.best);
        assertEquals(List.of("F5"), RunStore.floors());
    }

    @Test
    void theBestStaysWhenItDropsOutOfTheLatest() {
        DungeonRun best = run("F5", 1_000_000L, 150);
        RunStore.add(best, 5);
        for (int i = 1; i <= 7; i++) {
            RunStore.Added added = RunStore.add(run("F5", 1_000_000L + i * 1_000L, 200 + i), 5);
            assertFalse(added.newBest());
            assertSame(best, added.previousBest());
        }
        RunStore.Floor floor = RunStore.floor("F5");
        assertEquals(5, floor.runs.size());
        // Newest first.
        assertEquals(1_007_000L, floor.runs.get(0).startedAt);
        assertFalse(floor.runs.contains(best));
        assertEquals(best.id, floor.best.id);

        reload();
        RunStore.Floor read = RunStore.floor("F5");
        assertEquals(5, read.runs.size());
        assertEquals(best.id, read.best.id);
        assertEquals(best.id, read.find(best.id).id);
    }

    @Test
    void runsStayNewestFirstWhateverOrderTheyComeIn() {
        RunStore.add(run("F5", 3_000L, 200), 20);
        RunStore.add(run("F5", 1_000L, 210), 20);
        RunStore.add(run("F5", 2_000L, 220), 20);
        assertEquals(List.of(3_000L, 2_000L, 1_000L), RunStore.floor("F5").runs.stream().map(r -> r.startedAt).toList());
        // An old run that does not make the cut is dropped at once, unless it is the best.
        for (int i = 0; i < 5; i++) RunStore.add(run("F6", 10_000L + i, 300), 5);
        RunStore.Added old = RunStore.add(run("F6", 5_000L, 400), 5);
        assertFalse(old.newBest());
        assertEquals(5, RunStore.floor("F6").runs.size());
        assertEquals(10_000L, RunStore.floor("F6").runs.get(4).startedAt);
    }

    @Test
    void theNumberKeptStaysWithinItsLimits() {
        for (int i = 0; i < 8; i++) RunStore.add(run("F3", 2_000_000L + i, 300 + i), 1);
        assertEquals(RunStore.MIN_KEEP, RunStore.floor("F3").runs.size());
    }

    @Test
    void aFasterRunTakesOver() {
        DungeonRun slow = run("F5", 1_000L, 317);
        DungeonRun fast = run("F5", 2_000L, 190);
        RunStore.add(slow, 20);
        RunStore.Added added = RunStore.add(fast, 20);
        assertTrue(added.newBest());
        assertSame(slow, added.previousBest());
        assertSame(fast, RunStore.floor("F5").best);
    }

    @Test
    void aRunJoinedLateOrNotFinishedNeverBecomesTheBest() {
        DungeonRun late = run("F5", 1_000L, 120);
        late.partial = true;
        DungeonRun failed = run("F5", 2_000L, -1);
        failed.completed = false;
        failed.durationMs = 90_000;
        assertFalse(RunStore.add(late, 20).newBest());
        assertFalse(RunStore.add(failed, 20).newBest());
        assertNull(RunStore.floor("F5").best);
        assertEquals(2, RunStore.floor("F5").runs.size());
    }

    @Test
    void deletingTheBestHandsItToTheNextFastest() {
        DungeonRun a = run("F5", 1_000L, 250);
        DungeonRun b = run("F5", 2_000L, 190);
        DungeonRun c = run("F5", 3_000L, 210);
        RunStore.add(a, 20);
        RunStore.add(b, 20);
        RunStore.add(c, 20);
        RunStore.delete("F5", b.id);
        RunStore.Floor floor = RunStore.floor("F5");
        assertEquals(2, floor.runs.size());
        assertSame(c, floor.best);

        reload();
        assertEquals(c.id, RunStore.floor("F5").best.id);
        RunStore.delete("F5", a.id);
        RunStore.delete("F5", c.id);
        assertNull(RunStore.floor("F5").best);
        assertTrue(RunStore.floors().isEmpty(), "a floor without runs is not listed");
    }

    @Test
    void floorsInTheirOrderAndTheLatestRun() {
        RunStore.add(run("M7", 5_000L, 400), 20);
        RunStore.add(run("F7", 4_000L, 380), 20);
        RunStore.add(run("E", 3_000L, 100), 20);
        RunStore.add(run("F3", 6_000L, 300), 20);
        reload();
        assertEquals(List.of("E", "F3", "F7", "M7"), RunStore.floors());
        assertEquals("F3", RunStore.latest().floor);
    }

    @Test
    void anUnreadableFileIsMovedAsideNotOverwritten() throws IOException {
        write("F7.json", "{\"version\":1,\"runs\":[{\"id\":");
        RunStore.Floor floor = RunStore.floor("F7");
        assertTrue(floor.runs.isEmpty());
        assertNull(floor.best);
        assertFalse(new File(dir, "F7.json").exists());
        File[] aside = dir.listFiles((d, name) -> name.startsWith("F7.json.corrupt-"));
        assertNotNull(aside);
        assertEquals(1, aside.length);
        assertEquals("{\"version\":1,\"runs\":[{\"id\":", Files.readString(aside[0].toPath()));
        // The next run starts a new file beside it.
        RunStore.add(run("F7", 7_000L, 380), 20);
        assertTrue(new File(dir, "F7.json").isFile());
    }

    @Test
    void anOldOrHandEditedFileIsRepaired() throws IOException {
        write("F5.json", """
                {"version":0,
                 "best":{"id":"slow","startedAt":1000,"officialSeconds":317,"durationMs":317000,"completed":true,"events":[]},
                 "runs":[
                   {"startedAt":1000,"id":"slow","officialSeconds":317,"durationMs":317000,"completed":true},
                   {"startedAt":2000,"officialSeconds":190,"completed":true,
                    "events":[{"t":190000,"kind":"END"},{"t":34000,"kind":"BLOOD_OPEN"},{"t":5000,"kind":"SOMETHING_NEW"},
                              {"t":-50,"kind":"START"},null],
                    "party":[{"name":"Alpakaa"},{"name":""},null]},
                   {"startedAt":0,"id":"broken","completed":true},
                   {"startedAt":1000,"id":"slow","officialSeconds":317,"completed":true},
                   null
                 ]}
                """);
        RunStore.Floor floor = RunStore.floor("F5");
        // The run without a start time, the duplicate and the null are gone; newest first.
        assertEquals(2, floor.runs.size());
        DungeonRun repaired = floor.runs.get(0);
        assertEquals(Long.toString(2000, 36), repaired.id);
        assertEquals("F5", repaired.floor);
        // Its length from its last event, its events in order, the unknown one left out.
        assertEquals(190_000, repaired.durationMs);
        assertEquals(List.of(RunEvent.Kind.START, RunEvent.Kind.BLOOD_OPEN, RunEvent.Kind.END),
                repaired.events.stream().map(e -> e.kind).toList());
        assertEquals(0, repaired.events.get(0).t);
        assertEquals(1, repaired.party.size());
        assertEquals("", repaired.party.get(0).dungeonClass);
        // The saved best was not the fastest any more.
        assertSame(repaired, floor.best);
    }

    @Test
    void aFloorNameThatIsNoFloorIsNeverAFile() {
        assertFalse(RunStore.validFloor("../alpaka"));
        assertFalse(RunStore.validFloor("F8"));
        assertFalse(RunStore.validFloor("f7"));
        assertTrue(RunStore.validFloor("M7"));
        assertTrue(RunStore.validFloor("E"));
        RunStore.Floor floor = RunStore.floor("../alpaka");
        assertTrue(floor.runs.isEmpty());
        DungeonRun stray = run("../alpaka", 1_000L, 100);
        RunStore.add(stray, 20);
        assertFalse(new File(dir.getParentFile(), "alpaka.json").exists());
        String[] files = dir.list();
        assertNotNull(files);
        assertEquals(0, files.length);
    }
}
