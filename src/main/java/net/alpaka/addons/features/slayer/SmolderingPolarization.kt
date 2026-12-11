package net.alpaka.addons.features.slayer

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.mixin.PlayerTabOverlayAccessor
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft

/**
 * The time left on Smoldering Polarization - the slayer buff a Re-heated Gummy Polar Bear gives -
 * for the slayer HUD's "Bear" line.
 *
 * Shown exactly as Hypixel writes it in the tab list, `Smoldering Polarization I: 1h 12m`, from the
 * Active Effects widget or the footer's effect list. No clock of our own runs in between: Hypixel
 * does not refresh the tab on the minute, so a local countdown kept being pulled back and forth
 * against it. When neither place lists the effect, it counts as inactive.
 */
object SmolderingPolarization {

    private val TAB_LINE = Regex("Smoldering Polarization I+:?\\s+(?<time>(?:\\d+[dhms]\\s*)+)")

    /** How often the tab list is read. */
    private const val READ_INTERVAL_TICKS = 20

    private var ticks = 0

    /** The time as the tab list last showed it, e.g. "1h 12m"; null while the effect is not listed. */
    @JvmStatic
    var shownTime: String? = null
        private set

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { tick(it) }
    }

    private fun tick(mc: Minecraft) {
        if (++ticks % READ_INTERVAL_TICKS != 0) return
        val cfg = AlpakaConfig.instance
        // Only the slayer HUD's "Bear" line reads it; without that line the tab list is left alone.
        if (mc.player == null || !SkyblockUtils.isOnSkyblock() || !cfg.slayerHudEnabled || !cfg.slayerHudShowBear) {
            shownTime = null
            return
        }
        // Tab list lines are already color-stripped by SkyblockUtils.getTabListLines().
        for (line in SkyblockUtils.getTabListLines()) {
            if (line.contains("Smoldering")) {
                val found = TAB_LINE.find(line)?.groups?.get("time")?.value?.trim()
                if (found != null) {
                    shownTime = found
                    return
                }
            }
        }
        val footer = (mc.gui.hud.tabList as PlayerTabOverlayAccessor).`alpaka$getFooter`()?.string
        if (footer != null && SkyblockUtils.containsAfterStripColor(footer, "Smoldering")) {
            val cleanFooter = SkyblockUtils.cleanColor(footer)
            var start = 0
            val len = cleanFooter.length
            while (start <= len) {
                var end = cleanFooter.indexOf('\n', start)
                if (end < 0) end = len
                val line = cleanFooter.substring(start, end)
                if (line.contains("Smoldering")) {
                    val found = TAB_LINE.find(line)?.groups?.get("time")?.value?.trim()
                    if (found != null) {
                        shownTime = found
                        return
                    }
                }
                start = end + 1
            }
        }
        shownTime = null
    }
}
