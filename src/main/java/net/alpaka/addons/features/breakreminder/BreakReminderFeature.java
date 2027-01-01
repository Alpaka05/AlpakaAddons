package net.alpaka.addons.features.breakreminder;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.breakreminder.BreakClock.Answer;
import net.alpaka.addons.features.breakreminder.BreakClock.Hold;
import net.alpaka.addons.features.breakreminder.BreakClock.Kind;
import net.alpaka.addons.features.breakreminder.BreakClock.Settings;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionResult;

import java.io.File;
import java.time.ZoneId;
import java.util.List;

/**
 * Break Reminder: a friendly nudge to take a break after a stretch of play, and if wanted a short
 * one to rest the eyes (the 20-20-20 rule) or to drink something. Never in the middle of a run, a
 * boss or a fight: a due reminder waits for the next calm moment.
 *
 * The counting is {@link BreakClock}'s, which this feeds once per tick with the time, whether the
 * player did anything ({@link InputActivity}) and what holds a reminder back ({@link BreakHolds}).
 * A break reminder is one of the mod's notices with two buttons, Done and Snooze: Y and N while
 * no menu is open, a click while one is. Nothing of it leaves the client.
 *
 * Only runs while the feature is on; switched off, it neither counts nor writes anything.
 */
public final class BreakReminderFeature {

    private BreakReminderFeature() {
    }

    /** How long a break reminder stays up at least: long enough to notice it and pick an answer. */
    private static final long BREAK_HOLD_MS = 20_000L;
    /** The eye reminder stays exactly the 20 seconds to look away for; its bar runs them down. */
    private static final long EYES_HOLD_MS = 20_000L;
    /** A drink reminder is read at a glance. */
    private static final long DRINK_MIN_HOLD_MS = 6_000L;

    /** How often a changed clock is written while playing; a break, an answer and leaving write at once. */
    private static final long SAVE_EVERY_MS = 60_000L;

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final InputActivity INPUT = new InputActivity();

    private static BreakClock clock;
    private static File file;
    private static long savedAt;
    /** The break reminder on screen, waiting for Done or Snooze; 0 for none. */
    private static long noticeId;

