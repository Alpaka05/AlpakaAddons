package net.alpaka.addons.features.profile;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Everything the dashboard knows about one player, filled in the background: the player, their
 * profiles and the chosen profile in one answer of the AlpakaAddons API, which reads them from
 * Hypixel; then the profile's museum, the networth once prices are there, and the history other
 * sites kept. The screen reads it every frame and never waits for it.
 *
 * The player's own profile is on screen at once: the last look at it is kept on disk
 * ({@link ProfileCache}) and shown while the new one is on its way, marked as refreshing.
 */
public final class ProfileSession {

    public enum State { LOADING, READY, FAILED }

    /** A profile of the player's; {@code members} counts who is still on it, so above 1 it is a co-op. */
    public record ProfileRef(String id, String name, String gameMode, boolean selected, int members) {}

    /** What was asked for: a name or a UUID. */
    public final String query;
    /** Whether this is the player's own account, whose visits are remembered. */
    public final boolean own;

    public volatile State state = State.LOADING;
    public volatile String error;
    public volatile String uuid;
    public volatile String playerName;
    /** The texture hash of the player's skin, for the face in the header. */
    public volatile String skinHash;
    public volatile List<ProfileRef> profiles = List.of();
    public volatile String profileId;
    public volatile ProfileData data;
    /** The numbers at the previous visit, for "since your last visit"; null on the first. */
    public volatile ProfileHistory.Snapshot previousVisit;
    public volatile boolean refreshing;
    /** Whether the player is online and where; null until it is known, or when it couldn't be. */
    public volatile PlayerStatus status;
    /** Whose status that is and when it was asked for, so switching profiles doesn't ask again. */
    private volatile String statusFor;
    private volatile long statusAskedAt;

    public volatile State networthState;
    public volatile JsonElement networth;
    public volatile State collectionsState;
    public volatile JsonElement collections;

    /** The API's answer the profile on show was read from, kept to read it again once more is known. */
    private volatile JsonElement answer;
    /** Every inventory of the profile on show, by name; the museum joins them when it arrives. */
    private volatile Map<String, JsonElement> inventories = Map.of();
    /** How asking for the museum of the profile on show went; null before the profile is there. */
    private volatile State museumState;
    /** Counts the loads begun; an answer to one that another has followed is dropped. */
    private final java.util.concurrent.atomic.AtomicInteger loads = new java.util.concurrent.atomic.AtomicInteger();
    /** Whether what is on show is the last look kept on disk, until the new one is there. */
    private volatile boolean provisional;
    /**
     * Counts up whenever what the networth is made of changes - another profile, a refresh, the
     * museum arriving - and which of those states the networth on show was worked out from.
     */
    private final java.util.concurrent.atomic.AtomicInteger worthWanted = new java.util.concurrent.atomic.AtomicInteger(1);
    private volatile int worthDone;
    private volatile boolean networthRunning;

    /** Soopy's stat history, by metric id; filled in page by page after the profile. */
    private volatile Map<String, List<ProfileHistory.Point>> soopySeries = Map.of();
    /** Soopy's pages so far and when the first was asked for, to line its networth up again later. */
    private volatile List<JsonElement> soopyPages = List.of();
    private volatile long soopyAskedAt;
    /** Whether Soopy's pages are still coming in. */
    public volatile boolean historyLoading;
    /** SkyKings' history, by metric id, when the player set a key. */
    private volatile Map<String, List<ProfileHistory.Point>> skykingsSeries = Map.of();
    private volatile JsonElement skykingsAnswer;
    /** What came of asking SkyKings, for the source note: null without a key. */
    public volatile String skykingsNote;
    /** Whether SkyKings' history of the profile on show has arrived. */
    private volatile boolean skykingsReady;
    /**
     * Count the SkyKings requests and Soopy chains begun: an answer to one that another has
     * followed (a refresh, a new key) is dropped, so an old key's refusal can't overwrite the note
     * of the new one, and a refresh mid-load doesn't leave two Soopy chains filling the graphs.
     */
    private final java.util.concurrent.atomic.AtomicInteger skykingsLoads = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger soopyLoads = new java.util.concurrent.atomic.AtomicInteger();
    /** The key SkyKings was last asked with, "" for none; see {@link #syncSkyKings}. */
    private volatile String skykingsKeyUsed = null;
    /**
     * Bumped whenever something a graph draws from changes, to drop cached series. Atomic: the
     * HTTP callbacks, the common pool and the render thread all bump it.
     */
    private final java.util.concurrent.atomic.AtomicInteger version = new java.util.concurrent.atomic.AtomicInteger();
    /**
     * Guards the graphs' cache only. The render thread asks for series every frame, so it must not
     * wait on the session's own lock, under which a load puts a new profile on show.
     */
    private final Object seriesLock = new Object();
    private final Map<String, List<ProfileHistory.Point>> seriesCache = new HashMap<>();
    /**
     * Each metric's last {@link #ratePerDay}, with the series it came from: the dashboard asks for
     * every skill's and slayer's pace each frame, and the answer only changes with the series.
     */
    private final Map<String, Rate> rateCache = new HashMap<>();
    private int seriesVersion = -1;

    private record Rate(List<ProfileHistory.Point> points, int days, double perDay) {}

    /** Goes up whenever something a graph draws from changes, so the dashboard can keep what it worked out from them. */
    public int version() {
        return version.get();
    }

    public ProfileSession(String query, boolean own) {
        this.query = query;
        this.own = own;
        int first = load(null, false);
        if (own) showKept(first);
    }

    /**
     * Puts the last look at the player's own profile on screen while the first load is on its way,
     * if there is one on disk and the load hasn't come back first. With Network Features off the
     * dashboard shows nothing, so nothing kept either.
     */
    private void showKept(int load) {
        String account = AlpakaApi.currentUuid();
        if (account == null || !ProfileApi.allowed()) return;
        CompletableFuture.supplyAsync(() -> ProfileCache.read(account)).thenAccept(kept -> {
            if (kept == null || loads.get() != load || answer != null) return;
            Decoded decoded;
            try {
                decoded = decode(kept);
            } catch (RuntimeException e) {
                net.alpaka.addons.AlpakaAddons.LOGGER.debug("Profile Dashboard: the kept profile couldn't be shown: {}", e.toString());
                return;
            }
            synchronized (this) {
                if (loads.get() != load || answer != null || state != State.LOADING) return;
                try {
                    readAccount(HypixelProfile.account(kept), null, System.currentTimeMillis());
                    provisional = true;
                    refreshing = true;
                    apply(kept, decoded);
                    state = State.READY;
                } catch (RuntimeException e) {
                    // A kept answer that doesn't read is only not shown; the new one comes anyway.
                    provisional = false;
                    refreshing = false;
                    answer = null;
                    inventories = Map.of();
                    data = null;
                    net.alpaka.addons.AlpakaAddons.LOGGER.debug("Profile Dashboard: the kept profile couldn't be shown: {}", e.toString());
                }
            }
        });
    }

