package net.alpaka.addons.features.dungeonrun;

import net.alpaka.addons.features.dungeon.room.PuzzleChat;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the chat lines of a Catacombs run that the timeline is made of.
 *
 * Every line here is one Hypixel sends today, checked against the maintainer's game logs (runs on
 * F3, F5 and F7 from October to November 2026); the boss phase lines that did not come up in those
 * runs are the ones SkyHanni's boss phase tracking and Skyblocker's splits match. Lines are compared
 * without formatting, trimmed and anchored at their start, so a party member quoting one in chat
 * ("Party > x: The BLOOD DOOR has been opened!") never counts.
 *
 * Pure: no game state, so the tests feed it real lines.
 */
public final class RunChat {

    public enum Type {
        /** "Starting in 1 second." - the run starts one second later. */
        COUNTDOWN_END,
        /** Mort's first line, which comes the moment the run starts (when another mod has not hidden it). */
        MORT_START,
        BLOOD_OPEN,
        WATCHER_DONE,
        BLOOD_CLEAR,
        /** A line of the floor's own boss. */
        BOSS_LINE,
        /** A line that ends a phase of the boss fight; the detail names the phase. */
        BOSS_PHASE,
        DEATH,
        REVIVE,
        PUZZLE_SOLVED,
        PUZZLE_FAILED,
        /** An F7/M7 terminal, device or lever: player, detail "Terminal", number and total. */
        TERMINAL,
        /** The end screen's title, "The Catacombs - Floor V". */
        END_HEADER,
        /** "Team Score: 302 (S+)": number is the score, detail the rank. */
        SCORE,
        /** "☠ Defeated Livid in 03m 10s": number is the seconds, detail the boss. */
        DEFEATED,
        /** "> EXTRA STATS <", the end screen's last header. */
        EXTRA_STATS
    }

    /**
     * What a line says. {@code player} is "You" as Hypixel writes it for the player themselves;
     * {@code bossLine} is whether the floor's own boss is speaking, which marks the boss room.
     */
    public record Hit(Type type, String player, String detail, int number, int total, boolean bossLine) {
        static Hit of(Type type) {
            return new Hit(type, null, null, 0, 0, false);
        }
    }

    public static final String COUNTDOWN_LINE = "Starting in 1 second.";
    static final String MORT_LINE = "[NPC] Mort: Here, I found this map when I first entered the dungeon.";
    static final String BLOOD_OPEN_LINE = "The BLOOD DOOR has been opened!";
    static final String WATCHER_DONE_LINE = "[BOSS] The Watcher: That will be enough for now.";
    static final String BLOOD_CLEAR_LINE = "[BOSS] The Watcher: You have proven yourself. You may pass.";
    static final String CORE_LINE = "The Core entrance is opening!";
    static final String EXTRA_STATS_LINE = "> EXTRA STATS <";

    /** " ☠ Thistle42 was killed by Skeletor and became a ghost." Outside a run no ghost is mentioned. */
    private static final Pattern DEATH = Pattern.compile("^☠ (?<who>You|\\w{1,16}) (?<what>.+) and became a ghost\\.$");
    /** " ❣ Thistle42 was revived by Alpakaa!", "... by The Watcher!", "... by Ussaea the Fairy!" */
    private static final Pattern REVIVE = Pattern.compile("^❣ (?<who>You|\\w{1,16}) (?:was|were) revived by (?<by>.+?)!$");
    private static final Pattern QUIZ_SOLVED = Pattern.compile(
            "^\\[STATUE] Oruo the Omniscient: (?<player>\\w{1,16}) answered the final question correctly!$");
    /** "Sprocket_ activated a terminal! (4/7)", "... completed a device! (3/8)", "... activated a lever! (7/7)" */
    private static final Pattern TERMINAL = Pattern.compile(
            "^(?<player>\\w{1,16}) (?:activated|completed) a (?<what>terminal|device|lever)! \\((?<n>\\d{1,2})/(?<total>\\d{1,2})\\)$");
    private static final Pattern BOSS = Pattern.compile("^\\[BOSS] (?<name>[^:]+): (?<text>.*)$");
    private static final Pattern END_HEADER = Pattern.compile("^(?:Master Mode )?The Catacombs - (?:Floor [IVX]+|Entrance)$");
    private static final Pattern SCORE = Pattern.compile("^Team Score: (?<score>\\d{1,3}) \\((?<rank>[SABCD]\\+?)\\)(?: \\(NEW RECORD!\\))?$");
    private static final Pattern DEFEATED = Pattern.compile(
            "^☠ Defeated (?<boss>.+?) in (?:(?<h>\\d{1,2})h )?(?:(?<m>\\d{1,2})m )?(?<s>\\d{1,2})s(?: \\(NEW RECORD!\\))?$");
    /** A chat mod's "(x2)" behind a repeated line; Hypixel never ends a line this way. */
    private static final Pattern STACK_COUNT = Pattern.compile(" \\(x\\d{1,4}\\)$");
    private static final Pattern FORMATTING = Pattern.compile("§.");

