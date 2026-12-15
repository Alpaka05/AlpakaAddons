package net.alpaka.addons.features.tooltipimage;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Writes pixels as a PNG: 8-bit RGBA, straight alpha, each row filtered the way that packs best.
 *
 * Its own encoder rather than the game's (stb_image_write through NativeImage) or AWT's: the PNG
 * goes to the file and to the clipboard as bytes, which NativeImage only writes to a file, and AWT
 * is not to be woken up in a game running on SDL, least of all on a Mac. It is also smaller than
 * stb's output: a tooltip is mostly runs of one color, which the per-row filter and full deflate
 * shrink to a few kilobytes.
 */
final class PngEncoder {
    private PngEncoder() {}

    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    /** {@code argb} holds {@code width * height} pixels as 0xAARRGGBB, row by row from the top. */
    static byte[] encode(int[] argb, int width, int height) {
        if (width <= 0 || height <= 0 || argb.length < width * height) {
            throw new IllegalArgumentException("No picture of " + width + "x" + height + " in " + argb.length + " pixels");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, width * height / 4));
        out.writeBytes(SIGNATURE);

        byte[] header = new byte[13];
        putInt(header, 0, width);
        putInt(header, 4, height);
        header[8] = 8;  // bits per channel
        header[9] = 6;  // RGBA
        // Compression, filter method and interlace stay 0: deflate, adaptive filtering, none.
        chunk(out, "IHDR", header);
        chunk(out, "IDAT", compress(filtered(argb, width, height)));
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * The rows as PNG's filter step leaves them: a filter byte, then the row. Each row gets the filter
     * whose output adds up smallest as signed bytes, the usual guess at what deflate packs best.
     */
    private static byte[] filtered(int[] argb, int width, int height) {
        int stride = width * 4;
        byte[] out = new byte[height * (stride + 1)];
        byte[] previous = new byte[stride];
        byte[] current = new byte[stride];
        byte[][] candidates = new byte[5][stride];
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < width; x++) {
                int p = argb[row + x];
                int i = x * 4;
                current[i] = (byte) (p >> 16);
                current[i + 1] = (byte) (p >> 8);
                current[i + 2] = (byte) p;
                current[i + 3] = (byte) (p >>> 24);
            }
            int best = 0;
            long bestSum = Long.MAX_VALUE;
            for (int type = 0; type < 5; type++) {
                byte[] line = candidates[type];
                long sum = 0;
                for (int i = 0; i < stride; i++) {
                    int raw = current[i] & 0xFF;
                    int left = i >= 4 ? current[i - 4] & 0xFF : 0;
                    int up = y > 0 ? previous[i] & 0xFF : 0;
                    int upLeft = y > 0 && i >= 4 ? previous[i - 4] & 0xFF : 0;
                    int value = switch (type) {
                        case 0 -> raw;
                        case 1 -> raw - left;
                        case 2 -> raw - up;
                        case 3 -> raw - ((left + up) >> 1);
                        default -> raw - paeth(left, up, upLeft);
                    };
                    line[i] = (byte) value;
                    sum += Math.abs((byte) value);
                }
                if (sum < bestSum) {
                    bestSum = sum;
                    best = type;
                }
            }
            int at = y * (stride + 1);
            out[at] = (byte) best;
            System.arraycopy(candidates[best], 0, out, at + 1, stride);
            byte[] swap = previous;
            previous = current;
            current = swap;
        }
        return out;
    }

    private static int paeth(int left, int up, int upLeft) {
        int estimate = left + up - upLeft;
        int toLeft = Math.abs(estimate - left);
        int toUp = Math.abs(estimate - up);
        int toUpLeft = Math.abs(estimate - upLeft);
        if (toLeft <= toUp && toLeft <= toUpLeft) return left;
        return toUp <= toUpLeft ? up : upLeft;
    }

    private static byte[] compress(byte[] data) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(1024, data.length / 8));
            byte[] buffer = new byte[64 * 1024];
            while (!deflater.finished()) {
                int n = deflater.deflate(buffer);
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        byte[] length = new byte[4];
        putInt(length, 0, data.length);
        out.writeBytes(length);
        out.writeBytes(typeBytes);
        out.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        byte[] check = new byte[4];
        putInt(check, 0, (int) crc.getValue());
        out.writeBytes(check);
    }

    private static void putInt(byte[] into, int at, int value) {
        into[at] = (byte) (value >>> 24);
        into[at + 1] = (byte) (value >>> 16);
        into[at + 2] = (byte) (value >>> 8);
        into[at + 3] = (byte) value;
    }
}