    /** Shows another of the player's profiles. */
    public void switchProfile(String id) {
        // Under the lock an older answer still on its way sees the new load before it could put
        // its own profile back.
        synchronized (this) {
            if (id == null || id.equals(profileId) || state == State.LOADING) return;
            profileId = id;
            data = null;
            provisional = false;
            refreshing = false;
            forgetProfile();
            state = State.LOADING;
            load(id, false);
        }
    }

    /** Asks for the profile again; the API then asks Hypixel again unless it just did. */
    public void refresh() {
        if (refreshing || state == State.LOADING) return;
        refreshing = true;
        load(profileId, true);
    }

    /** Drops what belongs to the profile on show, before another takes its place. */
    private void forgetProfile() {
        answer = null;
        inventories = Map.of();
        museumState = null;
        networth = null;
        networthState = null;
        worthWanted.incrementAndGet();
        soopyPages = List.of();
        soopySeries = Map.of();
        skykingsAnswer = null;
        skykingsSeries = Map.of();
        skykingsReady = false;
    }

    /** Asks for the player and a profile; returns the load's number, see {@link #loads}. */
    private int load(String wantedProfile, boolean fresh) {
        int load = loads.incrementAndGet();
        // The Bingo event decides which Bingo profiles are still worth listing; without an answer
        // none are, which is right outside an event.
        CompletableFuture<JsonElement> bingo = ProfileApi.bingo().exceptionally(e -> null);
        // By UUID once it is known: a name can change hands, and the API needn't ask Mojang again.
        String player = uuid != null ? uuid : query;
        // The profile shown the last time is most likely the one shown now, which lets the API ask
        // Hypixel for everything at once. With Network Features off nothing is asked, so nothing is looked up.
        // The history is a file of its own: read off the render thread, which opens the dashboard.
        String shown = profileId;
        CompletableFuture<String> hint = wantedProfile != null || !ProfileApi.allowed() ? CompletableFuture.completedFuture(null)
                : shown != null ? CompletableFuture.completedFuture(shown) : ProfileHistory.lastProfileAsync(player);
        hint.thenCompose(h -> AlpakaApi.dashboard(player, wantedProfile, h, fresh)).thenCombine(bingo, (first, event) -> {
            // An answer overtaken by another load (another profile picked meanwhile) changes
            // nothing: it would put its profile list and choice next to the newer load's data.
            synchronized (this) {
                if (loads.get() != load) throw new CancellationException("overtaken");
                readAccount(HypixelProfile.account(first), event, System.currentTimeMillis());
            }
            return first;
        }).thenCompose(first -> {
            String id;
            synchronized (this) {
                if (loads.get() != load) throw new CancellationException("overtaken");
                // The kept profile on show is no choice of the player's: the API's pick is.
                id = wantedProfile != null ? wantedProfile : pickProfile(!provisional);
                if (id == null) throw new ProfileApi.NotFound(playerName + " has no SkyBlock profiles.");
                profileId = id;
            }
            // The API answers with the profile the player has selected, which is the one wanted
            // unless that is a Bingo profile no longer shown.
            if (id.equals(Json.str(first, "profile.profile_id"))) return CompletableFuture.completedFuture(first);
            return AlpakaApi.dashboard(player, id, null, fresh);
        }).whenComplete((loaded, failure) -> {
            // The inventories are unpacked (Base64, gzip, NBT) before the lock, not under it.
            Decoded decoded = null;
            RuntimeException undecodable = null;
            if (failure == null && loads.get() == load) {
                try {
                    decoded = decode(loaded);
                } catch (RuntimeException e) {
                    undecodable = e;
                }
            }
            synchronized (this) {
                // Another load followed this one (another profile, a refresh): its answer counts.
                if (loads.get() != load) return;
                refreshing = false;
                provisional = false;
                if (failure != null) {
                    fail(failure);
                    return;
                }
                String sent = Json.str(loaded, "profile.profile_id");
                if (sent == null || Json.at(loaded, "profile.member") == null) {
                    fail(new IllegalStateException("The AlpakaAddons API sent no profile."));
                    return;
                }
                try {
                    if (undecodable != null) throw undecodable;
                    apply(loaded, decoded);
                } catch (RuntimeException e) {
                    // An answer shaped unlike what is expected must not leave the dashboard on Loading.
                    fail(e);
                    return;
                }
                error = null;
                state = State.READY;
            }
            ProfileData parsed = data;
            String id = profileId;
            for (ProfileRef r : profiles) if (r.selected()) ProfileHistory.selected(uuid, r.id());
            if (Json.at(loaded, "museum") == null) {
                loadMuseum(load, id, fresh);
            } else if (own) {
                keep(loaded, id);
            }
            loadStatus(fresh);
            loadSoopyHistory(parsed);
            loadSkyKings(parsed);
        });
        return load;
    }

    /**
     * Asks whether the player is online and where. It belongs to the player, not the profile, so
     * switching profiles keeps it for half a minute; Refresh asks again.
     */
    private void loadStatus(boolean fresh) {
        String player = uuid;
        if (player == null) return;
        long now = System.currentTimeMillis();
        if (!fresh && player.equals(statusFor) && now - statusAskedAt < 30_000L) return;
        if (!player.equals(statusFor)) status = null;
        statusFor = player;
        statusAskedAt = now;
        AlpakaApi.status(player, fresh).whenComplete((answered, failure) -> {
            if (!player.equals(uuid)) return;
            // Unknown rather than offline when it couldn't be asked: that would be a guess.
            status = failure != null ? null : PlayerStatus.read(answered);
        });
    }

    /** The reader the inventories and the museum report one that doesn't read to. */
    private java.util.function.BiConsumer<String, Exception> unreadable() {
        return (name, e) -> net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: couldn't read {} of {}: {}", name, playerName, e.toString());
    }

    /** An answer's inventories and museum, unpacked; null for a museum that didn't come along. */
    private record Decoded(Map<String, JsonElement> inventories, JsonObject museum) {}

    /**
     * Unpacks every inventory of an answer, and its museum if it came along. Hundreds of items of a
     * big profile take a while, so this runs on the load's thread before the session is locked.
     */
    private Decoded decode(JsonElement loaded) {
        Map<String, JsonElement> read = HypixelProfile.inventories(loaded, unreadable());
        JsonObject museum = Json.at(loaded, "museum") != null ? HypixelProfile.museum(loaded, unreadable()) : null;
        return new Decoded(read, museum);
    }

