package net.alpaka.addons.features.hitmarker;

import net.alpaka.addons.compat.GnetumCompat;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.damagetags.DamageTagFeature;
import net.alpaka.addons.features.hitmarker.HitAttribution.Answer;
import net.alpaka.addons.features.hitmarker.HitAttribution.Sign;
import net.alpaka.addons.features.hitmarker.HitMarkerAnimation.Frame;
import net.alpaka.addons.features.hitmarker.HitMarkerAnimation.Kind;
import net.alpaka.addons.features.hitmarker.HitMarkerShape.Shape;
import net.alpaka.addons.features.sound.CustomSoundFeature;
import net.alpaka.addons.mixin.LivingEntityDeadAccessor;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/**
 * Hit Markers: a small X flashes around the crosshair when one of the player's hits lands, white for
 * a hit, in its own color and a little bigger for a crit, red with a second beat for a kill.
 *
 * What counts as the player's hit, all of it read from what the server sends for display anyway
 * (see {@link HitAttribution}):
 * <ul>
 *   <li>A swing at a mob (the attack the player just sent) answered within a second by that mob's
 *       hurt animation or by a damage number next to it. One answer per swing.</li>
 *   <li>A hurt animation on a mob that one of the player's own arrows is flying through or just
 *       vanished at.</li>
 *   <li>On SkyBlock, with Ability Hits on: the first damage number next to a mob within 16 blocks
 *       shortly after a right-click with an item whose lore names a right-click ability that deals
 *       damage. One marker per use.</li>
 * </ul>
 * A crit is a hit whose damage number carries Hypixel's crit stars. A kill is the death of a mob
 * one of these hits landed on a moment before, or that a swing was still on its way to.
 *
 * Neither a hurt animation nor a damage number says whose hit it was, so a teammate's hit on the
 * same mob in the same split second can stand in for a swing of the player's that missed. Damage
 * over time, pets, summons and left-click abilities show nothing.
 *
 * The marker sits around the vanilla crosshair, in whole pixels of the screen, and only where the
 * crosshair is drawn: in first person, outside spectator mode, with the HUD shown.
 */
public final class HitMarkerFeature {

    /** The choices of the Size setting, smallest first. */
    public static final String[] SIZE_NAMES = {"Small", "Normal", "Large", "Huge"};
    /**
     * By size: GUI pixels along the diagonal from the crosshair's middle pixel to an arm's first
     * pixel, and pixels per arm. The crosshair's own arms reach four pixels out; even the smallest
     * gap leaves a free row between them and the X.
     */
    private static final int[] GAP = {2, 3, 4, 5};
    private static final int[] LENGTH = {2, 3, 4, 5};

    /** The Duration setting's range: how long a plain hit's marker stays. */
    public static final int MIN_DURATION_MS = 150;
    public static final int MAX_DURATION_MS = 800;

    private static final Identifier ELEMENT = Identifier.fromNamespaceAndPath("alpaka", "hit_marker");
    private static final String GNETUM_REASON = "AlpakaAddons hit marker animates every frame";
    /** The outline's opacity at a fully opaque marker. */
    private static final float OUTLINE_ALPHA = 0.55f;
    /** How far a kill's flash at its start lightens its color. */
    private static final float FLASH_WHITE = 0.6f;

    /**
     * How far around a mob's box its damage number may appear and still be its. Hypixel puts them
     * 1.7 to 2.5 blocks from the mob, in a random direction (game logs).
     */
    private static final double NUMBER_REACH_H = 2.5;
    private static final double NUMBER_REACH_V = 2.0;
    /**
     * How long a new armor stand is watched: its name follows it in a moment, and a damage number
     * may wait this long for the hurt animation of its hit to come.
     */
    private static final long NUMBER_KEEP_MS = 250L;
    /** How far from the player an ability's damage numbers count. */
    private static final double ABILITY_RANGE = 16.0;
    /** How far from an ability's damage number the mob it hit may be. */
    private static final double ABILITY_MOB_REACH = 2.5;
    /**
     * A plain damage number right next to the player shortly after they were hurt is the damage
     * they took: Hypixel shows that the same way, in gray.
     */
    private static final long PLAYER_HURT_MS = 150L;
    private static final double PLAYER_NUMBER_REACH = 2.5;
    /** One hit can reach the client as both the damage event and the hurt animation. */
    private static final long HURT_DEDUPE_MS = 30L;

