package net.alpaka.addons.features.vanguard;

import net.alpaka.addons.compliance.Outbound;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.features.party.PartyInviteFeature;
import net.alpaka.addons.features.pickaxecooldown.PickaxeCooldownFeature;
import net.alpaka.addons.features.ragnarock.RagnarockFeature;
import net.alpaka.addons.features.resourcepack.ServerPackCache;
import net.alpaka.addons.features.slayer.MinibossAlert;
import net.alpaka.addons.utils.ItemData;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Util;

import java.util.List;

/**
 * A Y/N notice when somebody found a Vanguard mineshaft.
 *
 * Whoever finds one writes "vang" in guild or party chat and warps in the first three who answer
 * "inv", so the answer has to be quick. With this on, the call raises one of the mod's
 * notifications: Y writes "inv" in the chat the call came from, N or waiting lets it go. Nothing is
 * ever sent without the key press. As for a party invite, the keys are only taken while the notice
 * is up and no screen is open, and a party invite's notice, if one is up as well, answers first.
 *
 * Inside a Vanguard mineshaft no call is shown: mods like SkyHanni write "Entered a Vanguard
 * mineshaft!" in party chat for everybody who was warped in.
 *
 * What counts as a call is up to {@link VanguardCall}. For a mineshaft the player found themselves,
 * see {@link VanguardHost}.
 */
public final class VanguardHelper {

    private VanguardHelper() {
    }

    /** As for party invites: long enough to read the notice and reach for Y. */
    private static final long MIN_HOLD_MS = 8_000L;

    /** Another call from the same player in the same chat this soon is the same call, not a new one. */
    private static final long REPEAT_MS = 3_000L;

    /** The question may wrap for a long name, and the line with the keys must never be the one cut. */
    static final int MAX_LINES = 6;
    private static final long WARNING_MS = 5_000L;
    private static long warningUntil;

    private static VanguardCall pending = null;
    private static long noticeId = 0L;

    private static VanguardCall last = null;
    private static long lastAtMs = 0L;

    /**
     * How long a call that came during a warp waits for the sidebar to name the new server. After
     * that it is shown anyway, for whoever has no sidebar to read.
     */
    private static final long SIDEBAR_WAIT_MS = 3_000L;
    private static VanguardCall waiting = null;
    private static long waitingUntil = 0L;

