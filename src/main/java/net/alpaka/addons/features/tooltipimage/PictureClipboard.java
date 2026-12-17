package net.alpaka.addons.features.tooltipimage;

import net.alpaka.addons.AlpakaAddons;
import org.lwjgl.PointerBuffer;
import org.lwjgl.sdl.SDLClipboard;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDL_ClipboardCleanupCallback;
import org.lwjgl.sdl.SDL_ClipboardDataCallback;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * Puts a PNG on the system clipboard through SDL 3, which the game's window runs on since 26.3.
 *
 * {@code SDL_SetClipboardData} offers data under MIME types and hands it over when another program
 * asks. What SDL does with {@code image/png} (SDL 3.4, the version the game ships):
 * <ul>
 *   <li>macOS: a pasteboard item of type {@code public.png}, whose bytes SDL fetches from us when
 *       Discord or Finder pastes. A paste waits for the game's next frame.</li>
 *   <li>Windows: the bytes at once, under the registered clipboard format "PNG" that browsers and
 *       Discord read.</li>
 *   <li>Linux: the {@code image/png} target of the X11 CLIPBOARD selection or a Wayland data
 *       offer, served on request like on the Mac.</li>
 * </ul>
 * On macOS and Linux the picture therefore stays on the clipboard only while the game runs, like
 * anything a program copies lazily. AWT's clipboard, the usual Java way, is no use here: it needs
 * AWT's own event thread, which on a Mac fights the game's window for the main thread.
 *
 * Each offer is one native block: the PNG's length followed by its bytes, its address the userdata
 * SDL passes back. The two callbacks only read that block and free it when SDL drops the data (the
 * next copy, in the game or by this). They are made once and kept for the whole session, because
 * SDL may call them at any later frame.
 */
final class PictureClipboard {
    private PictureClipboard() {}

    private static final String MIME = "image/png";

    private static SDL_ClipboardDataCallback provide;
    private static SDL_ClipboardCleanupCallback cleanup;

    /**
     * Offers the PNG. Only on the game's main thread, where SDL's clipboard lives. False when SDL
     * would not take it; the reason is in the log.
     */
    static boolean offer(byte[] png) {
        try {
            ensureCallbacks();
            long block = MemoryUtil.nmemAlloc(Long.BYTES + (long) png.length);
            if (block == 0L) return false;
            MemoryUtil.memPutLong(block, png.length);
            MemoryUtil.memByteBuffer(block + Long.BYTES, png.length).put(png);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer types = stack.mallocPointer(1);
                types.put(0, stack.UTF8(MIME));
                // From here SDL owns the block: on failure it is freed with the next clipboard change.
                if (SDLClipboard.SDL_SetClipboardData(provide, cleanup, block, types)) return true;
                AlpakaAddons.LOGGER.warn("Tooltip & Menu Images: the clipboard did not take the picture: {}", SDLError.SDL_GetError());
                return false;
            }
        } catch (Throwable t) {
            // An SDL without clipboard data (or no SDL at all) must not cost the saved file.
            AlpakaAddons.LOGGER.warn("Tooltip & Menu Images: could not use the clipboard", t);
            return false;
        }
    }

    private static void ensureCallbacks() {
        if (provide != null) return;
        provide = SDL_ClipboardDataCallback.create((userdata, mimeType, size) -> {
            if (userdata == 0L || !MIME.equals(MemoryUtil.memUTF8Safe(mimeType))) {
                MemoryUtil.memPutAddress(size, 0L);
                return 0L;
            }
            MemoryUtil.memPutAddress(size, MemoryUtil.memGetLong(userdata));
            return userdata + Long.BYTES;
        });
        cleanup = SDL_ClipboardCleanupCallback.create(MemoryUtil::nmemFree);
    }
}
