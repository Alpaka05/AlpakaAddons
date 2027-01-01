package net.alpaka.addons.client.hud

import net.alpaka.addons.features.chat.ChatHudElement
import net.alpaka.addons.features.inventoryhud.InventoryHudElement
import net.alpaka.addons.features.performance.PerformanceHudElement
import net.alpaka.addons.features.playermodel.PlayerModelHudElement
import net.alpaka.addons.features.slayer.SlayerHudElement
import net.alpaka.addons.features.slayer.SlayerTimerHudElement

/**
 * The single list of HUDs that [HudEditorScreen] can position.
 *
 * To make a new HUD editable, implement [HudElement] next to its renderer and add it here. Order
 * matters only for overlap: later entries are treated as being on top.
 */
object HudRegistry {

    @JvmField
    val ELEMENTS: List<HudElement> = listOf(
        // First, so a HUD lying over the chat's large box is the one that gets grabbed.
        ChatHudElement,
        PerformanceHudElement,
        SlayerHudElement,
        net.alpaka.addons.features.profittracker.ProfitTrackerHudElement,
        SlayerTimerHudElement,
        net.alpaka.addons.features.dps.DpsHudElement,
        PlayerModelHudElement,
        InventoryHudElement,
        net.alpaka.addons.features.dungeonmap.DungeonMapHudElement,
        net.alpaka.addons.features.dopamine.MiningComboHudElement,
        net.alpaka.addons.features.minimap.MinimapHudElement,
        net.alpaka.addons.features.rpghud.RpgHudElement
    )

    /**
     * The element under the cursor, or null. Searches back to front so that when two boxes
     * overlap, the one drawn on top is the one you grab.
     */
    fun topmostAt(mouseX: Double, mouseY: Double, screenWidth: Int, screenHeight: Int): HudElement? =
        ELEMENTS.lastOrNull { it.visibleBounds(screenWidth, screenHeight).contains(mouseX, mouseY) }
}
