package net.alpaka.addons.client.hud

import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Absolute, screen-space box an element occupies. [x1] and [y1] are exclusive, matching the
 * convention of [GuiGraphicsExtractor.fill].
 */
data class HudBounds(val x0: Int, val y0: Int, val x1: Int, val y1: Int) {
    val width: Int get() = x1 - x0
    val height: Int get() = y1 - y0

    fun contains(mouseX: Double, mouseY: Double): Boolean =
        mouseX >= x0 && mouseX < x1 && mouseY >= y0 && mouseY < y1
}

/**
 * Where an element is drawn, in the editor and in game alike: its anchor and box, both nudged on
 * screen as in [HudElement.visibleBounds].
 */
class VisiblePlacement(val anchorX: Int, val anchorY: Int, val box: HudBounds)

/**
 * A HUD overlay that can be repositioned and resized in [HudEditorScreen].
 *
 * Implementations are the bridge between one feature's config fields and the editor, which knows
 * nothing about individual HUDs: it drags whatever [bounds] reports, resizes through
 * [adjustScale], and draws through [render]. Adding a HUD to the editor therefore means writing
 * one of these and listing it in [HudRegistry] - no editor changes.
 *
 * Everything here reads and writes `AlpakaConfig.instance` live. Persisting is the editor's job,
 * which batches a whole drag into a single save instead of rewriting the file every frame.
 */
interface HudElement {

    /** Stable identifier. Not persisted; used for logging and equality in the editor. */
    val id: String

    /** Human-readable name, drawn as the element's label in the editor. */
    val name: String

    /**
     * Whether the feature that owns this HUD is switched on.
     *
     * Disabled elements still appear in the editor - greyed out - so their position can be set up
     * before the feature is ever turned on.
     */
    val isFeatureEnabled: Boolean

    /**
     * The element's reference point, in screen coordinates, as stored in the config. What the
     * point means is up to the implementation - a text HUD's top-left corner, an avatar's feet -
     * so the editor only ever offsets it by a mouse delta and never assumes a corner.
     */
    var anchorX: Int
    var anchorY: Int

    /** The box the element currently covers, derived from its config values. */
    fun bounds(): HudBounds

    /**
     * Resizes the element, clamped to its own limits. [notches] is raw scroll-wheel travel - one
     * click of a wheel is `1.0`, and trackpads report fractions - so implementations decide what a
     * notch is worth and whether a partial one does anything.
     */
    fun adjustScale(notches: Double)

    /**
     * Writes what the editor changed outside the mod's config, which the editor saves itself. Called
     * once the editor closes or resets, so a stored change is not written on every scroll notch.
     */
    fun flushEdits() {}

    /** Restores this element's default position and size. */
    fun reset()

    /**
     * Draws the element exactly as it appears in-game, with its anchor at ([x], [y]) - the editor
     * passes [visibleAnchorX] and [visibleAnchorY], the position the game draws it at. Drawing at the
     * stored position instead put the preview off screen while its outline sat clamped on screen.
     */
    fun render(graphics: GuiGraphicsExtractor, x: Int, y: Int)

    /** Current size. Used for change detection, so it must reflect what [adjustScale] writes. */
    fun scaleValue(): Float

    /** Current size formatted for the status line, e.g. `30x` or `1.25x`. */
    fun scaleLabel(): String

    /**
     * The id of a config option in this HUD's feature, so a right click in the editor can open the
     * config menu on that feature's settings. Null leaves the right click doing nothing.
     */
    val settingsOptionId: String? get() = null

    /**
     * The box this element actually occupies, nudged so it lies fully on screen.
     *
     * Positions are stored as absolute pixels, so raising Minecraft's GUI scale shrinks the screen
     * out from under them and an element configured near an edge ends up past it - invisible in
     * game and unreachable in the editor, with no way back except lowering the scale again.
     *
     * The nudge is applied when drawing and hit-testing only; the stored position is left alone, so
     * returning to the old GUI scale puts everything exactly back where it was.
     *
     * While the HUD layout changes, the box also carries the HUD's [HudGlide] offset, still kept on
     * screen, so the HUD slides to its new place instead of jumping there.
     */
    fun visibleBounds(screenWidth: Int, screenHeight: Int): HudBounds {
        val box = bounds()
        val dx = shownShift(box.x0, box.x1, screenWidth, HudGlide.offsetX(this))
        val dy = shownShift(box.y0, box.y1, screenHeight, HudGlide.offsetY(this))
        if (dx == 0 && dy == 0) return box
        return HudBounds(box.x0 + dx, box.y0 + dy, box.x1 + dx, box.y1 + dy)
    }

    /**
     * The part of [box] the editor outlines, for an element whose box holds room around what it
     * draws. The box itself stays the one kept on screen and hit-tested.
     */
    fun outlineBounds(box: HudBounds): HudBounds = box

    /** Anchor X shifted by the same amount as [visibleBounds]. Never written back to the config. */
    fun visibleAnchorX(screenWidth: Int, screenHeight: Int): Int {
        val box = bounds()
        return anchorX + shownShift(box.x0, box.x1, screenWidth, HudGlide.offsetX(this))
    }

    /** Anchor Y shifted by the same amount as [visibleBounds]. Never written back to the config. */
    fun visibleAnchorY(screenWidth: Int, screenHeight: Int): Int {
        val box = bounds()
        return anchorY + shownShift(box.y0, box.y1, screenHeight, HudGlide.offsetY(this))
    }

    /**
     * [visibleAnchorX], [visibleAnchorY] and [visibleBounds] from a single [bounds] call. The editor
     * and the game's own HUD renderers place a HUD every frame, and [bounds] measures the HUD's text,
     * so asking for each value separately measured the same text once per value. Placing a HUD
     * through this one call in both keeps the editor's preview exactly where the game draws it. Must
     * agree with the three methods above.
     */
    fun visiblePlacement(screenWidth: Int, screenHeight: Int): VisiblePlacement {
        val box = bounds()
        val dx = shownShift(box.x0, box.x1, screenWidth, HudGlide.offsetX(this))
        val dy = shownShift(box.y0, box.y1, screenHeight, HudGlide.offsetY(this))
        val shown = if (dx == 0 && dy == 0) box else HudBounds(box.x0 + dx, box.y0 + dy, box.x1 + dx, box.y1 + dy)
        return VisiblePlacement(anchorX + dx, anchorY + dy, shown)
    }
}

/**
 * How far a span is moved where it is drawn: by a layout change's [glide] (0 unless one is under
 * way), then as far as it takes to keep it on screen. Without a glide this is [clampShift].
 */
internal fun shownShift(low: Int, high: Int, limit: Int, glide: Int): Int =
    glide + clampShift(low + glide, high + glide, limit)

/**
 * How far a span must move to sit inside `0..limit`.
 *
 * An element larger than the screen cannot fit either way, so it is pinned to the near edge -
 * showing its start beats showing its middle with both ends cut off.
 */
internal fun clampShift(low: Int, high: Int, limit: Int): Int = when {
    high - low >= limit -> -low
    low < 0 -> -low
    high > limit -> limit - high
    else -> 0
}