    /** A line of a boss that ends a phase, and the name of the phase that ended. */
    private record Phase(String speaker, String text, String label) {}

    /**
     * The phase lines per floor number. F4 and F5 have one phase only. The Master Mode Wither King
     * is in {@link #M7_PHASE}.
     */
    private static final Map<Character, List<Phase>> PHASES = Map.of(
            '1', List.of(new Phase("Bonzo", "Oh I'm dead!", "First Life Down")),
            '2', List.of(new Phase("Scarf", "Did you forget? I was taught by the best! Let's dance.", "Minions Down")),
            '3', List.of(
                    new Phase("The Professor", "Oh? You found my Guardians' one weakness?", "Guardians Down"),
                    new Phase("The Professor", "I see. You have forced me to use my ultimate technique.", "Professor Down")),
            '6', List.of(
                    new Phase("Sadan", "ENOUGH!", "Terracottas Down"),
                    new Phase("Sadan", "You did it. I understand now, you have earned my respect.", "Giants Down")),
            '7', List.of(
                    new Phase("Storm", "Pathetic Maxor, just like expected.", "Maxor Down"),
                    new Phase("Goldor", "Who dares trespass into my domain?", "Storm Down"),
                    new Phase("Necron", "You went further than any human before, congratulations.", "Goldor Down")));
    private static final Phase M7_PHASE = new Phase("Necron", "All this, for nothing...", "Necron Down");

    /** The label of the split the core opening makes on F7/M7. */
    public static final String TERMINALS_DONE = "Terminals Done";

    private RunChat() {}

    /** The line without formatting, a chat mod's repeat count and surrounding spaces. */
    public static String clean(String line) {
        if (line == null) return "";
        String plain = line.indexOf('§') >= 0 ? FORMATTING.matcher(line).replaceAll("") : line;
        plain = plain.trim();
        if (plain.endsWith(")") && plain.contains(" (x")) plain = STACK_COUNT.matcher(plain).replaceFirst("");
        return plain;
    }

    /** What {@code line} means during a run on {@code floor} ("F7", "M3", "E"), or null. */
    public static Hit parse(String line, String floor) {
        String plain = clean(line);
        if (plain.isEmpty()) return null;
        char first = plain.charAt(0);

        switch (plain) {
            case COUNTDOWN_LINE -> { return Hit.of(Type.COUNTDOWN_END); }
            case MORT_LINE -> { return Hit.of(Type.MORT_START); }
            case BLOOD_OPEN_LINE -> { return Hit.of(Type.BLOOD_OPEN); }
            case WATCHER_DONE_LINE -> { return Hit.of(Type.WATCHER_DONE); }
            case BLOOD_CLEAR_LINE -> { return Hit.of(Type.BLOOD_CLEAR); }
            case EXTRA_STATS_LINE -> { return Hit.of(Type.EXTRA_STATS); }
            case CORE_LINE -> {
                return isFloorSeven(floor) ? new Hit(Type.BOSS_PHASE, null, TERMINALS_DONE, 0, 0, false) : null;
            }
            default -> { }
        }

        if (first == '☠') {
            Matcher defeated = DEFEATED.matcher(plain);
            if (defeated.matches()) {
                int seconds = number(defeated.group("h")) * 3600 + number(defeated.group("m")) * 60 + number(defeated.group("s"));
                return new Hit(Type.DEFEATED, null, defeated.group("boss"), seconds, 0, false);
            }
            Matcher death = DEATH.matcher(plain);
            if (death.matches()) return new Hit(Type.DEATH, death.group("who"), cause(death.group("what")), 0, 0, false);
            return null;
        }
        if (first == '❣') {
            Matcher revive = REVIVE.matcher(plain);
            return revive.matches() ? new Hit(Type.REVIVE, revive.group("who"), "Revived by " + revive.group("by"), 0, 0, false) : null;
        }
        if (first == '[') {
            if (plain.startsWith("[BOSS] ")) return boss(plain, floor);
            if (plain.startsWith("[STATUE] ")) {
                Matcher solved = QUIZ_SOLVED.matcher(plain);
                if (solved.matches()) return new Hit(Type.PUZZLE_SOLVED, solved.group("player"), "Quiz", 0, 0, false);
                Matcher failed = PuzzleChat.QUIZ_FAILED.matcher(plain);
                // Oruo's "Yikes" comes right before the line that names the player; only the named one counts.
                if (failed.matches() && failed.group("player") != null) {
                    return new Hit(Type.PUZZLE_FAILED, failed.group("player"), "Quiz", 0, 0, false);
                }
            }
            return null;
        }
        if (plain.startsWith("PUZZLE ")) {
            Matcher solved = PuzzleChat.SOLVED.matcher(plain);
            if (solved.matches()) return new Hit(Type.PUZZLE_SOLVED, solved.group("player"), puzzleOf(solved.group("rest")), 0, 0, false);
            Matcher failed = PuzzleChat.FAILED.matcher(plain);
            if (failed.matches()) return new Hit(Type.PUZZLE_FAILED, failed.group("player"), puzzleOf(failed.group("rest")), 0, 0, false);
            return null;
        }
        if (plain.startsWith("Team Score: ")) {
            Matcher score = SCORE.matcher(plain);
            return score.matches() ? new Hit(Type.SCORE, null, score.group("rank"), Integer.parseInt(score.group("score")), 0, false) : null;
        }
        if (plain.contains("The Catacombs - ")) {
            return END_HEADER.matcher(plain).matches() ? Hit.of(Type.END_HEADER) : null;
        }
        if (plain.endsWith(")") && isFloorSeven(floor)) {
            Matcher terminal = TERMINAL.matcher(plain);
            if (terminal.matches()) {
                String what = terminal.group("what");
                return new Hit(Type.TERMINAL, terminal.group("player"), Character.toUpperCase(what.charAt(0)) + what.substring(1),
                        Integer.parseInt(terminal.group("n")), Integer.parseInt(terminal.group("total")), false);
            }
        }
        return null;
    }

