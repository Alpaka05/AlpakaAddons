package net.alpaka.addons.features.breakreminder;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.sdl.SDLKeyboard;
import org.lwjgl.sdl.SDLMouse;

import java.nio.ByteBuffer;

/**
 * Whether the player did anything since the last tick: pressed or let go of a key or a mouse
 * button, looked around, moved the cursor in a menu, scrolled through the hotbar, or walked.
 *
 * Read off the game's and SDL's state once per tick rather than hooked into the input handlers:
 * idle is measured in minutes, so a tick's resolution is plenty, and nothing in the input path has
 * to change for it.
 *
 * Only what the player does counts, never what the server does to them. Hypixel moving an idle
 * player to Limbo brings a new world, a new player turned some other way and a loading screen
 * that centres the cursor; none of that may end their break. So keys and buttons count by their
 * physical state, which only the player changes; the view counts only while it is the same
 * player; and the cursor only while the same menu stays open. Changes count, not keys held down -
 * a toggled sneak or sprint holds its key "down" for as long as the player likes - with one
 * exception: walking, mining or attacking while it moves the player. Holding a key to farm a row is
 * playing.
 *
 * Nothing counts while the game's window is in the background.
 */
final class InputActivity {

    private boolean primed;
    private int keyboard;
    private int buttons;
    private Screen screen;
    private boolean grabbed;
    private double cursorX;
    private double cursorY;
    private LocalPlayer player;
    private float yaw;
    private float pitch;
    private int slot;
    private double playerX;
    private double playerZ;

    /** Whether there was input since the last call. Call once per client tick. */
    boolean poll(Minecraft mc) {
        if (!mc.isWindowActive()) {
            // Everything is read afresh on return; the click that brings the window back is
            // noticed by the window having the focus again, below.
            primed = false;
            return false;
        }
        boolean input = false;

        int keys = keyboardHash();
        if (keys != keyboard) input = true;
        keyboard = keys;

        int mouse = SDLMouse.SDL_GetMouseState(null, null);
        if (mouse != buttons) input = true;
        buttons = mouse;

        // Opening or closing a menu, the server's loading screen included, moves the cursor to the
        // middle; only movement within one menu, or within the view, is the player's.
        Screen open = mc.gui.screen();
        boolean nowGrabbed = mc.mouseHandler.isMouseGrabbed();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (open == screen && nowGrabbed == grabbed && open != null && (x != cursorX || y != cursorY)) input = true;
        screen = open;
        grabbed = nowGrabbed;
        cursorX = x;
        cursorY = y;

        LocalPlayer current = mc.player;
        if (current != null && current == player) {
            if (current.getYRot() != yaw || current.getXRot() != pitch) input = true;
            if (current.getInventory().getSelectedSlot() != slot) input = true;
            boolean moved = current.getX() != playerX || current.getZ() != playerZ;
            if (moved && open == null && holdsPlayKey(mc.options)) input = true;
        }
        // A new world's player is a new start: how it faces is the server's doing.
        player = current;
        if (current != null) {
            yaw = current.getYRot();
            pitch = current.getXRot();
            slot = current.getInventory().getSelectedSlot();
            playerX = current.getX();
            playerZ = current.getZ();
        }

        if (!primed) {
            // The first reading, or the first since the window came back: there is nothing to
            // compare with, but coming back to the window is the player's doing.
            primed = true;
            return true;
        }
        return input;
    }

    /** Forgets everything, as after a disconnect; the next call only reads. */
    void reset() {
        primed = false;
        player = null;
        screen = null;
    }

    /** Walking, jumping, attacking or using: keys whose holding is the play itself. */
    private static boolean holdsPlayKey(Options options) {
        return down(options.keyUp) || down(options.keyDown) || down(options.keyLeft) || down(options.keyRight)
                || down(options.keyJump) || down(options.keyAttack) || down(options.keyUse);
    }

    private static boolean down(KeyMapping mapping) {
        return mapping != null && mapping.isDown();
    }

    /**
     * A fingerprint of which keys are down. Any press or release changes it; a key held down does
     * not. SDL keeps the state in an array of a few hundred bytes, so this is a short loop.
     */
    private static int keyboardHash() {
        ByteBuffer state = SDLKeyboard.SDL_GetKeyboardState();
        if (state == null) return 0;
        int hash = 1;
        for (int i = state.position(), end = state.limit(); i < end; i++) {
            if (state.get(i) != 0) hash = 31 * hash + i;
        }
        return hash;
    }
}
