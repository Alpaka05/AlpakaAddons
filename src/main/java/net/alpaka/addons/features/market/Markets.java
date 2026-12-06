package net.alpaka.addons.features.market;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.MenuType;

/** Which market the player is in at the moment, for the sign input and its searches. */
public final class Markets {
    private Markets() {}

    /** Whether Hypixel's sign prompts get the input bar. */
    public static boolean signInput() {
        return AlpakaConfig.instance.customSignInputEnabled && (SkyblockUtils.isOnSkyblock() || devAnywhere);
    }

    /**
     * For the screenshot tour only: lets a sign opened in its singleplayer world take the same way
     * in as one of Hypixel's, through the game's own sign opening.
     */
    static boolean devAnywhere = false;

    /**
     * The market the player is in, judged by the screen that is open: a market menu, or the input
     * bar opened from one. Null anywhere else.
     */
    public static MarketKind context(Screen screen) {
        if (screen instanceof MarketInputScreen input) return input.context();
        if (screen instanceof AbstractContainerScreen<?> chest && vanillaKind != null
                && chest.getMenu().containerId == vanillaMenuId) {
            return vanillaKind;
        }
        return null;
    }

    /**
     * The market menu open in vanilla's chest screen, by the id of its chest, so the sign input
     * knows which market its search is for. -1 while the last menu opened was no market's.
     */
    private static int vanillaMenuId = -1;
    private static MarketKind vanillaKind = null;

    /**
     * Notes a menu Hypixel is opening: whether it is one of the Auction House's or the Bazaar's,
     * judged by its title and the menu it was reached from. Never changes how it opens.
     */
    public static void menuOpening(MenuType<?> type, Minecraft mc, int containerId, Component title) {
        if (mc.player == null || !isChest(type)) {
            vanillaMenuId = -1;
            vanillaKind = null;
            return;
        }
        String plain = SkyblockUtils.cleanColor(title.getString());
        MarketKind kind = MarketTitles.classify(plain, navigationContext(mc.gui.screen()));
        if (kind != null) menuOpened(plain);
        vanillaMenuId = kind == null ? -1 : containerId;
        vanillaKind = kind;
    }

    private static boolean isChest(MenuType<?> type) {
        return type == MenuType.GENERIC_9x1 || type == MenuType.GENERIC_9x2 || type == MenuType.GENERIC_9x3
                || type == MenuType.GENERIC_9x4 || type == MenuType.GENERIC_9x5 || type == MenuType.GENERIC_9x6;
    }

    /** Lets a market menu count as left when it closes, for the sign Hypixel may open right after. */
    public static void register() {
        AccessorySearch.register();
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> chest)) return;
            MarketKind kind = context(chest);
            if (kind != null) ScreenEvents.remove(screen).register(s -> left(kind));
        });
    }

    /** How long after a market menu closed its market still counts as where the player is. */
    private static final long RECENT_MS = 3000L;

    private static MarketKind lastKind = null;
    private static long lastLeftAtMs = 0L;

    /** Notes that a market's menu closed, for whatever opens right after it. */
    static void left(MarketKind kind) {
        lastKind = kind;
        lastLeftAtMs = System.currentTimeMillis();
    }

    /**
     * Like {@link #context}, but also the market whose menu closed a moment ago: Hypixel may close
     * the chest before it opens a sign or the next page. Only used for how a screen looks - its
     * heading, whether it pops open - never for deciding which menus get replaced.
     */
    public static MarketKind recentContext(Screen screen) {
        MarketKind now = context(screen);
        if (now != null) return now;
        return System.currentTimeMillis() - lastLeftAtMs < RECENT_MS ? lastKind : null;
    }

    /** A menu opening this soon after a market menu closed is a step inside that market. */
    private static final long NAVIGATION_MS = 600L;

    /**
     * The market a menu that is opening now was reached from: the open screen's, or one that closed
     * just before - no player opens another menu by hand that fast. Decides whether a generic title
     * such as "Confirm Purchase" counts as part of the market.
     */
    public static MarketKind navigationContext(Screen screen) {
        MarketKind now = context(screen);
        if (now != null) return now;
        return System.currentTimeMillis() - lastLeftAtMs < NAVIGATION_MS ? lastKind : null;
    }

    /** The title of the market menu opened last. */
    private static String lastMenuTitle = null;

    /** Notes a market menu opening, for a sign it asks next: "Create BIN Auction" says what its price is for. */
    static void menuOpened(String title) {
        lastMenuTitle = title;
    }

    static String lastMenuTitle() {
        return lastMenuTitle;
    }

    // ---- Recent searches ------------------------------------------------------------------------

    private static final int MAX_RECENT = 6;
    private static final java.util.Map<MarketKind, java.util.LinkedList<String>> RECENT_SEARCHES =
            new java.util.EnumMap<>(MarketKind.class);

    /** Remembers a search for this session, newest first, so the input bar can offer it again. */
    static void rememberSearch(MarketKind kind, String query) {
        if (kind == null || query == null || query.isBlank()) return;
        java.util.LinkedList<String> list = RECENT_SEARCHES.computeIfAbsent(kind, k -> new java.util.LinkedList<>());
        String q = query.trim();
        list.removeIf(s -> s.equalsIgnoreCase(q));
        list.addFirst(q);
        while (list.size() > MAX_RECENT) list.removeLast();
    }

    static java.util.List<String> recentSearches(MarketKind kind) {
        java.util.LinkedList<String> list = kind == null ? null : RECENT_SEARCHES.get(kind);
        return list == null ? java.util.List.of() : java.util.List.copyOf(list);
    }

    // ---- Recent prices --------------------------------------------------------------------------

    private static final int MAX_RECENT_PRICES = 5;
    private static final java.util.Map<MarketKind, java.util.LinkedList<Double>> RECENT_PRICES =
            new java.util.EnumMap<>(MarketKind.class);

    /**
     * Remembers a confirmed price for this session, newest first, so the next one is a click away:
     * selling the same item several times in a row asks for the same price each time.
     */
    static void rememberPrice(MarketKind kind, double coins) {
        if (kind == null || !(coins > 0)) return;
        java.util.LinkedList<Double> list = RECENT_PRICES.computeIfAbsent(kind, k -> new java.util.LinkedList<>());
        list.remove(coins);
        list.addFirst(coins);
        while (list.size() > MAX_RECENT_PRICES) list.removeLast();
    }

    static java.util.List<Double> recentPrices(MarketKind kind) {
        java.util.LinkedList<Double> list = kind == null ? null : RECENT_PRICES.get(kind);
        return list == null ? java.util.List.of() : java.util.List.copyOf(list);
    }
}
