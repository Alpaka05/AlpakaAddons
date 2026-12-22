package net.alpaka.addons.utils;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The "[Alpaka]" in front of every chat line the mod writes, the name in the same gradient as the
 * AlpakaAddons scoreboard footer.
 */
public final class AlpakaPrefix {

    /** Built once; {@link #prefix} only nests it in a new parent, so a message never changes it. */
    private static final Component NAME = AlpakaGradient.of("Alpaka");

    private AlpakaPrefix() {}

    /**
     * A fresh "[Alpaka] " to append the message to. Each call builds a new component, because
     * appending to a shared one would grow it with every message.
     */
    public static MutableComponent prefix() {
        return Component.empty()
                .append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                .append(NAME)
                .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY));
    }

    /**
     * Writes {@code message} to the chat behind a fresh prefix.
     *
     * <p>Goes straight into the chat instead of through {@code LocalPlayer.sendSystemMessage}: that
     * route runs Fabric's receive-message events, which are meant for the server's lines, and other
     * mods rewrite lines there. SkyHanni's player chat modifier turns a line into a legacy §-string
     * and parses it back when one of its patterns matches ("§6Wilson's" in a drop message does),
     * and a legacy string has no hex colours, so the gradient came back as literal
     * {@code <#FFC24B>A<#FFA170>l...} text. Narration stays as vanilla does it for local messages.
     */
    public static void send(Component message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        MutableComponent line = prefix().append(message);
        mc.gui.hud.getChat().addClientSystemMessage(line);
        mc.getNarrator().saySystemChatQueued(line);
    }
}
