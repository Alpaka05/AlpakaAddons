package net.alpaka.addons.features.pickaxecooldown;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeon.terminal.ServerTicks;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.waypoints.Islands;
import net.alpaka.addons.features.wheel.WheelMesh;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

/**
 * The pickaxe ability's cooldown at the crosshair: a ring around it, or a short bar under it, that
 * is full while the ability is ready, is gone the moment it is used and fills up again as the
 * cooldown runs out.
 *
 * What it knows comes from {@link PickaxeCooldownTracker}; this class feeds it chat, the tab list
 * and the held tool's lore, draws it, and sends the optional notice when it is ready again.
 */
public final class PickaxeCooldownFeature {

    public static final String[] STYLE_NAMES = {"Ring", "Bar"};
    public static final int STYLE_RING = 0;
    public static final int STYLE_BAR = 1;

    public static final float MIN_THICKNESS = 0.5f;
    public static final float MAX_THICKNESS = 4.0f;

    /** The ring's middle line, from the crosshair's centre: just outside its 15 pixel sprite. */
    private static final float RING_RADIUS = 10.0f;
    /** The bar's width and how far its top is below the crosshair's centre. */
    private static final float BAR_WIDTH = 20.0f;
    private static final float BAR_BELOW = 10.0f;

    /** Where the Sky Mall's buffs count. */
    private static final java.util.Set<String> SKY_MALL_ISLANDS = java.util.Set.of("Dwarven Mines", "Crystal Hollows", "Mineshaft");

    private static final PickaxeCooldownTracker TRACKER = new PickaxeCooldownTracker();
    private static final PaceClock CLOCK = new PaceClock();

    /** The held stack whose lore was read last, and whether it is a mining tool. */
    private static ItemStack heldStack = ItemStack.EMPTY;
    private static boolean holdingTool;

    private static WheelMesh mesh;
    private static int meshScale;

    private PickaxeCooldownFeature() {
    }

    public static void register() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientTickEvents.END_CLIENT_TICK.register(PickaxeCooldownFeature::tick);
    }

    /** The cooldown clock now: server ticks while Hypixel sends them, else the wall. */
    private static long now() {
        long ms = Util.getMillis();
        return CLOCK.read(ServerTicks.count(), ServerTicks.lastPingMs(), ServerTicks.live(ms), ms);
    }

    private static void onChat(Component message) {
        if (!AlpakaConfig.instance.pickaxeCooldownEnabled) return;
        TRACKER.onChat(SkyblockUtils.cleanColor(message.getString()), now(), holdingTool);
    }

    private static void tick(Minecraft mc) {
        if (!AlpakaConfig.instance.pickaxeCooldownEnabled || mc.player == null) return;
        long now = now();
        if (SkyblockUtils.isOnSkyblock()) {
            java.util.List<String> tab = SkyblockUtils.getTabListLines();
            String island = Islands.fromTabLines(tab);
            if (island != null) TRACKER.setSkyMallApplies(SKY_MALL_ISLANDS.contains(island));
            TRACKER.onTabList(tab, now);
            // Lore is read again only when the held stack changes; Hypixel sends a new one for
            // every change to it (a drill's fuel, say).
            ItemStack held = mc.player.getMainHandItem();
            if (held != heldStack) {
                heldStack = held;
                java.util.List<String> lore = loreOf(held);
                holdingTool = PickaxeCooldownTracker.isMiningTool(lore);
                if (holdingTool) TRACKER.onHeldLore(lore);
            }
        } else {
            holdingTool = false;
            heldStack = ItemStack.EMPTY;
        }
        if (TRACKER.pollReady(now) && AlpakaConfig.instance.pickaxeCooldownNotify) {
            String name = TRACKER.abilityName();
            AlpakaNotifications.send(name == null ? "Pickaxe Ability Ready" : name + " Ready",
                    "Your pickaxe ability can be used again.");
        }
    }

    /** Forgets a running cooldown, on disconnect; the tab list or the next use brings it back. */
    public static void reset() {
        TRACKER.reset();
        heldStack = ItemStack.EMPTY;
        holdingTool = false;
    }

    private static java.util.List<String> loreOf(ItemStack stack) {
        if (stack.isEmpty()) return java.util.List.of();
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return java.util.List.of();
        java.util.List<String> lines = new java.util.ArrayList<>(lore.lines().size());
        for (Component line : lore.lines()) lines.add(SkyblockUtils.cleanColor(line.getString()));
        return lines;
    }

    /** Whether the ring or bar has its place at the crosshair now, an empty one right after a use included. */
    private static boolean isShown() {
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (!cfg.pickaxeCooldownEnabled) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return false;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return false;
        if (!SkyblockUtils.isOnSkyblock() || !TRACKER.knowsAbility()) return false;
        return !cfg.pickaxeCooldownOnlyHolding || holdingTool;
    }

    /** How far it reaches below the crosshair's centre, or 0 while it is not shown, so text there can make room. */
    public static float reachBelowCrosshair() {
        if (!isShown()) return 0.0f;
        return reachBelowCrosshair(AlpakaConfig.instance.pickaxeCooldownStyle, AlpakaConfig.instance.pickaxeCooldownThickness);
    }

    static float reachBelowCrosshair(int style, float configuredThickness) {
        float thickness = Math.clamp(configuredThickness, MIN_THICKNESS, MAX_THICKNESS);
        return style == STYLE_BAR ? BAR_BELOW + thickness : RING_RADIUS + thickness / 2;
    }

    public static void render(GuiGraphicsExtractor graphics) {
        if (!isShown()) return;
        AlpakaConfig cfg = AlpakaConfig.instance;
        Minecraft mc = Minecraft.getInstance();
        long now = now();

        float progress = TRACKER.progress(now);
        int scale = (int) Math.max(1, mc.getWindow().getGuiScale());
        if (mesh == null || meshScale != scale) {
            mesh = new WheelMesh(1.0f / scale);
            meshScale = scale;
        }
        mesh.reset();
        int color = progress >= 1.0f ? cfg.pickaxeCooldownReadyColor : cfg.pickaxeCooldownColor;
        float thickness = Math.clamp(cfg.pickaxeCooldownThickness, MIN_THICKNESS, MAX_THICKNESS);
        // Vanilla draws the 15 pixel crosshair at ((width - 15) / 2, (height - 15) / 2).
        float cx = (graphics.guiWidth() - 15) / 2 + 7.5f;
        float cy = (graphics.guiHeight() - 15) / 2 + 7.5f;

        if (cfg.pickaxeCooldownStyle == STYLE_BAR) {
            float left = cx - BAR_WIDTH / 2;
            float top = cy + BAR_BELOW;
            float bottom = top + thickness;
            float split = left + BAR_WIDTH * progress;
            if (progress > 0.0f) mesh.convexQuad(left, top, split, top, split, bottom, left, bottom, color);
        } else {
            float rIn = RING_RADIUS - thickness / 2;
            float rOut = RING_RADIUS + thickness / 2;
            // Clockwise from the top, like a clock hand.
            float start = (float) (-Math.PI / 2);
            float end = start + (float) (2 * Math.PI) * progress;
            if (progress >= 1.0f) {
                mesh.ringSector(cx, cy, rIn, rOut, 0f, (float) (2 * Math.PI), 0f, (float) (2 * Math.PI), color, color, true);
            } else if (progress > 0.0f) {
                mesh.ringSector(cx, cy, rIn, rOut, start, end, start, end, color, color, false);
            }
        }
        mesh.submit(graphics);
    }
}
