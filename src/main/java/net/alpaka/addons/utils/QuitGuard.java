package net.alpaka.addons.utils;

import net.alpaka.addons.AlpakaAddons;
import net.minecraft.util.Util;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the game from crashing when it is quit in the middle of a resource reload.
 *
 * Minecraft.close() frees the FreeType library and the graphics device without looking at the
 * background workers. A reload still running there - leaving a server with a resource pack starts
 * one - loads glyphs of the mod's TrueType fonts or creates pipelines on what was just freed, which
 * ends in a native crash instead of a clean exit. Vanilla has no TrueType font of its own, so without
 * the mod it hardly ever happens.
 */
public final class QuitGuard {
    /** The longest quitting waits. A worker stuck for good must not keep the game from closing. */
    private static final long MAX_WAIT_MS = 5_000L;

    private QuitGuard() {}

    /**
     * Waits until the background workers have nothing left to do. The reload's own steps on the main
     * thread are not run meanwhile, so what the workers are at now is all that is waited for.
     */
    public static void awaitWorkers() {
        long start = System.nanoTime();
        boolean idle = awaitIdle(Util.backgroundExecutor().service(), MAX_WAIT_MS);
        long waitedMs = (System.nanoTime() - start) / 1_000_000L;
        if (!idle) {
            AlpakaAddons.LOGGER.warn("Background workers were still busy after {} ms, quitting anyway", waitedMs);
        } else if (waitedMs >= 50L) {
            AlpakaAddons.LOGGER.info("Waited {} ms for background workers before quitting", waitedMs);
        }
    }

    /** Whether the pool ran out of work within the time. Any other kind of executor counts as idle. */
    static boolean awaitIdle(ExecutorService service, long maxWaitMs) {
        // On a machine with a single core vanilla's executor runs everything on the calling thread.
        if (!(service instanceof ForkJoinPool pool)) return true;
        return pool.awaitQuiescence(maxWaitMs, TimeUnit.MILLISECONDS);
    }
}