    public static boolean isEnabled() {
        return AlpakaConfig.instance.vanguardHelperEnabled;
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (warningUntil != 0 && (Util.getMillis() >= warningUntil || keyWarningOff() || hasKey(mc))) warningUntil = 0;
            tickCalls();
            VanguardHost.tick();
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
        // A call another mod's chat filter hid can still be answered.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onChat(message);
        });
    }

    static void onChat(Component message) {
        if (!isEnabled()) return;
        // The chat commands a key sends are Hypixel's; nothing is read off other servers.
        if (!ServerPackCache.isHypixel(Minecraft.getInstance().getCurrentServer())) return;
        String raw = message.getString();
        // Guild and party chat both have a '>' in front, and stripping color codes only removes
        // characters, so most messages are turned away before the strip.
        boolean chat = raw.indexOf('>') >= 0;
        boolean aboutMineshaft = raw.contains("ineshaft") || raw.contains("summoned you");
        if (!chat && !aboutMineshaft) return;
        String line = SkyblockUtils.cleanColor(raw);
        if (aboutMineshaft) VanguardHost.onServerMessage(line, selfName());
        if (!chat) return;

        String bridgeBot = AlpakaConfig.instance.bridgeBotName;
        VanguardCall call = VanguardCall.parse(line, bridgeBot);
        if (call == null) {
            if (!VanguardHost.takesReplies()) return;
            VanguardCall reply = VanguardCall.parseReply(line, bridgeBot);
            if (reply != null && !isSelf(reply.sender())) VanguardHost.onReply(reply);
            return;
        }
        if (isSelf(call.sender())) {
            VanguardHost.onOwnCall(call.channel());
            return;
        }
        List<String> sidebar = SkyblockUtils.getSidebarLines();
        if (VanguardCall.inVanguardShaft(sidebar)) return;
        if (VanguardCall.namesServer(sidebar)) {
            show(call);
        } else {
            waiting = call;
            waitingUntil = Util.getMillis() + SIDEBAR_WAIT_MS;
        }
    }

    /** Lets go of a call once the player is in a Vanguard mineshaft, and shows one that waited for the sidebar. */
    private static void tickCalls() {
        if (pending == null && waiting == null) return;
        List<String> sidebar = SkyblockUtils.getSidebarLines();
        if (!isEnabled() || VanguardCall.inVanguardShaft(sidebar)) {
            dismiss();
        } else if (waiting != null && (VanguardCall.namesServer(sidebar) || Util.getMillis() >= waitingUntil)) {
            show(waiting);
        }
    }

    private static boolean isSelf(String name) {
        return name.equalsIgnoreCase(selfName());
    }

    /** The player's own name, or empty while there is no player, as during a warp. */
    private static String selfName() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? "" : mc.player.getGameProfile().name();
    }

    private static void show(VanguardCall call) {
        waiting = null;
        long now = System.currentTimeMillis();
        if (call.equals(last) && now - lastAtMs < REPEAT_MS) return;
        last = call;
        lastAtMs = now;

        if (noticeId != 0L) AlpakaNotifications.dismiss(noticeId);
        pending = call;
        long hold = Math.max(AlpakaNotifications.configuredHoldMs(), MIN_HOLD_MS);
        noticeId = AlpakaNotifications.sendLines("GAMBLING TIME", lines(call, missingKey(Minecraft.getInstance())), 0, hold, MAX_LINES);
    }

    /** The notice's body: who found one, then the keys. */
    static List<Component> lines(VanguardCall call, boolean missingKey) {
        Component question = Component.literal(call.sender() + " found a Vang, want to open it?");
        Component keys = Component.literal("[Y]").withStyle(ChatFormatting.GREEN)
                        .append(Component.literal(" Join    ").withStyle(ChatFormatting.WHITE))
                        .append(Component.literal("[N]").withStyle(ChatFormatting.RED))
                        .append(Component.literal(" Ignore").withStyle(ChatFormatting.WHITE));
        if (!missingKey) return List.of(question, keys);
        return List.of(question, Component.literal("No Skeleton Key in inventory!").withStyle(ChatFormatting.RED), keys);
    }

    /**
     * Whether the player should be told they have no key. Only on SkyBlock: in a lobby or another
     * game the inventory says nothing about the one they will have in the mineshaft.
     */
    private static boolean missingKey(Minecraft mc) {
        return mc.player != null && !keyWarningOff() && SkyblockUtils.isOnSkyblock() && !hasKey(mc);
    }

    private static boolean keyWarningOff() {
        return !isEnabled() || !AlpakaConfig.instance.vanguardMissingKeyWarning;
    }

    private static boolean hasKey(Minecraft mc) {
        if (mc.player == null) return false;
        for (var stack : mc.player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && "SKELETON_KEY".equals(ItemData.id(stack))) return true;
        }
        return false;
    }

    private static void warnIfMissing(Minecraft mc) {
        if (!missingKey(mc)) return;
        warningUntil = Util.getMillis() + WARNING_MS;
        if (AlpakaConfig.instance.vanguardWarningSound) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS.value(), 0.8f, 0.7f));
        }
    }

    public static void render(GuiGraphicsExtractor graphics) {
        if (warningUntil == 0 || Util.getMillis() >= warningUntil) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() || mc.player == null) return;
        // Stays up behind the chat, as the other titles under the crosshair do.
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;
        int center = graphics.guiWidth() / 2;
        int guiScale = Math.max(1, mc.getWindow().getGuiScale());
        float scale = Math.round(1.5f * guiScale) / (float) guiScale;
        int lineHeight = Math.round(mc.font.lineHeight * scale) + 3;
        int top = graphics.guiHeight() / 2 + belowCrosshair(RagnarockFeature.isShowing(), MinibossAlert.isShowing(),
                lineHeight, PickaxeCooldownFeature.reachBelowCrosshair());
        graphics.pose().pushMatrix();
        graphics.pose().translate((float) center, (float) top);
        graphics.pose().scale(scale, scale);
        graphics.centeredText(mc.font, "⚠ NO SKELETON KEY ⚠", 0, 0, 0xFFFF5555);
        graphics.pose().popMatrix();
        graphics.centeredText(mc.font, "Get a key before the warp!", center, top + lineHeight, 0xFFFFFFFF);
    }

    /** How far under the crosshair the warning starts, in whole pixels: below whatever else is there. */
    static int belowCrosshair(boolean ragnarock, boolean miniboss, int lineHeight, float pickaxeReach) {
        int below = 10;
        if (ragnarock) below += 22;
        if (miniboss) below += lineHeight;
        return pickaxeReach > 0 ? Math.max(below, (int) Math.ceil(pickaxeReach) + 2) : below;
    }

    public static void devPreview(boolean accepted) {
        if (accepted) {
            dismiss();
            warnIfMissing(Minecraft.getInstance());
        } else {
            show(new VanguardCall(VanguardCall.Channel.GUILD, "Finder"));
        }
    }

    /** For the screenshot tour: the notices of somebody who found a mineshaft themselves. */
    public static void devPreviewHost(boolean reply) {
        dismiss();
        VanguardHost.devPreview(reply ? new VanguardCall(VanguardCall.Channel.GUILD, "Guildmate") : null);
    }

    /** Whether a call is up and its keys should answer. Clears one whose notice has gone. */
    public static boolean isShowing() {
        if (pending == null) return false;
        if (!isEnabled() || !AlpakaNotifications.isShowing(noticeId)) {
            pending = null;
            noticeId = 0L;
            return false;
        }
        return true;
    }

    /** A key press with no screen open. True when it was the notice's Y or N, which then goes no further. */
    public static boolean onKey(int key, int keycode, boolean repeat) {
        if (VanguardHost.onKey(key, keycode, repeat)) return true;
        if (!isShowing()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || mc.player == null) return false;
        // Hidden with the HUD (F1): the key goes on, and the notice keeps its keys for when it shows again.
        if (!AlpakaNotifications.drawnOnHud()) return false;
        char pressed = PartyInviteFeature.keyCharacter(key, keycode);
        if (pressed != 'y' && pressed != 'n') return false;
        // A held key's repeats are taken as well, so nothing else sees them, but act only once.
        if (!repeat) {
            boolean sent = pressed == 'y' && Outbound.command(pending.channel().askForInvite(), Outbound.Cause.KEY_PRESS);
            dismiss();
            if (sent) warnIfMissing(mc);
        }
        return true;
    }

    public static void dismiss() {
        pending = null;
        waiting = null;
        if (noticeId != 0L) {
            AlpakaNotifications.dismiss(noticeId);
            noticeId = 0L;
        }
    }

    public static void reset() {
        dismiss();
        VanguardHost.reset();
        warningUntil = 0;
        last = null;
    }
}
