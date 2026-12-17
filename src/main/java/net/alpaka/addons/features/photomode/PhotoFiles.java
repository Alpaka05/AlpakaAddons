package net.alpaka.addons.features.photomode;

import java.io.File;

/** Where photos go and what they are called. */
final class PhotoFiles {
    private PhotoFiles() {}

    /** {@code screenshots/alpaka} in the game folder, beside the game's own screenshots. */
    static File folder(File gameDir) {
        return new File(new File(gameDir, "screenshots"), "alpaka");
    }

    /**
     * The first free name for a photo taken at {@code stamp} (the game's own
     * "2026-12-15_14.03.22" form): the stamp itself, then "_2", "_3" and so on for photos taken
     * within the same second, as vanilla names its screenshots.
     */
    static File next(File folder, String stamp) {
        for (int count = 1; ; count++) {
            File file = new File(folder, stamp + (count == 1 ? "" : "_" + count) + ".png");
            if (!file.exists()) return file;
        }
    }
}
