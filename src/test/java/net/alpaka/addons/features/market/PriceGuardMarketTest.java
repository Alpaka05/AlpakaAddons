package net.alpaka.addons.features.market;

import net.alpaka.addons.features.market.BazaarPrices.Button;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where Price Guard gets the market's price from: the Bazaar's menus, worded as Hypixel does, and the Auction House. */
class PriceGuardMarketTest {
    private static final Button BUY_SPREAD = new Button("5% of Spread", List.of("Buy Order Setup", "",
            "Lowest sell price: 1,745.8 coins", "Highest buy price: 1,527.1 coins",
            "Spread = 1,745.8 - 1,527.1 = 218.7 coins", "", "Ordering: 160x", "Unit price: 1,538.0 coins", "",
            "Total: 246,080 coins", "", "Click to proceed!"));
    private static final Button BUY_CUSTOM = new Button("Custom Price", List.of("Buy Order Setup", "",
            "Set the price per unit you're willing", "to pay. Minimum 50% of the best order.", "", "Ordering: 1,160x", "",
            "Top Orders:", "- 1,527.1 coins each | 800x in 1 order", "- 1,527.0 coins each | 3,306x in 2 orders",
            "- 1,526.9 coins each | 1,004x in 1 order", "", "Click to specify!"));
    private static final Button SELL_SPREAD = new Button("10% of Spread", List.of("Sell Offer Setup", "",
            "Lowest sell price: 1,745.9 coins", "Highest buy price: 1,527.0 coins",
            "Spread = 1,745.9 - 1,527.0 = 218.9 coins", "", "Selling: 1x", "Unit price: 1,724.0 coins"));
    private static final Button SELL_CUSTOM = new Button("Custom Price", List.of("Sell Offer Setup", "",
            "Set the price per unit that you want.", "Up to 1.5x the best offer.", "", "Selling: 1x", "",
            "Top Offers:", "- 1,745.9 coins each | 468x from 1 offer", "- 1,747.3 coins each | 6,924x from 4 offers", "",
            "Click to specify!"));

    @Test
    void readsABuyOrder() {
        PriceCheck.Market m = BazaarPrices.read("How much do you want to pay?", List.of(BUY_SPREAD, BUY_CUSTOM));
        assertEquals(new PriceCheck.Market(PriceCheck.Side.BUY, 1745.8, 1745.8, 1160, true), m);
    }

    @Test
    void readsASellOffer() {
        PriceCheck.Market m = BazaarPrices.read("At what price are you selling?", List.of(SELL_SPREAD, SELL_CUSTOM));
        assertEquals(new PriceCheck.Market(PriceCheck.Side.SELL, 1745.9, 1527.0, 1, true), m);
    }

    @Test
    void readsAFlip() {
        Button flip = new Button("Flip Order", List.of("Directly create a new sell offer for", "160x products.", "",
                "Current unit price: 1,527.2 coins", "", "Top Offers:", "- 1,746.0 coins each | 3,069x from 1 offer",
                "- 1,747.0 coins each | 920x from 1 offer", "- 1,747.1 coins each | 2,796x from 2 offers"));
        PriceCheck.Market m = BazaarPrices.read("Order options", List.of(flip));
        assertEquals(new PriceCheck.Market(PriceCheck.Side.SELL, 1746.0, 1527.2, 160, true), m);
    }

    @Test
    void aThinMarketSaysNothing() {
        Button few = new Button("Custom Price", List.of("Selling: 1x", "Top Offers:", "- 1,745.9 coins each | 468x from 2 offers"));
        assertNull(BazaarPrices.read("At what price are you selling?", List.of(SELL_SPREAD, few)));
        // Without the spread there is no Buy Order to compare with.
        assertNull(BazaarPrices.read("At what price are you selling?", List.of(SELL_CUSTOM)));
        assertNull(BazaarPrices.read("At what price are you selling?", List.of()));
        assertNull(BazaarPrices.read("Order options", List.of()));
    }

    @Test
    void onlyThePriceMenusCount() {
        assertNull(BazaarPrices.read("How many do you want?", List.of(BUY_SPREAD, BUY_CUSTOM)));
        assertFalse(BazaarPrices.asksForPrice("How many do you want?"));
        assertTrue(BazaarPrices.asksForPrice("Order options"));
    }

    @Test
    void anAuctionTakesTheLowerPriceForTheWholeStack() {
        PriceCheck.Market m = PriceGuard.auctionMarket(50_000, 10, 60_000, 64);
        assertEquals(3_200_000.0, m.price());
        assertFalse(m.each());
        // Everyone asks far more than it sells for: a price near the sales is right.
        PriceCheck.Market dear = PriceGuard.auctionMarket(100_000_000, 3, 5_000_000, 1);
        assertNull(PriceCheck.check(5_000_000.0, dear));
        assertNotNull(PriceCheck.check(5.0, dear));
    }

    @Test
    void anAuctionWithoutAReliablePriceSaysNothing() {
        assertNull(PriceGuard.auctionMarket(50_000, 2, 60_000, 1));
        assertNull(PriceGuard.auctionMarket(Double.NaN, 0, 60_000, 1));
        assertNull(PriceGuard.auctionMarket(50_000, 10, Double.NaN, 1));
    }
}
