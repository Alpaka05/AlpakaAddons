package net.alpaka.addons.mixin;

import net.alpaka.addons.features.chat.ChatOverHud;
import net.alpaka.addons.features.chat.ChatPeekFeature;
import net.alpaka.addons.features.chat.ChatTabsFeature;
import net.alpaka.addons.features.inventoryhud.InventoryHudRenderer;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.performance.PerformanceHudRenderer;
import net.alpaka.addons.features.playermodel.PlayerModelRenderer;
import net.alpaka.addons.features.ragnarock.RagnarockFeature;
import net.alpaka.addons.features.slayer.SlayerHudRenderer;
import net.alpaka.addons.features.slayer.SlayerTimerHudRenderer;
import net.alpaka.addons.utils.AlpakaPerf;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the mod's HUD overlays after vanilla's.
 *
 * 26.2 split the old Gui class in two: {@link Hud} is the in-game overlay (hotbar, chat, scoreboard)
 * that used to be Gui, while Gui itself now only manages the current screen. The HUD is extracted
 * whether or not a screen is open, which is what lets the overlays stay visible behind the chat.
 *
 * The held item's name, which only changes looks, is in {@link HudCosmeticMixin}.
 */
@Mixin(Hud.class)
public class HudMixin implements ChatOverHud.Late {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private boolean isHidden;
    @Shadow private int titleTime;

    /**
     * Better Chat: the chat and the player list after the whole HUD, under the same conditions as
     * in it, and the notices after them.
     */
    @Override
    public void alpaka$extractChatLate(GuiGraphicsExtractor graphics) {
        if (this.isHidden || this.minecraft.gui.screen() instanceof LevelLoadingScreen) return;
        ChatOverHud.extractElements(graphics);
        AlpakaNotifications.renderAfterChat(graphics);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void onExtractRenderState(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        DeltaTracker deltaTracker = graphicsExtractor.deltaTracker();
        // Each timed in a finally, so a HUD that throws cannot leave the profiler a section deep.
        long t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_PLAYER_MODEL);
        try {
            PlayerModelRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_PLAYER_MODEL, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_PERFORMANCE);
        try {
            PerformanceHudRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_PERFORMANCE, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_SLAYER);
        try {
            SlayerHudRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_SLAYER, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_PROFIT_TRACKER);
        try {
            net.alpaka.addons.features.profittracker.ProfitTrackerHudRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_PROFIT_TRACKER, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_SLAYER_TIMER);
        try {
            SlayerTimerHudRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_SLAYER_TIMER, t);
        }
        RagnarockFeature.render(graphicsExtractor);
        net.alpaka.addons.features.pickaxecooldown.PickaxeCooldownFeature.render(graphicsExtractor);
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_MINING_COMBO);
        try {
            net.alpaka.addons.features.dopamine.MiningComboHud.render(graphicsExtractor);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_MINING_COMBO, t);
        }
        net.alpaka.addons.features.slayer.MinibossAlert.render(graphicsExtractor);
        net.alpaka.addons.features.vanguard.VanguardHelper.render(graphicsExtractor);
        net.alpaka.addons.features.chat.MessageAlerts.render(graphicsExtractor, this.titleTime > 0);
        net.alpaka.addons.features.dps.DpsHudRenderer.render(graphicsExtractor);
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_INVENTORY);
        try {
            InventoryHudRenderer.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_INVENTORY, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_RPG);
        try {
            net.alpaka.addons.features.rpghud.RpgHudRenderer.render(graphicsExtractor);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_RPG, t);
        }
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_DUNGEON_MAP);
        try {
            net.alpaka.addons.features.dungeonmap.DungeonMapRenderer.render(graphicsExtractor);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_DUNGEON_MAP, t);
        }
        // Last, so a notice sits above every other overlay rather than under one.
        t = AlpakaPerf.begin(AlpakaPerf.Section.HUD_NOTIFICATIONS);
        try {
            AlpakaNotifications.render(graphicsExtractor, deltaTracker);
        } finally {
            AlpakaPerf.end(AlpakaPerf.Section.HUD_NOTIFICATIONS, t);
        }
        // Over everything else: a rare drop is the one moment the HUD steps aside for.
        net.alpaka.addons.features.cosmetics.RareDropAnimation.renderHud(graphicsExtractor);
    }

    /**
     * Chat peek in a menu, and Chat in Menus: the HUD's own chat stays away while the chat is drawn
     * on top of the menu instead - otherwise the blurred copy would show through the translucent
     * line backgrounds.
     */
    @Inject(method = "extractChat", at = @At("HEAD"), cancellable = true)
    private void alpaka$hideChatBehindPeekedMenu(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        if (ChatPeekFeature.hidesHudChat() || net.alpaka.addons.features.chat.MenuChatFeature.isOpen()) {
            ci.cancel();
        }
    }

    /** Chat peek in the world: the tab row goes under the held-open chat, as in the chat screen. */
    @Inject(method = "extractChat", at = @At("TAIL"))
    private void alpaka$chatTabsWhilePeeking(GuiGraphicsExtractor graphicsExtractor, CallbackInfo ci) {
        ChatTabsFeature.renderWhilePeeking(graphicsExtractor);
        ChatTabsFeature.renderFilterChip(graphicsExtractor);
    }
}
