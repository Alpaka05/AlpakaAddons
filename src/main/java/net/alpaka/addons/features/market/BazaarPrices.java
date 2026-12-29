package net.alpaka.addons.features.market;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the Bazaar's own menu says about the order being set up, read right before it asks for a
 * custom price: how many, and the best offers and orders at that moment. Hypixel writes all of it
 * under the buttons of "How much do you want to pay?" and "At what price are you selling?", so the
 * market's price needs no request and no guess at which item it is.
 */
final class BazaarPrices {
    private BazaarPrices() {}

    /**
     * Fewer orders than this at the top of the list is a market where nobody agrees on a price, and a
     * single odd order would be taken for it.
     */
    static final int MIN_ORDERS = 3;

    /** One of the menu's buttons: its name and lore without color codes. */
    record Button(String name, List<String> lore) {}

    private static final String NUM = "([\\d,]+(?:\\.\\d+)?)";
    /** "- 1,745.9 coins each | 468x from 1 offer" */
    private static final Pattern LEVEL = Pattern.compile("- " + NUM + " coins each \\| ([\\d,]+)x (?:in|from) ([\\d,]+) .*");
    /** "Ordering: 160x", "Selling: 1x"; in a flip, "160x products." */
    private static final Pattern AMOUNT = Pattern.compile("(?:Ordering: |Selling: )?([\\d,]+)x(?: products?\\.?)?");
    private static final Pattern LOWEST_OFFER = Pattern.compile("Lowest sell price: " + NUM + " coins");
    private static final Pattern HIGHEST_ORDER = Pattern.compile("Highest buy price: " + NUM + " coins");
    /** What the order being flipped into an offer bought at. */
    private static final Pattern FLIP_PRICE = Pattern.compile("Current unit price: " + NUM + " coins");

    /** Whether a menu of this title leads to a price sign. */
    static boolean asksForPrice(String title) {
        return side(title) != null;
    }

    private static PriceCheck.Side side(String title) {
        return switch (title) {
            case "How much do you want to pay?" -> PriceCheck.Side.BUY;
            case "At what price are you selling?", "Order options" -> PriceCheck.Side.SELL;
            default -> null;
        };
    }

    /** Whether {@link #read} looks at this button, to spare the others' lore. */
    static boolean matters(String name) {
        return name.equals("Custom Price") || name.equals("Flip Order") || name.endsWith("% of Spread");
    }

    /**
     * The market for the price this menu is about to ask for; null for another menu, or one whose
     * prices say too little.
     */
    static PriceCheck.Market read(String title, List<Button> buttons) {
        PriceCheck.Side side = side(title);
        if (side == null) return null;
        String asking = title.equals("Order options") ? "Flip Order" : "Custom Price";
        long amount = 0;
        long orders = 0;
        double top = Double.NaN;
        double offer = Double.NaN;
        double order = Double.NaN;
        for (Button button : buttons) {
            boolean asks = button.name().equals(asking);
            if (!asks && !matters(button.name())) continue;
            for (String line : button.lore()) {
                String l = line.trim();
                Matcher m;
                if ((m = LOWEST_OFFER.matcher(l)).matches()) offer = number(m.group(1));
                else if ((m = HIGHEST_ORDER.matcher(l)).matches()) order = number(m.group(1));
                else if (!asks) continue;
                else if ((m = AMOUNT.matcher(l)).matches()) amount = (long) number(m.group(1));
                else if ((m = FLIP_PRICE.matcher(l)).matches()) order = number(m.group(1));
                else if ((m = LEVEL.matcher(l)).matches()) {
                    if (Double.isNaN(top)) top = number(m.group(1));
                    orders += (long) number(m.group(3));
                }
            }
        }
        // The list under the button is the offers' when selling. A flip names the best offer nowhere else.
        if (side == PriceCheck.Side.SELL && Double.isNaN(offer)) offer = top;
        if (orders < MIN_ORDERS || !(offer > 0) || !(order > 0)) return null;
        // What the item costs is its best offer either way: a Sell Offer competes with it, and a
        // Buy Order above it pays more than buying at once.
        double limit = side == PriceCheck.Side.SELL ? order : offer;
        return new PriceCheck.Market(side, offer, limit, amount, true);
    }

    private static double number(String text) {
        return Double.parseDouble(text.replace(",", ""));
    }
}
