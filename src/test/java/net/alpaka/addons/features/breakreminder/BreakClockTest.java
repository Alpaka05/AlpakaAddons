package net.alpaka.addons.features.breakreminder;

import net.alpaka.addons.features.breakreminder.BreakClock.Answer;
import net.alpaka.addons.features.breakreminder.BreakClock.Hold;
import net.alpaka.addons.features.breakreminder.BreakClock.Kind;
import net.alpaka.addons.features.breakreminder.BreakClock.Settings;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Break Reminder's clock run on made-up time: a tick a second, with or without input, and
 * whatever holds a reminder back. Durations are in minutes of play unless a test says otherwise.
 */
class BreakClockTest {

    private static final ZoneId ZONE = ZoneOffset.UTC;
    private static final long SECOND = 1_000L;
    private static final long MINUTE = 60_000L;
    /** 2026-12-15, 14:00 UTC: far from midnight unless a test wants it near. */
    private static final long START = at(2026, 12, 15, 14, 0);

    /** Break every 60 min, snooze 10, no eye or drink reminders, idle after 3, a break from 5. */
    private static final Settings DEFAULT = new Settings(60, 10, false, 0, 3, 5);

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    /** A clock and its made-up time, ticked a second at a time. */
    private static final class Sim {
        final BreakClock clock;
        final Settings settings;
        long now;
        Hold hold = Hold.NONE;
        /** Every reminder the clock asked for, with when; each is "shown" at once. */
        final List<Kind> shown = new ArrayList<>();
        final List<Long> shownAt = new ArrayList<>();

        Sim(Settings settings) {
            this(BreakClock.fresh(ZONE, START), settings, START);
        }

        Sim(BreakClock clock, Settings settings, long now) {
            this.clock = clock;
            this.settings = settings;
            this.now = now;
            // The first tick, as the game gives one when the feature starts: it only sets the clock going.
            clock.tick(now, false, hold, settings);
        }

        /** Plays for {@code ms}, with input every second. */
        Sim play(long ms) {
            return run(ms, true);
        }

        /** Sits still for {@code ms}: the game ticks on, nothing is pressed. */
        Sim idle(long ms) {
            return run(ms, false);
        }

        private Sim run(long ms, boolean input) {
            long end = now + ms;
            while (now < end) {
                now += SECOND;
                Kind due = clock.tick(now, input, hold, settings);
                if (due != null) {
                    shown.add(due);
                    shownAt.add(now);
                    clock.shown(due, now);
                }
            }
            return this;
        }

        long played() {
            return clock.playedToday(now, settings);
        }

        long sinceBreak() {
            return clock.sinceBreak(now, settings);
        }

        int count(Kind kind) {
            int n = 0;
            for (Kind k : shown) if (k == kind) n++;
            return n;
        }
    }

    // ---- Counting ---------------------------------------------------------------------------

    @Test
    void playCountsWhileInputKeepsComing() {
        Sim sim = new Sim(DEFAULT).play(30 * MINUTE);
        assertEquals(30 * MINUTE, sim.played());
        assertEquals(30 * MINUTE, sim.sinceBreak());
    }

    @Test
    void aShortPauseBetweenInputsIsStillPlay() {
        // Reading, waiting for a bite, watching a cutscene: two minutes without a key is playing.
        Sim sim = new Sim(DEFAULT).play(10 * MINUTE).idle(2 * MINUTE).play(10 * MINUTE);
        assertEquals(22 * MINUTE, sim.played());
    }

    @Test
    void anIdleStretchDoesNotCountAtAllNotEvenItsStart() {
        Sim sim = new Sim(DEFAULT).play(10 * MINUTE).idle(4 * MINUTE).play(10 * MINUTE);
        assertEquals(20 * MINUTE, sim.played());
        assertEquals(20 * MINUTE, sim.sinceBreak(), "four minutes idle is no break");
        assertEquals(0, sim.clock.breaksToday(sim.now));
    }

    @Test
    void whileIdleTheShownPlayTimeStopsAtTheLastInput() {
        Sim sim = new Sim(DEFAULT).play(10 * MINUTE).idle(MINUTE);
        assertEquals(11 * MINUTE, sim.played(), "a minute without input may still be play");
        sim.idle(3 * MINUTE);
        assertEquals(10 * MINUTE, sim.played(), "once idle, it was not");
        assertTrue(sim.clock.isIdle(sim.now, DEFAULT));
    }

