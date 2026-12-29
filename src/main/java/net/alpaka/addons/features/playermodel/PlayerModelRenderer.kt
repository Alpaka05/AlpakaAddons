package net.alpaka.addons.features.playermodel

import net.minecraft.world.InteractionHand
import net.minecraft.world.item.component.SwingAnimation
import net.alpaka.addons.client.hud.HudBounds
import net.alpaka.addons.config.AlpakaConfig
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState
import net.minecraft.client.renderer.entity.state.ArmorStandRenderState
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.entity.state.HumanoidRenderState
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.EntityAttachment
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ResolvableProfile
import net.minecraft.world.level.block.SkullBlock
import org.joml.Quaternionf
import org.joml.Vector3f
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.sin

/**
 * Draws a miniature 3D avatar of the local player on the HUD. It is either there or not: it used
 * to fade and slide in from the nearest screen edge, which drew the eye every time the player
 * started or stopped moving.
 *
 * Everything the feature suppresses - armor, the burning overlay, movement-driven pose - is
 * applied to the freshly extracted [EntityRenderState], never to the live player. The state is
 * a throwaway object created per submission, so mutating it cannot touch the real entity's
 * simulation state or be observed by anything else.
 */
object PlayerModelRenderer {

    /** Default HUD placement, shared with the editor screen's Reset button. */
    const val DEFAULT_X = net.alpaka.addons.client.hud.HudDefaults.PLAYER_MODEL_X
    const val DEFAULT_Y = net.alpaka.addons.client.hud.HudDefaults.PLAYER_MODEL_Y
    const val DEFAULT_SCALE = 30

    /** Avatar bounding box, as multiples of the configured scale. */
    private const val BOX_HALF_WIDTH = 0.8f
    private const val BOX_TOP = 2.4f
    private const val BOX_BOTTOM = 0.2f

    /**
     * Extra room added to all four sides of the *render* rect, as a multiple of the scale.
     *
     * The rect handed to [GuiGraphicsExtractor.entity] doubles as a hard clip: vanilla allocates a
     * picture-in-picture texture of exactly that size, so anything reaching past an edge is cut
     * off - which is what used to lop the hand off mid-swing, since a swinging arm reaches well
     * outside the avatar's resting silhouette.
     *
     * Padding every side by the same amount leaves the rect's centre where it was, and the centre
     * is the only thing about the rect that affects the result: vanilla anchors the avatar there
     * and takes its size from `scale` alone. So this buys room without moving or resizing
     * anything. The padding is kept to roughly an arm's length rather than something huge because
     * the rect is also the element's bounds for GUI layering, and an oversized one would start
     * intersecting - and so reordering itself against - unrelated HUD elements.
     */
    private const val RENDER_PADDING = 0.8f

    /**
     * Where the pet floats, as multiples of the scale: the middle of its head, right of the anchor
     * and above it. That is beside the avatar's head, a little behind the way it faces, which is
     * where a pet follows its player in the world.
     */
    private const val PET_OFFSET_X = 1.05f
    private const val PET_OFFSET_Y = 1.65f

    /** Half of the room the pet's head takes in the HUD's box; the head is 0.45 blocks wide. */
    private const val PET_HALF_SIZE = 0.35f

    /**
     * Half of the pet's *render* rect, which clips like the avatar's ([RENDER_PADDING]): the head
     * turned on its corner, plus the way it bobs.
     */
    private const val PET_RENDER_HALF_SIZE = 0.6f

    /**
     * How high the middle of the head sits above the feet of the small armor stand wearing it, in
     * blocks. Measured on the drawn head.
     */
    private const val PET_HEAD_HEIGHT = 0.93f

    /**
     * The pet's name tag: its size in blocks per font pixel, a little under vanilla's 0.025, at which
     * "[Lv100] Golden Dragon" came out wider than the avatar is tall. [PET_TAG_BOTTOM] is how high
     * above the anchor its bottom edge sits: just over the avatar's head, and ending where
     * the avatar's own name tag (or the health line below the name) begins. [PET_TAG_HALF_WIDTH] is the room kept for it to
     * either side of the pet, enough for "[Lv100] Golden Dragon".
     */
    private const val NAME_TAG_SCALE = 0.02f
    private const val PET_TAG_BOTTOM = 2.05f
    private const val PET_TAG_HALF_WIDTH = 1.2f