    /** How far around a mob's box one of the player's arrows may be to have hit it. */
    private static final double ARROW_REACH = 3.5;
    /** How long a removed arrow can still have hit something: its removal and the hurt come together. */
    private static final long ARROW_GONE_MS = 250L;
    /** Squared blocks per tick below which an arrow is lying still. */
    private static final double ARROW_MOVING_SQR = 0.05 * 0.05;
    /** An arrow lying still this long, or flying this long, hits nothing any more. */
    private static final int ARROW_STILL_TICKS = 10;
    private static final int ARROW_MAX_TICKS = 200;
    /** Ticks to wait for an arrow's owner when it arrived without one. */
    private static final int OWNER_WAIT_TICKS = 5;

    /** The fewest milliseconds between two hit sounds and two kill sounds, so a stream stays clean. */
    private static final long HIT_SOUND_GAP_MS = 55L;
    private static final long KILL_SOUND_GAP_MS = 120L;
    private static final float CRIT_PITCH = 1.2f;
    /** The Test Sound button plays the kill this long after the hit. */
    private static final long TEST_KILL_DELAY_MS = 350L;

    /** The preview of {@code /alpakadebug hitmarkers}: two hits, a crit and a kill. */
    private static final long[] PREVIEW_AT = {0L, 160L, 320L, 700L};
    private static final Kind[] PREVIEW_KIND = {Kind.HIT, Kind.HIT, Kind.CRIT, Kind.KILL};

    /** A new armor stand that may turn out to be a damage number. */
    private record FreshNumber(ArmorStand stand, long loadedAt) {}

    /** One of the player's arrows, or one whose owner is not known yet. */
    private static final class OwnArrow {
        final AbstractArrow arrow;
        boolean confirmed;
        int ownerWait;
        double lastX, lastY, lastZ;
        boolean moving = true;
        int stillTicks;
        long removedAt = -1L;
        /** The mobs this arrow already hit; a piercing arrow hits each once. */
        Set<Integer> hit;

        OwnArrow(AbstractArrow arrow, boolean confirmed) {
            this.arrow = arrow;
            this.confirmed = confirmed;
            lastX = arrow.getX();
            lastY = arrow.getY();
            lastZ = arrow.getZ();
        }
    }

    private static final HitAttribution HITS = new HitAttribution();
    private static final HitMarkerAnimation MARKER = new HitMarkerAnimation();
    private static final List<FreshNumber> NUMBERS = new ArrayList<>();
    private static final List<OwnArrow> ARROWS = new ArrayList<>();
    /** Shapes already built, by size and push; the pop goes through the same few every time. */
    private static final Map<Long, Shape> SHAPES = new HashMap<>();
    private static final int MAX_SHAPES = 128;
    private static long lastShapeKey = -1L;
    private static Shape lastShape;

    /** The level everything tracked belongs to; another one starts over. */
    private static ClientLevel trackedLevel;
    /** The strongest marker due since the last flush, or null. */
    private static Kind queued;
    private static int lastHurtId = -1;
    private static long lastHurtAt;
    private static long playerHurtAt = Long.MIN_VALUE;
    private static long lastHitSoundAt = Long.MIN_VALUE;
    private static long lastKillSoundAt = Long.MIN_VALUE;
    private static long testKillSoundAt = -1L;
    private static long previewStart = -1L;
    private static int previewNext;
    /** The item last checked for a damaging ability, and what its lore said. */
    private static ItemStack abilityStack;
    private static boolean abilityDeals;
    /** A frame pinned for the screenshot tour, or null. */
    private static Frame pinned;

