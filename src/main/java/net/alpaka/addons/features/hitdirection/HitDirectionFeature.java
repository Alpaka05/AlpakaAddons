package net.alpaka.addons.features.hitdirection;

import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Hit Direction: when the player takes a hit, an arc on a ring around the crosshair points to where
 * it came from, as in a shooter, and fades within about a second. It turns with the view while it
 * shows; see {@link HitDirectionRenderer} for the drawing.
 *
 * Where a hit came from is taken from what the client already knows, best first:
 * <ol>
 *   <li>The damage event's source. A current server names the attacker, the projectile or the spot
 *       (an explosion) with every hit, which is exact; it is also how the vanilla camera knows which
 *       way to tilt. Its kind tells damage without a direction (falling, fire, lava, drowning, the
 *       void, poison) apart, which shows nothing.</li>
 *   <li>Hypixel's servers are 1.8 underneath and send their hits without a source. Then it is a
 *       projectile whose path ran into the player just now, and otherwise the likeliest mob within
 *       reach that the player can see: swinging, close, facing them. While the player burns, falls
 *       or drowns only a projectile or a swinging mob close by counts. Nothing found, nothing shown:
 *       an arc pointing the wrong way is worse than none.</li>
 * </ol>
 * The yaw in the hurt animation packet is not used: Hypixel has no such value to send, and a modern
 * server's damage source already says the same.
 *
 * A hit is noticed when the player's hurt timer starts again (every damage event, hurt animation
 * and drop in health starts it) or a new damage source arrives. Its strength is the drop in health
 * over that tick and the next {@link #WINDOW_TICKS}, since the health update can come a tick later
 * than the hit; an arc shown already grows with it.
 */
public final class HitDirectionFeature {

    /** Ticks after a hit's own during which the health update and its damage source still join it. */
    private static final int WINDOW_TICKS = 2;

    /** At most this many arcs at once; a new one replaces the oldest. */
    private static final int MAX_INDICATORS = 8;

    /** Projectiles this close, in blocks, are remembered each tick, since the hit can remove them. */
    private static final double PROJECTILE_SCAN = 10.0;
    private static final int MAX_PROJECTILES = 32;

    /** The player's hitbox is grown by this much for the projectile test: an arrow can graze. */
    private static final double PROJECTILE_MARGIN = 0.5;

    /** Below this horizontal speed, in blocks a tick, a projectile has no heading to go by. */
    private static final double MIN_PROJECTILE_SPEED = 0.05;

    /** How far out a projectile's source is put along the way it came. */
    private static final double FAR = 64.0;

    /** A source closer than this, sideways, is straight above or below: no side to point to. */
    private static final double MIN_SOURCE_DISTANCE_SQR = 0.3 * 0.3;

    /** Damage the server names that has no direction: the arc would point at nothing. */
    private static final Set<ResourceKey<DamageType>> NO_DIRECTION = Set.of(
            DamageTypes.FALL, DamageTypes.FLY_INTO_WALL, DamageTypes.ENDER_PEARL, DamageTypes.STALAGMITE,
            DamageTypes.IN_FIRE, DamageTypes.ON_FIRE, DamageTypes.CAMPFIRE, DamageTypes.LAVA,
            DamageTypes.HOT_FLOOR, DamageTypes.SULFUR_CUBE_HOT, DamageTypes.LIGHTNING_BOLT,
            DamageTypes.DROWN, DamageTypes.DRY_OUT, DamageTypes.STARVE, DamageTypes.FREEZE,
            DamageTypes.IN_WALL, DamageTypes.CRAMMING, DamageTypes.CACTUS, DamageTypes.SWEET_BERRY_BUSH,
            DamageTypes.MAGIC, DamageTypes.WITHER, DamageTypes.FELL_OUT_OF_WORLD,
            DamageTypes.OUTSIDE_BORDER, DamageTypes.GENERIC_KILL);

    private static final List<HitIndicator> INDICATORS = new ArrayList<>();

    /** A hit being put together over its tick and the next few. */
    private static final class Hit {
        final int tick;
        float damage;
        /** Whether {@link #x}/{@link #z} hold where it came from. */
        boolean located;
        /** Whether that came from the server's damage source rather than a guess. */
        boolean exact;
        /** The server said it had no direction (a fall, fire): no arc, and one already shown goes. */
        boolean cancelled;
        double x;
        double z;
        /** For the log line: how the direction was found. */
        String how = "nothing";
        HitIndicator indicator;

        Hit(int tick) {
            this.tick = tick;
        }
    }

    /** What a damage source says about a hit's direction. */
    private enum Verdict { LOCATED, NO_DIRECTION, SILENT }

    private static Object lastLevel;
    private static Object lastPlayer;
    /** The connection the first hit was logged for; weak, so a closed one is not kept. */
    private static WeakReference<Object> loggedFor = new WeakReference<>(null);
    private static int ticks;
    private static int lastHurtTime;
    private static float lastHealth;
    private static double lastFallDistance;
    private static DamageSource lastSource;
    private static Hit open;

    /** Last tick's projectiles near the player: x, y, z and their motion, six numbers each. */
    private static final double[] PROJECTILES = new double[MAX_PROJECTILES * 6];
    private static int projectileCount;
    private static final double[] POINT = new double[2];

    private HitDirectionFeature() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(HitDirectionFeature::tick);
        // Right after the crosshair, so the arcs sit with it: over the world, under the hotbar, the
        // chat and every screen.
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath("alpaka", "hit_direction"), HitDirectionRenderer::extract);
    }

    /** The arcs on the ring now, oldest first; read by the renderer on the same thread. */
    static List<HitIndicator> indicators() {
        return INDICATORS;
    }

    private static void tick(Minecraft mc) {
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (!AlpakaConfig.instance.hitDirectionEnabled || player == null || level == null) {
            forget();
            return;
        }
        if (level != lastLevel || player != lastPlayer) {
            // A new world, a respawn or a server switch: nothing of the old one carries over, and
            // this tick only takes the new values in, so arriving is not taken for a hit.
            forget();
            lastLevel = level;
            lastPlayer = player;
            lastSource = player.getLastDamageSource();
            remember(player, player.getHealth() + player.getAbsorptionAmount());
            return;
        }
        // In a paused single player game the hurt timer stands still, which would read as new hits.
        if (mc.isPaused()) return;

        ticks++;
        long now = Util.getMillis();
        float health = player.getHealth() + player.getAbsorptionAmount();
        float drop = Math.max(0.0f, lastHealth - health);
        DamageSource source = player.getLastDamageSource();
        boolean newSource = source != null && source != lastSource;
        // The timer counts down every tick; standing still or up means it was started again.
        boolean hurt = player.hurtTime > 0 && player.hurtTime >= lastHurtTime;

        if (open != null && ticks - open.tick > WINDOW_TICKS) open = null;
        // A second named source while the open hit already has one is a second hit, from another
        // attacker; a hurt timer started again inside the window is the same hit's health update.
        if (player.isAlive() && (open == null ? hurt || newSource : newSource && open.exact)) {
            open = new Hit(ticks);
            if (!newSource || !useSource(open, source, player)) guess(open, player, level);
            log(mc, open, hurt, newSource, drop, source);
        } else if (open != null && newSource) {
            useSource(open, source, player);
        }
        if (open != null) {
            open.damage += drop;
            show(open, player, now);
        }

        rememberProjectiles(player, level);
        remember(player, health);
        lastSource = source;
        expire(now);
    }

    private static void remember(LocalPlayer player, float health) {
        lastHealth = health;
        lastHurtTime = player.hurtTime;
        lastFallDistance = player.fallDistance;
    }

    private static void forget() {
        INDICATORS.clear();
        open = null;
        lastLevel = null;
        lastPlayer = null;
        lastSource = null;
        projectileCount = 0;
    }

    /**
     * Reads a hit's direction off the server's damage source. False when the source says nothing
     * either way, as Hypixel's do; then the hit is left to {@link #guess}.
     */
    private static boolean useSource(Hit hit, DamageSource source, LocalPlayer player) {
        Verdict verdict = locate(source, player, POINT);
        if (verdict == Verdict.SILENT) return false;
        if (verdict == Verdict.NO_DIRECTION) {
            hit.cancelled = true;
            hit.located = false;
            hit.how = "the damage source (" + source.getMsgId() + ", no direction)";
            return true;
        }
        hit.cancelled = false;
        hit.located = true;
        hit.exact = true;
        hit.x = POINT[0];
        hit.z = POINT[1];
        hit.how = "the damage source (" + source.getMsgId() + ")";
        return true;
    }

    private static Verdict locate(DamageSource source, LocalPlayer player, double[] out) {
        Entity direct = source.getDirectEntity();
        Entity cause = source.getEntity();
        if (direct instanceof Projectile projectile) {
            Vec3 motion = motion(projectile);
            double speed = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
            if (speed >= MIN_PROJECTILE_SPEED) {
                out[0] = player.getX() - motion.x / speed * FAR;
                out[1] = player.getZ() - motion.z / speed * FAR;
                return Verdict.LOCATED;
            }
            // A projectile too slow to have a heading: whoever shot it, else where it is.
            Entity from = cause != null && cause != player && cause != projectile ? cause : projectile;
            out[0] = from.getX();
            out[1] = from.getZ();
            return Verdict.LOCATED;
        }
        Vec3 position = source.sourcePositionRaw();
        if (position != null) {
            out[0] = position.x;
            out[1] = position.z;
            return Verdict.LOCATED;
        }
        Entity from = direct != null && direct != player ? direct : cause != null && cause != player ? cause : null;
        if (from != null) {
            out[0] = from.getX();
            out[1] = from.getZ();
            return Verdict.LOCATED;
        }
        for (ResourceKey<DamageType> type : NO_DIRECTION) {
            if (source.is(type)) return Verdict.NO_DIRECTION;
        }
        return Verdict.SILENT;
    }

    /** Where a hit without a source came from: a projectile that ran into the player, else a mob in reach. */
    private static void guess(Hit hit, LocalPlayer player, ClientLevel level) {
        if (projectileHeading(player, level, POINT)) {
            hit.located = true;
            hit.x = player.getX() + POINT[0] * FAR;
            hit.z = player.getZ() + POINT[1] * FAR;
            hit.how = "a projectile";
            return;
        }
        LivingEntity attacker = meleeAttacker(player, level, struckByTheWorld(player, level));
        if (attacker != null) {
            hit.located = true;
            hit.x = attacker.getX();
            hit.z = attacker.getZ();
            hit.how = "a mob in reach (" + attacker.getType().getDescriptionId() + ")";
        }
    }

    /**
     * Whether the hit may just as well have been the world's: the player burns, stands in lava,
     * landed from a fall this tick, is out of air, below the world or poisoned.
     */
    private static boolean struckByTheWorld(LocalPlayer player, ClientLevel level) {
        boolean landed = lastFallDistance > 3.0 && player.onGround();
        return player.isOnFire() || player.isInLava() || landed || player.getAirSupply() <= 0
                || player.getY() < level.getMinY()
                || player.hasEffect(MobEffects.POISON) || player.hasEffect(MobEffects.WITHER);
    }

    /**
     * The way back along the path of a projectile that just ran into the player, as a horizontal
     * unit vector into {@code out}. Last tick's projectiles are checked over their next two ticks
     * (the hit usually removes them); the ones still here from a tick back to a tick ahead.
     */
    private static boolean projectileHeading(LocalPlayer player, ClientLevel level, double[] out) {
        AABB box = player.getBoundingBox().inflate(PROJECTILE_MARGIN);
        Vec3 center = box.getCenter();
        double best = Double.MAX_VALUE;
        for (int i = 0; i < projectileCount; i++) {
            int k = i * 6;
            double x = PROJECTILES[k], y = PROJECTILES[k + 1], z = PROJECTILES[k + 2];
            double vx = PROJECTILES[k + 3], vy = PROJECTILES[k + 4], vz = PROJECTILES[k + 5];
            if (!HitDirectionMath.pathEnters(x, y, z, x + 2 * vx, y + 2 * vy, z + 2 * vz,
                    box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) continue;
            double distance = center.distanceToSqr(x, y, z);
            if (distance < best && heading(vx, vz, out)) best = distance;
        }
        for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, box.inflate(4.0))) {
            if (projectile.getOwner() == player) continue;
            Vec3 v = motion(projectile);
            double x = projectile.getX(), y = projectile.getY(), z = projectile.getZ();
            if (!HitDirectionMath.pathEnters(x - v.x, y - v.y, z - v.z, x + v.x, y + v.y, z + v.z,
                    box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) continue;
            double distance = center.distanceToSqr(x - v.x, y - v.y, z - v.z);
            if (distance < best && heading(v.x, v.z, out)) best = distance;
        }
        return best < Double.MAX_VALUE;
    }

    /** The horizontal way a projectile came from, as a unit vector; false without a heading. */
    private static boolean heading(double vx, double vz, double[] out) {
        double speed = Math.sqrt(vx * vx + vz * vz);
        if (speed < MIN_PROJECTILE_SPEED) return false;
        out[0] = -vx / speed;
        out[1] = -vz / speed;
        return true;
    }

    /**
     * The mob most likely to have hit the player: within reach, in plain sight, and among those the
     * one swinging, closest and facing them. Real players count off SkyBlock only: there is no PvP
     * there, and SkyBlock's player-shaped mobs are told apart by their version 2 ids.
     */
    private static LivingEntity meleeAttacker(LocalPlayer player, ClientLevel level, boolean strict) {
        AABB box = player.getBoundingBox();
        boolean skyblock = SkyblockUtils.isOnSkyblock();
        List<Entity> near = level.getEntities(player, box.inflate(HitDirectionMath.MELEE_REACH + 0.5),
                e -> e instanceof LivingEntity && !(e instanceof ArmorStand));
        List<Candidate> candidates = new ArrayList<>();
        for (Entity entity : near) {
            LivingEntity living = (LivingEntity) entity;
            if (!living.isAlive() || living.isInvisibleTo(player)) continue;
            if (player.hasPassenger(living) || living.hasPassenger(player)) continue;
            if (living instanceof TamableAnimal pet && pet.isOwnedBy(player)) continue;
            if (skyblock && living instanceof Player other && other.getUUID().version() != 2) continue;
            AABB other = living.getBoundingBox();
            double gap = HitDirectionMath.boxGap(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ,
                    other.minX, other.minY, other.minZ, other.maxX, other.maxY, other.maxZ);
            boolean hostile = living instanceof Enemy || living instanceof NeutralMob || living instanceof Player;
            double score = HitDirectionMath.meleeScore(gap, living.isSwinging(), facing(living, player), hostile, strict);
            if (!Double.isNaN(score)) candidates.add(new Candidate(living, score));
        }
        candidates.sort(Comparator.comparingDouble(Candidate::score));
        for (Candidate candidate : candidates) {
            // The sight check is a ray through the blocks, so only until the first one passes.
            if (player.hasLineOfSight(candidate.entity())) return candidate.entity();
        }
        return null;
    }

    private record Candidate(LivingEntity entity, double score) {
    }

    /** The cosine between where a mob looks and the way to the player, sideways only. */
    private static double facing(LivingEntity mob, LocalPlayer player) {
        Vec3 look = mob.getViewVector(1.0f);
        double dx = player.getX() - mob.getX();
        double dz = player.getZ() - mob.getZ();
        double toPlayer = Math.sqrt(dx * dx + dz * dz);
        double lookLength = Math.sqrt(look.x * look.x + look.z * look.z);
        if (toPlayer < 1.0e-3 || lookLength < 1.0e-3) return 0.0;
        return (look.x * dx + look.z * dz) / (toPlayer * lookLength);
    }

    /**
     * How an entity moves per tick: its motion, or how far it went this tick when that is more.
     * The server moves some projectiles itself, and those have no motion of their own here.
     */
    private static Vec3 motion(Entity entity) {
        Vec3 motion = entity.getDeltaMovement();
        double mx = entity.getX() - entity.xo;
        double my = entity.getY() - entity.yo;
        double mz = entity.getZ() - entity.zo;
        return mx * mx + my * my + mz * mz > motion.lengthSqr() ? new Vec3(mx, my, mz) : motion;
    }

    private static void rememberProjectiles(LocalPlayer player, ClientLevel level) {
        projectileCount = 0;
        for (Projectile projectile : level.getEntitiesOfClass(Projectile.class,
                player.getBoundingBox().inflate(PROJECTILE_SCAN))) {
            if (projectileCount == MAX_PROJECTILES) break;
            if (projectile.getOwner() == player) continue;
            Vec3 v = motion(projectile);
            if (v.lengthSqr() < MIN_PROJECTILE_SPEED * MIN_PROJECTILE_SPEED) continue;
            int k = projectileCount++ * 6;
            PROJECTILES[k] = projectile.getX();
            PROJECTILES[k + 1] = projectile.getY();
            PROJECTILES[k + 2] = projectile.getZ();
            PROJECTILES[k + 3] = v.x;
            PROJECTILES[k + 4] = v.y;
            PROJECTILES[k + 5] = v.z;
        }
    }

    /** Puts up the hit's arc once it has a direction and has done enough damage, or updates it. */
    private static void show(Hit hit, LocalPlayer player, long now) {
        if (hit.cancelled) {
            if (hit.indicator != null) INDICATORS.remove(hit.indicator);
            hit.indicator = null;
            return;
        }
        if (!hit.located) return;
        double share = hit.damage / Math.max(1.0f, player.getMaxHealth());
        if (!HitDirectionMath.passes(share, AlpakaConfig.instance.hitDirectionMinDamage)) return;
        float strength = HitDirectionMath.strength(share);
        if (hit.indicator == null) {
            double dx = hit.x - player.getX();
            double dz = hit.z - player.getZ();
            if (dx * dx + dz * dz < MIN_SOURCE_DISTANCE_SQR) return;
            if (INDICATORS.size() >= MAX_INDICATORS) INDICATORS.remove(0);
            hit.indicator = new HitIndicator(hit.x, hit.z, now, strength);
            INDICATORS.add(hit.indicator);
        } else {
            hit.indicator.sourceX = hit.x;
            hit.indicator.sourceZ = hit.z;
            hit.indicator.strength = Math.max(hit.indicator.strength, strength);
        }
    }

    private static void expire(long now) {
        long duration = durationMs();
        INDICATORS.removeIf(indicator -> now - indicator.bornMs >= duration);
    }

    /** How long an arc lasts, from the setting, within its slider's range. */
    static long durationMs() {
        float seconds = AlpakaConfig.instance.hitDirectionDuration;
        if (!(seconds >= 0.3f)) seconds = 0.3f;
        return Math.round(Math.min(seconds, 5.0f) * 1000.0f);
    }

    /**
     * Once per connection, how the first hit arrived and how its direction was found, so a log from
     * a server shows what that server sends (Hypixel's hits carry no source).
     */
    private static void log(Minecraft mc, Hit hit, boolean hurt, boolean newSource, float drop, DamageSource source) {
        Object connection = mc.getConnection();
        if (connection == null || connection == loggedFor.get()) return;
        loggedFor = new WeakReference<>(connection);
        String sourceText = source == null ? "none"
                : source.getMsgId() + (source.getEntity() != null || source.getDirectEntity() != null ? " with an attacker"
                : source.sourcePositionRaw() != null ? " with a position" : " without an attacker");
        AlpakaAddons.LOGGER.info("Hit Direction: first hit on this server: hurt timer {}, new damage source {} ({}), "
                        + "health drop {} so far; direction from {}",
                hurt, newSource, sourceText, drop, hit.how);
    }

    /**
     * For the screenshot tour: three arcs as hits from the front left, the right and behind, light
     * to heavy, around the player as they stand.
     */
    public static void devShowSamples() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        long now = Util.getMillis();
        INDICATORS.clear();
        double[] angles = {-40.0, 95.0, 180.0};
        float[] strengths = {0.9f, 0.25f, 0.6f};
        for (int i = 0; i < angles.length; i++) {
            HitDirectionMath.worldDirection(angles[i], mc.gameRenderer.mainCamera().yRot(), POINT);
            INDICATORS.add(new HitIndicator(player.getX() + POINT[0] * 4.0, player.getZ() + POINT[1] * 4.0, now, strengths[i]));
        }
    }
}
