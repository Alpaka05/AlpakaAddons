package net.alpaka.addons.features.dungeonrun;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

/**
 * Made-up runs for the screenshot tour, in a folder of their own so the player's real runs are never
 * touched: F7 runs with every kind of event, F5 runs for a second floor. Dev only.
 */
public final class RunSamples {

    private static final String SELF = "Alpakaa";
    private static final String[][] PARTY = {
            {SELF, "Mage"}, {"Grimbold", "Berserk"}, {"Sprocket_", "Archer"}, {"Tamsin42", "Healer"}, {"Orrin_Vale", "Tank"}};

    private RunSamples() {}

    /** Points the store at a new temporary folder and fills it. */
    public static void install() {
        try {
            RunStore.useDirectory(Files.createTempDirectory("alpaka-dungeon-runs").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        long now = System.currentTimeMillis();
        long day = 86_400_000L;

        // The best F7 run, two days old.
        DungeonRun best = run("F7", now - 2 * day - 3_600_000L, 342, 317, "S+");
        add(best, 31, "BLOOD_OPEN", null, null);
        add(best, 92, "WATCHER_DONE", null, null);
        add(best, 118, "BLOOD_CLEAR", null, null);
        add(best, 48, "PUZZLE_SOLVED", "Tamsin42", "Quiz");
        add(best, 61, "PUZZLE_SOLVED", null, "Ice Fill");
        add(best, 75, "PUZZLE_SOLVED", null, "Water Board");
        add(best, 101, "DEATH", "Sprocket_", "Killed by Withermancer");
        add(best, 109, "REVIVE", "Sprocket_", "Revived by Tamsin42");
        floorSeven(best, 131, 166, 214, 235, 256, 274, 293, 306);
        RunStore.add(finish(best), 20);

        DungeonRun failed = run("F7", now - 2 * day, -1, 164, "C");
        failed.completed = false;
        add(failed, 44, "BLOOD_OPEN", null, null);
        add(failed, 130, "WATCHER_DONE", null, null);
        add(failed, 170, "BLOOD_CLEAR", null, null);
        add(failed, 205, "BOSS_ENTER", null, null);
        add(failed, 230, "DEATH", SELF, "Killed by Maxor");
        add(failed, 236, "DEATH", "Tamsin42", "Killed by Maxor");
        add(failed, 241, "DEATH", "Grimbold", "Killed by Maxor");
        add(failed, 245, "DEATH", "Orrin_Vale", "Killed by Maxor");
        add(failed, 252, "DEATH", "Sprocket_", "Killed by Maxor");
        failed.durationMs = 252_000;
        RunStore.add(finish(failed), 20);

        DungeonRun yesterday = run("F7", now - day, 365, 305, "S+");
        add(yesterday, 33, "BLOOD_OPEN", null, null);
        add(yesterday, 97, "WATCHER_DONE", null, null);
        add(yesterday, 121, "BLOOD_CLEAR", null, null);
        add(yesterday, 55, "PUZZLE_SOLVED", "Tamsin42", "Quiz");
        floorSeven(yesterday, 137, 175, 226, 248, 268, 287, 309, 322);
        RunStore.add(finish(yesterday), 20);

        // The latest: slower than the best, with deaths, a failed puzzle and terminals.
        DungeonRun latest = run("F7", now - 2 * 3_600_000L, 380, 302, "S");
        add(latest, 36, "BLOOD_OPEN", null, null);
        add(latest, 101, "WATCHER_DONE", null, null);
        add(latest, 129, "BLOOD_CLEAR", null, null);
        add(latest, 22, "DEATH", SELF, "Killed by Skeletor");
        add(latest, 30, "REVIVE", SELF, "Revived by Orrin_Vale");
        add(latest, 52, "PUZZLE_SOLVED", "Tamsin42", "Quiz");
        add(latest, 70, "PUZZLE_FAILED", "Grimbold", "Higher Or Lower");
        add(latest, 88, "PUZZLE_SOLVED", null, "Creeper Beams");
        add(latest, 160, "DEATH", "Tamsin42", "Killed by Maxor");
        add(latest, 168, "REVIVE", "Tamsin42", "Revived by Alpakaa");
        add(latest, 221, "DEATH", "Grimbold", "Killed by Storm");
        add(latest, 232, "REVIVE", "Grimbold", "Revived by Tamsin42");
        add(latest, 355, "DEATH", "Sprocket_", "Fell to their death with help from Necron");
        floorSeven(latest, 146, 178, 238, 259, 282, 301, 322, 337);
        RunStore.add(finish(latest), 20);

        int[][] f5 = {{171, 312}, {204, 301}, {190, 302}};
        for (int i = 0; i < f5.length; i++) {
            DungeonRun run = run("F5", now - (3 + i) * day, f5[i][0], f5[i][1], "S+");
            add(run, 30 + i * 4, "BLOOD_OPEN", null, null);
            add(run, 100 + i * 9, "WATCHER_DONE", null, null);
            add(run, 140 + i * 10, "BLOOD_CLEAR", null, null);
            add(run, 149 + i * 12, "BOSS_ENTER", null, null);
            RunStore.add(finish(run), 20);
        }
    }

    /** A run that has just ended, slower than the best one: for the chat line at a run's end. */
    public static DungeonRun justEnded() {
        DungeonRun run = run("F7", System.currentTimeMillis() - 360_000L, 354, 309, "S+");
        add(run, 32, "BLOOD_OPEN", null, null);
        add(run, 95, "WATCHER_DONE", null, null);
        add(run, 120, "BLOOD_CLEAR", null, null);
        floorSeven(run, 133, 170, 220, 242, 262, 281, 300, 314);
        return finish(run);
    }

    private static DungeonRun run(String floor, long startedAt, int seconds, int score, String rank) {
        DungeonRun run = new DungeonRun();
        run.floor = floor;
        run.startedAt = startedAt;
        run.id = Long.toString(startedAt, 36);
        run.officialSeconds = seconds;
        run.durationMs = Math.max(0, seconds) * 1000L;
        run.score = score;
        run.rank = rank;
        run.completed = seconds > 0;
        for (String[] member : PARTY) run.party.add(new DungeonRun.Teammate(member[0], member[1], member[0].equals(SELF)));
        run.events.add(new RunEvent(0, RunEvent.Kind.START, null, null));
        return run;
    }

    private static void add(DungeonRun run, int second, String kind, String player, String detail) {
        run.events.add(new RunEvent(second * 1000L, RunEvent.Kind.valueOf(kind), player, detail));
    }

    /** The F7 boss: entry, the phases, the terminals of each section, and the core. */
    private static void floorSeven(DungeonRun run, int boss, int maxor, int storm, int s1, int s2, int s3, int core, int goldor) {
        add(run, boss, "BOSS_ENTER", null, null);
        add(run, maxor, "BOSS_PHASE", null, "Maxor Down");
        add(run, storm, "BOSS_PHASE", null, "Storm Down");
        int[] ends = {s1, s2, s3, core};
        int[] totals = {7, 8, 7, 7};
        int from = storm;
        for (int section = 0; section < 4; section++) {
            int total = totals[section];
            for (int n = 1; n <= total; n++) {
                String player = PARTY[(n + section) % PARTY.length][0];
                String what = n == total ? "Lever" : n == total - 1 ? "Device" : "Terminal";
                int at = from + (ends[section] - from) * n / (total + 1);
                add(run, at, "TERMINAL", player, what + " " + n + "/" + total);
            }
            if (section < 3) add(run, ends[section], "BOSS_PHASE", null, "Section " + (section + 1));
            from = ends[section];
        }
        add(run, core, "BOSS_PHASE", null, RunChat.TERMINALS_DONE);
        add(run, goldor, "BOSS_PHASE", null, "Goldor Down");
    }

    private static DungeonRun finish(DungeonRun run) {
        run.events.sort((a, b) -> Long.compare(a.t, b.t));
        run.events.add(new RunEvent(run.durationMs, RunEvent.Kind.END, null, null));
        return run;
    }
}
