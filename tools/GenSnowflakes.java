import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * Writes the snowflakes of the Inventory Particles: twelve crystals after the shapes real snow falls
 * in (stellar dendrites, fernlike dendrites, sectored plates, stars with plates at their tips, plain
 * hexagonal plates, twelve-armed twins), all in one sheet.
 *
 * A crystal is described by the right half of its upward arm; mirroring that and turning it six
 * times gives the whole flake, which is how a real one gets its symmetry.
 *
 * Every crystal is drawn at four sizes instead of shrinking one picture. A flake far away is a dozen
 * pixels wide, and arms scaled down to that turn into a gray smudge. The small drawings keep their
 * lines at least a pixel wide and leave out the twigs that have no room, as a font does at small
 * sizes. {@code SnowOverlayRenderer} picks the drawing closest to the size on screen and has to
 * agree with the layout below.
 *
 * Run it from the repository root, no build needed:
 *
 * <pre>
 *   java tools/GenSnowflakes.java
 * </pre>
 */
public class GenSnowflakes {

    static final String OUT = "src/main/resources/assets/alpaka/textures/particle/snowflakes.png";

    /** Drawn this much larger and averaged down, which gives smooth edges at every angle. */
    static final int OVERSAMPLE = 8;

    /** The sheet: one band per size, each filled left to right, top to bottom. */
    static final int[] SIZES = {128, 64, 32, 16};
    static final int SHEET_WIDTH = 768;
    static final int SHEET_HEIGHT = 368;

    static final Color ICE = new Color(0xFFFFFF);
    /** The thin panes of a plate let the light through and look faintly blue. */
    static final int PANE_RGB = 0xBFE0FF;

    static final List<Consumer<Pen>> CRYSTALS = List.of(
            // Stellar dendrite, the snowflake everyone draws.
            p -> {
                p.arm(0, 1, .075);
                p.twigs(.06, .34, .24, .55, .32, .76, .19);
            },
            // Fernlike dendrite, twigs all the way along.
            p -> {
                p.arm(0, 1, .065);
                p.twigs(.042, .22, .15, .35, .25, .48, .34, .61, .30, .74, .21, .87, .11);
            },
            // Sectored plate: six broad panes with a ridge down each.
            p -> {
                p.pane(110, .30, .1732, .60, .21, .82, .21, .97, 0, 0, 0);
                p.outline(.055, .33, .1905, .60, .21, .82, .21, 1, 0);
                p.arm(0, 1, .05);
                p.twigs(.04, .55, .13);
            },
            // A plate that grew arms when the cloud got wetter.
            p -> {
                p.hexPane(.44, 130);
                p.hexagon(.44, .06);
                p.hexagon(.21, .045);
                p.arm(0, 1, .07);
                p.twigs(.055, .62, .24, .81, .13);
            },
            // Star with a small plate at every tip.
            p -> {
                p.pane(150, .60, 0, .72, .135, .87, .135, .97, 0);
                p.outline(.05, .60, 0, .72, .135, .87, .135, 1, 0);
                p.arm(0, 1, .06);
                p.twigs(.055, .28, .22, .44, .13);
            },
            // Hexagonal plate with its growth rings.
            p -> {
                p.hexPane(.90, 80);
                p.hexagon(.90, .075);
                p.hexagon(.56, .05);
                p.arm(.24, .90, .05);
                p.hexPane(.24, 190);
                p.hexagon(.24, .05);
            },
            // Twelve arms: two crystals grown together, one turned by half a step.
            p -> {
                p.arm(0, 1, .06);
                p.twigs(.05, .60, .19, .77, .13);
                p.between(0, .84, .05);
                p.betweenTwigs(.045, .56, .14);
            },
            // Simple star, sturdy arms forking once.
            p -> {
                p.arm(0, .97, .09);
                p.twigs(.08, .52, .36);
                p.hexPane(.20, 255);
            },
            // Dendrite around an open ring.
            p -> {
                p.hexagon(.36, .065);
                p.arm(.36, 1, .07);
                p.arm(0, .20, .055);
                p.twigs(.058, .52, .30, .72, .21);
            },
            // Broad-branched star: every twig ends in a facet.
            p -> {
                p.arm(0, 1, .08);
                p.pane(120, .30, 0, .46, .235, .64, .235, .56, 0);
                p.outline(.05, .30, 0, .46, .235, .64, .235, .56, 0);
                p.twigs(.055, .74, .20);
            },
            // Lace: the twigs of neighboring arms meet and close into a ring of diamonds.
            p -> {
                p.arm(0, 1, .065);
                p.outline(.05, .26, 0, .4875, .2815, .62, 0);
                p.twigs(.05, .72, .20);
                p.hexPane(.15, 255);
            },
            // Needle star, thin and long with tufts at the tips.
            p -> {
                p.arm(0, 1, .055);
                p.twigs(.05, .70, .25, .82, .16);
                p.hexPane(.26, 120);
                p.hexagon(.26, .05);
                p.between(.225, .42, .045);
            });

