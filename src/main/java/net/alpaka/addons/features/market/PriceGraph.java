package net.alpaka.addons.features.market;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.wheel.WheelMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The price history of one item: two lines over the chosen range - the Bazaar's buy and sell price,
 * or the Auction House's average and lowest sale - with the space between them shaded. Above the
 * plot the latest of each line and how the first moved over the range, or with the mouse on the
 * plot the figures of the moment under it; below it the range to pick and the source.
 *
 * The data is SkyCofl's ({@link PriceHistory}); the panel names them as the source and links to the
 * item's page on their site, as their API asks.
 */
public final class PriceGraph {
    private PriceGraph() {}

    /** Where the panel's controls are, for the screen to click. */
    public interface Clicks {
        void add(int x, int y, int w, int h, Runnable action, String tip);
    }

    private static final int BUY = 0xFFFFB347;
    private static final int SELL = 0xFF5CE1F0;
    private static final int LOWEST = 0xFF5BE38A;
    private static final int UP = 0xFF5BE38A;
    private static final int DOWN = 0xFFFF6B6B;

    // ---- Layout, in GUI pixels, from the top of the panel ---------------------------------------

    /** The two figures above the plot: a label line and a value line in the larger title size. */
    private static final int STATS_H = 27;
    /** The range picker and the source under the plot. */
    private static final int FOOTER_H = 15;
    /** The dates under the plot. */
    private static final int AXIS_H = 11;
    private static final int GAP = 8;

    /**
     * At most this many points per line, and no more than one per two pixels of plot; longer
     * histories are averaged down. More would only draw the minute-by-minute noise of the Bazaar as
     * a solid zigzag, and the Auction House's few sales an hour read better a little smoothed.
     */
    private static final int MAX_POINTS = 160;
    private static final int MAX_AUCTION_POINTS = 48;

    /**
     * Whether the panel is shown: switched on in the config. Without Network Features it stays, and
     * says how to turn them on rather than leaving a gap.
     */
    public static boolean enabled() {
        return AlpakaConfig.instance.marketPriceHistoryEnabled;
    }

    /** The panel, straight on the window it is in: no card of its own. */
    public static void draw(GuiGraphicsExtractor graphics, Font font, MarketKind kind, ItemTags.Tag tag,
                            int x, int y, int w, int h, int mx, int my, Clicks clicks) {
        boolean bazaar = kind == MarketKind.BAZAAR;
        Series series = new Series(bazaar ? "Buy" : "Average", MarketInk.ink(BUY),
                bazaar ? "Sell" : "Lowest", bazaar ? MarketInk.ink(SELL) : MarketInk.ink(LOWEST));
        PriceHistory.Range range = PriceHistory.Range.of(AlpakaConfig.instance.marketPriceHistoryRange);

        int plotTop = y + STATS_H + GAP;
        int footerY = y + h - FOOTER_H;
        int bodyH = footerY - GAP - plotTop;
        if (!AlpakaConfig.instance.allowApiCalls) {
            message(graphics, font, "Turn on Network Features (General › Main) to see prices from SkyCofl.", x, y, w, h);
            return;
        }
        if (tag.tag() == null) {
            if (tag.lookup() == ItemTags.Lookup.LOADING) loading(graphics, x, plotTop, w, bodyH);
            else message(graphics, font, "SkyCofl has no price history for this item.", x, y, w, h);
            return;
        }

        footer(graphics, font, tag.tag(), range, x, footerY, w, mx, my, clicks);
        PriceHistory.Result result = PriceHistory.get(kind, tag.tag(), range);
        if (result.points().isEmpty()) {
            stats(graphics, font, series, null, null, range, x, y, w);
            switch (result.state()) {
                case LOADING -> loading(graphics, x, plotTop, w, bodyH);
                case EMPTY -> message(graphics, font, "No trades in this time.", x, plotTop, w, bodyH);
                default -> {
                    message(graphics, font, "Couldn't reach SkyCofl. Click to try again.", x, plotTop, w, bodyH);
                    clicks.add(x, plotTop, w, bodyH, () -> PriceHistory.retry(kind, tag.tag(), range), null);
                }
            }
            return;
        }
        int labelW = GuiFont.width(font, "000.0M") + 6;
        int perPixel = Math.max(24, (w - labelW) / 2);
        int max = Math.min(bazaar ? MAX_POINTS : MAX_AUCTION_POINTS, perPixel);
        List<PriceHistory.Point> points = downsampled(result.points(), max, !bazaar);
        PriceHistory.Point hovered = chart(graphics, font, range, series, points, x, plotTop, w, bodyH, mx, my);
        stats(graphics, font, series, points, hovered, range, x, y, w);
    }