    /** Vanilla's name tag size, in blocks per font pixel, and the room kept beside it, in font pixels. */
    private const val AVATAR_TAG_SCALE = 0.025f
    private const val AVATAR_TAG_MARGIN = 4

    /**
     * The equipment column left of the avatar, as multiples of the scale: how far left of the anchor
     * its right edge sits, clear of the avatar's arm and what it holds; how high above the anchor its
     * middle is, the drawn avatar's (head top 2.04, feet 0.15, measured on the screenshot tour); the
     * size an item would like to have; and the step from one item to the next, at which four span
     * the avatar from head to feet. The items themselves are only ever drawn at 16 pixels or a whole
     * multiple of it, on whole pixels (see [equipmentLayout]).
     */
    private const val EQUIP_RIGHT_X = 0.71f
    private const val EQUIP_CENTER_Y = 1.1f
    private const val EQUIP_ITEM_SIZE = 0.42f
    private const val EQUIP_PITCH = 0.475f

    /** Necklace, cloak, belt and gloves. */
    private val EQUIPMENT_SLOTS = EquipmentText.Kind.entries.size

    /** Where the equipment column goes, in whole GUI pixels: its top left, an item's size and the step. */
    private class EquipmentLayout(val left: Int, val top: Int, val itemSize: Int, val pitch: Int) {
        fun bottom(count: Int): Int = top + pitch * (count - 1) + itemSize
    }

    /** The pet's slow rise and fall, in blocks to either side and the time for one full round. */
    private const val PET_BOB_BLOCKS = 0.09f
    private const val PET_BOB_PERIOD_MS = 2600L

    /** Vanilla inventory-preview constants, from InventoryScreen.extractEntityInInventoryFollowsMouse. */
    private const val Y_OFFSET = 0.0625f
    private const val LOOK_DIVISOR = 40.0f
    private const val LOOK_STRENGTH = 20.0f
    private val RAD_PER_DEG = Math.PI.toFloat() / 180.0f
    private val BODY_FLIP_ANGLE = Math.PI.toFloat()

    /** Offsets of the imaginary cursor that makes the avatar face slightly forward-right. */
    private const val LOOK_OFFSET_X = 20.0f
    private const val LOOK_OFFSET_Y_SCALE = 1.1f
    private const val LOOK_OFFSET_Y = 15.0f

    /** Squared horizontal speed above which the player counts as moving. */
    private const val MOVE_EPSILON = 0.002

    /**
     * Wall-clock length of the slowed swing. Vanilla runs the arm through its arc in the held
     * item's swing duration - 6 ticks, so ~300ms - making this roughly half speed.
     */
    private const val SLOW_SWING_DURATION_MS = 600.0f

    /**
     * The render states handed to the GUI for the avatar, so its name tag can be drawn without the
     * world's dark band (see `GuiEntityRendererMixin`). Weak keys: a state lives for one frame.
     */
    private val avatarStates: MutableSet<EntityRenderState> = Collections.newSetFromMap(WeakHashMap())

    /** Whether the GUI's entity renderer is drawing the avatar right now (render thread only). */
    @JvmStatic
    var drawingAvatar = false
        private set

    /** Runs [draw], the GUI drawing [state], marked as the avatar when it is one of ours. */
    @JvmStatic
    fun drawGuiEntity(state: EntityRenderState, draw: Runnable) {
        if (state !in avatarStates) {
            draw.run()
            return
        }
        drawingAvatar = true
        try {
            draw.run()
        } finally {
            drawingAvatar = false
        }
    }

    // Slow-swing tracking. Only ever drives the HUD avatar's render state; the real player's
    // swing timing, reach and hit registration are untouched.
    private var slowSwingStartMs = 0L
    private var slowSwingActive = false
    /** The player's swing last seen; vanilla makes a new one for every swing it starts. */
    private var lastSeenSwing: LivingEntity.SwingDescription? = null

