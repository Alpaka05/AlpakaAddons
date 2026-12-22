package net.alpaka.addons.features.profile;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.ModVersion;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the dashboard asks other sites for, beside the profile itself.
 *
 * The profile comes from Hypixel through the AlpakaAddons API ({@link AlpakaApi}). Here is the
 * rest: the history other sites kept - Soopy (api.soopy.dev) one of networth, SkyBlock level,
 * Catacombs, slayers and skills going back years, SkyKings one a day for the players it tracks -
 * which gives the graphs their past from the first look; the collection tiers and the running
 * Bingo event from Hypixel's public resources, which need no key; and files of the NEU repository.
 *
 * Answers are kept for a while, so flipping pages costs nothing, and requests are spaced out. Only
 * used while Network Features is on: every request of the dashboard checks {@link #allowed}, and
 * with the switch off each one fails at once, without anything sent.
 */
public final class ProfileApi {
    private ProfileApi() {}

    static final String SOOPY = "https://api.soopy.dev";
    static final String SKYKINGS = "https://api.skykings.net";
    static final String HYPIXEL_RESOURCES = "https://api.hypixel.net/v2/resources/skyblock";
    /** The sites the dashboard's footer offers to open the profile on. */
    public static final String ELITE_SITE = "https://elitebot.dev/@";
    public static final String SKYCRYPT_SITE = "https://sky.shiiyu.moe/stats/";
    public static final String SKYKINGS_SITE = "https://skykings.net/profilestats/";

    private static final long FRESH_MS = 60_000L;
    /** The least time between two requests. */
    private static final long SPACING_MS = 250L;

    /** Thrown into a future when a player, a profile or a file doesn't exist. */
    public static final class NotFound extends RuntimeException {
        NotFound(String message) {
            super(message, null, false, false);
        }
    }

    /** Thrown into a future, without asking anyone, while Network Features is off. */
    public static final class NetworkOff extends RuntimeException {
        NetworkOff() {
            super("Network Features is off.", null, false, false);
        }
    }

    /** Whether the player allows the mod to go online; the README promises nothing is sent otherwise. */
    static boolean allowed() {
        return AlpakaConfig.instance.allowApiCalls;
    }

    /** An answer and how long it may be handed out again, after which it is dropped. */
    private record Cached(long at, long keepMs, CompletableFuture<JsonElement> future) {}

    private static final Map<String, Cached> CACHE = new ConcurrentHashMap<>();
    private static HttpClient client;
    private static HttpClient keyedClient;
    private static long nextSlot = 0L;

    private static synchronized HttpClient client() {
        if (client == null) client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        return client;
    }

    /**
     * For requests that carry the player's own key. Follows no redirect, since the client would send
     * the key along to wherever it points, even another host; a redirect counts as a failed request.
     */
    private static synchronized HttpClient keyedClient() {
        if (keyedClient == null) keyedClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return keyedClient;
    }

    /** A request to hand out, and whether the caller made it and so has to send it. */
    private record Claim(CompletableFuture<JsonElement> future, boolean send) {}

    /**
     * The answer for this URL if one younger than {@code freshMs} is cached, else a new request put
     * in its place, in one step: two callers at the same moment share one request instead of both
     * sending it. Every answer past its time is dropped first. Without that the cache would grow
     * with every player looked at, and SkyKings' history alone is megabytes. A dropped request
     * still in flight completes for whoever already holds it.
     */
    private static Claim claim(String url, long now, long freshMs, long keepMs) {
        CACHE.values().removeIf(c -> now - c.at() >= c.keepMs());
        Cached[] made = new Cached[1];
        Cached current = CACHE.compute(url, (k, c) -> {
            if (c != null && freshMs > 0 && now - c.at() < freshMs && reusable(c.future())) return c;
            made[0] = new Cached(now, keepMs, new CompletableFuture<>());
            return made[0];
        });
        return new Claim(current.future(), current == made[0]);
    }

    /**
     * Whether a cached request can be handed out again: one still running or answered, and a
     * NotFound, which is kept on purpose so a missing player or file isn't asked for again at once.
     * Other failures are dropped from the cache when they happen; this only guards against one
     * caught in between.
     */
    static boolean reusable(CompletableFuture<?> future) {
        if (!future.isCompletedExceptionally()) return true;
        return future.state() == java.util.concurrent.Future.State.FAILED && future.exceptionNow() instanceof NotFound;
    }

    /** Drops this request from the cache, but not a newer one for the same URL that replaced it. */
    private static void forget(String url, CompletableFuture<JsonElement> future) {
        CACHE.computeIfPresent(url, (k, c) -> c.future() == future ? null : c);
    }

    /** How long an answer asked for with {@code freshMs} can still be handed out: at least a minute. */
    private static long keepMs(long freshMs) {
        return Math.max(freshMs, FRESH_MS);
    }

    /**
     * One page of Soopy's stat history for a profile: about a hundred snapshots, newest first, page 0
     * the most recent. Soopy has kept these for years for every profile looked up through it. An
     * empty page is the end.
     */
    static CompletableFuture<JsonElement> soopyHistory(String uuid, String profileId, int page) {
        // The first page "realtime", as Soopy's own site asks for it: Soopy reads the profile now
        // and adds that as its newest snapshot, which is what lines its networth up with the dashboard's.
        String url = SOOPY + "/skyblock/stathistory/" + encode(uuid) + "/" + encode(profileId) + "/" + page + (page == 0 ? "/realtime" : "");
        return get(url, 10 * FRESH_MS);
    }

    /**
     * A player's history at SkyKings, which records the players of every guild on its leaderboard
     * about once a day: skills, slayers, Catacombs, networth and more, per profile. Needs the
     * player's own key; nearly three megabytes, so kept for half an hour.
     */
    static CompletableFuture<JsonElement> skykingsUser(String uuid, String key) {
        if (!allowed()) return CompletableFuture.failedFuture(new NetworkOff());
        String url = SKYKINGS + "/leaderboard/user?uuid=" + encode(uuid);
        // Kept per key as well: a corrected key must not be handed the running request of the wrong one.
        String cacheKey = url + "\n" + key;
        Claim claim = claim(cacheKey, System.currentTimeMillis(), 30 * FRESH_MS, 30 * FRESH_MS);
        CompletableFuture<JsonElement> future = claim.future();
        if (!claim.send()) return future;
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(40))
                    .header("User-Agent", "AlpakaAddons/" + ModVersion.mod())
                    .header("Authorization", key)
                    .GET()
                    .build();
        } catch (RuntimeException bad) {
            // A key with a line break, say, is refused as a header: a failed request, not a stuck one.
            forget(cacheKey, future);
            future.completeExceptionally(bad);
            return future;
        }
        keyedClient().sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((response, error) -> {
            if (error != null || response == null) {
                forget(cacheKey, future);
                future.completeExceptionally(error != null ? error : new IllegalStateException("no response"));
                return;
            }
            int status = response.statusCode();
            if (status / 100 == 3) {
                forget(cacheKey, future);
                future.completeExceptionally(new IllegalStateException("SkyKings answered with a redirect, which isn't followed with your key."));
            } else if (status == 401 || status == 403) {
                forget(cacheKey, future);
                future.completeExceptionally(new IllegalStateException("SkyKings didn't accept the API key."));
            } else if (status == 404) {
                future.completeExceptionally(new NotFound("SkyKings doesn't track this player."));
            } else if (status == 429) {
                forget(cacheKey, future);
                future.completeExceptionally(new IllegalStateException("SkyKings' request limit is reached; try again in a few minutes."));
            } else if (status / 100 != 2) {
                forget(cacheKey, future);
                future.completeExceptionally(new IllegalStateException("SkyKings answered " + status + "."));
            } else {
                try {
                    future.complete(JsonParser.parseString(response.body()));
                } catch (RuntimeException parse) {
                    forget(cacheKey, future);
                    future.completeExceptionally(parse);
                }
            }
        });
        return future;
    }

    /**
     * Once the game is up: renews the AlpakaAddons API login of a player who used the dashboard
     * before, so opening it doesn't wait for the login. See {@code AlpakaApi.warmUp}. The dashboard's
     * history file is read in the background then too, so the render thread never waits for it.
     */
    public static void warmUpLogin() {
        AlpakaApi.warmUp();
        ProfileHistory.preload();
    }

    /** The current or last Bingo event, with its start and end. */
    static CompletableFuture<JsonElement> bingo() {
        return get(HYPIXEL_RESOURCES + "/bingo", 60 * FRESH_MS);
    }

    /** A file of the NEU item repository, as text; see {@link PetIcons}. */
    static CompletableFuture<String> neuItem(String url) {
        if (!allowed()) return CompletableFuture.failedFuture(new NetworkOff());
        // Not spaced out like the other requests: GitHub serves these files from its CDN, and a
        // page of pets asks for dozens at once.
        CompletableFuture<String> future = new CompletableFuture<>();
        CompletableFuture.runAsync(() -> {
            // Asked again once the task runs: Network Features may have been switched off meanwhile.
            if (!allowed()) {
                future.completeExceptionally(new NetworkOff());
                return;
            }
            HttpRequest request;
            try {
                request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(20))
                        .header("User-Agent", "AlpakaAddons/" + ModVersion.mod())
                        .GET()
                        .build();
            } catch (RuntimeException bad) {
                // Thrown here, the future would never complete and the item never be asked for again.
                future.completeExceptionally(bad);
                return;
            }
            client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((response, error) -> {
                if (error != null || response == null) {
                    future.completeExceptionally(error != null ? error : new IllegalStateException("no response"));
                } else if (response.statusCode() == 404) {
                    future.completeExceptionally(new NotFound("No such item."));
                } else if (response.statusCode() / 100 != 2) {
                    future.completeExceptionally(new IllegalStateException("Answered " + response.statusCode()));
                } else {
                    future.complete(response.body());
                }
            });
        });
        return future;
    }

    /** Every collection with its tiers, from Hypixel's resources. Changes with game updates only. */
    static CompletableFuture<JsonElement> collections() {
        return get(HYPIXEL_RESOURCES + "/collections", 6 * 60 * FRESH_MS);
    }

    private static CompletableFuture<JsonElement> get(String url, long freshMs) {
        return get(url, freshMs, SPACING_MS);
    }

    private static CompletableFuture<JsonElement> get(String url, long freshMs, long spacingMs) {
        // Before the cache too, and nothing is kept, so the switch turned on later loads afresh.
        if (!allowed()) return CompletableFuture.failedFuture(new NetworkOff());
        long now = System.currentTimeMillis();
        Claim claim = claim(url, now, freshMs, keepMs(freshMs));
        CompletableFuture<JsonElement> future = claim.future();
        if (!claim.send()) return future;
        long delay = reserveSlot(now, spacingMs);
        CompletableFuture.delayedExecutor(delay, java.util.concurrent.TimeUnit.MILLISECONDS).execute(() -> send(url, future));
        return future;
    }

    /** A part of a URL that came from an answer, so it can't change the path or the query. */
    static String encode(String part) {
        return URLEncoder.encode(String.valueOf(part), StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static synchronized long reserveSlot(long now, long spacingMs) {
        long slot = Math.max(now, nextSlot);
        nextSlot = slot + spacingMs;
        return slot - now;
    }

    private static void send(String url, CompletableFuture<JsonElement> future) {
        // Requests were spaced out; Network Features switched off meanwhile stops the ones not sent yet.
        if (!allowed()) {
            forget(url, future);
            future.completeExceptionally(new NetworkOff());
            return;
        }
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "AlpakaAddons/" + ModVersion.mod())
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (RuntimeException bad) {
            // Run on the delayed executor: thrown, it would leave the future and its cache entry hanging.
            forget(url, future);
            future.completeExceptionally(bad);
            return;
        }
        client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).orTimeout(60, java.util.concurrent.TimeUnit.SECONDS).whenComplete((response, error) -> {
            if (error != null || response == null) {
                AlpakaAddons.LOGGER.debug("Profile request to {} failed: {}", url, error);
                forget(url, future);
                future.completeExceptionally(error != null ? error : new IllegalStateException("no response"));
                return;
            }
            int status = response.statusCode();
            if (status == 404) {
                // Not worth asking again a moment later, so it stays cached like an answer.
                future.completeExceptionally(new NotFound("Not found."));
                return;
            }
            if (status < 200 || status >= 300) {
                AlpakaAddons.LOGGER.debug("Profile request to {} answered {}", url, status);
                forget(url, future);
                future.completeExceptionally(new IllegalStateException(status == 429
                        ? "Too many requests. Try again in a minute."
                        : "Answered " + status + "."));
                return;
            }
            try {
                future.complete(JsonParser.parseString(response.body()));
            } catch (RuntimeException parse) {
                forget(url, future);
                future.completeExceptionally(parse);
            }
        });
    }
}
