package net.alpaka.addons.features.dungeonrun;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Records one run: chat lines, the tab list's puzzles and party, and the sidebar's elapsed time go
 * in, a {@link DungeonRun} comes out when the end screen has been printed.
 *
 * Times are the wall clock in milliseconds, passed in by the caller, so the tests can play a run
 * line by line with the times from a real game log. Nothing here touches the game.
 */
public final class RunRecorder {

    /** What the tab list shows for one puzzle: 'O' open, 'S' solved, 'F' failed, and who failed it. */
    public record PuzzleSeen(char status, String player) {}

    /** One party row of the tab list: the name, and the class or "DEAD"/"EMPTY". */
    public record Member(String name, String dungeonClass) {}

    /** How long the end screen may take after its first line before the run is closed anyway. */
    static final long END_GRACE_MS = 3_000L;
    /** How long a puzzle line from the chat waits before it stands alone, while the tab shows no puzzles. */
    static final long PUZZLE_HINT_MS = 4_000L;
    /** How long a puzzle line waits for the tab list to show the puzzle done, which can lag behind the chat. */
    static final long PUZZLE_CONFIRM_MS = 12_000L;

    private final String floor;
    private final String self;
    private final long begunAt;

    /** When the run's timer started, or -1 while not known. */
    private long anchor = -1;
    private boolean anchorFromStart;
    private boolean finished;
    private long endAt = -1;
    private int officialSeconds = -1;
    private int score = -1;
    private String rank;
    private boolean completed;

    private final List<RunEvent> events = new ArrayList<>();
    /** Name to class, in the order the tab list first showed each player. */
    private final Map<String, String> party = new LinkedHashMap<>();
    private final Set<String> phasesSeen = new HashSet<>();
    private boolean bloodOpen;
    private boolean watcherDone;
    private boolean bloodClear;
    private boolean bossEntered;
    /** F7/M7 terminal sections finished so far. */
    private int sections;

    private Map<String, PuzzleSeen> puzzles;
    private boolean tabShowsPuzzles;
    private final List<PuzzleHint> puzzleHints = new ArrayList<>();

    private record PuzzleHint(long at, String puzzle, String player, boolean solved) {}

    /**
     * @param floor          "F7", "M3", "E"
     * @param self           the player's own name, for Hypixel's "You"
     * @param countdownEndAt when the last "Starting in 1 second." ended, or -1
     */
    public RunRecorder(String floor, String self, long now, long countdownEndAt) {
        this.floor = floor;
        this.self = self == null || self.isEmpty() ? "You" : self;
        this.begunAt = now;
        // The countdown runs while the floor is first read off the sidebar, so it may come first.
        if (countdownEndAt > 0 && now - countdownEndAt < 30_000L && countdownEndAt - now < 2_000L) {
            setAnchor(countdownEndAt, true);
        }
        if (self != null && !self.isEmpty()) party.put(self, "");
    }

    public String floor() {
        return floor;
    }

    public boolean finished() {
        return finished;
    }

    /** Whether the start of the run is known. */
    public boolean anchored() {
        return anchor >= 0;
    }

    /** When the run started by the wall clock, or -1. */
    public long anchor() {
        return anchor;
    }

    /** Whether the run has got as far as the end screen; it is closed a moment later. */
    public boolean ending() {
        return endAt >= 0;
    }

