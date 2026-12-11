package net.alpaka.addons.features.party;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.resourcepack.ServerPackCache;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A Y/N notice for Hypixel party invites.
 *
 * Hypixel announces an invite in chat and offers a clickable line to accept it, which means
 * opening the chat, finding the line and clicking it before the sixty seconds run out. With this on,
 * the invite raises one of the mod's notifications instead: Y sends {@code /party accept <name>}
 * for the player who invited, N takes the notice away and nothing else happens. Both keys are only
 * taken while the notice is up and no screen is open, so they keep their normal meaning the rest of
 * the time - and once the notice has slid out, the chat line still works as it always did.
 *
 * The notice also goes away on its own when Hypixel says the invite expired or the player joined a
 * party by other means, so a stale one can never send an accept for an invite that is gone.
 *
 * The chat patterns follow SkyHanni's AcceptLastPartyInvite: with the color codes stripped, the
 * invite line reads {@code [RANK] Name has invited you to join their party!} and the expiry
 * {@code The party invite from [RANK] Name has expired.}
 */
public final class PartyInviteFeature {

    private PartyInviteFeature() {
    }

    /**
     * The command Hypixel attaches to a real invite. Players cannot put click events into chat, so
     * an invite carrying this is genuine, and the name in it is the one the accept command needs -
     * also for an invite a party member sent on the leader's behalf.
     */
    private static final Pattern ACCEPT_COMMAND = Pattern.compile("^/(?:party|p) accept (?<player>[A-Za-z0-9_]{1,16})$");

    /**
     * The invite's own line, matched as a whole line: a player typing the same words into chat has
     * their name and a colon in front, and no longer matches.
     */
    private static final Pattern INVITE = Pattern.compile(
            "^(?:\\[[^\\]]*\\] )?(?<player>[A-Za-z0-9_]{1,16}) has invited you to join (?:their|(?:\\[[^\\]]*\\] )?(?<leader>[A-Za-z0-9_]{1,16})'s) party!$");
    private static final Pattern EXPIRED = Pattern.compile(
            "^The party invite from (?:\\[[^\\]]*\\] )?(?<player>[A-Za-z0-9_]{1,16}) has expired.*$");
    private static final Pattern JOINED = Pattern.compile(
            "^You have joined (?:\\[[^\\]]*\\] )?(?<player>[A-Za-z0-9_]{1,16})'s? party!$");

    /** How long Hypixel keeps an invite open. */
    public static final long INVITE_TTL_MS = 60_000L;

    /**
     * The notice stays at least this long, whatever the notification duration is set to, so there
     * is time to read the name and reach for Y. A longer configured duration still applies.
     */
    private static final long MIN_HOLD_MS = 8_000L;

    private static String inviter = null;
    private static long invitedAtMs = 0L;
    private static long noticeId = 0L;

    public static boolean isEnabled() {
        return AlpakaConfig.instance.playerRequestsEnabled && AlpakaConfig.instance.playerRequestsParty;
    }

