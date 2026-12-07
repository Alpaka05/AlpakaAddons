package net.alpaka.addons.features.market;

import java.util.List;

/** Test-only bridge for equivalence tests on optimized market helpers. */
public final class MarketEquivalenceBridge {
    private MarketEquivalenceBridge() {}

    public static List<PriceHistory.Point> parseBazaar(String json) {
        return PriceHistory.parseBazaar(json);
    }

    public static int priceGraphNearest(List<PriceHistory.Point> points, long time) {
        return PriceGraph.nearest(points, time);
    }
}
