package net.alpaka.addons.features.chat;

import com.mojang.authlib.GameProfile;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.alpaka.addons.config.AlpakaConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Overhead Chat Bubbles: what a player nearby says in public, party, guild or co-op chat shows for
 * a few seconds as a speech bubble over their head, in the look and channel colors of the chat's own
 * {@link ChatBubbles}.
 *
 * Only over a player who is drawn and in plain sight. A bubble starts only for a player standing in
 * the world within the chosen distance when they speak; it shows while their body is drawn this
 * frame (so never for a player out of view, hidden by Hide Players, invisible or spectating) and
 * while nothing solid stands between the camera and them ({@link #canSee}), and it is depth-tested
 * like the world around it. Nothing is drawn through walls, and no one is shown who could not be
 * seen anyway.
 *
 * This class keeps the bubbles: it reads the chat ({@link OverheadChatLine}), finds the speaker in
 * the world, and holds each speaker's bubbles, oldest first, with their timeline ({@link Bubble}).
 * {@link OverheadBubbleRenderer} draws them. Display only: nothing is sent, and the chat itself is
 * left as it is.
 */
public final class OverheadChatBubbles {

    /** How long a bubble takes to pop up, and to fade away, in milliseconds. */
    static final long APPEAR_MS = 240;
    static final long LEAVE_MS = 450;
    /** A newer bubble never leaves before an older one; it leaves at least this long after it. */
    static final long STAGGER_MS = 300;
    /** How many bubbles one player keeps; a newer one sends the oldest away. */
    static final int MAX_PER_PLAYER = 3;
    /** How many speakers are kept at once, to bound the work in a crowded lobby. */
    static final int MAX_SPEAKERS = 48;
    /** A message longer than this many characters stays longer, by {@link #PER_CHAR_MS} a character. */
    static final int FREE_CHARS = 30;
    static final long PER_CHAR_MS = 60;

    /** One message over a player's head. The layout fields belong to the renderer. */
    static final class Bubble {
        final Component text;
        /** The bubble's color as RGB; 0 is the chat's black. */
        final int rgb;
        final long born;
        long end;

        // Laid out by OverheadBubbleRenderer on the render thread, again when the font changes.
        List<net.minecraft.util.FormattedCharSequence> lines;
        int[] lineWidths;
        int width;
        int height;
        int layoutGeneration = -1;
        net.minecraft.client.gui.Font layoutFont;
        /** How far the bubble's bottom is above the tail's tip, in text pixels, as drawn. */
        float bottom = Float.NaN;
        /** How much of the tail is shown, 0..1: only the newest bubble has one. */
        float tail = Float.NaN;

        Bubble(Component text, int rgb, long born, long life) {
            this.text = text;
            this.rgb = rgb;
            this.born = born;
            this.end = born + life;
        }

        /** Whether it has started to fade away. */
        boolean leaving(long now) {
            return now >= this.end - LEAVE_MS;
        }

        boolean gone(long now) {
            return now >= this.end;
        }

        /** How opaque it is: fading in when it pops up and out when it leaves. */
        float alpha(long now) {
            float in = clamp01((now - this.born) / (float) APPEAR_MS);
            float out = clamp01((this.end - now) / (float) LEAVE_MS);
            return easeOutCubic(in) * easeInOutSine(out);
        }

        /** Its size: it pops up from a little smaller, past its size and back, and shrinks a touch as it fades. */
        float scale(long now) {
            float in = clamp01((now - this.born) / (float) APPEAR_MS);
            float out = clamp01((this.end - now) / (float) LEAVE_MS);
            return (0.8f + 0.2f * easeOutBack(in)) * (0.94f + 0.06f * out);
        }
    }

    /** The bubbles over one player, oldest first. */
    static final class Stack {
        final String name;
        int entityId = -1;
        final ArrayList<Bubble> bubbles = new ArrayList<>(MAX_PER_PLAYER + 2);
        /** Whether the player is within reach and in plain sight; checked every tick. */
        boolean visible;
        /** How much the bubbles show, 0..1, following {@link #visible} smoothly. */
        float presence;

        Stack(String name) {
            this.name = name;
        }

        /**
         * Adds a bubble at the bottom. It leaves no earlier than the one before it, so the oldest
         * at the top always goes first; past {@link #MAX_PER_PLAYER} the oldest one still staying
         * leaves now.
         */
        void add(Bubble bubble, long now) {
            if (!this.bubbles.isEmpty()) {
                Bubble last = this.bubbles.get(this.bubbles.size() - 1);
                bubble.end = Math.max(bubble.end, last.end + STAGGER_MS);
            }
            this.bubbles.add(bubble);
            int staying = 0;
            for (Bubble b : this.bubbles) if (!b.leaving(now)) staying++;
            for (Bubble b : this.bubbles) {
                if (staying <= MAX_PER_PLAYER) break;
                if (b.leaving(now)) continue;
                b.end = now + LEAVE_MS;
                staying--;
            }
        }

        /** Drops the bubbles that have faded away. */
        void prune(long now) {
            this.bubbles.removeIf(b -> b.gone(now));
        }
    }

    /** Every speaker with bubbles, by name in lower case. */
    private static final Map<String, Stack> STACKS = new HashMap<>();
    /** The same stacks by the speaker's entity, for the renderer; rebuilt every tick. */
    private static final Int2ObjectOpenHashMap<Stack> BY_ENTITY = new Int2ObjectOpenHashMap<>();
    private static ClientLevel level;

    private OverheadChatBubbles() {}

    public static void register() {
        // GAME, not GAME_CANCELED: a line the Message Filter hides gets no bubble either.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onSystemChat(message);
        });
        // Signed player chat, which Hypixel doesn't use but other servers and singleplayer do.
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, receivedAt) ->
                onPlayerChat(message, signed, sender));
        ClientTickEvents.END_CLIENT_TICK.register(OverheadChatBubbles::tick);
    }

    public static boolean isEnabled() {
        return AlpakaConfig.instance.overheadChatBubblesEnabled;
    }

    /** Whether any bubble is waiting to be drawn; the renderer does nothing otherwise. */
    public static boolean hasBubbles() {
        return !BY_ENTITY.isEmpty();
    }

    /** The bubbles over the player with this entity id, or null. */
    static Stack forEntity(int entityId) {
        return BY_ENTITY.get(entityId);
    }

    static Collection<Stack> stacks() {
        return BY_ENTITY.values();
    }

    // ------------------------------------------------------------------------------------ chat

    private static void onSystemChat(Component message) {
        if (!isEnabled()) return;
        String plain = OverheadChatLine.plain(message.getString());
        OverheadChatLine.Said said = OverheadChatLine.read(plain);
        if (said == null || !channelShown(said.channel())) return;
        // A Discord bridge relays other people's words under its own name; they have no body here.
        if (said.channel() == ChatTab.GUILD && isBridgeBot(said.sender())) return;
        Component text = OverheadChatLine.message(message, said.start());
        show(said.sender(), said.channel(), text, plain.length() - said.start());
    }

    private static void onPlayerChat(Component message, PlayerChatMessage signed, GameProfile sender) {
        if (!isEnabled() || sender == null || !channelShown(ChatTab.ALL)) return;
        Component text = OverheadChatLine.message(signed != null ? signed.decoratedContent() : message, 0);
        show(sender.name(), ChatTab.ALL, text, text.getString().length());
    }

    static boolean channelShown(ChatTab channel) {
        AlpakaConfig cfg = AlpakaConfig.instance;
        return switch (channel) {
            case ALL -> cfg.overheadChatBubblesAll;
            case PARTY -> cfg.overheadChatBubblesParty;
            case GUILD -> cfg.overheadChatBubblesGuild;
            case COOP -> cfg.overheadChatBubblesCoop;
            default -> false;
        };
    }

    private static boolean isBridgeBot(String sender) {
        String bot = AlpakaConfig.instance.bridgeBotName;
        return bot != null && !bot.isBlank() && bot.trim().equalsIgnoreCase(sender);
    }

    /** How long a bubble stays, in milliseconds: the chosen time, longer for a long message, at most twice it. */
    static long life(float seconds, int characters) {
        long base = Math.round(seconds * 1000.0f);
        long extra = Math.max(0, characters - FREE_CHARS) * PER_CHAR_MS;
        return base + Math.min(base, extra);
    }

    private static void show(String sender, ChatTab channel, Component text, int characters) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Player speaker = find(mc, sender);
        if (speaker == null) return;
        AlpakaConfig cfg = AlpakaConfig.instance;
        boolean own = speaker == mc.player;
        if (own ? !cfg.overheadChatBubblesOwn : speaker.distanceTo(mc.player) > maxDistance()) return;

        String key = sender.toLowerCase(Locale.ROOT);
        Stack stack = STACKS.get(key);
        if (stack == null) {
            if (STACKS.size() >= MAX_SPEAKERS) return;
            stack = new Stack(sender);
            STACKS.put(key, stack);
        }
        stack.entityId = speaker.getId();
        int rgb = cfg.overheadChatBubblesChannelColors ? ChatBubbles.tint(channel) : 0;
        long now = Util.getMillis();
        stack.add(new Bubble(text, rgb, now, life(cfg.overheadChatBubblesSeconds, characters)), now);
        // Shown from the next frame on, not only from the next tick.
        stack.visible = own || canSee(mc, speaker);
        BY_ENTITY.put(stack.entityId, stack);
    }

    /** The player in the world with this name, the nearest one should there be several. */
    private static Player find(Minecraft mc, String name) {
        Player best = null;
        double bestDistance = Double.MAX_VALUE;
        for (Player player : mc.level.players()) {
            if (!player.getGameProfile().name().equalsIgnoreCase(name)) continue;
            double distance = player.distanceToSqr(mc.player);
            if (distance < bestDistance) {
                best = player;
                bestDistance = distance;
            }
        }
        return best;
    }

    static float maxDistance() {
        return Math.max(1.0f, AlpakaConfig.instance.overheadChatBubblesDistance);
    }

    // ------------------------------------------------------------------------------------ tick

    /**
     * Drops the faded bubbles, finds each speaker again and checks that they are in reach and in
     * plain sight. A few ray casts per speaker and tick, and only while someone has a bubble.
     */
    private static void tick(Minecraft mc) {
        if (mc.level != level) {
            // Entity ids belong to one world.
            clear();
            level = mc.level;
        }
        if (STACKS.isEmpty()) return;
        if (!isEnabled() || mc.level == null || mc.player == null) {
            clear();
            return;
        }
        long now = Util.getMillis();
        float reach = maxDistance();
        BY_ENTITY.clear();
        Iterator<Stack> it = STACKS.values().iterator();
        while (it.hasNext()) {
            Stack stack = it.next();
            stack.prune(now);
            if (stack.bubbles.isEmpty()) {
                it.remove();
                continue;
            }
            Player speaker = speaker(mc, stack);
            if (speaker == null) {
                // Gone from the world for now; the bubbles keep their time and show again if they come back.
                stack.visible = false;
                stack.presence = 0.0f;
                continue;
            }
            boolean own = speaker == mc.player;
            stack.visible = own || (speaker.distanceTo(mc.player) <= reach && canSee(mc, speaker));
            BY_ENTITY.put(stack.entityId, stack);
        }
    }

    private static Player speaker(Minecraft mc, Stack stack) {
        Entity entity = mc.level.getEntity(stack.entityId);
        if (entity instanceof Player player && !player.isRemoved()
                && player.getGameProfile().name().equalsIgnoreCase(stack.name)) {
            return player;
        }
        Player again = find(mc, stack.name);
        if (again != null) stack.entityId = again.getId();
        return again;
    }

    /**
     * Whether the camera sees the player: nothing solid between it and their eyes, or it and the
     * middle of their body. Glass and other see-through blocks do not count, as they hide nothing.
     */
    static boolean canSee(Minecraft mc, Player player) {
        Vec3 from = mc.gameRenderer.mainCamera().position();
        return clearView(mc, from, player.getEyePosition())
                || clearView(mc, from, player.position().add(0.0, player.getBbHeight() * 0.5, 0.0));
    }

    private static boolean clearView(Minecraft mc, Vec3 from, Vec3 to) {
        HitResult hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.MISS;
    }

    static void clear() {
        STACKS.clear();
        BY_ENTITY.clear();
    }

    // ------------------------------------------------------------------------------------ easing

    static float clamp01(float value) {
        return value < 0.0f ? 0.0f : Math.min(value, 1.0f);
    }

    private static float easeOutCubic(float t) {
        float u = 1.0f - t;
        return 1.0f - u * u * u;
    }

    private static float easeInOutSine(float t) {
        return (float) (0.5 - 0.5 * Math.cos(Math.PI * t));
    }

    /** Overshoots a little before it settles: the pop of a bubble. */
    private static float easeOutBack(float t) {
        float c1 = 1.4f;
        float c3 = c1 + 1.0f;
        float u = t - 1.0f;
        return 1.0f + c3 * u * u * u + c1 * u * u;
    }
}
