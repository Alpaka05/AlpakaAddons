package net.alpaka.addons.features.cosmetics

import com.google.gson.JsonObject
import com.mojang.serialization.JsonOps
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.config.AlpakaConfig
import net.alpaka.addons.features.cosmetics.RareDrops.Kind
import net.alpaka.addons.features.itemvalue.ItemPrices
import net.alpaka.addons.features.market.ItemIcons
import net.alpaka.addons.features.market.ItemNames
import net.alpaka.addons.features.slayer.SlayerDropTracker
import net.alpaka.addons.features.slayer.SlayerQuestDetector
import net.alpaka.addons.features.slayer.SlayerType
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.LevelLoadingScreen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.item.ItemStackRenderState
import net.minecraft.client.renderer.item.MissingItemModel
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.component.DataComponents
import net.minecraft.core.Holder
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.FormattedText
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.ARGB
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import java.util.Locale
import java.util.Optional
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A rare drop pops up on the screen, plain and big: the item in 3D with a white outline round it,
 * its name over it in its rarity's color and what it sells for under it, both in Minecraft's bold
 * font. It grows in with a swing, throwing off a few pixel sparks, the name follows, the price
 * counts up from nothing; then it sways gently until all of it fades away. Name, price and sparks
 * can each be switched off. Bound to the screen, not the world, so it stays where it is while the
 * player turns, and it is drawn over an open menu too.
 *
 * Which drops count is read off Hypixel's chat lines ([RareDrops]): a slayer's rarest drop, a dye
 * the player finds, a dungeon chest's rare reward, and any other drop, pets included, whose price is
 * known and at least the set minimum. Client-side only: nothing is sent and nobody else sees
 * it. The item and its outline are drawn by [RareDropItemRenderer].
 *
 * The item's look comes by its id in Hypixel's and SkyCofl's item lists ([ItemIcons], [ItemNames]),
 * the price, shown and for the Minimum Value, from the Bazaar or the lowest BIN ([ItemPrices]); both only with
 * Network Features on. A slayer's headline drop looks right without them, from textures that ship
 * with the mod.
 */
object RareDropAnimation {

    /** How long the item takes to grow to its size, and how long to swing round to the front, in seconds. */
    private const val GROW_SECONDS = 0.45f
    private const val SWING_SECONDS = 0.8f

    /** When the item stands there, and the chime starts, in seconds. */
    private const val LAND = 0.12f

    /** When the name comes in, and the price after it, and how long either takes to, in seconds. */
    private const val NAME_AT = 0.45f
    private const val PRICE_AT = 0.9f
    private const val TEXT_SECONDS = 0.2f

    /** How long the price counts up, in seconds. */
    private const val COUNT_SECONDS = 1.2f

    /** How long the sparks fly, in seconds, and how many there are. */
    private const val SPARK_SECONDS = 0.9f
    private const val SPARKS = 26

    /** How long all of it takes to fade away at the end, in seconds. */
    private const val FADE_SECONDS = 0.45f

    /**
     * Where SkyHanni's titles stand by default, in GUI pixels from the top: the big line at three
     * times the text size from 160 down, its subtitle under it, with a few pixels to spare.
     */
    private const val TITLE_TOP = 154f
    private const val TITLE_BOTTOM = 214f

    /** How much of the screen's bottom the hotbar, hearts and armor take, in GUI pixels. */
    private const val HOTBAR_PX = 52f

    /** How big the item is at Size 1, in GUI pixels. */
    private const val ITEM_PX = 60f

    /** How big the name and the price are at Size 1, in times the font's own size. */
    private const val NAME_SCALE = 1.5f
    private const val PRICE_SCALE = 1.75f

    /** The gap between the item and its texts, for an item 1 across. */
    private const val TEXT_GAP = 0.13f

    /** Drops that come while one plays wait their turn; more than this many are let go. */
    private const val QUEUE_MAX = 3

    /** The same item named again this soon is the same drop told twice (a dye from a chest). */
    private const val REPEAT_MS = 10_000L

    /**
     * How long the item's look is looked for while the lists load before it comes in anyway, in
     * seconds: it only comes in once it has something to show.
     */
    private const val RESOLVE_SECONDS = 3f

    private const val GOLD = 0xFFAA00