    private static Hit boss(String plain, String floor) {
        Matcher m = BOSS.matcher(plain);
        if (!m.matches()) return null;
        String name = m.group("name").trim();
        String text = m.group("text");
        String boss = bossOf(floor);
        // Livid speaks with a color word in front of her name ("Hockey Livid"), hence endsWith; the
        // Watcher talks during the clear and opens no boss room.
        boolean floorBoss = boss != null && !name.equals("The Watcher") && name.endsWith(boss);
        if (floor != null && floor.length() >= 2) {
            List<Phase> phases = PHASES.get(floor.charAt(1));
            if (phases != null) {
                for (Phase phase : phases) {
                    if (phase.speaker.equals(name) && phase.text.equals(text)) {
                        return new Hit(Type.BOSS_PHASE, null, phase.label, 0, 0, floorBoss);
                    }
                }
            }
            if (floor.equals("M7") && M7_PHASE.speaker.equals(name) && M7_PHASE.text.equals(text)) {
                return new Hit(Type.BOSS_PHASE, null, M7_PHASE.label, 0, 0, floorBoss);
            }
        }
        return floorBoss ? new Hit(Type.BOSS_LINE, null, null, 0, 0, true) : null;
    }

    /** The boss whose first line marks a floor's boss room, as DungeonState has it; null for the Entrance. */
    static String bossOf(String floor) {
        if (floor == null || floor.length() < 2) return null;
        return switch (floor.charAt(1)) {
            case '1' -> "Bonzo";
            case '2' -> "Scarf";
            case '3' -> "The Professor";
            case '4' -> "Thorn";
            case '5' -> "Livid";
            case '6' -> "Sadan";
            case '7' -> "Maxor";
            default -> null;
        };
    }

    static boolean isFloorSeven(String floor) {
        return floor != null && floor.length() == 2 && floor.charAt(1) == '7';
    }

    /**
     * A death line's middle part as a cause: "was killed by Skeletor" becomes "Killed by Skeletor",
     * "fell to your death with help from X" "Fell to their death with help from X".
     */
    static String cause(String what) {
        String cause = what;
        if (cause.startsWith("was ")) cause = cause.substring(4);
        else if (cause.startsWith("were ")) cause = cause.substring(5);
        if (cause.startsWith("disconnected")) return "Disconnected";
        cause = cause.replace(" your ", " their ");
        return cause.isEmpty() ? "Died" : Character.toUpperCase(cause.charAt(0)) + cause.substring(1);
    }

    /** The puzzle a "PUZZLE SOLVED!"/"PUZZLE FAIL!" line is about, as far as its wording tells; else null. */
    static String puzzleOf(String rest) {
        if (rest.contains("fooled by")) return "Three Weirdos";
        if (rest.contains("Tic Tac Toe")) return "Tic Tac Toe";
        if (rest.contains("Blaze")) return "Higher Or Lower";
        return null;
    }

    private static int number(String digits) {
        return digits == null ? 0 : Integer.parseInt(digits);
    }
}
