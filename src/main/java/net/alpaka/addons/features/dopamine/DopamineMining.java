package net.alpaka.addons.features.dopamine;

import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.waypoints.Islands;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dopamine Mining: coins burst out of the block on a Pristine proc, and a combo with a rank counts
 * the blocks broken in a row.
 *
 * <p>Purely a show. It reads the block updates and chat lines the server sends anyway and where the
 * player is aiming; nothing is sent, and nothing about the mining changes.
 *
 * <p>Hypixel breaks blocks on the server, so the client only sees a block turn into something else.
 * Whose it was follows from the aim: a block the player was mining a moment ago is theirs, one that
 * goes at the same time right next to it went with Mining Spread, and anything else is another
 * player's. This class works that out and feeds {@link MiningRhythm} and {@link MiningCombo};
 * {@link CoinBursts} and {@link MiningComboHud} draw.
 */
public final class DopamineMining {

    /** The islands where the counted blocks are mined for their drops, by their tab list name. */
    private static final Set<String> ISLANDS =
            Set.of("Gold Mine", "Deep Caverns", "Dwarven Mines", "Crystal Hollows", "Mineshaft");

    /**
     * How long after the player looked away a block still counts as theirs. The server breaks it
     * first and the update takes the ping to arrive, by which time a quick player is on the next one.
     */
    private static final long AIM_MEMORY_MS = 700;
    /** Away from a block for longer than this, its progress is gone and it starts over. */
    private static final long AIM_GAP_MS = 250;
    /** Leaving a block that was only brushed on the way to another is not letting go of it. */
    private static final long LET_GO_MIN_MS = 250;

    /** Spread's blocks go in the same moment as the player's own, before or after it in the packets. */
    private static final long SPREAD_MS = 300;
    private static final int SPREAD_REACH = 3;

    /** A Pickobulus takes a moment to land, and then takes everything around it. */
    private static final long PICKOBULUS_MS = 3_000;
    private static final double PICKOBULUS_REACH = 16.0;

    /** An ability whose end Hypixel never announced is over after this. */
    private static final long ABILITY_MAX_MS = 60_000;

    /** Procs closer together than this climb the scale. */
    private static final long STREAK_MS = 8_000;

    private static final Pattern ABILITY_USED = Pattern.compile("^You used your (.+) Pickaxe Ability!");
    private static final Pattern ABILITY_OVER = Pattern.compile("^Your (.+) has expired!");

    private static final class Target {
        final MiningBlocks.Kind kind;
        final long startedAt;
        long aimedAt;

        Target(MiningBlocks.Kind kind, long now) {
            this.kind = kind;
            this.startedAt = now;
            this.aimedAt = now;
        }
    }

    private record Loose(BlockPos pos, long at) {}

    static final MiningCombo.Listener LISTENER = new MiningCombo.Listener() {
        @Override
        public void rankUp(int rank) {
            // Nothing to hear of a combo that is not shown.
            if (rank == 0 || !AlpakaConfig.instance.dopamineComboHud || !AlpakaConfig.instance.dopamineShowRank) return;
            MiningSounds.rankUp(rank);
            MiningComboHud.rankUp(rank);
        }

        @Override
        public void milestone(int count) {
            if (!AlpakaConfig.instance.dopamineComboHud || !AlpakaConfig.instance.dopamineMilestones) return;
            MiningSounds.milestone();
            MiningComboHud.celebrate(count + " Combo!");
        }

        @Override
        public void newBest(int count) {
            if (!AlpakaConfig.instance.dopamineComboHud) return;
            MiningSounds.newBest();
            MiningComboHud.celebrate("New Best!");
        }
    };

    static final MiningCombo COMBO = new MiningCombo(LISTENER);
    static final MiningRhythm RHYTHM = new MiningRhythm();
    private static final PristineProcs PROCS = new PristineProcs();

    private static final Map<BlockPos, Target> TARGETS = new HashMap<>();
    /** Blocks that broke near nobody's aim yet; Spread's when one of the player's own follows. */
    private static final List<Loose> LOOSE = new ArrayList<>();

    private static boolean active;
    private static int areaTicks;
    private static boolean onMiningIsland;

    private static BlockPos lastBroken;
    private static long lastBrokenAt;
    private static String ability;
    private static long abilityUntil;
    private static long pickobulusUntil;
    private static long lastProcAt;
    private static int procStreak;

    private DopamineMining() {
    }

