package net.alpaka.addons.features.soundtrack;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Pure, deterministic resolver that picks which soundtrack track should play right now.
 *
 * Priority order:
 * 1. Explicit preview override (Manager screen or /alpakasoundtrack play)
 * 2. Outside SkyBlock -> null (fade out, yield to vanilla music)
 * 3. Boss fight override (Dungeon boss > Slayer boss > World/Dragon boss), with short release hold
 * 4. Zone override (explicit rule or drop-in {@code zone_<slug>.ogg}), with short settle hysteresis
 * 5. Island track (explicit override > drop-in {@code <slug>.ogg} > built-in composed track)
 */
public final class SoundtrackResolver {

    /** Hold boss music briefly after boss indicators vanish so momentary sidebar flickers don't cut it. */
    public static final long BOSS_HOLD_MS = 2_500L;
    /** Require a zone to remain steady for this long before crossfading into a zone override. */
    public static final long ZONE_SETTLE_MS = 800L;

    public enum SourceKind {
        BUILTIN,
        LOCAL_FILE
    }

    public record ResolvedTrack(
            String key,
            String displayTitle,
            SourceKind kind,
            String builtinSlug,
            Path localPath
    ) {
        /** Two resolved tracks represent the same playing audio when their key and source match. */
        public boolean sameAudio(ResolvedTrack other) {
            if (other == null) return false;
            return kind == other.kind
                    && Objects.equals(builtinSlug, other.builtinSlug)
                    && Objects.equals(localPath, other.localPath);
        }
    }

    public record Context(
            boolean enabled,
            boolean useBuiltin,
            boolean bossMusicEnabled,
            boolean onSkyblock,
            int worldGeneration,
            String islandName,
            boolean islandKnown,
            String zoneName,
            String dungeonBossFloor,
            String slayerBossType,
            String worldBossSlug,
            String previewKey,
            Map<String, String> overrides,
            long nowMs
    ) {}

    /** Abstraction over file lookup so tests run without touching the real config folder. */
    public interface FileLookup {
        Path resolveFile(String fileName);
        Path resolveDropIn(String stem);
    }

    public static final FileLookup DEFAULT_LOOKUP = new FileLookup() {
        @Override
        public Path resolveFile(String fileName) {
            return SoundtrackLibrary.resolveExistingFile(fileName);
        }

        @Override
        public Path resolveDropIn(String stem) {
            return SoundtrackLibrary.resolveDropIn(stem);
        }
    };

    private final FileLookup lookup;

    private int lastWorldGeneration = -1;
    /** Only automatic island/zone tracks are carried across the 1 s warp settle window — never bosses or previews. */
    private ResolvedTrack lastWarpCarryTrack = null;
    private boolean lastOutcomeExplicitMute = false;

    // Boss hold state
    private ResolvedTrack heldBossTrack = null;
    private long lastBossSeenAtMs = 0L;

    // Zone hysteresis state
    private String pendingZone = null;
    private long pendingZoneSinceMs = 0L;
    private String settledZone = null;

    public SoundtrackResolver() {
        this(DEFAULT_LOOKUP);
    }

    public SoundtrackResolver(FileLookup lookup) {
        this.lookup = lookup;
    }

    public void reset() {
        lastWorldGeneration = -1;
        lastWarpCarryTrack = null;
        lastOutcomeExplicitMute = false;
        heldBossTrack = null;
        lastBossSeenAtMs = 0L;
        pendingZone = null;
        pendingZoneSinceMs = 0L;
        settledZone = null;
    }

    /** Clears held boss music immediately (e.g. player died or toggled settings). */
    public void clearBossHold() {
        heldBossTrack = null;
        lastBossSeenAtMs = 0L;
    }

    /** Whether the last {@link #resolve} returned {@code null} specifically because of an explicit {@code @muted} rule. */
    public boolean wasExplicitlyMuted() {
        return lastOutcomeExplicitMute;
    }

    /** Resolves a preview key without mutating live island/boss state (also used to validate preview requests). */
    public ResolvedTrack previewTrackFor(String key, Map<String, String> overrides, boolean useBuiltin) {
        if (key == null || key.isBlank()) return null;
        return resolvePreviewKey(key.trim(), overrides, useBuiltin);
    }

