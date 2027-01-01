package net.alpaka.addons.features.slayer;

import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.config.AlpakaStats;
import net.alpaka.addons.features.sound.CustomSoundFeature;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.ChatFormatting;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Locale;

public class SlayerDropTracker {

    /**
     * A slayer boss was killed. Neither message names the slayer, which is why the type comes from
     * {@link SlayerQuestDetector} instead.
     *
     * Hypixel sends both {@code "  SLAYER QUEST COMPLETE!"} and {@code "  NICE! SLAYER BOSS SLAIN!"};
     * either is accepted since the kill is debounced anyway. Both were confirmed against SkyHanni's
     * captured-message tests rather than guessed.
     */
    private static final Pattern QUEST_COMPLETE_PATTERN =
            Pattern.compile("^\\s*(?:SLAYER QUEST COMPLETE!|NICE! SLAYER BOSS SLAIN!)\\s*$");

    /**
     * The slayer boss spawned inside a cocoon, {@code "  YOU COCOONED YOUR SLAYER BOSS"} once color
     * codes are stripped. Taken from SkyHanni's SlayerApi pattern.
     */
    private static final Pattern BOSS_COCOONED_PATTERN =
            Pattern.compile("^\\s*YOU COCOONED YOUR SLAYER BOSS\\s*$");

    /**
     * Hypixel's wording since December 2026: {@code "CAUGHT! You cocooned a Kindleheart Demon!"}.
     * That one is a miniboss; the line for a boss is not confirmed yet, so this only counts when the
     * name is a slayer boss's own (see {@link #cocoonedBoss}), never a miniboss's.
     */
    private static final Pattern CAUGHT_COCOON_PATTERN =
            Pattern.compile("^\\s*CAUGHT! You cocooned (?:an? |the |your )?(?<name>.+?)!\\s*$");

    /** The tier numeral after a boss name, e.g. the " IV" of "Inferno Demonlord IV". */
    private static final Pattern BOSS_TIER_SUFFIX = Pattern.compile("\\s+[IVX]+$");

    /**
     * A rare drop. Hypixel's slayer drops put the item in parentheses and use <em>two</em> spaces
     * after "DROP!" - e.g. {@code "VERY RARE DROP!  (High Class Archfiend Dice) +305% ✯ Magic Find"}
     * once color codes are stripped. The previous pattern required exactly one space and no leading
     * whitespace, so it never matched a single real drop.
     */
    private static final Pattern DROP_PATTERN = Pattern.compile(
            "^\\s*(?:UNCOMMON|RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS) DROP!\\s+\\((?<item>[^)]+)\\).*");

    /** Leading noise on a drop's item name, e.g. "3x " or the rune "◆ " marker. */
    private static final Pattern DROP_ITEM_PREFIX = Pattern.compile("^(?:\\d+x\\s+)?(?:◆\\s*)?");

    /**
     * The RNG meter reading Hypixel prints after every slayer boss kill, e.g.
     * {@code "RNG Meter - 69,300 Stored XP"} once color codes are stripped.
     *
     * This is the only message that states a slayer XP figure, and the step between two consecutive
     * readings is the XP that kill awarded - two captured back to back read 69,300 then 69,850. It
     * only arrives when the player has an RNG meter set for the slayer, which is why
     * {@link SlayerSessionTracker} keeps a per-tier fallback.
     */
    private static final Pattern RNG_METER_PATTERN =
            Pattern.compile("^\\s*RNG Meter\\s*-\\s*(?<xp>[\\d,]+)\\s+Stored XP\\s*$");

    /**
     * Hypixel's line when a quest ends because the player died.
     *
     * Arrives <em>after</em> the sidebar has already dropped the quest, so this used to be too late
     * to stop the vanishing quest being counted as a kill - watching the client's own player die was
     * meant to catch it first, and did not. Since {@link SlayerQuestDetector} holds an inferred kill
     * back for a moment, this line is early enough to be the reliable signal rather than a spare one.
     */
    private static final Pattern QUEST_FAILED_PATTERN =
            Pattern.compile("^\\s*SLAYER QUEST FAILED!\\s*$");

