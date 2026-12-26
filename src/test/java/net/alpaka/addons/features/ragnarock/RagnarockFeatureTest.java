package net.alpaka.addons.features.ragnarock;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RagnarockFeatureTest {

    private static String without(String text) {
        RagnarockFeature.Match m = RagnarockFeature.find(text);
        return text.substring(0, m.start()) + text.substring(m.end());
    }

    @Test
    void readsTheCountdown() {
        assertEquals(3, RagnarockFeature.find("9,011/9,248❤     226❈     CASTING IN 3s").seconds());
        assertEquals(1, RagnarockFeature.find("§c§lCASTING IN 1s").seconds());
        assertEquals(0, RagnarockFeature.find("100❤     CASTING").seconds());
        // A number too long for an int is not the cast, and must not throw.
        assertNull(RagnarockFeature.find("CASTING IN 99999999999s"));
    }

    @Test
    void ignoresActionBarsWithoutACast() {
        assertNull(RagnarockFeature.find("§c9,011/9,248❤     §a226❈ Defense     §b500/500✎ Mana"));
    }

    @Test
    void cutsTheCastAndItsGapOut() {
        assertEquals("§c9,011/9,248❤     §a226❈",
                without("§c9,011/9,248❤     §a226❈     §c§lCASTING IN 3s"));
        assertEquals("§c9,011/9,248❤     §a226❈",
                without("§c9,011/9,248❤     §c§lCASTING IN 2s§r     §a226❈"));
        assertEquals("§a226❈", without("§c§lCASTING IN 2s     §a226❈"));
        assertEquals("", without("CASTING IN 3s"));
    }

    @Test
    void keepsTheStylesOfTheRest() {
        Style red = Style.EMPTY.withColor(ChatFormatting.RED);
        Style green = Style.EMPTY.withColor(ChatFormatting.GREEN);
        List<RagnarockFeature.Piece> pieces = List.of(
                new RagnarockFeature.Piece(red, "9,011/9,248❤     "),
                new RagnarockFeature.Piece(green, "226❈     CASTING IN "),
                new RagnarockFeature.Piece(red, "3s"));
        String full = "9,011/9,248❤     226❈     CASTING IN 3s";
        RagnarockFeature.Match m = RagnarockFeature.find(full);
        Component out = RagnarockFeature.cut(pieces, m.start(), m.end());
        assertEquals("9,011/9,248❤     226❈", out.getString());
        assertEquals(green, out.getSiblings().get(1).getStyle());
    }

    @Test
    void strengthGainedIsOneAndAHalfTimesTheItemsTotal() {
        assertEquals(150, RagnarockFeature.strengthGained(List.of("Damage: +300", "Strength: +100")));
        // The brackets are already part of the first number.
        assertEquals(412, RagnarockFeature.strengthGained(List.of("Strength: +275 (+20) (+150) (+5)")));
        // Decimals count: cut to 326 first, this would come out as 489.
        assertEquals(490, RagnarockFeature.strengthGained(List.of("Strength: +326.88 (+30) [+5] (+146) (+11)")));
        assertEquals(1851, RagnarockFeature.strengthGained(List.of("§7Strength: §c+1,234.5 §e(+30)")));
    }

    @Test
    void withoutAStrengthLineNothingIsGained() {
        assertEquals(0, RagnarockFeature.strengthGained(List.of()));
        // The ability's own text names Strength too.
        assertEquals(0, RagnarockFeature.strengthGained(List.of("Damage: +300", "gain 1.5x this weapon's Strength for 10s.")));
        assertEquals(0, RagnarockFeature.strengthGained(List.of("Strength: +,")));
    }

    private static final float CAST_PITCH = 1.4920635f;

    @Test
    void ownCastSoundCountsWhileTheCastRuns() {
        // What Hypixel sends for a cast, from the game log: the 1.8 wolf howl at the cast pitch.
        assertTrue(RagnarockFeature.isOwnCast(true, CAST_PITCH, "mob.wolf_howl1", 0.7 * 0.7));
        assertTrue(RagnarockFeature.isOwnCast(true, CAST_PITCH, "mob.wolf_howl2", 2.9 * 2.9));
        // Running fast with some ping: the server places the sound a few blocks behind us.
        assertTrue(RagnarockFeature.isOwnCast(true, CAST_PITCH, "mob.wolf_howl1", 7.0 * 7.0));
    }

    @Test
    void anotherPlayersCastDoesNotCount() {
        // No cast of our own running: a teammate's cast must not announce one.
        assertFalse(RagnarockFeature.isOwnCast(false, CAST_PITCH, "mob.wolf_howl1", 0.0));
        // Our cast running, but the sound comes from a teammate further away.
        assertFalse(RagnarockFeature.isOwnCast(true, CAST_PITCH, "mob.wolf_howl1", 9.0 * 9.0));
    }

    @Test
    void otherSoundsDoNotCount() {
        // The Weirder Tuba howls too, at other pitches.
        assertFalse(RagnarockFeature.isOwnCast(true, 1.778f, "mob.wolf_howl2", 0.0));
        assertFalse(RagnarockFeature.isOwnCast(true, 0.698f, "mob.wolf_howl1", 0.0));
        assertFalse(RagnarockFeature.isOwnCast(true, CAST_PITCH, "mob.wolf_hurt1", 0.0));
    }
}