    /**
     * Set when the player swings while a slowed arc is still playing, and consumed the moment that
     * arc finishes. A single flag rather than a counter on purpose: holding attack should chain one
     * smooth arc into the next, but releasing must not leave a backlog of arcs still to play out.
     */
    private var slowSwingQueued = false

    /** Wall-clock time of the last real swing detected, queued or not. */
    private var lastNewSwingAtMs = 0L

    /**
     * How stale a queued swing is allowed to be before it's discarded instead of chained into.
     *
     * A real swing lasts ~300ms, so a held attack keeps producing a fresh one at least this often.
     * Slightly more than that tells apart "still holding the button" from "clicked once early in
     * this arc, then let go" - without this, that single early click would still be honored the
     * moment the current arc ends, playing one extra arc for free after the player had stopped.
     */
    private const val SLOW_SWING_QUEUE_GRACE_MS = 350L

    /**
     * How long the avatar lingers after the last action ends, in "Only Show On Action" mode.
     *
     * Each click is its own short swing, so without this the avatar vanished in the gap between
     * two quick clicks and came straight back on the next one - visible as flicker. Holding it up
     * a little past the last action bridges those gaps, so a burst of clicks reads as one stretch.
     */
    private const val ACTION_HIDE_DELAY_MS = 750L

    /** Wall-clock time an action was last seen, for [ACTION_HIDE_DELAY_MS]. */
    private var lastActionAtMs = 0L

    @JvmStatic
    fun render(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") deltaTracker: DeltaTracker) {
        val mc = Minecraft.getInstance()
        if (mc.gui.hud.isHidden()) return
        val player = mc.player ?: return

        val cfg = AlpakaConfig.instance
        // Ticked before the visibility check so an in-flight slow swing can keep the avatar up.
        updateSlowSwing(player)

        // No fade or slide either way: the avatar is either there or not. The transitions read as
        // it swiping in and out every time the player started or stopped moving, which drew the
        // eye exactly when nothing of interest was happening.
        if (!shouldShowModel(mc, player, cfg)) return

        // Clamped so a GUI-scale change cannot strand the avatar off screen. The stored position
        // is untouched, so dropping the scale back restores the original spot exactly.
        val screenWidth = mc.window.guiScaledWidth
        val screenHeight = mc.window.guiScaledHeight
        renderPlayerModel(
            graphics,
            PlayerModelHudElement.visibleAnchorX(screenWidth, screenHeight),
            PlayerModelHudElement.visibleAnchorY(screenWidth, screenHeight),
            cfg.playerModelScale, player
        )
    }

    private fun shouldShowModel(mc: Minecraft, player: LocalPlayer, cfg: AlpakaConfig): Boolean {
        if (!cfg.playerModelEnabled) return false

        // Hidden behind menus unless explicitly allowed; the chat screen never counts as a menu.
        val screen = mc.gui.screen()
        if (screen != null && screen !is ChatScreen && !cfg.playerModelShowInGuis) return false

        if (!cfg.playerModelOnlyActions) return true

        val now = System.currentTimeMillis()
        if (isPerformingAction(player)) lastActionAtMs = now
        return now - lastActionAtMs < ACTION_HIDE_DELAY_MS
    }

    private fun isPerformingAction(player: LocalPlayer): Boolean {
        // Cheapest predicates first - || short-circuits, so the common cases cost one read
        // instead of evaluating every one of them.
        if (!player.onGround() ||
            player.isCrouching ||
            player.isSprinting ||
            player.isPassenger ||
            player.isSwinging ||
            // A slowed swing outlives the player's own swing, so keep the avatar up until
            // the stretched animation has finished rather than vanishing mid-arc.
            slowSwingActive ||
            player.isSwimming ||
            player.isFallFlying
        ) {
            return true
        }

        val motion = player.deltaMovement
        return motion.x * motion.x + motion.z * motion.z > MOVE_EPSILON
    }

