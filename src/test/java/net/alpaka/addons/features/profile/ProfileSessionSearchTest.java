package net.alpaka.addons.features.profile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The halving searches of the networth stitching give what a walk along the series gave. */
class ProfileSessionSearchTest {

    private static List<ProfileHistory.Point> series(Random random, int n) {
        List<ProfileHistory.Point> points = new ArrayList<>();
        long t = 1_000;
        for (int i = 0; i < n; i++) {
            // Repeated times too, as two sources looking at the same moment leave them.
            t += random.nextInt(3) == 0 ? 0 : 1 + random.nextInt(50);
            points.add(new ProfileHistory.Point(t, random.nextDouble() * 100));
        }
        return points;
    }

    private static double valueAtByWalking(List<ProfileHistory.Point> points, long t) {
        ProfileHistory.Point first = points.get(0), last = points.get(points.size() - 1);
        if (t <= first.timeMs()) return first.value();
        if (t >= last.timeMs()) return last.value();
        for (int i = 1; i < points.size(); i++) {
            ProfileHistory.Point b = points.get(i);
            if (b.timeMs() < t) continue;
            ProfileHistory.Point a = points.get(i - 1);
            if (b.timeMs() == a.timeMs()) return b.value();
            double f = (t - a.timeMs()) / (double) (b.timeMs() - a.timeMs());
            return a.value() + (b.value() - a.value()) * f;
        }
        return last.value();
    }

    @Test
    void searchesMatchAWalk() {
        Random random = new Random(42);
        for (int round = 0; round < 50; round++) {
            List<ProfileHistory.Point> points = series(random, 1 + random.nextInt(40));
            long end = points.get(points.size() - 1).timeMs() + 100;
            for (long t = 900; t < end; t++) {
                assertEquals(valueAtByWalking(points, t), ProfileSession.valueAt(points, t), 1e-9, "valueAt " + t);
                long nearest = Long.MAX_VALUE;
                int after = points.size();
                for (int i = 0; i < points.size(); i++) {
                    nearest = Math.min(nearest, Math.abs(points.get(i).timeMs() - t));
                    if (after == points.size() && points.get(i).timeMs() > t) after = i;
                }
                assertEquals(nearest, ProfileSession.distance(points, t), "distance " + t);
                assertEquals(after, ProfileSession.firstAfter(points, t), "firstAfter " + t);
            }
        }
    }
}
