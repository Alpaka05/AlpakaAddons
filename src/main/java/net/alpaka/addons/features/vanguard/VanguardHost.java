package net.alpaka.addons.features.vanguard;

import net.alpaka.addons.compliance.Outbound;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.party.PartyInviteFeature;
import net.alpaka.addons.utils.SkyblockUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The Vanguard Helper for the one who found the mineshaft.
 *
 * Walking into a Vanguard mineshaft of one's own raises a notice: G writes "vang" in guild chat, P
 * in party chat. Whoever answers "inv" or "me" there then gets a notice each, one after the other:
 * Y invites a guild member to the party. Somebody answering in party chat is in the party already,
 * so for them Y warps the party. Nothing is ever sent without the key press.
 *
 * Answers count once the player called the mineshaft out in that chat, with the key or by hand.
 */
final class VanguardHost {

    private VanguardHost() {
    }

    /** The player has only just arrived, and the entrance stays open for a minute. */
    private static final long OFFER_HOLD_MS = 15_000L;
    private static final long REPLY_HOLD_MS = 10_000L;

    private static final int POLL_TICKS = 5;
    private static int ticks = 0;

    private static final OwnVanguardShaft SHAFT = new OwnVanguardShaft();

    /** Where the player called this mineshaft out. */
    private static final Set<VanguardCall.Channel> CALLED = EnumSet.noneOf(VanguardCall.Channel.class);
    private static final Deque<VanguardCall> WAITING = new ArrayDeque<>();
    /** Who got a Y or N already. Whoever's notice ran out may ask again. */
    private static final Set<VanguardCall> ANSWERED = new HashSet<>();

    private static long noticeId = 0L;
    /** Whose answer the notice is about, or null when it offers to call the mineshaft out. */
    private static VanguardCall guest = null;

    private static boolean isEnabled() {
        return VanguardHelper.isEnabled() && AlpakaConfig.instance.vanguardShareOwn;
    }

    static void tick() {
        if (!isEnabled()) {
            if (noticeId != 0L || !WAITING.isEmpty()) dismiss();
            return;
        }
        if (++ticks % POLL_TICKS == 0) follow();
        if (!WAITING.isEmpty() && !isShowing()) showReply(WAITING.poll());
    }

    private static void follow() {
        switch (SHAFT.onSidebar(SkyblockUtils.getSidebarLines(), System.currentTimeMillis())) {
            case FOUND -> {
                dismiss();
                CALLED.clear();
                ANSWERED.clear();
                showOffer();
            }
            case LEFT -> dismiss();
            case NONE -> {
            }
        }
    }

    /** A line of Hypixel's own about mineshafts or party warps. */
    static void onServerMessage(String message, String self) {
        for (String line : message.split("\n")) SHAFT.onChat(line.trim(), self, System.currentTimeMillis());
    }

    /** The player called a Vanguard out, by key, by hand or through a mod such as SkyHanni. */
    static void onOwnCall(VanguardCall.Channel channel) {
        if (!isEnabled()) return;
        // SkyHanni writes in party chat the moment it knows the mineshaft, maybe before the next poll.
        follow();
        if (!SHAFT.inside()) return;
        CALLED.add(channel);
        // Not for party chat: SkyHanni writes there by itself, and the guild may still want to know.
        if (channel == VanguardCall.Channel.GUILD && guest == null) closeNotice();
    }

    static boolean takesReplies() {
        return isEnabled() && SHAFT.inside() && !CALLED.isEmpty();
    }

    static void onReply(VanguardCall reply) {
        if (!takesReplies() || !CALLED.contains(reply.channel())) return;
        if (ANSWERED.contains(reply) || WAITING.contains(reply) || (reply.equals(guest) && isShowing())) return;
        WAITING.add(reply);
    }

    private static void showOffer() {
        guest = null;
        noticeId = AlpakaNotifications.sendLines("GAMBLING TIME", offerLines(), 0,
                Math.max(AlpakaNotifications.configuredHoldMs(), OFFER_HOLD_MS), VanguardHelper.MAX_LINES);
    }

