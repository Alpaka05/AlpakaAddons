package net.alpaka.addons.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the blurred panels out of Gnetum's HUD cache.
 *
 * Gnetum draws the HUD into a framebuffer of its own every few frames and blits that over the
 * world in between. While it draws, its framebuffer stands in for the game's main target, so a
 * blur panel drawn there copied Gnetum's empty buffer instead of the world: the chat went black,
 * and the inventory HUD flickered as its cached and uncached frames took turns.
 *
 * Gnetum has an answer for elements that cannot be cached - it already turns caching off by itself
 * for elements with a blend it cannot reproduce - and an element with caching off is drawn in the
 * frame's own GUI pass, where the blur works. A panel asks for that here. A HUD the player forced
 * into the cache in Gnetum's settings stays cached; its panel then draws without blur.
 *
 * Gnetum is not a dependency: its class is only looked up, by name, when the mod is installed.
 */
public final class GnetumCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("AlpakaAddons/Gnetum");
    private static final String REASON = "AlpakaAddons blur panel samples the world behind it";

    /** Weakly held: Gnetum drops its deferred elements when it has to catch up. */
    private static final Set<GuiElementRenderState> DEFERRED_UNDERLAY =
            Collections.newSetFromMap(new WeakHashMap<>());

    private static boolean resolved;
    private static MethodHandle rendering;
    private static MethodHandle uncached;
    private static MethodHandle forceCached;
    private static MethodHandle disable;

    private GnetumCompat() {}

    /**
     * Called as a blur panel is submitted: if Gnetum is drawing a cached HUD element right now,
     * that element is taken out of the cache, so this and every later panel of it reach the
     * frame's own GUI pass.
     */
    public static void keepOutOfCache() {
        keepOutOfCache(REASON);
    }

    /**
     * As {@link #keepOutOfCache()}, for any HUD element that has to be drawn in the frame's own pass.
     *
     * @return false if the element stays cached, because the player forced it into the cache: the HUD
     *         then comes past it only every few frames
     */
    public static boolean keepOutOfCache(String reason) {
        if (!resolve()) return true;
        try {
            if (!(boolean) rendering.invokeExact()) return true;
            if ((boolean) uncached.invokeExact()) return true;
            if ((boolean) forceCached.invokeExact()) return false;
            disable.invokeExact(reason);
        } catch (Throwable e) {
            LOGGER.warn("Could not take a HUD element out of Gnetum's HUD cache", e);
            rendering = null;
        }
        return true;
    }

    /**
     * Whether Gnetum is drawing a cached HUD element right now, into its own framebuffer: what is
     * submitted lands in its HUD image, which is drawn over the HUD elements it does not cache.
     */
    public static boolean isCaching() {
        if (!resolve()) return false;
        try {
            return (boolean) rendering.invokeExact() && !(boolean) uncached.invokeExact();
        } catch (Throwable e) {
            LOGGER.warn("Could not ask Gnetum whether it caches the current HUD element", e);
            rendering = null;
            return false;
        }
    }

    /**
     * Whether Gnetum is drawing a HUD element it does not cache right now: it holds back what the
     * element submits and adds it to the frame's own render state once its own pass is done.
     */
    public static boolean isDeferring() {
        if (!resolve()) return false;
        try {
            return (boolean) rendering.invokeExact() && (boolean) uncached.invokeExact();
        } catch (Throwable e) {
            LOGGER.warn("Could not ask Gnetum whether it caches the current HUD element", e);
            rendering = null;
            return false;
        }
    }

    /**
     * Hands an element meant for the layer under the HUD through Gnetum's deferral. Gnetum only
     * holds back what goes through {@code GuiRenderState.addGuiElement}; an element put straight
     * into the layer would stay in Gnetum's own pass, drawn into its cleared framebuffer without
     * the world to blur. So the element is submitted as a plain one and remembered here, and when
     * Gnetum adds it to the frame's render state, the render state's mixin moves it into the layer
     * ({@link #takeUnderlay}).
     */
    public static void deferUnderlay(GuiElementRenderState state) {
        DEFERRED_UNDERLAY.add(state);
        mayHoldUnderlay = true;
    }

    /**
     * False only while nothing was deferred since the set last emptied. {@link #takeUnderlay} runs
     * for every GUI element of every frame, and without Gnetum nothing is ever deferred; a plain
     * field read there is cheaper than asking the weak set, which polls its reference queue first.
     */
    private static boolean mayHoldUnderlay;

    /** Whether this element, now added outside Gnetum's pass, was deferred for the layer under the HUD. */
    public static boolean takeUnderlay(GuiElementRenderState state) {
        if (!mayHoldUnderlay) return false;
        if (DEFERRED_UNDERLAY.isEmpty()) {
            mayHoldUnderlay = false;
            return false;
        }
        return !isDeferring() && DEFERRED_UNDERLAY.remove(state);
    }

    private static boolean resolve() {
        if (resolved) return rendering != null;
        resolved = true;
        if (!FabricLoader.getInstance().isModLoaded("gnetum")) return false;
        try {
            Class<?> gnetum = Class.forName("me.decce.gnetum.Gnetum");
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            MethodType bool = MethodType.methodType(boolean.class);
            rendering = lookup.findStaticGetter(gnetum, "rendering", boolean.class);
            uncached = lookup.findStatic(gnetum, "isCurrentElementUncached", bool);
            forceCached = lookup.findStatic(gnetum, "isCurrentElementForceCached", bool);
            disable = lookup.findStatic(gnetum, "disableCachingForCurrentElement",
                    MethodType.methodType(void.class, String.class));
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.warn("Gnetum is installed but its API was not found; blur panels may stay cached", e);
            rendering = null;
            return false;
        }
    }
}