    public static void main(String[] args) throws Exception {
        BufferedImage sheet = new BufferedImage(SHEET_WIDTH, SHEET_HEIGHT, BufferedImage.TYPE_INT_ARGB);
        // Clear pixels stay white: the game blends neighbors when it scales, and black ones would
        // give every flake a dark rim.
        for (int y = 0; y < SHEET_HEIGHT; y++) {
            for (int x = 0; x < SHEET_WIDTH; x++) sheet.setRGB(x, y, 0x00FFFFFF);
        }
        int top = 0;
        for (int size : SIZES) {
            int columns = SHEET_WIDTH / size;
            for (int c = 0; c < CRYSTALS.size(); c++) {
                draw(CRYSTALS.get(c), size, sheet, c % columns * size, top + c / columns * size);
            }
            top += (CRYSTALS.size() + columns - 1) / columns * size;
        }
        ImageIO.write(sheet, "png", new File(OUT));
        System.out.println("Wrote " + CRYSTALS.size() + " snowflakes, bands end at " + top + ", to " + OUT);
    }

    static void draw(Consumer<Pen> crystal, int size, BufferedImage sheet, int left, int top) {
        int big = size * OVERSAMPLE;
        // Panes and ridges apart: a pane is painted once however its six parts overlap, and the
        // ridges lie on top of it.
        BufferedImage panes = new BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB);
        BufferedImage ridges = new BufferedImage(big, big, BufferedImage.TYPE_INT_ARGB);
        crystal.accept(new Pen(panes, ridges, size));
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double pane = coverage(panes, x, y);
                double ridge = coverage(ridges, x, y);
                double alpha = ridge + pane * (1 - ridge);
                if (alpha <= 0) continue;
                int rgb = 0;
                for (int shift = 16; shift >= 0; shift -= 8) {
                    double value = (255 * ridge + (PANE_RGB >> shift & 0xFF) * pane * (1 - ridge)) / alpha;
                    rgb |= (int) Math.round(value) << shift;
                }
                sheet.setRGB(left + x, top + y, (int) Math.round(alpha * 255) << 24 | rgb);
            }
        }
    }

    /** How much of one final pixel is covered, 0 to 1. */
    static double coverage(BufferedImage image, int x, int y) {
        long sum = 0;
        for (int dy = 0; dy < OVERSAMPLE; dy++) {
            for (int dx = 0; dx < OVERSAMPLE; dx++) {
                sum += image.getRGB(x * OVERSAMPLE + dx, y * OVERSAMPLE + dy) >>> 24;
            }
        }
        return sum / (255.0 * OVERSAMPLE * OVERSAMPLE);
    }

    /**
     * Draws in the coordinates of one arm: how far out along it, and how far to its side, both as
     * shares of the crystal's radius. Everything is repeated on both sides of all six arms.
     */
    static class Pen {
        final Graphics2D panes;
        final Graphics2D ridges;
        final double center;
        /** The crystal's radius in oversampled pixels, a pixel short of the edge so sizes can't bleed into each other. */
        final double radius;
        final double pixels;

        Pen(BufferedImage panes, BufferedImage ridges, int size) {
            this.panes = graphics(panes);
            // Panes that overlap must not add up, so the last one simply stays.
            this.panes.setComposite(AlphaComposite.Src);
            this.ridges = graphics(ridges);
            this.ridges.setColor(ICE);
            center = size * OVERSAMPLE / 2.0;
            pixels = size / 2.0 - 1;
            radius = pixels * OVERSAMPLE;
        }

        static Graphics2D graphics(BufferedImage image) {
            Graphics2D g = image.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            return g;
        }

        double x(double out, double side, int arm) {
            double a = Math.toRadians(60 * arm);
            return center + radius * (out * Math.sin(a) + side * Math.cos(a));
        }

        double y(double out, double side, int arm) {
            double a = Math.toRadians(60 * arm);
            return center - radius * (out * Math.cos(a) - side * Math.sin(a));
        }

        void line(double out0, double side0, double out1, double side1, double width) {
            // Never thinner than about a pixel, or a small flake fades to gray.
            double w = Math.max(width * radius, 1.05 * OVERSAMPLE);
            // The round end reaches out by half the width; keep it inside the radius.
            double reach = Math.hypot(out1, side1);
            double most = 1 - w / 2 / radius;
            if (reach > most) {
                out1 *= most / reach;
                side1 *= most / reach;
            }
            ridges.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int arm = 0; arm < 6; arm++) {
                for (int s = -1; s <= 1; s += 2) {
                    ridges.draw(new Line2D.Double(x(out0, s * side0, arm), y(out0, s * side0, arm),
                            x(out1, s * side1, arm), y(out1, s * side1, arm)));
                }
            }
        }

        void arm(double from, double to, double width) {
            line(from, 0, to, 0, width);
        }

        /** Pairs of (where on the arm, how long): twigs at 60 degrees, as ice grows them. */
        void twigs(double width, double... at) {
            double last = -1;
            for (int i = 0; i < at.length; i += 2) {
                // No room at this size: too short to see, or it would run together with the one before.
                if (at[i + 1] * pixels < 1.3 || last >= 0 && (at[i] - last) * pixels < 2.4) continue;
                last = at[i];
                line(at[i], 0, at[i] + at[i + 1] * .5, at[i + 1] * .866, width);
            }
        }

        /** An arm halfway between two of the six. */
        void between(double from, double to, double width) {
            if (pixels < 10) return;
            line(from * .866, from * .5, to * .866, to * .5, width);
        }

        void betweenTwigs(double width, double at, double length) {
            if (length * pixels < 1.3 || pixels < 10) return;
            // Seen from the arm at 30 degrees, its twigs point along 90 and -30 degrees.
            line(at * .866, at * .5, at * .866, at * .5 + length, width);
            line(at * .866, at * .5, at * .866 + length * .866, at * .5 - length * .5, width);
        }

        /** The edge of a hexagon with its corners on the arms. */
        void hexagon(double r, double width) {
            if (r * pixels < 3.0) return;
            line(r, 0, r * .75, r * .433, width);
        }

        void hexPane(double r, int alpha) {
            pane(alpha, r, 0, r * .75, r * .433, 0, 0);
        }

        void outline(double width, double... points) {
            // At the smallest size the lines of an outline touch each other; the pane alone reads better.
            if (pixels < 10) return;
            for (int i = 0; i + 3 < points.length; i += 2) {
                line(points[i], points[i + 1], points[i + 2], points[i + 3], width);
            }
        }

        void pane(int alpha, double... points) {
            panes.setColor(new Color(255, 255, 255, alpha));
            for (int arm = 0; arm < 6; arm++) {
                for (int s = -1; s <= 1; s += 2) {
                    Path2D path = new Path2D.Double();
                    for (int i = 0; i < points.length; i += 2) {
                        double px = x(points[i], s * points[i + 1], arm);
                        double py = y(points[i], s * points[i + 1], arm);
                        if (i == 0) path.moveTo(px, py);
                        else path.lineTo(px, py);
                    }
                    path.closePath();
                    panes.fill(path);
                }
            }
        }
    }
}