    /**
     * The space the resting avatar occupies on screen. This is what the HUD editor outlines and
     * hit-tests, so it deliberately tracks the avatar's silhouette rather than the padded rect the
     * render actually clips against.
     */
    @JvmStatic
    fun footprint(x: Int, y: Int, scale: Int): HudBounds {
        val halfWidth = (scale * BOX_HALF_WIDTH).toInt()
        return HudBounds(
            x - halfWidth,
            y - (scale * BOX_TOP).toInt(),
            x + halfWidth,
            y + (scale * BOX_BOTTOM).toInt()
        )
    }

    /**
     * The HUD's whole box: the avatar's [footprint], with Show Pet on also the room beside it where
     * the pet floats (and its name tag), and with Show Equipment the column on the other side. It
     * follows the settings, not whether a pet is out or what is worn right now, so the box the
     * editor shows does not change size with every pet swap.
     */
    @JvmStatic
    fun bounds(x: Int, y: Int, scale: Int): HudBounds {
        val avatar = footprint(x, y, scale)
        val cfg = AlpakaConfig.instance
        var x0 = avatar.x0
        var y0 = avatar.y0
        var x1 = avatar.x1
        var y1 = avatar.y1
        if (cfg.playerModelShowPet) {
            val petRight = if (cfg.playerModelShowPetNameTag) PET_OFFSET_X + PET_TAG_HALF_WIDTH else PET_OFFSET_X + PET_HALF_SIZE
            x1 = maxOf(x1, x + (scale * petRight).toInt())
            if (cfg.playerModelShowPetNameTag) {
                y0 = minOf(y0, y - (scale * PET_TAG_BOTTOM).toInt() - petTagHeight(scale))
            }
        }
        if (cfg.playerModelShowEquipment) {
            // At a small scale the 16-pixel items make the column taller than the avatar.
            val column = equipmentLayout(x, y, scale)
            x0 = minOf(x0, column.left)
            y0 = minOf(y0, column.top)
            y1 = maxOf(y1, column.bottom(EQUIPMENT_SLOTS))
        }
        return HudBounds(x0, y0, x1, y1)
    }

    /** The pet name tag's height in GUI pixels: a line of text and a pixel of room above it. */
    private fun petTagHeight(scale: Int): Int = Math.round((Minecraft.getInstance().font.lineHeight + 1) * scale * NAME_TAG_SCALE)

    /**
     * Draws the avatar with its anchor at ([x], [y]), beside it the pet when Show Pet is on, and on
     * the other side the equipment when Show Equipment is. [sample] is for the HUD editor: with no
     * pet out or no equipment known it shows sample ones, so the room kept for them is not empty.
     */
    @JvmStatic
    @JvmOverloads
    fun renderPlayerModel(
        graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Int, player: LocalPlayer, sample: Boolean = false
    ) {
        val box = footprint(x, y, scale)
        val padding = (scale * RENDER_PADDING).toInt()

        // Imaginary cursor position fed through vanilla's look-at math.
        val lookX = x - LOOK_OFFSET_X
        val lookY = y - scale * LOOK_OFFSET_Y_SCALE - LOOK_OFFSET_Y
        val yaw = atan(((box.x0 + box.x1) / 2.0f - lookX) / LOOK_DIVISOR)
        val pitch = atan(((box.y0 + box.y1) / 2.0f - lookY) / LOOK_DIVISOR)

        try {
            renderAvatar(
                graphics,
                box.x0 - padding,
                box.y0 - padding,
                box.x1 + padding,
                box.y1 + padding,
                scale,
                yaw,
                pitch,
                player
            )
            val cfg = AlpakaConfig.instance
            if (cfg.playerModelShowPet) {
                var head = CurrentPet.head()
                var tag = if (head != null) CurrentPet.nameTag() else null
                if (head == null && sample) {
                    head = CurrentPet.sampleHead()
                    tag = CurrentPet.sampleNameTag()
                }
                if (head != null) {
                    renderPet(graphics, x, y, scale, yaw, pitch, head)
                    if (tag != null && cfg.playerModelShowPetNameTag) renderPetNameTag(graphics, x, y, scale, tag)
                }
            }
            if (cfg.playerModelShowEquipment) {
                val items = CurrentEquipment.items() ?: if (sample) CurrentEquipment.sampleItems() else null
                if (items != null) renderEquipment(graphics, x, y, scale, items)
            }
        } catch (e: Exception) {
            // Safety catch: an invalid render state must never take the game down with it.
        }
    }

