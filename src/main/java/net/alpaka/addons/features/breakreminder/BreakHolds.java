package net.alpaka.addons.features.breakreminder;

import net.alpaka.addons.features.breakreminder.BreakClock.Hold;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.alpaka.addons.features.slayer.SlayerQuestDetector;
import net.alpaka.addons.utils.DungeonState;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import java.util.regex.Pattern;

/**
 * What speaks against a reminder right now: a run, a boss, the Rift, a fight, or simply that
 * nobody could see it.
 *
 * Most of it is what the mod already knows: {@link DungeonState} for a Catacombs run,
 * {@link SlayerQuestDetector} for a slayer boss that is up, the sidebar for the Rift. Two things are
 * read here on their own. A run's end: a dungeon run is over once Hypixel prints its summary, and a
 * Kuudra run once Kuudra is down, even though the player stays in that world for the loot; the
 * reminder is welcome there, before the next run starts. And a fight anywhere else: hitting a mob or
 * being hurt keeps reminders back for a little while.
 */
final class BreakHolds {

    private BreakHolds() {
    }

    /**
     * The title line of the summary Hypixel prints when a dungeon run ends, centred with spaces:
     * {@code "                         The Catacombs - Floor V"}, {@code "Master Mode The Catacombs - Floor VII"},
     * {@code "The Catacombs - Entrance"}. Matched as the whole line (the centring spaces are gone
     * once the line is cleaned), so a player's chat or a friend list naming the floor never ends a run.
     */
    private static final Pattern DUNGEON_END = Pattern.compile(
            "^\\s*(?:Master Mode )?The Catacombs - (?:Floor [IVX]{1,4}|Entrance)\\s*$");
    /** The same summary's second heading, {@code "> EXTRA STATS <"}, in case the title line was missed. */
    private static final Pattern DUNGEON_EXTRA_STATS = Pattern.compile("^\\s*> EXTRA STATS <\\s*$");
    /** Hypixel's line when Kuudra is defeated. */
    private static final Pattern KUUDRA_DOWN = Pattern.compile("^\\s*KUUDRA DOWN!\\s*$");
    /** The sidebar's zone line inside a Kuudra run: {@code "⏣ Kuudra's Hollow (T5)"}. */
    private static final Pattern KUUDRA_ZONE = Pattern.compile("Kuudra.?s Hollow");

    /** How long hitting something or being hurt keeps reminders back. */
    static final long COMBAT_MS = 15_000L;

    /** How often the sidebar is read for Kuudra; it only changes with the world. */
    private static final int SIDEBAR_REFRESH_TICKS = 20;

    private static Object level;
    private static boolean dungeonRunEnded;
    private static boolean inKuudra;
    private static boolean kuudraRunEnded;
    private static long lastCombatAt = Long.MIN_VALUE / 2;
    private static float lastHealth = Float.NaN;
    private static int ticks;

    /** Whether a cleaned chat line ends the dungeon run the player is in. */
    static boolean endsDungeonRun(String line) {
        return DUNGEON_END.matcher(line).matches() || DUNGEON_EXTRA_STATS.matcher(line).matches();
    }

    /** Whether a cleaned chat line ends the Kuudra run the player is in. */
    static boolean endsKuudraRun(String line) {
        return KUUDRA_DOWN.matcher(line).matches();
    }

    /** Whether a cleaned sidebar line says the player is inside a Kuudra run. */
    static boolean isKuudraZone(String line) {
        return KUUDRA_ZONE.matcher(line).find();
    }

    static void onChat(Component message) {
        if (!DungeonState.inDungeon() && !inKuudra) return;
        for (String line : SkyblockUtils.cleanColor(message.getString()).split("\n")) {
            if (DungeonState.inDungeon() && endsDungeonRun(line)) dungeonRunEnded = true;
            if (inKuudra && endsKuudraRun(line)) kuudraRunEnded = true;
        }
    }

    /** The player hit something. */
    static void onAttack(long now) {
        lastCombatAt = now;
    }

    /** Once per client tick, before {@link #current}. */
    static void tick(Minecraft mc, long now) {
        if (mc.level != level) {
            // A run, and whether it ended, belongs to the world it was in.
            level = mc.level;
            dungeonRunEnded = false;
            inKuudra = false;
            kuudraRunEnded = false;
            lastHealth = Float.NaN;
            ticks = 0;
        }
        LocalPlayer player = mc.player;
        if (player == null) return;

        // Being hurt is a fight too, whoever started it.
        float health = player.getHealth();
        if (player.hurtTime > 0 || (!Float.isNaN(lastHealth) && health < lastHealth - 0.01f)) lastCombatAt = now;
        lastHealth = health;

        if (ticks++ % SIDEBAR_REFRESH_TICKS == 0 && !inKuudra && SkyblockUtils.isOnSkyblock()) {
            for (String line : SkyblockUtils.getSidebarLines()) {
                if (isKuudraZone(line)) {
                    // Kept once seen, like a dungeon's floor: a redrawn sidebar does not end the run.
                    inKuudra = true;
                    break;
                }
            }
        }
    }

    /** What holds a reminder back now, the most fundamental reason first. */
    static Hold current(Minecraft mc, long now) {
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) return Hold.NO_WORLD;
        if (!mc.isWindowActive()) return Hold.UNFOCUSED;
        // A notice is not drawn with the HUD hidden, so it would come and go unseen.
        if (mc.gui.hud.isHidden()) return Hold.HUD_HIDDEN;
        if (player.isDeadOrDying() || mc.gui.screen() instanceof DeathScreen) return Hold.DEAD;
        if (DungeonState.inDungeon() && !dungeonRunEnded) return Hold.DUNGEON_RUN;
        if (inKuudra && !kuudraRunEnded) return Hold.KUUDRA_RUN;
        if (SlayerQuestDetector.INSTANCE.getInBossFight()) return Hold.SLAYER_BOSS;
        // Rift Time keeps running while the player is away, so a break there costs them; the
        // reminder waits until they have left.
        if (SkyblockUtils.isOnSkyblock() && SlayerDropTracker.isInRift()) return Hold.RIFT;
        if (now - lastCombatAt < COMBAT_MS) return Hold.COMBAT;
        return Hold.NONE;
    }
}
