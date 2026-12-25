package net.alpaka.addons.features.market;

import net.alpaka.addons.features.market.PriceCheck.Market;
import net.alpaka.addons.features.market.PriceCheck.Row;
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
        assertEquals("Price Far Too Low", w.title());
        assertEquals(List.of(new Row("You typed", "1.27", false), new Row("Market price each", "1,267,000", false),
                new Row("You would lose", "81.1m", true)), w.rows(false));
        assertEquals("Use 1.27m", w.fix());
        assertEquals("1270000", Coins.plain(w.suggestion(), true));
    }

    @Test
    void aMissingThousandIsCaught() {
        // The thread this is for: 320 typed for 320k.
        Warning w = check("320", sell(330_000, 300_000, 1_100));
        assertEquals("Use 320k", w.fix());
        assertEquals(new Row("You would lose", "363m", true), w.rows(false).get(2));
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
        assertEquals("Price Far Too High", w.title());
        assertEquals(List.of(new Row("You typed", "1,270,000,000", false), new Row("Market price each", "1,267,000", false),
                new Row("You would overpay", "2.54b", true)), w.rows(false));
        assertEquals("Use 1.27m", w.fix());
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
        assertEquals("Use 1.267m", check("126700", sell(1_267_000, 1_190_000, 64)).fix());
        assertEquals("Use 1.267m", check("12670000", buy(1_267_000, 64)).fix());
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
        assertTrue(Double.isNaN(w.loss()));
        assertEquals(2, w.rows(false).size());
        assertTrue(w.rows(false).stream().noneMatch(Row::cost));
    }

    @Test
    void anAuctionIsPricedAsAWhole() {
        Market stack = new Market(Side.SELL, 64 * 50_000, 64 * 50_000, 64, false);
        Warning w = check("3.2", stack);
        assertEquals(List.of(new Row("You typed", "3.2", false), new Row("Market price for 64", "3,200,000", false),
                new Row("You would lose", "3.2m", true)), w.rows(false));
        // A single item needs no word on what the price is for.
        assertEquals("Market price", check("5", new Market(Side.SELL, 5_000_000, 5_000_000, 1, false)).rows(false).get(1).label());
        assertNull(check("3.1m", stack));
    }

    @Test
    void theHintsNameTheTypedPrice() {
        Warning w = check("1.27", sell(1_267_000, 1_190_000, 64));
        assertEquals("Confirm twice to keep 1.27", w.keep(false).get(0));
        assertEquals("Confirm again to keep 1.27", w.keep(true).get(0));
        assertEquals(List.of("1.27 is far too low.", "Market price each: 1,267,000"), w.notSent());
    }

    @Test
    void theTableNeverRunsOverItsWidth() {
        // About what a letter takes in the menu's fonts.
        java.util.function.ToIntFunction<String> width = text -> text.length() * 6;
        Warning small = check("1.27", sell(1_267_000, 1_190_000, 64));
        Warning huge = check("126700000000", buy(12_670_000_000.0, 71_680));
        // Every digit counts here, so writing it with a "b" makes it no shorter.
        Warning uneven = check("126712345678", buy(12_671_234_567.8, 64));
        assertFalse(PriceWarning.fit(small, width, 170).stacked());
        assertEquals("Market price each", PriceWarning.fit(small, width, 170).rows().get(1).label());
        for (Warning w : List.of(small, huge, uneven)) {
            for (int room = 60; room <= 300; room++) {
                PriceWarning.Table table = PriceWarning.fit(w, width, room);
                assertEquals(3, table.rows().size());
                for (Row row : table.rows()) {
                    int label = width.applyAsInt(row.label());
                    int value = width.applyAsInt(row.value());
                    assertTrue(table.stacked() ? value <= room : label + value < room, row + " in " + room);
                }
            }
        }
        // As long as there is room for the digits, they are all there.
        assertEquals("126,700,000,000", PriceWarning.fit(huge, width, 90).rows().get(0).value());
        assertEquals("127b", PriceWarning.fit(uneven, width, 81).rows().get(0).value());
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
