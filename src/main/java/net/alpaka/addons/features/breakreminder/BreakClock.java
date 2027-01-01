package net.alpaka.addons.features.breakreminder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * The Break Reminder's clock: how long the player has really played, when a break was really
 * taken, and when a reminder is due and may be shown.
 *
 * Nothing in here touches the game. The feature feeds it one {@link #tick} per client tick with the
 * wall-clock time, whether there was any input since the last tick, and what currently speaks
 * against a reminder ({@link Hold}); the clock answers with the reminder to show now, if any. So the
 * whole behaviour can be run in the tests with made-up time.
 *
 * <h2>Counting honestly</h2>
 * Play time is the time between inputs, as long as no gap between two inputs is longer than the
 * idle threshold. A gap that reaches it is idle time and does not count at all, not even its first
 * minutes: those were held back ({@link #pendingMs}) until the next input settled what they were.
 * A gap as long as the shortest break is a break: everything starts over and it counts for the
 * day's statistic. The game being closed is a gap like any other, so a restart in the middle of a
 * session neither resets the count nor adds the time away.
 *
 * <h2>Reminding at the right moment</h2>
 * A due reminder waits while anything holds it back - a dungeon or Kuudra run, a slayer boss, the
 * Rift, a fight - and for a few seconds of calm after that, and only comes while the player is
 * actually there. One reminder at a time, with some room between two.
 *
 * All durations of play (since a break, the snooze) are measured in play time, so a snooze does not
 * run out while the player is away and comes back to a reminder the moment they sit down again.
 */
public final class BreakClock {

    /** What a reminder is about. */
    public enum Kind { BREAK, EYES, DRINK }

    /** What answered a break reminder. A reminder that slid away unanswered counts as snoozed. */
    public enum Answer { DONE, SNOOZE, IGNORED }

    /** What holds a due reminder back right now, if anything. */
    public enum Hold {
        NONE("Waiting for a quiet moment"),
        NO_WORLD("Waiting until you are in a world"),
        UNFOCUSED("Waiting until you are back in the game"),
        HUD_HIDDEN("Waiting until the HUD is shown"),
        DEAD("Waiting until you respawn"),
        DUNGEON_RUN("Waiting until the run ends"),
        KUUDRA_RUN("Waiting until the Kuudra run ends"),
        SLAYER_BOSS("Waiting until the slayer boss is down"),
        RIFT("Waiting until you leave the Rift"),
        COMBAT("Waiting until the fight is over");

        /** How the settings' statistic says it, as a sentence on its own. */
        public final String waiting;

        Hold(String waiting) {
            this.waiting = waiting;
        }
    }

    /**
     * The settings, read from the config each tick so a change applies at once. In minutes; a
     * break or drink interval of 0 switches that reminder off.
     */
    public record Settings(int breakEveryMin, int snoozeMin, boolean eyes, int drinkEveryMin,
                           int idleAfterMin, int shortestBreakMin) {
        long breakEveryMs() { return minutes(breakEveryMin); }
        long snoozeMs() { return minutes(Math.max(1, snoozeMin)); }
        long drinkEveryMs() { return minutes(drinkEveryMin); }
        long shortestBreakMs() { return minutes(Math.max(1, shortestBreakMin)); }
        /** Never longer than the shortest break: being away that long is a break, not just idle. */
        long idleAfterMs() { return Math.min(minutes(Math.max(1, idleAfterMin)), shortestBreakMs()); }

        private static long minutes(int minutes) {
            return Math.max(0, minutes) * 60_000L;
        }
    }

    /** The 20-20-20 rule: every 20 minutes, 20 seconds at something 20 feet away. */
    public static final long EYE_INTERVAL_MS = 20 * 60_000L;

    /**
     * The longest step one tick may add. Ticks are 50 ms apart; a longer stretch is the game
     * standing still (loading, a frozen frame, a laptop asleep), which is no play, and a long one
     * shows up as a gap between inputs anyway.
     */
    static final long MAX_STEP_MS = 5_000L;

    /** How long it has to stay calm after a hold ends: the loot, the score, the boss's last words first. */
    static final long SETTLE_MS = 8_000L;

    /** A reminder only comes while the last input is at most this old: someone has to be there to read it. */
    static final long PRESENT_MS = 15_000L;

    /** The least time between two reminders, so an eye break and a sip of water never arrive as a pair. */
    static final long SPACING_MS = 90_000L;

    private final ZoneId zone;

    // What is kept on disk; see Saved.
    private LocalDate day;
    private long playedTodayMs;
    private int breaksToday;
    private long sinceBreakMs;
    /** Play since the last break at which the break interval last started: 0, or where Done was pressed. */
    private long breakAnchorMs;
    /** Play since the last break at which a snoozed reminder comes back; -1 when nothing is snoozed. */
    private long snoozeUntilMs = -1L;
    private long sinceEyesMs;
    private long sinceDrinkMs;
    private long lastInputAt;
    /** Whether the gap since {@link #lastInputAt} was already counted as a break. */
    private boolean breakCounted;

    // Only for this session.
    private long lastTickAt = -1L;
    /** Time since the last input that counts as play only if the next input comes before the idle threshold. */
    private long pendingMs;
    private long quietSince = -1L;
    private long lastShownAt = Long.MIN_VALUE / 2;
    private Kind awaiting;
    private Hold hold = Hold.NONE;
    private boolean changed;

    private BreakClock(ZoneId zone, long now) {
        this.zone = zone;
        this.day = dayOf(now);
        this.lastInputAt = now;
        // A fresh clock has no gap behind it to count as a break.
        this.breakCounted = true;
    }

    /** A clock with nothing counted yet, as on the first start. */
    public static BreakClock fresh(ZoneId zone, long now) {
        return new BreakClock(zone, now);
    }

    /**
     * A clock carried on from what was saved. Whatever the file holds is taken with care: a value
     * that cannot be right (negative, from the future, a day that does not parse) is replaced by the
     * nearest sensible one rather than trusted.
     */
    public static BreakClock restore(Saved saved, ZoneId zone, long now) {
        BreakClock clock = new BreakClock(zone, now);
        if (saved == null) return clock;
        LocalDate savedDay = parseDay(saved.day);
        if (savedDay != null && savedDay.equals(clock.day)) {
            clock.playedTodayMs = Math.max(0L, saved.playedTodayMs);
            clock.breaksToday = Math.max(0, saved.breaksToday);
        }
        clock.sinceBreakMs = Math.max(0L, saved.sinceBreakMs);
        clock.breakAnchorMs = Math.min(Math.max(0L, saved.breakAnchorMs), clock.sinceBreakMs);
        clock.snoozeUntilMs = saved.snoozeUntilMs < 0L ? -1L : saved.snoozeUntilMs;
        clock.sinceEyesMs = Math.max(0L, saved.sinceEyesMs);
        clock.sinceDrinkMs = Math.max(0L, saved.sinceDrinkMs);
        if (saved.lastInputAt > 0L) {
            // A clock set back since: the last input cannot lie ahead of now.
            clock.lastInputAt = Math.min(saved.lastInputAt, now);
            clock.breakCounted = saved.breakCounted;
        }
        return clock;
    }

    /** What is worth keeping across a restart. */
    public Saved save() {
        Saved saved = new Saved();
        saved.day = day.toString();
        saved.playedTodayMs = playedTodayMs;
        saved.breaksToday = breaksToday;
        saved.sinceBreakMs = sinceBreakMs;
        saved.breakAnchorMs = breakAnchorMs;
        saved.snoozeUntilMs = snoozeUntilMs;
        saved.sinceEyesMs = sinceEyesMs;
        saved.sinceDrinkMs = sinceDrinkMs;
        saved.lastInputAt = lastInputAt;
        saved.breakCounted = breakCounted;
        changed = false;
        return saved;
    }

    /** Whether anything worth saving changed since the last {@link #save}. */
    public boolean hasChanged() {
        return changed;
    }

    /**
     * One client tick.
     *
     * @param now   wall-clock milliseconds
     * @param input whether the player pressed, moved or clicked anything since the last tick
     * @param hold  what holds a reminder back right now; {@link Hold#NONE} when nothing does
     * @return the reminder to show now, or null. Once one is shown, tell the clock with {@link #shown}.
     */
    public Kind tick(long now, boolean input, Hold hold, Settings settings) {
        account(now, input, settings);
        // After the accounting, so the step that crosses midnight still belongs to the day it ends.
        rollDay(now);
        this.hold = hold;
        if (hold != Hold.NONE) {
            quietSince = -1L;
        } else if (quietSince < 0L) {
            quietSince = now;
        }
        return reminderDue(now, settings);
    }

    private void account(long now, boolean input, Settings settings) {
        long step = lastTickAt < 0L ? 0L : Math.max(0L, Math.min(MAX_STEP_MS, now - lastTickAt));
        lastTickAt = now;
        long idle = now - lastInputAt;
        // Counted before the input that ends the gap, which would otherwise hide it: the first tick
        // after a restart may well be one with input.
        if (idle >= settings.shortestBreakMs() && !breakCounted) takeBreak(now);
        if (input) {
            // The tick with the input is play; the gap before it only if it was short.
            commit(idle < settings.idleAfterMs() ? pendingMs + step : step, settings);
            pendingMs = 0L;
            lastInputAt = now;
            breakCounted = false;
        } else if (idle < settings.idleAfterMs()) {
            pendingMs += step;
        } else {
            pendingMs = 0L;
        }
    }

    private void commit(long ms, Settings settings) {
        if (ms <= 0L) return;
        playedTodayMs += ms;
        sinceBreakMs += ms;
        // A reminder that is off does not count up behind the scenes, so switching it on does not
        // bring one at once for time played before.
        if (settings.eyes()) sinceEyesMs += ms;
        if (settings.drinkEveryMin() > 0) sinceDrinkMs += ms;
        changed = true;
    }

    private void takeBreak(long now) {
        // A night away is no break taken today; only a gap that began today counts for today.
        if (dayOf(lastInputAt).equals(dayOf(now))) breaksToday++;
        sinceBreakMs = 0L;
        breakAnchorMs = 0L;
        snoozeUntilMs = -1L;
        sinceEyesMs = 0L;
        sinceDrinkMs = 0L;
        pendingMs = 0L;
        awaiting = null;
        breakCounted = true;
        changed = true;
    }

    private void rollDay(long now) {
        LocalDate today = dayOf(now);
        if (today.equals(day)) return;
        day = today;
        playedTodayMs = 0L;
        breaksToday = 0;
        changed = true;
    }

    private Kind reminderDue(long now, Settings settings) {
        if (awaiting != null) return null;
        Kind due = nextDue(settings);
        if (due == null) return null;
        if (now - lastShownAt < SPACING_MS) return null;
        if (hold != Hold.NONE || quietSince < 0L || now - quietSince < SETTLE_MS) return null;
        if (now - lastInputAt > PRESENT_MS) return null;
        return due;
    }

    /** Which reminder is due by play time alone, holds aside: a break before the eyes before a drink. */
    Kind nextDue(Settings settings) {
        if (settings.breakEveryMin() > 0 && sinceBreakMs >= breakDueAt(settings)) return Kind.BREAK;
        if (settings.eyes() && sinceEyesMs >= EYE_INTERVAL_MS) return Kind.EYES;
        if (settings.drinkEveryMin() > 0 && sinceDrinkMs >= settings.drinkEveryMs()) return Kind.DRINK;
        return null;
    }

    private long breakDueAt(Settings settings) {
        return snoozeUntilMs >= 0L ? snoozeUntilMs : breakAnchorMs + settings.breakEveryMs();
    }

    /** The reminder {@link #tick} asked for is on screen now. */
    public void shown(Kind kind, long now) {
        lastShownAt = now;
        switch (kind) {
            case BREAK -> {
                awaiting = Kind.BREAK;
                // A break rests the eyes too; no eye reminder right behind it.
                sinceEyesMs = 0L;
            }
            case EYES -> sinceEyesMs = 0L;
            case DRINK -> sinceDrinkMs = 0L;
        }
        changed = true;
    }

    /**
     * What became of the break reminder. Done starts the interval over from here; Snooze, or no
     * answer at all, brings it back after the snooze length. Ignored when the reminder no longer
     * waits for an answer, because a real break was taken in the meantime.
     */
    public void answered(Answer answer, Settings settings) {
        if (awaiting != Kind.BREAK) return;
        awaiting = null;
        if (answer == Answer.DONE) {
            breakAnchorMs = sinceBreakMs;
            snoozeUntilMs = -1L;
        } else {
            snoozeUntilMs = sinceBreakMs + settings.snoozeMs();
        }
        changed = true;
    }

    /** Whether a break reminder is on screen, waiting for Done or Snooze. */
    public boolean isAwaitingAnswer() {
        return awaiting == Kind.BREAK;
    }

    /** Whether the player counts as idle now: no input for the idle threshold. */
    public boolean isIdle(long now, Settings settings) {
        return now - lastInputAt >= settings.idleAfterMs();
    }

    /** Play time today, the time since the last input included as long as it may still count. */
    public long playedToday(long now, Settings settings) {
        if (!dayOf(now).equals(day)) return 0L;
        return playedTodayMs + livePending(now, settings);
    }

    /** Real breaks taken today. */
    public int breaksToday(long now) {
        return dayOf(now).equals(day) ? breaksToday : 0;
    }

    /** Play since the last real break, as the break reminder sees it. */
    public long sinceBreak(long now, Settings settings) {
        return sinceBreakMs + livePending(now, settings);
    }

    /** Play left until the break reminder is due, 0 once it is; -1 with the break reminder off. */
    public long untilBreak(long now, Settings settings) {
        if (settings.breakEveryMin() <= 0) return -1L;
        return Math.max(0L, breakDueAt(settings) - sinceBreak(now, settings));
    }

    /** Whether the break reminder is snoozed, rather than counting a fresh interval. */
    public boolean isSnoozed() {
        return snoozeUntilMs >= 0L;
    }

    /** What held reminders back at the last tick. */
    public Hold hold() {
        return hold;
    }

    private long livePending(long now, Settings settings) {
        return now - lastInputAt < settings.idleAfterMs() ? pendingMs : 0L;
    }

    private LocalDate dayOf(long epochMs) {
        return LocalDate.ofInstant(Instant.ofEpochMilli(epochMs), zone);
    }

    private static LocalDate parseDay(String text) {
        if (text == null) return null;
        try {
            return LocalDate.parse(text);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The clock as it is written to disk. Plain fields for Gson, which leaves out what a file does
     * not have; {@link #restore} copes with any of them missing or wrong. {@code version} is there
     * for a later change of the format.
     */
    public static final class Saved {
        public int version = 1;
        public String day;
        public long playedTodayMs;
        public int breaksToday;
        public long sinceBreakMs;
        public long breakAnchorMs;
        public long snoozeUntilMs = -1L;
        public long sinceEyesMs;
        public long sinceDrinkMs;
        public long lastInputAt;
        public boolean breakCounted;
    }

    /** "45 min", "1 h", "2 h 5 min"; under a minute is "0 min". */
    public static String formatMinutes(long ms) {
        long minutes = Math.max(0L, ms) / 60_000L;
        if (minutes < 60) return minutes + " min";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return rest == 0 ? hours + " h" : hours + " h " + rest + " min";
    }
}
