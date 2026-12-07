package net.alpaka.addons.features.dungeon.puzzle;

import java.io.IOException;

public final class DungeonPerfBridge {
    private DungeonPerfBridge() {}

    public static WaterBoardSolutions shippedWaterBoardSolutions() throws IOException {
        return WaterBoardSolutionsTest.shipped();
    }
}
