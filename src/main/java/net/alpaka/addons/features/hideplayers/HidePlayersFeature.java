package net.alpaka.addons.features.hideplayers;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.nametag.CustomNameTagFeature;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * Hides other players standing close to you, or draws them see-through instead.
 *
 * Purely visual: the players are still there for the game and the server, they can still be hit
 * and still block clicks, and nothing is sent. Only other real players on SkyBlock count - a
 * version-4 UUID, which Hypixel's player-shaped NPCs and mobs do not have - so an NPC you walk up
 * to never disappears.
 *
 * ### Hidden
 *
 * {@code EntityRenderer.shouldRender} says no, so the model, its name tag and its shadow are all
 * skipped, the same way the other hide features drop an entity.
 *
 * ### See-through
 *
 * The player is drawn the way vanilla draws an invisible teammate: the body through the
 * translucent entity type, at the opacity of the slider instead of vanilla's fixed 15%. Whether a
 * player is see-through is decided while the world extracts its state, where the entity is known,
 * and stored on the state through {@link HidePlayersRenderState}; the renderer only reads it back.
 * The layers - armor, held items, cape, the head on a skull helmet - are left out for a
 * see-through player: they have no translucent variant of their own, and opaque armor floating
 * around a faint body would hide just as much of the view as the player did.
 */
public final class HidePlayersFeature {

    private HidePlayersFeature() {
    }

    public static final float MIN_DISTANCE = 0.5f;
    public static final float MAX_DISTANCE = 32.0f;
    public static final float MIN_OPACITY = 0.05f;
    public static final float MAX_OPACITY = 0.9f;

    /** The distance slider snaps to half blocks. */
    public static float snapDistance(float value) {
        return Mth.clamp(Math.round(value * 2.0f) / 2.0f, MIN_DISTANCE, MAX_DISTANCE);
    }

    /** The opacity slider snaps to whole percent. */
    public static float snapOpacity(float percent) {
        return Mth.clamp(Math.round(percent) / 100.0f, MIN_OPACITY, MAX_OPACITY);
    }

    /** Whether this player is near enough to be hidden or made see-through. */
    private static boolean applies(Entity entity) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (!cfg.hidePlayersEnabled) return false;
        if (!(entity instanceof Player)) return false;
        LocalPlayer self = Minecraft.getInstance().player;
        if (self == null || entity == self) return false;
        if (entity.getUUID().version() != 4) return false;
        if (!SkyblockUtils.isOnSkyblock()) return false;
        return isWithin(self.distanceToSqr(entity), cfg.hidePlayersDistance);
    }

    /** Within the radius, its edge included. Split out for the tests. */
    static boolean isWithin(double distanceSq, float radius) {
        double r = snapDistance(radius);
        return distanceSq <= r * r;
    }

    /** {@code EntityRenderer.shouldRender}: skips a near player, unless it is to be see-through. */
    public static boolean shouldHideEntity(Entity entity) {
        return !AlpakaConfig.instance.hidePlayersTransparent && applies(entity);
    }

    /**
     * Head of {@code AvatarRenderer.extractRenderState}: decides whether this player is drawn
     * see-through and records the answer on the state. Always written, never assumed, because one
     * state object is reused for every player drawn.
     */
    public static void extract(Avatar entity, AvatarRenderState state) {
        HidePlayersRenderState ghost = (HidePlayersRenderState) state;
        AlpakaConfig cfg = AlpakaConfig.instance;
        // GUI previews (the inventory's avatar, the Player Model HUD) never go see-through.
        if (cfg.hidePlayersTransparent && CustomNameTagFeature.getExtractingWorldEntity() && applies(entity)) {
            float opacity = Mth.clamp(cfg.hidePlayersOpacity, MIN_OPACITY, MAX_OPACITY);
            ghost.alpaka$setGhostColor(ARGB.white(opacity));
        } else {
            ghost.alpaka$setGhostColor(0);
        }
    }

    /** Whether the state is to be drawn see-through. */
    public static boolean isGhost(EntityRenderState state) {
        return state instanceof HidePlayersRenderState ghost && ghost.alpaka$getGhostColor() != 0;
    }

    /**
     * The color a see-through body is drawn with, in place of vanilla's 15% white for invisible
     * teammates; {@code vanilla} for every other entity.
     */
    public static int ghostColor(EntityRenderState state, int vanilla) {
        if (!(state instanceof HidePlayersRenderState ghost)) return vanilla;
        int color = ghost.alpaka$getGhostColor();
        return color != 0 ? color : vanilla;
    }
}
