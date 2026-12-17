package net.alpaka.addons.features.dungeonrun;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AtomicJsonFile;
import net.fabricmc.loader.api.FabricLoader;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The recorded runs, one file per floor in {@code config/alpaka-dungeon-runs/} ({@code F7.json},
 * {@code M3.json}, ...): the latest runs, newest first, and the best run, which is kept even after
 * it has dropped out of the latest.
 *
 * Kept apart from the settings, like the waypoints: a reset of the settings must not take the
 * player's runs with it. A file that cannot be read is moved aside rather than overwritten, and
 * whatever a hand edit or an older version left out is repaired on loading.
 */
public final class RunStore {

    /** The file format; a newer file is still read, as far as its fields are known. */
    static final int VERSION = 1;
    /** Fewest and most runs kept per floor, whatever the setting says. */
    public static final int MIN_KEEP = 5;
    public static final int MAX_KEEP = 100;

    private static final Pattern FLOOR = Pattern.compile("^(?:E|[FM][1-7])$");
    /** The order floors are listed in. */
    private static final List<String> FLOOR_ORDER = List.of(
            "E", "F1", "F2", "F3", "F4", "F5", "F6", "F7", "M1", "M2", "M3", "M4", "M5", "M6", "M7");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    /** What a file holds. */
    private static final class Saved {
        int version = VERSION;
        String floor;
        DungeonRun best;
        List<DungeonRun> runs = new ArrayList<>();
    }

    /** One floor's runs: the latest, newest first, and the best, which may be older than all of them. */
    public static final class Floor {
        public final String floor;
        public DungeonRun best;
        public final List<DungeonRun> runs;

        Floor(String floor, DungeonRun best, List<DungeonRun> runs) {
            this.floor = floor;
            this.best = best;
            this.runs = runs;
        }

        /** The run with this id, the best one included, or null. */
        public DungeonRun find(String id) {
            if (id == null) return null;
            for (DungeonRun run : runs) if (id.equals(run.id)) return run;
            return best != null && id.equals(best.id) ? best : null;
        }

        /** Whether {@code run} is this floor's best run. */
        public boolean isBest(DungeonRun run) {
            return run != null && best != null && best.id != null && best.id.equals(run.id);
        }
    }

    /** What adding a run changed: the best run before it, and whether the new run took its place. */
    public record Added(DungeonRun previousBest, boolean newBest) {}

    private static File dir;
    private static final Map<String, Floor> CACHE = new HashMap<>();

    private RunStore() {}

    private static File dir() {
        if (dir == null) dir = FabricLoader.getInstance().getConfigDir().resolve("alpaka-dungeon-runs").toFile();
        return dir;
    }

    /** Keeps the runs in another folder; for the tests and the screenshot tour. */
    public static synchronized void useDirectory(File other) {
        dir = other;
        CACHE.clear();
    }

    /** Whether a floor name is one a file may have. */
    public static boolean validFloor(String floor) {
        return floor != null && FLOOR.matcher(floor).matches();
    }

    /** A floor's runs, read from its file the first time. */
    public static synchronized Floor floor(String floor) {
        Floor cached = CACHE.get(floor);
        if (cached != null) return cached;
        Floor loaded = validFloor(floor) ? load(floor) : new Floor(floor, null, new ArrayList<>());
        CACHE.put(floor, loaded);
        return loaded;
    }

    /** The floors that have runs, in the order E, F1 to F7, M1 to M7. Reads every floor's file once. */
    public static synchronized List<String> floors() {
        Set<String> candidates = new HashSet<>(CACHE.keySet());
        File[] files = dir().listFiles((d, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File file : files) candidates.add(file.getName().substring(0, file.getName().length() - ".json".length()));
        }
        List<String> result = new ArrayList<>();
        for (String floor : FLOOR_ORDER) {
            if (!candidates.contains(floor)) continue;
            Floor runs = floor(floor);
            if (!runs.runs.isEmpty() || runs.best != null) result.add(floor);
        }
        return result;
    }

    /** The newest run on any floor, or null. */
    public static synchronized DungeonRun latest() {
        DungeonRun latest = null;
        for (String floor : floors()) {
            Floor runs = floor(floor);
            if (!runs.runs.isEmpty() && (latest == null || runs.runs.get(0).startedAt > latest.startedAt)) latest = runs.runs.get(0);
        }
        return latest;
    }