    public ResolvedTrack resolve(Context ctx) {
        lastOutcomeExplicitMute = false;
        if (ctx.worldGeneration() != lastWorldGeneration) {
            lastWorldGeneration = ctx.worldGeneration();
            // World changes end any boss fight and reset zone hysteresis immediately.
            heldBossTrack = null;
            lastBossSeenAtMs = 0L;
            pendingZone = null;
            pendingZoneSinceMs = 0L;
            settledZone = null;
        }

        // 1. Preview always wins (even when outside SkyBlock or while master switch is off so users
        // can audition tracks in the Sounds settings before enabling). Never pollutes lastWarpCarryTrack.
        if (ctx.previewKey() != null && !ctx.previewKey().isBlank()) {
            ResolvedTrack preview = resolvePreviewKey(ctx.previewKey().trim(), ctx.overrides(), ctx.useBuiltin());
            if (preview != null) {
                return preview;
            }
        }

        if (!ctx.enabled() || !ctx.onSkyblock()) {
            lastWarpCarryTrack = null;
            heldBossTrack = null;
            return null;
        }

        // Always advance zone hysteresis even while a boss fight is running so leaving a custom
        // zone mid-fight does not snap back to the old zone once the boss hold expires.
        updateZoneHysteresis(ctx.zoneName(), ctx.nowMs());

        // 2. Boss fight override (immediate enter, short release hold). Never stored in lastWarpCarryTrack.
        if (ctx.bossMusicEnabled()) {
            ResolvedTrack boss = resolveLiveBoss(ctx);
            if (boss != null) {
                heldBossTrack = boss;
                lastBossSeenAtMs = ctx.nowMs();
                return boss;
            }
            if (heldBossTrack != null && ctx.nowMs() - lastBossSeenAtMs < BOSS_HOLD_MS) {
                return heldBossTrack;
            }
            heldBossTrack = null;
        } else {
            heldBossTrack = null;
        }

        // 3. Zone override (only once the zone has settled for ZONE_SETTLE_MS).
        if (settledZone != null && !settledZone.isBlank()) {
            if (SoundtrackLibrary.VALUE_MUTED.equals(findZoneOverride(settledZone, ctx.overrides()))) {
                lastWarpCarryTrack = null;
                lastOutcomeExplicitMute = true;
                return null;
            }
            ResolvedTrack zoneTrack = resolveZone(settledZone, ctx.overrides());
            if (zoneTrack != null) {
                lastWarpCarryTrack = zoneTrack;
                return zoneTrack;
            }
        }

        // 4. Island track. While Hypixel's tab list is settling right after a warp, hold the
        // previous automatic SkyBlock island/zone track rather than dipping to silence for one second.
        if (!ctx.islandKnown()) {
            return lastWarpCarryTrack;
        }
        SoundtrackCatalog.TrackDef island = SoundtrackCatalog.byIslandName(ctx.islandName());
        if (island == null) {
            lastWarpCarryTrack = null;
            return null;
        }
        if (ctx.overrides() != null && SoundtrackLibrary.VALUE_MUTED.equals(ctx.overrides().get(island.slug()))) {
            lastWarpCarryTrack = null;
            lastOutcomeExplicitMute = true;
            return null;
        }
        ResolvedTrack resolved = resolveCatalogTrack(island, null, ctx.overrides(), ctx.useBuiltin());
        lastWarpCarryTrack = resolved;
        return resolved;
    }

    private void updateZoneHysteresis(String zoneName, long nowMs) {
        String normalized = zoneName == null ? "" : zoneName.trim();
        if (normalized.equals(settledZone)) {
            pendingZone = null;
            return;
        }
        if (!normalized.equals(pendingZone)) {
            pendingZone = normalized;
            pendingZoneSinceMs = nowMs;
            return;
        }
        if (nowMs - pendingZoneSinceMs >= ZONE_SETTLE_MS) {
            settledZone = normalized;
            pendingZone = null;
        }
    }