    /**
     * A chat line, formatting and all. Returns the finished run when this line closed it.
     */
    public DungeonRun onChat(String line, long now) {
        if (finished) return null;
        RunChat.Hit hit = RunChat.parse(line, floor);
        if (hit == null) return null;
        switch (hit.type()) {
            case COUNTDOWN_END -> {
                if (events.isEmpty()) setAnchor(now + 1_000L, true);
            }
            case MORT_START -> {
                if (!anchorFromStart) setAnchor(now, true);
            }
            case BLOOD_OPEN -> {
                if (!bloodOpen) add(now, RunEvent.Kind.BLOOD_OPEN, null, null);
                bloodOpen = true;
            }
            case WATCHER_DONE -> {
                if (!watcherDone) add(now, RunEvent.Kind.WATCHER_DONE, null, null);
                watcherDone = true;
            }
            case BLOOD_CLEAR -> {
                if (!bloodClear) add(now, RunEvent.Kind.BLOOD_CLEAR, null, null);
                bloodClear = true;
            }
            case BOSS_LINE -> enterBoss(now);
            case BOSS_PHASE -> {
                if (hit.bossLine()) enterBoss(now);
                if (phasesSeen.add(hit.detail())) add(now, RunEvent.Kind.BOSS_PHASE, null, hit.detail());
            }
            case DEATH -> add(now, RunEvent.Kind.DEATH, name(hit.player()), hit.detail());
            case REVIVE -> add(now, RunEvent.Kind.REVIVE, name(hit.player()), hit.detail());
            case PUZZLE_SOLVED, PUZZLE_FAILED ->
                    puzzleHints.add(new PuzzleHint(now, hit.detail(), name(hit.player()), hit.type() == RunChat.Type.PUZZLE_SOLVED));
            case TERMINAL -> {
                add(now, RunEvent.Kind.TERMINAL, name(hit.player()), hit.detail() + " " + hit.number() + "/" + hit.total());
                // The last terminal, device or lever of a section opens its gate. The fourth section
                // ends with the core opening, which has a line of its own.
                if (hit.number() == hit.total() && sections < 3) {
                    sections++;
                    String label = "Section " + sections;
                    if (phasesSeen.add(label)) add(now, RunEvent.Kind.BOSS_PHASE, null, label);
                }
            }
            case END_HEADER -> markEnd(now);
            case SCORE -> {
                markEnd(now);
                score = hit.number();
                rank = hit.detail();
            }
            case DEFEATED -> {
                markEnd(now);
                officialSeconds = hit.number();
                completed = true;
            }
            case EXTRA_STATS -> {
                markEnd(now);
                return finish();
            }
        }
        return null;
    }

    /**
     * The sidebar's "Time Elapsed" in seconds. Only used while the start is not known, after the
     * player joined (or came back to) a run that was already going.
     */
    public void onElapsed(int seconds, long now) {
        if (anchor >= 0 || finished || seconds <= 0) return;
        // The sidebar counts whole seconds; the middle of the second is the best guess.
        setAnchor(now - seconds * 1_000L - 500L, false);
    }

    /** The party as the tab list shows it: names and classes, "DEAD" and "EMPTY" included. */
    public void onParty(List<Member> members) {
        if (finished) return;
        for (Member member : members) {
            String name = member.name();
            String dungeonClass = member.dungeonClass();
            boolean real = dungeonClass != null && !dungeonClass.equals("DEAD") && !dungeonClass.equals("EMPTY");
            String known = findPartyKey(name);
            if (known == null) party.put(name, real ? dungeonClass : "");
            else if (real) party.put(known, dungeonClass);
        }
    }

    /**
     * The tab list's puzzles by name. {@code present} is whether the tab has a Puzzles section at
     * all; without one, the chat's puzzle lines become the events on their own.
     */
    public void onPuzzles(Map<String, PuzzleSeen> seen, boolean present, long now) {
        if (finished) return;
        if (present) tabShowsPuzzles = true;
        if (present) {
            if (puzzles == null) {
                // The first look is the baseline: what is already solved happened before it.
                puzzles = new HashMap<>(seen);
            } else {
                for (Map.Entry<String, PuzzleSeen> entry : seen.entrySet()) {
                    PuzzleSeen before = puzzles.get(entry.getKey());
                    PuzzleSeen after = entry.getValue();
                    char was = before == null ? 'O' : before.status();
                    if (after.status() != was && after.status() != 'O') puzzleDone(entry.getKey(), after, now);
                }
                puzzles = new HashMap<>(seen);
            }
        }
        flushPuzzleHints(now);
    }

    /** Closes the run now, as far as it got; null when it was closed already. */
    public DungeonRun close() {
        return finished ? null : finish();
    }

    /** Called a few times a second: closes a run whose end screen never printed its last header. */
    public DungeonRun tick(long now) {
        flushPuzzleHints(now);
        if (!finished && endAt >= 0 && now - endAt >= END_GRACE_MS) return finish();
        return null;
    }

    private void puzzleDone(String puzzle, PuzzleSeen after, long now) {
        boolean solved = after.status() == 'S';
        long at = now;
        String player = solved ? null : name(after.player());
        // The chat line, when there was one, is the exact moment and may name the solver.
        for (Iterator<PuzzleHint> it = puzzleHints.iterator(); it.hasNext(); ) {
            PuzzleHint hint = it.next();
            if (hint.solved != solved || (hint.puzzle != null && !hint.puzzle.equals(puzzle))) continue;
            if (now - hint.at > PUZZLE_CONFIRM_MS) continue;
            at = Math.min(at, hint.at);
            if (player == null) player = hint.player;
            it.remove();
            break;
        }
        add(at, solved ? RunEvent.Kind.PUZZLE_SOLVED : RunEvent.Kind.PUZZLE_FAILED, player, puzzle);
    }

