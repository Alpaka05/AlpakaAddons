package net.alpaka.addons.client;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.config.AlpakaStats;
import net.alpaka.addons.features.blaze.FirePitFeature;
import net.alpaka.addons.features.inventoryhud.InventoryHudFeature;
import net.alpaka.addons.features.party.PartyInviteFeature;
import net.alpaka.addons.features.slayer.SkyblockProfileTracker;
import net.alpaka.addons.features.slayer.SlayerDropTracker;
import net.alpaka.addons.features.slayer.SlayerQuestDetector;
import net.alpaka.addons.features.slayer.SlayerSessionTracker;
import net.alpaka.addons.features.slayer.SlayerTimer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ServerData;

/**
 * The one place that reacts to joining, leaving and changing worlds, so state from one server or
 * account never leaks into the next.
 *
 * Nothing listened for these before: leaving mid-boss could record a phantom kill, the Skyblock
 * profile carried over to the next account, a party invite could still be accepted from another
 * server, and each feature guessed at world changes on its own. A feature with state tied to a
 * world or a connection resets it from here.
 */
public final class SessionLifecycle {
    /**
     * Away for at least this long, the slayer session is over. A shorter gap - a kick back to the
     * lobby, a quick reconnect - keeps the session the HUD is showing.
     */
    private static final long SESSION_GAP_MS = 10 * 60_000L;

    private static long disconnectedAtMs = 0L;

    private SessionLifecycle() {}

    public static void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> onJoin(handler.getServerData()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onDisconnect());
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> onLevelChange());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> onStopping());
    }

    private static void onJoin(ServerData server) {
        AlpakaStats.onJoin(server);
        if (disconnectedAtMs != 0L && System.currentTimeMillis() - disconnectedAtMs >= SESSION_GAP_MS) {
            SlayerSessionTracker.INSTANCE.reset();
        }
        disconnectedAtMs = 0L;
    }

    private static void onDisconnect() {
        disconnectedAtMs = System.currentTimeMillis();
        net.alpaka.addons.features.slayer.SmolderingPolarization.save();
        // First, while the profile that earned them is still known.
        SlayerDropTracker.settle();
        AlpakaStats.onLeave();
        SkyblockProfileTracker.clear();
        SlayerQuestDetector.INSTANCE.resetForDisconnect();
        SlayerTimer.INSTANCE.clear();
        PartyInviteFeature.dismiss();
        net.alpaka.addons.features.party.PartyCommandsFeature.dismiss();
        net.alpaka.addons.features.vanguard.VanguardHelper.reset();
        net.alpaka.addons.features.prompts.ChatPromptsFeature.reset();
        InventoryHudFeature.reset();
        FirePitFeature.reset();
        net.alpaka.addons.features.damagetags.CustomDamageTagFeature.reset();
        net.alpaka.addons.utils.DungeonState.reset();
        net.alpaka.addons.features.dungeonmap.DungeonMapFeature.reset();
        net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.reset();
        net.alpaka.addons.features.dungeonmobs.StarredMobsHighlight.reset();
        net.alpaka.addons.features.teammateglow.TeammateClassGlow.reset();
        net.alpaka.addons.features.dungeon.DungeonSolvers.reset();
        net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.reset();
        net.alpaka.addons.features.ragnarock.RagnarockFeature.reset();
        net.alpaka.addons.features.pickaxecooldown.PickaxeCooldownFeature.reset();
        net.alpaka.addons.features.dopamine.DopamineMining.reset();
        net.alpaka.addons.features.slayer.MinibossAlert.reset();
        net.alpaka.addons.features.worldage.WorldClockTracker.reset();
        net.alpaka.addons.features.mobdeath.HideMobDeathsFeature.forgetNames();
        net.alpaka.addons.features.sound.LocalAttackTracker.reset();
        net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopAll();
        AlpakaStats.flushNow();
        net.alpaka.addons.features.slayer.SlayerKillLog.INSTANCE.flushNow();
    }

    private static void onLevelChange() {
        net.alpaka.addons.features.prompts.ChatPromptsFeature.onWorldChange();
        SlayerQuestDetector.INSTANCE.resetForLevelChange();
        FirePitFeature.reset();
        net.alpaka.addons.features.damagetags.CustomDamageTagFeature.reset();
        net.alpaka.addons.utils.DungeonState.reset();
        net.alpaka.addons.features.dungeonmap.DungeonMapFeature.reset();
        net.alpaka.addons.features.dungeonsecrets.DungeonSecrets.reset();
        net.alpaka.addons.features.dungeonmobs.StarredMobsHighlight.reset();
        net.alpaka.addons.features.teammateglow.TeammateClassGlow.reset();
        net.alpaka.addons.features.dungeon.DungeonSolvers.reset();
        net.alpaka.addons.features.dungeonrun.DungeonRunTimeline.reset();
        net.alpaka.addons.features.ragnarock.RagnarockFeature.reset();
        net.alpaka.addons.features.dopamine.DopamineMining.onLevelChange();
        net.alpaka.addons.features.slayer.MinibossAlert.reset();
        net.alpaka.addons.features.mobdeath.HideMobDeathsFeature.forgetNames();
        net.alpaka.addons.features.sound.LocalAttackTracker.reset();
        net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.onWorldChange();
    }

    /** Nothing waiting to be written is lost on exit. */
    private static void onStopping() {
        net.alpaka.addons.features.slayer.SmolderingPolarization.save();
        net.alpaka.addons.features.soundtrack.IslandSoundtrackFeature.stopAll();
        AlpakaConfig.endDeferredSaves();
        SlayerDropTracker.settle();
        AlpakaStats.flushOnExit();
        net.alpaka.addons.features.slayer.SlayerKillLog.INSTANCE.flushNow();
        net.alpaka.addons.features.profile.ProfileHistory.flush();
    }
}