    /**
     * Puts an answer of the API on show: the profile in it, its inventories, and its museum if it
     * came along (a kept answer has it). Without one, the museum on show stays while the profile is
     * the same, and the one asked for next replaces it.
     */
    private synchronized void apply(JsonElement loaded, Decoded decoded) {
        String sent = Json.str(loaded, "profile.profile_id");
        // Whichever profile came is the one on show, should the one asked for be gone.
        profileId = sent;
        Map<String, JsonElement> read = new java.util.LinkedHashMap<>(decoded.inventories());
        boolean museumCame = decoded.museum() != null;
        if (museumCame && !Json.obj(decoded.museum(), "items").isEmpty()) read.put("museum", decoded.museum());
        // A refresh keeps the networth on show until the new one is worked out, and the museum
        // until the new one is there.
        ProfileData shown = data;
        boolean same = shown != null && sent.equals(shown.profileId);
        JsonElement kept = same && !museumCame ? inventories.get("museum") : null;
        if (kept != null) read.put("museum", kept);
        State museumBefore = museumState;
        if (!same) forgetProfile();
        answer = loaded;
        inventories = read;
        museumState = museumCame || (same && museumBefore == State.READY) ? State.READY : State.LOADING;
        show();
        // Only now, with the new profile on show: a networth begun on the old one is dropped.
        worthWanted.incrementAndGet();
    }

    /**
     * Asks for the museum of the profile on show, which the API sends apart from the profile:
     * it is as big as the rest together, and the profile is on screen without waiting for it.
     */
    private void loadMuseum(int load, String id, boolean fresh) {
        String player = uuid;
        AlpakaApi.museum(player, id, fresh).whenComplete((answered, failure) -> {
            JsonObject museum = null;
            if (failure == null && answered != null && Json.at(answered, "museum") != null
                    && !Json.at(answered, "museum").isJsonNull()) {
                try {
                    museum = HypixelProfile.museum(answered, unreadable());
                } catch (RuntimeException e) {
                    net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: couldn't read the museum of {}: {}", playerName, e.toString());
                }
            }
            JsonElement keptAnswer;
            synchronized (this) {
                if (loads.get() != load || !id.equals(profileId) || answer == null) return;
                Map<String, JsonElement> read = new java.util.LinkedHashMap<>(inventories);
                if (museum != null) {
                    if (Json.obj(museum, "items").isEmpty()) read.remove("museum");
                    else read.put("museum", museum);
                    museumState = State.READY;
                } else {
                    // Hypixel didn't hand it out this time: a museum shown before stays.
                    museumState = read.containsKey("museum") ? State.READY : State.FAILED;
                }
                inventories = read;
                show();
                worthWanted.incrementAndGet();
                keptAnswer = withMuseum(answer, museum != null ? Json.at(answered, "museum") : null);
            }
            if (own) keep(keptAnswer, id);
        });
    }

    /** The answer as it is kept on disk: with the museum that came apart from it. */
    private static JsonElement withMuseum(JsonElement answer, JsonElement museum) {
        if (museum == null || !answer.isJsonObject()) return answer;
        JsonObject out = new JsonObject();
        for (var e : answer.getAsJsonObject().entrySet()) out.add(e.getKey(), e.getValue());
        out.add("museum", museum);
        return out;
    }

    /**
     * Keeps the player's own profile on disk for the next opening, if it is the one selected in
     * the game: that is the one the next opening shows.
     */
    private void keep(JsonElement loaded, String id) {
        String account = AlpakaApi.currentUuid();
        if (account == null || !account.equals(uuid)) return;
        for (ProfileRef r : profiles) {
            if (r.id().equals(id) && r.selected()) {
                ProfileCache.write(account, loaded);
                return;
            }
        }
    }

    /**
     * Reads the profile on show out of the API's answer again, with whatever has arrived since -
     * the museum, the networth - and puts it on show. A profile is a few milliseconds to read.
     */
    private synchronized void show() {
        JsonElement loaded = answer;
        if (loaded == null) return;
        boolean kept = provisional;
        com.google.gson.JsonObject model = HypixelProfile.model(loaded, inventories);
        JsonElement worth = networth;
        if (worth != null) {
            com.google.gson.JsonObject totals = new com.google.gson.JsonObject();
            totals.addProperty("normal", Json.num(worth, "normal", 0));
            totals.addProperty("liquid", Json.num(worth, "liquid", 0));
            model.add("networth", totals);
        }
        ProfileData parsed = new ProfileData(model, playerName);
        // Both merge with what the look a moment ago left, so a second reading only adds to it. The
        // kept profile on show was recorded when it came; it is no visit either.
        if (!kept) {
            ProfileHistory.record(parsed);
            if (own) previousVisit = ProfileHistory.visit(parsed);
        }
        data = parsed;
        version.incrementAndGet();
    }

    private void readAccount(JsonElement account, JsonElement bingoEvent, long now) {
        uuid = Json.str(account, "id");
        playerName = Json.str(account, "name");
        skinHash = Json.str(account, "skin.texture");
        profiles = profiles(account, bingoEvent, now);
    }

    /**
     * The account's profiles worth showing, the selected one first and the others by name, as the
     * game's profile menu has them. A profile marked {@code deleted} or {@code wasRemoved}, or one
     * the player is listed on but no longer {@code active}, is not in the game's menu any more, so
     * it is not here either; the API leaves those out already. A Bingo profile only counts while a Bingo event runs: once it is over the profile is a
     * leftover nobody looks at again. Should that leave nothing, the Bingo ones are shown after all.
     */
    static List<ProfileRef> profiles(JsonElement account, JsonElement bingoEvent, long now) {
        boolean bingoRunning = bingoEvent != null
                && Json.num(bingoEvent, "start", Double.MAX_VALUE) <= now && now <= Json.num(bingoEvent, "end", 0);
        String uuid = Json.str(account, "id");
        List<ProfileRef> all = new ArrayList<>();
        List<ProfileRef> shown = new ArrayList<>();
        for (JsonElement p : Json.arr(account, "profiles")) {
            String id = Json.str(p, "profileId");
            if (id == null || Json.bool(p, "wasRemoved") || Json.bool(p, "deleted") || leftBy(p, uuid)) continue;
            int members = 0;
            for (JsonElement m : Json.arr(p, "members")) {
                JsonElement active = m.isJsonObject() ? m.getAsJsonObject().get("active") : null;
                if (active == null || !active.isJsonPrimitive() || active.getAsBoolean()) members++;
            }
            ProfileRef ref = new ProfileRef(id, Json.str(p, "profileName"), Json.str(p, "gameMode"), Json.bool(p, "selected"), members);
            all.add(ref);
            if (bingoRunning || !"bingo".equals(ref.gameMode())) shown.add(ref);
        }
        List<ProfileRef> refs = shown.isEmpty() ? all : shown;
        refs.sort(Comparator.comparing((ProfileRef r) -> !r.selected()).thenComparing(r -> r.name() == null ? "" : r.name()));
        return List.copyOf(refs);
    }