    /** Entity ids collected before acting on them, since acting changes what is being walked. */
    private static int[] ids = new int[16];
    private static int idCount;
    private static final IntConsumer COLLECT = id -> {
        if (idCount == ids.length) ids = Arrays.copyOf(ids, idCount * 2);
        ids[idCount++] = id;
    };

    private HitMarkerFeature() {
    }

    public static void register() {
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, ELEMENT, HitMarkerFeature::extract);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            onAttack(player, level, entity);
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            onUse(player, level, hand);
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            onUse(player, level, hand);
            return InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            onUse(player, level, hand);
            return InteractionResult.PASS;
        });
        ClientEntityEvents.ENTITY_LOAD.register(HitMarkerFeature::onEntityLoad);
        ClientTickEvents.END_CLIENT_TICK.register(HitMarkerFeature::onTick);
    }

    private static boolean enabled() {
        return AlpakaConfig.instance.hitMarkersEnabled;
    }

    // ---- What the client sees ----

    /** The player swung at an entity; Fabric calls this on both sides, the server's is skipped. */
    private static void onAttack(Player player, Level level, Entity entity) {
        if (!level.isClientSide() || !enabled() || player != Minecraft.getInstance().player) return;
        // A body still falling over takes no hits; its death would only be counted again.
        if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand || isDying(living)) return;
        HITS.attack(entity.getId(), Util.getMillis());
    }

    /** A right-click with the main hand: an ability, if the held item's lore names a damaging one. */
    private static void onUse(Player player, Level level, InteractionHand hand) {
        if (!level.isClientSide() || hand != InteractionHand.MAIN_HAND || !enabled()) return;
        if (!AlpakaConfig.instance.hitMarkerAbilities || player != Minecraft.getInstance().player) return;
        if (!SkyblockUtils.isOnSkyblock()) return;
        if (dealsDamageOnRightClick(player.getMainHandItem())) HITS.abilityUsed(Util.getMillis());
    }

    private static boolean dealsDamageOnRightClick(ItemStack stack) {
        // Hypixel sends a new stack whenever an item changes, so the same object reads the same.
        if (stack != abilityStack) {
            abilityStack = stack;
            abilityDeals = readsDamagingAbility(stack);
        }
        return abilityDeals;
    }

    private static boolean readsDamagingAbility(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null || lore.lines().isEmpty()) return false;
        List<String> lines = new ArrayList<>(lore.lines().size());
        for (Component line : lore.lines()) lines.add(SkyblockUtils.cleanColor(line.getString()));
        return AbilityLore.dealsDamageOnRightClick(lines);
    }

    private static void onEntityLoad(Entity entity, ClientLevel level) {
        if (!enabled()) return;
        long now = Util.getMillis();
        if (entity instanceof ArmorStand stand) {
            // Only while a number could mean something: then new stands are few.
            if (HITS.wantsDamageNumbers(now) || !ARROWS.isEmpty()) NUMBERS.add(new FreshNumber(stand, now));
        } else if (entity instanceof AbstractArrow arrow) {
            Entity owner = arrow.getOwner();
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null && (owner == null || owner == player)) ARROWS.add(new OwnArrow(arrow, owner == player));
        }
    }

    /** A living entity's hurt animation started: the damage event, or the hurt animation packet. */
    public static void onHurt(LivingEntity entity) {
        if (!enabled()) return;
        long now = Util.getMillis();
        if (entity == Minecraft.getInstance().player) {
            playerHurtAt = now;
            return;
        }
        int id = entity.getId();
        if (id == lastHurtId && now - lastHurtAt <= HURT_DEDUPE_MS) return;
        lastHurtId = id;
        lastHurtAt = now;

        Answer answer = HITS.answer(id, Sign.HURT, now);
        if (answer == Answer.NEW_HIT) {
            queue(Kind.HIT);
        } else if (answer == Answer.NONE && !isRealPlayer(entity) && arrowHit(entity, now)) {
            // A teammate hurt by a mob while one of the player's arrows flies past is no hit.
            HITS.landed(id, Sign.HURT, now);
            queue(Kind.HIT);
        }
    }

    /** A living entity died: the death event. */
    public static void onDeath(LivingEntity entity) {
        if (!enabled() || entity == Minecraft.getInstance().player) return;
        if (HITS.died(entity.getId(), Util.getMillis())) queue(Kind.KILL);
    }

    /** Whether one of the player's arrows is flying through this mob, or just vanished at it. */
    private static boolean arrowHit(LivingEntity target, long now) {
        if (ARROWS.isEmpty()) return false;
        AABB reach = target.getBoundingBox().inflate(ARROW_REACH);
        for (OwnArrow own : ARROWS) {
            if (!own.confirmed) continue;
            AbstractArrow arrow = own.arrow;
            boolean live = !arrow.isRemoved() && own.moving;
            boolean justGone = arrow.isRemoved() && (own.removedAt < 0 || now - own.removedAt <= ARROW_GONE_MS);
            if (!live && !justGone) continue;
            if (!reach.contains(arrow.getX(), arrow.getY(), arrow.getZ())) continue;
            if (own.hit == null) own.hit = new HashSet<>(2);
            if (own.hit.add(target.getId())) return true;
        }
        return false;
    }

    // ---- Turning it into markers ----

    private static void onTick(Minecraft mc) {
        long now = Util.getMillis();
        if (testKillSoundAt >= 0 && now >= testKillSoundAt) {
            testKillSoundAt = -1L;
            CustomSoundFeature.playHitMarkerSound(true, 1.0f, AlpakaConfig.instance.hitMarkerKillVolume);
        }
        resolve(mc, now);
        if (enabled() && !ARROWS.isEmpty()) updateArrows(mc.player, now);
    }

    /**
     * Reads what came in since the last call and shows the marker it adds up to. Runs at the end of
     * every tick and before every frame of the marker, so a hit shows on the next frame; calling it
     * twice in a row does nothing the second time.
     */
    private static void resolve(Minecraft mc, long now) {
        if (mc.level != trackedLevel) {
            reset();
            trackedLevel = mc.level;
        }
        if (trackedLevel != null && enabled()) {
            if (!NUMBERS.isEmpty()) readNumbers(mc, now);
            if (!HITS.isIdle(now)) pollDeaths(now);
            HITS.prune(now);
        } else if (!HITS.isIdle(now) || !NUMBERS.isEmpty() || !ARROWS.isEmpty()) {
            reset();
        }
        if (previewStart >= 0) {
            while (previewNext < PREVIEW_AT.length && now - previewStart >= PREVIEW_AT[previewNext]) {
                queue(PREVIEW_KIND[previewNext++]);
            }
            if (previewNext == PREVIEW_AT.length) previewStart = -1L;
        }
        flush(now);
    }

    private static void queue(Kind kind) {
        if (queued == null || kind.ordinal() > queued.ordinal()) queued = kind;
    }

    private static void flush(long now) {
        Kind kind = queued;
        if (kind == null) return;
        queued = null;
        MARKER.trigger(kind, now, durationMs());
        if (AlpakaConfig.instance.hitMarkerSound) playMarkerSound(kind, now);
    }

    private static void playMarkerSound(Kind kind, long now) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        if (kind == Kind.KILL) {
            if (now - lastKillSoundAt < KILL_SOUND_GAP_MS) return;
            lastKillSoundAt = now;
            lastHitSoundAt = now;
            CustomSoundFeature.playHitMarkerSound(true, 1.0f, cfg.hitMarkerKillVolume);
            return;
        }
        if (now - lastHitSoundAt < HIT_SOUND_GAP_MS) return;
        lastHitSoundAt = now;
        // A slightly different pitch each time, so a stream of hits does not drone.
        float pitch = kind == Kind.CRIT ? CRIT_PITCH : 0.96f + ThreadLocalRandom.current().nextFloat() * 0.08f;
        CustomSoundFeature.playHitMarkerSound(false, pitch, cfg.hitMarkerHitVolume);
    }

    /** New armor stands that have their names by now: damage numbers, matched to the player's hits. */
    private static void readNumbers(Minecraft mc, long now) {
        for (int i = 0; i < NUMBERS.size(); ) {
            FreshNumber fresh = NUMBERS.get(i);
            ArmorStand stand = fresh.stand();
            boolean expired = stand.isRemoved() || now - fresh.loadedAt() > NUMBER_KEEP_MS;
            DamageTagFeature.Splash splash = expired ? null : DamageTagFeature.parseSplash(stand);
            boolean settled = expired || (splash == null && stand.getCustomName() != null)
                    || (splash != null && onNumber(mc, stand, splash, now));
            if (settled) {
                NUMBERS.remove(i);
            } else {
                i++;
            }
        }
    }

    /** A damage number: whether it was matched to one of the player's hits. */
    private static boolean onNumber(Minecraft mc, ArmorStand stand, DamageTagFeature.Splash splash, long now) {
        LocalPlayer player = mc.player;
        if (player == null) return true;
        Vec3 at = stand.position();
        Kind kind = splash.crit() ? Kind.CRIT : Kind.HIT;
        // The damage the player takes shows the same way, in gray, right next to them.
        boolean nearHurtPlayer = !splash.crit() && now - playerHurtAt <= PLAYER_HURT_MS;

        LivingEntity target = nearestCandidate(at, now);
        if (target != null && !(nearHurtPlayer
                && player.distanceToSqr(at) < target.getBoundingBox().getCenter().distanceToSqr(at))) {
            Answer answer = HITS.answer(target.getId(), Sign.NUMBER, now);
            if (answer == Answer.NEW_HIT) {
                queue(kind);
                return true;
            }
            if (answer == Answer.SAME_HIT) {
                // The hurt animation showed the hit already; the number can still make it a crit.
                if (splash.crit()) queue(Kind.CRIT);
                return true;
            }
        }

        if (HITS.inAbilityWindow(now) && AlpakaConfig.instance.hitMarkerAbilities) {
            double toPlayer = player.distanceToSqr(at);
            if (toPlayer > ABILITY_RANGE * ABILITY_RANGE) return false;
            if (nearHurtPlayer && toPlayer <= PLAYER_NUMBER_REACH * PLAYER_NUMBER_REACH) return false;
            LivingEntity mob = nearestMob(at, player);
            if (mob == null) return false;
            HITS.landed(mob.getId(), Sign.NUMBER, now);
            if (HITS.answerAbility(now)) queue(kind);
            return true;
        }
        return false;
    }

    /** The entity nearest to a damage number among those a number could belong to, or null. */
    private static LivingEntity nearestCandidate(Vec3 at, long now) {
        idCount = 0;
        HITS.forEachNumberCandidate(now, COLLECT);
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < idCount; i++) {
            if (!(trackedLevel.getEntity(ids[i]) instanceof LivingEntity living)) continue;
            AABB box = living.getBoundingBox();
            if (!box.inflate(NUMBER_REACH_H, NUMBER_REACH_V, NUMBER_REACH_H).contains(at)) continue;
            double distance = box.getCenter().distanceToSqr(at);
            if (distance < bestDistance) {
                best = living;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** The mob an ability's damage number stands next to, or null. Real players are no mobs. */
    private static LivingEntity nearestMob(Vec3 at, LocalPlayer player) {
        List<LivingEntity> near = trackedLevel.getEntitiesOfClass(LivingEntity.class,
                new AABB(at, at).inflate(ABILITY_MOB_REACH),
                e -> !(e instanceof ArmorStand) && e != player && !isRealPlayer(e));
        LivingEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (LivingEntity mob : near) {
            double distance = mob.getBoundingBox().getCenter().distanceToSqr(at);
            if (distance < bestDistance) {
                best = mob;
                bestDistance = distance;
            }
        }
        return best;
    }

    /** Hypixel's player-shaped mobs have version 2 UUIDs; a real player's is version 4. */
    private static boolean isRealPlayer(Entity entity) {
        return entity instanceof Player && entity.getUUID().version() == 4;
    }

    /** Deaths the death event did not report: the health reaching zero is enough. */
    private static void pollDeaths(long now) {
        idCount = 0;
        HITS.forEachKillCandidate(now, COLLECT);
        for (int i = 0; i < idCount; i++) {
            int id = ids[i];
            if (trackedLevel.getEntity(id) instanceof LivingEntity living && isDying(living) && HITS.died(id, now)) {
                queue(Kind.KILL);
            }
        }
    }

    /** As Hide Mob Deaths reads it: no health, the death timer running, or the death event's flag. */
    private static boolean isDying(LivingEntity living) {
        return living.deathTime > 0 || living.isDeadOrDying() || ((LivingEntityDeadAccessor) living).alpaka$isDead();
    }

    private static void updateArrows(LocalPlayer player, long now) {
        for (Iterator<OwnArrow> it = ARROWS.iterator(); it.hasNext(); ) {
            OwnArrow own = it.next();
            AbstractArrow arrow = own.arrow;
            if (!own.confirmed) {
                Entity owner = arrow.getOwner();
                if (owner != null && owner == player) {
                    own.confirmed = true;
                } else {
                    if (owner != null || arrow.isRemoved() || ++own.ownerWait > OWNER_WAIT_TICKS) it.remove();
                    continue;
                }
            }
            if (arrow.isRemoved()) {
                if (own.removedAt < 0) {
                    own.removedAt = now;
                } else if (now - own.removedAt > ARROW_GONE_MS) {
                    it.remove();
                }
                continue;
            }
            double dx = arrow.getX() - own.lastX, dy = arrow.getY() - own.lastY, dz = arrow.getZ() - own.lastZ;
            own.moving = dx * dx + dy * dy + dz * dz > ARROW_MOVING_SQR;
            own.stillTicks = own.moving ? 0 : own.stillTicks + 1;
            own.lastX = arrow.getX();
            own.lastY = arrow.getY();
            own.lastZ = arrow.getZ();
            if (own.stillTicks > ARROW_STILL_TICKS || arrow.tickCount > ARROW_MAX_TICKS) it.remove();
        }
    }

    private static void reset() {
        HITS.clear();
        MARKER.clear();
        NUMBERS.clear();
        ARROWS.clear();
        queued = null;
        lastHurtId = -1;
        playerHurtAt = Long.MIN_VALUE;
        abilityStack = null;
    }

    private static long durationMs() {
        return Math.clamp(AlpakaConfig.instance.hitMarkerDurationMs, MIN_DURATION_MS, MAX_DURATION_MS);
    }

    // ---- Drawing ----

    private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        resolve(mc, now);
        Frame frame = pinned != null ? pinned : MARKER.frame(now, durationMs());
        if (!enabled() && frame == null) return;
        // Gnetum would otherwise keep a frame of the marker in its HUD cache and miss the next one.
        GnetumCompat.keepOutOfCache(GNETUM_REASON);
        if (frame == null || frame.alpha() <= 0f) return;
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || !mc.options.getCameraType().isFirstPerson()) return;
        draw(graphics, frame, Math.max(1, mc.getWindow().getGuiScale()));
    }

    private static void draw(GuiGraphicsExtractor graphics, Frame frame, int unit) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        int size = Math.clamp(cfg.hitMarkerSize, 0, SIZE_NAMES.length - 1);
        // A crit and a kill are a pixel longer per arm.
        int length = LENGTH[size] + (frame.kind() == Kind.HIT ? 0 : 1);
        int push = Math.round(frame.push() * unit);
        int outline = cfg.hitMarkerOutline ? Math.max(1, (unit + 1) / 3) : 0;
        Shape shape = shape(unit, GAP[size], length, push, outline);

        int base = switch (frame.kind()) {
            case HIT -> cfg.hitMarkerNormalColor;
            case CRIT -> cfg.hitMarkerCritColor;
            case KILL -> cfg.hitMarkerKillColor;
        };
        if (frame.flash() > 0f) base = lighten(base, frame.flash() * FLASH_WHITE);
        float alpha = ((base >>> 24) / 255f) * frame.alpha();
        int color = (Math.round(alpha * 255f) << 24) | (base & 0xFFFFFF);
        int dark = Math.round(alpha * OUTLINE_ALPHA * 255f) << 24;

        // The crosshair's middle pixel, as vanilla places the crosshair, in screen pixels.
        int x = ((graphics.guiWidth() - 15) / 2 + 7) * unit;
        int y = ((graphics.guiHeight() - 15) / 2 + 7) * unit;
        graphics.pose().pushMatrix();
        graphics.pose().scale(1f / unit, 1f / unit);
        if ((dark >>> 24) > 0) {
            for (int[] r : shape.outline()) graphics.fill(x + r[0], y + r[1], x + r[2], y + r[3], dark);
        }
        for (int[] r : shape.marks()) graphics.fill(x + r[0], y + r[1], x + r[2], y + r[3], color);
        graphics.pose().popMatrix();
    }

    private static Shape shape(int unit, int gap, int length, int push, int outline) {
        long key = ((long) unit << 40) | ((long) gap << 32) | ((long) length << 24) | ((long) push << 8) | outline;
        // Most frames show the same shape as the one before; that one needs no boxed map key.
        if (key == lastShapeKey && lastShape != null) return lastShape;
        Shape shape = SHAPES.get(key);
        if (shape == null) {
            if (SHAPES.size() >= MAX_SHAPES) SHAPES.clear();
            shape = HitMarkerShape.build(unit, gap, length, push, outline);
            SHAPES.put(key, shape);
        }
        lastShapeKey = key;
        lastShape = shape;
        return shape;
    }

    /** The color moved toward white by {@code amount} (0 to 1), its alpha kept. */
    private static int lighten(int argb, float amount) {
        int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        r += Math.round((255 - r) * amount);
        g += Math.round((255 - g) * amount);
        b += Math.round((255 - b) * amount);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    // ---- Settings, debug and tour ----

    /** The Test Sound button: the hit sound, then the kill sound, even while Sound is off. */
    public static void testSound() {
        CustomSoundFeature.playHitMarkerSound(false, 1.0f, AlpakaConfig.instance.hitMarkerHitVolume);
        testKillSoundAt = Util.getMillis() + TEST_KILL_DELAY_MS;
    }

    /** {@code /alpakadebug hitmarkers}: two hits, a crit and a kill, whether the feature is on or not. */
    public static void preview() {
        previewStart = Util.getMillis();
        previewNext = 0;
    }

    /**
     * Pins the marker at one moment of its animation, for the screenshot tour: this kind, this many
     * milliseconds after its hit. Null takes the pin away.
     */
    public static void devPin(String kind, long ageMs) {
        if (kind == null) {
            pinned = null;
            return;
        }
        HitMarkerAnimation animation = new HitMarkerAnimation();
        animation.trigger(Kind.valueOf(kind), 0L, durationMs());
        pinned = animation.frame(ageMs, durationMs());
    }
}
