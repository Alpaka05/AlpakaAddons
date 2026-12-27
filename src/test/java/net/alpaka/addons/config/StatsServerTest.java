package net.alpaka.addons.config;

import net.minecraft.SharedConstants;
import net.minecraft.client.multiplayer.ServerData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsServerTest {
    /** ServerData asks for the game's version when it is made. */
    @BeforeAll
    static void version() {
        SharedConstants.tryDetectVersion();
    }

    private static boolean counts(String ip) {
        return AlpakaStats.countsFor(new ServerData("Server", ip, ServerData.Type.OTHER));
    }

    @Test
    void onlyHypixelAndTheOwnMachineCount() {
        assertTrue(counts("mc.hypixel.net"));
        assertTrue(counts("hypixel.net:25565"));
        assertTrue(counts("localhost:25566"));
        assertTrue(counts("127.0.0.1"));
        assertTrue(AlpakaStats.countsFor(null));
        assertFalse(counts("play.example.com"));
        assertFalse(counts("hypixel.net.example.com"));
        assertFalse(counts("localhost.example.com"));
    }
}