    /** Whether the player is still listed on the profile but no longer one of its members. */
    private static boolean leftBy(JsonElement profile, String uuid) {
        if (uuid == null) return false;
        for (JsonElement m : Json.arr(profile, "members")) {
            if (uuid.equals(Json.str(m, "uuid"))) {
                JsonElement active = m.isJsonObject() ? m.getAsJsonObject().get("active") : null;
                return active != null && active.isJsonPrimitive() && !active.getAsBoolean();
            }
        }
        return false;
    }

    private String pickProfile(boolean keepShown) {
        List<ProfileRef> refs = profiles;
        if (refs.isEmpty()) return null;
        if (keepShown && profileId != null) {
            for (ProfileRef r : refs) if (r.id().equals(profileId)) return profileId;
        }
        return refs.get(0).id();
    }

    private void fail(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        if (cause instanceof ProfileApi.NotFound || cause instanceof AlpakaApi.Refused
                || cause instanceof AlpakaApi.MojangRefused) {
            error = cause.getMessage();
        } else if (cause instanceof java.net.http.HttpTimeoutException || cause instanceof java.net.ConnectException
                || cause instanceof java.io.IOException) {
            error = "Couldn't reach the AlpakaAddons API. Check your connection and try again.";
        } else {
            error = cause.getMessage() == null ? "Something went wrong loading the profile." : cause.getMessage();
        }
        // A failed refresh keeps showing what was there.
        if (data == null) state = State.FAILED;
    }

    /**
     * Asks SkyKings again when the key in the config is not the one the profile on show was loaded
     * with. A session is kept for a few minutes so the dashboard reopens at once; without this, a
     * key entered in that time only counted after a Refresh, and the graphs stayed as they were.
     * Called every frame; a string comparison when nothing changed.
     */
    public void syncSkyKings() {
        ProfileData d = data;
        if (d == null || state != State.READY) return;
        String key = net.alpaka.addons.config.AlpakaConfig.instance.skykingsApiKey;
        String current = key == null ? "" : key.trim();
        if (!current.equals(skykingsKeyUsed)) loadSkyKings(d);
    }

    /** SkyKings' history for the profile on show, when the player set a key. */
    private void loadSkyKings(ProfileData parsed) {
        String key = net.alpaka.addons.config.AlpakaConfig.instance.skykingsApiKey;
        int load = skykingsLoads.incrementAndGet();
        skykingsKeyUsed = key == null ? "" : key.trim();
        skykingsReady = false;
        if (key == null || key.isBlank()) {
            skykingsNote = null;
            if (!skykingsSeries.isEmpty()) {
                skykingsSeries = Map.of();
                version.incrementAndGet();
            }
            return;
        }
        String id = parsed.profileId;
        String mode = null;
        for (ProfileRef r : profiles) if (r.id().equals(id)) mode = r.gameMode();
        String gameMode = mode;
        skykingsNote = "loading";
        ProfileApi.skykingsUser(parsed.uuid, key.trim()).whenComplete((answer, failure) -> {
            if (skykingsLoads.get() != load || !id.equals(profileId)) return;
            if (failure != null) {
                Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
                skykingsNote = cause.getMessage() == null ? "SkyKings couldn't be reached." : cause.getMessage();
                net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: SkyKings history for {} failed: {}", playerName, cause.toString());
                return;
            }
            try {
                Map<String, List<ProfileHistory.Point>> series = skykingsSeries(answer, parsed.profileName, gameMode);
                calibrateSkyKingsNetworth(series, worth(), System.currentTimeMillis());
                skykingsAnswer = answer;
                skykingsSeries = series;
                skykingsNote = series.isEmpty() ? "SkyKings has no history of this profile." : null;
                skykingsReady = !series.isEmpty();
                version.incrementAndGet();
                net.alpaka.addons.AlpakaAddons.LOGGER.info("Profile Dashboard: SkyKings history for {} / {}: {} snapshots",
                        playerName, parsed.profileName, series.getOrDefault(Metrics.SB_LEVEL, List.of()).size());
            } catch (RuntimeException e) {
                // A completion stage swallows what is thrown in it; said here, it shows in the log.
                skykingsNote = "SkyKings' answer couldn't be read.";
                net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: couldn't read SkyKings' history", e);
            }
        });
    }

    /**
     * Why the graphs aren't shown, or null when they are. They need SkyKings: without its daily
     * history the other sources leave months-long holes, and a graph of a few scattered points
     * says less than none. So without a working key there are no graphs, only this.
     */
    public String historyProblem() {
        String key = net.alpaka.addons.config.AlpakaConfig.instance.skykingsApiKey;
        if (key == null || key.isBlank()) {
            // How to get one is explained with the setting itself.
            return "Graphs need a SkyKings API key: /aa skykings";
        }
        if (skykingsReady) return null;
        String note = skykingsNote;
        if (note == null || note.equals("loading")) return "Loading the history from SkyKings…";
        if (note.contains("accept")) return "SkyKings didn't accept the API key: /aa skykings";
        return note;
    }

    /** The profile type SkyKings files a game mode under. */
    static String skykingsType(String gameMode) {
        if (gameMode == null) return "normal";
        return switch (gameMode) {
            case "island" -> "stranded";
            default -> gameMode;
        };
    }