    /**
     * Reimplementation of vanilla's InventoryScreen.extractEntityInInventoryFollowsMouse that
     * additionally lets us suppress fields of the extracted render state. [yaw] and [pitch] are
     * the angles of vanilla's look-at math.
     */
    private fun renderAvatar(
        graphics: GuiGraphicsExtractor,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        size: Int,
        yaw: Float,
        pitch: Float,
        entity: LivingEntity
    ) {
        // Allocated fresh on every submission on purpose: GuiGraphicsExtractor.entity stores
        // these by reference in the deferred GuiRenderState queue, so pooling them into fields
        // would let one submission mutate another's transform (the HUD and the editor screen
        // both submit within a single frame). Do not "optimize" these away.
        val pitchRot = Quaternionf().rotateX(pitch * LOOK_STRENGTH * RAD_PER_DEG)
        val bodyFlip = Quaternionf().rotateZ(BODY_FLIP_ANGLE).mul(pitchRot)

        val state = Minecraft.getInstance().entityRenderDispatcher
            .getRenderer(entity)
            .createRenderState(entity, 1.0f)
        avatarStates.add(state)

        state.shadowPieces.clear()
        state.outlineColor = EntityRenderState.NO_OUTLINE
        // The HUD avatar never burns, even while the real player is on fire.
        state.displayFireAnimation = false
        // The room to either side the name needs, in GUI pixels from the avatar's middle.
        var tagHalfWidth = 0
        if (AlpakaConfig.instance.playerModelShowNameTag && !entity.isInvisible) {
            // Vanilla never gives the camera entity a name, so the extracted state only has one
            // when another mod shows the player their own tag in the world. The HUD's switch does
            // not depend on that, so the name and where it goes are filled in here. The place is
            // set back to the avatar's size, which is always 1.
            val name = entity.displayName
            state.nameTag = name
            state.nameTagAttachment = entity.attachments
                .getNullable(EntityAttachment.NAME_TAG, 0, entity.getYRot(1.0f))
                ?.scale(1.0 / entity.scale)
            tagHalfWidth = nameTagHalfWidth(name, size)
        } else {
            // Without the tag only the model is drawn. The line below the name (health on Hypixel)
            // is a field of its own that vanilla draws even without a name, so it has to go too.
            state.nameTag = null
            state.scoreText = null
        }

        if (state is LivingEntityRenderState) {
            val cfg = AlpakaConfig.instance
            if (cfg.playerModelDisableMovement) freezeMovementPose(state, entity)
            if (cfg.playerModelHideArmor) hideArmor(state)
            // Replaces the player's own attack progress with our stretched one, always: at vanilla
            // speed the arm snaps through its arc too fast to read on an avatar this small.
            // swingAnimation is the 0..1 value the humanoid model derives the whole arm arc from; it
            // only animates while a swing is set, which the real one no longer is once it ended.
            if (state is ArmedEntityRenderState) {
                state.swingAnimation = slowSwingProgress()
                if (slowSwingActive && state.currentSwing == null) {
                    state.currentSwing = LivingEntity.SwingDescription(
                        InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, SwingAnimation.DEFAULT.duration())
                }
            }

            state.bodyRot = 180.0f + yaw * LOOK_STRENGTH
            state.yRot = yaw * LOOK_STRENGTH
            state.xRot = if (state.pose != Pose.FALL_FLYING) -pitch * LOOK_STRENGTH else 0.0f
            state.boundingBoxWidth /= state.scale
            state.boundingBoxHeight /= state.scale
            state.scale = 1.0f
        }

        val sideRoom = maxOf(0, tagHalfWidth - (x1 - x0) / 2)
        graphics.entity(
            state,
            size.toFloat(),
            Vector3f(0.0f, state.boundingBoxHeight / 2.0f + Y_OFFSET, 0.0f),
            bodyFlip,
            pitchRot,
            // A long name with its rank is wider than the padded box and would be cut at both ends.
            // Growing both sides alike keeps the middle, and with it the avatar, where it is.
            x0 - sideRoom,
            y0,
            x1 + sideRoom,
            y1
        )
    }

