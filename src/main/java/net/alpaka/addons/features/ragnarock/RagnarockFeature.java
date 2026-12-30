package net.alpaka.addons.features.ragnarock;

import net.alpaka.addons.utils.AlpakaPrefix;
import net.alpaka.addons.utils.ItemData;
import net.alpaka.addons.utils.SkyblockUtils;
import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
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
 * The count is Hypixel's own: each action bar carries the current number, so it ticks exactly like
 * the original. Whether the cast went through is not read off the count running out, since a cast
 * broken on its last beat looks the same there. Like Odin, it is the sound Hypixel plays when the
 * cast goes off - a wolf's howl at one particular pitch - while the Ragnarock is in hand, our own
 * cast is running and the sound comes from where we stand (see {@link #isOwnCast}). "Cancelled"
 * is only Hypixel's own word for it, the chat line "Ragnarock was cancelled due to ...". A countdown
 * that stops with neither just goes away: guessing "Cancelled" there showed it for every cast
 * whose sound was not recognized.
 *
 * When the cast goes off, a line in our own chat says how much Strength it gave. Hypixel does not
 * send that number; it follows from the item in hand (see {@link #strengthGained}).
 */
public final class RagnarockFeature {

    /**
     * The cast part of the action bar: "CASTING IN 3s", or a bare "CASTING" on the last beat, with any
     * formatting codes in front of or inside it.
     */
    private static final Pattern CASTING = Pattern.compile(
            "(?:§.)*CASTING(?:(?:§.)* IN (?:§.)*(\\d+)(?:\\.\\d+)?(?:§.)*s)?(?:§.)*");

    private static final String CANCELLED = "Ragnarock was cancelled";

    /** Hypixel's id for the Ragnarock, in the item's custom data; it kept "axe" when the item became a sword. */
    private static final String ITEM_ID = "RAGNAROCK_AXE";

    /** The pitch of the cast sound; Odin matches the same value. */
    private static final float CAST_PITCH = 1.4920635f;

    /**
     * The item's Strength line, "Strength: +326.88 (+30) [+5] (+146)". The first number is the total,
     * the ones in brackets are the parts of it that come from upgrades. It can have decimals.
     */
    private static final Pattern STRENGTH = Pattern.compile("^Strength: \\+(\\d[\\d,]*(?:\\.\\d+)?)");

    /** The ability: "gain 1.5x this weapon's Strength for 10s". */
    private static final double STRENGTH_MULTIPLIER = 1.5;

    /**
     * How close to the player, squared, the cast sound has to be to be our own: Hypixel plays it at
     * the caster, where the server last saw us. Eight blocks leave room for speed and ping; the game
     * log showed it up to three blocks away.
     */
    private static final double OWN_SOUND_RADIUS_SQR = 8.0 * 8.0;

    /** How long "Ragnarock" or "Cancelled" stays up. */
    private static final long RESULT_SHOWN_MS = 2000L;

    /** After the countdown stops, how long the cast sound may take before the countdown is forgotten. */
    private static final long SOUND_GRACE_MS = 1500L;

    /**
     * Right after a cast or a cancel, countdown numbers that still arrive are the old cast's tail,
     * not a new cast: the sound or chat line and the last action bar can come in either order.
     */
    private static final long AFTER_RESULT_MS = 1000L;

    /** A countdown with no action bar for this long is dropped; Hypixel sends one several times a second. */
    private static final long STALE_MS = 2500L;

    /** Gap below the screen's middle, clear of the crosshair's lower arm. */
    private static final int BELOW_CROSSHAIR = 10;

    /** Twice the normal text size, so the count can be read at a glance. */
    private static final float SCALE = 2.0f;

    private static final int COUNTDOWN_COLOR = 0xFFFFAA00;
    private static final int CAST_COLOR = 0xFF55FF55;
    private static final int CANCELLED_COLOR = 0xFFFF5555;

    private enum Result { NONE, CAST, CANCELLED }

    /** Seconds left in the running cast, or -1 when none is running. */
    private static int seconds = -1;
    private static long lastCountdownAt;
    /** When the countdown stopped without the cast sound yet, or 0. */
    private static long countdownEndedAt;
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
            seconds = -1;
            return message;
        }
        // Action bars come several times a second everywhere; one without the word cannot match,
        // so it takes the no-match path below without splitting the message into pieces.
        if (!message.getString().contains("CASTING")) {
            if (seconds > 0) countdownEndedAt = System.currentTimeMillis();
            seconds = -1;
            return message;
        }
        List<Piece> pieces = new ArrayList<>();
        message.visitWithoutResult((style, text) -> {
            pieces.add(new Piece(style, text));
            return Optional.empty();
        }, Style.EMPTY);
        StringBuilder full = new StringBuilder();
        for (Piece piece : pieces) full.append(piece.text());

        long now = System.currentTimeMillis();
        Match match = find(full.toString());
        if (match == null) {
            if (seconds > 0) countdownEndedAt = now;
            seconds = -1;
            return message;
        }
        boolean tail = result != Result.NONE && now - resultAt <= AFTER_RESULT_MS;
        if (match.seconds() > 0 && !tail) {
            if (seconds < 0) result = Result.NONE;
            seconds = match.seconds();
            lastCountdownAt = now;
            countdownEndedAt = 0;
        }
        return cut(pieces, match.start(), match.end());
    }

    private static void onChat(Component message) {
        if (!AlpakaConfig.instance.ragnarockEnabled) return;
        if (message.getString().contains(CANCELLED)) finish(Result.CANCELLED);
    }

    /** Every sound the server plays, on the client thread; see ClientPacketListenerMixin. */
    public static void onSound(ClientboundSoundPacket packet) {
        if (!AlpakaConfig.instance.ragnarockEnabled) return;
        boolean castRunning = seconds >= 0 || countdownEndedAt != 0;
        if (!castRunning) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        double dx = player.getX() - packet.getX();
        double dy = player.getY() - packet.getY();
        double dz = player.getZ() - packet.getZ();
        String path = packet.getSound().value().location().getPath();
        if (!isOwnCast(castRunning, packet.getPitch(), path, dx * dx + dy * dy + dz * dz)) return;
        if (!holdingRagnarock()) return;
        // Clears the running cast, so a second howl for the same cast does not get here again.
        finish(Result.CAST);
        if (AlpakaConfig.instance.ragnarockStrengthMessage) sendStrengthGained(player.getMainHandItem());
    }

    /** Only shown to the player; nothing is sent to the server. */
    private static void sendStrengthGained(ItemStack ragnarock) {
        ItemLore lore = ragnarock.get(DataComponents.LORE);
        if (lore == null) return;
        int gained = strengthGained(lore.lines().stream().map(Component::getString).toList());
        // No Strength line to read: say nothing rather than a wrong "0".
        if (gained <= 0) return;
        AlpakaPrefix.send(Component.literal("Gained strength: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.valueOf(gained)).withStyle(ChatFormatting.RED)));
    }

    /** The Strength a cast gives with an item of this lore, rounded down, or 0 without a Strength line. */
    static int strengthGained(List<String> lore) {
        for (String line : lore) {
            Matcher m = STRENGTH.matcher(SkyblockUtils.cleanColor(line));
            if (m.find()) return (int) (Double.parseDouble(m.group(1).replace(",", "")) * STRENGTH_MULTIPLIER);
        }
        return 0;
    }

    /**
     * Whether a sound is our own Ragnarock going off: the cast sound at one particular pitch while
     * our own cast runs or has just stopped counting, and from close by. Another player's cast plays
     * the same sound; in a dungeon it used to end our countdown early, or announce a cast we never
     * started.
     *
     * <p>The sound is Hypixel's {@code hypixel_skyblock:mob.wolf_howl1} or {@code mob.wolf_howl2}
     * (game log, December 2026), the Weirder Tuba's howls come at other pitches. Until then it was
     * matched as the modern wolf death sound, which Hypixel no longer sends, so no cast was ever
     * recognized.
     */
    static boolean isOwnCast(boolean castRunning, float pitch, String path, double distanceSqr) {
        if (!castRunning) return false;
        if (Math.abs(pitch - CAST_PITCH) > 0.0001f) return false;
        if (!path.startsWith("mob.wolf_howl")) return false;
        return distanceSqr <= OWN_SOUND_RADIUS_SQR;
    }

    /** Forgets a cast in progress and its result; a new world or server starts with none. */
    public static void reset() {
        seconds = -1;
        countdownEndedAt = 0;
        result = Result.NONE;
    }

    private static void tick(Minecraft mc) {
        if (seconds < 0 && countdownEndedAt == 0) return;
        long now = System.currentTimeMillis();
        if (mc.player == null || (seconds > 0 && now - lastCountdownAt > STALE_MS)
                || (countdownEndedAt != 0 && now - countdownEndedAt > SOUND_GRACE_MS)) {
            // Left the world, the server stopped sending, or no sound and no cancel came: nothing
            // to report.
            seconds = -1;
            countdownEndedAt = 0;
        }
    }

    private static void finish(Result how) {
        seconds = -1;
        countdownEndedAt = 0;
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
        return seconds > 0 || (result != Result.NONE && System.currentTimeMillis() - resultAt <= RESULT_SHOWN_MS);
    }

    public static void render(GuiGraphicsExtractor graphics) {
        if (!AlpakaConfig.instance.ragnarockEnabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.level == null || mc.player == null) return;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;

        long now = System.currentTimeMillis();
        String text;
        int color;
        if (seconds > 0) {
            text = seconds + "s";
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
