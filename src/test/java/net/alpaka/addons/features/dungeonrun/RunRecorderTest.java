package net.alpaka.addons.features.dungeonrun;

import net.alpaka.addons.features.dungeonrun.RunRecorder.Member;
import net.alpaka.addons.features.dungeonrun.RunRecorder.PuzzleSeen;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Whole runs played through the recorder line by line, with the times from the maintainer's game
 * log: two F5 runs of 2026-11-24 (17:35 and 17:38) and an F3 run of 2026-11-01 (19:36). The log
 * has whole seconds, so the run's times come out to the second; Hypixel's "Defeated in" time agrees
 * with the countdown in every one of them. The other players' names are made up; the wording is the log's.
 */
class RunRecorderTest {

    private static long at(String date, String time) {
        return LocalDateTime.parse(date + "T" + time).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    private static long nov24(String time) {
        return at("2026-11-24", time);
    }

    private static long nov01(String time) {
        return at("2026-11-01", time);
    }

    /** Feeds "HH:mm:ss|line" pairs; returns the run the last one finished, or null. */
    private static DungeonRun play(RunRecorder recorder, String date, String... lines) {
        DungeonRun done = null;
        for (String entry : lines) {
            int bar = entry.indexOf('|');
            DungeonRun run = recorder.onChat(entry.substring(bar + 1), at(date, entry.substring(0, bar)));
            if (run != null) done = run;
        }
        return done;
    }

    private static List<RunEvent> events(DungeonRun run, RunEvent.Kind kind) {
        List<RunEvent> result = new ArrayList<>();
        for (RunEvent event : run.events) if (event.kind == kind) result.add(event);
        return result;
    }

    private static RunEvent only(DungeonRun run, RunEvent.Kind kind) {
        List<RunEvent> found = events(run, kind);
        assertEquals(1, found.size(), kind + " in " + found);
        return found.get(0);
    }

    /** The 3:10 F5 run (a new record then): 17:35:27 countdown, 17:38:38 end screen. */
    static DungeonRun fastF5() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        recorder.onParty(List.of(new Member("Alpakaa", "Berserk"), new Member("Orrin_Vale", "Mage"),
                new Member("Kestrel_7", "Archer"), new Member("Bramblewick", "Healer"), new Member("Quillon", "Tank")));
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:35:30"));
        DungeonRun none = play(recorder, "2026-11-24",
                "17:35:25|Starting in 3 seconds.",
                "17:35:26|Starting in 2 seconds.",
                "17:35:27|Starting in 1 second.",
                "17:35:35|Kestrel_7 opened a WITHER door!",
                "17:35:41| ☠ You were killed by Skeletor and became a ghost.",
                "17:35:41|Kestrel_7 opened a WITHER door! (x2)",
                "17:35:47| ❣ Alpakaa was revived by Orrin_Vale!",
                "17:36:02|The BLOOD DOOR has been opened!",
                "17:36:02|[BOSS] The Watcher: I'm starting to get tired of seeing you around here...",
                "17:36:04|[STATUE] Oruo the Omniscient: Quillon answered Question #1 correctly!",
                "17:36:20|§9Party §8> §b[MVP§a+§b] Orrin_Vale§f: Bat Killed!",
                "17:36:21|[BOSS] The Watcher: Go, fight! (x2)",
                "17:36:22|[STATUE] Oruo the Omniscient: Quillon answered the final question correctly!");
        assertNull(none);
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('S', null)), true, nov24("17:36:23"));
        return play(recorder, "2026-11-24",
                "17:37:28|[BOSS] The Watcher: That will be enough for now.",
                "17:37:58|§3Odin §8»§r §b301 §ascore reached in §602m 28s §8|| §eF5§8.",
                "17:38:12|[BOSS] The Watcher: You have proven yourself. You may pass.",
                "17:38:15|You hear the sound of something opening...",
                "17:38:17|[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.",
                "17:38:20|[BOSS] Livid: This Orb you see, is Thorn, or what is left of him.",
                "17:38:32|[BOSS] Doctor Enderman: Wrong one!",
                "17:38:33|[BOSS] Purple Livid: You look like a real fool right now.",
                "17:38:34| ☠ Kestrel_7 was killed by Livid and became a ghost.",
                "17:38:38|[BOSS] Smile Livid: Impossible! How did you figure out which one I was?!",
                "17:38:38|▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬▬",
                "17:38:38|                         The Catacombs - Floor V",
                "17:38:38|                Team Score: 302 (S+) (NEW RECORD!)",
                "17:38:38|            ☠ Defeated Livid in 03m 10s (NEW RECORD!)",
                "17:38:38|§f                             §6> §e§lEXTRA STATS §6<");
    }

    /** The 5:17 F5 run right after it: 17:38:49 countdown, 17:44:07 end screen. */
    static DungeonRun slowF5() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:38:45"), -1);
        recorder.onParty(List.of(new Member("Alpakaa", "Berserk"), new Member("Orrin_Vale", "Mage"),
                new Member("Kestrel_7", "Archer"), new Member("Bramblewick", "Healer"), new Member("Quillon", "Tank")));
        return play(recorder, "2026-11-24",
                "17:38:49|Starting in 1 second.",
                "17:39:26| ☠ You were killed by Skeletor and became a ghost.",
                "17:39:29| ☠ Kestrel_7 was killed by Crypt Dreadlord and became a ghost.",
                "17:39:32| ❣ Alpakaa was revived by Orrin_Vale!",
                "17:39:36| ❣ Kestrel_7 was revived by Kestrel_7!",
                "17:39:42| ☠ Kestrel_7 was killed by Crypt Dreadlord and became a ghost. (x2)",
                "17:39:43|The BLOOD DOOR has been opened!",
                "17:40:07| ☠ You were killed by Skeleton Master and became a ghost.",
                "17:40:53| ❣ Alpakaa was revived by Lelani the Fairy!",
                "17:41:13|[BOSS] The Watcher: That will be enough for now.",
                "17:42:23|[BOSS] The Watcher: You have proven yourself. You may pass.",
                "17:42:24| ❣ Kestrel_7 was revived by The Watcher!",
                "17:43:45|[BOSS] Livid: Welcome, you've arrived right on time. I am Livid, the Master of Shadows.",
                "17:43:48|[BOSS] Livid: This Orb you see, is Thorn, or what is left of him.",
                "17:44:01| ☠ Kestrel_7 was killed by Livid and became a ghost.",
                "17:44:07|                         The Catacombs - Floor V",
                "17:44:07|                            Team Score: 296 (S)",
                "17:44:07|                       ☠ Defeated Livid in 05m 17s",
                "17:44:07|§f                             §6> §e§lEXTRA STATS §6<");
    }

    /** The 6:03 F3 run: 19:36:38 countdown, 19:42:42 end screen, with The Professor's two phases. */
    static DungeonRun f3() {
        RunRecorder recorder = new RunRecorder("F3", "Alpakaa", nov01("19:36:30"), -1);
        recorder.onParty(List.of(new Member("Alpakaa", "Mage"), new Member("Thistle42", "Berserk"), new Member("Marrow_Fen", "Healer")));
        return play(recorder, "2026-11-01",
                "19:36:28|-----------------------------\n[MVP+] Thistle42 entered The Catacombs, Floor III!\n-----------------------------",
                "19:36:38|Starting in 1 second.",
                "19:37:05| ☠ Thistle42 was killed by Skeletor and became a ghost.",
                "19:37:05| ❣ You are reviving Thistle42!",
                "19:37:11| ❣ Thistle42 was revived by Alpakaa!",
                "19:37:25| ☠ Thistle42 was killed by Skeletor and became a ghost. (x2)",
                "19:37:50| ☠ Marrow_Fen was killed by Skeletor and became a ghost.",
                "19:38:14| ❣ Thistle42 was revived by Ussaea the Fairy!",
                "19:38:14|The BLOOD DOOR has been opened!",
                "19:39:24|[BOSS] The Watcher: That will be enough for now.",
                "19:40:07| ❣ Marrow_Fen was revived by The Watcher!",
                "19:40:08|[BOSS] The Watcher: You have proven yourself. You may pass.",
                "19:41:26| ☠ Marrow_Fen was killed by Crypt Dreadlord and became a ghost.",
                "19:41:43| ☠ Thistle42 was killed by Skeletor and became a ghost.",
                "19:42:02|[BOSS] The Professor: I was burdened with terrible news recently...",
                "19:42:06|[BOSS] The Professor: My most talented student...",
                "19:42:14|[BOSS] The Professor: Oh? You found my Guardians' one weakness?",
                "19:42:17|[BOSS] The Professor: Even if you took my barrier down, I can still fight.",
                "19:42:23|[BOSS] The Professor: I see. You have forced me to use my ultimate technique.",
                "19:42:27|[BOSS] The Professor: These Guardians aren't just for show I'm afraid!",
                "19:42:40|[BOSS] The Professor: I can't let my Master hear about this.. he'll kill m-",
                "19:42:42|[BOSS] Necron: That is enough, fool!",
                "19:42:42|                        The Catacombs - Floor III",
                "19:42:42|                            Team Score: 295 (S)",
                "19:42:42|                ☠ Defeated The Professor in 06m 03s",
                "19:42:42|§f                             §6> §e§lEXTRA STATS §6<",
                "19:42:45|[BOSS] Necron: Adventurers! Be careful of who you are messing with..");
    }

    @Test
    void fastF5RunFromTheLog() {
        DungeonRun run = fastF5();
        assertNotNull(run);
        assertEquals("F5", run.floor);
        assertEquals(nov24("17:35:28"), run.startedAt);
        assertEquals(Long.toString(run.startedAt, 36), run.id);
        // The countdown and Hypixel's time agree to the second.
        assertEquals(190_000, run.durationMs);
        assertEquals(190, run.officialSeconds);
        assertEquals(190_000, run.timeMs());
        assertEquals(302, run.score);
        assertEquals("S+", run.rank);
        assertTrue(run.completed);
        assertFalse(run.partial);
        assertTrue(run.eligibleForBest());

        assertEquals(0, only(run, RunEvent.Kind.START).t);
        assertEquals(34_000, only(run, RunEvent.Kind.BLOOD_OPEN).t);
        assertEquals(120_000, only(run, RunEvent.Kind.WATCHER_DONE).t);
        assertEquals(164_000, only(run, RunEvent.Kind.BLOOD_CLEAR).t);
        // Livid's first line; her copies' and the Endermen's lines later change nothing.
        assertEquals(169_000, only(run, RunEvent.Kind.BOSS_ENTER).t);
        assertEquals(190_000, only(run, RunEvent.Kind.END).t);
        assertTrue(events(run, RunEvent.Kind.BOSS_PHASE).isEmpty(), "F5 has no phases");

        List<RunEvent> deaths = events(run, RunEvent.Kind.DEATH);
        assertEquals(2, deaths.size());
        assertEquals("Alpakaa", deaths.get(0).player);
        assertEquals("Killed by Skeletor", deaths.get(0).detail);
        assertEquals(13_000, deaths.get(0).t);
        assertEquals("Kestrel_7", deaths.get(1).player);
        assertEquals("Killed by Livid", deaths.get(1).detail);
        RunEvent revive = only(run, RunEvent.Kind.REVIVE);
        assertEquals("Alpakaa", revive.player);
        assertEquals("Revived by Orrin_Vale", revive.detail);
        assertEquals(19_000, revive.t);

        // The tab list saw the Quiz solved a second after Oruo's line; the line is the moment, and names the solver.
        RunEvent quiz = only(run, RunEvent.Kind.PUZZLE_SOLVED);
        assertEquals("Quiz", quiz.detail);
        assertEquals("Quillon", quiz.player);
        assertEquals(54_000, quiz.t);

        assertEquals(5, run.party.size());
        assertTrue(run.teammate("Alpakaa").self);
        assertEquals("Berserk", run.teammate("alpakaa").dungeonClass);
        assertFalse(run.teammate("Kestrel_7").self);

        for (int i = 1; i < run.events.size(); i++) {
            assertTrue(run.events.get(i - 1).t <= run.events.get(i).t, "events in order");
        }
    }

    @Test
    void slowF5RunFromTheLog() {
        DungeonRun run = slowF5();
        assertEquals(nov24("17:38:50"), run.startedAt);
        assertEquals(317_000, run.durationMs);
        assertEquals(317, run.officialSeconds);
        assertEquals(296, run.score);
        assertEquals("S", run.rank);
        assertEquals(53_000, only(run, RunEvent.Kind.BLOOD_OPEN).t);
        assertEquals(143_000, only(run, RunEvent.Kind.WATCHER_DONE).t);
        assertEquals(213_000, only(run, RunEvent.Kind.BLOOD_CLEAR).t);
        assertEquals(295_000, only(run, RunEvent.Kind.BOSS_ENTER).t);

        List<RunEvent> deaths = events(run, RunEvent.Kind.DEATH);
        assertEquals(5, deaths.size());
        // The chat mod's "(x2)" line is Kestrel_7's second death, not a repeat to drop.
        assertEquals(2, deaths.stream().filter(e -> e.player.equals("Kestrel_7") && e.detail.equals("Killed by Crypt Dreadlord")).count());
        assertEquals("Killed by Skeleton Master", deaths.get(3).detail);
        List<RunEvent> revives = events(run, RunEvent.Kind.REVIVE);
        assertEquals(List.of("Revived by Orrin_Vale", "Revived by Kestrel_7", "Revived by Lelani the Fairy", "Revived by The Watcher"),
                revives.stream().map(e -> e.detail).toList());
    }

    @Test
    void f3RunWithTheProfessorsPhases() {
        DungeonRun run = f3();
        assertNotNull(run);
        assertEquals(nov01("19:36:39"), run.startedAt);
        assertEquals(363_000, run.durationMs);
        assertEquals(363, run.officialSeconds);
        assertEquals(95_000, only(run, RunEvent.Kind.BLOOD_OPEN).t);
        assertEquals(165_000, only(run, RunEvent.Kind.WATCHER_DONE).t);
        assertEquals(209_000, only(run, RunEvent.Kind.BLOOD_CLEAR).t);
        assertEquals(323_000, only(run, RunEvent.Kind.BOSS_ENTER).t);
        List<RunEvent> phases = events(run, RunEvent.Kind.BOSS_PHASE);
        assertEquals(List.of("Guardians Down", "Professor Down"), phases.stream().map(e -> e.detail).toList());
        assertEquals(335_000, phases.get(0).t);
        assertEquals(344_000, phases.get(1).t);
        // "You are reviving" is no revive; three real ones remain.
        assertEquals(3, events(run, RunEvent.Kind.REVIVE).size());
        assertEquals(5, events(run, RunEvent.Kind.DEATH).size());
    }

    @Test
    void theCountdownMayComeBeforeTheRecorder() {
        // The floor is read off the sidebar a moment after the countdown ended.
        long countdownEnd = nov24("17:35:28");
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:30"), countdownEnd);
        assertTrue(recorder.anchored());
        DungeonRun run = play(recorder, "2026-11-24",
                "17:36:02|The BLOOD DOOR has been opened!",
                "17:38:38|                         The Catacombs - Floor V",
                "17:38:38|            ☠ Defeated Livid in 03m 10s (NEW RECORD!)",
                "17:38:38|§f                             §6> §e§lEXTRA STATS §6<");
        assertEquals(nov24("17:35:28"), run.startedAt);
        assertFalse(run.partial);
        assertEquals(34_000, only(run, RunEvent.Kind.BLOOD_OPEN).t);
    }

    @Test
    void anOldCountdownIsNotThisRunsStart() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:40:00"), nov24("17:35:28"));
        assertFalse(recorder.anchored());
    }

    @Test
    void mortStartsTheRunWhenTheCountdownWasMissed() {
        RunRecorder recorder = new RunRecorder("F7", "Alpakaa", nov24("20:00:00"), -1);
        play(recorder, "2026-11-24", "20:00:05|[NPC] Mort: Here, I found this map when I first entered the dungeon.");
        assertEquals(nov24("20:00:05"), recorder.anchor());
    }

    @Test
    void aRunJoinedLateIsPlacedByHypixelsTime() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:37:00"), -1);
        // The sidebar's "Time Elapsed: 01m 32s" gives a first guess.
        recorder.onElapsed(92, nov24("17:37:00"));
        assertTrue(recorder.anchored());
        DungeonRun run = play(recorder, "2026-11-24",
                "17:37:28|[BOSS] The Watcher: That will be enough for now.",
                "17:38:38|                         The Catacombs - Floor V",
                "17:38:38|            ☠ Defeated Livid in 03m 10s (NEW RECORD!)",
                "17:38:38|§f                             §6> §e§lEXTRA STATS §6<");
        // The end screen's time is exact, the sidebar's only to the second.
        assertEquals(nov24("17:35:28"), run.startedAt);
        assertEquals(120_000, only(run, RunEvent.Kind.WATCHER_DONE).t);
        assertTrue(run.partial);
        assertTrue(run.completed);
        assertFalse(run.eligibleForBest(), "a run with its start missing is never the best");
    }

    @Test
    void anEndScreenWithoutItsLastHeaderClosesAfterAMoment() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        play(recorder, "2026-11-24",
                "17:35:27|Starting in 1 second.",
                "17:38:38|                         The Catacombs - Floor V",
                "17:38:38|                Team Score: 302 (S+) (NEW RECORD!)",
                "17:38:38|            ☠ Defeated Livid in 03m 10s (NEW RECORD!)");
        assertTrue(recorder.ending());
        assertNull(recorder.tick(nov24("17:38:40")));
        DungeonRun run = recorder.tick(nov24("17:38:41"));
        assertNotNull(run);
        assertEquals(190_000, run.durationMs);
        assertTrue(run.completed);
        assertNull(recorder.tick(nov24("17:38:45")), "closed once");
        assertNull(recorder.onChat("§f                             §6> §e§lEXTRA STATS §6<", nov24("17:38:46")));
    }

    @Test
    void aRunWithoutADefeatedLineIsNotCompleted() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        DungeonRun run = play(recorder, "2026-11-24",
                "17:35:27|Starting in 1 second.",
                "17:36:02|The BLOOD DOOR has been opened!",
                "17:45:00|                         The Catacombs - Floor V",
                "17:45:00|                            Team Score: 140 (C)",
                "17:45:00|§f                             §6> §e§lEXTRA STATS §6<");
        assertFalse(run.completed);
        assertFalse(run.eligibleForBest());
        assertEquals(-1, run.officialSeconds);
        assertEquals(nov24("17:45:00") - nov24("17:35:28"), run.durationMs);
    }

    @Test
    void closingARunHalfwayKeepsWhatWasSeen() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        play(recorder, "2026-11-24",
                "17:35:27|Starting in 1 second.",
                "17:36:02|The BLOOD DOOR has been opened!");
        DungeonRun run = recorder.close();
        assertEquals(34_000, run.durationMs);
        assertFalse(run.completed);
        assertTrue(recorder.finished());
        assertNull(recorder.close());
    }

    @Test
    void floorSevenSectionsAndTheCore() {
        RunRecorder recorder = new RunRecorder("F7", "Alpakaa", nov24("20:00:00"), -1);
        DungeonRun run = play(recorder, "2026-11-24",
                "20:00:00|Starting in 1 second.",
                "20:03:00|[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!",
                "20:03:40|§4[BOSS] Storm§r§c: §r§cPathetic Maxor, just like expected.",
                "20:04:30|§4[BOSS] Goldor§r§c: §r§cWho dares trespass into my domain?",
                "20:04:40|§bSprocket_§r§a activated a terminal! (§r§c1§r§a/7)",
                "20:04:50|§bAlpakaa§r§a activated a lever! (§r§c7§r§a/7)",
                "20:05:10|§bSprocket_§r§a completed a device! (§r§c8§r§a/8)",
                "20:05:30|§bSprocket_§r§a activated a terminal! (§r§c7§r§a/7)",
                "20:05:50|§bSprocket_§r§a activated a terminal! (§r§c7§r§a/7)",
                "20:05:51|§aThe Core entrance is opening!",
                "20:06:20|§4[BOSS] Necron§r§c: §r§cYou went further than any human before, congratulations.",
                "20:07:30|§4[BOSS] Necron§r§c: §r§cAll this, for nothing...");
        assertNull(run);
        run = recorder.close();
        assertEquals(179_000, only(run, RunEvent.Kind.BOSS_ENTER).t);
        assertEquals(List.of("Maxor Down", "Storm Down", "Section 1", "Section 2", "Section 3", RunChat.TERMINALS_DONE, "Goldor Down"),
                events(run, RunEvent.Kind.BOSS_PHASE).stream().map(e -> e.detail).toList());
        List<RunEvent> terminals = events(run, RunEvent.Kind.TERMINAL);
        assertEquals(5, terminals.size());
        assertEquals("Lever 7/7", terminals.get(1).detail);
        // "Alpakaa" is the player themselves: their own row.
        assertEquals("Alpakaa", terminals.get(1).player);
    }

    @Test
    void puzzlesFromTheTabAlone() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        play(recorder, "2026-11-24", "17:35:27|Starting in 1 second.");
        // Ice Fill was already done when the recording began: not an event of this run.
        recorder.onPuzzles(Map.of("Ice Fill", new PuzzleSeen('S', null), "Water Board", new PuzzleSeen('O', null),
                "Creeper Beams", new PuzzleSeen('O', null)), true, nov24("17:35:30"));
        recorder.onPuzzles(Map.of("Ice Fill", new PuzzleSeen('S', null), "Water Board", new PuzzleSeen('S', null),
                "Creeper Beams", new PuzzleSeen('F', "Kestrel_7")), true, nov24("17:36:30"));
        recorder.onPuzzles(Map.of("Ice Fill", new PuzzleSeen('S', null), "Water Board", new PuzzleSeen('S', null),
                "Creeper Beams", new PuzzleSeen('F', "Kestrel_7")), true, nov24("17:36:40"));
        DungeonRun run = recorder.close();
        RunEvent solved = only(run, RunEvent.Kind.PUZZLE_SOLVED);
        assertEquals("Water Board", solved.detail);
        assertNull(solved.player);
        assertEquals(62_000, solved.t);
        RunEvent failed = only(run, RunEvent.Kind.PUZZLE_FAILED);
        assertEquals("Creeper Beams", failed.detail);
        assertEquals("Kestrel_7", failed.player);
    }

    @Test
    void puzzleLinesStandAloneWhenTheTabShowsNoPuzzles() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        play(recorder, "2026-11-24",
                "17:35:27|Starting in 1 second.",
                "17:36:22|[STATUE] Oruo the Omniscient: Quillon answered the final question correctly!");
        recorder.onPuzzles(Map.of(), false, nov24("17:36:24"));
        recorder.tick(nov24("17:36:27"));
        play(recorder, "2026-11-24", "17:37:00|PUZZLE FAIL! Orrin_Vale killed a Blaze in the wrong order! Yikes!");
        recorder.tick(nov24("17:37:05"));
        DungeonRun run = recorder.close();
        RunEvent quiz = only(run, RunEvent.Kind.PUZZLE_SOLVED);
        assertEquals("Quiz", quiz.detail);
        assertEquals("Quillon", quiz.player);
        assertEquals(54_000, quiz.t);
        RunEvent blaze = only(run, RunEvent.Kind.PUZZLE_FAILED);
        assertEquals("Higher Or Lower", blaze.detail);
        assertEquals("Orrin_Vale", blaze.player);
    }

    @Test
    void aPuzzleLineTheTabNeverConfirmsIsDropped() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:35:25"));
        play(recorder, "2026-11-24", "17:36:22|[STATUE] Oruo the Omniscient: Quillon answered the final question correctly!");
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:36:30"));
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:36:40"));
        DungeonRun run = recorder.close();
        assertTrue(events(run, RunEvent.Kind.PUZZLE_SOLVED).isEmpty());
    }

    @Test
    void aTabListLaggingBehindTheChatStillGetsTheLinesMomentAndSolver() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        play(recorder, "2026-11-24", "17:35:27|Starting in 1 second.");
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:35:30"));
        play(recorder, "2026-11-24", "17:36:22|[STATUE] Oruo the Omniscient: Quillon answered the final question correctly!");
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('O', null)), true, nov24("17:36:26"));
        recorder.tick(nov24("17:36:28"));
        recorder.onPuzzles(Map.of("Quiz", new PuzzleSeen('S', null)), true, nov24("17:36:29"));
        RunEvent quiz = only(recorder.close(), RunEvent.Kind.PUZZLE_SOLVED);
        assertEquals(54_000, quiz.t);
        assertEquals("Quillon", quiz.player);
    }

    @Test
    void theTabsClassReplacesDeadButNeverTheOtherWayRound() {
        RunRecorder recorder = new RunRecorder("F5", "Alpakaa", nov24("17:35:20"), -1);
        recorder.onParty(List.of(new Member("Kestrel_7", "DEAD"), new Member("Alpakaa", "Berserk")));
        recorder.onParty(List.of(new Member("Kestrel_7", "Archer"), new Member("Alpakaa", "DEAD")));
        play(recorder, "2026-11-24", "17:35:41| ☠ Thistle42 was killed by Skeletor and became a ghost.");
        DungeonRun run = recorder.close();
        assertEquals("Archer", run.teammate("Kestrel_7").dungeonClass);
        assertEquals("Berserk", run.teammate("Alpakaa").dungeonClass);
        // Someone who died without ever showing in the tab list still gets a row.
        assertNotNull(run.teammate("Thistle42"));
        assertEquals("", run.teammate("Thistle42").dungeonClass);
    }
}