    /**
     * SkyKings' snapshots of one profile as series by metric id. Its profiles go by name and type,
     * not by id; the type tells apart, say, a normal Kiwi from an Ironman Kiwi. The skill average is
     * left to the dashboard's own snapshots: SkyKings has no Hunting, and an average of different
     * skills would jump where the two meet.
     */
    static Map<String, List<ProfileHistory.Point>> skykingsSeries(JsonElement answer, String profileName, String gameMode) {
        Map<String, List<ProfileHistory.Point>> out = new HashMap<>();
        if (profileName == null) return out;
        String type = skykingsType(gameMode);
        List<JsonElement> entries = new ArrayList<>();
        for (JsonElement e : Json.arr(answer, "data.historic_data")) entries.add(e);
        entries.sort(Comparator.comparingDouble(e -> Json.num(e, "timestamp", 0)));
        for (JsonElement e : entries) {
            double ts = Json.num(e, "timestamp", 0);
            if (!(ts > 0)) continue;
            long t = ts < 1e12 ? (long) (ts * 1000) : (long) ts;
            JsonElement p = null;
            for (JsonElement candidate : Json.arr(e, "profiles")) {
                if (profileName.equalsIgnoreCase(Json.str(candidate, "profile_name"))
                        && type.equals(Json.str(candidate, "profile_type") == null ? "normal" : Json.str(candidate, "profile_type"))) {
                    p = candidate;
                }
            }
            if (p == null) continue;
            Map<String, Double> m = new HashMap<>();
            double sbXp = Json.num(p, "skyblock_xp");
            if (sbXp > 0) m.put(Metrics.SB_LEVEL, sbXp / 100.0);
            for (var skill : Json.obj(p, "skills").entrySet()) {
                double xp = Json.num(skill.getValue(), "xp");
                if (xp > 0) m.put(Metrics.SKILL + skill.getKey(), xp);
            }
            for (String[] boss : ProfileData.SLAYERS) put(m, Metrics.SLAYER + boss[0], Json.num(p, "slayer_xp." + boss[0]), false);
            put(m, Metrics.SLAYER_TOTAL, Json.num(p, "slayer_xp.total"), false);
            put(m, Metrics.CATACOMBS, Json.num(p, "catacombs_xp"), false);
            for (String c : ProfileData.CLASSES) put(m, Metrics.CLASS + c, Json.num(p, "class_xp." + c), false);
            put(m, Metrics.NETWORTH, Json.num(p, "networth"), true);
            double kuudra = 0;
            for (var k : Json.obj(p, "kuudra").entrySet()) {
                double n = Json.num(k.getValue());
                if (!k.getKey().startsWith("highest_wave") && !Double.isNaN(n)) kuudra += n;
            }
            if (kuudra > 0) m.put(Metrics.KUUDRA, kuudra);
            put(m, Metrics.TROPHY_FISH, Json.num(p, "trophy_fish.total_caught"), true);
            for (var v : m.entrySet()) out.computeIfAbsent(v.getKey(), k -> new ArrayList<>()).add(new ProfileHistory.Point(t, v.getValue()));
        }
        out.computeIfPresent(Metrics.NETWORTH, (k, v) -> median3(withoutDips(v)));
        return out;
    }

    /**
     * Each point the middle of itself and its two neighbours. SkyKings looks once a day at prices
     * of that moment, so its networth wobbles a few percent from day to day around where it goes.
     */
    static List<ProfileHistory.Point> median3(List<ProfileHistory.Point> points) {
        if (points.size() < 3) return points;
        List<ProfileHistory.Point> out = new ArrayList<>(points.size());
        out.add(points.get(0));
        for (int i = 1; i + 1 < points.size(); i++) {
            double a = points.get(i - 1).value(), b = points.get(i).value(), c = points.get(i + 1).value();
            double median = Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
            out.add(new ProfileHistory.Point(points.get(i).timeMs(), median));
        }
        out.add(points.get(points.size() - 1));
        return out;
    }

    /**
     * SkyKings works networth out its own way, so it is scaled the same way as Soopy's: by its
     * newest snapshot against the networth worked out here now. SkyKings looks once a
     * day, so a snapshot up to three days old still stands for now; prices move less than the two
     * calculations differ. An older one would carry real growth into the factor, and then the
     * networth is left out.
     */
    static void calibrateSkyKingsNetworth(Map<String, List<ProfileHistory.Point>> series, double worthNow, long now) {
        List<ProfileHistory.Point> networth = series.get(Metrics.NETWORTH);
        if (networth == null || networth.isEmpty()) return;
        ProfileHistory.Point last = networth.get(networth.size() - 1);
        if (!(worthNow > 0) || !(last.value() > 0) || now - last.timeMs() > 3 * ProfileHistory.DAY) {
            series.remove(Metrics.NETWORTH);
            return;
        }
        double factor = worthNow / last.value();
        List<ProfileHistory.Point> scaled = new ArrayList<>(networth.size());
        for (ProfileHistory.Point p : networth) scaled.add(new ProfileHistory.Point(p.timeMs(), p.value() * factor));
        series.put(Metrics.NETWORTH, scaled);
    }

    /** At most this many of Soopy's pages, about a hundred snapshots each: several years. */
    private static final int SOOPY_MAX_PAGES = 15;

    /**
     * Soopy's history, newest page first, one after the other; each page shows in the graphs as it
     * arrives, so the recent past is there at once and older years fill in behind it.
     */
    private void loadSoopyHistory(ProfileData parsed) {
        historyLoading = true;
        loadSoopyPage(parsed, soopyLoads.incrementAndGet(), 0, new ArrayList<>(), System.currentTimeMillis());
    }

    private void loadSoopyPage(ProfileData parsed, int load, int page, List<JsonElement> pages, long askedAt) {
        String id = parsed.profileId;
        ProfileApi.soopyHistory(parsed.uuid, id, page).whenComplete((answer, failure) -> {
            // A newer chain sets historyLoading itself.
            if (soopyLoads.get() != load || !id.equals(profileId)) return;
            boolean more = failure == null && !Json.arr(answer, "data").isEmpty();
            if (more) {
                pages.add(answer);
                Map<String, List<ProfileHistory.Point>> series = soopySeries(pages);
                calibrateNetworth(series, worth(), askedAt);
                soopyPages = List.copyOf(pages);
                soopyAskedAt = askedAt;
                soopySeries = series;
                version.incrementAndGet();
            }
            if (more && page + 1 < SOOPY_MAX_PAGES) {
                loadSoopyPage(parsed, load, page + 1, pages, askedAt);
            } else {
                historyLoading = false;
            }
        });
    }

