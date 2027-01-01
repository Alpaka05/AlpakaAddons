package net.alpaka.addons.features.profile;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which heads of the saved file still count at the next start. */
class PetIconsTest {
    private static final long TODAY = 20_818;

    @Test
    void aMissingHeadIsAskedForAgainTheNextDay() {
        Map<String, String> file = Map.of(
                "GOLDEN_DRAGON;4", "texture", "NEW_PET;4", "", PetIcons.MISSING_SINCE, Long.toString(TODAY - 1));

        assertEquals(Map.of("GOLDEN_DRAGON;4", "texture", PetIcons.MISSING_SINCE, Long.toString(TODAY)),
                PetIcons.stillKnown(file, TODAY));
    }

    @Test
    void theSameDayAMissingHeadIsNotAskedForAgain() {
        Map<String, String> file = Map.of(
                "GOLDEN_DRAGON;4", "texture", "NEW_PET;4", "", PetIcons.MISSING_SINCE, Long.toString(TODAY));

        assertEquals(file, PetIcons.stillKnown(file, TODAY));
    }

    @Test
    void aFileFromBeforeTheDayWasNotedForgetsItsMissingHeads() {
        Map<String, String> file = new HashMap<>();
        file.put("GOLDEN_DRAGON;4", "texture");
        file.put("NEW_PET;4", "");
        file.put("HAND_EDITED;4", null);

        assertEquals(Map.of("GOLDEN_DRAGON;4", "texture", PetIcons.MISSING_SINCE, Long.toString(TODAY)),
                PetIcons.stillKnown(file, TODAY));
    }
}
