package net.alpaka.addons.features.profile;

import java.util.List;

/** Test-only bridge for equivalence tests on optimized profile helpers. */
public final class ProfileEquivalenceBridge {
    private ProfileEquivalenceBridge() {}

    public static int profileChartNearest(List<ProfileHistory.Point> points, long time) {
        return ProfileChart.nearest(points, time);
    }
}
