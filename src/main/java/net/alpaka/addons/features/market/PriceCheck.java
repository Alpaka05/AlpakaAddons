package net.alpaka.addons.features.market;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Whether a typed price is so far off the market that it can only be a slip, such as "1.27" for
 * "1.27m". Numbers in, numbers out: where the market's price comes from is {@link PriceGuard}'s, and
 * holding the sign back is the two sign editors'.
 *
 * Only the direction that costs the player counts: selling too cheap and paying too much.
 */
public final class PriceCheck {
    private PriceCheck() {}

    /**
     * How far off a price has to be. Undercutting is a matter of percents, and even an item sold in a
     * hurry goes for more than a third; the slips this is for, a missing "k" or a digit too few, are
     * off by ten times and more.
     */
    static final double FACTOR = 3.0;
    /** A slip that loses less than this is not worth a second Enter. */
    static final double MIN_LOSS = 10_000.0;
    /** How near the market a suggested price has to be, as a factor either way. */
    static final double NEAR = 2.0;

    public enum Side { SELL, BUY }

    /**
     * What the price is held against.
     *
     * @param price  the market's price, for what the sign asks for: one item on the Bazaar, the whole
     *               stack on the Auction House
     * @param limit  a price on the good side of this is never a slip, however far from {@code price}:
     *               for a Sell Offer the best Buy Order, as selling above it beats selling at once
     * @param count  how many are traded; 0 when not known
     * @param each   whether the sign asks for the price of one, rather than of all of them
     */
    public record Market(Side side, double price, double limit, long count, boolean each) {}

    /**
     * A price that looks like a slip.
     *
     * @param loss       about how many coins it costs the player; NaN when the amount is not known
     * @param suggestion the price that was probably meant; NaN without a likely one
     */
    public record Warning(double value, Market market, double loss, double suggestion) {
        public boolean hasSuggestion() {
            return !Double.isNaN(suggestion);
        }

        /** "Price Far Too Low": what is wrong, in as few words as it takes. */
        public String title() {
            return "Price " + verdict();
        }

        /** The title where even that has no room: "Far Too Low". */
        public String verdict() {
            return market.side() == Side.SELL ? "Far Too Low" : "Far Too High";
        }

        /**
         * The numbers to compare, each in full: what was typed, what the market pays, and what the
         * difference costs, which is left out when the amount is not known.
         *
         * @param brief shorter labels, for a narrow place
         */
        public List<Row> rows(boolean brief) {
            // What both prices are for: one item, or the whole stack.
            String per = market.each() ? " each" : market.count() > 1 ? " for " + Coins.full(market.count()) : "";
            List<Row> rows = new ArrayList<>();
            rows.add(new Row(brief ? "Typed" : "You typed", number(value), false));
            rows.add(new Row((brief ? "Market" : "Market price") + per, number(market.price()), false));
            if (!Double.isNaN(loss)) {
                String costs = market.side() == Side.SELL ? "lose" : "overpay";
                rows.add(new Row((brief ? "You " : "You would ") + costs, Coins.compact(loss).toLowerCase(Locale.ROOT), true));
            }
            return rows;
        }

        /** "Use 1.27m", on the button that does. */
        public String fix() {
            return "Use " + shortForm(suggestion);
        }

        /** How to use the typed price all the same, the shorter wording second. */
        public List<String> keep(boolean held) {
            String confirm = held ? "Confirm again to keep " : "Confirm twice to keep ";
            return List.of(confirm + shortForm(value), confirm + "it");
        }

        /** What the notice says once the sign closed without the price. */
        public List<String> notSent() {
            Row market = rows(false).get(1);
            return List.of(number(value) + " is " + verdict().toLowerCase(Locale.ROOT) + ".", market.label() + ": " + market.value());
        }
    }

    /**
     * One line of the comparison.
     *
     * @param cost whether this is what the slip costs, rather than a price
     */
    public record Row(String label, String value, boolean cost) {}

    /** The warning for this price, or null if it is fine or there is nothing to hold it against. */
    public static Warning check(Double value, Market market) {
        if (value == null || market == null || !(value > 0) || !(market.price() > 0)) return null;
        if (!offBy(value, market)) return null;
        double each = Math.abs(market.price() - value);
        long times = market.each() ? market.count() : 1;
        double loss = times > 0 ? each * times : Double.NaN;
        if (loss < MIN_LOSS) return null;
        return new Warning(value, market, loss, suggest(value, market));
    }

    private static boolean offBy(double value, Market market) {
        return market.side() == Side.SELL
                ? value * FACTOR < market.price() && value < market.limit()
                : value > market.price() * FACTOR && value > market.limit();
    }

    /**
     * Powers of ten a slip is off by: a missing, wrong or doubled k, m or b, or one digit too many or
     * too few.
     */
    private static final int[] SLIPS = {3, 6, 9, 1, -1, -3, -6, -9};

    /** The typed digits at the size that puts them near the market; NaN if no single slip does. */
    private static double suggest(double value, Market market) {
        for (int power : SLIPS) {
            double meant = BigDecimal.valueOf(value).movePointRight(power).doubleValue();
            // Under a coin the digits typed would be rounded away on the sign.
            if (meant < 1) continue;
            if (meant * NEAR >= market.price() && meant <= market.price() * NEAR && !offBy(meant, market)) return meant;
        }
        return Double.NaN;
    }

    /** "1.27m", "320k", "950": exactly this many coins, as a player would type it. */
    public static String shortForm(double value) {
        BigDecimal coins = new BigDecimal(Coins.plain(value, true));
        int power = value >= 1e9 ? 9 : value >= 1e6 ? 6 : value >= 1e3 ? 3 : 0;
        String suffix = switch (power) {
            case 9 -> "b";
            case 6 -> "m";
            case 3 -> "k";
            default -> "";
        };
        return coins.movePointLeft(power).stripTrailingZeros().toPlainString() + suffix;
    }

    /** With thousands separators, and the decimals a small price has. */
    public static String number(double value) {
        return value < 1000 ? Coins.plain(value, true) : Coins.full(value);
    }
}
