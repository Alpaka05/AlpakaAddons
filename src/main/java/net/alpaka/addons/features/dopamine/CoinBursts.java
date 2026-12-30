package net.alpaka.addons.features.dopamine;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.alpaka.addons.client.gui.HudPanel;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.utils.AlpakaPerf;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * What a Pristine proc throws out of the block: spinning coins, cut gemstones in the gemstone's color
 * from a double proc up, and what it is worth floating above. The pieces fall and bounce off the
 * blocks around them and fly to the player at the end.
 *
 * <p>The pieces are plain colored faces, drawn solid like an entity: they then hide each other and the
 * stained glass behind them, which a see-through render type leaves to the order things are drawn in.
 */
final class CoinBursts {

    private static final int COIN_SIDES = 10;
    private static final float COIN_RADIUS = 0.085f;
    private static final float COIN_HALF_THICKNESS = 0.016f;
    /** The raised rim's share of the radius. */
    private static final float COIN_FACE = 0.74f;
    private static final int COIN_FACE_COLOR = 0xFFD83A;
    private static final int COIN_RIM_COLOR = 0xE09A10;

    private static final int GEM_SIDES = 6;
    private static final float GEM_RADIUS = 0.085f;

    private static final float[] COS = new float[COIN_SIDES + 1];
    private static final float[] SIN = new float[COIN_SIDES + 1];
    private static final float[] GEM_COS = new float[GEM_SIDES + 1];
    private static final float[] GEM_SIN = new float[GEM_SIDES + 1];

    static {
        for (int i = 0; i <= COIN_SIDES; i++) {
            COS[i] = (float) Math.cos(2 * Math.PI * i / COIN_SIDES);
            SIN[i] = (float) Math.sin(2 * Math.PI * i / COIN_SIDES);
        }
        for (int i = 0; i <= GEM_SIDES; i++) {
            GEM_COS[i] = (float) Math.cos(2 * Math.PI * i / GEM_SIDES);
            GEM_SIN[i] = (float) Math.sin(2 * Math.PI * i / GEM_SIDES);
        }
    }

    private static final double GRAVITY = 13.0;
    /** The last stretch, in which the pieces fly to the player. */
    private static final double COLLECT_SECONDS = 0.45;
    /** A newer proc's text takes over from an older one's within this. */
    private static final long TEXT_HANDOVER_MS = 160;

    private static final int MAX_BURSTS = 10;
    private static final int MAX_PIECES = 400;

    private static final float RING_SECONDS = 0.7f;

    private static final Identifier WHITE = Identifier.fromNamespaceAndPath("alpaka", "textures/misc/white.png");
    private static final int FULL_BRIGHT = 0xF000F0;
    /** Below this alpha the font treats the color as opaque. */
    private static final int MIN_ALPHA = 8;

    private static final RandomSource RANDOM = RandomSource.create();

    private static final class Piece {
        double x, y, z;
        double vx, vy, vz;
        final float spin = 6f + RANDOM.nextFloat() * 8f;
        final float phase = RANDOM.nextFloat() * Mth.TWO_PI;
        final float tip = (RANDOM.nextFloat() - 0.5f) * 1.2f;
        final float size;
        /** The gemstone's color, or 0 for a coin. */
        final int gem;
        boolean resting;

        // Worked out once per frame: where it is drawn and how big.
        double drawX, drawY, drawZ;
        float drawSize, angle;

        /** @param towards the way to the player, which most of the pieces take */
        Piece(Vec3 from, Vec3 towards, float size, int gem, double strength) {
            this.x = from.x + (RANDOM.nextDouble() - 0.5) * 0.3;
            this.y = from.y + (RANDOM.nextDouble() - 0.5) * 0.3;
            this.z = from.z + (RANDOM.nextDouble() - 0.5) * 0.3;
            double angle = RANDOM.nextDouble() * 2 * Math.PI;
            double out = (0.6 + RANDOM.nextDouble() * 1.4) * strength;
            this.vx = Math.cos(angle) * out + towards.x * 1.3;
            this.vz = Math.sin(angle) * out + towards.z * 1.3;
            this.vy = (2.8 + RANDOM.nextDouble() * 2.2) * strength;
            this.size = size;
            this.gem = gem;
        }
    }

    private static final class Burst {
        final Vec3 origin;
        final BlockPos block;
        final int size;
        final long bornAt;
        final double life;
        final List<Piece> pieces = new ArrayList<>();
        final FormattedCharSequence title;
        final FormattedCharSequence value;
        final float lean = (RANDOM.nextFloat() - 0.5f) * 0.24f;
        long textUntil = Long.MAX_VALUE;