    /**
     * Soopy's pages as series by metric id. A "NoChange" entry means the profile was looked at again
     * and its numbers were still those of the snapshot before, so it repeats them: the line stays
     * flat up to that moment instead of cutting across the gap. A skill at zero was the skills API
     * being off at the time, not a profile without XP, and is left out.
     */
    static Map<String, List<ProfileHistory.Point>> soopySeries(List<JsonElement> pages) {
        List<JsonElement> entries = new ArrayList<>();
        for (JsonElement page : pages) for (JsonElement e : Json.arr(page, "data")) entries.add(e);
        entries.sort(Comparator.comparingDouble(e -> Json.num(e, "last_save", 0)));
        Map<String, List<ProfileHistory.Point>> out = new HashMap<>();
        Map<String, Double> last = new HashMap<>();
        for (JsonElement e : entries) {
            long t = (long) Json.num(e, "last_save", 0);
            if (t <= 0) continue;
            String type = Json.str(e, "type");
            if ("Data".equals(type)) {
                last = new HashMap<>();
                put(last, Metrics.NETWORTH, Json.num(e, "networth"), true);
                put(last, Metrics.SB_LEVEL, Json.num(e, "sbLvl"), true);
                put(last, Metrics.SLAYER_TOTAL, Json.num(e, "slayer.totalExp"), false);
                for (String[] boss : ProfileData.SLAYERS) {
                    put(last, Metrics.SLAYER + boss[0], Json.num(e, "slayer." + boss[0] + ".xp"), false);
                }
                put(last, Metrics.CATACOMBS, Json.num(e, "dungeons.catacombs_xp"), false);
                for (String c : ProfileData.CLASSES) {
                    put(last, Metrics.CLASS + c, Json.num(e, "dungeons.class_levels." + c + ".xp"), false);
                }
                for (var skill : Json.obj(e, "skills").entrySet()) {
                    double xp = Json.num(skill.getValue());
                    if (!Double.isNaN(xp)) put(last, Metrics.SKILL + skill.getKey(), xp, true);
                }
            } else if (!"NoChange".equals(type)) {
                continue;
            }
            for (var m : last.entrySet()) {
                out.computeIfAbsent(m.getKey(), k -> new ArrayList<>()).add(new ProfileHistory.Point(t, m.getValue()));
            }
        }
        out.computeIfPresent(Metrics.NETWORTH, (k, v) -> withoutDips(v));
        return out;
    }

    /**
     * Soopy works networth out its own way, and lands well apart from the dashboard's: every
     * profile viewer prices items differently. Put into one graph as they are, the switch from one
     * to the other reads as a jump that never happened. So Soopy's networth is scaled by how the
     * two compare now - its "realtime" snapshot from this very look against the number worked out
     * here - which keeps the history's shape and lands it on the dashboard's. Without a snapshot of Soopy's from this
     * look there is nothing to compare with, and its networth is left out.
     */
    static void calibrateNetworth(Map<String, List<ProfileHistory.Point>> series, double worthNow, long askedAt) {
        List<ProfileHistory.Point> networth = series.get(Metrics.NETWORTH);
        if (networth == null || networth.isEmpty()) return;
        ProfileHistory.Point now = null;
        for (ProfileHistory.Point p : networth) if (p.timeMs() >= askedAt - 10 * 60_000L) now = p;
        if (now == null || !(worthNow > 0) || !(now.value() > 0)) {
            series.remove(Metrics.NETWORTH);
            return;
        }
        double factor = worthNow / now.value();
        List<ProfileHistory.Point> scaled = new ArrayList<>(networth.size());
        for (ProfileHistory.Point p : networth) scaled.add(new ProfileHistory.Point(p.timeMs(), p.value() * factor));
        series.put(Metrics.NETWORTH, scaled);
    }

    /**
     * Drops short excursions far from what came before and after. Down: an inventory API switched
     * off for a while makes the networth read a tenth of itself. Up: one item's price spiking for a
     * few days - SkyKings once had 48B, 106B, 165B, 165B, 48B within a week while nothing on the
     * profile changed. A run may be a few points long, since the looks that found nothing new
     * repeat it; it only goes when the value comes back to where it was. A single point goes
     * already at a fifth off, when the points either side of it agree.
     */
    static List<ProfileHistory.Point> withoutDips(List<ProfileHistory.Point> points) {
        List<ProfileHistory.Point> out = new ArrayList<>(points.size());
        int i = 0;
        while (i < points.size()) {
            // The very first point has nothing before it to be a dip from; it goes when it is far
            // off the two after it, they agree, and none of the next few comes back to it.
            // SkyKings' first look at one profile read 118B, then 47B for weeks.
            if (i == 0 && points.size() >= 3) {
                double value = points.get(0).value(), a = points.get(1).value(), b = points.get(2).value();
                boolean returns = false;
                for (int j = 1; j < Math.min(points.size(), 10); j++) returns |= back(points.get(j).value(), value);
                if (Math.abs(b / a - 1) <= 0.05 && away(value, a) && !returns) {
                    i++;
                    continue;
                }
            }
            if (!out.isEmpty()) {
                double before = out.get(out.size() - 1).value();
                // A single look a fifth off between two that agree: Soopy once read 53B, 69B, 53B
                // within three days while nothing on the profile changed.
                if (i + 1 < points.size()) {
                    double value = points.get(i).value(), after = points.get(i + 1).value();
                    if (Math.abs(after / before - 1) <= 0.05 && Math.abs(value / before - 1) > 0.2) {
                        i++;
                        continue;
                    }
                }
                int end = i;
                while (end < points.size() && end - i < 8 && away(points.get(end).value(), before)) end++;
                if (end > i && end < points.size() && back(points.get(end).value(), before)) {
                    i = end;
                    continue;
                }
            }
            out.add(points.get(i));
            i++;
        }
        return out;
    }

    private static boolean away(double value, double before) {
        return value < before * 0.5 || value > before * 1.5;
    }

    private static boolean back(double value, double before) {
        return value >= before * 0.5 && value <= before * 1.25;
    }

    private static void put(Map<String, Double> into, String metric, double value, boolean zeroIsMissing) {
        if (Double.isNaN(value) || value < 0 || zeroIsMissing && value == 0) return;
        into.put(metric, value);
    }

    /**
     * One metric over time for the profile on show: the dashboard's own snapshots together with
     * Soopy's and SkyKings' history, oldest first.
     */
    public List<ProfileHistory.Point> series(String metric) {
        synchronized (seriesLock) {
            return seriesOf(metric);
        }
    }

    private List<ProfileHistory.Point> seriesOf(String metric) {
        // The version first: writers publish the data and then bump it, so data read after the
        // version is at least as new as that version, and a stale series is never kept under it.
        int current = version.get();
        ProfileData d = data;
        if (d == null) return List.of();
        if (seriesVersion != current) {
            seriesCache.clear();
            rateCache.clear();
            seriesVersion = current;
        }
        return seriesCache.computeIfAbsent(metric, m -> {
            List<ProfileHistory.Point> own = ProfileHistory.series(d.uuid, d.profileId, m);
            List<ProfileHistory.Point> soopy = soopySeries.getOrDefault(m, List.of());
            List<ProfileHistory.Point> skykings = skykingsSeries.getOrDefault(m, List.of());
            List<ProfileHistory.Point> merged;
            if (m.equals(Metrics.NETWORTH)) {
                // SkyKings first: it is kept up and prices close to the dashboard. Soopy's networth
                // hardly moved in a year in which SkyKings' and the profile's grew by half - Soopy
                // isn't developed any more and misses what newer items are worth.
                merged = stitch(List.of(skykings, soopy, own), STITCH_GAP_MS);
            } else {
                merged = new ArrayList<>(own);
                merged.addAll(soopy);
                merged.addAll(skykings);
                merged.sort(Comparator.comparingLong(ProfileHistory.Point::timeMs));
            }
            // The sources often looked at almost the same moment; one point is enough.
            List<ProfileHistory.Point> out = new ArrayList<>(merged.size());
            for (ProfileHistory.Point p : merged) {
                if (!out.isEmpty() && p.timeMs() - out.get(out.size() - 1).timeMs() < 5 * 60_000L) {
                    out.set(out.size() - 1, p);
                } else {
                    out.add(p);
                }
            }
            return List.copyOf(out);
        });
    }

