package net.alpaka.addons.compliance;

import net.alpaka.addons.AlpakaAddons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringUtil;
import net.minecraft.util.Util;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;

/**
 * The one place the mod sends anything to the server.
 *
 * Every message, command, menu click or dialog answer the mod sends is the direct result of the
 * player pressing a key, clicking, or pressing Enter, and says which through its {@link Cause}.
 * Nothing reacts to other players' chat, timers or game events by
 * sending unless the player switched it on; two features once did so unasked - a party-chat
 * auto-reply and a guild announcement fired from a timer - and were removed. A scan of the compiled
 * classes in the tests (OutboundBytecodeScanTest) fails the build if anything outside this class
 * sends to the server, apart from the resource pack answers of the pack cache.
 *
 * There are three exceptions. {@link #latencyProbe()} is not a message or command but vanilla's own
 * ping request, which nobody else sees and which the server answers without acting on it. It goes
 * out on a timer because a ping has no other way to be measured, and at most once every
 * {@link #PROBE_FLOOR_MS} ms, enforced here so no caller can send more. {@link #quickJoinSkyblock()}
 * is Quick Join's /skyblock after joining Hypixel, which the player switched on for exactly that.
 * It can only ever be that command, at most once every {@link #QUICK_JOIN_FLOOR_MS} ms. And
 * {@link Cause#PARTY_CHAT_REQUEST} is a party chat line answering a party member's "!tps", sent only
 * when the player switched on Auto Answer, at most once every two seconds.
 */
public final class Outbound {
    /** What the player did that sends the command. */
    public enum Cause {
        /** Pressed Enter on a line typed into the chat box. */
        CHAT_INPUT,
        /** Pressed a key, such as Y on a party invite. */
        KEY_PRESS,
        /** Clicked a button in one of the mod's own windows. */
        BUTTON,
        /** Released or clicked a command wheel segment. */
        WHEEL,
        /** Clicked the mod's drawing of a slot in an open menu, such as a card in the Auction House. */
        MENU_CLICK,
        /**
         * Nothing: a party member asked for a party chat line ("!tps") and the player switched on
         * Auto Answer. Off by default, only for commands that post in party chat,
         * at most once every two seconds (PartyCommandsFeature).
         */
        PARTY_CHAT_REQUEST,
        /** Clicked one of the player's own inventory buttons. */
        INVENTORY_BUTTON,
        /**
         * Clicked a line in the chat opened over a menu (Chat in Menus): what a click on that line
         * sends in the chat screen.
         */
        CHAT_CLICK
    }

    /** The same command again this soon is taken as a double input and dropped. */
    private static final long REPEAT_MS = 500L;

    private static String lastCommand = null;
    private static long lastSentAtMs = 0L;

    /** The least time between two latency probes, whoever asks. */
    public static final long PROBE_FLOOR_MS = 5_000L;
    private static long lastProbeAtMs = Long.MIN_VALUE / 2;

    /**
     * The same slot clicked again this soon is one press that arrived twice - some input mods on
     * macOS deliver events twice - and is dropped. Far below how fast anyone clicks on purpose.
     */
    private static final long SAME_CLICK_MS = 60L;

    private static int lastClickContainer = -1;
    private static int lastClickSlot = -1;
    private static long lastClickAtMs = 0L;

    /** The least time between two Quick Join commands, however often Hypixel is joined. */
    public static final long QUICK_JOIN_FLOOR_MS = 30_000L;
    private static long lastQuickJoinAtMs = Long.MIN_VALUE / 2;

    /**
     * What Hypixel puts on an NPC dialog's choices in chat ("Select an option: [Yes] [No]"): not a
     * command but a click action of its own, which the client hands back to the server as it is.
     */
    public static final Identifier DIALOGUE_RESPONSE = Identifier.fromNamespaceAndPath("skyblock", "dialogue_response");

    private static ClickEvent.Custom lastDialogueResponse = null;
    private static long lastDialogueResponseAtMs = 0L;

    /** The least time between two party chat answers, however many requests come in. */
    public static final long PARTY_ANSWER_FLOOR_MS = 2_000L;
    private static long lastPartyAnswerAtMs = Long.MIN_VALUE / 2;

    private Outbound() {}

    /**
     * Sends a command, without its leading slash, for an action the player just took. Returns
     * whether it went out. Characters chat does not allow - formatting codes, control characters -
     * are removed first, so a hand-edited config cannot slip them in.
     */
    public static boolean command(String command, Cause cause) {
        return command(command, cause, false);
    }

    /**
     * Sends a command a chat line's click action carries, for a click on that line or a key on its
     * prompt. The server wrote it, so it goes the way vanilla sends a clicked command: checked first,
     * and one that would be signed with the player's chat key, doesn't parse or needs permissions
     * is only sent once the player confirms it in vanilla's window.
     */
    public static boolean clickAction(String command, Cause cause) {
        if (cause != Cause.CHAT_CLICK && cause != Cause.KEY_PRESS) return false;
        return command(command, cause, true);
    }

    /** True while {@link #clickAction} hands a command to vanilla; see ClientPacketListenerKeepScreenMixin. */
    private static boolean sendingClickAction = false;

    public static boolean sendingClickAction() {
        return sendingClickAction;
    }

