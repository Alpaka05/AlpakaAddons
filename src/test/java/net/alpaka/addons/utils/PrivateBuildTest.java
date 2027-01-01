package net.alpaka.addons.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrivateBuildTest {

    @Test
    void theMarkTellsAPrivateBuildFromARelease() {
        assertTrue(ModVersion.isPrivate("2.0.0-beta.1+170.1cbc106ed.private"));
        assertTrue(ModVersion.isPrivate("2.0.0-beta.1+170.1cbc106ed.dirty.private"));
        assertFalse(ModVersion.isPrivate("2.0.0-beta.1+170.1cbc106ed"));
        assertFalse(ModVersion.isPrivate("2.0.0"));
        assertNotNull(ReleaseVersion.parse("2.0.0-beta.1+170.1cbc106ed.private"));
    }
}