    /** The colors and names of the two lines. */
    private record Series(String firstName, int firstColor, String secondName, int secondColor) {}

    /** Opens the item's page on SkyCofl's site, after asking, as every link out of the game does. */
    private static void openSource(String url) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new net.alpaka.addons.client.AlpakaConfirmScreen(mc.gui.screen(), "Open SkyCofl",
                "Opens this item's price page on SkyCofl in your browser: " + url, "Open", false,
                () -> com.mojang.blaze3d.Blaze3D.openUri(java.net.URI.create(url))));
    }

    private static void message(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int w, int h) {
        List<net.minecraft.network.chat.FormattedText> lines = GuiFont.splitLines(font, text, w - 24);
        int ly = y + (h - lines.size() * 10) / 2;
        for (net.minecraft.network.chat.FormattedText line : lines) {
            int lw = font.width(line);
            graphics.text(font, net.minecraft.locale.Language.getInstance().getVisualOrder(line), x + (w - lw) / 2, ly,
                    AlpakaStyle.TEXT_MUTED, false);
            ly += 10;
        }
    }

    /** A soft wave where the line will be, while SkyCofl answers. */
    private static void loading(GuiGraphicsExtractor graphics, int x, int y, int w, int h) {
        long now = System.currentTimeMillis();
        WheelMesh mesh = new WheelMesh(1.0f / guiScale());
        int left = x + 10;
        int right = x + w - 10;
        float mid = y + h * 0.5f;
        float prevX = left;
        float prevY = mid;
        for (int i = 1; i <= 40; i++) {
            float px = left + (right - left) * i / 40f;
            float py = mid + (float) Math.sin(i * 0.45 - now / 260.0) * h * 0.12f;
            float alpha = 0.25f + 0.2f * (float) Math.sin(now / 300.0 - i * 0.2);
            line(mesh, prevX, prevY, px, py, 1.2f, MarketIcons.fade(AlpakaStyle.DIVIDER, Math.max(0.1f, alpha) * 2.5f));
            prevX = px;
            prevY = py;
        }
        mesh.submit(graphics);
    }

    /**
     * The two figures above the plot. At rest the latest of each line, with how the first moved over
     * the range on the right; with the mouse on the plot, the moment under it and its date instead.
     */
    private static void stats(GuiGraphicsExtractor graphics, Font font, Series series, List<PriceHistory.Point> points,
                              PriceHistory.Point hovered, PriceHistory.Range range, int x, int y, int w) {
        double first = hovered != null ? hovered.first() : points == null ? Double.NaN : last(points, true);
        double second = hovered != null ? hovered.second() : points == null ? Double.NaN : last(points, false);

        // On the right: the change over the range, or the hovered moment's date.
        int rightW = 0;
        if (hovered != null) {
            String when = hoverFormat(range).format(Instant.ofEpochMilli(hovered.timeMs()).atZone(ZoneId.systemDefault()));
            rightW = GuiFont.width(font, when);
            graphics.text(font, GuiFont.text(when), x + w - rightW, y + 17, AlpakaStyle.TEXT_SOFT, false);
        } else if (points != null) {
            double[] ends = points == memoPoints ? memoTrend : trend(points);
            if (ends != null) {
                double change = (ends[1] - ends[0]) / ends[0] * 100.0;
                boolean up = change >= 0;
                String text = String.format(Locale.ROOT, "%s%.1f%%", up ? "+" : "-", Math.abs(change));
                int color = MarketInk.ink(up ? UP : DOWN);
                int pillW = GuiFont.width(font, text) + 10;
                int pillX = x + w - pillW;
                int pillY = y + 8;
                ModernGuiUtils.drawRoundedRect(graphics, pillX, pillY, pillW, 12, 6, MarketIcons.fade(color, 0.16f));
                graphics.text(font, GuiFont.text(text), pillX + 5, pillY + 2, color, false);
                rightW = pillW;
            }
        }

        // The figures in full where both fit beside it, shortened where not.
        int room = w - rightW - 12;
        boolean full = statW(font, series.firstName(), first, true) + 14 + statW(font, series.secondName(), second, true) <= room;
        int sx = stat(graphics, font, x, y, series.firstName(), series.firstColor(), first, full);
        stat(graphics, font, sx + 14, y, series.secondName(), series.secondColor(), second, full);
    }

    /** One figure: a dot and the line's name over its value. Returns where it ends. */
    private static int stat(GuiGraphicsExtractor graphics, Font font, int x, int y, String name, int color, double value, boolean full) {
        WheelMesh dot = new WheelMesh(1.0f / guiScale());
        dot.disc(x + 2.5f, y + 3.5f, 2.5f, color);
        dot.submit(graphics);
        graphics.text(font, GuiFont.text(name), x + 8, y, AlpakaStyle.TEXT_MUTED, false);
        graphics.text(font, big(coins(value, full)), x, y + 15, AlpakaStyle.TEXT, false);
        return x + statW(font, name, value, full);
    }

    private static int statW(Font font, String name, double value, boolean full) {
        return Math.max(GuiFont.width(font, name) + 8, font.width(big(coins(value, full))));
    }

    /** A figure in the menu font's title size, which is crisp at that size; vanilla's font has none. */
    private static net.minecraft.network.chat.Component big(String text) {
        net.minecraft.network.chat.Component title = GuiFont.title(text);
        return title != null ? title : GuiFont.text(text);
    }

    private static String coins(double value, boolean full) {
        if (Double.isNaN(value)) return "—";
        return full && value < 1_000_000 ? Coins.full(value) : Coins.compact(value);
    }

    /** The range picker on the left, the source on the right. */
    private static void footer(GuiGraphicsExtractor graphics, Font font, String tag, PriceHistory.Range range,
                               int x, int y, int w, int mx, int my, Clicks clicks) {
        PriceHistory.Range[] ranges = PriceHistory.Range.values();
        int trackW = 4;
        for (PriceHistory.Range r : ranges) trackW += GuiFont.width(font, r.chip) + 12;
        ModernGuiUtils.drawRoundedRect(graphics, x, y, trackW, FOOTER_H, AlpakaStyle.ROW_RADIUS + 1, AlpakaStyle.FIELD);
        int cx = x + 2;
        for (PriceHistory.Range r : ranges) {
            int cw = GuiFont.width(font, r.chip) + 12;
            boolean selected = r == range;
            boolean hover = AlpakaStyle.inside(mx, my, cx, y, cw, FOOTER_H);
            if (selected) {
                ModernGuiUtils.drawRoundedRect(graphics, cx, y + 2, cw, FOOTER_H - 4, AlpakaStyle.ROW_RADIUS,
                        MarketIcons.fade(AlpakaStyle.accent(), 0.22f));
            }
            int color = selected ? AlpakaStyle.accent() : hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_MUTED;
            graphics.text(font, GuiFont.text(r.chip), cx + 6, y + 4, color, false);
            clicks.add(cx, y, cw, FOOTER_H, () -> {
                AlpakaConfig.instance.marketPriceHistoryRange = r.ordinal();
                AlpakaConfig.save();
            }, r == PriceHistory.Range.ALL ? "Show the whole history" : "Show the last " + r.label.toLowerCase(Locale.ROOT));
            cx += cw;
        }

        // The source, as SkyCofl asks, linking to the item's page there.
        String source = "SkyCofl";
        int sw = GuiFont.width(font, source) + 10;
        int sx = x + w - sw;
        boolean hover = AlpakaStyle.inside(mx, my, sx - 2, y, sw + 2, FOOTER_H);
        int color = hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_MUTED;
        graphics.text(font, GuiFont.text(source), sx, y + 4, color, false);
        MarketIcons.draw(graphics, MarketIcons.Glyph.LINK, sx + sw - 7, y + 4, 7, color);
        String page = PriceHistory.pageUrl(tag);
        clicks.add(sx - 2, y, sw + 2, FOOTER_H, () -> openSource(page),
                "Prices provided by SkyCofl. Click to open " + page.replace("https://", "") + ".");
    }

    /**
     * The plot: the scale's round steps as faint lines with their prices on the right, the dates
     * below, the band between the two lines, the lines themselves and a dot on their latest point.
     * Returns the point under the mouse, or null.
     */
    private static PriceHistory.Point chart(GuiGraphicsExtractor graphics, Font font, PriceHistory.Range range, Series series,
                                            List<PriceHistory.Point> points, int x, int y, int w, int h, int mx, int my) {
        double[] scale = points == memoPoints ? memoScale : scale(points);
        if (scale == null) return null;
        double min = scale[0];
        double max = scale[1];

        double[] ticks = ticks(min, max);
        int labelW = 0;
        for (double t : ticks) labelW = Math.max(labelW, GuiFont.width(font, Coins.compact(t)));
        int px = x;
        int pw = w - labelW - 6;
        int py = y;
        int ph = h - AXIS_H;
        if (pw < 20 || ph < 16) return null;

        for (double t : ticks) {
            int gy = Math.round(yOf(t, min, max, py, ph));
            ModernGuiUtils.drawRect(graphics, px, gy, pw, 1, AlpakaStyle.LINE);
            graphics.text(font, GuiFont.text(Coins.compact(t)), px + pw + 6, gy - 4, AlpakaStyle.TEXT_MUTED, false);
        }

        long t0 = points.get(0).timeMs();
        long t1 = points.get(points.size() - 1).timeMs();
        if (t1 <= t0) t1 = t0 + 1;
        DateTimeFormatter edge = edgeFormat(range);
        String from = edge.format(Instant.ofEpochMilli(t0).atZone(ZoneId.systemDefault()));
        String to = edge.format(Instant.ofEpochMilli(t1).atZone(ZoneId.systemDefault()));
        String mid = edge.format(Instant.ofEpochMilli((t0 + t1) / 2).atZone(ZoneId.systemDefault()));
        int axisY = py + ph + 4;
        int fromW = GuiFont.width(font, from);
        int toW = GuiFont.width(font, to);
        int midW = GuiFont.width(font, mid);
        graphics.text(font, GuiFont.text(from), px, axisY, AlpakaStyle.TEXT_MUTED, false);
        graphics.text(font, GuiFont.text(to), px + pw - toW, axisY, AlpakaStyle.TEXT_MUTED, false);
        int midX = px + (pw - midW) / 2;
        if (!mid.equals(from) && !mid.equals(to) && midX > px + fromW + 8 && midX + midW < px + pw - toW - 8) {
            graphics.text(font, GuiFont.text(mid), midX, axisY, AlpakaStyle.TEXT_MUTED, false);
        }

        // The band first, under both lines; then the second line, then the first on top.
        WheelMesh mesh = new WheelMesh(1.0f / guiScale());
        band(mesh, points, MarketIcons.fade(series.firstColor(), 0.09f), t0, t1, min, max, px, py, pw, ph);
        line(mesh, points, false, 1.2f, series.secondColor(), t0, t1, min, max, px, py, pw, ph);
        line(mesh, points, true, 1.5f, series.firstColor(), t0, t1, min, max, px, py, pw, ph);
        mesh.submit(graphics);

        PriceHistory.Point hovered = null;
        float dotX = px + pw;
        PriceHistory.Point dotPoint = points.get(points.size() - 1);
        if (AlpakaStyle.inside(mx, my, px, py - 2, pw, ph + 4)) {
            hovered = points.get(nearest(points, t0 + (long) ((mx - px) / (double) pw * (t1 - t0))));
            dotPoint = hovered;
            dotX = px + (float) ((hovered.timeMs() - t0) / (double) (t1 - t0) * pw);
            ModernGuiUtils.drawRect(graphics, Math.round(dotX), py, 1, ph, AlpakaStyle.DIVIDER);
        }
        // A dot on each line where it is read: its latest point, or the one under the mouse.
        WheelMesh dots = new WheelMesh(1.0f / guiScale());
        double a = dotPoint.first();
        double b = dotPoint.second();
        if (hovered == null) {
            a = last(points, true);
            b = last(points, false);
        }
        if (!Double.isNaN(b)) endDot(dots, dotX, yOf(b, min, max, py, ph), series.secondColor());
        if (!Double.isNaN(a)) endDot(dots, dotX, yOf(a, min, max, py, ph), series.firstColor());
        dots.submit(graphics);
        return hovered;
    }

    private static void endDot(WheelMesh mesh, float x, float y, int color) {
        mesh.disc(x, y, 4.0f, MarketIcons.fade(color, 0.25f));
        mesh.disc(x, y, 2.2f, color);
    }

    /**
     * Round steps of the scale between min and max, about four of them: 1, 2, 2.5 or 5 times a
     * power of ten, so the labels read as prices someone would say.
     */
    static double[] ticks(double min, double max) {
        double span = max - min;
        if (!(span > 0)) return new double[] {min};
        double raw = span / 4.0;
        double power = Math.pow(10, Math.floor(Math.log10(raw)));
        double step = power;
        for (double m : new double[] {1, 2, 2.5, 5, 10}) {
            step = m * power;
            if (step >= raw) break;
        }
        List<Double> out = new ArrayList<>();
        for (double t = Math.ceil(min / step) * step; t <= max + step * 1e-9; t += step) out.add(t);
        double[] result = new double[out.size()];
        for (int i = 0; i < result.length; i++) result[i] = out.get(i);
        return result;
    }

    /** One line, its segments joined by round caps so a sharp turn leaves no notch. */
    private static void line(WheelMesh mesh, List<PriceHistory.Point> points, boolean first, float width, int color,
                             long t0, long t1, double min, double max, int px, int py, int pw, int ph) {
        float prevX = Float.NaN;
        float prevY = Float.NaN;
        for (PriceHistory.Point p : points) {
            double v = first ? p.first() : p.second();
            if (Double.isNaN(v)) {
                prevX = Float.NaN;
                continue;
            }
            float x = px + (float) ((p.timeMs() - t0) / (double) (t1 - t0) * pw);
            float y = yOf(v, min, max, py, ph);
            if (!Float.isNaN(prevX)) {
                line(mesh, prevX, prevY, x, y, width, color);
                mesh.disc(x, y, width / 2, color);
            }
            prevX = x;
            prevY = y;
        }
    }

    /**
     * The space between the two lines - the Bazaar's spread, or how far the cheapest sale sits under
     * the average - in one faint flat color. Where the lines cross between two points, each side of
     * the crossing is its own triangle, so the band never folds over itself.
     */
    private static void band(WheelMesh mesh, List<PriceHistory.Point> points, int color,
                             long t0, long t1, double min, double max, int px, int py, int pw, int ph) {
        float prevX = Float.NaN, prevA = 0, prevB = 0;
        for (PriceHistory.Point p : points) {
            if (Double.isNaN(p.first()) || Double.isNaN(p.second())) {
                prevX = Float.NaN;
                continue;
            }
            float x = px + (float) ((p.timeMs() - t0) / (double) (t1 - t0) * pw);
            float a = yOf(p.first(), min, max, py, ph);
            float b = yOf(p.second(), min, max, py, ph);
            if (!Float.isNaN(prevX) && x > prevX) {
                float d0 = prevA - prevB;
                float d1 = a - b;
                if (d0 * d1 < 0) {
                    float t = d0 / (d0 - d1);
                    float cx = prevX + (x - prevX) * t;
                    float cy = prevA + (a - prevA) * t;
                    triangle(mesh, prevX, prevA, prevX, prevB, cx, cy, color);
                    triangle(mesh, cx, cy, x, b, x, a, color);
                } else {
                    mesh.quad(prevX, prevA, color, prevX, prevB, color, x, b, color, x, a, color);
                }
            }
            prevX = x;
            prevA = a;
            prevB = b;
        }
    }

    private static void triangle(WheelMesh mesh, float x0, float y0, float x1, float y1, float x2, float y2, int color) {
        mesh.quad(x0, y0, color, x1, y1, color, x2, y2, color, x2, y2, color);
    }

    /** Where a price sits in the plot; one beyond the scale stays on its edge. */
    private static float yOf(double v, double min, double max, int py, int ph) {
        float y = py + (float) ((max - v) / (max - min) * ph);
        return Math.max(py, Math.min(py + ph, y));
    }

    /**
     * The prices the plot spans, padded a little. Set by where nearly all of the history lies rather
     * than by its extremes: one wild sale - a billion for an item that goes for half that, or a coin
     * for one listed by mistake - would otherwise squash everything else into a flat line. Such a
     * sale still shows, pinned to the edge.
     */
    static double[] scale(List<PriceHistory.Point> points) {
        List<Double> values = new ArrayList<>();
        for (PriceHistory.Point p : points) {
            if (!Double.isNaN(p.first())) values.add(p.first());
            if (!Double.isNaN(p.second())) values.add(p.second());
        }
        if (values.isEmpty()) return null;
        values.sort(Double::compare);
        int n = values.size();
        double min = n >= 20 ? values.get(n * 2 / 100) : values.get(0);
        double max = n >= 20 ? values.get(n - 1 - n * 2 / 100) : values.get(n - 1);
        if (max - min < max * 0.002) {
            double pad = Math.max(1, max * 0.01);
            min -= pad;
            max += pad;
        }
        double span = max - min;
        min = Math.max(0, min - span * 0.08);
        max += span * 0.08;
        return new double[] {min, max};
    }

    /**
     * Where the first line started and ended over the range, each the average of a stretch at its
     * end, so a single sale at either end does not decide the change shown. Null without enough.
     */
    static double[] trend(List<PriceHistory.Point> points) {
        List<Double> values = new ArrayList<>();
        for (PriceHistory.Point p : points) if (!Double.isNaN(p.first())) values.add(p.first());
        if (values.size() < 2) return null;
        int window = Math.max(1, values.size() * 15 / 100);
        double start = 0;
        double end = 0;
        for (int i = 0; i < window; i++) {
            start += values.get(i);
            end += values.get(values.size() - 1 - i);
        }
        start /= window;
        end /= window;
        return start > 0 ? new double[] {start, end} : null;
    }

    private static void line(WheelMesh mesh, float xa, float ya, float xb, float yb, float width, int color) {
        float dx = xb - xa;
        float dy = yb - ya;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len == 0) return;
        float nx = -dy / len * width / 2;
        float ny = dx / len * width / 2;
        mesh.convexPolygon(new float[] {xa + nx, ya + ny, xb + nx, yb + ny, xb - nx, yb - ny, xa - nx, ya - ny}, color);
    }

    // Built once: the graph asks for them every frame, and a formatter is costly to build and safe to share.
    private static final DateTimeFormatter EDGE_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.US);
    private static final DateTimeFormatter EDGE_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US);
    private static final DateTimeFormatter EDGE_MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US);
    private static final DateTimeFormatter HOVER_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.US);
    private static final DateTimeFormatter HOVER_DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);

    private static DateTimeFormatter edgeFormat(PriceHistory.Range range) {
        return switch (range) {
            case DAY -> EDGE_TIME;
            case WEEK, MONTH -> EDGE_DAY;
            case ALL -> EDGE_MONTH;
        };
    }

    private static DateTimeFormatter hoverFormat(PriceHistory.Range range) {
        return switch (range) {
            case DAY, WEEK -> HOVER_TIME;
            case MONTH, ALL -> HOVER_DATE;
        };
    }

    private static double last(List<PriceHistory.Point> points, boolean first) {
        for (int i = points.size() - 1; i >= 0; i--) {
            double v = first ? points.get(i).first() : points.get(i).second();
            if (!Double.isNaN(v)) return v;
        }
        return Double.NaN;
    }

    private static int nearest(List<PriceHistory.Point> points, long time) {
        int best = 0;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            long d = Math.abs(points.get(i).timeMs() - time);
            if (d < bestDistance) {
                bestDistance = d;
                best = i;
            }
        }
        return best;
    }

    /**
     * {@link #downsample} with its {@link #scale} and {@link #trend}, kept while the history is the
     * same list: a history is replaced, never changed, when a new answer comes in, and the graph is
     * drawn every frame from the same one. Render thread only.
     */
    private static List<PriceHistory.Point> downsampled(List<PriceHistory.Point> source, int max, boolean smooth) {
        if (source != memoSource || max != memoMax || smooth != memoSmooth) {
            memoSource = source;
            memoMax = max;
            memoSmooth = smooth;
            memoPoints = smooth ? smooth(downsample(source, max)) : downsample(source, max);
            memoScale = scale(memoPoints);
            memoTrend = trend(memoPoints);
        }
        return memoPoints;
    }

    private static List<PriceHistory.Point> memoSource;
    private static int memoMax;
    private static boolean memoSmooth;
    private static List<PriceHistory.Point> memoPoints;
    private static double[] memoScale;
    private static double[] memoTrend;

    /**
     * Each point averaged with its neighbors. For the Auction House, where one lucky or desperate sale
     * swings an hour's figure: the line then shows where the price goes, not every sale's jolt.
     */
    static List<PriceHistory.Point> smooth(List<PriceHistory.Point> points) {
        if (points.size() < 3) return points;
        List<PriceHistory.Point> out = new ArrayList<>(points.size());
        for (int i = 0; i < points.size(); i++) {
            out.add(new PriceHistory.Point(points.get(i).timeMs(), around(points, i, true), around(points, i, false)));
        }
        return out;
    }

    /** The average of a point and its two neighbors on one line; NaN where the point itself has none. */
    private static double around(List<PriceHistory.Point> points, int i, boolean first) {
        double own = first ? points.get(i).first() : points.get(i).second();
        if (Double.isNaN(own)) return own;
        double sum = 0;
        int n = 0;
        for (int j = Math.max(0, i - 1); j <= Math.min(points.size() - 1, i + 1); j++) {
            double v = first ? points.get(j).first() : points.get(j).second();
            if (Double.isNaN(v)) continue;
            sum += v;
            n++;
        }
        return sum / n;
    }

    /** At most {@code max} points, each an average of the ones it stands for. */
    static List<PriceHistory.Point> downsample(List<PriceHistory.Point> points, int max) {
        if (points.size() <= max) return points;
        List<PriceHistory.Point> out = new ArrayList<>(max);
        double step = points.size() / (double) max;
        for (int i = 0; i < max; i++) {
            int from = (int) Math.floor(i * step);
            int to = Math.min(points.size(), (int) Math.floor((i + 1) * step));
            double a = 0;
            double b = 0;
            int na = 0;
            int nb = 0;
            for (int j = from; j < to; j++) {
                PriceHistory.Point p = points.get(j);
                if (!Double.isNaN(p.first())) {
                    a += p.first();
                    na++;
                }
                if (!Double.isNaN(p.second())) {
                    b += p.second();
                    nb++;
                }
            }
            long time = points.get((from + to - 1) / 2).timeMs();
            out.add(new PriceHistory.Point(time, na == 0 ? Double.NaN : a / na, nb == 0 ? Double.NaN : b / nb));
        }
        return out;
    }

    private static int guiScale() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null ? 2 : (int) Math.max(1, mc.getWindow().getGuiScale());
    }
}
