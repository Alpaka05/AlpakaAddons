package net.alpaka.addons.features.chat;

import net.alpaka.addons.compat.GnetumCompat;
import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;

/**
 * Better Chat keeps the chat above the rest of the HUD - the action bar, the held item's name, the
 * mod's overlays - the way the chat screen has it, whether the chat is just showing new messages,
 * peeked or open.
 *
 * Vanilla draws the HUD chat near the end of the HUD, after the action bar, and the chat screen
 * draws it after the whole HUD. With a HUD cache such as Gnetum, though, the HUD elements it caches
 * are drawn as one image after the elements it does not - and the chat, whose glass needs the
 * frame's own pass, is one it does not cache. So the action bar landed on top of the chat whenever
 * the chat screen was closed. With Better Chat the chat is drawn once the whole HUD is done, cache
 * image included ({@link #extractAfterHud}). The player list goes with it, so it still covers the
 * chat as in vanilla, and the notices come last so the chat does not cover one in its corner.
 *
 * What is drawn there is the chat and the player list as Fabric's HUD registry has them: vanilla's,
 * or what another mod replaced them with, or nothing where one removed them. The registry hands
 * them over once ({@link #register}), and they are drawn in their place in the HUD unless Better
 * Chat draws them after it. Elements another mod attached after the chat stay in the HUD, below
 * the chat.
 *
 * An element handed over draws nothing until the HUD has come past its place in the same frame:
 * since 26.4 the registry empties every element as it updates them at the start of a frame, and
 * fills each again where the HUD draws it. Gnetum comes past an element it caches only every few
 * frames, and in the others the chat was gone: it flickered. So both are kept out of its cache.
 * Where the player forced one into the cache, it stays in its place in the HUD.
 */
public final class ChatOverHud {

    /** Implemented by the HUD's mixin: its chat and player list, drawn now. */
    public interface Late {
        void alpaka$extractChatLate(GuiGraphicsExtractor graphics);
    }

    private static final String REASON = "AlpakaAddons draws the chat and the player list after the HUD";

    private static final InPlace CHAT = new InPlace();
    private static final InPlace PLAYER_LIST = new InPlace();

    /** In an element's place in the HUD: the element, unless Better Chat draws it after the HUD. */
    private static final class InPlace implements HudElement {
        /** The element as the HUD registry handed it over, or null while it has handed none. */
        private HudElement element;
        /** Whether the HUD left the element to be drawn after it when it last came past here. */
        private boolean late;

        HudElement take(HudElement previous) {
            element = previous;
            return this;
        }

        @Override
        public void update(DeltaTracker deltaTracker) {
            if (element != null) element.update(deltaTracker);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics) {
            late = isEnabled() && GnetumCompat.keepOutOfCache(REASON);
            if (!late && element != null) element.extractRenderState(graphics);
        }

        void extractLate(GuiGraphicsExtractor graphics) {
            if (late && element != null) element.extractRenderState(graphics);
        }
    }

    private ChatOverHud() {}

    /** Takes the chat's and the player list's places in the HUD registry. */
    public static void register() {
        HudElementRegistry.replaceElement(VanillaHudElements.CHAT, CHAT::take);
        HudElementRegistry.replaceElement(VanillaHudElements.PLAYER_LIST, PLAYER_LIST::take);
    }

    public static boolean isEnabled() {
        return AlpakaConfig.instance.betterChatOn(true);
    }

    /** Right after the HUD: the chat and the player list, on top of all of it. */
    public static void extractAfterHud(Hud hud, GuiGraphicsExtractor graphics) {
        if (!isEnabled()) return;
        ((Late) hud).alpaka$extractChatLate(graphics);
    }

    /** The chat and the player list the registry handed over, for {@link Late}. */
    public static void extractElements(GuiGraphicsExtractor graphics) {
        CHAT.extractLate(graphics);
        PLAYER_LIST.extractLate(graphics);
    }
}
