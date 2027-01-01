package net.alpaka.addons.features.dungeonsecrets

import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.blockoverlay.BlockOverlayRenderTypes
import net.alpaka.addons.features.dungeon.render.SolverColors
import net.alpaka.addons.features.dungeon.render.SolverDraw
import net.alpaka.addons.features.dungeon.room.RoomFrame
import net.alpaka.addons.features.waypoints.WaypointRenderer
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
    private const val GUIDE_WIDTH = 2.0f
    /** Closer than this the guide line would only be in the way. */
    private const val GUIDE_FROM = 3.0
    /** From here on a step's label says how far it is. */
    private const val DISTANCE_FROM = 10.0
    /** A standing player's eyes over their feet, and how much of a pearl's direction is drawn. */
    private const val EYES = 1.62
    private const val AIM_LENGTH = 10.0
    private const val LABEL_SCALE = 1.1f
    /** Up to here a label keeps its size in the world; further away it grows to stay readable. */
    private const val LABEL_NEAR = 8.0
    /** How much of a color the first step ahead keeps, and each one after it of the one before. */
    private const val AHEAD_DIM = 0.45f
    private const val TEXT = 0xFFFFFFFF.toInt()
    /** Behind a label, as on a waypoint's: it may stand in front of any wall. */
    private const val LABEL_BACKGROUND = 0x50000000

    private val draw = SolverDraw()

    fun submit(context: LevelRenderContext, run: RoomRun, frame: RoomFrame, bounds: AABB?, complete: Boolean, used: Set<SecretPoint>) {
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
            if (!run.done) {
                val guided = cfg.dungeonSecretsGuide && guide(route[run.step], run, frame, cfg, camera)
                step(route[run.step], run, frame, cfg, camera, used, guided)
            }
            // Of the steps after it only where they end: a second way over the first would hide which one to go.
            var strength = AHEAD_DIM
            var left = Math.round(cfg.dungeonSecretsStepsAhead).coerceIn(0, 3)
            for (index in run.step + 1 until route.size) {
                if (left == 0) break
                if (run.isFound(index)) continue
                target(index, run, frame, cfg, strength, camera)
                strength *= AHEAD_DIM
                left--
            }
        }
        draw.submit(context, layers())
    }

    /** The mod's layers without the depth test; NoSeeThroughRenderingTest allows them here only. */
    private fun layers() = SolverDraw.Layers(BlockOverlayRenderTypes.noDepthQuads(), BlockOverlayRenderTypes.noDepthLines(),
        BlockOverlayRenderTypes.noDepthLines(), Font.DisplayMode.SEE_THROUGH, LABEL_BACKGROUND)

    /** The step to do now: what is left of its way, what is used along it, and where it ends. [guided]: the guide line leads to its next point. */
    private fun step(step: RouteStep, run: RoomRun, frame: RoomFrame, cfg: AlpakaConfig, camera: Vec3, used: Set<SecretPoint>, guided: Boolean) {
        if (cfg.dungeonSecretsPath) for (i in run.pathFrom(guided) until step.way.size)
            draw.line(center(step.way[i - 1], frame), center(step.way[i], frame), wayColor(step, i, cfg), PATH_WIDTH)
        for (helper in step.helpers) {
            if (helper.type == SecretType.ETHERWARP || helper in used || !shown(helper.type, cfg)) continue
            // A wall is mined block by block; its name on every one of them would be a heap of text.
            mark(helper, helper.type, frame, cfg, 1f, camera, if (helper.type == SecretType.STONK) "" else label(helper, helper.type))
        }
        if (cfg.dungeonSecretsShowEtherwarps) for (i in run.nextWarp until step.warps.size) {
            val name = label(step.warps[i], SecretType.ETHERWARP)
            mark(step.warps[i], SecretType.ETHERWARP, frame, cfg, if (i == run.nextWarp) 1f else AHEAD_DIM, camera,
                if (step.warps.size > 1) "$name ${i + 1}" else name)
        }
        if (cfg.dungeonSecretsShowPearls) for (pearl in step.pearls) pearl(pearl, frame, cfg, camera)
        target(run.step, run, frame, cfg, 1f, camera)
    }

    /**
     * From the player to the next point of the way, so there is always one thing to go for; the path
     * goes on from there. False if it cannot be drawn. Right at the point it is left out, but still
     * takes the place of the path's own line there, which would only flash up.
     */
    private fun guide(step: RouteStep, run: RoomRun, frame: RoomFrame, cfg: AlpakaConfig, camera: Vec3): Boolean {
        val from = WaypointRenderer.lineStart() ?: return false
        val to = center(step.way[run.along], frame)
        if (to.distanceToSqr(camera) >= GUIDE_FROM * GUIDE_FROM)
            draw.line(Vec3(from[0], from[1], from[2]), to, wayColor(step, run.along, cfg), GUIDE_WIDTH)
        return true
    }

    private fun wayColor(step: RouteStep, to: Int, cfg: AlpakaConfig) =
        if (to in step.hops) cfg.dungeonSecretsEtherwarpColor else cfg.dungeonSecretsPathColor

    private fun center(point: SecretPoint, frame: RoomFrame) = Vec3.atCenterOf(frame.toWorld(point.x, point.y, point.z))

    private fun target(index: Int, run: RoomRun, frame: RoomFrame, cfg: AlpakaConfig, strength: Float, camera: Vec3) {
        val point = run.targets[index]
        val type = run.kind(index)
        val distance = sqrt(center(point, frame).distanceToSqr(camera))
        val far = if (strength == 1f && distance >= DISTANCE_FROM) " ${WaypointRenderer.shownMetres(distance)}m" else ""
        mark(point, type, frame, cfg, strength, camera, "${index + 1}/${run.targets.size} ${label(point, type)}".trim() + far)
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

    /** The spot to stand on, and which way to look from it, as a line and as numbers; nothing turns the camera. */
    private fun pearl(pearl: PearlThrow, frame: RoomFrame, cfg: AlpakaConfig, camera: Vec3) {
        val at = frame.toWorld(Vec3(pearl.x, pearl.y, pearl.z))
        val spot = AABB(at.x - 0.3, at.y + 0.01, at.z - 0.3, at.x + 0.3, at.y + 0.06, at.z + 0.3)
        val color = cfg.dungeonSecretsHelperColor
        draw.filled(spot, SolverColors.fill(color))
        draw.outline(spot, color, BOX_WIDTH)
        val yaw = worldYaw(pearl.yaw, frame.rotation())
        val eyes = at.add(0.0, EYES, 0.0)
        draw.line(eyes, eyes.add(Vec3.directionFromRotation(pearl.pitch, yaw).scale(AIM_LENGTH)), color, PATH_WIDTH)
        text(at.add(0.0, 0.7, 0.0), String.format(Locale.ROOT, "Pearl: Yaw %.1f, Pitch %.1f", yaw, pearl.pitch), cfg, 1f, camera)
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
