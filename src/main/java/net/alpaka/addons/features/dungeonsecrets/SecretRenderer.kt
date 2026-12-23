package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.blockoverlay.BlockOverlayRenderTypes
import net.alpaka.addons.features.dungeon.render.SolverColors
import net.alpaka.addons.features.dungeon.render.SolverDraw
import net.alpaka.addons.features.dungeon.room.RoomFrame
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.minecraft.client.gui.Font
import net.minecraft.util.Mth
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Draws a room's marks: every open one, or a route's step with its way, its helpers and the steps
 * after it dimmed. Unlike the solvers it draws through walls, like the other route mods: a route
 * leads around corners, and most secrets lie behind one. Only the player's own room is drawn.
 */
object SecretRenderer {
    private const val BOX_WIDTH = 2.5f
    private const val PATH_WIDTH = 3.0f
    private const val LABEL_SCALE = 1.1f
    /** Up to here a label keeps its size in the world; further away it grows to stay readable. */
    private const val LABEL_NEAR = 8.0
    /** How much of a color the first step ahead keeps, and each one after it of the one before. */
    private const val AHEAD_DIM = 0.45f
    private const val TEXT = 0xFFFFFFFF.toInt()
    /** Behind a label, as on a waypoint's: it may stand in front of any wall. */
    private const val LABEL_BACKGROUND = 0x50000000

    private val draw = SolverDraw()

    fun submit(context: LevelRenderContext, run: RoomRun, frame: RoomFrame, bounds: AABB?, complete: Boolean) {
        val camera = context.levelState().cameraRenderState.pos
        val cfg = AlpakaConfig.instance
        draw.clear()
        draw.clip(bounds)
        val route = run.route
        if (route == null) {
            for (id in run.open()) {
                val point = run.targets[id]
                val type = run.kind(id)
                // Once every secret is found only a fairy soul is still worth a mark.
                if (complete && type != SecretType.FAIRY_SOUL || !shown(type, cfg)) continue
                mark(point, type, frame, cfg, 1f, camera, label(point, type))
            }
        } else {
            var strength = 1f
            var left = 1 + Math.round(cfg.dungeonSecretsStepsAhead).coerceIn(0, 3)
            for (index in run.step until route.size) {
                if (left == 0) break
                if (run.isFound(index)) continue
                step(route[index], index, route.size, run, frame, cfg, strength, camera)
                strength *= AHEAD_DIM
                left--
            }
        }
        draw.submit(context, layers())
    }

    /** The mod's layers without the depth test; NoSeeThroughRenderingTest allows them here only. */
    private fun layers() = SolverDraw.Layers(BlockOverlayRenderTypes.noDepthQuads(), BlockOverlayRenderTypes.noDepthLines(),
        BlockOverlayRenderTypes.noDepthLines(), Font.DisplayMode.SEE_THROUGH, LABEL_BACKGROUND)

    private fun step(step: RouteStep, index: Int, count: Int, run: RoomRun, frame: RoomFrame, cfg: AlpakaConfig, strength: Float, camera: Vec3) {
        val current = strength == 1f
        if (cfg.dungeonSecretsPath && step.path.size > 1) {
            val way = step.path.map { Vec3.atCenterOf(frame.toWorld(it.x, it.y, it.z)) }
            draw.path(way, dim(cfg.dungeonSecretsPathColor, strength), PATH_WIDTH)
        }
        for (helper in step.helpers) {
            if (!shown(helper.type, cfg)) continue
            // A wall is mined block by block; its name on every one of them would be a heap of text.
            val text = if (current && helper.type != SecretType.STONK) label(helper, helper.type) else ""
            mark(helper, helper.type, frame, cfg, strength, camera, text)
        }
        if (cfg.dungeonSecretsShowPearls) for (pearl in step.pearls) pearl(pearl, frame, cfg, strength, current, camera)
        val type = run.kind(index)
        mark(step.target, type, frame, cfg, strength, camera, "${index + 1}/$count ${label(step.target, type)}".trim())
    }

    private fun mark(point: SecretPoint, type: SecretType, frame: RoomFrame, cfg: AlpakaConfig, strength: Float, camera: Vec3, text: String) {
        val block = AABB(frame.toWorld(point.x, point.y, point.z))
        val box = when (type) {
            // These are no blocks: a smaller box where they are.
            SecretType.ITEM, SecretType.BAT, SecretType.PRINCE, SecretType.EXIT -> block.deflate(0.2)
            else -> block.inflate(SolverDraw.BLOCK_INFLATE)
        }
        val color = dim(color(type, cfg), strength)
        draw.filled(box, SolverColors.fill(color))
        draw.outline(box, color, BOX_WIDTH)
        if (text.isNotEmpty()) text(Vec3(block.center.x, block.maxY + 0.45, block.center.z), text, cfg, strength, camera)
    }

