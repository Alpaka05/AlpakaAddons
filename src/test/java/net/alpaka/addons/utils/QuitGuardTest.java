package net.alpaka.addons.utils;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuitGuardTest {
    @Test
    void waitsForRunningWorkAndWhatItStarts() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(2)) {
            CountDownLatch running = new CountDownLatch(1);
            AtomicBoolean followUpDone = new AtomicBoolean();
            pool.execute(() -> {
                running.countDown();
                sleep(100);
                pool.execute(() -> {
                    sleep(100);
                    followUpDone.set(true);
                });
            });
            running.await();
            assertTrue(QuitGuard.awaitIdle(pool, 10_000));
            assertTrue(followUpDone.get());
        }
    }

    @Test
    void givesUpOnAStuckWorker() throws Exception {
        try (ForkJoinPool pool = new ForkJoinPool(2)) {
            CountDownLatch running = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            pool.execute(() -> {
                running.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            running.await();
            assertFalse(QuitGuard.awaitIdle(pool, 50));
            release.countDown();
        }
    }

    @Test
    void otherExecutorsAreNotWaitedFor() {
        try (ExecutorService single = Executors.newSingleThreadExecutor()) {
            assertTrue(QuitGuard.awaitIdle(single, 0));
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
