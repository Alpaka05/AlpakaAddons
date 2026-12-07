package net.alpaka.addons.features.profile;

import java.util.List;

/** Test-only bridge exposing package-private profile methods to the performance benchmark suite. */
public final class ProfilePerfBridge {
    private ProfilePerfBridge() {}

    public static List<ProfileHistory.Point> stitch(List<List<ProfileHistory.Point>> byPriority, long maxGapMs) {
        return ProfileSession.stitch(byPriority, maxGapMs);
    }
}