    private ResolvedTrack resolveLiveBoss(Context ctx) {
        if (ctx.dungeonBossFloor() != null && !ctx.dungeonBossFloor().isBlank()) {
            String specific = SoundtrackCatalog.SLUG_BOSS_DUNGEON + "_" + SoundtrackCatalog.slugify(ctx.dungeonBossFloor());
            return resolveCatalogTrack(
                    SoundtrackCatalog.bySlug(SoundtrackCatalog.SLUG_BOSS_DUNGEON),
                    specific, ctx.overrides(), ctx.useBuiltin());
        }
        if (ctx.slayerBossType() != null && !ctx.slayerBossType().isBlank()) {
            String specific = SoundtrackCatalog.SLUG_BOSS_SLAYER + "_" + SoundtrackCatalog.slugify(ctx.slayerBossType());
            return resolveCatalogTrack(
                    SoundtrackCatalog.bySlug(SoundtrackCatalog.SLUG_BOSS_SLAYER),
                    specific, ctx.overrides(), ctx.useBuiltin());
        }
        if (ctx.worldBossSlug() != null && !ctx.worldBossSlug().isBlank()) {
            String specific = "boss_" + SoundtrackCatalog.slugify(ctx.worldBossSlug());
            return resolveCatalogTrack(
                    SoundtrackCatalog.bySlug(SoundtrackCatalog.SLUG_BOSS_WORLD),
                    specific, ctx.overrides(), ctx.useBuiltin());
        }
        return null;
    }

    private ResolvedTrack resolveZone(String zoneName, Map<String, String> overrides) {
        String key = SoundtrackLibrary.ZONE_KEY_PREFIX + zoneName;
        String override = findZoneOverride(zoneName, overrides);
        if (SoundtrackLibrary.VALUE_MUTED.equals(override)) {
            return null;
        }
        if (override != null && !override.isBlank() && !SoundtrackLibrary.VALUE_BUILTIN.equals(override)) {
            Path file = lookup.resolveFile(override);
            if (file != null) {
                return new ResolvedTrack(key, zoneName + " — " + stripExt(file.getFileName().toString()),
                        SourceKind.LOCAL_FILE, null, file);
            }
        }
        String slug = SoundtrackCatalog.slugify(zoneName);
        if (!slug.isEmpty()) {
            Path dropIn = lookup.resolveDropIn("zone_" + slug);
            if (dropIn != null) {
                return new ResolvedTrack(key, zoneName + " — " + stripExt(dropIn.getFileName().toString()),
                        SourceKind.LOCAL_FILE, null, dropIn);
            }
        }
        return null;
    }

    private ResolvedTrack resolvePreviewKey(String key, Map<String, String> overrides, boolean useBuiltin) {
        if (key.startsWith(SoundtrackLibrary.ZONE_KEY_PREFIX)) {
            String zoneName = key.substring(SoundtrackLibrary.ZONE_KEY_PREFIX.length());
            return resolveZone(zoneName, overrides);
        }
        SoundtrackCatalog.TrackDef def = SoundtrackCatalog.bySlug(key);
        if (def == null) def = SoundtrackCatalog.byIslandName(key);
        if (def != null) {
            // Preview ignores @muted and lets the user hear either their custom file or the built-in track.
            String override = overrides == null ? null : overrides.get(def.slug());
            if (override != null && !override.isBlank()
                    && !SoundtrackLibrary.VALUE_MUTED.equals(override)
                    && !SoundtrackLibrary.VALUE_BUILTIN.equals(override)) {
                Path file = lookup.resolveFile(override);
                if (file != null) {
                    return new ResolvedTrack(def.slug(), def.displayName() + " — " + stripExt(file.getFileName().toString()),
                            SourceKind.LOCAL_FILE, null, file);
                }
            }
            if (!SoundtrackLibrary.VALUE_BUILTIN.equals(override)) {
                Path dropIn = lookup.resolveDropIn(def.slug());
                if (dropIn != null) {
                    return new ResolvedTrack(def.slug(), def.displayName() + " — " + stripExt(dropIn.getFileName().toString()),
                            SourceKind.LOCAL_FILE, null, dropIn);
                }
            }
            if (!useBuiltin) return null;
            return new ResolvedTrack(def.slug(), def.builtinDisplayTitle(), SourceKind.BUILTIN, def.slug(), null);
        }
        // Also allow previewing any raw drop-in stem directly (e.g. boss_slayer_blaze).
        Path dropIn = lookup.resolveDropIn(SoundtrackCatalog.slugify(key));
        if (dropIn != null) {
            return new ResolvedTrack(key, stripExt(dropIn.getFileName().toString()), SourceKind.LOCAL_FILE, null, dropIn);
        }
        return null;
    }

