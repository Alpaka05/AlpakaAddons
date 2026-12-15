package net.alpaka.addons.features.guild

import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class GuildPrefixFormatterTest {
    private var enabled = false
    private var text = ""

    @BeforeEach
    fun setUp() {
        val cfg = AlpakaConfig.instance
        enabled = cfg.guildPrefixEnabled
        text = cfg.guildPrefixText
        cfg.guildPrefixEnabled = true
        cfg.guildPrefixText = "LEMAN >"
    }

    @AfterEach
    fun tearDown() {
        AlpakaConfig.instance.guildPrefixEnabled = enabled
        AlpakaConfig.instance.guildPrefixText = text
    }

    private fun rewrite(component: Component): String? = GuildPrefixFormatter.rewrite(component)?.string

    @Test
    fun `guild chat gets the tag`() {
        assertEquals("§2LEMAN > §6[MVP++] Name §e[Rank]§f: hi",
            rewrite(Component.literal("§2Guild > §6[MVP++] Name §e[Rank]§f: hi")))
        // As the bridge formatter builds it: an empty root with the marker as its first sibling.
        val relay = Component.empty()
            .append(Component.literal("Guild > ").withStyle(ChatFormatting.DARK_GREEN))
            .append(Component.literal("[Discord] "))
            .append(Component.literal("Alpakaa: hi"))
        assertEquals("LEMAN > [Discord] Alpakaa: hi", rewrite(relay))
    }

    @Test
    fun `a marker further along the line is left alone`() {
        assertNull(rewrite(Component.literal("§9Party §8> §6[MVP++] Name§f: type Guild > to see")))
        assertNull(rewrite(Component.literal("§dFrom §6[MVP++] Name§7: Guild > hi")))
        assertNull(rewrite(Component.empty()
            .append(Component.literal("§9Party > "))
            .append(Component.literal("Name: Guild > hi"))))
        // Guild chat quoting the marker: only the line's own one changes.
        assertEquals("§2LEMAN > Name: Guild > hi", rewrite(Component.literal("§2Guild > Name: Guild > hi")))
    }
}