    /**
     * Puzzle lines the tab never confirmed: events of their own when the tab shows no puzzles, and
     * dropped when it does (a line about another player's puzzle elsewhere, or one the tab disagrees with).
     */
    private void flushPuzzleHints(long now) {
        long wait = tabShowsPuzzles ? PUZZLE_CONFIRM_MS : PUZZLE_HINT_MS;
        for (Iterator<PuzzleHint> it = puzzleHints.iterator(); it.hasNext(); ) {
            PuzzleHint hint = it.next();
            if (now - hint.at < wait) continue;
            it.remove();
            if (tabShowsPuzzles) continue;
            add(hint.at, hint.solved ? RunEvent.Kind.PUZZLE_SOLVED : RunEvent.Kind.PUZZLE_FAILED, hint.player,
                    hint.puzzle == null ? "Puzzle" : hint.puzzle);
        }
    }

    private void enterBoss(long now) {
        if (bossEntered) return;
        bossEntered = true;
        add(now, RunEvent.Kind.BOSS_ENTER, null, null);
    }

    private void markEnd(long now) {
        if (endAt < 0) endAt = now;
    }

    private void setAnchor(long at, boolean fromStart) {
        anchor = at;
        anchorFromStart = fromStart;
    }

    private void add(long at, RunEvent.Kind kind, String player, String detail) {
        events.add(new RunEvent(at, kind, player, detail));
    }

    private String name(String player) {
        if (player == null) return null;
        if (player.equals("You")) return self;
        String known = findPartyKey(player);
        return known != null ? known : player;
    }

    private String findPartyKey(String name) {
        for (String key : party.keySet()) {
            if (key.equalsIgnoreCase(name)) return key;
        }
        return null;
    }

    /**
     * Closes the run and builds it. Without a seen start, Hypixel's own time from the end screen
     * places the start; failing that the sidebar's elapsed time did; failing both, the moment the
     * recording began.
     */
    DungeonRun finish() {
        finished = true;
        flushPuzzleHints(Long.MAX_VALUE);
        long end = endAt >= 0 ? endAt : (events.isEmpty() ? begunAt : events.get(events.size() - 1).t);
        long start;
        boolean partial = !anchorFromStart;
        if (anchorFromStart) start = anchor;
        else if (officialSeconds >= 0) start = end - officialSeconds * 1_000L;
        else if (anchor >= 0) start = anchor;
        else start = begunAt;

        DungeonRun run = new DungeonRun();
        run.floor = floor;
        run.startedAt = start;
        run.id = Long.toString(start, 36);
        run.durationMs = Math.max(0, end - start);
        run.officialSeconds = officialSeconds;
        run.score = score;
        run.rank = rank;
        run.completed = completed;
        run.partial = partial;
        for (Map.Entry<String, String> member : party.entrySet()) {
            run.party.add(new DungeonRun.Teammate(member.getKey(), member.getValue(), member.getKey().equals(self)));
        }
        run.events.add(new RunEvent(0, RunEvent.Kind.START, null, null));
        List<RunEvent> sorted = new ArrayList<>(events);
        sorted.sort((a, b) -> Long.compare(a.t, b.t));
        for (RunEvent event : sorted) {
            // A moment before the start only comes from a clock that was set late; it happened at the start.
            RunEvent shifted = event.shifted(start);
            if (shifted.t < 0) shifted.t = 0;
            if (shifted.t > run.durationMs) shifted.t = run.durationMs;
            run.events.add(shifted);
        }
        run.events.add(new RunEvent(run.durationMs, RunEvent.Kind.END, null, null));
        // Players who only died or revived without ever showing in the tab list still get a row.
        for (RunEvent event : run.events) {
            if (event.player != null && (event.kind == RunEvent.Kind.DEATH || event.kind == RunEvent.Kind.REVIVE)
                    && run.teammate(event.player) == null) {
                run.party.add(new DungeonRun.Teammate(event.player, "", event.player.equals(self)));
            }
        }
        return run;
    }
}