    public static boolean isEnabled() {
        return AlpakaConfig.instance.breakReminderEnabled;
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick(client));
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && isEnabled()) BreakHolds.onChat(message);
        });
        // A run's end that another mod's chat filter hid still ends the run.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay && isEnabled()) BreakHolds.onChat(message);
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && isEnabled()) BreakHolds.onAttack(System.currentTimeMillis());
            return InteractionResult.PASS;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            saveNow();
            INPUT.reset();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> saveNow());
    }

    /** The settings as the clock reads them, from the config. */
    static Settings settings() {
        AlpakaConfig config = AlpakaConfig.instance;
        return new Settings(config.breakReminderEveryMinutes, config.breakReminderSnoozeMinutes,
                config.breakReminderEyes, config.breakReminderDrinkMinutes,
                config.breakReminderIdleMinutes, config.breakReminderShortestBreakMinutes);
    }

    private static void tick(Minecraft mc) {
        if (!isEnabled()) {
            if (clock != null) stop();
            return;
        }
        long now = System.currentTimeMillis();
        BreakClock clock = clock(now);
        Settings settings = settings();

        boolean input = INPUT.poll(mc);
        BreakHolds.tick(mc, now);
        Kind due = clock.tick(now, input, BreakHolds.current(mc, now), settings);

        // The reminder went without an answer - slid away, or pushed out by other notices.
        if (noticeId != 0L && !AlpakaNotifications.isShowing(noticeId)) {
            noticeId = 0L;
            clock.answered(Answer.IGNORED, settings);
        }
        if (due != null) show(due, clock, settings, now);

        if (clock.hasChanged() && now - savedAt >= SAVE_EVERY_MS) saveNow();
    }

    private static BreakClock clock(long now) {
        if (clock == null) {
            file = BreakReminderStore.file();
            clock = BreakClock.restore(BreakReminderStore.load(file), ZONE, now);
            savedAt = now;
        }
        return clock;
    }

    /** Switched off: the clock is written and let go; switched on again it carries on from the file. */
    private static void stop() {
        saveNow();
        if (noticeId != 0L) AlpakaNotifications.dismiss(noticeId);
        noticeId = 0L;
        clock = null;
        INPUT.reset();
    }

    private static void saveNow() {
        if (clock == null || file == null) return;
        BreakReminderStore.save(file, clock.save());
        savedAt = System.currentTimeMillis();
    }

    private static void show(Kind kind, BreakClock clock, Settings settings, long now) {
        switch (kind) {
            case BREAK -> noticeId = sendBreak(clock.sinceBreak(now, settings), settings, false);
            case EYES -> AlpakaNotifications.send("Rest Your Eyes",
                    "Look at something 20 feet away until the bar runs out.", 0, EYES_HOLD_MS);
            case DRINK -> AlpakaNotifications.send("Time for a Drink", "Have a sip of water.", 0,
                    Math.max(AlpakaNotifications.configuredHoldMs(), DRINK_MIN_HOLD_MS));
        }
        clock.shown(kind, now);
        if (kind == Kind.BREAK) saveNow();
    }

    /**
     * The break reminder's notice: how long the player has been at it, and the two answers. A test
     * from the settings shows the same notice, whose buttons then only take it away.
     */
    private static long sendBreak(long played, Settings settings, boolean test) {
        List<Component> lines = List.of(Component.literal("You've been playing for " + BreakClock.formatMinutes(played) + "."));
        List<AlpakaNotifications.Action> actions = List.of(
                new AlpakaNotifications.Action('y', "Done", () -> answer(Answer.DONE, test), true),
                new AlpakaNotifications.Action('n', "Snooze " + Math.max(1, settings.snoozeMin()) + " min", () -> answer(Answer.SNOOZE, test)));
        return AlpakaNotifications.sendActions("Time for a Break", lines, actions, 0,
                Math.max(AlpakaNotifications.configuredHoldMs(), BREAK_HOLD_MS));
    }

    private static void answer(Answer answer, boolean test) {
        if (test || clock == null) return;
        noticeId = 0L;
        clock.answered(answer, settings());
        saveNow();
    }

    /** Send Test Reminder in the settings: the break reminder as it will look, changing nothing. */
    public static void sendTest() {
        Settings settings = settings();
        long interval = settings.breakEveryMin() > 0 ? settings.breakEveryMs() : 60 * 60_000L;
        long played = clock == null ? interval : Math.max(interval, clock.sinceBreak(System.currentTimeMillis(), settings));
        sendBreak(played, settings, true);
    }

    /**
     * The settings' statistic: today's play and breaks, and where the break reminder stands. Built
     * for each frame it is on screen, which is only while the settings show it.
     */
    public static Component statistic() {
        if (!isEnabled()) {
            return Component.literal("Switch Break Reminder on to count your play time.").withStyle(ChatFormatting.GRAY);
        }
        long now = System.currentTimeMillis();
        BreakClock clock = clock(now);
        Settings settings = settings();
        int breaks = clock.breaksToday(now);
        MutableComponent text = Component.empty()
                .append(value(BreakClock.formatMinutes(clock.playedToday(now, settings))))
                .append(label(" played today, "))
                .append(value(Integer.toString(breaks)))
                .append(label(breaks == 1 ? " break taken" : " breaks taken"))
                .append("\n")
                .append(label(status(clock, settings, now)));
        return text;
    }

    /** Where the break reminder stands, in a short sentence. */
    static String status(BreakClock clock, Settings settings, long now) {
        if (clock.isIdle(now, settings)) return "Idle: this time does not count as play.";
        long left = clock.untilBreak(now, settings);
        if (left < 0L) return "The break reminder is off.";
        if (clock.isAwaitingAnswer()) return "A break reminder is waiting for your answer.";
        if (left == 0L) {
            Hold hold = clock.hold();
            return hold == Hold.NONE ? "A break is due: " + Hold.NONE.waiting.toLowerCase(java.util.Locale.ROOT) + "."
                    : "A break is due. " + hold.waiting + ".";
        }
        // Rounded up, so the last minute reads "1 min" rather than "0 min".
        String in = BreakClock.formatMinutes(left + 59_999L);
        return clock.isSnoozed() ? "Snoozed: next reminder in " + in + " of play." : "Next break in " + in + " of play.";
    }

    private static Component value(String text) {
        return Component.literal(text).withStyle(ChatFormatting.WHITE);
    }

    private static Component label(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }
}