    /** Up to this far apart, two points of a better source leave no room for a worse one between them. */
    static final long STITCH_GAP_MS = 4 * ProfileHistory.DAY;

    /**
     * Puts networth histories that were worked out in different ways into one line, best source
     * first. Even scaled to end on today's networth, each sits at its own level in the past (Soopy,
     * SkyKings and the dashboard's own snapshots from older versions price items differently and
     * drift apart), so taking turns between them drew a zigzag that never happened. Instead a worse
     * source only fills the stretches the better ones leave empty, before, after or in a gap longer
     * than {@code maxGapMs}, and is scaled there to meet the line at both ends. An end is only met
     * where the source has a reading of its own close to it: across a gap the two may disagree
     * about how the networth went, and a guess at the source's value there would draw a cliff.
     */
    static List<ProfileHistory.Point> stitch(List<List<ProfileHistory.Point>> byPriority, long maxGapMs) {
        List<ProfileHistory.Point> line = new ArrayList<>();
        for (List<ProfileHistory.Point> source : byPriority) {
            if (source.isEmpty()) continue;
            List<ProfileHistory.Point> sorted = new ArrayList<>(source);
            sorted.sort(Comparator.comparingLong(ProfileHistory.Point::timeMs));
            if (line.isEmpty()) {
                line = sorted;
                continue;
            }
            List<ProfileHistory.Point> next = new ArrayList<>(line);
            for (ProfileHistory.Point p : sorted) {
                // The line's last point at or before p and its first after it, found by halving:
                // years of daily points per source, worked out on the render thread.
                int i = firstAfter(line, p.timeMs());
                ProfileHistory.Point before = i > 0 ? line.get(i - 1) : null;
                ProfileHistory.Point after = i < line.size() ? line.get(i) : null;
                if (before != null && before.timeMs() == p.timeMs()) continue;
                if (before != null && after != null && after.timeMs() - before.timeMs() <= maxGapMs) continue;
                double factor = stitchFactor(sorted, before, after, p.timeMs(), maxGapMs);
                if (Double.isNaN(factor)) continue;
                next.add(new ProfileHistory.Point(p.timeMs(), p.value() * factor));
            }
            next.sort(Comparator.comparingLong(ProfileHistory.Point::timeMs));
            line = next;
        }
        return line;
    }

    /**
     * What a worse source is multiplied by at {@code t} to meet the line: its ratio to the line at
     * the line's points either side, blended by how close {@code t} is to each. Between two ends
     * of which only one has a reading of the source nearby, that one alone.
     */
    private static double stitchFactor(List<ProfileHistory.Point> source, ProfileHistory.Point before,
                                       ProfileHistory.Point after, long t, long maxGapMs) {
        double left = before == null ? Double.NaN : before.value() / valueAt(source, before.timeMs());
        double right = after == null ? Double.NaN : after.value() / valueAt(source, after.timeMs());
        boolean hasLeft = left > 0 && Double.isFinite(left);
        boolean hasRight = right > 0 && Double.isFinite(right);
        if (hasLeft && hasRight) {
            boolean nearLeft = distance(source, before.timeMs()) <= maxGapMs;
            boolean nearRight = distance(source, after.timeMs()) <= maxGapMs;
            if (nearLeft != nearRight) {
                hasLeft = nearLeft;
                hasRight = nearRight;
            }
        }
        if (hasLeft && hasRight) {
            double f = (t - before.timeMs()) / (double) (after.timeMs() - before.timeMs());
            return Math.exp(Math.log(left) * (1 - f) + Math.log(right) * f);
        }
        return hasLeft ? left : hasRight ? right : Double.NaN;
    }

    /** How far {@code t} is from the nearest point of a series sorted by time. */
    static long distance(List<ProfileHistory.Point> points, long t) {
        int i = firstAtOrAfter(points, t);
        long best = Long.MAX_VALUE;
        if (i < points.size()) best = points.get(i).timeMs() - t;
        if (i > 0) best = Math.min(best, t - points.get(i - 1).timeMs());
        return best;
    }

    /** A series' value at {@code t}, read along its line; its first or last value outside it. Sorted by time. */
    static double valueAt(List<ProfileHistory.Point> points, long t) {
        ProfileHistory.Point first = points.get(0), last = points.get(points.size() - 1);
        if (t <= first.timeMs()) return first.value();
        if (t >= last.timeMs()) return last.value();
        // The first point at or after t; the one before it is earlier than t, as the first is.
        int i = firstAtOrAfter(points, t);
        ProfileHistory.Point b = points.get(i), a = points.get(i - 1);
        if (b.timeMs() == a.timeMs()) return b.value();
        double f = (t - a.timeMs()) / (double) (b.timeMs() - a.timeMs());
        return a.value() + (b.value() - a.value()) * f;
    }

