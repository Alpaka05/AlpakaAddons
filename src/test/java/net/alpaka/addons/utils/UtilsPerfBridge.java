package net.alpaka.addons.utils;

/** Test-only bridge exposing package-private SkyblockUtils methods to the performance benchmark suite. */
public final class UtilsPerfBridge {
    private UtilsPerfBridge() {}

    public static boolean isEndIslandZoneLine(String line) {
        return SkyblockUtils.isEndIslandZoneLine(line);
    }
}