    public static void register() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        // An invite another mod's chat filter hid is still an invite the player can answer.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
    }

    static void onChat(Component message) {
        if (!isEnabled()) return;
        // The /party accept a key sends is Hypixel's; nothing is read off other servers.
        if (!ServerPackCache.isHypixel(Minecraft.getInstance().getCurrentServer())) return;

        String fromClick = acceptTarget(message);
        if (fromClick != null) {
            show(fromClick);
            return;
        }

        String rawText = message.getString();
        if (!SkyblockUtils.containsAfterStripColor(rawText, "party")) return;

        String clean = SkyblockUtils.cleanColor(rawText);
        int len = clean.length();
        int pos = 0;
        while (pos <= len) {
            int nl = clean.indexOf('\n', pos);
            int end = nl < 0 ? len : nl;
            String line = (pos == 0 && nl < 0 ? clean : clean.substring(pos, end)).trim();
            if (line.contains("invited you")) {
                Matcher invite = INVITE.matcher(line);
                if (invite.matches()) {
                    String leader = invite.group("leader");
                    show(leader != null ? leader : invite.group("player"));
                    return;
                }
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        if (inviter == null) return;

        pos = 0;
        while (pos <= len) {
            int nl = clean.indexOf('\n', pos);
            int end = nl < 0 ? len : nl;
            String line = (pos == 0 && nl < 0 ? clean : clean.substring(pos, end)).trim();
            Matcher expired = EXPIRED.matcher(line);
            if (expired.matches() && expired.group("player").equalsIgnoreCase(inviter)) {
                dismiss();
                return;
            }
            if (JOINED.matcher(line).matches()) {
                dismiss();
                return;
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
    }

    /** The name in a "/party accept" click event anywhere in the message, or null. */
    private static String acceptTarget(Component message) {
        return message.visit((style, text) -> {
            if (style.getClickEvent() instanceof ClickEvent.RunCommand run) {
                String cmd = run.command();
                if (cmd.startsWith("/p")) {
                    Matcher matcher = ACCEPT_COMMAND.matcher(cmd);
                    if (matcher.matches()) return Optional.of(matcher.group("player"));
                }
            }
            return Optional.<String>empty();
        }, Style.EMPTY).orElse(null);
    }

    private static void show(String name) {
        if (noticeId != 0L) {
            AlpakaNotifications.dismiss(noticeId);
        }
        inviter = name;
        invitedAtMs = System.currentTimeMillis();
        List<Component> lines = List.of(
                Component.literal(name + " invited you"),
                Component.literal("[Y]").withStyle(ChatFormatting.GREEN)
                        .append(Component.literal(" Join    ").withStyle(ChatFormatting.WHITE))
                        .append(Component.literal("[N]").withStyle(ChatFormatting.RED))
                        .append(Component.literal(" Decline").withStyle(ChatFormatting.WHITE)));
        long hold = Math.max(AlpakaNotifications.configuredHoldMs(), MIN_HOLD_MS);
        noticeId = AlpakaNotifications.sendLines("Party Invite", lines, 0, hold);
    }

    /** Whether the notice is up and its keys should answer. Clears an invite that has run out. */
    public static boolean isShowing() {
        if (inviter == null) return false;
        if (!isEnabled() || System.currentTimeMillis() - invitedAtMs > INVITE_TTL_MS
                || !AlpakaNotifications.isShowing(noticeId)) {
            inviter = null;
            noticeId = 0L;
            return false;
        }
        return true;
    }

    /**
     * A key press with no screen open. True when the key was the notice's Y or N, which then goes
     * no further.
     *
     * The key is identified by the character it produces on the player's keyboard layout, not by
     * its scan code: scan codes name positions on a US keyboard, so on a German QWERTZ keyboard the
     * key labelled Y arrives as {@code KEY_Z}. The notice says Y, so the key that says Y is the
     * one that joins.
     */
    public static boolean onKey(int key, int keycode, boolean repeat) {
        if (!isShowing()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null) return false;
        // Hidden with the HUD (F1): the key goes on, and the notice keeps its keys for when it shows again.
        if (!AlpakaNotifications.drawnOnHud()) return false;
        char pressed = keyCharacter(key, keycode);
        if (pressed != 'y' && pressed != 'n') return false;
        // A held key's repeats are taken as well, so nothing else sees them, but act only once.
        if (!repeat) {
            if (pressed == 'y') {
                net.alpaka.addons.compliance.Outbound.command("party accept " + inviter, net.alpaka.addons.compliance.Outbound.Cause.KEY_PRESS);
            }
            dismiss();
        }
        return true;
    }

    /** The lower-case character a key produces on the current layout, or 0 when it has none. */
    public static char keyCharacter(int key, int keycode) {
        // SDL's key code is the character the key types on the current layout, for letters at least.
        if (keycode >= 'a' && keycode <= 'z') return (char) keycode;
        // No layout name (some keyboards, some platforms): fall back to the US position.
        if (key == InputConstants.KEY_Y) return 'y';
        if (key == InputConstants.KEY_N) return 'n';
        return 0;
    }

    public static void dismiss() {
        inviter = null;
        if (noticeId != 0L) {
            AlpakaNotifications.dismiss(noticeId);
            noticeId = 0L;
        }
    }
}
