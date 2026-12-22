package net.alpaka.addons.features.profile;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Lengths in NBT are only what the answer claims; one the data doesn't back is an error, not memory taken. */
class HypixelItemsLengthTest {

    /** A root compound with one tag of this type and claimed length, followed by {@code actual} bytes. */
    private static String claimed(int type, int length, int actual) throws IOException {
        HypixelItemsTest.Nbt n = new HypixelItemsTest.Nbt();
        n.begin(10, "");
        n.begin(type, "x");
        if (type == 9) n.out.writeByte(10);
        n.out.writeInt(length);
        for (int i = 0; i < actual; i++) n.out.writeByte(0);
        return n.base64();
    }

    @Test
    void madeUpLengthsAreAnError() {
        // A list of a million compounds with three empty ones in it, and arrays a few bytes long.
        assertThrows(IOException.class, () -> HypixelItems.read(claimed(9, 1 << 20, 3)));
        assertThrows(IOException.class, () -> HypixelItems.read(claimed(7, 1 << 20, 3)));
        assertThrows(IOException.class, () -> HypixelItems.read(claimed(11, 1 << 20, 3)));
        assertThrows(IOException.class, () -> HypixelItems.read(claimed(12, 1 << 20, 3)));
        assertThrows(IOException.class, () -> HypixelItems.read(claimed(7, (1 << 20) + 1, 0)));
    }

    @Test
    void arraysReadAsBefore() throws IOException {
        HypixelItemsTest.Nbt n = new HypixelItemsTest.Nbt();
        n.begin(10, "");
        n.begin(11, "ints").out.writeInt(2);
        n.out.writeInt(-1);
        n.out.writeInt(70000);
        n.begin(12, "longs").out.writeInt(1);
        n.out.writeLong(1L << 40);
        n.begin(7, "bytes").out.writeInt(2);
        n.out.writeByte(5);
        n.out.writeByte(-3);
        n.end();
        java.util.Map<?, ?> root = (java.util.Map<?, ?>) HypixelItems.read(n.base64());
        assertArrayEquals(new int[] {-1, 70000}, (int[]) root.get("ints"));
        assertArrayEquals(new long[] {1L << 40}, (long[]) root.get("longs"));
        assertArrayEquals(new byte[] {5, -3}, (byte[]) root.get("bytes"));
    }
}
