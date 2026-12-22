package net.alpaka.addons.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Values read straight from the config stay inside what their slider allows. */
class AlpakaConfigRangeTest {

    @Test
    void swingSpeedStaysInTheSlidersRange() {
        assertEquals(0.1f, AlpakaConfig.clampSwingSpeed(0.0f));
        assertEquals(0.1f, AlpakaConfig.clampSwingSpeed(-2.0f));
        assertEquals(1.5f, AlpakaConfig.clampSwingSpeed(40.0f));
        assertEquals(1.0f, AlpakaConfig.clampSwingSpeed(Float.NaN));
        assertEquals(0.75f, AlpakaConfig.clampSwingSpeed(0.75f));
    }

    @Test
    void chatHistoryLengthIsCapped() {
        AlpakaConfig config = new AlpakaConfig();
        config.expandChatHistory = true;
        config.chatHistoryLimit = 20000;
        assertEquals(5000, config.chatHistoryLength());
        config.chatHistoryLimit = 10;
        assertEquals(100, config.chatHistoryLength());
        config.chatHistoryLimit = 1500;
        assertEquals(1500, config.chatHistoryLength());
        config.expandChatHistory = false;
        assertEquals(100, config.chatHistoryLength());
    }
}
