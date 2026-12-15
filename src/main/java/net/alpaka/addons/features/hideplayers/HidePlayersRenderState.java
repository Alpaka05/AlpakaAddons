package net.alpaka.addons.features.hideplayers;

/**
 * Whether a player render state is drawn see-through, and at which color.
 *
 * Implemented onto {@code AvatarRenderState} by {@code AvatarRenderStateMixin}: whether a player
 * is see-through is settled while the world extracts its state, where the entity is known, but the
 * body is drawn while the state is submitted, where it is not. The state travels between the two.
 */
public interface HidePlayersRenderState {

    /** The ARGB color the body is drawn with, or 0 when it is drawn as vanilla would. */
    int alpaka$getGhostColor();

    void alpaka$setGhostColor(int color);
}
