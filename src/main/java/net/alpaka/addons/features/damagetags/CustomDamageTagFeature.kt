package net.alpaka.addons.features.damagetags

import net.alpaka.addons.client.gui.AlpakaStyle
import com.mojang.blaze3d.vertex.PoseStack
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.slayer.SlayerBossNameTag
import net.alpaka.addons.features.slayer.SlayerType
import net.alpaka.addons.utils.AlpakaPerf
import net.alpaka.addons.utils.DungeonState
import net.alpaka.addons.utils.EntityCache
import net.alpaka.addons.utils.ExpiringIds
import net.alpaka.addons.utils.SkyblockUtils
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.util.ARGB
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.entity.EntityTypeTest
import java.util.Locale
import kotlin.math.sin

/**
 * Draws Hypixel's damage splashes itself: each number pops up with a little overshoot, drifts
 * upwards, and fades out, colored with a gradient across its digits. Crits and normal hits each
 * get their own pair of colors.
 *
 * Purely a picture. Hypixel's splash is an invisible armor stand with the number as its name; that
 * name tag is hidden (see [DamageTagFeature.shouldHideNameTag]) and a copy of the number is drawn
 * where it stood. Nothing is sent and nothing about the fight changes.
 * The copy shows through walls, like a nameplate seen through a wall, but solid.
 *
 * Splashes are found on the client tick, as young armor stands whose name reads as a damage number,
 * each taken once. From then on the copy lives on its own clock, so it animates the same however
 * long Hypixel keeps the stand around.
 */
object CustomDamageTagFeature {

    const val DUNGEON_SHOW = 0
    const val DUNGEON_HIDE_BOSS_ROOM = 1
    const val DUNGEON_HIDE_EVERYWHERE = 2

    /** Names for the config slider, indexed by the DUNGEON_* constants. */
    @JvmField
    val DUNGEON_MODE_NAMES = arrayOf("Never", "Boss Room", "Whole Run")

    /** The slayer bosses' names, from every slayer. */
    private val SLAYER_BOSS_NAMES: Array<String> =
        SlayerType.values().flatMap { it.bossNames.asIterable() }.toTypedArray()

    /**
     * The Blaze boss's demons, which take damage as the boss does. Their names are circled letters
     * no other mob uses, so the name alone settles it.
     */
    private val DEMON_NAMES = arrayOf("ⓆⓊⒶⓏⒾⒾ", "ⓉⓎⓅⒽⓄⒺⓊⓈ")

    /** How far from a splash a slayer boss's name tag may be for the splash to count as the boss's. */
    private const val BOSS_RADIUS_XZ = 4.5
    private const val BOSS_RADIUS_Y = 5.0

    const val FORMAT_ORIGINAL = 0
    const val FORMAT_COMPACT = 1
    const val FORMAT_FULL = 2

    /** Names for the config slider, indexed by the FORMAT_* constants. */
    @JvmField
    val FORMAT_NAMES = arrayOf("Hypixel's", "1.2M", "1,234,567")

    /** Vanilla's `EntityRenderer.NAMETAG_SCALE`: world units per text pixel. */
    private const val TEXT_SCALE = 0.025f

    /** Vanilla lifts a name tag half a block above the entity. */
    private const val NAME_TAG_LIFT = 0.5

    /** A stand older than this when first seen is not a fresh splash: the hit happened before we looked. */
    private const val MAX_DETECT_AGE_TICKS = 20

    /** How long the pop at the start takes. */
    private const val POP_MS = 220f

    /** The share of the lifetime at the end over which the tag fades out. */
    private const val FADE_SHARE = 0.4f

    /** Crits are drawn this much larger than normal hits. */
    private const val CRIT_SCALE = 1.25f

    /** Upper bound on tags in the air at once; the oldest goes first. */
    private const val MAX_TAGS = 64

    /** How long a stand's id is remembered after its tag was taken, so it is never taken twice. */
    private const val SEEN_MEMORY_MS = 30_000L

    private const val LOVE_HEART = "❤"

    private const val FULL_BRIGHT = 0xF000F0