    private static boolean command(String command, Cause cause, boolean fromServer) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null || command == null) return false;
        String cleaned = StringUtil.filterText(command).trim();
        if (cleaned.isEmpty()) return false;

        long now = System.currentTimeMillis();
        // An answer to a party member is only ever a party chat line, and no caller can send more
        // than one every PARTY_ANSWER_FLOOR_MS.
        if (cause == Cause.PARTY_CHAT_REQUEST) {
            if (!cleaned.startsWith("pc ")) return false;
            if (now - lastPartyAnswerAtMs < PARTY_ANSWER_FLOOR_MS) return false;
        }
        if (cleaned.equals(lastCommand) && now - lastSentAtMs < REPEAT_MS) return false;
        if (cause == Cause.PARTY_CHAT_REQUEST) lastPartyAnswerAtMs = now;
        lastCommand = cleaned;
        lastSentAtMs = now;

        AlpakaAddons.LOGGER.debug("Sending /{} ({})", cleaned, cause);
        if (fromServer) {
            sendingClickAction = true;
            try {
                mc.player.connection.sendUnattendedCommand(cleaned, mc.gui.screen());
            } finally {
                sendingClickAction = false;
            }
        } else {
            mc.player.connection.sendCommand(cleaned);
        }
        return true;
    }

    /**
     * Sends a chat message the player typed and sent with Enter, for the chat opened over a menu
     * (Chat in Menus); the chat screen itself sends through vanilla. Returns whether it went out.
     */
    public static boolean chat(String message, Cause cause) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null || message == null) return false;
        if (cause != Cause.CHAT_INPUT) return false;
        String cleaned = StringUtil.filterText(message).trim();
        if (cleaned.isEmpty()) return false;
        AlpakaAddons.LOGGER.debug("Sending a chat message ({})", cause);
        mc.player.connection.sendChat(cleaned);
        return true;
    }

    /**
     * Answers an NPC dialog with one of the choices Hypixel offered in chat, for a key the player
     * just pressed on the prompt that shows those choices (ChatPromptsFeature), or a click on that
     * choice in the chat opened over a menu. Returns whether it went out.
     *
     * It is the packet vanilla sends when that choice is clicked in chat - the click action's own
     * id and payload, untouched - and one per press. Only for {@link #DIALOGUE_RESPONSE}: no other
     * click action a server may define goes out through here.
     */
    public static boolean dialogueResponse(ClickEvent.Custom choice, Cause cause) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null || choice == null) return false;
        if (cause != Cause.KEY_PRESS && cause != Cause.CHAT_CLICK) return false;
        if (!DIALOGUE_RESPONSE.equals(choice.id())) return false;

        long now = System.currentTimeMillis();
        if (choice.equals(lastDialogueResponse) && now - lastDialogueResponseAtMs < REPEAT_MS) return false;
        lastDialogueResponse = choice;
        lastDialogueResponseAtMs = now;

        AlpakaAddons.LOGGER.debug("Answering an NPC dialog ({})", cause);
        mc.player.connection.send(new ServerboundCustomClickActionPacket(choice.id(), choice.payload()));
        return true;
    }

    /**
     * Sends one ping request, the packet vanilla's F3 network chart sends every tick, for the
     * Performance HUD's ping. Returns whether it went out; a call within {@link #PROBE_FLOOR_MS} of
     * the last one is dropped.
     */
    public static boolean latencyProbe() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return false;
        long now = Util.getMillis();
        if (now - lastProbeAtMs < PROBE_FLOOR_MS) return false;
        lastProbeAtMs = now;
        mc.player.connection.send(new ServerboundPingRequestPacket(now));
        return true;
    }

    /**
     * Clicks a slot of the open menu, for a mouse click the player just made on the mod's own
     * drawing of that slot. Returns whether the click went out.
     *
     * It is exactly the click vanilla sends when that slot itself is clicked - the same call, the
     * same container, slot, button and kind - and one per press: a left or right click, or a shift
     * click. Never a drag, a double-click collect, a number-key swap or a drop, and never for a menu
     * that is no longer the open one. The market screens only change how a menu looks; what reaches
     * Hypixel is what the vanilla chest would have sent for the same click.
     *
     * A key press may stand in for the mouse on a button the screen shows with that key on it (1 on
     * Buy Instantly, say): then it is one plain left click on that slot, once per press, never a
     * shift click.
     */
    public static boolean menuClick(AbstractContainerMenu menu, int slotIndex, int button, ContainerInput input, Cause cause) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.gameMode == null || menu == null) return false;
        if (cause != Cause.MENU_CLICK && cause != Cause.KEY_PRESS) return false;
        if (cause == Cause.KEY_PRESS && (button != 0 || input != ContainerInput.PICKUP)) return false;
        if (player.containerMenu != menu) return false;
        if (slotIndex < 0 || slotIndex >= menu.slots.size()) return false;
        if (button != 0 && button != 1) return false;
        if (input != ContainerInput.PICKUP && input != ContainerInput.QUICK_MOVE) return false;

        long now = System.currentTimeMillis();
        if (menu.containerId == lastClickContainer && slotIndex == lastClickSlot && now - lastClickAtMs < SAME_CLICK_MS) {
            return false;
        }
        lastClickContainer = menu.containerId;
        lastClickSlot = slotIndex;
        lastClickAtMs = now;

        AlpakaAddons.LOGGER.debug("Clicking slot {} of menu {} ({} {}, {})", slotIndex, menu.containerId, input, button, cause);
        mc.gameMode.handleContainerInput(menu.containerId, slotIndex, button, input, player);
        return true;
    }

    /**
     * Sends /skyblock for Quick Join, once Hypixel has been joined. Returns whether it went out; a
     * call within {@link #QUICK_JOIN_FLOOR_MS} of the last one is dropped.
     */
    public static boolean quickJoinSkyblock() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.connection == null) return false;
        long now = Util.getMillis();
        if (now - lastQuickJoinAtMs < QUICK_JOIN_FLOOR_MS) return false;
        lastQuickJoinAtMs = now;
        AlpakaAddons.LOGGER.debug("Sending /skyblock (Quick Join)");
        mc.player.connection.sendCommand("skyblock");
        return true;
    }
}