    public static void register() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientTickEvents.END_CLIENT_TICK.register(DopamineMining::tick);
        // The few blocks the client breaks by itself, before the server says so.
        ClientPlayerBlockBreakEvents.AFTER.register((level, player, pos, state) -> {
            if (!active) return;
            MiningBlocks.Kind kind = counted(state);
            if (kind == null) return;
            if (!TARGETS.containsKey(pos)) TARGETS.put(pos.immutable(), new Target(kind, Util.getMillis()));
            onBroken(pos, kind);
        });
        CoinBursts.register();
    }

    private static void tick(Minecraft mc) {
        MiningSounds.tick(mc);
        AlpakaConfig cfg = AlpakaConfig.instance;
        long now = Util.getMillis();
        DopaminePreview.tick(now);
        active = cfg.dopamineMiningEnabled && mc.player != null && mc.level != null && inMiningArea();
        if (active) {
            aim(mc, now);
        } else {
            TARGETS.clear();
            LOOSE.clear();
        }
        // Also while not active, so a combo runs out on the way to another server.
        int ended = COMBO.tick(RHYTHM.unitMs(), timeoutMs(), now);
        if (ended > 0) comboOver(ended);
    }

    private static boolean inMiningArea() {
        if (!SkyblockUtils.isOnSkyblock()) {
            areaTicks = 0;
            return false;
        }
        if (areaTicks-- <= 0) {
            areaTicks = 20;
            String island = Islands.fromTabLines(SkyblockUtils.getTabListLines());
            // Without the Area widget the island is unknown, and the blocks alone have to do.
            onMiningIsland = island == null || ISLANDS.contains(island);
        }
        return onMiningIsland;
    }

    static long timeoutMs() {
        return Math.round(Math.clamp(AlpakaConfig.instance.dopamineComboSeconds, 3.0f, 20.0f) * 1000.0);
    }

    private static MiningBlocks.Kind counted(BlockState state) {
        MiningBlocks.Kind kind = MiningBlocks.of(state);
        if (kind == null) return null;
        AlpakaConfig cfg = AlpakaConfig.instance;
        boolean on = switch (kind.group()) {
            case GEMSTONES -> cfg.dopamineGemstones;
            case MITHRIL -> cfg.dopamineMithril;
            case GLACITE -> cfg.dopamineGlacite;
            case ORES -> cfg.dopamineOres;
            case HARD_STONE -> cfg.dopamineHardStone;
        };
        return on ? kind : null;
    }

    /** Notes the block being mined, and drops the ones the player has left. */
    private static void aim(Minecraft mc, long now) {
        BlockPos aimed = null;
        if (mc.gui.screen() == null && mc.options.keyAttack.isDown()
                && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            MiningBlocks.Kind kind = counted(mc.level.getBlockState(hit.getBlockPos()));
            if (kind != null) {
                aimed = hit.getBlockPos().immutable();
                Target target = TARGETS.get(aimed);
                if (target == null || now - target.aimedAt > AIM_GAP_MS || !target.kind.equals(kind)) {
                    TARGETS.put(aimed, new Target(kind, now));
                } else {
                    target.aimedAt = now;
                }
            }
        }
        for (Iterator<Map.Entry<BlockPos, Target>> it = TARGETS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<BlockPos, Target> entry = it.next();
            Target target = entry.getValue();
            if (entry.getKey().equals(aimed) || now - target.aimedAt <= AIM_MEMORY_MS) continue;
            it.remove();
            if (target.aimedAt - target.startedAt >= LET_GO_MIN_MS) COMBO.letGo(now);
        }
        LOOSE.removeIf(loose -> now - loose.at > SPREAD_MS);
    }

    /**
     * A block update from the server, before it is applied. Called from ClientLevelMixin for every
     * block the server changes, so it returns as early as it can.
     */
    public static void onServerBlockChange(ClientLevel level, BlockPos pos, BlockState now) {
        if (!active) return;
        MiningBlocks.Kind kind = counted(level.getBlockState(pos));
        if (kind == null || !MiningBlocks.isBroken(kind, now)) return;
        onBroken(pos, kind);
    }

    private static void onBroken(BlockPos pos, MiningBlocks.Kind kind) {
        long now = Util.getMillis();
        Target target = TARGETS.remove(pos);
        if (target != null) {
            String pace = abilityRunning(now) ? kind.name() + "+" + ability : kind.name();
            MiningRhythm.Break timed = RHYTHM.broke(pace, target.startedAt, now);
            COMBO.broke(timed, AlpakaConfig.instance.dopamineBestCombo, now);
            lastBroken = pos.immutable();
            lastBrokenAt = now;
            LOOSE.removeIf(loose -> {
                if (now - loose.at > SPREAD_MS || !near(loose.pos, pos)) return false;
                COMBO.spread("SPREAD", AlpakaConfig.instance.dopamineBestCombo, now);
                return true;
            });
            return;
        }
        if (now < pickobulusUntil && Minecraft.getInstance().player != null
                && Minecraft.getInstance().player.distanceToSqr(Vec3.atCenterOf(pos)) <= PICKOBULUS_REACH * PICKOBULUS_REACH) {
            COMBO.spread("PICKOBULUS", AlpakaConfig.instance.dopamineBestCombo, now);
        } else if (lastBroken != null && now - lastBrokenAt <= SPREAD_MS && near(lastBroken, pos)) {
            COMBO.spread("SPREAD", AlpakaConfig.instance.dopamineBestCombo, now);
        } else if (LOOSE.size() < 64) {
            LOOSE.add(new Loose(pos.immutable(), now));
        }
    }

    private static boolean near(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) <= SPREAD_REACH && Math.abs(a.getY() - b.getY()) <= SPREAD_REACH
                && Math.abs(a.getZ() - b.getZ()) <= SPREAD_REACH;
    }

    private static void onChat(Component message) {
        // Every chat line comes through here; most are done after this one check.
        if (!AlpakaConfig.instance.dopamineMiningEnabled) return;
        String text = message.getString();
        boolean pristine = text.contains("PRISTINE!");
        if (!pristine && !text.contains("Pickaxe Ability!") && !text.contains("has expired!")) return;
        if (!SkyblockUtils.isOnSkyblock()) return;
        String line = SkyblockUtils.cleanColor(text);
        long now = Util.getMillis();
        if (pristine) {
            PristineProcs.Proc proc = PROCS.read(line);
            if (proc != null) onProc(proc, now);
            return;
        }
        Matcher used = ABILITY_USED.matcher(line);
        if (used.find()) {
            String name = used.group(1);
            if (name.equals("Pickobulus")) {
                pickobulusUntil = now + PICKOBULUS_MS;
            } else {
                ability = name;
                abilityUntil = now + ABILITY_MAX_MS;
            }
            COMBO.ability(name, now);
            return;
        }
        Matcher over = ABILITY_OVER.matcher(line);
        // Other things expire with the same words, a Kill Combo among them.
        if (over.find() && over.group(1).equals(ability)) abilityUntil = 0;
    }

    private static void onProc(PristineProcs.Proc proc, long now) {
        procStreak = now - lastProcAt <= STREAK_MS ? procStreak + 1 : 0;
        lastProcAt = now;
        COMBO.pristine(proc.size(), now);
        MiningSounds.proc(proc.size(), procStreak);
        if (AlpakaConfig.instance.dopamineCoins) CoinBursts.burst(origin(now), proc.gemstone(), proc.size(), proc.coins());
    }

    /** Where the proc came from: the block that just broke, else the one being mined, else in front of the player. */
    static Vec3 origin(long now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return Vec3.ZERO;
        Vec3 eye = mc.player.getEyePosition();
        Vec3 origin = null;
        if (lastBroken != null && now - lastBrokenAt < 1_500) {
            origin = Vec3.atCenterOf(lastBroken);
        } else if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            origin = Vec3.atCenterOf(hit.getBlockPos());
        }
        // Inside the camera nothing of it would be seen, and far away it would be missed.
        if (origin == null || origin.distanceToSqr(eye) < 1.5 * 1.5 || origin.distanceToSqr(eye) > 12.0 * 12.0) {
            origin = eye.add(mc.player.getLookAngle().scale(2.5));
        }
        return origin;
    }

    static boolean abilityRunning(long now) {
        return now < abilityUntil;
    }

    private static void comboOver(int count) {
        RHYTHM.startOver();
        if (count <= AlpakaConfig.instance.dopamineBestCombo) return;
        AlpakaConfig.instance.dopamineBestCombo = count;
        AlpakaConfig.save();
    }

    /** On a world change: the blocks are gone, but the combo may survive the trip into a Mineshaft. */
    public static void onLevelChange() {
        TARGETS.clear();
        LOOSE.clear();
        lastBroken = null;
        areaTicks = 0;
        onMiningIsland = false;
        CoinBursts.clear();
    }

    public static void reset() {
        onLevelChange();
        if (COMBO.count() > 0) comboOver(COMBO.count());
        COMBO.clear();
        RHYTHM.reset();
        PROCS.reset();
        MiningSounds.clear();
        DopaminePreview.stop();
        abilityUntil = 0;
        pickobulusUntil = 0;
        procStreak = 0;
        lastProcAt = 0;
    }
}