    /** Half of what the avatar's name tag takes up on screen, in GUI pixels, with a little to spare. */
    private fun nameTagHalfWidth(name: Component, size: Int): Int {
        val cfg = AlpakaConfig.instance
        // Custom Name Tag draws the avatar's tag too, in the size set there.
        val tagScale = if (cfg.customNameTagEnabled) maxOf(1.0f, cfg.nameTagScale) else 1.0f
        val width = Minecraft.getInstance().font.width(name) + 2 * AVATAR_TAG_MARGIN
        return ceil(width * AVATAR_TAG_SCALE * tagScale * size / 2.0f).toInt()
    }

    private const val PET_STAND_ID = -0x414C51

    /** The stand the pet is drawn as, one per world; see [renderPet]. */
    private var petStand = WeakReference<ArmorStand>(null)

    private fun petStand(level: ClientLevel): ArmorStand {
        petStand.get()?.let { if (it.level() === level) return it }
        // Never added to the world: it only exists to be asked for a render state. That asks for
        // its id, which an entity only has once the world gave it one; a negative one is never a
        // real entity's.
        return ArmorStand(level, 0.0, 0.0, 0.0).also {
            it.id = PET_STAND_ID
            petStand = WeakReference(it)
        }
    }

    /**
     * Draws the pet beside the avatar as the game draws it in the world: Hypixel's pets are small,
     * invisible armor stands that wear the pet's head. So this is a real armor stand's render state
     * with exactly that set on it, drawn by vanilla's own renderer, and the head comes out in the
     * size, the shading and the skin it has next to the player. It faces the way the avatar does
     * and rises and falls like a pet following its player.
     *
     * It gets a rect of its own beside the avatar's: vanilla draws one entity per rect. The view is
     * the same for both (no perspective, the same angles, vanilla's full light), so it reads as
     * one scene.
     */
    private fun renderPet(
        graphics: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        size: Int,
        yaw: Float,
        pitch: Float,
        head: ResolvableProfile
    ) {
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val stand = petStand(level)
        val state = mc.entityRenderDispatcher.getRenderer(stand).createRenderState(stand, 1.0f)
        if (state !is ArmorStandRenderState) return

        state.shadowPieces.clear()
        state.outlineColor = EntityRenderState.NO_OUTLINE
        state.displayFireAnimation = false
        state.nameTag = null
        // Invisible to the player means the body is not drawn at all, only what the stand wears.
        state.isInvisible = true
        state.isInvisibleToPlayer = true
        state.isSmall = true
        state.isBaby = true
        state.headItem.clear()
        state.wornHeadType = SkullBlock.Types.PLAYER
        state.wornHeadProfile = head
        state.bodyRot = 180.0f + yaw * LOOK_STRENGTH

        // Fresh per submission, as in renderAvatar: the queue keeps them by reference.
        val pitchRot = Quaternionf().rotateX(pitch * LOOK_STRENGTH * RAD_PER_DEG)
        val bodyFlip = Quaternionf().rotateZ(BODY_FLIP_ANGLE).mul(pitchRot)

        // The bob moves the stand inside its rect instead of the rect itself: a rect sits on whole
        // GUI pixels, and at this size the head would visibly step from one to the next.
        val phase = (System.currentTimeMillis() % PET_BOB_PERIOD_MS) / PET_BOB_PERIOD_MS.toFloat()
        val bob = sin(phase * 2.0f * Math.PI.toFloat()) * PET_BOB_BLOCKS

        val centerX = x + (size * PET_OFFSET_X).toInt()
        val centerY = y - (size * PET_OFFSET_Y).toInt()
        val half = (size * PET_RENDER_HALF_SIZE).toInt()
        graphics.entity(
            state,
            size.toFloat(),
            Vector3f(0.0f, PET_HEAD_HEIGHT + bob, 0.0f),
            bodyFlip,
            pitchRot,
            centerX - half,
            centerY - half,
            centerX + half,
            centerY + half
        )
    }

