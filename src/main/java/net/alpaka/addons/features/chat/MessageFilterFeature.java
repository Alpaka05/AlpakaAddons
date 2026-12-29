package net.alpaka.addons.features.chat;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.network.chat.Component;

/**
 * Hides the chat messages that match one of the player's own filters (made in
 * {@code MessageFilterScreen}). There are no built-in filters: what counts as spam is up to the
 * player.
 *
 * Hiding works by answering Fabric's {@code ALLOW_GAME} with no, so the line never reaches the chat.
 * Fabric then fires {@code GAME_CANCELED} instead of {@code GAME}; the mod's own listeners that need
 * one of these lines (the profile name for the slayer record) listen to both, so a hidden line does
 * not cost them anything. Action bar text is left alone.
 */
public final class MessageFilterFeature {

    private MessageFilterFeature() {
    }

    public static void register() {
        ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> overlay || !shouldHide(message));
        // Signed player chat, which Hypixel doesn't use but other servers do.
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
                !shouldHide(message));
    }

    private static boolean shouldHide(Component message) {
        AlpakaConfig config = AlpakaConfig.instance;
        if (!config.messageFilterEnabled) return false;
        java.util.List<CustomMessageFilter> filters = config.messageFilterCustom;
        // No filters, no need to flatten every line of chat to a String.
        if (filters == null || filters.isEmpty()) return false;
        return matchesCustom(SkyblockUtils.cleanColor(message.getString()), filters);
    }

    static boolean matchesCustom(String text, java.util.List<CustomMessageFilter> filters) {
        if (filters == null) return false;
        for (CustomMessageFilter filter : filters) {
            if (filter != null && filter.hide && filter.matches(text)) return true;
        }
        return false;
    }
}
