package net.alpaka.addons.features.ragnarock;

import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.utils.ItemData;
import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Ragnarock's cast countdown under the crosshair instead of in the action bar.
 *
 * Right-clicking the Ragnarock starts a three second cast, and Hypixel counts it down in the action bar
 * ("CASTING IN 3s"), squeezed between health, defence and mana where it is easy to miss. Here that
 * part is cut out of the action bar - the rest of it stays - and the same count is drawn just under
 * the crosshair, where the eyes already are. Then "Ragnarock" shows there if the cast went through,
 * or "Cancelled" if it did not.
 *
 * The count follows Hypixel's: each change of the number in the action bar sets when the cast is
 * due, and the count runs on that clock, so an action bar that leaves the cast part out for a moment
 * (kills and skill XP in a slayer fight do) neither stops nor cancels it.
 *
 * "Cancelled" needs a reason: Hypixel's chat line ("Ragnarock was cancelled due to taking damage!"),
 * its CANCELLED in the action bar, or the Ragnarock leaving the hand before the cast was due.
 * Everything else is a cast. The cast shows the moment its sound arrives: a wolf sound at one
 * particular pitch while the Ragnarock is in hand, our own cast is running and the sound comes
 * from where we stand (see {@link #isOwnCast}). Without the sound it shows once the cast is a
 * moment overdue, or when the Ragnarock is put away after it was due.
 * Until December 2026 a countdown that stopped without the sound counted as cancelled, and every
 * cast whose sound was missed or late, or whose countdown dropped out of the action bar early,
 * said "Cancelled" while the cast went through.
 */
public final class RagnarockFeature {

    /**
     * The cast part of the action bar: "CASTING IN 3s", or a bare "CASTING" on the last beat, with any
     * formatting codes in front of or inside it.
     */
    private static final Pattern CASTING = Pattern.compile(
            "(?:§.)*CASTING(?:(?:§.)* IN (?:§.)*(\\d+)(?:\\.\\d+)?(?:§.)*s)?(?:§.)*");

    private static final String CANCELLED = "Ragnarock was cancelled";

    /** Hypixel's own word for a broken cast in the action bar. */
    private static final String CANCELLED_ACTION_BAR = "CANCELLED";

    /** Hypixel's id for the Ragnarock, in the item's custom data; it kept "axe" when the item became a sword. */
    private static final String ITEM_ID = "RAGNAROCK_AXE";

    /** The pitch of the cast sound; Odin matches the same value. */
    private static final float CAST_PITCH = 1.4920635f;

    /**
     * How close to the player, squared, the cast sound has to be to be our own: Hypixel plays it at
     * the caster, where the server last saw us. Eight blocks, not four, because at high speed and
     * with some ping that spot can lag a few blocks behind where we stand on the client.
     */
    private static final double OWN_SOUND_RADIUS_SQR = 8.0 * 8.0;

    /** How long "Ragnarock" or "Cancelled" stays up. */
    private static final long RESULT_SHOWN_MS = 2000L;

    /**
     * How long after it is due a cast with neither its sound nor a cancel counts as gone through.
     * The due time can be up to a second late until the count first changes, which the grace covers.
     */
    private static final long OVERDUE_MS = 1200L;

    /**
     * Right after a cast or a cancel, countdown numbers that still arrive are the old cast's tail,
     * not a new cast: the sound or chat line and the last action bar can come in either order.
     */
    private static final long AFTER_RESULT_MS = 1000L;

    /** Gap below the screen's middle, clear of the crosshair's lower arm. */
    private static final int BELOW_CROSSHAIR = 10;

    /** Twice the normal text size, so the count can be read at a glance. */
    private static final float SCALE = 2.0f;

    private static final int COUNTDOWN_COLOR = 0xFFFFAA00;
    private static final int CAST_COLOR = 0xFF55FF55;
    private static final int CANCELLED_COLOR = 0xFFFF5555;

    private enum Result { NONE, CAST, CANCELLED }

    /** When the running cast goes off, from Hypixel's count; 0 when none is running. */
    private static long dueAt;
    /** The last number Hypixel's count showed, to see it change; -1 when none is running. */
    private static int lastSeconds = -1;
    private static Result result = Result.NONE;
    private static long resultAt;

    private RagnarockFeature() {
    }

    public static void register() {
        ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) ->
                overlay ? onActionBar(message) : message);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        ClientTickEvents.END_CLIENT_TICK.register(RagnarockFeature::tick);
    }

    /** Where the cast part sits in an action bar text and the number it shows. */
    record Match(int start, int end, int seconds) {
    }

    /**
     * Finds the cast part in an action bar's text, widened by the spaces that separated it from its
     * neighbours so cutting it out leaves no gap. Null when the action bar has none.
     */
    static Match find(String text) {
        Matcher m = CASTING.matcher(text);
        if (!m.find()) return null;
        int start = m.start();
        int end = m.end();
        if (start > 0) {
            while (start > 0 && Character.isWhitespace(text.charAt(start - 1))) start--;
        } else {
            while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
        }
        int secs = 0;
        if (m.group(1) != null) {
            // An action bar with a number too long for an int is not the cast; leave it alone.
            try {
                secs = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new Match(start, end, secs);
    }

    private static Component onActionBar(Component message) {
        if (!AlpakaConfig.instance.ragnarockEnabled) {
            clearCast();
            return message;
        }
        // Action bars come several times a second everywhere; one without the word cannot match,
        // so it leaves without splitting the message into pieces. The running cast is not touched:
        // its clock goes on, and only a reason ends it.
        String plain = message.getString();
        if (!plain.contains("CASTING")) {
            if (dueAt != 0 && plain.contains(CANCELLED_ACTION_BAR)) finish(Result.CANCELLED);
            return message;
        }
        List<Piece> pieces = new ArrayList<>();
        message.visit((style, text) -> {
            pieces.add(new Piece(style, text));
            return Optional.empty();
        }, Style.EMPTY);
        StringBuilder full = new StringBuilder();
        for (Piece piece : pieces) full.append(piece.text());

        long now = System.currentTimeMillis();
        Match match = find(full.toString());
        if (match == null) return message;
        boolean tail = result != Result.NONE && now - resultAt <= AFTER_RESULT_MS;
        if (match.seconds() > 0 && !tail) count(match.seconds(), now);
        return cut(pieces, match.start(), match.end());
    }

    /**
     * Hypixel's count showed {@code secs}. The first number starts a cast due that many seconds from
     * now, at most a second late; each change of the number sets the due time exactly, as the count
     * just stepped down.
     */
    private static void count(int secs, long now) {
        if (dueAt == 0 || secs > lastSeconds) {
            result = Result.NONE;
            dueAt = now + secs * 1000L;
        } else if (secs < lastSeconds) {
            dueAt = now + secs * 1000L;
        }
        lastSeconds = secs;
    }

    private static void onChat(Component message) {
        if (!AlpakaConfig.instance.ragnarockEnabled) return;
        if (message.getString().contains(CANCELLED)) finish(Result.CANCELLED);
    }

    /** Every sound the server plays, on the client thread; see ClientPacketListenerMixin. */
    public static void onSound(ClientboundSoundPacket packet) {
        if (!AlpakaConfig.instance.ragnarockEnabled || dueAt == 0) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        double dx = player.getX() - packet.getX();
        double dy = player.getY() - packet.getY();
        double dz = player.getZ() - packet.getZ();
        heard(packet.getSound().value().location().getPath(), packet.getPitch(), dx * dx + dy * dy + dz * dz);
    }

    /**
     * Every sound the server attaches to an entity; see ClientPacketListenerMixin. Hypixel plays the
     * cast sound at a position, but one played on the player counts just as well.
     */
    public static void onEntitySound(ClientboundSoundEntityPacket packet) {
        if (!AlpakaConfig.instance.ragnarockEnabled || dueAt == 0) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        double distanceSqr;
        if (packet.getId() == player.getId()) {
            distanceSqr = 0;
        } else {
            Entity source = player.level().getEntity(packet.getId());
            if (source == null) return;
            distanceSqr = source.distanceToSqr(player);
        }
        heard(packet.getSound().value().location().getPath(), packet.getPitch(), distanceSqr);
    }

    private static void heard(String path, float pitch, double distanceSqr) {
        boolean own = isOwnCast(true, pitch, path, distanceSqr) && holdingRagnarock();
        // Wolf sounds during our own cast are rare; the log says why one did or did not count, in case
        // Hypixel changes the sound again.
        if (path.contains("wolf")) {
            AlpakaAddons.LOGGER.info("Ragnarock: {} at pitch {} {} blocks away {}", path, pitch,
                    String.format(java.util.Locale.ROOT, "%.1f", Math.sqrt(distanceSqr)), own ? "is the cast" : "ignored");
        }
        if (own) finish(Result.CAST);
    }

    /**
     * Whether a sound is our own Ragnarock going off: the cast sound at one particular pitch while
     * our own cast runs, and from close by. Another player's cast plays the same sound; in a dungeon
     * it used to end our countdown early, or announce a cast we never started.
     *
     * <p>Hypixel sends the cast as the 1.8 sound {@code mob.wolf_howl1} or {@code mob.wolf_howl2}
     * (seen in the game log in December 2026); Odin still matches the modern wolf death sound, so
     * both are taken. Matching only the death sound missed every cast.
     */
    static boolean isOwnCast(boolean castRunning, float pitch, String path, double distanceSqr) {
        if (!castRunning) return false;
        if (Math.abs(pitch - CAST_PITCH) > 0.0001f) return false;
        if (!isCastSound(path)) return false;
        return distanceSqr <= OWN_SOUND_RADIUS_SQR;
    }

    private static boolean isCastSound(String path) {
        return path.startsWith("mob.wolf_howl")
                || (path.startsWith("entity.wolf") && (path.endsWith(".death") || path.endsWith(".howl")));
    }

    /** Forgets a cast in progress and its result; a new world or server starts with none. */
    public static void reset() {
        clearCast();
        result = Result.NONE;
    }

    private static void tick(Minecraft mc) {
        if (dueAt == 0) return;
        if (mc.player == null) {
            // Left the world: nothing to report.
            clearCast();
        } else if (!holdingRagnarock()) {
            // Put away before it was due, it broke the cast. Put away after, with no cancel line,
            // it went through: players switch item right after the sound (the log shows 0.7 s).
            finish(System.currentTimeMillis() < dueAt ? Result.CANCELLED : Result.CAST);
        } else if (System.currentTimeMillis() - dueAt > OVERDUE_MS) {
            // No cancel came, so it went through; its sound just did not reach us.
            finish(Result.CAST);
        }
    }

    private static void clearCast() {
        dueAt = 0;
        lastSeconds = -1;
    }

    /**
     * Ends the running cast with {@code how}. Hypixel's cancel line is shown even with no cast running,
     * so one that comes just after an overdue cast was shown as gone through still turns it round.
     */
    private static void finish(Result how) {
        clearCast();
        result = how;
        resultAt = System.currentTimeMillis();
    }

    private static boolean holdingRagnarock() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        CustomData data = mc.player.getMainHandItem().get(DataComponents.CUSTOM_DATA);
        return data != null && ITEM_ID.equals(ItemData.view(data).getStringOr("id", ""));
    }

    /** The action bar rebuilt piece by piece with its styles, minus the characters in [start, end). */
    static Component cut(List<Piece> pieces, int start, int end) {
        MutableComponent out = Component.empty();
        int pos = 0;
        for (Piece piece : pieces) {
            String text = piece.text();
            int from = pos;
            int to = pos + text.length();
            pos = to;
            StringBuilder kept = new StringBuilder();
            if (from < start) kept.append(text, 0, Math.min(text.length(), start - from));
            if (to > end) kept.append(text, Math.max(0, end - from), text.length());
            if (!kept.isEmpty()) out.append(Component.literal(kept.toString()).withStyle(piece.style()));
        }
        return out;
    }

    record Piece(Style style, String text) {
    }

    /** Whether the count or its result is under the crosshair now, so other text there can make room. */
    public static boolean isShowing() {
        if (!AlpakaConfig.instance.ragnarockEnabled) return false;
        return dueAt != 0 || (result != Result.NONE && System.currentTimeMillis() - resultAt <= RESULT_SHOWN_MS);
    }

    /** The count on the cast's clock, as Hypixel shows it: whole seconds rounded up, never below 1. */
    static int secondsLeft(long dueAt, long now) {
        return (int) Math.max(1L, (dueAt - now + 999L) / 1000L);
    }

    private static int secondsLeft(long now) {
        return secondsLeft(dueAt, now);
    }

    public static void render(GuiGraphicsExtractor graphics) {
        if (!AlpakaConfig.instance.ragnarockEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;

        long now = System.currentTimeMillis();
        String text;
        int color;
        if (dueAt != 0) {
            text = secondsLeft(now) + "s";
            color = COUNTDOWN_COLOR;
        } else if (result != Result.NONE && now - resultAt <= RESULT_SHOWN_MS) {
            text = result == Result.CAST ? "Ragnarock" : "Cancelled";
            color = result == Result.CAST ? CAST_COLOR : CANCELLED_COLOR;
        } else {
            return;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(graphics.guiWidth() / 2.0f, graphics.guiHeight() / 2.0f + BELOW_CROSSHAIR);
        graphics.pose().scale(SCALE, SCALE);
        graphics.centeredText(mc.font, text, 0, 0, color);
        graphics.pose().popMatrix();
    }
}