    /**
     * The pet's name tag above it, drawn like the avatar's: the text alone, without a shadow or the
     * dark band the world puts behind name tags. It is drawn flat on the HUD rather than with the
     * pet's model, whose rect would cut a name wider than the head off at both ends.
     */
    private fun renderPetNameTag(graphics: GuiGraphicsExtractor, x: Int, y: Int, size: Int, tag: Component) {
        val mc = Minecraft.getInstance()
        val font = mc.font
        val textScale = size * NAME_TAG_SCALE
        val width = font.width(tag)
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate((x + size * PET_OFFSET_X), (y - size * PET_TAG_BOTTOM))
        pose.scale(textScale, textScale)
        // The line ends on the anchor, as vanilla's name tag line does.
        val left = -width / 2
        val top = -font.lineHeight
        graphics.text(font, tag, left, top, -1, false)
        pose.popMatrix()
    }

    /**
     * The equipment in a column left of the avatar, necklace on top and gloves at the bottom, as
     * the game lists it, with no background. An empty slot, or one not known yet
     * ([CurrentEquipment] has not seen it), stays a gap, so the others keep their places.
     */
    private fun renderEquipment(graphics: GuiGraphicsExtractor, x: Int, y: Int, size: Int, items: Array<ItemStack?>) {
        val column = equipmentLayout(x, y, size)
        val factor = column.itemSize / 16
        val pose = graphics.pose()
        for ((i, stack) in items.withIndex()) {
            if (stack == null || stack.isEmpty) continue
            val top = column.top + column.pitch * i
            if (factor == 1) {
                graphics.item(stack, column.left, top)
                continue
            }
            pose.pushMatrix()
            pose.translate(column.left.toFloat(), top.toFloat())
            pose.scale(factor.toFloat(), factor.toFloat())
            graphics.item(stack, 0, 0)
            pose.popMatrix()
        }
    }

    /**
     * The equipment column for an avatar of [scale] at ([x], [y]). An item is drawn at 16 pixels or
     * a whole multiple of it and starts on a whole pixel: at any other size or between pixels its
     * texels come out unevenly wide, some one pixel and some two. So the item takes the multiple
     * of 16 nearest to the size the scale asks for, and the step grows with it when it has to.
     */
    private fun equipmentLayout(x: Int, y: Int, scale: Int): EquipmentLayout {
        val itemSize = 16 * maxOf(1, Math.round(scale * EQUIP_ITEM_SIZE / 16.0f))
        val pitch = maxOf(Math.round(scale * EQUIP_PITCH), itemSize + 1)
        val height = pitch * (EQUIPMENT_SLOTS - 1) + itemSize
        return EquipmentLayout(
            x - Math.round(scale * EQUIP_RIGHT_X) - itemSize,
            Math.round(y - scale * EQUIP_CENTER_Y - height / 2.0f),
            itemSize,
            pitch
        )
    }