    /** Below this alpha the font treats the color as opaque, so the tag is simply not drawn. */
    private const val MIN_ALPHA = 8

    private class Tag(
        val x: Double, val y: Double, val z: Double,
        val text: String,
        val crit: Boolean,
        val bornMs: Long,
    ) {
        /** Fixed per tag so a stack of hits on one spot fans out instead of piling up. */
        val driftX = (Math.random() - 0.5) * 0.35
        val driftZ = (Math.random() - 0.5) * 0.35

        /**
         * The still gradient last built for this tag, and the two colors it was built from. Only used while
         * Flowing Gradient is off, when the gradient cannot change unless the colors do.
         */
        var gradient: FormattedCharSequence? = null
        var gradientStart = 0
        var gradientEnd = 0

        /**
         * The text's width and the font generation it was measured in. The gradient only colors the
         * characters, which never changes a width, so it is measured once per tag and again only
         * after a resource reload changed the glyphs.
         */
        var width = 0
        var widthGeneration = -1
    }

    private val tags = ArrayDeque<Tag>()
    /** Splash stands already looked at, for [SEEN_MEMORY_MS]; expired from the oldest, not walked whole. */
    private val seen = ExpiringIds()

    @JvmStatic
    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            val t = AlpakaPerf.begin(AlpakaPerf.Section.DAMAGE_TAGS_TICK)
            try {
                tick(mc)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.DAMAGE_TAGS_TICK, t)
            }
        }
        LevelRenderEvents.COLLECT_SUBMITS.register { context ->
            // Nothing to draw on nearly every frame: skip the timing too.
            if (tags.isEmpty()) return@register
            val t = AlpakaPerf.begin(AlpakaPerf.Section.DAMAGE_TAGS)
            try {
                submit(context)
            } finally {
                AlpakaPerf.end(AlpakaPerf.Section.DAMAGE_TAGS, t)
            }
        }
    }

    @JvmStatic
    fun reset() {
        tags.clear()
        seen.clear()
        bossTags.clear()
    }

    /**
     * Puts a handful of sample splashes in front of the player, from "/alpakadebug damagetags":
     * the only way to see them without hitting something on SkyBlock.
     */
    @JvmStatic
    fun spawnPreview() {
        val player = Minecraft.getInstance().player ?: return
        val look = player.lookAngle
        val baseX = player.x + look.x * 3.0
        val baseY = player.eyeY - 0.6
        val baseZ = player.z + look.z * 3.0
        val now = System.currentTimeMillis()
        // Number, crit, marks.
        val samples = listOf(
            Triple("1,234", false, ""), Triple("48,920", true, ""), Triple("139k", false, "✷"),
            Triple("2,417,880", true, LOVE_HEART), Triple("873", false, LOVE_HEART),
        )
        for ((i, sample) in samples.withIndex()) {
            val text = format(sample.first) + sample.third
            add(Tag(baseX + (i - 2) * 0.5, baseY, baseZ, text, sample.second, now + i * 150L))
        }
    }

    private fun tick(mc: Minecraft) {
        val cfg = AlpakaConfig.instance
        val now = System.currentTimeMillis()
        val lifetime = cfg.customDamageTagDurationMs.toLong()
        // Explicit iterator loop avoids allocating a capturing predicate lambda every tick.
        if (tags.isNotEmpty()) {
            val it = tags.iterator()
            while (it.hasNext()) {
                if (now - it.next().bornMs > lifetime) it.remove()
            }
        }
        if (!seen.isEmpty()) seen.expire(now, SEEN_MEMORY_MS)

        val level = mc.level
        if (!cfg.customDamageTagsEnabled || level == null || !SkyblockUtils.isOnSkyblock()) return
        val hiddenInDungeon = when (cfg.customDamageTagDungeonMode) {
            DUNGEON_HIDE_EVERYWHERE -> DungeonState.inDungeon()
            DUNGEON_HIDE_BOSS_ROOM -> DungeonState.inBossRoom
            else -> false
        }

        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || entity.tickCount > MAX_DETECT_AGE_TICKS) continue
            if (seen.contains(entity.id)) continue
            val splash = DamageTagFeature.parseSplash(entity) ?: continue
            seen.add(entity.id, now)
            // Only Show Crit Damage still applies: a hidden non-crit gets no replacement either.
            if (!splash.crit && cfg.onlyCritDamageEnabled) continue
            // Hypixel's own splash stays hidden either way; these only decide whether ours is drawn.
            if (hiddenInDungeon) continue
            if (cfg.customDamageTagHideNearSlayerBoss && nearSlayerBoss(level, entity)) continue
            // The marks stay on the copy: they tell a doubled hit or magic damage apart.
            val text = format(splash.number) + splash.marks
            add(Tag(entity.x, entity.y + entity.bbHeight + NAME_TAG_LIFT, entity.z, text, splash.crit, now))
        }
    }

    /**
     * Whether a slayer boss stands next to this splash, judged by the boss's name tag: what
     * SkyHanni's "Hide Damage Splashes Near Slayer Boss" checks, any player's boss included.
     * [SlayerBossNameTag] keeps out the summoning mobs that share a boss's name.
     */
    private fun nearSlayerBoss(level: ClientLevel, splash: ArmorStand): Boolean {
        val box = splash.boundingBox.inflate(BOSS_RADIUS_XZ, BOSS_RADIUS_Y, BOSS_RADIUS_XZ)
        // Stops at the first boss tag instead of collecting every match.
        return level.hasEntities(ARMOR_STANDS, box) { stand ->
            val name = stand.customName
            name != null && isBossTag(stand.id, name)
        }
    }

    /**
     * Whether a stand's name is a slayer boss or demon tag, remembered with the name object it was
     * read from: in an AoE fight the same stands sit in every splash's box, and a name only changes
     * when the server sends a new object. Client thread only; cleared on a world change.
     */
    private fun isBossTag(id: Int, name: Component): Boolean {
        val cached = bossTags.get(id)
        if (cached != null && cached.name === name) return cached.boss
        val text = SkyblockUtils.cleanColor(name.string)
        val boss = SlayerBossNameTag.isBoss(text, SLAYER_BOSS_NAMES) || DEMON_NAMES.any { text.contains(it) }
        if (bossTags.size() >= BOSS_TAG_CACHE_LIMIT) bossTags.clear()
        bossTags.put(id, BossTag(name, boss))
        return boss
    }

    private val ARMOR_STANDS: EntityTypeTest<Entity, ArmorStand> = EntityTypeTest.forClass(ArmorStand::class.java)

    private class BossTag(val name: Component, val boss: Boolean)
    private val bossTags = EntityCache<BossTag>()
    private const val BOSS_TAG_CACHE_LIMIT = 1024

    private fun add(tag: Tag) {
        if (tags.size >= MAX_TAGS) tags.removeFirst()
        tags.addLast(tag)
    }

    private fun submit(context: LevelRenderContext) {
        if (tags.isEmpty()) return
        // Not gated on the setting: with it off, only preview tags are ever added.
        val cfg = AlpakaConfig.instance

        val camera = context.levelState().cameraRenderState
        val poseStack = context.poseStack()
        val out = context.submitNodeCollector().order(1)
        val font = Minecraft.getInstance().font
        val now = System.currentTimeMillis()
        val lifetime = cfg.customDamageTagDurationMs.toFloat()
        val time = (now % 3_600_000L) / 1000.0
        val generation = AlpakaStyle.fontGeneration

        val critChroma = cfg.customDamageTagCritChroma
        val normalChroma = cfg.customDamageTagNormalChroma
        val critRainbowOn = critChroma != null && critChroma.enabled
        val normalRainbowOn = normalChroma != null && normalChroma.enabled
        val critStart = cfg.customDamageTagCritStart
        val critEnd = if (cfg.customDamageTagCritGradient) cfg.customDamageTagCritEnd else critStart
        val normalStart = cfg.customDamageTagNormalStart
        val normalEnd = if (cfg.customDamageTagNormalGradient) cfg.customDamageTagNormalEnd else normalStart
        val flowing = cfg.customDamageTagFlowingGradient

        // Build per-frame shared Style tables once for all tags (instead of per-tag per-char allocations).
        var critMaxLen = 0
        var normalMaxLen = 0
        for (tag in tags) {
            val len = tag.text.length
            if (tag.crit) {
                if (len > critMaxLen) critMaxLen = len
            } else {
                if (len > normalMaxLen) normalMaxLen = len
            }
        }
        val critRainbowStyles = if (critRainbowOn && critMaxLen > 0) {
            val shift = critChroma.shift(now)
            Array(critMaxLen) { i -> Style.EMPTY.withColor(critChroma.rgb(shift, i.toDouble())) }
        } else null
        val normalRainbowStyles = if (normalRainbowOn && normalMaxLen > 0) {
            val shift = normalChroma.shift(now)
            Array(normalMaxLen) { i -> Style.EMPTY.withColor(normalChroma.rgb(shift, i.toDouble())) }
        } else null

        // Flowing gradient depends only on (crit, text.length, index) this frame; share per distinct length.
        val critFlowByLen = if (!critRainbowOn && flowing && critMaxLen > 0) arrayOfNulls<Array<Style>>(critMaxLen + 1) else null
        val normalFlowByLen = if (!normalRainbowOn && flowing && normalMaxLen > 0) arrayOfNulls<Array<Style>>(normalMaxLen + 1) else null

        for (tag in tags) {
            val ageMs = (now - tag.bornMs).toFloat()
            if (ageMs < 0f) continue // A staggered preview tag that is not due yet.
            val life = (ageMs / lifetime).coerceIn(0f, 1f)

            val alpha = (fadeAlpha(life) * 255f).toInt()
            if (alpha < MIN_ALPHA) continue

            val rise = cfg.customDamageTagRise * easeOutCubic(life)
            val drift = easeOutCubic(life)
            val scale = TEXT_SCALE * cfg.customDamageTagScale * (if (tag.crit) CRIT_SCALE else 1f) *
                popScale(ageMs, cfg.customDamageTagPopStrength) * (1f - 0.15f * fadeProgress(life))
            if (scale <= 0f) continue

            val text = tag.text
            val start = if (tag.crit) critStart else normalStart
            val end = if (tag.crit) critEnd else normalEnd
            val sequence = if (text.isEmpty()) {
                FormattedCharSequence.EMPTY
            } else if (tag.crit && critRainbowStyles != null) {
                styledSequence(text, critRainbowStyles)
            } else if (!tag.crit && normalRainbowStyles != null) {
                styledSequence(text, normalRainbowStyles)
            } else if (flowing) {
                val table = if (tag.crit) critFlowByLen else normalFlowByLen
                val count = text.length
                val styles = if (table != null) {
                    table[count] ?: flowingStyles(count, start, end, time).also { table[count] = it }
                } else {
                    flowingStyles(count, start, end, time)
                }
                styledSequence(text, styles)
            } else {
                val built = tag.gradient
                if (built != null && tag.gradientStart == start && tag.gradientEnd == end) built
                else gradient(text, start, end).also { tag.gradient = it; tag.gradientStart = start; tag.gradientEnd = end }
            }
            if (tag.widthGeneration != generation) {
                tag.width = font.width(sequence)
                tag.widthGeneration = generation
            }
            val width = tag.width

            poseStack.pushPose()
            poseStack.translate(
                tag.x + tag.driftX * drift - camera.pos.x,
                tag.y + rise - camera.pos.y,
                tag.z + tag.driftZ * drift - camera.pos.z,
            )
            poseStack.rotate(camera.orientation)
            poseStack.scale(scale, -scale, scale)

            val color = ARGB.color(alpha, 0xFFFFFF)
            // Drawn without the depth test, so a wall or the mob itself never cuts a number in half: a
            // splash stands half a block above the hit, and next to a wall it would otherwise end inside it.
            out.submitText(poseStack, -width / 2f, -4f, sequence, cfg.customDamageTagShadow, Font.DisplayMode.SEE_THROUGH, FULL_BRIGHT, color, 0, 0)
            poseStack.popPose()
        }
    }

    private fun flowingStyles(count: Int, start: Int, end: Int, time: Double): Array<Style> =
        Array(count) { index ->
            var position = if (count > 1) index.toFloat() / (count - 1) else 0f
            position = (position + 0.35f * sin(time * 3.0 + index * 0.6).toFloat()).coerceIn(0f, 1f)
            Style.EMPTY.withColor(lerpRgb(start, end, position))
        }

    private fun styledSequence(text: String, styles: Array<Style>): FormattedCharSequence {
        val count = text.length
        return FormattedCharSequence { sink ->
            for (i in 0 until count) {
                if (!sink.accept(i, styles[i], text[i].code)) return@FormattedCharSequence false
            }
            true
        }
    }

    /**
     * The number with each character in its own color, running from [start] to [end].
     *
     * Built straight as the sequence the font draws rather than as a Component read through
     * visualOrderText. A tag only ever holds ASCII digits, ',', '.' and a k/M/B suffix (the damage
     * number pattern or [format]), which read left to right in every language, followed by the
     * splash's marks, symbols that stay where they are at the end of a left-to-right run. So a
     * component tree and an ICU bidi pass per tag per frame could never change the order. Should a
     * tag ever hold other characters, it has to go back through visualOrderText. The styles are worked out up
     * front, so the width pass and the later draw see the same ones.
     */
    private fun gradient(text: String, start: Int, end: Int): FormattedCharSequence {
        val count = text.length
        val styles = Array(count) { index ->
            val position = if (count > 1) index.toFloat() / (count - 1) else 0f
            Style.EMPTY.withColor(lerpRgb(start, end, position))
        }
        return styledSequence(text, styles)
    }

    /**
     * The tag's size over its first moments: it shoots past full size and settles back, by
     * [strength] (0 to 1). At zero it simply grows in.
     */
    private fun popScale(ageMs: Float, strength: Float): Float {
        val t = (ageMs / POP_MS).coerceIn(0f, 1f)
        val overshoot = strength * 3f
        val u = t - 1f
        return 1f + (overshoot + 1f) * u * u * u + overshoot * u * u
    }

    /** 0 until the fade starts, then up to 1 at the end of the lifetime. */
    private fun fadeProgress(life: Float): Float =
        ((life - (1f - FADE_SHARE)) / FADE_SHARE).coerceIn(0f, 1f)

    private fun fadeAlpha(life: Float): Float {
        val f = fadeProgress(life)
        return 1f - f * f
    }

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    /** The number in the chosen format. Hypixel's own compact values ("139k") cannot be expanded and stay. */
    private fun format(number: String): String {
        val mode = AlpakaConfig.instance.customDamageTagFormat
        if (mode == FORMAT_ORIGINAL) return number
        val value = number.replace(",", "").toLongOrNull() ?: return number
        return when (mode) {
            FORMAT_COMPACT -> compact(value)
            else -> String.format(Locale.ROOT, "%,d", value)
        }
    }

    private fun compact(value: Long): String {
        val (divisor, suffix) = when {
            value >= 1_000_000_000L -> 1_000_000_000.0 to "B"
            value >= 1_000_000L -> 1_000_000.0 to "M"
            value >= 1_000L -> 1_000.0 to "k"
            else -> return value.toString()
        }
        val scaled = value / divisor
        val pattern = if (scaled >= 100) "%.0f" else if (scaled >= 10) "%.1f" else "%.2f"
        val digits = String.format(Locale.ROOT, pattern, scaled)
        return (if ('.' in digits) digits.trimEnd('0').trimEnd('.') else digits) + suffix
    }

    private fun lerpRgb(from: Int, to: Int, mix: Float): Int {
        val r = Mth.lerp(mix, ARGB.red(from).toFloat(), ARGB.red(to).toFloat()).toInt()
        val g = Mth.lerp(mix, ARGB.green(from).toFloat(), ARGB.green(to).toFloat()).toInt()
        val b = Mth.lerp(mix, ARGB.blue(from).toFloat(), ARGB.blue(to).toFloat()).toInt()
        return ARGB.color(r, g, b) and 0xFFFFFF
    }

}
