package net.alpaka.addons.features.dungeonrun;

import java.util.ArrayList;
import java.util.List;

/**
 * A finished dungeon run as it is saved: the floor, when it started, how it ended, the party and
 * every event, its times counted from the run's start.
 *
 * Plain fields for Gson; a file written by hand or by an older version may leave any of them out,
 * which {@link RunStore} repairs on loading.
 */
public final class DungeonRun {

    /** One player of the party, with the class the tab list showed for them during the run. */
    public static final class Teammate {
        public String name;
        /** "Mage", "Archer", ...; empty when the tab list never showed one. */
        public String dungeonClass;
        /** The player whose game recorded the run. */
        public boolean self;

        public Teammate() {}

        public Teammate(String name, String dungeonClass, boolean self) {
            this.name = name;
            this.dungeonClass = dungeonClass;
            this.self = self;
        }
    }

    /** Unique among the runs of a floor: the start time in base 36. */
    public String id;
    /** "F7", "M3" or "E". */
    public String floor;
    /** When the run started, in wall-clock milliseconds. */
    public long startedAt;
    /** From the start to the end screen, as measured here. */
    public long durationMs;
    /** The time Hypixel printed on the end screen ("Defeated Livid in 03m 10s"), or -1. */
    public int officialSeconds = -1;
    /** The team score from the end screen, or -1. */
    public int score = -1;
    /** The score's letter ("S+"), or null. */
    public String rank;
    /** The boss was defeated: the end screen had a "Defeated" line. */
    public boolean completed;
    /**
     * The start was not seen, because the player joined or came back to the run late: events before
     * that are missing. Such a run is shown but never becomes the best run.
     */
    public boolean partial;
    public List<Teammate> party = new ArrayList<>();
    public List<RunEvent> events = new ArrayList<>();

    /**
     * The run's time for comparing runs: Hypixel's own when the end screen gave it, which is what
     * players compare, else the measured one.
     */
    public long timeMs() {
        return officialSeconds >= 0 ? officialSeconds * 1000L : durationMs;
    }

    /** Whether this run may count as a best run at all. */
    public boolean eligibleForBest() {
        return completed && !partial;
    }

    /** Whether this run beats {@code other}; the measured time breaks a tie of whole seconds. */
    public boolean fasterThan(DungeonRun other) {
        if (other == null) return true;
        if (timeMs() != other.timeMs()) return timeMs() < other.timeMs();
        return durationMs < other.durationMs;
    }

    /** The teammate called {@code name}, any case, or null. */
    public Teammate teammate(String name) {
        if (name == null) return null;
        for (Teammate teammate : party) {
            if (teammate.name != null && teammate.name.equalsIgnoreCase(name)) return teammate;
        }
        return null;
    }

    /** The floor as Hypixel names it: "Floor VII", "Master Mode Floor VII", "Entrance". */
    public static String floorName(String floor) {
        if (floor == null || floor.isEmpty()) return "Dungeon";
        if (floor.equals("E")) return "Entrance";
        String number = roman(floor.substring(1));
        return floor.charAt(0) == 'M' ? "Master Mode Floor " + number : "Floor " + number;
    }

    /** The floor in its short form for tight places: "F7", "M7", "E". */
    public static String floorShort(String floor) {
        return floor == null ? "?" : floor;
    }

    private static String roman(String digits) {
        return switch (digits) {
            case "1" -> "I";
            case "2" -> "II";
            case "3" -> "III";
            case "4" -> "IV";
            case "5" -> "V";
            case "6" -> "VI";
            case "7" -> "VII";
            default -> digits;
        };
    }
}