    @Test
    void awayForTheShortestBreakIsABreakAndCountsOnce() {
        Sim sim = new Sim(DEFAULT).play(40 * MINUTE).idle(5 * MINUTE + SECOND);
        assertEquals(1, sim.clock.breaksToday(sim.now), "counted while still away");
        assertEquals(0L, sim.sinceBreak());
        sim.idle(20 * MINUTE).play(10 * MINUTE);
        assertEquals(1, sim.clock.breaksToday(sim.now), "a long break is still one break");
        assertEquals(10 * MINUTE, sim.sinceBreak());
        assertEquals(50 * MINUTE, sim.played(), "a break resets the break count, not the day's play");
    }

    @Test
    void theIdleThresholdIsNeverLongerThanTheShortestBreak() {
        Settings settings = new Settings(60, 10, false, 0, 10, 5);
        Sim sim = new Sim(settings).play(20 * MINUTE).idle(6 * MINUTE).play(MINUTE);
        assertEquals(1, sim.clock.breaksToday(sim.now));
        assertEquals(21 * MINUTE, sim.played(), "the five minutes before the break were not play");
    }

    @Test
    void aFrozenGameIsNoPlay() {
        Sim sim = new Sim(DEFAULT).play(MINUTE);
        // A laptop asleep for a minute: one tick, a minute later, with input on waking.
        sim.now += MINUTE;
        sim.clock.tick(sim.now, true, Hold.NONE, DEFAULT);
        assertEquals(MINUTE + BreakClock.MAX_STEP_MS, sim.played());
    }

    // ---- The break reminder -----------------------------------------------------------------

    @Test
    void theBreakReminderComesAfterTheIntervalOfPlay() {
        Sim sim = new Sim(DEFAULT).play(59 * MINUTE);
        assertEquals(0, sim.count(Kind.BREAK));
        sim.play(2 * MINUTE);
        assertEquals(List.of(Kind.BREAK), sim.shown);
        assertEquals(START + 60 * MINUTE, sim.shownAt.get(0));
        assertTrue(sim.clock.isAwaitingAnswer());
    }