    /** The index of the first point later than {@code t} in a series sorted by time; its size when none is. */
    static int firstAfter(List<ProfileHistory.Point> points, long t) {
        int lo = 0, hi = points.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (points.get(mid).timeMs() <= t) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** The index of the first point at or after {@code t} in a series sorted by time; its size when none is. */
    static int firstAtOrAfter(List<ProfileHistory.Point> points, long t) {
        int lo = 0, hi = points.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (points.get(mid).timeMs() < t) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /** The networth of the profile on show, 0 until it is worked out. */
    private double worth() {
        ProfileData d = data;
        return d == null ? 0 : d.networth;
    }

    /** The prices and Hypixel's item list, as the Item Value breakdown uses them. */
    private static final net.alpaka.addons.features.itemvalue.ItemValue.Prices PRICES =
            net.alpaka.addons.features.itemvalue.ItemPrices::quote;
    private static final net.alpaka.addons.features.itemvalue.ItemValue.Catalog CATALOG =
            new net.alpaka.addons.features.itemvalue.ItemValue.Catalog() {
                @Override
                public String name(String id) {
                    return net.alpaka.addons.features.market.ItemIcons.name(id);
                }

                @Override
                public net.alpaka.addons.features.market.ItemIcons.Upgrades upgrades(String id) {
                    return net.alpaka.addons.features.market.ItemIcons.upgrades(id);
                }
            };

    /**
     * Works the networth out once everything it is made of is there: the profile with its museum,
     * the prices and Hypixel's item list. Called every frame the dashboard is open; a few
     * comparisons when there is nothing to do. Prices that change
     * afterwards leave the number as it is - it would only flicker - until the profile is read again.
     */
    public void sync() {
        syncSkyKings();
        int wanted = worthWanted.get();
        if (worthDone == wanted) return;
        // Asked for from the first frame, so the prices load while the profile does. Asking for a
        // name is what makes the item list load.
        net.alpaka.addons.features.itemvalue.ItemPrices.refresh();
        net.alpaka.addons.features.market.ItemIcons.name("DIAMOND");
        ProfileData d = data;
        if (d == null || state != State.READY || networthRunning) return;
        if (net.alpaka.addons.features.itemvalue.ItemPrices.failed()) {
            // Without prices there is nothing to add up; what was shown before stays.
            if (networth == null) networthState = State.FAILED;
            return;
        }
        // The museum is part of it, and comes a moment after the profile.
        if (museumState == State.LOADING || net.alpaka.addons.features.itemvalue.ItemPrices.loading()
                || net.alpaka.addons.features.market.ItemIcons.loading()) {
            if (networth == null) networthState = State.LOADING;
            return;
        }
        networthRunning = true;
        if (networth == null) networthState = State.LOADING;
        String id = d.profileId;
        JsonElement loaded = answer;
        Map<String, JsonElement> held = inventories;
        CompletableFuture.supplyAsync(() -> Networth.of(d.raw, Json.at(loaded, "profile.member.currencies.essence"), held, PRICES, CATALOG))
                .whenComplete((worth, failure) -> {
                    networthRunning = false;
                    // Checked and put on show under the lock a profile switch or a new answer
                    // takes, so a networth worked out for another profile can't slip in between.
                    synchronized (this) {
                        // What it was made of has changed meanwhile: the next frame starts over.
                        if (!id.equals(profileId) || worthWanted.get() != wanted) return;
                        // Not again every frame, whether it worked or not: only once something changes.
                        worthDone = wanted;
                        if (failure != null) {
                            net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: couldn't work out the networth", failure);
                            if (networth == null) networthState = State.FAILED;
                            return;
                        }
                        networth = worth;
                        networthState = State.READY;
                        try {
                            show();
                            recalibrate();
                        } catch (RuntimeException e) {
                            net.alpaka.addons.AlpakaAddons.LOGGER.warn("Profile Dashboard: couldn't show the networth", e);
                        }
                    }
                });
    }

    /**
     * Lines Soopy's and SkyKings' networth up with the one worked out here, which arrives after
     * their history may already have; until then there is nothing to scale them by.
     */
    private void recalibrate() {
        ProfileData d = data;
        if (d == null) return;
        List<JsonElement> pages = soopyPages;
        if (!pages.isEmpty()) {
            Map<String, List<ProfileHistory.Point>> series = soopySeries(pages);
            calibrateNetworth(series, d.networth, soopyAskedAt);
            soopySeries = series;
        }
        JsonElement skykings = skykingsAnswer;
        if (skykings != null) {
            String mode = null;
            for (ProfileRef r : profiles) if (r.id().equals(d.profileId)) mode = r.gameMode();
            Map<String, List<ProfileHistory.Point>> series = skykingsSeries(skykings, d.profileName, mode);
            calibrateSkyKingsNetworth(series, d.networth, System.currentTimeMillis());
            skykingsSeries = series;
        }
        version.incrementAndGet();
    }

    /** The networth's breakdown; null while it is worked out, see {@link #sync}. */
    public JsonElement networth() {
        return networth;
    }

    /** The prefix of the Rift's inventories among the others: "rift_inventory", "rift_ender_chest". */
    public static final String RIFT = "rift_";

    /**
     * An inventory's contents by its name; null when the profile has no such inventory. They all
     * come with the profile, so none is waited for.
     */
    public JsonElement inventory(String name) {
        return data == null ? null : inventories.get(name);
    }

    /** How asking for an inventory went; null when the profile has none of that name. */
    public State inventoryState(String name) {
        if (data == null) return null;
        if (name.equals("museum")) return museumState;
        return inventories.containsKey(name) ? State.READY : null;
    }

    /** Why the Rift's inventories aren't there, for the page; null when they are. */
    public String riftProblem() {
        if (data == null || inventories.containsKey(RIFT + "inventory") || inventories.containsKey(RIFT + "ender_chest")) return null;
        return "Hypixel lists no Rift inventories for this profile. Is its Inventory API on?";
    }

    /** Lets the museum, the networth and the collections be asked for again after they failed. */
    public void retryFailed() {
        if (museumState == State.FAILED && data != null) {
            museumState = State.LOADING;
            loadMuseum(loads.get(), profileId, false);
        }
        if (networthState == State.FAILED) {
            networthState = null;
            worthWanted.incrementAndGet();
            net.alpaka.addons.features.itemvalue.ItemPrices.retry();
        }
        if (collectionsState == State.FAILED) collectionsState = null;
    }

    /** The collection tiers from Hypixel's resources, asked for on the first look at their page. */
    public JsonElement collections() {
        if (collectionsState == null) {
            collectionsState = State.LOADING;
            ProfileApi.collections().whenComplete((answer, failure) -> {
                collections = answer;
                collectionsState = failure == null ? State.READY : State.FAILED;
            });
        }
        return collections;
    }

    /**
     * How fast a metric grew over the last {@code days}, per day, from its history; NaN without two
     * points at least half a day apart in that time.
     */
    public double ratePerDay(String metric, int days) {
        synchronized (seriesLock) {
            List<ProfileHistory.Point> points = seriesOf(metric);
            Rate kept = rateCache.get(metric);
            // The series are kept per version, so the same list means the same answer.
            if (kept != null && kept.points() == points && kept.days() == days) return kept.perDay();
            double perDay = rateOf(points, days);
            rateCache.put(metric, new Rate(points, days, perDay));
            return perDay;
        }
    }

    private static double rateOf(List<ProfileHistory.Point> points, int days) {
        if (points.size() < 2) return Double.NaN;
        ProfileHistory.Point last = points.get(points.size() - 1);
        long since = last.timeMs() - days * ProfileHistory.DAY;
        ProfileHistory.Point first = null;
        for (ProfileHistory.Point p : points) {
            if (p.timeMs() >= since) {
                first = p;
                break;
            }
        }
        if (first == null || last.timeMs() - first.timeMs() < ProfileHistory.DAY / 2) return Double.NaN;
        return (last.value() - first.value()) / ((last.timeMs() - first.timeMs()) / (double) ProfileHistory.DAY);
    }
}