    private ResolvedTrack resolveCatalogTrack(
            SoundtrackCatalog.TrackDef def,
            String specificDropInStem,
            Map<String, String> overrides,
            boolean useBuiltin
    ) {
        if (def == null) return null;
        String override = overrides == null ? null : overrides.get(def.slug());
        if (SoundtrackLibrary.VALUE_MUTED.equals(override)) {
            return null;
        }
        if (override != null && !override.isBlank() && !SoundtrackLibrary.VALUE_BUILTIN.equals(override)) {
            Path file = lookup.resolveFile(override);
            if (file != null) {
                return new ResolvedTrack(def.slug(), def.displayName() + " — " + stripExt(file.getFileName().toString()),
                        SourceKind.LOCAL_FILE, null, file);
            }
        }
        if (!SoundtrackLibrary.VALUE_BUILTIN.equals(override)) {
            if (specificDropInStem != null) {
                Path specific = lookup.resolveDropIn(specificDropInStem);
                if (specific != null) {
                    return new ResolvedTrack(specificDropInStem, def.displayName() + " — " + stripExt(specific.getFileName().toString()),
                            SourceKind.LOCAL_FILE, null, specific);
                }
            }
            Path dropIn = lookup.resolveDropIn(def.slug());
            if (dropIn != null) {
                return new ResolvedTrack(def.slug(), def.displayName() + " — " + stripExt(dropIn.getFileName().toString()),
                        SourceKind.LOCAL_FILE, null, dropIn);
            }
        }
        if (!useBuiltin) return null;
        return new ResolvedTrack(def.slug(), def.builtinDisplayTitle(), SourceKind.BUILTIN, def.slug(), null);
    }

    private static String findZoneOverride(String zoneName, Map<String, String> overrides) {
        if (overrides == null || overrides.isEmpty()) return null;
        String exact = overrides.get(SoundtrackLibrary.ZONE_KEY_PREFIX + zoneName);
        if (exact != null) return exact;
        String targetLower = zoneName.toLowerCase(Locale.ROOT);
        String targetSlug = SoundtrackCatalog.slugify(zoneName);
        String slugMatch = null;
        for (Map.Entry<String, String> entry : overrides.entrySet()) {
            String k = entry.getKey();
            if (k != null && k.startsWith(SoundtrackLibrary.ZONE_KEY_PREFIX)) {
                String zone = k.substring(SoundtrackLibrary.ZONE_KEY_PREFIX.length()).trim();
                if (zone.toLowerCase(Locale.ROOT).equals(targetLower)) {
                    return entry.getValue();
                }
                if (slugMatch == null && !targetSlug.isEmpty() && SoundtrackCatalog.slugify(zone).equals(targetSlug)) {
                    slugMatch = entry.getValue();
                }
            }
        }
        return slugMatch;
    }

    /** Parses the zone name from a cleaned SkyBlock sidebar line like {@code "⏣ Dragon's Nest"}. */
    public static String parseSidebarZone(java.util.List<String> sidebarLines) {
        if (sidebarLines == null) return "";
        for (String line : sidebarLines) {
            if (line == null) continue;
            int idx = line.indexOf('⏣');
            if (idx < 0) idx = line.indexOf('ф'); // Rift zone marker
            if (idx >= 0) {
                String zone = line.substring(idx + 1).trim();
                if (!zone.isEmpty()) return zone;
            }
        }
        return "";
    }

    private static final String[] SKYBLOCK_DRAGON_NAMES = {
            "ender dragon", "protector dragon", "old dragon", "wise dragon",
            "unstable dragon", "young dragon", "strong dragon", "superior dragon",
            "primal dragon"
    };

    /**
     * Recognizes known SkyBlock world bosses from active BossHealthOverlay titles.
     * Deliberately excludes Kuudra so Kuudra keeps its own dedicated island composition ({@code kuudra.ogg})
     * rather than being overridden by {@code boss_world}.
     */
    public static String matchWorldBoss(java.util.Collection<String> bossBarNames) {
        if (bossBarNames == null || bossBarNames.isEmpty()) return null;
        for (String raw : bossBarNames) {
            if (raw == null || raw.isBlank()) continue;
            String lower = raw.toLowerCase(Locale.ROOT);
            for (String dragon : SKYBLOCK_DRAGON_NAMES) {
                if (lower.contains(dragon)) return "dragon";
            }
            if (lower.contains("arachne")) return "arachne";
            if (lower.contains("magma boss")) return "magma_boss";
            if (lower.contains("ashfang")) return "ashfang";
            if (lower.contains("barbarian duke")) return "barbarian_duke";
            if (lower.contains("bladesoul")) return "bladesoul";
            if (lower.contains("mage outlaw")) return "mage_outlaw";
            if (lower.contains("headless horseman")) return "headless_horseman";
        }
        return null;
    }

    private static String stripExt(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