    @Test
    void oneReminderAtATimeUntilItIsAnswered() {
        Sim sim = new Sim(DEFAULT).play(90 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK));
    }

    @Test
    void idleTimeDoesNotBringTheReminderCloser() {
        Sim sim = new Sim(DEFAULT).play(50 * MINUTE).idle(4 * MINUTE).play(9 * MINUTE);
        assertEquals(0, sim.count(Kind.BREAK));
        sim.play(2 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK));
    }

    @Test
    void heldDuringARunAndShownOnceItHasBeenQuietForAMoment() {
        Sim sim = new Sim(DEFAULT).play(55 * MINUTE);
        sim.hold = Hold.DUNGEON_RUN;
        sim.play(15 * MINUTE);
        assertEquals(0, sim.count(Kind.BREAK), "never during the run");
        assertEquals(0L, sim.clock.untilBreak(sim.now, DEFAULT), "though it is due");
        assertEquals(Hold.DUNGEON_RUN, sim.clock.hold());

        sim.hold = Hold.NONE;
        long quietFrom = sim.now + SECOND;
        sim.play(BreakClock.SETTLE_MS);
        assertEquals(0, sim.count(Kind.BREAK), "the score and the loot first");
        sim.play(2 * SECOND);
        assertEquals(1, sim.count(Kind.BREAK));
        assertEquals(quietFrom + BreakClock.SETTLE_MS, sim.shownAt.get(0));
    }

    @Test
    void aFightInTheQuietMomentStartsTheWaitOver() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE - 5 * SECOND);
        sim.hold = Hold.COMBAT;
        sim.play(30 * SECOND);
        sim.hold = Hold.NONE;
        sim.play(5 * SECOND);
        sim.hold = Hold.SLAYER_BOSS;
        sim.play(SECOND);
        sim.hold = Hold.NONE;
        sim.play(BreakClock.SETTLE_MS - SECOND);
        assertEquals(0, sim.count(Kind.BREAK));
        sim.play(2 * SECOND);
        assertEquals(1, sim.count(Kind.BREAK));
    }

    @Test
    void theHourIsOnlySettledByTheNextInput() {
        // The last input came just before the hour. While nothing is pressed, the minutes behind it
        // may still turn out idle, so they do not bring the reminder yet.
        Sim sim = new Sim(DEFAULT).play(59 * MINUTE + 59 * SECOND).idle(2 * MINUTE);
        assertEquals(0, sim.count(Kind.BREAK));
        sim.play(SECOND);
        assertEquals(1, sim.count(Kind.BREAK), "back at the keyboard, it comes");
    }

    @Test
    void neverShownToSomeoneWhoIsNotThere() {
        Sim sim = new Sim(DEFAULT).play(55 * MINUTE);
        sim.hold = Hold.DUNGEON_RUN;
        sim.play(6 * MINUTE).idle(20 * SECOND);
        // The run ends while the player has already left the keyboard: no reminder to an empty chair.
        sim.hold = Hold.NONE;
        sim.idle(30 * SECOND);
        assertEquals(0, sim.count(Kind.BREAK));
        sim.play(SECOND);
        assertEquals(1, sim.count(Kind.BREAK), "the moment they are back");
    }

    @Test
    void snoozeBringsItBackAfterTheSnoozeLengthOfPlay() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE + SECOND);
        sim.clock.answered(Answer.SNOOZE, DEFAULT);
        assertFalse(sim.clock.isAwaitingAnswer());
        assertTrue(sim.clock.isSnoozed());
        sim.play(5 * MINUTE).idle(4 * MINUTE).play(4 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK), "idle minutes do not run the snooze down");
        sim.play(2 * MINUTE);
        assertEquals(2, sim.count(Kind.BREAK));
    }

    @Test
    void anUnansweredReminderCountsAsSnoozed() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE + SECOND);
        sim.clock.answered(Answer.IGNORED, DEFAULT);
        sim.play(9 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK));
        sim.play(2 * MINUTE);
        assertEquals(2, sim.count(Kind.BREAK));
    }

    @Test
    void doneStartsTheIntervalOver() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE + SECOND);
        sim.clock.answered(Answer.DONE, DEFAULT);
        assertFalse(sim.clock.isSnoozed());
        sim.play(59 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK));
        sim.play(2 * MINUTE);
        assertEquals(2, sim.count(Kind.BREAK));
        assertEquals(START + 120 * MINUTE + SECOND, sim.shownAt.get(1));
    }

    @Test
    void aRealBreakClearsASnoozeAndStartsAFreshHour() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE + SECOND);
        sim.clock.answered(Answer.SNOOZE, DEFAULT);
        sim.idle(6 * MINUTE);
        assertFalse(sim.clock.isSnoozed());
        sim.play(59 * MINUTE);
        assertEquals(1, sim.count(Kind.BREAK));
        sim.play(2 * MINUTE);
        assertEquals(2, sim.count(Kind.BREAK));
    }

    @Test
    void anAnswerAfterARealBreakChangesNothing() {
        Sim sim = new Sim(DEFAULT).play(60 * MINUTE + SECOND).idle(6 * MINUTE);
        sim.clock.answered(Answer.SNOOZE, DEFAULT);
        assertFalse(sim.clock.isSnoozed());
        assertEquals(60 * MINUTE, sim.clock.untilBreak(sim.now, DEFAULT));
    }

    @Test
    void theBreakReminderCanBeOff() {
        Settings off = new Settings(0, 10, false, 0, 3, 5);
        Sim sim = new Sim(off).play(5 * 60 * MINUTE);
        assertEquals(0, sim.count(Kind.BREAK));
        assertEquals(-1L, sim.clock.untilBreak(sim.now, off));
    }

    // ---- Eyes and water ---------------------------------------------------------------------

    @Test
    void eyeRemindersComeEveryTwentyMinutesOfPlay() {
        Settings eyes = new Settings(0, 10, true, 0, 3, 5);
        Sim sim = new Sim(eyes).play(61 * MINUTE);
        assertEquals(List.of(Kind.EYES, Kind.EYES, Kind.EYES), sim.shown);
        assertEquals(START + 20 * MINUTE, sim.shownAt.get(0));
        assertEquals(START + 40 * MINUTE, sim.shownAt.get(1));
    }

    @Test
    void aBreakReminderRestsTheEyesToo() {
        Settings both = new Settings(60, 10, true, 0, 3, 5);
        Sim sim = new Sim(both).play(61 * MINUTE);
        assertEquals(List.of(Kind.EYES, Kind.EYES, Kind.BREAK), sim.shown,
                "at the hour both are due, and the break comes instead of a third eye reminder");
        sim.clock.answered(Answer.DONE, both);
        sim.play(18 * MINUTE);
        assertEquals(3, sim.shown.size(), "the next eye reminder counts from the break reminder");
        sim.play(2 * MINUTE);
        assertEquals(Kind.EYES, sim.shown.get(3));
    }

    @Test
    void drinkRemindersComeAtTheirOwnInterval() {
        Settings drink = new Settings(0, 10, false, 45, 3, 5);
        Sim sim = new Sim(drink).play(91 * MINUTE);
        assertEquals(List.of(Kind.DRINK, Kind.DRINK), sim.shown);
        assertEquals(START + 45 * MINUTE, sim.shownAt.get(0));
    }

    @Test
    void twoRemindersDueTogetherComeSpacedApart() {
        Settings both = new Settings(0, 10, true, 20, 3, 5);
        Sim sim = new Sim(both).play(25 * MINUTE);
        assertEquals(List.of(Kind.EYES, Kind.DRINK), sim.shown);
        assertEquals(BreakClock.SPACING_MS, sim.shownAt.get(1) - sim.shownAt.get(0));
    }

    @Test
    void aReminderThatIsOffDoesNotCountUpBehindTheScenes() {
        Sim off = new Sim(DEFAULT).play(30 * MINUTE);
        Settings eyes = new Settings(60, 10, true, 30, 3, 5);
        Sim on = new Sim(off.clock, eyes, off.now).play(19 * MINUTE);
        assertEquals(List.of(), on.shown, "switching them on brings nothing for the half hour before");
        on.play(2 * MINUTE);
        assertEquals(List.of(Kind.EYES), on.shown);
    }

    @Test
    void aRealBreakRestartsEveryReminder() {
        Settings all = new Settings(60, 10, true, 30, 3, 5);
        Sim sim = new Sim(all).play(18 * MINUTE).idle(6 * MINUTE).play(18 * MINUTE);
        assertEquals(List.of(), sim.shown);
    }

    // ---- Days and restarts ------------------------------------------------------------------

    @Test
    void aNewDayStartsTheStatisticOver() {
        long lateEvening = at(2026, 12, 15, 23, 30);
        Sim sim = new Sim(BreakClock.fresh(ZONE, lateEvening), DEFAULT, lateEvening).play(20 * MINUTE).idle(6 * MINUTE);
        assertEquals(1, sim.clock.breaksToday(sim.now));
        sim.play(30 * MINUTE);
        assertEquals(at(2026, 12, 16, 0, 26), sim.now);
        assertEquals(26 * MINUTE, sim.played(), "only what was played after midnight");
        assertEquals(0, sim.clock.breaksToday(sim.now));
        assertEquals(30 * MINUTE, sim.sinceBreak(), "the play since the break goes on over midnight");
    }

    @Test
    void aShortRestartCarriesOnWithoutCountingTheTimeAway() {
        Sim before = new Sim(DEFAULT).play(30 * MINUTE);
        BreakClock.Saved saved = BreakReminderStore.parse(BreakReminderStore.toJson(before.clock.save()));
        long back = before.now + 2 * MINUTE;
        Sim after = new Sim(BreakClock.restore(saved, ZONE, back), DEFAULT, back).play(10 * MINUTE);
        assertEquals(40 * MINUTE, after.sinceBreak());
        assertEquals(40 * MINUTE, after.played());
        assertEquals(0, after.clock.breaksToday(after.now));
    }

    @Test
    void aRestartAfterABreakCountsTheBreak() {
        Sim before = new Sim(DEFAULT).play(30 * MINUTE);
        BreakClock.Saved saved = before.clock.save();
        long back = before.now + 15 * MINUTE;
        Sim after = new Sim(BreakClock.restore(saved, ZONE, back), DEFAULT, back).play(MINUTE);
        assertEquals(1, after.clock.breaksToday(after.now));
        assertEquals(MINUTE, after.sinceBreak());
        assertEquals(31 * MINUTE, after.played());
    }

    @Test
    void aBreakCountedBeforeQuittingIsNotCountedAgain() {
        Sim before = new Sim(DEFAULT).play(30 * MINUTE).idle(10 * MINUTE);
        assertEquals(1, before.clock.breaksToday(before.now));
        long back = before.now + 30 * MINUTE;
        Sim after = new Sim(BreakClock.restore(before.clock.save(), ZONE, back), DEFAULT, back).play(MINUTE);
        assertEquals(1, after.clock.breaksToday(after.now));
    }

    @Test
    void aNightAwayIsNoBreakTakenToday() {
        long evening = at(2026, 12, 15, 22, 0);
        Sim before = new Sim(BreakClock.fresh(ZONE, evening), DEFAULT, evening).play(50 * MINUTE);
        long morning = at(2026, 12, 16, 9, 0);
        Sim after = new Sim(BreakClock.restore(before.clock.save(), ZONE, morning), DEFAULT, morning).play(MINUTE);
        assertEquals(0, after.clock.breaksToday(after.now));
        assertEquals(MINUTE, after.played());
        assertEquals(MINUTE, after.sinceBreak(), "still a fresh start for the break reminder");
    }

    @Test
    void aSnoozeSurvivesARestart() {
        Sim before = new Sim(DEFAULT).play(60 * MINUTE + SECOND);
        before.clock.answered(Answer.SNOOZE, DEFAULT);
        long back = before.now + MINUTE;
        Sim after = new Sim(BreakClock.restore(before.clock.save(), ZONE, back), DEFAULT, back);
        assertTrue(after.clock.isSnoozed());
        after.play(9 * MINUTE);
        assertEquals(0, after.count(Kind.BREAK));
        after.play(2 * MINUTE);
        assertEquals(1, after.count(Kind.BREAK));
    }

    @Test
    void restoreTakesNothingOnTrust() {
        BreakClock.Saved bad = new BreakClock.Saved();
        bad.day = "yesterday-ish";
        bad.playedTodayMs = 5 * MINUTE;
        bad.breaksToday = -3;
        bad.sinceBreakMs = -10;
        bad.breakAnchorMs = 99 * MINUTE;
        bad.snoozeUntilMs = -42;
        bad.sinceEyesMs = -1;
        bad.lastInputAt = START + 60 * MINUTE;
        BreakClock clock = BreakClock.restore(bad, ZONE, START);
        assertEquals(0L, clock.playedToday(START, DEFAULT), "a day that does not parse is not today");
        assertEquals(0, clock.breaksToday(START));
        assertEquals(0L, clock.sinceBreak(START, DEFAULT));
        assertFalse(clock.isSnoozed());
        assertEquals(60 * MINUTE, clock.untilBreak(START, DEFAULT), "the anchor cannot lie past the play");
        assertFalse(clock.isIdle(START, DEFAULT), "a last input from the future is taken as now");
    }

    @Test
    void aFreshClockHasNoBreakBehindIt() {
        BreakClock clock = BreakClock.fresh(ZONE, START);
        clock.tick(START + 10 * MINUTE, true, Hold.NONE, DEFAULT);
        assertEquals(0, clock.breaksToday(START + 10 * MINUTE));
        assertNull(clock.tick(START + 10 * MINUTE + SECOND, true, Hold.NONE, DEFAULT));
    }

    @Test
    void savingClearsTheChangedFlag() {
        Sim sim = new Sim(DEFAULT).play(MINUTE);
        assertTrue(sim.clock.hasChanged());
        sim.clock.save();
        assertFalse(sim.clock.hasChanged());
        sim.idle(MINUTE);
        assertFalse(sim.clock.hasChanged(), "nothing settled while no input came");
    }

    // ---- Wording ----------------------------------------------------------------------------

    @Test
    void durationsReadAsMinutesAndHours() {
        assertEquals("0 min", BreakClock.formatMinutes(59 * SECOND));
        assertEquals("45 min", BreakClock.formatMinutes(45 * MINUTE + 30 * SECOND));
        assertEquals("1 h", BreakClock.formatMinutes(60 * MINUTE));
        assertEquals("2 h 5 min", BreakClock.formatMinutes(125 * MINUTE));
        assertEquals("0 min", BreakClock.formatMinutes(-5));
    }

    @Test
    void theStatusSaysWhereTheReminderStands() {
        Sim sim = new Sim(DEFAULT).play(20 * MINUTE);
        assertEquals("Next break in 40 min of play.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        sim.play(39 * MINUTE + 30 * SECOND);
        assertEquals("Next break in 1 min of play.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        sim.hold = Hold.KUUDRA_RUN;
        sim.play(MINUTE);
        assertEquals("A break is due. Waiting until the Kuudra run ends.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        sim.hold = Hold.NONE;
        sim.play(10 * SECOND);
        assertEquals("A break reminder is waiting for your answer.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        sim.clock.answered(Answer.SNOOZE, DEFAULT);
        assertEquals("Snoozed: next reminder in 10 min of play.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        sim.idle(4 * MINUTE);
        assertEquals("Idle: this time does not count as play.", BreakReminderFeature.status(sim.clock, DEFAULT, sim.now));
        Settings off = new Settings(0, 10, true, 0, 3, 5);
        sim.play(MINUTE);
        assertEquals("The break reminder is off.", BreakReminderFeature.status(sim.clock, off, sim.now));
    }
}
