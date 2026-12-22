package net.alpaka.addons.features.profile;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileApiCacheTest {

    @Test
    void aNotFoundIsKeptLikeAnAnswer() {
        assertTrue(ProfileApi.reusable(new CompletableFuture<>()));
        assertTrue(ProfileApi.reusable(CompletableFuture.completedFuture(null)));
        // SkyKings' 404 for a player it doesn't track: not asked for again until it runs out.
        assertTrue(ProfileApi.reusable(CompletableFuture.failedFuture(new ProfileApi.NotFound("Not found."))));
        assertFalse(ProfileApi.reusable(CompletableFuture.failedFuture(new IllegalStateException("Answered 500."))));
        CompletableFuture<Object> cancelled = new CompletableFuture<>();
        cancelled.cancel(false);
        assertFalse(ProfileApi.reusable(cancelled));
    }
}
