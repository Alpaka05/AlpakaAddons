package net.alpaka.addons.features.bridge

import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class BridgeBotFormatterTest {
    private var enabled = false
    private var name = ""

    @BeforeEach
    fun setUp() {
        val cfg = AlpakaConfig.instance
        enabled = cfg.bridgeBotFormatterEnabled
        name = cfg.bridgeBotName
        cfg.bridgeBotFormatterEnabled = true
    }

    @AfterEach
    fun tearDown() {
        AlpakaConfig.instance.bridgeBotFormatterEnabled = enabled
        AlpakaConfig.instance.bridgeBotName = name
    }

    @Test
    fun `the bot is recognised by its name with the ranks taken off`() {
        assertTrue(BridgeBotFormatter.isBot("[VIP] VultureGround [Helper]", "VultureGround"))
        assertTrue(BridgeBotFormatter.isBot("VultureGround", "vultureground"))
        assertTrue(BridgeBotFormatter.isBot("[MVP+] Bot [Member]", "Bot"))
        assertFalse(BridgeBotFormatter.isBot("[MVP+] Botanist [Member]", "Bot"))
        assertFalse(BridgeBotFormatter.isBot("[Bot] Someone", "Bot"))
    }

    @Test
    fun `a relay is rewritten, a player whose name only contains the bot's is not`() {
        AlpakaConfig.instance.bridgeBotName = "Bot"
        val relay = BridgeBotFormatter.reformat(Component.literal("§2Guild > §a[VIP] Bot §e[Member]§f: Alpakaa: hello"))
        assertEquals("Guild > [Discord] Alpakaa: hello", relay?.string)
        assertNull(BridgeBotFormatter.reformat(Component.literal("§2Guild > §a[VIP] Botanist §e[Member]§f: hi")))
    }
}
