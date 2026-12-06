package net.alpaka.addons.features.market;

import net.alpaka.addons.features.wheel.WheelMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Small symbols for buttons and lists in the mod's windows: close, search, sort, a link and the like.
 *
 * Drawn as smooth shapes rather than textures, like the config menu's chevrons, so they stay sharp
 * at every GUI scale and take any color. Each icon is laid out on a 16 by 16 grid and scaled to the
 * size it is drawn at.
 */
public final class MarketIcons {
    private MarketIcons() {}

    public enum Glyph {
        CLOCK, SEARCH, SORT, CLASSIC, CLOSE, BOX, PROMPT, LINK
    }

    /** Draws the glyph in a square of {@code size} GUI pixels whose top-left corner is at x, y. */
    public static void draw(GuiGraphicsExtractor graphics, Glyph glyph, float x, float y, float size, int color) {
        int scale = Minecraft.getInstance() == null ? 2 : (int) Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
        WheelMesh mesh = new WheelMesh(1.0f / scale);
        Pen pen = new Pen(mesh, x, y, size / 16f);
        switch (glyph) {
            case CLOCK -> clock(pen, color);
            case SEARCH -> magnifier(pen, color);
            case SORT -> sortBars(pen, color);
            case CLASSIC -> grid(pen, color);
            case CLOSE -> cross(pen, color);
            case BOX -> box(pen, color);
            case PROMPT -> chevron(pen, color);
            case LINK -> externalLink(pen, color);
        }
        mesh.submit(graphics);
    }

    // ---- Small symbols --------------------------------------------------------------------------

    private static void clock(Pen p, int color) {
        p.ring(8f, 8f, 5.4f, 6.8f, color);
        p.line(8f, 8f, 8f, 4.4f, 1.3f, color);
        p.line(8f, 8f, 10.6f, 9.6f, 1.3f, color);
    }

    private static void magnifier(Pen p, int color) {
        p.ring(6.8f, 6.8f, 3.5f, 5.0f, color);
        // The handle with round ends: cut square, it made the small glass look blocky.
        p.line(10.6f, 10.6f, 13.9f, 13.9f, 2.2f, color);
        p.disc(13.9f, 13.9f, 1.1f, color);
    }

    private static void sortBars(Pen p, int color) {
        p.poly(color, 2f, 3f, 14f, 3f, 14f, 4.8f, 2f, 4.8f);
        p.poly(color, 2f, 7.1f, 10.5f, 7.1f, 10.5f, 8.9f, 2f, 8.9f);
        p.poly(color, 2f, 11.2f, 7f, 11.2f, 7f, 13f, 2f, 13f);
    }

    private static void grid(Pen p, int color) {
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                float x = 2f + c * 4.4f;
                float y = 2f + r * 4.4f;
                p.poly(color, x, y, x + 3.4f, y, x + 3.4f, y + 3.4f, x, y + 3.4f);
            }
        }
    }

    private static void cross(Pen p, int color) {
        p.line(3.5f, 3.5f, 12.5f, 12.5f, 1.8f, color);
        p.line(12.5f, 3.5f, 3.5f, 12.5f, 1.8f, color);
    }

    /** "Opens elsewhere", as browsers and sites draw it: a box open at its top right, an arrow leaving it there. */
    private static void externalLink(Pen p, int color) {
        float w = 1.6f;
        float h = w / 2;
        // The box, each side a little longer so the corners close.
        p.line(3f, 4.5f - h, 3f, 13f + h, w, color);
        p.line(3f - h, 13f, 11.5f + h, 13f, w, color);
        p.line(11.5f, 13f + h, 11.5f, 9f, w, color);
        p.line(3f - h, 4.5f, 7.5f, 4.5f, w, color);
        // The arrow, out of the box's middle through the gap.
        p.line(7f, 9.5f, 12.2f, 4.3f, w, color);
        p.poly(color, 14f, 2f, 14f, 7.6f, 8.4f, 2f);
    }

    private static void chevron(Pen p, int color) {
        p.line(5f, 3.5f, 11f, 8f, 1.8f, color);
        p.line(11f, 8f, 5f, 12.5f, 1.8f, color);
    }

    private static void box(Pen p, int color) {
        p.poly(shade(color, 1.1f), 2f, 4f, 14f, 4f, 14f, 7f, 2f, 7f);
        p.poly(shade(color, 0.75f), 3f, 7f, 13f, 7f, 13f, 14.5f, 3f, 14.5f);
        p.poly(color, 6.5f, 8.5f, 9.5f, 8.5f, 9.5f, 10f, 6.5f, 10f);
    }

    // ---- Helpers --------------------------------------------------------------------------------

    /** The color with its red, green and blue scaled; above 1 it brightens. */
    public static int shade(int color, float factor) {
        int a = color >>> 24;
        int r = Math.min(255, Math.round(((color >> 16) & 0xFF) * factor));
        int g = Math.min(255, Math.round(((color >> 8) & 0xFF) * factor));
        int b = Math.min(255, Math.round((color & 0xFF) * factor));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** The color at a share of its alpha. */
    public static int fade(int color, float alpha) {
        int a = Math.round((color >>> 24) * Math.max(0f, Math.min(1f, alpha)));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    /** Draws on the 16 by 16 grid into the mesh, scaled and moved. */
    private static final class Pen {
        final WheelMesh mesh;
        final float x0;
        final float y0;
        final float s;

        Pen(WheelMesh mesh, float x0, float y0, float s) {
            this.mesh = mesh;
            this.x0 = x0;
            this.y0 = y0;
            this.s = s;
        }

        float x(float gx) {
            return x0 + gx * s;
        }

        float y(float gy) {
            return y0 + gy * s;
        }

        void poly(int color, float... points) {
            float[] out = new float[points.length];
            for (int i = 0; i < points.length; i += 2) {
                out[i] = x(points[i]);
                out[i + 1] = y(points[i + 1]);
            }
            mesh.convexPolygon(out, color);
        }

        /** A straight stroke of the given width, as a feathered quad. */
        void line(float xa, float ya, float xb, float yb, float width, int color) {
            float dx = xb - xa;
            float dy = yb - ya;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len == 0) return;
            float nx = -dy / len * width / 2;
            float ny = dx / len * width / 2;
            poly(color, xa + nx, ya + ny, xb + nx, yb + ny, xb - nx, yb - ny, xa - nx, ya - ny);
        }

        void disc(float cx, float cy, float r, int color) {
            mesh.disc(x(cx), y(cy), r * s, color);
        }

        void ring(float cx, float cy, float rIn, float rOut, int color) {
            if (rOut <= 0) return;
            mesh.ring(x(cx), y(cy), rIn * s, rOut * s, color);
        }
    }
}