    /**
     * The chime as the item comes in: a rising major arpeggio on bells, the top note doubled by a
     * chime and the first by an amethyst shimmer. Each note is (seconds after the landing, pitch).
     */
    private val NOTES = floatArrayOf(
        0.00f, 1.0f,
        0.07f, 1.2599f,
        0.14f, 1.4983f,
        0.21f, 2.0f,
    )

    /** SkyBlock's rarities by the color of their names, in SkyCofl's order for pet ids. */
    private val RARITY_COLORS = intArrayOf(0xFFFFFF, 0x55FF55, 0x5555FF, 0xAA00AA, 0xFFAA00, 0xFF55FF)

    /** [samplePrice] stands in for the price of the config's test drops while there is none. */
    private class Drop(val kind: Kind, val name: String, val nameColor: Int, val samplePrice: Double? = null) {
        /** When the drop's turn came; its item is looked for from then on. */
        var queuedNanos = 0L

        /** When the item came in, once its look was found; 0 while it is still looked for. */
        var startNanos = 0L
        var notesPlayed = 0

        /** What it sells for and when that was known, [startNanos] or later; null until then. */
        var price: Double? = null
        var priceNanos = 0L

        val title: Component = Component.literal(name).withStyle(ChatFormatting.BOLD)

        var id: String? = null
        var stack: ItemStack = ItemStack.EMPTY
        val itemState = ItemStackRenderState()

        /** Whether [stack] only stands in for a look still on its way, to be swapped when it comes. */
        var standIn = false

        /** Whether the item and its id are found, so nothing more is looked up. */
        var resolved = false
    }

    private var current: Drop? = null
    private val queue = ArrayDeque<Drop>()
    private val recent = HashMap<String, Long>()
    private var lastLevel: ClientLevel? = null
    private var testIndex = 0

    private val stacks = HashMap<String, ItemStack>()