    /**
     * Hypixel's own wording when a slayer quest is dropped, from a captured log.
     *
     * Anchored on the whole line rather than searched for: "cancelled" alone also appears in
     * unrelated messages such as "Ragnarock was cancelled due to taking damage!", which has nothing
     * to do with the slayer quest.
     */
    private static final Pattern QUEST_CANCELLED_PATTERN =
            Pattern.compile("^\\s*Your Slayer Quest has been cancelled!\\s*$");

    /**
     * Hypixel's death announcement, e.g. {@code " ☠ You were killed by Inferno Demonlord."} once
     * color codes are stripped.
     *
     * A second net for the player dying, because the first one - watching the client's own player go
     * to zero health - was seen to miss it: a boss killed the player and the mod still counted a
     * kill, announced a time and wrote it as a personal best. Hypixel does not put the player
     * through a normal death in Skyblock, so the health it syncs is not a reliable signal.
     *
     * Shape and samples taken from SkyHanni's {@code PlayerDeathManager}, whose pattern is
     * {@code " ☠ (?<name>\w+) (?<reason>.+)"} with captured tests including {@code " ☠ You fell into
     * the void."} and {@code " ☠ ZeroHazel was killed by Ashfang."}. That second sample is why the
     * name has to be checked: the same line announces other players' deaths, and one of those must
     * not void our quest.
     */
    private static final Pattern PLAYER_DEATH_PATTERN =
            Pattern.compile("^\\s*☠\\s+(?<name>\\w+)\\s+.+$");

    private static final Pattern SERVER_DROP_PATTERN = Pattern.compile("^\\s*(?:UNCOMMON|RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|PET) DROP!.*");

    /**
     * Every legacy formatting code, not just the standard set - Hypixel uses codes outside it as
     * padding. See {@link net.alpaka.addons.utils.SkyblockUtils#cleanColor}.
     */
    private static final Pattern COLOR_PATTERN = Pattern.compile("§.");

    /** Ignore a second completion message this soon after one was counted. */
    private static final long KILL_DEBOUNCE_MS = 2000L;

    /**
     * Ticks to hold a drop before reporting it. The drop message arrives just before the quest
     * completion, so waiting lets the kill be counted first and keeps "took N bosses" off by none.
     */
    private static final int DROP_DELAY_TICKS = 30;

    private static long lastKillCountedAtMs = 0L;
    private static int tickCounter = 0;
    private static final java.util.List<PendingDrop> PENDING_DROPS = new java.util.ArrayList<>();

    /** A drop waiting for its boss kill to be counted. */
    private record PendingDrop(String item, Component message, SlayerType type, int dueTick) {}

    /**
     * How long a queued drop line stays eligible to be hidden from the chat log.
     *
     * The display call follows the receive event within the same tick, so this only has to cover
     * that hop. Expiring at all matters because a message another mod swallows never reaches the
     * chat log, and a stale entry would otherwise hide the next identical drop instead.
     */
    private static final long HIDE_WINDOW_MS = 2000L;

    /** One drop line the tracker has taken over announcing, keyed by its color-stripped text. */
    private record PendingHide(String text, long expiresAtMs) {}

    private static final java.util.List<PendingHide> PENDING_HIDES = new java.util.ArrayList<>();

    /**
     * Whether this chat line is a drop the tracker is about to report itself.
     *
     * Deliberately not a pattern test. Matching "RARE DROP!" outright would also swallow drops from
     * fishing, mining and dungeons, which the tracker never echoes - the line would simply vanish.
     * Instead only the exact lines queued in {@link #onChat} are hidden, so what disappears is
     * always replaced by the tracker's own message.
     *
     * Consumes the entry it matches, so two identical drops in a row each hide exactly once.
     *
     * Must be called from the chat GUI rather than from a receive event: cancelling a message
     * before the events have run would take the tracker's own input away with it.
     */
    public static boolean shouldHideDropMessage(Component component) {
        if (PENDING_HIDES.isEmpty()) return false;
        if (!AlpakaConfig.instance.slayerDropTrackerEnabled) return false;
        if (!AlpakaConfig.instance.hideHypixelDropMessage) return false;

        String text = cleanColor(component.getString());
        long now = System.currentTimeMillis();

        boolean hide = false;
        java.util.Iterator<PendingHide> iterator = PENDING_HIDES.iterator();
        while (iterator.hasNext()) {
            PendingHide pending = iterator.next();
            if (now > pending.expiresAtMs()) {
                iterator.remove();
            } else if (!hide && pending.text().equals(text)) {
                iterator.remove();
                hide = true;
            }
        }
        return hide;
    }