        Burst(Vec3 origin, int size, FormattedCharSequence title, FormattedCharSequence value, long now) {
            this.origin = origin;
            this.block = BlockPos.containing(origin);
            this.size = size;
            this.title = title;
            this.value = value;
            this.bornAt = now;
            this.life = 1.7 + 0.3 * Math.min(size, 5);
        }
    }

    private static final ArrayDeque<Burst> BURSTS = new ArrayDeque<>();
    private static final List<Piece> DRAWN = new ArrayList<>();
    private static long lastFrameNs;

    private CoinBursts() {
    }

    static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            // Nothing to draw on nearly every frame: skip the timing too.
            if (BURSTS.isEmpty()) return;
            long t = AlpakaPerf.begin(AlpakaPerf.Section.LEVEL_OVERLAYS);
            try {
                submit(context);
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.LEVEL_OVERLAYS, t);
            }
        });
    }

    static void clear() {
        BURSTS.clear();
        DRAWN.clear();
    }

    static void burst(Vec3 block, String gemstone, int size, long coins) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        // Out of the side the player mines from: inside the vein the pieces would drop into the hole
        // the block left and never be seen.
        Vec3 towards = mc.player.getEyePosition().subtract(block).normalize();
        Vec3 origin = block.add(towards.scale(0.75));
        AlpakaConfig cfg = AlpakaConfig.instance;
        long now = Util.getMillis();
        // One text at a time: the newest is the one to read.
        for (Burst old : BURSTS) old.textUntil = Math.min(old.textUntil, now + TEXT_HANDOVER_MS);

        int tier = Math.min(size, 5);
        FormattedCharSequence title = !cfg.dopamineCoinText || size < 2 ? null : text(size + "x PRISTINE!");
        FormattedCharSequence value = !cfg.dopamineCoinText ? null : text("+" + formatCoins(coins) + " coins");
        Burst burst = new Burst(origin, size, title, value, now);

        float amount = Math.clamp(cfg.dopamineCoinAmount, 0.25f, 2.0f);
        double strength = 0.9 + 0.1 * tier;
        int coinCount = Math.max(1, Math.round((5 + 6 * tier) * amount));
        for (int i = 0; i < coinCount; i++) {
            burst.pieces.add(new Piece(origin, towards, 0.85f + RANDOM.nextFloat() * 0.35f, 0, strength));
        }
        int gemColor = gemColor(gemstone);
        int gems = tier < 2 ? 0 : Math.max(1, Math.round(2 * (tier - 1) * amount));
        for (int i = 0; i < gems; i++) {
            burst.pieces.add(new Piece(origin, towards, 0.8f + 0.15f * tier + RANDOM.nextFloat() * 0.3f, gemColor, strength * 1.1));
        }
        BURSTS.addLast(burst);
        int pieces = 0;
        for (Burst b : BURSTS) pieces += b.pieces.size();
        while (BURSTS.size() > 1 && (BURSTS.size() > MAX_BURSTS || pieces > MAX_PIECES)) {
            pieces -= BURSTS.removeFirst().pieces.size();
        }
    }

    private static FormattedCharSequence text(String text) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        return HudPanel.text(Component.literal(text), cfg.smoothOn(cfg.dopamineSmoothFont)).getVisualOrderText();
    }

    static String formatCoins(long coins) {
        if (coins >= 1_000_000_000L) return String.format(Locale.ROOT, "%.2fB", coins / 1e9);
        if (coins >= 1_000_000L) return String.format(Locale.ROOT, "%.2fM", coins / 1e6);
        return String.format(Locale.ROOT, "%,d", coins);
    }

    static int gemColor(String gemstone) {
        return switch (gemstone) {
            case "Ruby" -> 0xF0304A;
            case "Amber" -> 0xFF9A2E;
            case "Amethyst" -> 0xB05CFF;
            case "Jade" -> 0x5BE85B;
            case "Sapphire" -> 0x4FC0FF;
            case "Topaz" -> 0xFFE23D;
            case "Jasper" -> 0xFF5AC8;
            case "Opal" -> 0xF2F6FF;
            case "Onyx" -> 0x5A5468;
            case "Aquamarine" -> 0x3E78FF;
            case "Citrine" -> 0xC07A34;
            default -> 0x4FA62C;
        };
    }

    // ------------------------------------------------------------------ per frame

    private static void submit(LevelRenderContext context) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) {
            clear();
            return;
        }
        long now = Util.getMillis();
        long ns = Util.getNanos();
        // Capped, so a lag spike does not shoot everything through the floor.
        double dt = Math.min(0.05, (ns - lastFrameNs) / 1e9);
        lastFrameNs = ns;

        var camera = context.levelState().cameraRenderState;
        Vec3 cam = camera.pos;
        Vec3 pocket = mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)).add(0, 0.9, 0);

        DRAWN.clear();
        for (Iterator<Burst> it = BURSTS.iterator(); it.hasNext(); ) {
            Burst burst = it.next();
            double age = (now - burst.bornAt) / 1000.0;
            if (age > burst.life) {
                it.remove();
                continue;
            }
            double collect = Math.clamp((age - (burst.life - COLLECT_SECONDS)) / COLLECT_SECONDS, 0, 1);
            double pull = collect * collect;
            for (Piece piece : burst.pieces) {
                step(level, burst, piece, dt);
                piece.drawX = Mth.lerp(pull, piece.x, pocket.x) - cam.x;
                piece.drawY = Mth.lerp(pull, piece.y, pocket.y) - cam.y;
                piece.drawZ = Mth.lerp(pull, piece.z, pocket.z) - cam.z;
                piece.drawSize = piece.size * (float) (1 - 0.8 * pull) * (float) Math.min(1, 0.3 + age * 6);
                piece.angle = piece.phase + piece.spin * (float) age * (piece.resting ? 0.6f : 1f);
                DRAWN.add(piece);
            }
        }
        if (BURSTS.isEmpty()) return;

        PoseStack pose = context.poseStack();
        context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE), (entry, buffer) -> {
            for (Piece piece : DRAWN) {
                if (piece.gem == 0) coin(buffer, entry, piece);
                else gem(buffer, entry, piece);
            }
        });
        for (Burst burst : BURSTS) {
            float age = (now - burst.bornAt) / 1000f;
            if (burst.size < 4 || age >= RING_SECONDS) continue;
            context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.debugQuads(),
                    (entry, buffer) -> ring(buffer, entry, burst, age, cam));
        }
        for (Burst burst : BURSTS) text(context, camera.orientation, cam, burst, now);
    }

    private static void step(ClientLevel level, Burst burst, Piece p, double dt) {
        if (dt <= 0 || p.resting) return;
        p.vy -= GRAVITY * dt;
        double nx = p.x + p.vx * dt;
        double ny = p.y + p.vy * dt;
        double nz = p.z + p.vz * dt;
        if (solid(level, burst, nx, p.y, nz)) {
            p.vx *= -0.4;
            p.vz *= -0.4;
            nx = p.x;
            nz = p.z;
        }
        if (solid(level, burst, nx, ny - COIN_RADIUS, nz)) {
            if (p.vy < 0 && p.vy > -1.2) {
                p.resting = true;
                p.vx = p.vz = 0;
            }
            p.vy = p.vy < 0 ? -p.vy * 0.42 : 0;
            p.vx *= 0.6;
            p.vz *= 0.6;
            ny = p.y;
        }
        p.x = nx;
        p.y = ny;
        p.z = nz;
    }

    /** Whether there is a block to bounce off; the one the coins came out of may still be standing here. */
    private static boolean solid(ClientLevel level, Burst burst, double x, double y, double z) {
        POS.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        if (POS.equals(burst.block)) return false;
        return !level.getBlockState(POS).getCollisionShape(level, POS).isEmpty();
    }

    private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();

    private static void text(LevelRenderContext context, org.joml.Quaternionf orientation, Vec3 cam, Burst burst, long now) {
        if (burst.value == null || now >= burst.textUntil) return;
        double age = (now - burst.bornAt) / 1000.0;
        double fade = Math.clamp((burst.life - age) / 0.4, 0, 1);
        if (burst.textUntil != Long.MAX_VALUE) fade = Math.min(fade, (burst.textUntil - now) / (double) TEXT_HANDOVER_MS);
        int alpha = (int) (255 * fade);
        if (alpha < MIN_ALPHA) return;

        int tier = Math.min(burst.size, 5);
        float scale = (0.017f + 0.0025f * tier) * pop((float) age / 0.24f);
        if (scale <= 0) return;
        Font font = Minecraft.getInstance().font;
        PoseStack pose = context.poseStack();
        // The game draws see-through letters farthest first, each by itself, which put the font's own
        // shadow over them. So the shadow is a text of its own, moved away from the camera and grown
        // to match: it covers the same spot on the screen and is always behind.
        for (int pass = 0; pass < 2; pass++) {
            boolean shadow = pass == 0;
            pose.pushPose();
            if (shadow) pose.scale(SHADOW_BEHIND, SHADOW_BEHIND, SHADOW_BEHIND);
            pose.translate(burst.origin.x - cam.x, burst.origin.y - cam.y + 0.75 + 0.45 * easeOut((float) (age / burst.life)),
                    burst.origin.z - cam.z);
            pose.rotate(orientation);
            pose.scale(scale, -scale, scale);
            pose.rotate(com.mojang.math.Axis.ZP.rotation(burst.lean));
            if (burst.title != null) {
                int color = burst.size >= 5 ? rainbow(age * 0.7) : MiningCombo.sizeColor(burst.size);
                line(context, font, burst.title, -14f, color, alpha, shadow);
            }
            line(context, font, burst.value, -4f, 0xFFD83A, alpha, shadow);
            pose.popPose();
        }
    }

    private static final float SHADOW_BEHIND = 1.08f;

    private static void line(LevelRenderContext context, Font font, FormattedCharSequence text, float y, int color, int alpha, boolean shadow) {
        float offset = shadow ? 1f : 0f;
        context.submitNodeCollector().order(1).submitText(context.poseStack(), -font.width(text) / 2f + offset, y + offset, text,
                false, Font.DisplayMode.SEE_THROUGH, FULL_BRIGHT,
                ARGB.color(alpha, shadow ? ARGB.scaleRGB(color, 0.25f) : color), 0, 0);
    }

    static int rainbow(double turns) {
        return Mth.hsvToRgb((float) (turns - Math.floor(turns)), 0.65f, 1f) & 0xFFFFFF;
    }

    /** Shoots past full size and settles back. */
    private static float pop(float t) {
        float u = Math.clamp(t, 0f, 1f) - 1f;
        return 1f + 3f * u * u * u + 2f * u * u;
    }

    private static float easeOut(float t) {
        float inv = 1f - Math.clamp(t, 0f, 1f);
        return 1f - inv * inv * inv;
    }

    // ------------------------------------------------------------------ geometry

    /** A ring sweeping out along the ground, for the biggest procs. */
    private static void ring(VertexConsumer buffer, PoseStack.Pose pose, Burst burst, float age, Vec3 cam) {
        float t = age / RING_SECONDS;
        float outer = 0.4f + 2.8f * easeOut(t);
        float inner = outer * (0.86f + 0.12f * t);
        int rgb = burst.size >= 5 ? rainbow(age) : MiningCombo.sizeColor(burst.size) & 0xFFFFFF;
        int color = ARGB.color((int) (190 * (1 - t)), rgb);
        int clear = ARGB.color(0, rgb);
        float x = (float) (burst.origin.x - cam.x);
        float y = (float) (burst.origin.y - cam.y) - 0.45f;
        float z = (float) (burst.origin.z - cam.z);
        int sides = 40;
        for (int i = 0; i < sides; i++) {
            float a0 = Mth.TWO_PI * i / sides;
            float a1 = Mth.TWO_PI * (i + 1) / sides;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0), c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            buffer.addVertex(pose, x + c0 * inner, y, z + s0 * inner).setColor(clear);
            buffer.addVertex(pose, x + c1 * inner, y, z + s1 * inner).setColor(clear);
            buffer.addVertex(pose, x + c1 * outer, y, z + s1 * outer).setColor(color);
            buffer.addVertex(pose, x + c0 * outer, y, z + s0 * outer).setColor(color);
        }
    }

    private static void coin(VertexConsumer buffer, PoseStack.Pose pose, Piece p) {
        float r = COIN_RADIUS * p.drawSize;
        float h = COIN_HALF_THICKNESS * p.drawSize;
        float x = (float) p.drawX, y = (float) p.drawY, z = (float) p.drawZ;
        // The coin's axis turns round and is tipped a little; u and v lie in its face.
        float ca = Mth.cos(p.angle), sa = Mth.sin(p.angle);
        float ct = Mth.cos(p.tip), st = Mth.sin(p.tip);
        float nx = ca * ct, ny = st, nz = sa * ct;
        float ux = -sa, uz = ca;
        float vx = -ca * st, vy = ct, vz = -sa * st;

        // The side of the coin that looks at the camera, which sits at the origin.
        float side = nx * x + ny * y + nz * z < 0 ? 1f : -1f;
        float fx = nx * side, fy = ny * side, fz = nz * side;
        float glint = glint(fx, fy, fz, x, y, z);
        int face = shade(COIN_FACE_COLOR, fx, fy, fz, glint);
        int rim = shade(COIN_RIM_COLOR, fx, fy, fz, glint * 0.5f);
        float cx = x + fx * h, cy = y + fy * h, cz = z + fz * h;
        float in = r * COIN_FACE;
        // A fan of quads from the first corner, and the raised rim round it.
        for (int i = 1; i + 2 <= COIN_SIDES; i += 2) {
            face(0, cx, cy, cz, ux, uz, vx, vy, vz, in, 0);
            face(3, cx, cy, cz, ux, uz, vx, vy, vz, in, i);
            face(6, cx, cy, cz, ux, uz, vx, vy, vz, in, i + 1);
            face(9, cx, cy, cz, ux, uz, vx, vy, vz, in, i + 2);
            emit(buffer, pose, face);
        }
        for (int i = 0; i < COIN_SIDES; i++) {
            face(0, cx, cy, cz, ux, uz, vx, vy, vz, in, i);
            face(3, cx, cy, cz, ux, uz, vx, vy, vz, in, i + 1);
            face(6, cx, cy, cz, ux, uz, vx, vy, vz, r, i + 1);
            face(9, cx, cy, cz, ux, uz, vx, vy, vz, r, i);
            emit(buffer, pose, rim);
        }

        float bx = x - fx * h, by = y - fy * h, bz = z - fz * h;
        for (int i = 0; i < COIN_SIDES; i++) {
            float mc = (COS[i] + COS[i + 1]) / 2, ms = (SIN[i] + SIN[i + 1]) / 2;
            float ex = ux * mc + vx * ms, ey = vy * ms, ez = uz * mc + vz * ms;
            if (ex * (x + ex * r) + ey * (y + ey * r) + ez * (z + ez * r) >= 0) continue;
            face(0, cx, cy, cz, ux, uz, vx, vy, vz, r, i);
            face(3, cx, cy, cz, ux, uz, vx, vy, vz, r, i + 1);
            face(6, bx, by, bz, ux, uz, vx, vy, vz, r, i + 1);
            face(9, bx, by, bz, ux, uz, vx, vy, vz, r, i);
            emit(buffer, pose, shade(COIN_RIM_COLOR, ex, ey, ez, 0));
        }
    }

    /** Puts the {@code i}th corner of a round face into {@link #CORNER}. */
    private static void face(int at, float cx, float cy, float cz, float ux, float uz, float vx, float vy, float vz, float r, int i) {
        float c = COS[i] * r, s = SIN[i] * r;
        CORNER[at] = cx + ux * c + vx * s;
        CORNER[at + 1] = cy + vy * s;
        CORNER[at + 2] = cz + uz * c + vz * s;
    }

    /** A cut gemstone: a flat table, a short crown and a long point below. */
    private static void gem(VertexConsumer buffer, PoseStack.Pose pose, Piece p) {
        float r = GEM_RADIUS * p.drawSize;
        float ca = Mth.cos(p.angle * 0.5f), sa = Mth.sin(p.angle * 0.5f);
        float ct = Mth.cos(p.tip), st = Mth.sin(p.tip);
        float table = r * 0.6f, crownY = r * 0.5f, pointY = -r * 1.2f;
        for (int i = 0; i < GEM_SIDES; i++) {
            float c0 = GEM_COS[i], s0 = GEM_SIN[i], c1 = GEM_COS[i + 1], s1 = GEM_SIN[i + 1];
            facet(buffer, pose, p, ca, sa, ct, st,
                    c0 * table, crownY, s0 * table, c1 * table, crownY, s1 * table, c1 * r, 0, s1 * r, c0 * r, 0, s0 * r);
            facet(buffer, pose, p, ca, sa, ct, st,
                    c0 * r, 0, s0 * r, c1 * r, 0, s1 * r, 0, pointY, 0, 0, pointY, 0);
        }
        for (int i = 1; i + 2 < GEM_SIDES + 1; i += 2) {
            facet(buffer, pose, p, ca, sa, ct, st,
                    GEM_COS[0] * table, crownY, GEM_SIN[0] * table, GEM_COS[i] * table, crownY, GEM_SIN[i] * table,
                    GEM_COS[i + 1] * table, crownY, GEM_SIN[i + 1] * table, GEM_COS[i + 2] * table, crownY, GEM_SIN[i + 2] * table);
        }
    }

    private static final float[] CORNER = new float[12];

    /** One facet, given in the gem's own space; turned, left out if it looks away, and shaded by its angle. */
    private static void facet(VertexConsumer buffer, PoseStack.Pose pose, Piece p, float ca, float sa, float ct, float st,
                              float x0, float y0, float z0, float x1, float y1, float z1,
                              float x2, float y2, float z2, float x3, float y3, float z3) {
        turn(0, p, ca, sa, ct, st, x0, y0, z0);
        turn(3, p, ca, sa, ct, st, x1, y1, z1);
        turn(6, p, ca, sa, ct, st, x2, y2, z2);
        turn(9, p, ca, sa, ct, st, x3, y3, z3);
        float ax = CORNER[3] - CORNER[0], ay = CORNER[4] - CORNER[1], az = CORNER[5] - CORNER[2];
        float bx = CORNER[6] - CORNER[0], by = CORNER[7] - CORNER[1], bz = CORNER[8] - CORNER[2];
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float length = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (length < 1e-9f) return;
        nx /= length;
        ny /= length;
        nz /= length;
        // Outwards is away from the gem's middle, whichever way round the corners were given.
        float mx = (CORNER[0] + CORNER[6]) / 2 - (float) p.drawX;
        float my = (CORNER[1] + CORNER[7]) / 2 - (float) p.drawY;
        float mz = (CORNER[2] + CORNER[8]) / 2 - (float) p.drawZ;
        if (nx * mx + ny * my + nz * mz < 0) {
            nx = -nx;
            ny = -ny;
            nz = -nz;
        }
        if (nx * CORNER[0] + ny * CORNER[1] + nz * CORNER[2] >= 0) return;
        int color = shade(p.gem, nx, ny, nz, glint(nx, ny, nz, CORNER[0], CORNER[1], CORNER[2]));
        emit(buffer, pose, color);
    }

    private static void turn(int at, Piece p, float ca, float sa, float ct, float st, float x, float y, float z) {
        float ty = y * ct - z * st;
        float tz = y * st + z * ct;
        CORNER[at] = (float) p.drawX + x * ca - tz * sa;
        CORNER[at + 1] = (float) p.drawY + ty;
        CORNER[at + 2] = (float) p.drawZ + x * sa + tz * ca;
    }

    /**
     * Draws the face in {@link #CORNER}. The light is worked out in {@link #shade}, so the game's own is
     * kept out of it: full brightness, and a normal that points up for every face. It lights a face
     * whose corners run clockwise as a back, in the dark, so they are put the right way round first.
     */
    private static void emit(VertexConsumer buffer, PoseStack.Pose pose, int color) {
        float ax = CORNER[3] - CORNER[0], ay = CORNER[4] - CORNER[1], az = CORNER[5] - CORNER[2];
        float bx = CORNER[6] - CORNER[0], by = CORNER[7] - CORNER[1], bz = CORNER[8] - CORNER[2];
        boolean front = (ay * bz - az * by) * CORNER[0] + (az * bx - ax * bz) * CORNER[1] + (ax * by - ay * bx) * CORNER[2] < 0;
        for (int i = 0; i < 4; i++) {
            int at = 3 * (front ? i : 3 - i);
            buffer.addVertex(pose, CORNER[at], CORNER[at + 1], CORNER[at + 2]).setColor(color).setUv(0.5f, 0.5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(0f, 1f, 0f);
        }
    }

    /** How much a face flashes: only while it looks almost straight at the camera, so a spinning coin blinks. */
    private static float glint(float nx, float ny, float nz, float x, float y, float z) {
        float distance = Mth.sqrt(x * x + y * y + z * z);
        if (distance < 1e-4f) return 0;
        float facing = -(nx * x + ny * y + nz * z) / distance;
        return Math.clamp((facing - 0.9f) / 0.1f, 0f, 1f);
    }

    /** The color under a light from above and a bit to the side, opaque, plus the flash. */
    private static int shade(int rgb, float nx, float ny, float nz, float glint) {
        float light = 0.84f + 0.2f * (nx * 0.35f + ny * 0.85f + nz * 0.4f);
        int r = channel((rgb >> 16 & 0xFF) * light, glint);
        int g = channel((rgb >> 8 & 0xFF) * light, glint);
        int b = channel((rgb & 0xFF) * light, glint);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int channel(float value, float glint) {
        return Math.clamp(Math.round(value + (255 - value) * 0.55f * glint), 0, 255);
    }
}