    /** The spot to stand on, and which way to look from it as numbers; nothing turns the camera. */
    private fun pearl(pearl: PearlThrow, frame: RoomFrame, cfg: AlpakaConfig, strength: Float, current: Boolean, camera: Vec3) {
        val at = frame.toWorld(Vec3(pearl.x, pearl.y, pearl.z))
        val spot = AABB(at.x - 0.3, at.y + 0.01, at.z - 0.3, at.x + 0.3, at.y + 0.06, at.z + 0.3)
        val color = dim(cfg.dungeonSecretsHelperColor, strength)
        draw.filled(spot, SolverColors.fill(color))
        draw.outline(spot, color, BOX_WIDTH)
        if (!current) return
        text(at.add(0.0, 0.7, 0.0), String.format(Locale.ROOT, "Pearl: Yaw %.1f, Pitch %.1f", worldYaw(pearl.yaw, frame.rotation()), pearl.pitch),
            cfg, strength, camera)
    }

    private fun text(at: Vec3, text: String, cfg: AlpakaConfig, strength: Float, camera: Vec3) {
        if (!cfg.dungeonSecretsLabels) return
        val far = max(1.0, sqrt(at.distanceToSqr(camera)) / LABEL_NEAR).toFloat()
        draw.text(at, text, SolverColors.scaleAlpha(TEXT, max(0.6f, strength)), LABEL_SCALE * cfg.dungeonSecretsLabelScale * far)
    }

    private fun dim(argb: Int, strength: Float) = if (strength == 1f) argb else SolverColors.scaleAlpha(argb, strength)

    private fun label(point: SecretPoint, type: SecretType) = point.title.ifEmpty { type.label }

    /** A yaw written for the room unturned, as F3 shows it in the room as it stands. */
    fun worldYaw(yaw: Float, rotation: Rotation): Float = Mth.wrapDegrees(yaw + when (rotation) {
        Rotation.NONE -> 0f
        Rotation.CLOCKWISE_90 -> 90f
        Rotation.CLOCKWISE_180 -> 180f
        Rotation.COUNTERCLOCKWISE_90 -> 270f
    })

    private fun shown(type: SecretType, cfg: AlpakaConfig) = when (type) {
        SecretType.CHEST -> cfg.dungeonSecretsShowChests
        SecretType.ITEM -> cfg.dungeonSecretsShowItems
        SecretType.BAT -> cfg.dungeonSecretsShowBats
        SecretType.ESSENCE, SecretType.KEY -> cfg.dungeonSecretsShowEssences
        SecretType.CLICK, SecretType.SECRET, SecretType.PRINCE, SecretType.OTHER -> cfg.dungeonSecretsShowOthers
        SecretType.LEVER -> cfg.dungeonSecretsShowLevers
        SecretType.ENTRANCE -> cfg.dungeonSecretsShowEntrances
        SecretType.SUPERBOOM -> cfg.dungeonSecretsShowSuperbooms
        SecretType.STONK -> cfg.dungeonSecretsShowMines
        SecretType.ETHERWARP -> cfg.dungeonSecretsShowEtherwarps
        SecretType.PEARL -> cfg.dungeonSecretsShowPearls
        SecretType.FAIRY_SOUL -> cfg.dungeonSecretsShowFairySouls
        SecretType.EXIT -> true
    }

    private fun color(type: SecretType, cfg: AlpakaConfig) = when (type) {
        SecretType.CHEST -> cfg.dungeonSecretsChestColor
        SecretType.ITEM -> cfg.dungeonSecretsItemColor
        SecretType.BAT -> cfg.dungeonSecretsBatColor
        SecretType.ESSENCE, SecretType.KEY -> cfg.dungeonSecretsEssenceColor
        SecretType.CLICK, SecretType.SECRET, SecretType.PRINCE, SecretType.OTHER -> cfg.dungeonSecretsOtherColor
        SecretType.LEVER -> cfg.dungeonSecretsLeverColor
        SecretType.SUPERBOOM -> cfg.dungeonSecretsSuperboomColor
        SecretType.ETHERWARP -> cfg.dungeonSecretsEtherwarpColor
        SecretType.ENTRANCE, SecretType.STONK, SecretType.PEARL, SecretType.FAIRY_SOUL, SecretType.EXIT -> cfg.dungeonSecretsHelperColor
    }
}
