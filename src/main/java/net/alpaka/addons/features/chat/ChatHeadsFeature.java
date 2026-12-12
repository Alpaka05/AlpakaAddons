package net.alpaka.addons.features.chat;

import com.mojang.authlib.GameProfile;
import net.alpaka.addons.config.AlpakaConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.objects.PlayerSprite;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chat Heads: a message a player wrote starts with that player's head, when they are in the same
 * lobby, as other chat mods show it.
 *
 * The head is a player object in the text itself ({@link PlayerSprite}), put in front of the copy
 * of the message that is drawn, never the stored one. So vanilla draws it with the text: it fades,
 * scrolls and wraps with the line, and the chat tabs, Copy Chat and Compact Chat still see the
 * message as Hypixel sent it.
 *
 * Whether a player is in the lobby is read from the player list the server sends, which on Hypixel
 * holds every player loaded around you, hidden ones included, with their skins. A sender seen
 * there is remembered by name ({@link #KNOWN}), so the head stays when the chat is laid out again
 * after they have left, on a window resize or a tab switch.
 */
public final class ChatHeadsFeature {
    /**
     * Who wrote a line: an optional channel (Party, Guild, Officer, Co-op, a private message), an
     * optional SkyBlock level, an optional emblem, an optional rank, the name, an optional guild
     * rank, then the colon. NPC lines and "From stash:" are kept out before this is tried.
     */
    static final Pattern SENDER = Pattern.compile(
            "^(?:(?:Party|Guild|Officer|Co-op) > |(?:From|To) )?(?:\\[\\d+\\] )?(?:\\S )?(?:\\[[^\\]]+\\] )?"
                    + "([A-Za-z0-9_]{1,16})(?: \\[[^\\]]+\\])?: ");
    private static final Pattern COLOR_CODES = Pattern.compile("§[0-9a-fk-orA-FK-OR]");

    /** Senders seen in the lobby, by name, most recent last; older ones fall out past the limit. */
    private static final int KNOWN_LIMIT = 256;
    private static final Map<String, Component> KNOWN = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Component> eldest) {
            return size() > KNOWN_LIMIT;
        }
    };

    private ChatHeadsFeature() {}

    public static boolean isEnabled() {
        return AlpakaConfig.instance.chatHeadsEnabled;
    }

    /**
     * The message to draw with its sender's head in front, or {@code null} when it has none: the
     * feature is off, no player wrote it, or the player has never been seen in the lobby.
     *
     * @param original the message as Hypixel sent it, which says who wrote it
     * @param shown    the copy that gets drawn, possibly reformatted, which the head goes in front of
     */
    public static Component withHead(Component original, Component shown) {
        if (!isEnabled()) return null;
        String sender = sender(original.getString());
        if (sender == null) return null;
        Component head = head(sender);
        if (head == null) return null;
        MutableComponent line = Component.empty();
        line.append(head).append(" ").append(shown);
        return line;
    }

    /** The name of the player who wrote this line, color codes allowed, or null. */
    static String sender(String text) {
        if (text.indexOf('§') >= 0) text = COLOR_CODES.matcher(text).replaceAll("");
        text = text.trim();
        if (text.startsWith("[NPC] ") || text.startsWith("From stash: ")) return null;
        Matcher m = SENDER.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    /** The player's head as a text object, if the player is in the lobby or was seen there. */
    private static Component head(String name) {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        PlayerInfo info = connection != null ? connection.getPlayerInfo(name) : null;
        if (info != null) {
            GameProfile profile = info.getProfile();
            Component head = Component.object(new PlayerSprite(ResolvableProfile.createResolved(profile), true));
            KNOWN.put(name, head);
            return head;
        }
        return KNOWN.get(name);
    }
}
