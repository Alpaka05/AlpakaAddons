package net.alpaka.addons.features.market;

import net.alpaka.addons.features.market.PriceCheck.Market;
import net.alpaka.addons.features.market.PriceCheck.Side;
import net.alpaka.addons.features.market.PriceCheck.Warning;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PriceCheckTest {
    private static Market sell(double offer, double order, long amount) {
        return new Market(Side.SELL, offer, order, amount, true);
    }

    private static Market buy(double offer, long amount) {
        return new Market(Side.BUY, offer, offer, amount, true);
    }

    private static Warning check(String typed, Market market) {
        return PriceCheck.check(Coins.parseInput(typed), market);
    }

    @Test
    void aMissingMillionIsCaught() {
        Warning w = check("1.27", sell(1_267_000, 1_190_000, 64));
        assertEquals(List.of("1.27 coins each. Market: 1,267,000.", "You would lose about 81.1m."), w.lines());
        assertEquals("Did you mean 1.27m?", w.question());
        assertEquals("1270000", Coins.plain(w.suggestion(), true));
    }

    @Test
    void aMissingThousandIsCaught() {
        // The thread this is for: 320 typed for 320k.
        Warning w = check("320", sell(330_000, 300_000, 1_100));
        assertEquals("Did you mean 320k?", w.question());
        assertEquals("You would lose about 363m.", w.lossLine());
    }

    @Test
    void normalPricesPass() {
        Market market = sell(1_267_000, 1_190_000, 64);
        for (String typed : List.of("1.27m", "1267000", "1.2m", "1,190,000", "900k", "500k")) assertNull(check(typed, market), typed);
        for (String typed : List.of("1.27m", "1m", "3m")) assertNull(check(typed, buy(1_267_000, 64)), typed);
    }

    @Test
    void theHarmlessDirectionPasses() {
        assertNull(check("1.27b", sell(1_267_000, 1_190_000, 64)));
        assertNull(check("1.27", buy(1_267_000, 64)));
    }

    @Test
    void payingFarTooMuchIsCaught() {
        Warning w = check("1.27b", buy(1_267_000, 2));
        assertEquals("1,270,000,000 coins each. Market: 1,267,000.", w.priceLine());
        assertEquals("You would overpay by about 2.54b.", w.lossLine());
        assertEquals("Did you mean 1.27m?", w.question());
    }

    @Test
    void sellingAboveTheBestOrderIsNeverASlip() {
        // Offers far over the orders: anything between the two is a fair try.
        Market wide = sell(1_000_000, 100_000, 64);
        assertNull(check("200k", wide));
        assertNotNull(check("50k", wide));
    }

    @Test
    void oneDigitTooFewOrTooMany() {
        assertEquals("Did you mean 1.267m?", check("126700", sell(1_267_000, 1_190_000, 64)).question());
        assertEquals("Did you mean 1.267m?", check("12670000", buy(1_267_000, 64)).question());
    }

    @Test
    void noSuggestionThatDoesNotFit() {
        Warning w = check("5", sell(1_267_000, 1_190_000, 64));
        assertFalse(w.hasSuggestion());
        // Twice the market at most, so no other digit of the number changes.
        assertTrue(check("2", sell(1_267_000, 1_190_000, 64)).hasSuggestion());
    }

    @Test
    void smallChangeIsNotWorthAWarning() {
        assertNull(check("1", sell(5, 4, 64)));
        assertNotNull(check("1", sell(5, 4, 71_680)));
    }

    @Test
    void theLossNeedsTheAmount() {
        Warning w = check("1.27", sell(1_267_000, 1_190_000, 0));
        assertNull(w.lossLine());
        assertEquals(1, w.lines().size());
    }

    @Test
    void anAuctionIsPricedAsAWhole() {
        Market stack = new Market(Side.SELL, 64 * 50_000, 64 * 50_000, 64, false);
        Warning w = check("3.2", stack);
        assertEquals("3.2 coins for all 64. Market: 3,200,000.", w.priceLine());
        assertEquals("You would lose about 3.2m.", w.lossLine());
        assertNull(check("3.1m", stack));
    }

    @Test
    void nothingToCompareIsNoWarning() {
        assertNull(check("1", null));
        assertNull(check("abc", sell(1_267_000, 1_190_000, 64)));
        assertNull(check("0", sell(1_267_000, 1_190_000, 64)));
        assertNull(check("1", sell(Double.NaN, Double.NaN, 64)));
    }

    @Test
    void shortFormsReadBackAsTheSameNumber() {
        for (double coins : new double[] {1.27, 950, 320_000, 1_270_000, 1_267_123, 2_500_000_000.0}) {
            assertEquals(coins, Coins.parseInput(PriceCheck.shortForm(coins)), 0.001);
        }
        assertEquals("320k", PriceCheck.shortForm(320_000));
        assertEquals("2.5b", PriceCheck.shortForm(2_500_000_000.0));
    }
}
