package net.alpaka.addons.features.dopamine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class PristineProcsTest {

    private static String line(String gemstone, int amount) {
        return "PRISTINE! You found \u2618 Flawed " + gemstone + " Gemstone x" + amount + "!";
    }

    private static int[] sizes(int... amounts) {
        PristineProcs procs = new PristineProcs();
        int[] sizes = new int[amounts.length];
        for (int i = 0; i < amounts.length; i++) sizes[i] = procs.read(line("Jade", amounts[i])).size();
        return sizes;
    }

    @Test
    void readsHypixelsLine() {
        PristineProcs.Proc proc = new PristineProcs().read(line("Onyx", 27));
        assertNotNull(proc);
        assertEquals("Onyx", proc.gemstone());
        assertEquals(27, proc.amount());
        assertEquals(1, proc.size());
        // 27 Flawed Onyx at 480 coins each.
        assertEquals(12_960, proc.coins());
    }

    @Test
    void aPlayerQuotingOneDoesNotCount() {
        assertNull(new PristineProcs().read("[MVP+] Someone: " + line("Onyx", 27)));
        assertNull(new PristineProcs().read("PRISTINE! You found nothing"));
    }

    /** Amounts in the order they came in on Hypixel. */
    @Test
    void tellsDoublesAndTriplesApart() {
        assertEquals("[1, 2, 1, 1, 2, 3, 1, 1, 1]",
                java.util.Arrays.toString(sizes(24, 48, 23, 23, 48, 72, 23, 24, 23)));
        assertEquals("[1, 1, 1, 2, 1, 3, 2]",
                java.util.Arrays.toString(sizes(24, 25, 24, 50, 24, 75, 50)));
    }

    @Test
    void betterGearBecomesTheNewNormal() {
        int[] sizes = sizes(12, 12, 13, 12, 25, 26, 25, 25, 26, 25, 25, 25, 26, 25, 50);
        assertEquals(2, sizes[4], "still measured against the old gear");
        assertEquals(1, sizes[13], "the old procs have left the window");
        assertEquals(2, sizes[14]);
    }

    /** Hypixel's item list: 80 of a tier are worth one of the next. */
    @Test
    void pricesAreTheNpcs() {
        assertEquals(240, PristineProcs.price("Flawed", "Ruby"));
        assertEquals(320, PristineProcs.price("Flawed", "Jade"));
        assertEquals(400, PristineProcs.price("Flawed", "Topaz"));
        assertEquals(480, PristineProcs.price("Flawed", "Citrine"));
        assertEquals(19_200, PristineProcs.price("Fine", "Ruby"));
        assertEquals(6, PristineProcs.price("Rough", "Jasper"));
    }
}