    /**
     * Watches the player's swing and restarts a wall-clock timer whenever a new swing
     * begins, so the avatar's arm can be animated on our own slower schedule.
     *
     * Called once per frame from [render]. Repeat calls within a frame are harmless: the player's
     * swing cannot change between them, so no second swing is detected.
     */
    private fun updateSlowSwing(player: LocalPlayer) {
        // Either a swing starting from rest, or a re-swing mid-arc: both are a new swing object,
        // seen at once rather than when the swing's progress drops a tick or two later.
        val swing = player.currentSwing
        val newSwing = swing != null && swing !== lastSeenSwing
        lastSeenSwing = swing
        val now = System.currentTimeMillis()
        if (newSwing) lastNewSwingAtMs = now

        if (slowSwingActive && now - slowSwingStartMs >= SLOW_SWING_DURATION_MS) {
            slowSwingActive = false
        }

        if (slowSwingActive) {
            // Mid-arc. Remember the click but leave the running arc alone - restarting it here is
            // what used to snap the avatar's arm back to the start and break the smooth motion.
            // This is purely the HUD avatar's animation; the real swing is untouched either way.
            if (newSwing) slowSwingQueued = true
            return
        }

        // A queued swing only gets to chain in if the player is still recently attacking. Without
        // this check, a click made early in the current arc stayed queued for its whole remaining
        // duration, so releasing the button before the arc finished still played one extra arc.
        val queueStillFresh = slowSwingQueued && now - lastNewSwingAtMs <= SLOW_SWING_QUEUE_GRACE_MS
        if (newSwing || queueStillFresh) {
            slowSwingStartMs = now
            slowSwingActive = true
        }
        slowSwingQueued = false
    }

    /** Eased 0..1 progress through the slowed swing, or 0 while idle. */
    private fun slowSwingProgress(): Float {
        if (!slowSwingActive) return 0.0f
        val elapsed = (System.currentTimeMillis() - slowSwingStartMs).toFloat()
        val progress = (elapsed / SLOW_SWING_DURATION_MS).coerceIn(0.0f, 1.0f)
        // Smoothstep, so the arm eases into and out of the arc instead of starting and
        // stopping at full angular speed.
        return progress * progress * (3.0f - 2.0f * progress)
    }

    /**
     * Clears every render-state field the armor layers read, which is equivalent to emptying
     * the player's armor slots before extraction but leaves the live entity untouched.
     *
     * HumanoidArmorLayer, WingsLayer and CapeLayer read only the four *Equipment fields; a
     * skull or block worn on the head is rendered from headItem/wornHead* on the living state
     * instead. EquipmentSlot.BODY is read by no humanoid layer, so it needs no handling.
     */
    private fun hideArmor(state: LivingEntityRenderState) {
        state.headItem.clear()
        state.wornHeadType = null
        state.wornHeadProfile = null

        if (state is HumanoidRenderState) {
            state.headEquipment = ItemStack.EMPTY
            state.chestEquipment = ItemStack.EMPTY
            state.legsEquipment = ItemStack.EMPTY
            state.feetEquipment = ItemStack.EMPTY
        }
    }

    /**
     * Resets every pose/orientation field driven by the player's current movement so the HUD
     * avatar always shows a plain standing pose - not just while swimming, but also while
     * sneaking, riding a minecart/boat/horse, gliding, upside-down, etc.
     */
    private fun freezeMovementPose(state: LivingEntityRenderState, entity: LivingEntity) {
        state.pose = Pose.STANDING
        state.walkAnimationPos = 0.0f
        state.walkAnimationSpeed = 0.0f
        state.isInWater = false
        state.isUpsideDown = false
        state.isAutoSpinAttack = false

        // The avatar's vertical placement is derived from boundingBoxHeight (see renderAvatar),
        // and the live hitbox shrinks with the pose - 1.5 crouching, 0.6 swimming, versus 1.8
        // standing - which would slide the avatar up and down. Pin it to the standing hitbox.
        // getDimensions() already applies the entity's scale, matching how the renderer fills
        // these fields, so the caller's later divide-by-scale still yields the base size.
        val standing = entity.getDimensions(Pose.STANDING)
        state.boundingBoxWidth = standing.width()
        state.boundingBoxHeight = standing.height()
        state.eyeHeight = standing.eyeHeight()

        if (state is HumanoidRenderState) {
            state.swimAmount = 0.0f
            state.isCrouching = false
            state.isFallFlying = false
            state.isVisuallySwimming = false
            state.isPassenger = false
            state.elytraRotX = 0.0f
            state.elytraRotY = 0.0f
            state.elytraRotZ = 0.0f
        }

        if (state is AvatarRenderState) {
            state.fallFlyingTimeInTicks = 0.0f
            state.shouldApplyFlyingYRot = false
            state.flyingYRot = 0.0f
        }
    }
}