    @JvmStatic
    fun register() {
        PictureInPictureRendererRegistry.register { RareDropItemRenderer() }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) onChat(message) }
        // Lines another mod's chat filter hides still count: they only never reach the chat.
        ClientReceiveMessageEvents.GAME_CANCELED.register { message, overlay -> if (!overlay) onChat(message) }
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            ScreenEvents.afterExtract(screen).register { _, graphics -> renderOverScreen(graphics) }
        }
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            val level = client.level
            if (level == null) {
                current = null
                queue.clear()
            } else if (level !== lastLevel && AlpakaConfig.instance.rareDropAnimationEnabled) {
                // Each world change keeps the item lists and prices at hand, so a drop's value is
                // known the moment it comes; the prices only ask again once a few minutes old, the
                // lists not at all once in.
                ItemIcons.ready()
                ItemNames.refresh()
                ItemPrices.refresh()
            }
            lastLevel = level
        }
    }

    private fun onChat(message: Component) {
        val cfg = AlpakaConfig.instance
        if (!cfg.rareDropAnimationEnabled) return
        val mc = Minecraft.getInstance()
        if (mc.level == null) return
        val line = SlayerDropTracker.cleanColor(message.string)
        val found = RareDrops.parse(line, mc.user.name) ?: return
        ItemNames.refresh()
        ItemPrices.refresh()
        val color = colorAt(message, found.nameStart)

        var boss = SlayerQuestDetector.currentOrRecent()
        if (boss != null && SlayerDropTracker.isInRift()) boss = SlayerType.VAMPIRE
        val headline = found.kind == Kind.DROP && boss?.rngDropItem?.equals(found.name, ignoreCase = true) == true

        val wanted = when {
            headline -> cfg.rareDropAnimationSlayer
            found.kind == Kind.DYE -> cfg.rareDropAnimationDyes
            found.kind == Kind.DUNGEON -> cfg.rareDropAnimationDungeon
            !cfg.rareDropAnimationValuable -> false
            // Only a known price counts: a drop's tier says little about its worth (Snake Rune I is
            // crazy rare and sells for next to nothing), and one without a price stays quiet.
            else -> {
                val price = ItemPrices.quote(idFor(found.kind, found.name, color))?.price() ?: return
                price >= cfg.rareDropAnimationMinValue * 1_000_000.0
            }
        }
        if (!wanted) return
        show(found.kind, found.name, color)
    }

    private fun show(kind: Kind, name: String, color: Int?, samplePrice: Double? = null) {
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > REPEAT_MS }
        val key = name.lowercase(Locale.ROOT)
        if (key in recent) return
        recent[key] = now

        val drop = Drop(kind, name, color ?: GOLD, samplePrice)
        if (current == null) start(drop) else if (queue.size < QUEUE_MAX) queue.addLast(drop)
    }

    private fun start(drop: Drop) {
        drop.queuedNanos = System.nanoTime()
        current = drop
    }

    /**
     * The config's test button: plays the animation over the menu with a sample drop, a different
     * one each time. Works whether the feature is on or not; needs a world for the item.
     */
    @JvmStatic
    fun test() {
        val mc = Minecraft.getInstance()
        if (mc.level == null || mc.player == null) {
            net.alpaka.addons.features.notification.AlpakaNotifications.send("Rare Drop Animation",
                "Join a world to test the animation.")
            return
        }
        ItemIcons.ready()
        ItemNames.refresh()
        ItemPrices.refresh()
        val sample = SAMPLES[testIndex % SAMPLES.size]
        testIndex++
        recent.remove(sample.name.lowercase(Locale.ROOT))
        current = null
        queue.clear()
        show(sample.kind, sample.name, sample.color, sample.price)
    }

    private class Sample(val kind: Kind, val name: String, val color: Int, val price: Double)

    private val SAMPLES = listOf(
        Sample(Kind.DROP, "Judgement Core", 0xFFAA00, 210_000_000.0),
        Sample(Kind.DYE, "Necron Dye", 0xFFAA00, 95_000_000.0),
        Sample(Kind.DUNGEON, "Necron's Handle", 0xAA00AA, 430_000_000.0),
        Sample(Kind.PET, "Ender Dragon", 0xFFAA00, 550_000_000.0),
        Sample(Kind.DROP, "Smoldering VI", 0x5555FF, 24_000_000.0),
        Sample(Kind.DROP, "High Class Archfiend Dice", 0xFFAA00, 60_000_000.0),
        Sample(Kind.DROP, "Soul of the Omega", 0xFFAA00, 70_000_000.0),
    )

    /**
     * The color of the character at [index] of the line's plain text: the color Hypixel gave the
     * item's name, which is its rarity's. From the line's styles and any color codes inside its text.
     */
    private fun colorAt(message: Component, index: Int): Int? {
        var seen = 0
        val found = message.visit(FormattedText.StyledContentConsumer<Int> { style, text ->
            var color = style.color?.value ?: -1
            var i = 0
            while (i < text.length) {
                if (text[i] == '§' && i + 1 < text.length) {
                    val format = ChatFormatting.getByCode(text[i + 1])
                    if (format == ChatFormatting.RESET) color = style.color?.value ?: -1
                    else if (format != null) TextColor.fromLegacyFormat(format)?.let { color = it.value }
                    i += 2
                    continue
                }
                if (seen == index) return@StyledContentConsumer Optional.of(color)
                seen++
                i++
            }
            Optional.empty()
        }, -1, Style.EMPTY)
        return found.orElse(-1).takeIf { it >= 0 }
    }

    /** The item's market id, for its price and look; null while Hypixel's list loads or for one it lacks. */
    private fun idFor(kind: Kind, name: String, color: Int?): String? {
        if (kind == Kind.PET) {
            val rarity = RARITY_COLORS.indexOf(color ?: return null)
            return if (rarity < 0) null else RareDrops.petId(name, rarity, nameIndex())
        }
        // The name's color is its rarity, which tells apart items of one name (the pet items).
        val rarity = if (color == null) -1 else RARITY_COLORS.indexOf(color)
        return RareDrops.bookId(name) { ItemPrices.quote(it) != null } ?: nameIndex()?.id(name, rarity)
            ?: RareDrops.runeId(name) ?: RareDrops.dyeId(name)
    }

    private var index: RareDrops.NameIndex? = null
    /** Which lists [index] was built from: 1 for Hypixel's, 2 for SkyCofl's. */
    private var indexSources = 0

    /** Item ids by name, built again as each of the two item lists comes in; null before either. */
    private fun nameIndex(): RareDrops.NameIndex? {
        val hypixel = ItemIcons.skyblockItems()
        val others = ItemNames.all()
        val sources = (if (hypixel != null) 1 else 0) or (if (others != null) 2 else 0)
        if (sources == 0) return null
        if (sources != indexSources) {
            index = RareDrops.NameIndex(hypixel ?: emptyMap(), others)
            indexSources = sources
        }
        return index
    }

    /**
     * Looks up what is still missing of the drop's id and look, for the first seconds while the lists
     * may still be on their way, then settles on what it has. [wait] is how long it has been looked for.
     */
    private fun resolve(drop: Drop, wait: Float) {
        if (drop.resolved) return
        // A slayer's headline drop ships with the mod: it needs no list and comes in at once.
        bundled(drop.name)?.let {
            drop.stack = it
            drop.resolved = true
            return
        }
        val listsIn = ItemIcons.skyblockItems() != null && (ItemNames.all() != null || ItemNames.failed()) &&
            !ItemPrices.loading()
        // Until the item lists and prices are in, the id is only a guess from the name ("Pestilence
        // Rune II" is RUNE_ZOMBIE_SLAYER, not RUNE_PESTILENCE): asked again each frame, and the look
        // found for an earlier guess dropped.
        if (drop.id == null || !listsIn) {
            val id = idFor(drop.kind, drop.name, drop.nameColor)
            if (id != drop.id) {
                drop.id = id
                drop.stack = ItemStack.EMPTY
                drop.standIn = false
            }
        }
        if (drop.stack.isEmpty || drop.standIn) {
            val found = ItemIcons.forItem(drop.id, drop.name)
            if (!found.isEmpty) {
                drop.stack = found
                drop.standIn = false
            }
        }
        val done = listsIn && drop.id != null && !drop.stack.isEmpty && !drop.standIn
        // A name no list knows will not turn up later: show the stand-in now rather than wait.
        val unknown = drop.id == null && drop.stack.isEmpty && listsIn
        // Without Network Features nothing more will come: settle on the first look.
        if (done || unknown || !AlpakaConfig.instance.allowApiCalls) {
            if (drop.stack.isEmpty) drop.stack = fallbackStack(drop)
            drop.resolved = true
        } else if (wait > RESOLVE_SECONDS && drop.stack.isEmpty) {
            // Slow lists: something comes in meanwhile, and the right look takes over once it comes.
            drop.stack = fallbackStack(drop)
            drop.standIn = true
        }
    }

    /** Reasonable offline stand-in: an enchanted book for book drops, otherwise a Nether Star. */
    private fun fallbackStack(drop: Drop): ItemStack =
        if (drop.kind == Kind.DROP && RareDrops.bookId(drop.name) { true } != null) ItemStack(Items.ENCHANTED_BOOK)
        else ItemStack(Items.NETHER_STAR)

    /**
     * A slayer's headline drop from the mod's own files, so it needs no network: the heads wear their
     * SkyBlock skins, copied from the NotEnoughUpdates repository into `textures/rare_drop/`. The
     * Soul of the Omega's look is in Hypixel's resource pack alone; without the pack a glowing Heart
     * of the Sea stands in, since the item under it is plain paper. Null for any other item.
     */
    private fun bundled(name: String): ItemStack? {
        val id = name.lowercase(Locale.ROOT).replace(' ', '_')
        if (id == "soul_of_the_omega") {
            // Asked each time: the pack comes and goes with the server.
            val pack = Minecraft.getInstance().modelManager.getItemModel(OMEGA_MODEL) !is MissingItemModel
            return if (pack) stacks.getOrPut("$id/pack") {
                ItemStack(Items.PAPER).also { it.set(DataComponents.ITEM_MODEL, OMEGA_MODEL) }
            } else stacks.getOrPut(id) {
                ItemStack(Items.HEART_OF_THE_SEA).also { it.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true) }
            }
        }
        if (id !in HEAD_SKINS) return null
        return stacks.getOrPut(id) { head(id) ?: ItemStack(Items.NETHER_STAR) }
    }

    /** The Soul of the Omega in Hypixel's resource pack. */
    private val OMEGA_MODEL = Identifier.fromNamespaceAndPath("hypixel_skyblock", "item/slayer/wolf/spirit_of_the_omega")

    /** The headline drops that are player heads, by their skin's file name. */
    private val HEAD_SKINS = setOf(
        "warden_heart", "primordial_eye", "judgement_core", "high_class_archfiend_dice", "unfanged_vampire_part",
    )

    /**
     * A player head whose skin is a texture of the mod's own. The profile names no player, only the
     * texture, so nothing is looked up: vanilla's `profile={texture:...}`.
     */
    private fun head(id: String): ItemStack? {
        val json = JsonObject()
        json.addProperty("texture", "alpaka:rare_drop/$id")
        val profile = ResolvableProfile.CODEC.parse(JsonOps.INSTANCE, json).result().orElse(null) ?: return null
        return ItemStack(Items.PLAYER_HEAD).also { it.set(DataComponents.PROFILE, profile) }
    }

    /**
     * Plays the notes of the chime that are due. Driven by the frame rather than the tick, whose 50 ms
     * steps would smear the 70 ms arpeggio. Interface sounds, so only this player hears them.
     */
    private fun playDueNotes(drop: Drop, t: Float) {
        val cfg = AlpakaConfig.instance
        val sounds = Minecraft.getInstance().soundManager
        while (drop.notesPlayed * 2 < NOTES.size && LAND + NOTES[drop.notesPlayed * 2] <= t) {
            val index = drop.notesPlayed++
            if (!cfg.rareDropAnimationSound) continue
            val pitch = NOTES[index * 2 + 1]
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL, pitch, 0.7f))
            if (index == 0) sounds.play(SimpleSoundInstance.forUI(Holder.direct(SoundEvents.AMETHYST_BLOCK_CHIME), 1.2f, 1.0f))
            if (index * 2 + 2 == NOTES.size) sounds.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME, pitch, 0.6f))
        }
    }

    /** Called at the end of the HUD. With a menu open it is drawn over the menu instead. */
    @JvmStatic
    fun renderHud(graphics: GuiGraphicsExtractor) {
        if (current == null) return
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() != null || mc.gui.hud.isHidden()) return
        draw(graphics)
    }

    private fun renderOverScreen(graphics: GuiGraphicsExtractor) {
        if (current == null) return
        if (Minecraft.getInstance().gui.screen() is LevelLoadingScreen) return
        graphics.nextStratum()
        draw(graphics)
    }

    private fun draw(graphics: GuiGraphicsExtractor) {
        val drop = current ?: return
        val mc = Minecraft.getInstance()
        val level = mc.level ?: return
        val cfg = AlpakaConfig.instance
        val now = System.nanoTime()
        if (drop.startNanos == 0L) {
            // The item only comes in once there is something to show: at once when the lists are in,
            // a few seconds at most while they load.
            val wait = ((now - drop.queuedNanos) / 1e9).toFloat()
            resolve(drop, wait)
            if (drop.stack.isEmpty || (!drop.resolved && wait <= RESOLVE_SECONDS)) return
            drop.startNanos = now
        }
        val duration = cfg.rareDropAnimationDuration.coerceIn(2f, 15f)
        val t = ((now - drop.startNanos) / 1e9).toFloat()
        if (t >= duration) {
            current = queue.removeFirstOrNull()?.also { start(it) }
            return
        }
        resolve(drop, RESOLVE_SECONDS + t)
        playDueNotes(drop, t)

        findPrice(drop, now)

        val size = cfg.rareDropAnimationSize.coerceIn(0.5f, 2.5f)
        val r = ITEM_PX * size
        val fadeIn = smooth((t / 0.2f).coerceIn(0f, 1f))
        // How far the end has got: 0 until the last FADE_SECONDS, then up to 1.
        val end = smooth(((t - (duration - FADE_SECONDS)) / FADE_SECONDS).coerceIn(0f, 1f))
        val alpha = 1f - end

        mc.itemModelResolver.updateForTopItem(drop.itemState, drop.stack, ItemDisplayContext.FIXED, level, null, 0)
        // A head or a block shows three of its sides, standing on a corner; a flat item its front.
        val solid = drop.itemState.usesBlockLight()

        // The name over the item and the price under it, close to it, and the whole of it in place.
        val scale = mc.window.guiScale
        val room = graphics.guiWidth() - 16f
        val price = drop.price
        val nameScale = if (cfg.rareDropAnimationName) textScale(mc, drop.title, NAME_SCALE * size, room, scale) else 0f
        val fullPrice = if (cfg.rareDropAnimationPrice && price != null) coins(price) else null
        val priceScale = if (fullPrice != null) textScale(mc, fullPrice, PRICE_SCALE * size, room, scale) else 0f
        val half = (if (solid) 0.78f else 0.7f) * r
        val gap = TEXT_GAP * r
        val above = half + if (nameScale > 0f) gap + CAPS_PX * nameScale else 0f
        val below = half + if (cfg.rareDropAnimationPrice) gap + CAPS_PX * PRICE_SCALE * size else 0f
        val cx = graphics.guiWidth() / 2f
        val cy = restY(graphics.guiHeight().toFloat(), above, below) + 0.08f * r * end

        if (cfg.rareDropAnimationEffects) drawSparks(graphics, drop, cx, cy, r, t, alpha)

        // The item over its sparks: a later stratum is drawn after the earlier.
        graphics.nextStratum()
        val grown = easeOutBack((t / GROW_SECONDS).coerceIn(0f, 1f), 1.4f)
        val swing = 1f - easeOutCubic((t / SWING_SECONDS).coerceIn(0f, 1f))
        val spin = (if (solid) SOLID_SPIN else 0f) - 2.4f * swing + (if (solid) 0.22f else 0.3f) * sin(t * 1.5f)
        val tilt = (if (solid) SOLID_TILT else 0f) + 0.05f * sin(t * 1.1f + 1f)
        // An item frame's view of the item (FIXED) is half a block across for a head or a block, and
        // a whole one for a flat item, which gets a little more for being only a picture.
        val itemScale = (if (solid) 2f else 1.4f) * r * (0.5f + 0.5f * grown) * (1f - 0.1f * end)
        // A fixed box, big enough for the item turned any way with its outline and shadow, so the
        // picture's texture is made once rather than again every frame. The box sits on whole GUI
        // pixels; the rest of the way is moved inside the picture, so it glides.
        val box = (r * 1.25f).toInt()
        val x = cx.toInt()
        val y = cy.toInt()
        (graphics as AlpakaGuiElementSink).`alpaka$submitPicture`(RareDropItemRenderer.State(drop.itemState, spin, tilt, 0f,
            cx - x, cy - y, x - box, y - box, x + box, y + box, itemScale, fadeIn * alpha))

        graphics.nextStratum()
        if (nameScale > 0f) {
            val shown = smooth(((t - NAME_AT) / TEXT_SECONDS).coerceIn(0f, 1f))
            drawText(graphics, mc, drop.title, cx, cy - half - gap - CAPS_PX * nameScale, nameScale, scale, drop.nameColor, shown * alpha)
        }
        if (fullPrice != null && price != null) {
            // From its turn, or from when it was known if the prices took longer than that.
            val since = t - maxOf(PRICE_AT, ((drop.priceNanos - drop.startNanos) / 1e9).toFloat())
            val counted = easeOutCubic((since / COUNT_SECONDS).coerceIn(0f, 1f))
            val shown = smooth((since / TEXT_SECONDS).coerceIn(0f, 1f))
            drawText(graphics, mc, if (counted >= 1f) fullPrice else coins(price * counted), cx, cy + half + gap,
                priceScale, scale, GOLD, shown * alpha)
        }
    }

    /** How high the font's capitals and digits are, in its own pixels. */
    private const val CAPS_PX = 7f

    /** How a head or a block stands: turned a little to the side and tipped forward, its top in view. */
    private const val SOLID_SPIN = 0.6f
    private const val SOLID_TILT = 0.45f

    /** Takes the price as soon as the item's id and the prices are in; it stays what it was then. */
    private fun findPrice(drop: Drop, now: Long) {
        // Before that the id is only a guess, and the price could be another item's.
        if (drop.price != null || !drop.resolved) return
        // The slayers' headline drops come with their look but without an id.
        if (drop.id == null) drop.id = idFor(drop.kind, drop.name, drop.nameColor)
        val found = ItemPrices.quote(drop.id)?.price()?.takeIf { it >= 1.0 }
            ?: drop.samplePrice.takeIf { !ItemPrices.loading() || !AlpakaConfig.instance.allowApiCalls } ?: return
        drop.price = found
        drop.priceNanos = now
    }

    private fun coins(amount: Double): Component =
        Component.literal(String.format(Locale.ROOT, "%,d coins", amount.toLong())).withStyle(ChatFormatting.BOLD)

    /**
     * The scale to draw a text at: near [wanted], small enough for [room] GUI pixels, and such that
     * each of the font's pixels covers a whole number of the screen's, which keeps them all alike.
     */
    private fun textScale(mc: Minecraft, text: Component, wanted: Float, room: Float, guiScale: Int): Float {
        val fits = minOf(wanted, room / mc.font.width(text).coerceAtLeast(1))
        val pixels = if (fits < wanted) kotlin.math.floor(fits * guiScale) else kotlin.math.round(fits * guiScale)
        return pixels.coerceAtLeast(1f) / guiScale
    }

    /** A text centered on [cx] with its top at [top], both moved onto the screen's own pixels. */
    private fun drawText(graphics: GuiGraphicsExtractor, mc: Minecraft, text: Component, cx: Float, top: Float,
                         scale: Float, guiScale: Int, rgb: Int, alpha: Float) {
        // Below this the font takes the color for one without an alpha and draws it solid.
        if (alpha < 0.02f) return
        // The font counts the empty pixel after the last letter.
        val left = cx - (mc.font.width(text) - 1) * scale / 2f
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(kotlin.math.round(left * guiScale) / guiScale, kotlin.math.round(top * guiScale) / guiScale)
        pose.scale(scale, scale)
        graphics.text(mc.font, text, 0, 0, argb(rgb, alpha), true)
        pose.popMatrix()
    }

    /**
     * Small pixel sparks thrown out from behind the item as it comes in, squares and diamonds in a
     * pale shade of the name's color, that slow down, sink a little and shrink away.
     */
    private fun drawSparks(graphics: GuiGraphicsExtractor, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, alpha: Float) {
        val life = t / SPARK_SECONDS
        if (life <= 0f || life >= 1f) return
        val color = argb(AuraEffects.mix(drop.nameColor, 0xFFFFFF, 0.45f), alpha)
        val pose = graphics.pose()
        for (i in 0 until SPARKS) {
            val seed = AuraEffects.hash(i * 31 + 7)
            val angle = (i + 0.7f * AuraEffects.hash(i * 17 + 3)) * (2f * PI.toFloat() / SPARKS)
            val distance = (0.35f + (0.35f + 0.6f * seed) * easeOutCubic(life)) * r
            // Each goes out at a time of its own in the second half.
            val left = 1f - smooth(((life - 0.4f - 0.3f * AuraEffects.hash(i * 13 + 1)) / 0.3f).coerceIn(0f, 1f))
            val size = (0.012f + 0.016f * AuraEffects.hash(i * 23 + 5)) * r * left
            if (size <= 0.1f) continue
            pose.pushMatrix()
            pose.translate(cx + cos(angle) * distance * 1.15f, cy + sin(angle) * distance + 0.12f * r * life * life)
            if (i % 2 == 0) pose.rotate(PI.toFloat() / 4f)
            pose.scale(size, size)
            graphics.fill(-1, -1, 1, 1, color)
            pose.popMatrix()
        }
    }

    /**
     * How far down the item rests, in GUI pixels, on a screen [height] high, when it and its texts
     * reach [above] and [below] that: clear of the title SkyHanni shows for a rare drop, which
     * stands at a fixed height from the top. Under it where there is room above the hotbar, else
     * over it.
     */
    private fun restY(height: Float, above: Float, below: Float): Float {
        val under = TITLE_BOTTOM + above
        if (under <= height - HOTBAR_PX - below) return under
        return minOf(TITLE_TOP - below, height * 0.36f).coerceAtLeast(above + 6f)
    }

    private fun argb(rgb: Int, alpha: Float): Int = ARGB.color((alpha * 255f).toInt().coerceIn(0, 255), rgb)

    private fun easeOutCubic(x: Float): Float {
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    /** Overshoots past 1 and settles back, by more the bigger [c1] is. */
    private fun easeOutBack(x: Float, c1: Float): Float {
        val m = x - 1f
        return 1f + (c1 + 1f) * m * m * m + c1 * m * m
    }

    private fun smooth(x: Float): Float = x * x * (3f - 2f * x)
}