    public static void registerEvents() {
        // No isOnSkyblock() gate here on purpose. That check requires the sidebar *title* to contain
        // "skyblock", but Hypixel renames it during events (it reads "BLAZE SIMULATOR" during one),
        // which silently switched off all slayer tracking. The patterns below are specific enough to
        // stand on their own, and a drop is only ever recorded once a slayer quest has been read off
        // the sidebar.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            onChat(message, false);
        });

        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            onChat(message, false);
        });

        // Lines another mod's chat filter hides - SkyHanni and Skyblocker both hide kill and drop
        // lines on request - arrive only through these. They still count; they just never reach
        // the chat, so nothing is queued to be hidden for them.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (overlay) return;
            onChat(message, true);
        });

        ClientReceiveMessageEvents.CHAT_CANCELED.register((message, signedMessage, sender, params, receptionTimestamp) -> {
            onChat(message, true);
        });

        // Drives the deferred drop reporting, and keeps the sidebar read warm so a boss type is
        // already known by the time the kill message lands.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            long perf = net.alpaka.addons.utils.AlpakaPerf.begin(net.alpaka.addons.utils.AlpakaPerf.Section.SLAYER_TICK);
            try {
                tick();
            } finally {
                net.alpaka.addons.utils.AlpakaPerf.end(net.alpaka.addons.utils.AlpakaPerf.Section.SLAYER_TICK, perf);
            }
        });
    }

    /** Runs every client tick; see registerEvents. */
    private static void tick() {
        tickCounter++;
        SlayerQuestDetector.INSTANCE.refresh();
        SlayerSessionTracker.INSTANCE.tick();
        SlayerTimer.INSTANCE.tick();
        net.alpaka.addons.utils.HypixelMayor.INSTANCE.tick();
        SlayerMenuXpReader.INSTANCE.tick();

        takeKill();

        // A boss spawning, as the sidebar reports it. Hypixel's chat line for it ("SLAYER BOSS! The
        // Inferno Demonlord IV spawned!", since December 2026) is not used: the sidebar already
        // covers every spawn, and two sources would need matching up to not count one twice.
        SlayerType spawned = SlayerQuestDetector.INSTANCE.consumeSpawn();
        if (spawned != null) {
            boolean verified = SlayerQuestDetector.INSTANCE.getSpawnVerified();
            SlayerSessionTracker.INSTANCE.onBossSpawned(spawned, verified);
            SlayerTimer.INSTANCE.onBossSpawned(spawned, SlayerQuestDetector.INSTANCE.getTier(), verified);
        }
        if (spawned != null && AlpakaConfig.instance.customSoundsEnabled) {
            CustomSoundFeature.playBossSpawnSound();
        }

        flushPendingDrops(false);
        SlayerKillLog.INSTANCE.tick();
    }

    /**
     * Counts the kill that is ready and reports every drop still held, now rather than in a moment.
     * Called before the profile or the server changes and before the game closes: both would
     * otherwise be filed under the next profile, or be lost.
     */
    public static void settle() {
        takeKill();
        flushPendingDrops(true);
    }

    private static void takeKill() {
        // Primary kill signal: the sidebar leaving the boss fight. Chat is unreliable here.
        SlayerType killed = SlayerQuestDetector.INSTANCE.consumeKill();
        if (killed != null) {
            long killedAtMs = SlayerQuestDetector.INSTANCE.getKillDetectedAtMs();
            countKill(killed);
            boolean timed = SlayerQuestDetector.INSTANCE.getKillTimed();
            long xp = SlayerSessionTracker.INSTANCE.onBossKilled(killed, killedAtMs, timed);
            SlayerTimer.INSTANCE.onBossKilled(killed, killedAtMs, timed, SlayerQuestDetector.INSTANCE.getKillStated());
            net.alpaka.addons.features.sessionrecap.SessionRecorder.onSlayerKill(killed, SlayerQuestDetector.INSTANCE.getLastSeenTier());
            // Last, so the timer's fight time and the session's XP for this boss are settled.
            SlayerKillLog.INSTANCE.onBossKilled(killed, killedAtMs, xp);
        }
    }

    public static boolean isInRift() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        Scoreboard scoreboard = mc.level.getScoreboard();
        Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective != null) {
            String displayName = cleanColor(objective.getDisplayName().getString()).toLowerCase(Locale.ROOT);
            return displayName.contains("rift");
        }
        return false;
    }

    public static String cleanColor(String text) {
        if (text == null) return "";
        // Runs on every chat line; one without a code needs no matcher.
        return text.indexOf('§') < 0 ? text : COLOR_PATTERN.matcher(text).replaceAll("");
    }

    private static Component getDropComponent(Component component, String text) {
        Component matched = findComponent(component, text);
        return matched != null ? matched : Component.literal(text);
    }

    private static Component findComponent(Component component, String text) {
        if (!component.getString().contains(text)) {
            return null;
        }
        for (Component sibling : component.getSiblings()) {
            Component found = findComponent(sibling, text);
            if (found != null) {
                return found;
            }
        }
        return component;
    }

    public static void sendModMessage(Component message) {
        AlpakaPrefix.send(message);
    }

    public static void sendModMessage(String message) {
        sendModMessage(Component.literal(message));
    }

    /**
     * One chat line. {@code hiddenByOtherMod} is true for a line another mod's filter cancelled: it
     * is tracked like any other, but never reaches the chat, so it is not queued to be hidden.
     */
    public static void onChat(Component message, boolean hiddenByOtherMod) {
        String string = cleanColor(message.getString());

        // Ahead of the drop tracker's own switch, because these say a quest ended *without* a kill
        // and the boss timer is a separate feature that would otherwise count a phantom one. The
        // tracker being off used to disable these nets along with everything else in this method.
        if (handleQuestVoided(string)) return;

        // Also ahead of the tracker's switch: the cocoon alert is its own feature.
        if (BOSS_COCOONED_PATTERN.matcher(string).matches()) {
            SlayerTimer.INSTANCE.onBossCocooned(SlayerQuestDetector.INSTANCE.currentOrRecent());
            return;
        }
        SlayerType cocooned = cocoonedBoss(string);
        if (cocooned != null) {
            SlayerTimer.INSTANCE.onBossCocooned(cocooned);
            return;
        }

        // Also ahead of the tracker's switch: the boss timer and the session read kills from the
        // detector too, and this line is what lets a kill count as stated rather than inferred.
        if (QUEST_COMPLETE_PATTERN.matcher(string).matches()) {
            SlayerQuestDetector.INSTANCE.onChatKill(SlayerQuestDetector.INSTANCE.currentOrRecent());
            return;
        }

        // Also ahead of the tracker's switch: the slayer log has no switch of its own.
        Matcher loggedDrop = DROP_PATTERN.matcher(string);
        boolean isDrop = loggedDrop.matches();
        // Only with a quest up: a drop claimed for a boss has to come from a slayer being run, and
        // the Rift's ordinary mobs drop rare items too. In the Rift a quest can only be the Vampire.
        SlayerType dropBoss = null;
        if (isDrop) {
            dropBoss = SlayerQuestDetector.INSTANCE.currentOrRecent();
            if (dropBoss != null && isInRift()) dropBoss = SlayerType.VAMPIRE;
            if (dropBoss != null) SlayerKillLog.INSTANCE.onDrop(dropBoss, loggedDrop.group("item"), string);
        }

        if (!AlpakaConfig.instance.slayerDropTrackerEnabled) return;

        if (AlpakaConfig.instance.customSoundsEnabled && SERVER_DROP_PATTERN.matcher(string).matches()) {
            String lower = string.toLowerCase(Locale.ROOT);
            if (lower.contains("insane drop!") || lower.contains("crazy rare drop!") || lower.contains("judgement core") || lower.contains("warden heart") || lower.contains("archfiend dice")) {
                CustomSoundFeature.playInsaneDropSound();
            } else if (lower.contains("rare drop!") || lower.contains("very rare drop!")) {
                CustomSoundFeature.playRareDropSound();
            }
        }

        // The RNG meter line is still swallowed here so it does not fall through to the drop and
        // party handling below, but nothing reads its figure any more. Session XP used to be the
        // step between two readings; that step is the meter's gain, which an unlockable 10% boost
        // inflates, so it only ever matched players who had the boost. See xpForTier.
        if (RNG_METER_PATTERN.matcher(string).matches()) return;

        // Check drop message, with the match already made for the slayer log above.
        Matcher dropMatcher = loggedDrop;
        if (isDrop) {
            SlayerType activeBoss = dropBoss;
            if (activeBoss == null) {
                // Not on a slayer - this was a drop from farming, mining, a dungeon, etc.
                return;
            }

            String drop = DROP_ITEM_PREFIX.matcher(dropMatcher.group("item").trim()).replaceFirst("").trim();
            if (drop.isEmpty()) return;

            // Held briefly so the kill lands first; see DROP_DELAY_TICKS.
            PENDING_DROPS.add(new PendingDrop(drop, message, activeBoss, tickCounter + DROP_DELAY_TICKS));

            // Marked here rather than in the chat GUI: this is the point at which the tracker
            // commits to announcing this drop, and so the point at which Hypixel's own line becomes
            // a duplicate rather than the only report of it.
            if (AlpakaConfig.instance.hideHypixelDropMessage && !hiddenByOtherMod) {
                PENDING_HIDES.add(new PendingHide(string, System.currentTimeMillis() + HIDE_WINDOW_MS));
            }
            return;
        }
    }

    /** Whether {@code plain} says the player's slayer boss was cocooned, in either wording. */
    static boolean isBossCocooned(String plain) {
        return BOSS_COCOONED_PATTERN.matcher(plain).matches() || cocoonedBoss(plain) != null;
    }

    /**
     * The slayer whose boss a {@code "CAUGHT! You cocooned ..."} line names, or null. The name has to
     * be a boss name exactly, with or without its tier: a miniboss such as "Kindleheart Demon" shares
     * the line but is no boss, and must not raise the boss alert.
     */
    static SlayerType cocoonedBoss(String plain) {
        if (plain == null || !plain.contains("CAUGHT!")) return null;
        Matcher m = CAUGHT_COCOON_PATTERN.matcher(plain);
        if (!m.matches()) return null;
        String name = BOSS_TIER_SUFFIX.matcher(m.group("name").trim()).replaceFirst("");
        for (SlayerType type : SlayerType.values()) {
            for (String boss : type.bossNames) {
                if (boss.equals(name)) return type;
            }
        }
        return null;
    }

    /**
     * Tells the detector a quest ended without the boss dying. True when this line was one of those.
     *
     * A cancelled or failed quest leaves the sidebar looking exactly like a completed one, so the
     * detector has to be told which of the two happened - otherwise ending a quest any other way is
     * counted as a boss killed, complete with an announced time and a personal best.
     *
     * All three of these arrive <em>after</em> the sidebar has already dropped the quest, which is
     * why {@link SlayerQuestDetector} holds an inferred kill back for a moment instead of acting on
     * it at once. Without that hold, none of these could ever arrive in time to veto anything.
     */
    private static boolean handleQuestVoided(String message) {
        if (QUEST_CANCELLED_PATTERN.matcher(message).matches()
                || QUEST_FAILED_PATTERN.matcher(message).matches()) {
            SlayerQuestDetector.INSTANCE.onQuestVoided();
            return true;
        }

        Matcher death = PLAYER_DEATH_PATTERN.matcher(message);
        if (death.matches() && namesLocalPlayer(death.group("name"))
                && SlayerQuestDetector.INSTANCE.getDeathCanVoidQuest()) {
            SlayerQuestDetector.INSTANCE.onQuestVoided();
            return true;
        }
        return false;
    }

    /**
     * Whether a name out of a death line refers to this client's own player.
     *
     * Hypixel writes "You" for the local player, but the very same line announces other players'
     * deaths by name - voiding our quest for one of those would throw away a real kill.
     */
    private static boolean namesLocalPlayer(String name) {
        if ("You".equals(name)) return true;
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && name.equals(mc.player.getGameProfile().name());
    }

    /**
     * Records one boss kill, debounced so the sidebar and chat signals cannot both count it.
     */
    private static void countKill(SlayerType type) {
        if (!AlpakaConfig.instance.slayerDropTrackerEnabled) return;

        long now = System.currentTimeMillis();
        if (now - lastKillCountedAtMs < KILL_DEBOUNCE_MS) return;
        lastKillCountedAtMs = now;

        AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(type);
        if (data == null) {
            data = new AlpakaConfig.SlayerData();
            AlpakaStats.slayerBossMap().put(type, data);
        }
        data.kills++;
        AlpakaStats.markDirty();
    }

    /** Reports drops whose hold-off has elapsed, or with {@code all} every one. Called once per client tick. */
    private static void flushPendingDrops(boolean all) {
        if (PENDING_DROPS.isEmpty()) return;

        java.util.Iterator<PendingDrop> iterator = PENDING_DROPS.iterator();
        boolean changed = false;

        while (iterator.hasNext()) {
            PendingDrop pending = iterator.next();
            if (!all && tickCounter < pending.dueTick()) continue;
            iterator.remove();

            if (!AlpakaConfig.instance.slayerDropTrackerEnabled) continue;

            AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(pending.type());
            if (data == null) {
                data = new AlpakaConfig.SlayerData();
                AlpakaStats.slayerBossMap().put(pending.type(), data);
            }

            int currentKills = data.kills;
            Integer lastDropped = data.drops.get(pending.item());
            data.drops.put(pending.item(), currentKills);
            changed = true;

            Component dropComponent = getDropComponent(pending.message(), pending.item());
            MutableComponent feedback;
            if (lastDropped == null) {
                feedback = Component.literal("First ").withStyle(ChatFormatting.GRAY).append(dropComponent)
                        .append(Component.literal(" - at " + currentKills + " " + pending.type().display + (currentKills != 1 ? " kills" : " kill")));
            } else {
                int sinceLast = currentKills - lastDropped;
                feedback = Component.literal("Dropped ").withStyle(ChatFormatting.GRAY).append(dropComponent)
                        .append(Component.literal(" after "))
                        .append(Component.literal(String.valueOf(sinceLast)).withStyle(ChatFormatting.GREEN))
                        .append(Component.literal(" boss" + (sinceLast != 1 ? "es" : "")));
            }
            if (AlpakaConfig.instance.slayerRngDropGuildChatEnabled && isHeadlineDrop(pending.type(), pending.item())) {
                Component source = AlpakaConfig.instance.slayerShareMessage == SHARE_HYPIXEL_LINE
                        ? pending.message() : feedback;
                String shared = cleanColor(source.getString()).trim();
                sendModMessage(feedback);
                // Its own line: the drop line alone already fills most of the chat's width.
                sendModMessage(shareButtons(shared));
                continue;
            }
            sendModMessage(feedback);
        }

        if (changed) AlpakaStats.markDirty();
    }

    /**
     * Whether a drop is its slayer's headline RNG drop - the one the slayer HUD counts a dry streak
     * against, High Class Archfiend Dice for Inferno and so on. See {@link SlayerType#rngDropItem}.
     */
    private static boolean isHeadlineDrop(SlayerType type, String item) {
        return type.rngDropItem != null && type.rngDropItem.equalsIgnoreCase(item);
    }

    /** The drop line the share buttons post, by {@link AlpakaConfig#slayerShareMessage}. */
    public static final String[] SHARE_MESSAGE_NAMES = {"Tracker Line", "Hypixel's Line"};
    private static final int SHARE_HYPIXEL_LINE = 1;

    /** Hypixel's chat limit is 256; the drop line is far shorter, this only guards against surprises. */
    private static final int SHARE_MESSAGE_MAX_LENGTH = 250;

    /**
     * A button that puts "/&lt;channel&gt; &lt;text&gt;" into the player's chat box.
     *
     * Suggest rather than run: the click only fills the input, and nothing reaches the server until
     * the player reads it and presses Enter. The mod never posts to a channel by itself - it used to,
     * for the guild drop announcement and a "!since" party reply, and both broke the rule that every
     * message needs a direct action from the player.
     */
    /** "Share: [Guild] [Party]" - a grey label, then one button per channel in its chat's color. */
    private static MutableComponent shareButtons(String text) {
        return Component.literal("Share: ").withStyle(ChatFormatting.GRAY)
                .append(shareButton("[Guild]", ChatFormatting.GREEN, "gc", text))
                .append(Component.literal(" "))
                .append(shareButton("[Party]", ChatFormatting.BLUE, "pc", text));
    }

    private static Component shareButton(String label, ChatFormatting color, String channel, String text) {
        String trimmed = text.length() > SHARE_MESSAGE_MAX_LENGTH ? text.substring(0, SHARE_MESSAGE_MAX_LENGTH) : text;
        String command = "/" + channel + " " + trimmed;
        return Component.literal(label).withStyle(style -> style
                .withColor(color)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent.SuggestCommand(command))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(
                        Component.literal("Puts this in your chat box. Press Enter to send it.\n")
                                .append(Component.literal(command).withStyle(ChatFormatting.GRAY)))));
    }

    /** One recorded drop and how many bosses ago it came, for /alpakaslayer since. */
    private record SinceAnswer(String item, int bossesSince) {
        String text() {
            return "Bosses since last " + item + ": " + bossesSince;
        }
    }

    /**
     * The first recorded drop whose name matches, ignoring case. Slayers are searched in their
     * declared order, so an item recorded under two of them always answers the same way.
     */
    private static SinceAnswer findSince(String query) {
        String wanted = query.trim();
        if (wanted.isEmpty()) return null;
        for (SlayerType type : SlayerType.values()) {
            AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(type);
            if (data == null || data.drops == null) continue;
            for (Map.Entry<String, Integer> drop : data.drops.entrySet()) {
                if (drop.getKey().equalsIgnoreCase(wanted)) {
                    return new SinceAnswer(drop.getKey(), data.kills - drop.getValue());
                }
            }
        }
        return null;
    }

    /** Dev tour only: a headline drop line and a since line, to see the share buttons in the chat. */
    public static void devShareSample() {
        String drop = "Dropped High Class Archfiend Dice after 412 bosses";
        sendModMessage(Component.literal("Dropped ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("High Class Archfiend Dice").withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(" after ").append(Component.literal("412").withStyle(ChatFormatting.GREEN))
                .append(" bosses"));
        sendModMessage(shareButtons(drop));
        sendModMessage(Component.literal("§fBosses since last Warden Heart: 87  ").append(shareButtons("Bosses since last Warden Heart: 87")));
    }

    /** /alpakaslayer since &lt;item&gt;: the player's own count, with buttons to share it. */
    public static void printSince(String query) {
        SinceAnswer answer = findSince(query);
        if (answer == null) {
            sendModMessage("§7No §f" + query.trim() + "§7 drop recorded yet. §8/alpakaslayer <slayer> lists every recorded drop.");
            return;
        }
        sendModMessage(Component.literal("§f" + answer.text() + "  ").append(shareButtons(answer.text())));
    }

    /**
     * Sends a multi-line overview as one chat message: "[Alpaka]" and the title on the first line,
     * the rest below it without a prefix. A prefix on every line drowned out the content, and one
     * message keeps the block together in the chat history.
     */
    private static void sendModBlock(String title, java.util.List<String> lines) {
        MutableComponent block = Component.literal(title);
        for (String line : lines) {
            block.append("\n").append(Component.literal(line));
        }
        sendModMessage(block);
    }

    public static void printKills(LocalPlayer player) {
        if (player == null) return;
        java.util.List<String> lines = new java.util.ArrayList<>();

        lines.add("§6Kills");
        for (SlayerType type : SlayerType.values()) {
            AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(type);
            if (type == SlayerType.GUARDIAN && (data == null || data.kills == 0)) {
                continue;
            }
            int kills = data != null ? data.kills : 0;
            lines.add("  §e" + type.display + ": §a" + kills + " §7kill" + (kills != 1 ? "s" : ""));
        }

        lines.add("§6Personal Bests");
        boolean anyBest = false;
        for (SlayerType type : SlayerType.values()) {
            for (kotlin.Pair<Integer, Long> best : SlayerTimer.INSTANCE.personalBests(type)) {
                anyBest = true;
                lines.add("  §e" + SlayerTimer.bossLabel(type, best.getFirst()) + ": §a"
                        + SlayerTimer.INSTANCE.format(best.getSecond()));
            }
        }
        if (!anyBest) {
            lines.add("  §8No boss timed yet.");
        }

        // Only each slayer's headline RNG drop, the one worth counting a dry streak against - the
        // same line the slayer HUD shows. The full history is a lot of lines for something that is
        // usually read to answer "how dry am I", so it moved behind /alpakaslayer <slayer>.
        lines.add("§6RNG Drops");
        boolean anyDrop = false;
        for (SlayerType type : SlayerType.values()) {
            String item = type.rngDropItem;
            if (item == null) continue;

            AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(type);
            if (data == null || data.kills == 0) continue;
            anyDrop = true;

            Integer since = SlayerRngDropTracker.INSTANCE.bossesSince(type);
            if (since == null) {
                lines.add("  §e" + type.display + "§7: " + item + " §8- §cnever §7in " + data.kills + " boss" + (data.kills != 1 ? "es" : ""));
            } else {
                lines.add("  §e" + type.display + "§7: " + item + " §8- §a" + since + " §7boss"
                        + (since != 1 ? "es" : "") + " ago");
            }
        }
        if (!anyDrop) {
            lines.add("  §8Nothing recorded yet.");
        }
        lines.add("§8Use /alpakaslayer <slayer> for every drop of one slayer.");
        sendModBlock("§6§lSlayer Stats", lines);
    }

    /**
     * Every drop recorded for one slayer, most recent first.
     *
     * Listed from what has actually been recorded rather than from a fixed list of names: the old
     * hard-coded list only matched on exact spelling, so a tracked "Archfiend Dice" was reported as
     * "never" simply because the list asked for "High class archfiend dice".
     */
    public static void printDropsFor(LocalPlayer player, SlayerType type) {
        if (player == null) return;
        java.util.List<String> lines = new java.util.ArrayList<>();

        AlpakaConfig.SlayerData data = AlpakaStats.slayerBossMap().get(type);
        int kills = data != null ? data.kills : 0;
        lines.add("  §7" + kills + " boss" + (kills != 1 ? "es" : "") + " killed");

        for (kotlin.Pair<Integer, Long> best : SlayerTimer.INSTANCE.personalBests(type)) {
            lines.add("  §7Personal best, " + SlayerTimer.bossLabel(type, best.getFirst()) + ": §a"
                    + SlayerTimer.INSTANCE.format(best.getSecond()));
        }

        if (data == null || data.drops == null || data.drops.isEmpty()) {
            lines.add("  §8Nothing recorded yet.");
        } else {
            data.drops.entrySet().stream()
                    .sorted(java.util.Map.Entry.comparingByValue(java.util.Comparator.reverseOrder()))
                    .forEach(entry -> {
                        int sinceLast = data.kills - entry.getValue();
                        lines.add("  §f" + entry.getKey() + " §8- §a" + sinceLast + " §7boss"
                                + (sinceLast != 1 ? "es" : "") + " ago");
                    });
        }
        sendModBlock("§6§l" + type.display + " Drops", lines);
    }
}