    /** Saves a finished run, keeping the latest {@code keep} on its floor and the best. */
    public static synchronized Added add(DungeonRun run, int keep) {
        Floor floor = floor(run.floor);
        DungeonRun previousBest = floor.best;
        floor.runs.removeIf(other -> other.id != null && other.id.equals(run.id));
        // Newest first, wherever the run belongs; a run is normally the newest.
        int at = 0;
        while (at < floor.runs.size() && floor.runs.get(at).startedAt > run.startedAt) at++;
        floor.runs.add(at, run);
        int limit = Math.max(MIN_KEEP, Math.min(MAX_KEEP, keep));
        while (floor.runs.size() > limit) floor.runs.remove(floor.runs.size() - 1);
        boolean newBest = run.eligibleForBest() && run.fasterThan(previousBest);
        if (newBest) floor.best = run;
        save(floor);
        return new Added(previousBest, newBest);
    }

    /**
     * Removes a run. When it was the best, the fastest of the remaining latest runs takes its place;
     * an older best than those is gone with it.
     */
    public static synchronized void delete(String floorName, String id) {
        Floor floor = floor(floorName);
        floor.runs.removeIf(run -> id.equals(run.id));
        if (floor.best != null && id.equals(floor.best.id)) floor.best = RunSplits.best(floor.runs, null);
        save(floor);
    }

    private static Floor load(String floor) {
        File file = new File(dir(), floor + ".json");
        try {
            String json = AtomicJsonFile.read(file);
            if (json == null || json.isBlank()) return new Floor(floor, null, new ArrayList<>());
            Saved saved = GSON.fromJson(json, Saved.class);
            if (saved == null) return new Floor(floor, null, new ArrayList<>());
            return sanitize(floor, saved);
        } catch (Exception e) {
            File aside = AtomicJsonFile.quarantine(file);
            AlpakaAddons.LOGGER.warn("Could not read the dungeon runs of {}; the file was moved to {}", floor, aside, e);
            return new Floor(floor, null, new ArrayList<>());
        }
    }

    private static void save(Floor floor) {
        if (!validFloor(floor.floor)) return;
        Saved saved = new Saved();
        saved.floor = floor.floor;
        saved.best = floor.best;
        saved.runs = floor.runs;
        try {
            AtomicJsonFile.write(new File(dir(), floor.floor + ".json"), GSON.toJson(saved));
        } catch (Exception e) {
            AlpakaAddons.LOGGER.warn("Could not save the dungeon runs of {}", floor.floor, e);
        }
    }

    /** Repairs what Gson leaves null or a hand edit put out of order. */
    private static Floor sanitize(String floor, Saved saved) {
        List<DungeonRun> runs = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        if (saved.runs != null) {
            for (DungeonRun run : saved.runs) {
                DungeonRun clean = sanitize(floor, run);
                if (clean != null && ids.add(clean.id)) runs.add(clean);
            }
        }
        runs.sort(Comparator.comparingLong((DungeonRun run) -> run.startedAt).reversed());
        DungeonRun best = sanitize(floor, saved.best);
        if (best != null && !best.eligibleForBest()) best = null;
        // A best that is no longer the fastest (the file was edited) gives way.
        DungeonRun fastestKept = RunSplits.best(runs, null);
        if (fastestKept != null && fastestKept.fasterThan(best)) best = fastestKept;
        if (best != null) {
            // The best is one object with its copy among the latest runs, so a deletion finds both.
            for (DungeonRun run : runs) if (run.id.equals(best.id)) best = run;
        }
        return new Floor(floor, best, runs);
    }

    private static DungeonRun sanitize(String floor, DungeonRun run) {
        if (run == null) return null;
        run.floor = floor;
        if (run.startedAt <= 0) return null;
        if (run.id == null || run.id.isBlank()) run.id = Long.toString(run.startedAt, 36);
        List<RunEvent> events = new ArrayList<>();
        long latest = 0;
        if (run.events != null) {
            for (RunEvent event : run.events) {
                if (event == null || event.kind == null) continue;
                if (event.t < 0) event.t = 0;
                latest = Math.max(latest, event.t);
                events.add(event);
            }
        }
        if (run.durationMs <= 0) run.durationMs = latest;
        for (RunEvent event : events) if (event.t > run.durationMs) event.t = run.durationMs;
        events.sort(Comparator.comparingLong(event -> event.t));
        run.events = events;
        List<DungeonRun.Teammate> party = new ArrayList<>();
        if (run.party != null) {
            for (DungeonRun.Teammate teammate : run.party) {
                if (teammate == null || teammate.name == null || teammate.name.isBlank()) continue;
                if (teammate.dungeonClass == null) teammate.dungeonClass = "";
                party.add(teammate);
            }
        }
        run.party = party;
        if (run.officialSeconds < -1) run.officialSeconds = -1;
        if (run.score < -1) run.score = -1;
        return run;
    }
}
