package net.alpaka.addons.features.market;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Price Guard: a price typed for a Bazaar order or a Buy It Now auction that is far off the market
 * is held back until the player confirms it again.
 *
 * This finds the market's price for the sign Hypixel opens. {@link PriceCheck} compares, and the two
 * editors a sign can have, vanilla's ({@link SignPriceGuard}) and the input bar
 * ({@link MarketInputScreen}), show the warning and hold the answer. It only ever keeps the player's
 * own answer back; nothing is sent.
 */
public final class PriceGuard {
    private PriceGuard() {}

    /** How long after the Bazaar's price menu was last seen a price sign still belongs to it. */
    private static final long MENU_FOR_MS = 10_000L;
    private static final String BIN_TITLE = "Create BIN Auction";
    /** Fewer Buy It Now auctions than this say nothing about the price. */
    static final int MIN_LISTINGS = 3;

    private static PriceCheck.Market bazaar = null;
    private static long bazaarSeenMs = 0L;

    private static Component lastTitle = null;
    private static String title = "";

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(PriceGuard::tick);
        SignPriceGuard.register();
    }

    public static boolean enabled() {
        return AlpakaConfig.instance.priceGuardEnabled && (SkyblockUtils.isOnSkyblock() || Markets.devAnywhere);
    }

    /** Reads the menu a price sign opens from while it is open; by the time the sign opens it is gone. */
    private static void tick(Minecraft mc) {
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen) || !(screen.getMenu() instanceof ChestMenu menu)) return;
        if (!enabled()) return;
        if (screen.getTitle() != lastTitle) {
            lastTitle = screen.getTitle();
            title = SkyblockUtils.cleanColor(lastTitle.getString()).trim();
        }
        if (BazaarPrices.asksForPrice(title)) {
            bazaar = BazaarPrices.read(title, buttons(menu));
            bazaarSeenMs = System.currentTimeMillis();
        } else if (title.equals(BIN_TITLE)) {
            // Asked for now, so the price is there when the sign opens.
            LowestBin.Item item = LowestBin.selling();
            if (item != null) auctionMarket(item);
        }
    }

    private static List<BazaarPrices.Button> buttons(ChestMenu menu) {
        List<BazaarPrices.Button> out = new ArrayList<>();
        for (int i = 0; i < menu.getRowCount() * 9; i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore == null) continue;
            String name = SkyblockUtils.cleanColor(stack.getHoverName().getString());
            if (!BazaarPrices.matters(name)) continue;
            out.add(new BazaarPrices.Button(name, lore.lines().stream().map(l -> SkyblockUtils.cleanColor(l.getString())).toList()));
        }
        return out;
    }

    /**
     * What a price typed on this sign is to be held against, asked for again each time as an auction's
     * price may still be loading; null for a sign Price Guard has no say in.
     *
     * An auction for bids is left alone: starting one low is how bidding works. Its sign asks the same
     * question as a Buy It Now auction's, so the menu it came from tells them apart.
     */
    static Supplier<PriceCheck.Market> market(SignPrompt prompt) {
        if (prompt == null || prompt.type() != SignPrompt.Type.PRICE || !enabled()) return null;
        if (prompt.auctionPrice()) {
            LowestBin.Item item = BIN_TITLE.equals(Markets.lastMenuTitle()) ? LowestBin.selling() : null;
            return item == null ? null : () -> auctionMarket(item);
        }
        if (!prompt.question().toLowerCase(Locale.ROOT).contains("price")) return null;
        PriceCheck.Market market = System.currentTimeMillis() - bazaarSeenMs < MENU_FOR_MS ? bazaar : null;
        return market == null ? null : () -> market;
    }

    /** The item's price on the Auction House, asking SkyCofl in the background; null until it is known. */
    private static PriceCheck.Market auctionMarket(LowestBin.Item item) {
        if (!AlpakaConfig.instance.allowApiCalls) return null;
        LowestBin.Result lowest = LowestBin.get(item, LowestBin.ownUuid());
        AveragePrice.Result average = AveragePrice.get(item);
        if (lowest.state() != LowestBin.State.READY || average.state() != AveragePrice.State.READY) return null;
        return auctionMarket(lowest.each(), lowest.listings(), average.average(), item.count());
    }

    /**
     * The market for a Buy It Now auction: the lower of the lowest BIN and what the item sold for over
     * the last day. A few sellers can all ask too much for an item, and one that sold dear does not
     * make the others so. Null for an item with hardly any auctions.
     *
     * Both prices are the plain item's. For one with upgrades they are the least it is worth, and a
     * price far below even that is wrong all the more.
     */
    static PriceCheck.Market auctionMarket(double lowestEach, int listings, double averageEach, int count) {
        if (listings < MIN_LISTINGS || !(lowestEach > 0) || !(averageEach > 0)) return null;
        double price = Math.min(lowestEach, averageEach) * Math.max(1, count);
        return new PriceCheck.Market(PriceCheck.Side.SELL, price, price, Math.max(1, count), false);
    }
}
