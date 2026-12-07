package net.alpaka.addons.features.chat;

import java.util.List;

/** Test-only bridge exposing package-private chat methods to the performance benchmark suite. */
public final class ChatPerfBridge {
    private ChatPerfBridge() {}

    public static MessageFilterFeature.Kind classifyMessage(String text) {
        return MessageFilterFeature.classify(text);
    }

    public static MessageFilterFeature.DungeonKind classifyDungeon(String text) {
        return MessageFilterFeature.classifyDungeon(text);
    }

    public static boolean matchesCustom(String text, List<CustomMessageFilter> filters) {
        return MessageFilterFeature.matchesCustom(text, filters);
    }

    public static String stripChatTab(String text) {
        return ChatTab.strip(text);
    }
}