    private static void showReply(VanguardCall reply) {
        guest = reply;
        noticeId = AlpakaNotifications.sendLines("GAMBLING TIME", replyLines(reply), 0,
                Math.max(AlpakaNotifications.configuredHoldMs(), REPLY_HOLD_MS), VanguardHelper.MAX_LINES);
    }

    static List<Component> offerLines() {
        return List.of(Component.literal("You found a Vang, want to share it?"),
                key("G", ChatFormatting.GREEN, "Guild   ").append(key("P", ChatFormatting.GREEN, "Party   "))
                        .append(key("N", ChatFormatting.RED, "Ignore")));
    }

    static List<Component> replyLines(VanguardCall reply) {
        boolean inParty = reply.channel() == VanguardCall.Channel.PARTY;
        return List.of(Component.literal(reply.sender() + (inParty ? " wants to join, warp the party?" : " wants to join, invite them?")),
                key("Y", ChatFormatting.GREEN, inParty ? "Warp    " : "Invite    ").append(key("N", ChatFormatting.RED, "Ignore")));
    }

    private static MutableComponent key(String key, ChatFormatting color, String action) {
        return Component.empty().append(Component.literal("[" + key + "]").withStyle(color))
                .append(Component.literal(" " + action).withStyle(ChatFormatting.WHITE));
    }

    /** What Y sends for an answer, without the slash. */
    static String commandFor(VanguardCall reply) {
        return reply.channel() == VanguardCall.Channel.PARTY ? "party warp" : "party invite " + reply.sender();
    }

    private static boolean isShowing() {
        if (noticeId == 0L) return false;
        if (AlpakaNotifications.isShowing(noticeId)) return true;
        noticeId = 0L;
        guest = null;
        return false;
    }

    /** A key press with no screen open. True when it was one of the notice's, which then goes no further. */
    static boolean onKey(int key, int keycode, boolean repeat) {
        if (!isEnabled() || !isShowing()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null) return false;
        // Hidden with the HUD (F1): the key goes on, and the notice keeps its keys for when it shows again.
        if (!AlpakaNotifications.drawnOnHud()) return false;
        char pressed = PartyInviteFeature.keyCharacter(key, keycode);
        boolean taken = pressed == 'n' || (guest != null ? pressed == 'y' : pressed == 'g' || pressed == 'p');
        if (!taken) return false;
        // A held key's repeats are taken as well, so nothing else sees them, but act only once.
        if (!repeat) press(pressed);
        return true;
    }

    private static void press(char pressed) {
        VanguardCall answered = guest;
        closeNotice();
        if (answered == null) {
            if (pressed == 'n') return;
            VanguardCall.Channel channel = pressed == 'g' ? VanguardCall.Channel.GUILD : VanguardCall.Channel.PARTY;
            if (Outbound.command(channel.callOut(), Outbound.Cause.KEY_PRESS)) CALLED.add(channel);
            return;
        }
        ANSWERED.add(answered);
        if (pressed != 'y' || !Outbound.command(commandFor(answered), Outbound.Cause.KEY_PRESS)) return;
        // One warp brings everybody who asked in party chat.
        if (answered.channel() == VanguardCall.Channel.PARTY) {
            WAITING.removeIf(reply -> reply.channel() == VanguardCall.Channel.PARTY);
        }
    }

    private static void closeNotice() {
        if (noticeId != 0L) AlpakaNotifications.dismiss(noticeId);
        noticeId = 0L;
        guest = null;
    }

    private static void dismiss() {
        closeNotice();
        WAITING.clear();
    }

    static void reset() {
        dismiss();
        CALLED.clear();
        ANSWERED.clear();
        SHAFT.reset();
    }

    /** For the screenshot tour: the offer, or the notice for an answer. */
    static void devPreview(VanguardCall reply) {
        dismiss();
        if (reply == null) showOffer();
        else showReply(reply);
    }
}
