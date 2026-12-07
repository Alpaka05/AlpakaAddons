package net.alpaka.addons.features.market;

import net.alpaka.addons.features.wheel.WheelMesh;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** Test-only bridge exposing package-private market methods to the performance benchmark suite. */
public final class MarketPerfBridge {
    private static final MethodHandle PEN_CTOR;
    private static final MethodHandle CROSS_METHOD;
    private static final MethodHandle PERSON_METHOD;

    static {
        try {
            Class<?> penClass = Class.forName("net.alpaka.addons.features.market.MarketIcons$Pen");
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(MarketIcons.class, MethodHandles.lookup());
            PEN_CTOR = lookup.findConstructor(penClass,
                    MethodType.methodType(void.class, WheelMesh.class, float.class, float.class, float.class, float.class))
                    .asType(MethodType.methodType(Object.class, WheelMesh.class, float.class, float.class, float.class, float.class));
            CROSS_METHOD = lookup.findStatic(MarketIcons.class, "cross",
                    MethodType.methodType(void.class, penClass, int.class))
                    .asType(MethodType.methodType(void.class, Object.class, int.class));
            PERSON_METHOD = lookup.findStatic(MarketIcons.class, "person",
                    MethodType.methodType(void.class, penClass, int.class))
                    .asType(MethodType.methodType(void.class, Object.class, int.class));
        } catch (Throwable t) {
            throw new ExceptionInInitializerError(t);
        }
    }

    private MarketPerfBridge() {}

    public static List<PriceHistory.Point> parseAuction(String json) {
        return PriceHistory.parseAuction(json);
    }

    /** Runs the exact production MarketIcons.Glyph.CLOSE geometry path (Pen + cross into a fresh WheelMesh). */
    public static WheelMesh buildProductionCloseGlyph(float scale, int color) {
        try {
            WheelMesh mesh = new WheelMesh(1.0f / scale);
            Object pen = PEN_CTOR.invokeExact(mesh, 0f, 0f, 1f, 0f);
            CROSS_METHOD.invokeExact(pen, color);
            return mesh;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }

    /** Runs the exact production MarketIcons.Glyph.PERSON geometry path (Pen + person into a fresh WheelMesh). */
    public static WheelMesh buildProductionPersonGlyph(float scale, float size, int color) {
        try {
            WheelMesh mesh = new WheelMesh(1.0f / scale);
            Object pen = PEN_CTOR.invokeExact(mesh, 0f, 0f, size / 16f, 0f);
            PERSON_METHOD.invokeExact(pen, color);
            return mesh;
        } catch (Throwable t) {
            throw new RuntimeException(t);
        }
    }
}
