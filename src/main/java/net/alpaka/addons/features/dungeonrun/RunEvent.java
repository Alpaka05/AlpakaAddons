package net.alpaka.addons.features.dungeonrun;

/**
 * One moment of a dungeon run: a split such as the blood door opening, a puzzle, a death.
 *
 * Plain fields for Gson. While a run is recorded {@link #t} is the wall clock; once the run is
 * finished it is milliseconds since the run started, which is what the saved file holds.
 */
public final class RunEvent {

    /** What happened. The saved file names these, so they are never renamed. */
    public enum Kind {
        /** The run's timer started. Always at 0 in a finished run. */
        START,
        /** "The BLOOD DOOR has been opened!" */
        BLOOD_OPEN,
        /** The Watcher has spawned all his mobs: "That will be enough for now." */
        WATCHER_DONE,
        /** The blood room is cleared: "You have proven yourself. You may pass." */
        BLOOD_CLEAR,
        /** The floor's boss spoke for the first time. */
        BOSS_ENTER,
        /** A phase of the boss fight ended; {@link #detail} names it ("Maxor Down"). */
        BOSS_PHASE,
        /** {@link #detail} is the puzzle's name; {@link #player} who solved it, when known. */
        PUZZLE_SOLVED,
        /** {@link #detail} is the puzzle's name; {@link #player} who failed it, when known. */
        PUZZLE_FAILED,
        /** {@link #player} died; {@link #detail} is the cause ("Killed by Skeletor"). */
        DEATH,
        /** {@link #player} was revived; {@link #detail} says by whom. */
        REVIVE,
        /** An F7/M7 terminal, device or lever; {@link #detail} is "Terminal 4/7" and the like. */
        TERMINAL,
        /** The end screen; the run's score and time are on the run itself. */
        END
    }

    public long t;
    public Kind kind;
    public String player;
    public String detail;

    public RunEvent() {}

    public RunEvent(long t, Kind kind, String player, String detail) {
        this.t = t;
        this.kind = kind;
        this.player = player;
        this.detail = detail;
    }

    RunEvent shifted(long by) {
        return new RunEvent(t - by, kind, player, detail);
    }
}
