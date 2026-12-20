package net.alpaka.addons.compat;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells Iris which shader pack program draws the mod's own world pipelines.
 *
 * With a shader pack on, Iris swaps the shader of every pipeline drawn in the world for one of
 * the pack's programs. It knows vanilla's pipelines; one it does not know gets no fitting program,
 * and the see-through boxes and outlines of Door Highlight, Waypoints and the Block Overlay drew
 * nothing. Iris's API assigns a program to such a pipeline, the same one vanilla's counterpart
 * gets: "BASIC" for colored quads, "LINES" for lines. The pipeline keeps its own depth test, so
 * the boxes still show through walls.
 *
 * Iris is not a dependency: its API is only looked up, by name, when the mod is installed.
 */
public final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("AlpakaAddons/Iris");

    private static boolean resolved;
    private static MethodHandle getInstance;
    private static MethodHandle assignPipeline;
    private static Class<?> programType;

    private IrisCompat() {}

    /** Has Iris draw {@code pipeline} with the shader pack's {@code program} (an {@code IrisProgram} name). */
    public static void assignPipeline(RenderPipeline pipeline, String program) {
        if (!resolve()) return;
        try {
            Object api = getInstance.invoke();
            assignPipeline.invoke(api, pipeline, programConstant(program));
        } catch (Throwable e) {
            LOGGER.warn("Could not assign pipeline {} to Iris program {}", pipeline.getLocation(), program, e);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object programConstant(String name) {
        return Enum.valueOf((Class) programType, name);
    }

    private static boolean resolve() {
        if (resolved) return assignPipeline != null;
        resolved = true;
        if (!FabricLoader.getInstance().isModLoaded("iris")) return false;
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            getInstance = lookup.findStatic(api, "getInstance", MethodType.methodType(api));
            assignPipeline = lookup.findVirtual(api, "assignPipeline",
                    MethodType.methodType(void.class, RenderPipeline.class, program));
            programType = program;
            return true;
        } catch (Throwable e) {
            // An Iris without this API (older than its RenderPipeline support): the boxes stay as they were.
            LOGGER.warn("Iris is installed, but its pipeline API was not found; see-through boxes may not show with shaders", e);
            getInstance = null;
            assignPipeline = null;
            return false;
        }
    }
}
