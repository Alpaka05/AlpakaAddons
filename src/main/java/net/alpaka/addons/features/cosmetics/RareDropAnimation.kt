package net.alpaka.addons.features.cosmetics

import com.google.gson.JsonObject
import com.mojang.serialization.JsonOps
import net.alpaka.addons.client.gui.AlpakaGuiElementSink
import net.alpaka.addons.client.gui.GlowRenderState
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
import org.joml.Matrix3x2f
import java.util.Locale
import java.util.Optional
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.abs
import kotlin.random.Random

/**
 * A rare drop flies onto the screen: the item alone, no text, big and in 3D. It shoots up from below
 * the screen's edge, tumbling end over end, lands in the middle with a flash and a shock wave,
 * whirls round and settles facing the player, then turns on show in its light until it spins up
 * and vanishes in a sparkle. The light is the drop's own ([Effect]): a bespoke effect for each
 * slayer boss (astral orrery for Enderman, frost-cyan claw slashes for Wolf, abyssal hellfire
 * cyclone for Blaze, crimson-silver spiderweb for Spider, blood moon with flapping bats for
 * Vampire, haunted crypt mist with rising spectral ghouls for Zombie), a rainbow behind the item
 * for a dye, a rotating runic magic circle for a dungeon reward, unfurling guardian wings and
 * floating hearts for a pet, and diagonal shooting stars streaking behind the item with sparkling
 * comet tails for the rest; Special Effects off leaves the item alone. Bound to the screen, not the world, so it
 * stays where it is while the player turns, and it is drawn over an open menu too.
 *
 * Which drops count is read off Hypixel's chat lines ([RareDrops]): a slayer's rarest drop, a dye
 * the player finds, a dungeon chest's rare reward, and any other drop, pets included, whose price is
 * known and at least the set minimum. Client-side only: nothing is sent and nobody else sees
 * it. The item is drawn by [RareDropItemRenderer]; the light from soft shapes ([GlowRenderState]).
 *
 * The item's look comes by its id in Hypixel's and SkyCofl's item lists ([ItemIcons], [ItemNames]),
 * the price for the Minimum Value from the Bazaar or the lowest BIN ([ItemPrices]); both only with
 * Network Features on. A slayer's headline drop looks right without them, from textures that ship
 * with the mod.
 */
object RareDropAnimation {

    /** How long the item flies, from below the screen to resting in its place, in seconds. */
    private const val FLY_SECONDS = 0.9f

    /**
     * How far the flight overshoots its place before it settles back: the back-easing's constant.
     * It first reaches its place at [FLY_SECONDS] / (1 + this), the moment it lands.
     */
    private const val OVERSHOOT = 1.6f

    /** When the item first reaches its place, with the flash, the shock wave and the chime, in seconds. */
    private const val LAND = FLY_SECONDS / (1f + OVERSHOOT)

    /** How long the end takes, the item spinning up and shrinking into a sparkle, in seconds. */
    private const val FADE_SECONDS = 0.9f

    /** How often the item makes a full turn on show, in seconds, and how long that turn takes. */
    private const val TURN_EVERY = 3.2f
    private const val TURN_SECONDS = 1.1f

    /**
     * Where SkyHanni's titles stand by default, in GUI pixels from the top: the big line at three
     * times the text size from 160 down, its subtitle under it, with a few pixels to spare.
     */
    private const val TITLE_TOP = 154f
    private const val TITLE_BOTTOM = 214f

    /** How much of the screen's bottom the hotbar, hearts and armor take, in GUI pixels. */
    private const val HOTBAR_PX = 52f

    /** How big the item is at Size 1, in GUI pixels. */
    private const val ITEM_PX = 56f

    /** Drops that come while one plays wait their turn; more than this many are let go. */
    private const val QUEUE_MAX = 3

    /** The same item named again this soon is the same drop told twice (a dye from a chest). */
    private const val REPEAT_MS = 10_000L

    /**
     * How long the item's look is looked for while the lists load before it flies in anyway, in
     * seconds: it only sets off once it has something to show.
     */
    private const val RESOLVE_SECONDS = 3f

    // Gold, from the white-hot center out to the deep amber at the edges of the light.
    private const val GOLD_PALE = 0xFFF4C0
    private const val GOLD = 0xFFD447
    private const val GOLD_DEEP = 0xFFA51F
    private const val AMBER = 0xFF7A12

    /**
     * The chime as the item lands: a rising major arpeggio on bells, the top note doubled by a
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

    /** Which light a drop gets, by what it is: a dye does not look like a slayer drop. */
    private enum class Effect {
        /**
         * A slayer's headline drop, with a bespoke visual per slayer boss:
         * Enderman = Astral Orrery, Wolf = Packmaster Claw, Blaze = Abyssal Hellfire Cyclone,
         * Spider = Arachnid Silk Web, Vampire = Blood Moon & Bats, Zombie = Haunted Crypt Ghouls.
         */
        GOLDEN,
        /** A dye: a broad rainbow drawing itself over the item, glittering; confetti raining down. */
        PRISM,
        /** A dungeon reward: a rotating Catacombs runic magic circle with inscribed glyphs and a hexagram seal. */
        ARCANE,
        /** A pet: layered seraphic guardian wings unfurling behind the item with floating taming hearts. */
        BLOOM,
        /** Any other valuable drop: celestial star-flare and diagonal shooting stars with sparkling comet tails. */
        STARBURST,
    }

    private class Drop(
        val kind: Kind,
        val name: String,
        val nameColor: Int,
        val accent: Int,
        val hot: Int,
        val effect: Effect,
        val slayer: SlayerType?,
    ) {
        /** When the drop's turn came; its item is looked for from then on. */
        var queuedNanos = 0L

        /** When the item set off, once its look was found; 0 while it is still looked for. */
        var startNanos = 0L
        var notesPlayed = 0

        /** Which side the item comes in from, -1 for the left and 1 for the right, and which way it turns. */
        val side = if (Random.nextBoolean()) 1f else -1f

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
            ScreenEvents.afterExtract(screen).register { _, graphics, _, _, _ -> renderOverScreen(graphics) }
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
        val headline = found.kind == Kind.DROP && boss != null && isSlayerHeadlineDrop(boss, found.name)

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
        show(found.kind, found.name, color, if (headline) boss else null)
    }

    private fun show(kind: Kind, name: String, color: Int?, slayer: SlayerType?) {
        val now = System.currentTimeMillis()
        recent.entries.removeIf { now - it.value > REPEAT_MS }
        val key = name.lowercase(Locale.ROOT)
        if (key in recent) return
        recent[key] = now

        val accent = if (slayer != null) accentOf(slayer) else color ?: AMBER
        val hot = if (slayer != null) hotOf(slayer) else GOLD_PALE
        val effect = when {
            slayer != null -> Effect.GOLDEN
            kind == Kind.DYE -> Effect.PRISM
            kind == Kind.DUNGEON -> Effect.ARCANE
            kind == Kind.PET -> Effect.BLOOM
            else -> Effect.STARBURST
        }
        val drop = Drop(kind, name, color ?: GOLD, accent, hot, effect, slayer)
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
        show(sample.kind, sample.name, sample.color, sample.slayer)
    }

    /** Deterministic dev helper to showcase a specific slayer's bespoke headline drop animation. */
    @JvmStatic
    fun devShowSlayer(slayer: SlayerType) {
        val name = slayer.rngDropItem ?: "Judgement Core"
        recent.remove(name.lowercase(Locale.ROOT))
        current = null
        queue.clear()
        show(Kind.DROP, name, 0xFFAA00, slayer)
    }

    private class Sample(val kind: Kind, val name: String, val color: Int, val slayer: SlayerType?)

    private val SAMPLES = listOf(
        Sample(Kind.DROP, "Judgement Core", 0xFFAA00, SlayerType.ENDERMAN),
        Sample(Kind.DYE, "Necron Dye", 0xFFAA00, null),
        Sample(Kind.DUNGEON, "Necron's Handle", 0xAA00AA, null),
        Sample(Kind.PET, "Ender Dragon", 0xFFAA00, null),
        Sample(Kind.DROP, "Smoldering VI", 0x5555FF, null),
        Sample(Kind.DROP, "High Class Archfiend Dice", 0xFFAA00, SlayerType.BLAZE),
        Sample(Kind.DROP, "Soul of the Omega", 0xFFAA00, SlayerType.WOLF),
        Sample(Kind.DROP, "Warden Heart", 0xFFAA00, SlayerType.ZOMBIE),
        Sample(Kind.DROP, "Primordial Eye", 0xFFAA00, SlayerType.SPIDER),
        Sample(Kind.DROP, "Unfanged Vampire Part", 0xFFAA00, SlayerType.VAMPIRE),
    )

    /** Whether [name] is one of [boss]'s headline chase drops (including Wolf T5's Plasma Nucleus). */
    private fun isSlayerHeadlineDrop(boss: SlayerType, name: String): Boolean =
        boss.rngDropItem?.equals(name, ignoreCase = true) == true ||
            (boss == SlayerType.WOLF && name.equals("Plasma Nucleus", ignoreCase = true))

    /** Primary signature color of each slayer's drop animation. */
    private fun accentOf(type: SlayerType): Int = when (type) {
        SlayerType.ZOMBIE -> 0x3CE85A
        SlayerType.SPIDER -> 0xE82838
        SlayerType.WOLF -> 0x5CC4FF
        SlayerType.ENDERMAN -> 0xB85CFF
        SlayerType.BLAZE -> 0xFF4E12
        SlayerType.VAMPIRE -> 0xDC143C
        else -> AMBER
    }

    /** Hot companion highlight color paired with each slayer's primary color. */
    private fun hotOf(type: SlayerType): Int = when (type) {
        SlayerType.ZOMBIE -> 0xBEFF6E
        SlayerType.SPIDER -> 0xFF8C7A
        SlayerType.WOLF -> 0xD8F8FF
        SlayerType.ENDERMAN -> 0xF58CFF
        SlayerType.BLAZE -> 0xFFD23F
        SlayerType.VAMPIRE -> 0xFF6B8A
        else -> GOLD_PALE
    }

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
        }, Style.EMPTY)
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
        // A slayer's headline drop ships with the mod: it needs no list and flies in at once.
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
            // Slow lists: something flies in meanwhile, and the right look takes over once it comes.
            drop.stack = fallbackStack(drop)
            drop.standIn = true
        }
    }

    /** Reasonable offline stand-in: an enchanted book for book drops, otherwise a Nether Star. */
    private fun fallbackStack(drop: Drop): ItemStack =
        if (drop.kind == Kind.DROP && RareDrops.bookId(drop.name) { true } != null) ItemStack(Items.ENCHANTED_BOOK)
        else ItemStack(Items.NETHER_STAR)

    private val OMEGA_MODEL = Identifier.fromNamespaceAndPath("hypixel_skyblock", "item/slayer/wolf/spirit_of_the_omega")

    /**
     * A slayer's headline drop from the mod's own files, so it needs no network: the heads wear their
     * SkyBlock skins, copied from the NotEnoughUpdates repository into `textures/rare_drop/`, Soul of
     * the Omega uses Hypixel's custom item model when the server pack is loaded (or a glowing Heart of
     * the Sea offline), Plasma Nucleus is purple dye, and Overflux Capacitor is enchanted quartz.
     */
    private fun bundled(name: String): ItemStack? {
        val id = name.lowercase(Locale.ROOT).replace(' ', '_')
        if (id == "soul_of_the_omega") {
            val packHasModel = Minecraft.getInstance().modelManager.getItemModel(OMEGA_MODEL) !is MissingItemModel
            if (packHasModel) {
                return stacks.getOrPut("soul_of_the_omega_pack") {
                    ItemStack(Items.PAPER).also { it.set(DataComponents.ITEM_MODEL, OMEGA_MODEL) }
                }
            }
            return stacks.getOrPut("soul_of_the_omega_offline") {
                ItemStack(Items.HEART_OF_THE_SEA).also { it.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true) }
            }
        }
        if (id == "plasma_nucleus") {
            return stacks.getOrPut(id) {
                ItemStack(Items.DYE.purple()).also { it.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true) }
            }
        }
        if (id != "overflux_capacitor" && id !in HEAD_SKINS) return null
        return stacks.getOrPut(id) {
            if (id == "overflux_capacitor") ItemStack(Items.QUARTZ).also {
                it.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
            } else head(id) ?: ItemStack(Items.NETHER_STAR)
        }
    }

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
            sounds.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BELL.value(), pitch, 0.7f))
            if (index == 0) sounds.play(SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.2f, 1.0f))
            if (index * 2 + 2 == NOTES.size) sounds.play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), pitch, 0.6f))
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
            // The item only sets off once there is something to show: at once when the lists are in,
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

        val size = cfg.rareDropAnimationSize.coerceIn(0.5f, 2.5f)
        val r = ITEM_PX * size
        val width = graphics.guiWidth().toFloat()
        val height = graphics.guiHeight().toFloat()
        // Where it rests, and where it sets off: below the screen's bottom edge, off to one side.
        val cx = width / 2f
        val cy = restY(height, r)
        val fromX = cx + drop.side * minOf(0.3f * width, 3.5f * r)
        val fromY = height + 1.3f * r

        val p = (t / FLY_SECONDS).coerceIn(0f, 1f)
        val sinceLand = t - LAND
        // How far the end has got: 0 until the last FADE_SECONDS, then up to 1.
        val end = ((t - (duration - FADE_SECONDS)) / FADE_SECONDS).coerceIn(0f, 1f)
        // How much it has calmed down after landing, for the slow sway and bob of the show.
        val calm = smooth((sinceLand / 1.2f).coerceIn(0f, 1f))

        val ix = flightX(t, fromX, cx)
        val iy = flightY(t, fromY, cy) - 0.6f * r * end * end
        val bob = 0.05f * r * sin((t - FLY_SECONDS) * 2.4f) * smooth(((t - FLY_SECONDS) / 0.8f).coerceIn(0f, 1f))

        // Small far off and growing as it comes near, a jolt when it lands, a last swell before it
        // shrinks away to nothing.
        val near = 0.45f + 0.55f * easeOutCubic(p)
        val jolt = if (sinceLand > 0f) 0.22f * (sinceLand * 10f) * exp(1f - sinceLand * 10f) else 0f
        val away = (1f - easeInBack(end)).coerceAtLeast(0f)
        val grow = near * (1f + jolt) * away

        // Two flips end over end on the way up, banking into the curve; two whirls round that
        // slow down to face the player; on show a full turn every few seconds over a gentle sway;
        // at the end it spins up faster and faster.
        val tumble = -4f * PI.toFloat() * (1f - easeOutCubic((t / (FLY_SECONDS * 1.15f)).coerceIn(0f, 1f)))
        val whirl = 4f * PI.toFloat() * (1f - exp(-t * 2.2f))
        val onShow = t - 2.4f
        val turns = if (onShow <= 0f) 0f else {
            val n = kotlin.math.floor(onShow / TURN_EVERY)
            n + easeInOutCubic(((onShow - n * TURN_EVERY) / TURN_SECONDS).coerceIn(0f, 1f))
        }
        val spin = drop.side * (whirl + 2f * PI.toFloat() * turns + 14f * end * end * end) + 0.3f * sin(t * 1.2f) * calm
        val tilt = -0.18f + tumble + 0.1f * sin(t * 1.4f) * calm
        val roll = -drop.side * 0.6f * (1f - easeOutCubic(p)) + 0.07f * sin(t * 0.9f + 1f) * calm

        val landed = smooth((sinceLand / 0.25f).coerceIn(0f, 1f))
        val fade = smooth(((duration - t) / FADE_SECONDS).coerceIn(0f, 1f))

        val sink = graphics as AlpakaGuiElementSink
        val pose = Matrix3x2f(graphics.pose())
        if (cfg.rareDropAnimationEffects) {
            drawFlight(sink, pose, drop, t, r, fromX, fromY, cx, cy, landed)
            if (drop.effect == Effect.PRISM) drawRainbow(sink, pose, cx, cy, r, sinceLand, landed, end)
            drawLight(sink, pose, drop, ix, iy, r, sinceLand, landed * fade)
            drawVanish(sink, pose, drop, ix, iy, r, end, sinceLand)
        }

        // The item over its light: a later stratum is drawn after the light's.
        graphics.nextStratum()
        // An item frame's view of the item (FIXED) is half a block across: twice r makes it r wide.
        val itemScale = 2f * r * grow
        if (itemScale > 1f && !drop.stack.isEmpty) {
            mc.itemModelResolver.updateForTopItem(drop.itemState, drop.stack, ItemDisplayContext.FIXED, level, null, 0)
            // A fixed box, a little bigger than the item at its biggest and turned any way, so the
            // picture's texture is made once rather than again every frame. The box sits on whole
            // GUI pixels; the rest of the way is moved inside the picture, so the flight glides.
            val half = (r * 1.25f).toInt()
            val x = ix.toInt()
            val y = iy.toInt()
            sink.`alpaka$submitPicture`(RareDropItemRenderer.State(drop.itemState, spin, tilt, roll,
                ix - x, iy - y + bob, x - half, y - half, x + half, y + half, itemScale))
        }

        // Foreground 3D pass: Enderman's astral rings and Blaze's demonfire vortex whips pass in
        // front of the item, Vampire's closest bats swoop past, and two Zombie ghouls drift in front.
        val frontLight = landed * fade
        if (cfg.rareDropAnimationEffects && drop.effect == Effect.GOLDEN && frontLight > 0f) {
            when (drop.slayer) {
                SlayerType.ENDERMAN -> {
                    graphics.nextStratum()
                    drawSlayerEnderman(sink, pose, drop, ix, iy, r, sinceLand, frontLight, front = true)
                }
                SlayerType.VAMPIRE -> {
                    graphics.nextStratum()
                    drawVampireBats(sink, pose, drop, ix, iy, r, sinceLand, frontLight, frontLayer = true)
                }
                SlayerType.ZOMBIE -> {
                    graphics.nextStratum()
                    drawZombieGhouls(sink, pose, drop, ix, iy, r, sinceLand, frontLight, frontLayer = true)
                }
                SlayerType.BLAZE -> {
                    graphics.nextStratum()
                    drawSlayerBlaze(sink, pose, drop, ix, iy, r, sinceLand, frontLight, front = true)
                }
                else -> {}
            }
        }
    }

    /**
     * How far down the item rests, in GUI pixels, for an item [r] across on a screen [height] high:
     * clear of the title SkyHanni shows for a rare drop, which stands at a fixed height from the
     * top. Under it where there is room above the hotbar, else over it.
     */
    private fun restY(height: Float, r: Float): Float {
        val reach = 0.62f * r
        val below = TITLE_BOTTOM + reach
        if (below <= height - HOTBAR_PX - reach) return below
        return minOf(TITLE_TOP - reach, height * 0.36f).coerceAtLeast(reach + 4f)
    }

    /** Where the item is across the screen [t] seconds after it set off: it swings in from its side early. */
    private fun flightX(t: Float, fromX: Float, cx: Float): Float =
        fromX + (cx - fromX) * easeOutQuint((t / FLY_SECONDS).coerceIn(0f, 1f))

    /** Where the item is up the screen [t] seconds after it set off: it shoots up, past its place and back. */
    private fun flightY(t: Float, fromY: Float, cy: Float): Float =
        fromY + (cy - fromY) * easeOutBack((t / FLY_SECONDS).coerceIn(0f, 1f), OVERSHOOT)

    /**
     * The color of the [i]th piece of light of a drop's effect, [t] seconds after it landed: gold and
     * the slayer's color for a slayer drop, the whole rainbow running round for a dye, and the drop's
     * rarity color with paler light for the rest.
     */
    private fun tint(drop: Drop, i: Int, t: Float): Int = when (drop.effect) {
        Effect.GOLDEN -> when (i % 3) { 0 -> AuraEffects.mix(drop.hot, 0xFFFFFF, 0.45f); 1 -> drop.accent; else -> drop.hot }
        Effect.PRISM -> hue(fract(i * 0.137f + t * 0.25f))
        Effect.ARCANE -> if (i % 2 == 0) AuraEffects.mix(drop.accent, 0xFFFFFF, 0.45f) else drop.accent
        Effect.BLOOM -> when (i % 3) { 0 -> AuraEffects.mix(drop.accent, 0xFFFFFF, 0.55f); 1 -> drop.accent; else -> 0xFFD6E8 }
        Effect.STARBURST -> when (i % 3) { 0 -> GOLD_PALE; 1 -> GOLD; else -> vibrantRarity(drop.accent) }
    }

    /** A bright, not quite full color at [h] round the color wheel, from 0 to 1. */
    private fun hue(h: Float): Int {
        val k = h * 6f
        fun channel(n: Float): Int {
            val x = fract((n + k) / 6f) * 6f
            val v = 1f - 0.85f * maxOf(0f, minOf(x, 4f - x, 1f))
            return (v * 255f).toInt().coerceIn(0, 255)
        }
        return (channel(5f) shl 16) or (channel(3f) shl 8) or channel(1f)
    }

    /**
     * The flight's light: a glow around the item on its way up and a trail of light behind it along
     * the path it came, both going out as it lands ([landed] from 0 to 1).
     */
    private fun drawFlight(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, t: Float, r: Float,
                           fromX: Float, fromY: Float, cx: Float, cy: Float, landed: Float) {
        val left = 1f - landed
        if (left <= 0f) return
        val x = flightX(t, fromX, cx)
        val y = flightY(t, fromY, cy)
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, 0.9f * r, GlowRenderState.GLOW, 0, argb(tint(drop, 1, t), 0.7f * left)))
        val trail = 14
        for (k in 1..trail) {
            val tk = t - k * 0.022f
            if (tk < 0f) break
            val fall = 1f - k / (trail + 1f)
            val px = flightX(tk, fromX, cx)
            val py = flightY(tk, fromY, cy)
            val near = 0.45f + 0.55f * easeOutCubic((tk / FLY_SECONDS).coerceIn(0f, 1f))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, px, py, (0.5f * fall + 0.1f) * r * near,
                GlowRenderState.GLOW, 0, argb(tint(drop, k, t), 0.75f * fall * left)))
            // Sparks shed along the trail, drifting off it a little.
            val seed = AuraEffects.hash(k * 29 + 5)
            val drift = (seed - 0.5f) * 0.8f * r * (k / trail.toFloat())
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, px + drift, py + 0.2f * r * fall, (0.08f + 0.08f * seed) * r,
                GlowRenderState.SPARKLE, 0, argb(tint(drop, k * 2, t), fall * left)))
        }
    }

    /**
     * The end: as the item shrinks away ([end] from 0 to 1) a star of light flares up where it was,
     * with a ring running out from it, and goes out with it.
     */
    private fun drawVanish(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, x: Float, y: Float, r: Float, end: Float, t: Float) {
        val u = ((end - 0.55f) / 0.45f).coerceIn(0f, 1f)
        if (u <= 0f || u >= 1f) return
        val flare = sin(u * PI.toFloat())
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.6f + 0.9f * u) * r, GlowRenderState.GLOW, 0, argb(tint(drop, 0, t), 0.7f * flare)))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.3f + 0.8f * flare) * r, GlowRenderState.SPARKLE, 0, argb(0xFFFFFF, flare)))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.3f + 1.6f * easeOutCubic(u)) * r, GlowRenderState.RING, 70,
            argb(tint(drop, 1, t), 0.8f * (1f - u))))
    }

    /**
     * Everything that glows around the resting item at (cx, cy), for an item [r] across, [t] seconds
     * after it landed: the landing's flash, then the drop's own effect, all at [light].
     */
    private fun drawLight(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        if (light <= 0f) return
        drawLanding(sink, pose, drop, cx, cy, r, t)
        when (drop.effect) {
            Effect.GOLDEN -> drawGolden(sink, pose, drop, cx, cy, r, t, light)
            Effect.PRISM -> drawPrism(sink, pose, drop, cx, cy, r, t, light)
            Effect.ARCANE -> drawArcane(sink, pose, drop, cx, cy, r, t, light)
            Effect.BLOOM -> drawBloom(sink, pose, drop, cx, cy, r, t, light)
            Effect.STARBURST -> drawStarburst(sink, pose, drop, cx, cy, r, t, light)
        }
    }

    /** The landing burst: tailored to the drop's effect, with PRISM's classic shock rings unchanged. */
    private fun drawLanding(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float) {
        val burst = (t / 0.85f).coerceIn(0f, 1f)
        if (burst >= 1f) return
        val k = easeOutCubic(burst)
        val gone = 1f - burst
        if (drop.effect == Effect.PRISM) {
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.6f + 2.2f * k) * r, GlowRenderState.GLOW, 0, argb(tint(drop, 0, t), gone * 0.9f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.4f + 3.2f * k) * r, GlowRenderState.RING, 90, argb(tint(drop, 1, t), gone * 0.9f)))
            val late = easeOutCubic(((t - 0.12f) / 0.8f).coerceIn(0f, 1f))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.3f + 2.0f * late) * r, GlowRenderState.RING, 50, argb(tint(drop, 2, t), (1f - late) * 0.7f)))
            val sparks = 18
            for (i in 0 until sparks) {
                val seed = AuraEffects.hash(i * 41 + 11)
                val angle = i * (2f * PI.toFloat() / sparks) + seed
                val dist = (0.5f + (1.6f + 1.2f * seed) * k) * r
                sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx + cos(angle) * dist, cy + sin(angle) * dist + 0.5f * r * burst * burst,
                    (0.09f + 0.07f * seed) * r * gone + 1f, GlowRenderState.SPARKLE, 0, argb(tint(drop, i, t), gone)))
            }
            return
        }

        // Brief bright center flash + crisp shock ring for the landing impact; each slayer boss
        // brings its own thematic landing impact instead of the generic ring.
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.5f + 1.5f * k) * r, GlowRenderState.GLOW, 0, argb(tint(drop, 0, t), gone * gone * 0.85f)))
        if (drop.effect != Effect.GOLDEN) {
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.4f + 2.1f * k) * r, GlowRenderState.RING, 65, argb(tint(drop, 1, t), gone * gone * 0.8f)))
        }

        // Slayer: bespoke landing burst per slayer boss.
        if (drop.effect == Effect.GOLDEN) {
            drawSlayerLanding(sink, pose, drop, cx, cy, r, t, k, gone)
        }

        // Dungeon: an arcane shaft descends briefly as the seal ignites.
        if (drop.effect == Effect.ARCANE) {
            val pillarCol = vibrantRarity(drop.accent)
            sink.`alpaka$submitElement`(GlowRenderState.ray(pose, cx, cy, 0f, -1f, 0f, cy * (1f - k * 0.2f), (1.3f - 0.6f * k) * r,
                argb(pillarCol, gone * gone * 0.75f)))
        }

        val sparks = 14
        for (i in 0 until sparks) {
            val seed = AuraEffects.hash(i * 41 + 11)
            val angle = i * (2f * PI.toFloat() / sparks) + seed * 0.5f
            val dist = (0.5f + (1.3f + 0.9f * seed) * k) * r
            val shape = if (drop.effect == Effect.BLOOM && i % 3 == 0) GlowRenderState.HEART else GlowRenderState.SPARKLE
            val size = (if (shape == GlowRenderState.HEART) 0.14f else 0.08f + 0.06f * seed) * r * gone + 1f
            val col = if (shape == GlowRenderState.HEART) 0xFF6B9D else tint(drop, i, t)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx + cos(angle) * dist, cy + sin(angle) * dist + 0.35f * r * burst * burst,
                size, shape, 0, argb(col, gone)))
        }
    }

    private fun ms(t: Float): Int = (t.coerceIn(0f, 30f) * 1000f).toInt()
    private fun thousandths(x: Float): Int = (x * 1000f).toInt().coerceIn(0, 1500)

    /** Bespoke landing shockwave tailored to each slayer boss. */
    private fun drawSlayerLanding(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                  t: Float, k: Float, gone: Float) {
        when (drop.slayer) {
            SlayerType.ENDERMAN -> {
                // Three tilted astral shock rings expanding outward, one per orbit.
                val angles = floatArrayOf(-0.36f, 0.74f, -1.44f)
                val minors = floatArrayOf(0.31f, 0.23f, 0.43f)
                for (j in 0..2) {
                    val kj = easeOutCubic(((t - j * 0.06f) / 0.85f).coerceIn(0f, 1f))
                    val radius = (0.6f + 1.7f * kj) * r
                    sink.`alpaka$submitElement`(GlowRenderState.ellipse(pose, cx, cy, radius, radius * minors[j], angles[j],
                        GlowRenderState.RING, 90, argb(tint(drop, j, t), (1f - kj) * 0.9f)))
                }
            }
            SlayerType.WOLF -> {
                // Three diagonal frost-white slash flashes tearing along the claw paths.
                val swipe = (1f - t / 0.35f).coerceIn(0f, 1f)
                val angle = kotlin.math.atan2(0.7828f, -0.6222f)
                val px = 0.7828f
                val py = 0.6222f
                if (swipe > 0f) {
                    for (j in 0..2) {
                        val off = (j - 1) * 0.30f * 1.75f * r
                        val x = cx + px * off
                        val y = cy + py * off
                        sink.`alpaka$submitElement`(GlowRenderState.ellipse(pose, x, y, (1.4f + 0.3f * k) * r, 0.22f * r * swipe, angle,
                            GlowRenderState.GLOW, 0, argb(drop.accent, swipe * 0.65f)))
                        sink.`alpaka$submitElement`(GlowRenderState.ellipse(pose, x, y, (1.25f + 0.4f * k) * r, 0.07f * r * swipe, angle,
                            GlowRenderState.GLOW, 0, argb(0xFFFFFF, swipe * 0.92f)))
                    }
                }
            }
            SlayerType.BLAZE -> {
                // Roaring pillar of fire shooting upward as the hellfire ignites.
                sink.`alpaka$submitElement`(GlowRenderState.ray(pose, cx, cy + 0.45f * r, 0f, -1f, 0f, (1.4f + 1.2f * k) * r, (1.3f - 0.4f * k) * r,
                    argb(drop.accent, gone * 0.85f)))
                sink.`alpaka$submitElement`(GlowRenderState.ray(pose, cx, cy + 0.45f * r, 0f, -1f, 0f, (1.15f + 1.1f * k) * r, (0.55f - 0.2f * k) * r,
                    argb(drop.hot, gone * 0.95f)))
            }
            SlayerType.SPIDER -> {
                // Eight crimson silk anchor threads shooting outward on landing.
                val shoot = (1f - t / 0.45f).coerceIn(0f, 1f)
                if (shoot > 0f) {
                    for (j in 0 until 8) {
                        val a = j * (2f * PI.toFloat() / 8f) - 0.19f
                        sink.`alpaka$submitElement`(GlowRenderState.ray(pose, cx, cy, cos(a), -sin(a), 0.25f * r, (1.2f + 0.7f * k) * r,
                            0.09f * r * shoot, argb(drop.hot, shoot * 0.85f)))
                    }
                }
            }
            SlayerType.VAMPIRE -> {
                // Scarlet blood-moon flash & expanding crimson lunar ring.
                sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.75f + 1.65f * k) * r,
                    GlowRenderState.GLOW, 0, argb(drop.accent, gone * 0.82f)))
                sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.85f + 1.85f * k) * r,
                    GlowRenderState.RING, 40, argb(drop.hot, gone * 0.88f)))
            }
            else -> {
                // Zombie (Warden Heart): double necrotic emerald shockwave rings.
                sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.55f + 2.0f * k) * r,
                    GlowRenderState.RING, 55, argb(drop.accent, gone * 0.90f)))
                val k2 = easeOutCubic(((t - 0.14f) / 0.70f).coerceIn(0f, 1f))
                if (k2 > 0f) {
                    sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.45f + 1.85f * k2) * r,
                        GlowRenderState.RING, 45, argb(drop.hot, (1f - k2) * 0.85f)))
                }
            }
        }
    }

    /**
     * A slayer's headline drop: dispatches each SkyBlock slayer boss to its own bespoke visual theme.
     */
    private fun drawGolden(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        when (drop.slayer) {
            SlayerType.ENDERMAN -> drawSlayerEnderman(sink, pose, drop, cx, cy, r, t, light, front = false)
            SlayerType.WOLF -> drawSlayerWolf(sink, pose, drop, cx, cy, r, t, light)
            SlayerType.BLAZE -> drawSlayerBlaze(sink, pose, drop, cx, cy, r, t, light, front = false)
            SlayerType.SPIDER -> drawSlayerSpider(sink, pose, drop, cx, cy, r, t, light)
            SlayerType.VAMPIRE -> drawSlayerVampire(sink, pose, drop, cx, cy, r, t, light)
            else -> drawSlayerZombie(sink, pose, drop, cx, cy, r, t, light)
        }
    }

    /** Enderman (Judgement Core): 3D tilted astral gyroscope rings wrapping behind and in front of the item. */
    private fun drawSlayerEnderman(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                   t: Float, light: Float, front: Boolean) {
        val reveal = easeOutCubic((t / 0.85f).coerceIn(0f, 1f))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, 1.82f * r, GlowRenderState.SLAYER_ORRERY,
            thousandths(reveal), ms(t), if (front) 1 else 0, argb(drop.accent, if (front) light * 0.92f else light), drop.hot))
        if (front) return
        // Void stars twinkling gently around the astral rings.
        for (i in 0 until 14) {
            val seed = AuraEffects.hash(i * 41 + 3)
            val life = fract(t / (1.6f + 1.2f * seed) + AuraEffects.hash(i * 7 + 1))
            val ang = AuraEffects.hash(i * 13 + 5) * 2f * PI.toFloat()
            val dist = (1.30f + 0.45f * AuraEffects.hash(i * 3 + 7)) * r
            val a = light * reveal * sin(life * PI.toFloat()).let { it * it }
            if (a < 0.03f) continue
            val col = when (i % 3) { 0 -> 0xFFFFFF; 1 -> drop.hot; else -> AuraEffects.mix(drop.accent, 0xFFFFFF, 0.4f) }
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx + cos(ang) * dist, cy + sin(ang) * dist * 0.82f,
                (0.055f + 0.06f * seed) * r, GlowRenderState.SPARKLE, 0, argb(col, a)))
        }
    }

    /** Wolf (Soul of the Omega / Plasma Nucleus): three ragged glowing frost-cyan werewolf claw slashes with dripping sparks. */
    private fun drawSlayerWolf(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val rake = (t / 0.45f).coerceIn(0f, 1f)
        val radius = 1.66f * r
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, radius,
            GlowRenderState.SLAYER_CLAW, thousandths(rake), ms(t), 0, argb(drop.accent, light), drop.hot))
        val after = smooth(((t - 0.38f) / 0.30f).coerceIn(0f, 1f))
        for (i in 0 until 16) {
            val j = i % 3
            val seed = AuraEffects.hash(i * 31 + 9)
            val life = fract(t / (1.3f + 0.8f * seed) + AuraEffects.hash(i * 17 + 3))
            val u = AuraEffects.hash(i * 13 + 1) * 1.5f - 0.75f
            val len = floatArrayOf(0.76f, 0.90f, 0.74f)[j]
            val sx = u * len + floatArrayOf(0.05f, -0.05f, 0.06f)[j]
            val sy = floatArrayOf(-0.30f, 0f, 0.30f)[j] + 0.13f * (1f - u * u)
            val qx = sx * -0.6222f + sy * 0.7828f
            val qy = sx * -0.7828f + sy * -0.6222f
            val x = cx + qx * radius + sin(life * 4f + i) * 0.04f * r
            val y = cy - qy * radius + life * life * 1.05f * r
            val a = light * after * smooth((life / 0.1f).coerceIn(0f, 1f)) * (1f - life)
            if (a < 0.02f) continue
            val size = (0.055f + 0.045f * seed) * r * (1f - 0.4f * life)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size * 2.2f, GlowRenderState.GLOW, 0, argb(drop.accent, a * 0.52f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size, GlowRenderState.SPARKLE, 0, argb(if (i % 2 == 0) drop.hot else 0xFFFFFF, a)))
        }
    }

    /** Blaze (High Class Archfiend Dice): 3D swirling abyssal hellfire cyclone erupting from a cracked magma crater. */
    private fun drawSlayerBlaze(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                t: Float, light: Float, front: Boolean) {
        val rise = easeOutCubic((t / 0.55f).coerceIn(0f, 1f))
        val timeMs = ms(t)
        val settle = smooth((t / 0.30f).coerceIn(0f, 1f))
        // Aspect 1.15 (1.84 / 1.60): front=0 draws crater & back cyclone, front=1 draws helical fire whips over dice.
        sink.`alpaka$submitElement`(GlowRenderState.box(pose, cx, cy - 0.08f * r, 1.84f * r, 1.60f * r,
            GlowRenderState.SLAYER_INFERNO, thousandths(rise), timeMs, if (front) 1 else 0,
            argb(drop.accent, if (front) light * 0.95f else light), drop.hot))
        drawBlazeEmbers(sink, pose, drop, cx, cy, r, t, light * settle, frontLayer = front)
    }

    /** Glowing demonic ash embers & crimson-gold sparks swirling upward in the Blaze demonfire updraft. */
    private fun drawBlazeEmbers(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                t: Float, light: Float, frontLayer: Boolean) {
        val total = 30
        for (i in 0 until total) {
            val isFront = (i % 5 == 0)
            if (isFront != frontLayer) continue
            val seed = AuraEffects.hash(i * 37 + 11)
            val period = 1.25f + 1.05f * seed
            val life = fract(t / period + AuraEffects.hash(i * 17 + 5))
            val baseX = (AuraEffects.hash(i * 13 + 1) - 0.5f) * (1.85f + 0.55f * life) * r
            val sway = sin(life * 7.0f + i * 2.1f) * (0.10f + 0.14f * life) * r
            val x = cx + baseX + sway
            val y = cy + (0.78f - 2.25f * life) * r
            val a = light * smooth((life / 0.10f).coerceIn(0f, 1f)) * (1f - life).let { it * it }
            if (a < 0.02f) continue
            val col = when {
                life < 0.30f -> 0xFFF2B8
                i % 3 == 0 -> 0xE81C0C
                i % 3 == 1 -> drop.hot
                else -> drop.accent
            }
            val size = (0.036f + 0.042f * seed) * r * (1f - 0.42f * life)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size * 2.5f, GlowRenderState.GLOW, 0, argb(0xC81406, a * 0.62f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size, GlowRenderState.GLOW, 0, argb(col, a)))
        }
    }

    /** Spider (Primordial Eye): shimmering crimson-silver catenary spiderweb weaving outward with venom sparkles. */
    private fun drawSlayerSpider(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val reveal = easeOutCubic((t / 0.65f).coerceIn(0f, 1f))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, 1.66f * r,
            GlowRenderState.SLAYER_WEB, thousandths(reveal), ms(t), 0, argb(drop.accent, light), drop.hot))
        // Subtle drifting crimson silk motes & gleaming venom droplets around the web.
        for (i in 0 until 14) {
            val seed = AuraEffects.hash(i * 29 + 13)
            val life = fract(t / (2.0f + 1.1f * seed) + AuraEffects.hash(i * 19 + 5))
            val ang = AuraEffects.hash(i * 11 + 3) * 2f * PI.toFloat() + sin(t * 0.6f + i) * 0.12f
            val dist = (0.75f + 0.88f * seed) * r
            val x = cx + cos(ang) * dist
            val y = cy - sin(ang) * dist + life * 0.35f * r
            val a = light * reveal * sin(life * PI.toFloat())
            if (a < 0.03f) continue
            val col = if (i % 3 == 0) 0xFFFFFF else if (i % 3 == 1) drop.hot else drop.accent
            val size = (0.055f + 0.06f * seed) * r
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size * 1.7f, GlowRenderState.GLOW, 0, argb(drop.accent, a * 0.50f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size, GlowRenderState.SPARKLE, 0, argb(col, a)))
        }
    }

    /** Vampire (Unfanged Vampire Part): crimson Blood Moon with lunar craters, gothic mist and a swarm of flapping bats. */
    private fun drawSlayerVampire(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val reveal = easeOutCubic((t / 0.62f).coerceIn(0f, 1f))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, 1.68f * r,
            GlowRenderState.SLAYER_BLOODMOON, thousandths(reveal), ms(t), 0, argb(drop.accent, light), drop.hot))
        // Background swarm of flapping gothic bats emerging from behind the Blood Moon.
        drawVampireBats(sink, pose, drop, cx, cy, r, t, light * reveal, frontLayer = false)
        // Drifting blood-ruby mist sparkles.
        for (i in 0 until 12) {
            val seed = AuraEffects.hash(i * 43 + 7)
            val life = fract(t / (1.9f + 1.1f * seed) + AuraEffects.hash(i * 13 + 9))
            val x = cx + (AuraEffects.hash(i * 17 + 3) - 0.5f) * 2.5f * r + sin(life * 4.5f + i) * 0.14f * r
            val y = cy + (0.95f - 1.95f * life) * r
            val a = light * reveal * sin(life * PI.toFloat()) * 0.85f
            if (a < 0.03f) continue
            val col = if (i % 2 == 0) drop.hot else 0xFFFFFF
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.055f + 0.055f * seed) * r,
                GlowRenderState.SPARKLE, 0, argb(col, a)))
        }
    }

    /** Animated flapping gothic bats circling & soaring outward from the Vampire Blood Moon. */
    private fun drawVampireBats(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                t: Float, light: Float, frontLayer: Boolean) {
        val totalBats = 10
        val timeMs = ms(t)
        for (i in 0 until totalBats) {
            // 3 bats swoop past on the foreground stratum for crisp 3D depth; 7 soar across the Blood Moon behind.
            val isFront = (i % 3 == 0)
            if (isFront != frontLayer) continue
            val seed = AuraEffects.hash(i * 37 + 5)
            val period = 2.6f + 1.3f * seed
            val life = fract(t / period + AuraEffects.hash(i * 19 + 11))
            val side = if (i % 2 == 0) 1f else -1f
            // Sweeping outward & gently upward arc across the moon and night sky.
            val startAng = (if (side > 0f) -0.45f else PI.toFloat() + 0.45f) + (AuraEffects.hash(i * 13 + 2) - 0.5f) * 1.15f
            val sweep = startAng + side * (0.45f + 0.55f * seed) * life
            val dist = (0.72f + 1.05f * easeOutCubic(life)) * r
            val x = cx + cos(sweep) * dist * 1.18f
            val y = cy - sin(sweep) * dist * 0.82f - 0.28f * life * r + sin(t * 5.2f + i * 2.1f) * 0.07f * r
            val fade = smooth((life / 0.14f).coerceIn(0f, 1f)) * smooth(((1f - life) / 0.22f).coerceIn(0f, 1f))
            if (fade < 0.02f) continue
            val batSize = (if (isFront) 0.27f else 0.19f + 0.08f * seed) * r * (0.82f + 0.26f * sin(life * PI.toFloat()))
            val phaseParam = ((AuraEffects.hash(i * 53 + 1) * 2f * PI.toFloat()) * 1000f).toInt()
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, batSize,
                GlowRenderState.BAT, 0, timeMs, phaseParam, argb(drop.hot, light * fade), drop.accent))
        }
    }

    /** Zombie (Warden Heart): haunted emerald crypt mist with rising green spectral ghouls & wisps. */
    private fun drawSlayerZombie(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val reveal = easeOutCubic((t / 0.58f).coerceIn(0f, 1f))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, 1.66f * r,
            GlowRenderState.SLAYER_NECROTIC, thousandths(reveal), ms(t), 0, argb(drop.accent, light), drop.hot))
        // Rising spectral green ghouls swimming up from the crypt mist behind the Warden Heart.
        drawZombieGhouls(sink, pose, drop, cx, cy, r, t, light * reveal, frontLayer = false)
        // Drifting emerald ectoplasm soul-motes & sparkles rising around the ghouls.
        for (i in 0 until 14) {
            val seed = AuraEffects.hash(i * 31 + 7)
            val life = fract(t / (1.9f + 1.1f * seed) + AuraEffects.hash(i * 17 + 3))
            val x = cx + (AuraEffects.hash(i * 13 + 1) - 0.5f) * 2.5f * r + sin(life * 5.2f + i * 1.9f) * 0.14f * r
            val y = cy + (0.95f - 2.10f * life) * r
            val fade = sin(life * PI.toFloat())
            if (fade < 0.02f) continue
            val col = when (i % 3) { 0 -> drop.accent; 1 -> drop.hot; else -> 0xE6FFE0 }
            val size = (0.055f + 0.06f * seed) * r
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size * 1.65f, GlowRenderState.GLOW, 0, argb(drop.accent, light * reveal * fade * 0.45f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, size, GlowRenderState.SPARKLE, 0, argb(col, light * reveal * fade)))
        }
    }

    /** Rising undulating green spectral ghouls ascending from the haunted crypt mist around the Warden Heart. */
    private fun drawZombieGhouls(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float,
                                 t: Float, light: Float, frontLayer: Boolean) {
        val totalGhouls = 8
        val timeMs = ms(t)
        // Evenly spaced horizontal lanes framing both sides of the Warden Heart so every ghoul reads clearly.
        val lanes = floatArrayOf(-1.25f, 1.22f, -0.82f, 0.86f, -1.55f, 1.52f, -0.46f, 0.48f)
        val phases = floatArrayOf(0.08f, 0.24f, 0.41f, 0.57f, 0.72f, 0.88f, 0.33f, 0.66f)
        for (i in 0 until totalGhouls) {
            // Two outer-flank ghouls drift gently past the foreground stratum for crisp 3D depth.
            val isFront = (i == 2 || i == 3)
            if (isFront != frontLayer) continue
            val seed = AuraEffects.hash(i * 41 + 9)
            val period = 2.6f + 0.9f * seed
            val life = fract(t / period + phases[i])
            val drift = sin(life * 5.2f + i * 2.1f) * 0.16f * r
            val x = cx + lanes[i] * r + drift
            // Rise smoothly from the crypt mist pool below the heart up past its crown.
            val y = cy + (0.98f - 2.18f * life) * r
            val fade = smooth((life / 0.16f).coerceIn(0f, 1f)) * smooth(((1f - life) / 0.24f).coerceIn(0f, 1f))
            if (fade < 0.02f) continue
            val ghoulSize = (if (isFront) 0.34f else 0.27f + 0.08f * seed) * r * (0.86f + 0.18f * sin(life * PI.toFloat()))
            val wavePhase = ((AuraEffects.hash(i * 59 + 3) * 2f * PI.toFloat()) * 1000f).toInt()
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, ghoulSize,
                GlowRenderState.GHOUL, 0, timeMs, wavePhase, argb(drop.accent, light * fade), drop.hot))
        }
    }

    /**
     * A dye: a real rainbow, broad, arching over the item behind it. It draws itself from left to
     * right, a star at its tip, glitters along its whole length once it stands, twinkles while it
     * stays and at the end dissolves into sparkles. A color-shifting glow behind the item and confetti raining down.
     */
    private fun drawPrism(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val breathe = 0.5f + 0.5f * sin(t * 2.2f)
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (1.7f + 0.25f * breathe) * r, GlowRenderState.GLOW, 0, argb(hue(fract(t * 0.12f)), light * 0.4f)))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (0.95f + 0.15f * breathe) * r, GlowRenderState.GLOW, 0, argb(hue(fract(t * 0.12f + 0.5f)), light * 0.45f)))

        // Confetti raining down past the item, swaying as it falls.
        val confetti = 30
        for (i in 0 until confetti) {
            val seed = AuraEffects.hash(i * 31 + 7)
            val life = fract(t / (1.6f + 1.0f * seed) + AuraEffects.hash(i * 17 + 3))
            val x = cx + (AuraEffects.hash(i * 13 + 1) - 0.5f) * 3.6f * r + sin(life * 6f + i) * 0.25f * r
            val y = cy - 1.8f * r + 3.6f * r * life
            val fade = sin(life * PI.toFloat())
            // Each piece a little slip of paper turning over as it falls.
            val turn = abs(cos(life * 9f + i))
            sink.`alpaka$submitElement`(GlowRenderState.ellipse(pose, x, y, 0.09f * r, (0.02f + 0.06f * turn) * r, i + life * 4f,
                GlowRenderState.GLOW, 0, argb(hue(seed), light * fade)))
        }
    }

    /**
     * The dye's rainbow, a broad arc over the item resting at (cx, cy) and behind it; see [drawPrism].
     */
    private fun drawRainbow(sink: AlpakaGuiElementSink, pose: Matrix3x2f, cx: Float, cy: Float, r: Float,
                            t: Float, landed: Float, end: Float) {
        if (landed <= 0f) return
        // Its middle a little below the item, so the item stands under the top of the arc.
        val radius = 2.3f * r
        val ccx = cx
        val ccy = cy + 0.8f * r
        val reveal = easeInOutCubic(((t - 0.1f) / 1.3f).coerceIn(0f, 1f))
        val alpha = 0.75f * landed * (1f - smooth(end))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, ccx, ccy, radius, GlowRenderState.RAINBOW,
            (reveal * 1000f).toInt().coerceIn(0, 1000), argb(0xFFFFFF, alpha)))

        val bandIn = radius * 0.7f
        val bandW = radius * 0.3f
        fun pointX(along: Float, across: Float) = ccx + (bandIn + bandW * across) * cos(PI.toFloat() * (1f - along))
        fun pointY(along: Float, across: Float) = ccy - (bandIn + bandW * across) * sin(PI.toFloat() * (1f - along))

        // The star at the tip as it draws itself.
        if (reveal in 0.001f..0.999f) {
            val x = pointX(reveal, 0.5f)
            val y = pointY(reveal, 0.5f)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, 0.7f * r, GlowRenderState.GLOW, 0, argb(0xFFFFFF, 0.7f * landed)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.4f + 0.08f * sin(t * 30f)) * r, GlowRenderState.SPARKLE, 0, argb(0xFFFFFF, landed)))
        }

        // Glitter running along it from left to right as it stands complete, then a slow twinkle,
        // and a shower of sparkles as it fades away at the end.
        val run = (t - 1.4f) / 1.1f
        val sparkles = 36
        for (i in 0 until sparkles) {
            // Kept off the faded feet of the arc.
            val along = 0.08f + 0.84f * AuraEffects.hash(i * 23 + 5)
            val across = AuraEffects.hash(i * 7 + 2)
            val wave = if (run in -0.3f..1.3f) exp(-((run * 1.3f - 0.15f - along).let { it * it }) * 80f) else 0f
            val twinkle = if (run > 0f) maxOf(0f, sin(t * (2f + AuraEffects.hash(i * 3 + 1) * 2f) + i)).let { it * it * it * it } * 0.6f else 0f
            val shower = sin(end * PI.toFloat()) * maxOf(0f, sin(t * 9f + i * 1.3f))
            val flash = maxOf(wave, twinkle, shower) * landed
            if (flash < 0.03f || reveal < along) continue
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, pointX(along, across), pointY(along, across),
                (0.12f + 0.16f * flash) * r, GlowRenderState.SPARKLE, 0, argb(AuraEffects.mix(hue(0.78f * (1f - across)), 0xFFFFFF, 0.5f), flash)))
        }
    }

    /**
     * A dungeon reward: an ancient Catacombs runic magic circle tracing itself around the item,
     * with 12 rotating arcane glyphs, a counter-rotating hexagram seal, and rising essence motes.
     */
    private fun drawArcane(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val primary = vibrantRarity(drop.accent)
        // Pair purple dungeon drops with Wither-gold inner seal, and gold dungeon drops with mystic violet.
        val secondary = if (drop.accent == 0xFFAA00) 0xC46BFF else 0xFFD97D
        val reveal = easeInOutCubic((t / 0.72f).coerceIn(0f, 1f))
        val timeMs = (t.coerceIn(0f, 30f) * 1000f).toInt()
        val param = (reveal * 1000f).toInt().coerceIn(0, 1000)

        // The Catacombs Runic Seal (outer ticks at ~1.48r, cleanly clear of the screen edge).
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, 1.68f * r,
            GlowRenderState.RUNIC_CIRCLE, param, timeMs, 0, argb(primary, light), secondary))

        // Ascending arcane essence motes drifting softly upward around the magic circle.
        val motes = 16
        for (i in 0 until motes) {
            val seed = AuraEffects.hash(i * 29 + 11)
            val period = 2.0f + 1.2f * seed
            val life = fract(t / period + AuraEffects.hash(i * 19 + 5))
            val ang = AuraEffects.hash(i * 13 + 7) * 2f * PI.toFloat() + t * 0.25f
            val dist = (1.05f + 0.65f * seed) * r
            val x = cx + cos(ang) * dist
            val y = cy + sin(ang) * dist * 0.45f + (0.60f - 1.45f * life) * r
            val fade = sin(life * PI.toFloat())
            val col = if (i % 3 == 0) secondary else AuraEffects.mix(primary, 0xFFFFFF, 0.45f)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.07f + 0.08f * seed) * r,
                GlowRenderState.SPARKLE, 0, argb(col, light * fade * reveal)))
        }
    }

    /**
     * A pet drop: symmetrical layered guardian wings unfurling gracefully behind the pet and gently
     * breathing, accompanied by warm floating taming hearts and delicate spirit sparkles.
     */
    private fun drawBloom(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val base = vibrantRarity(drop.accent)
        val tip = AuraEffects.mix(base, 0xFFF9E6, 0.72f)
        val open = easeOutBack((t / 0.65f).coerceIn(0f, 1f), 1.15f).coerceIn(0f, 1.04f)
        val timeMs = (t.coerceIn(0f, 30f) * 1000f).toInt()
        val param = (open.coerceIn(0f, 1f) * 1000f).toInt()

        // Wide isotropic quad (aspect 1.75) for the sweeping luminous wings.
        sink.`alpaka$submitElement`(GlowRenderState.box(pose, cx, cy, 2.485f * r, 1.42f * r,
            GlowRenderState.PET_WINGS, param, timeMs, 0, argb(base, light), tip))

        // Delicate glowing Minecraft-inspired taming hearts drifting upward around the wings.
        val hearts = 8
        for (i in 0 until hearts) {
            val seed = AuraEffects.hash(i * 37 + 5)
            val period = 2.2f + 1.0f * seed
            val life = fract(t / period + AuraEffects.hash(i * 17 + 9))
            val side = if (i % 2 == 0) -1f else 1f
            val x = cx + side * (0.72f + 1.20f * seed) * r + sin(life * 5.0f + i * 2.1f) * 0.20f * r
            val y = cy + (0.70f - 1.95f * life) * r
            val fade = sin(life * PI.toFloat())
            val heartCol = if (i % 3 == 0) 0xFF568D else AuraEffects.mix(0xFF669A, base, 0.24f)
            val hSize = (0.14f + 0.06f * seed) * r * (0.88f + 0.12f * sin(t * 4f + i))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, hSize, GlowRenderState.HEART, 0, argb(heartCol, light * fade * 0.94f)))
        }

        // Warm spirit sparkles twinkling gently off the wingtips.
        val sparkles = 14
        for (i in 0 until sparkles) {
            val seed = AuraEffects.hash(i * 23 + 3)
            val life = fract(t / (1.8f + 0.9f * seed) + AuraEffects.hash(i * 11 + 2))
            val side = if (i % 2 == 0) -1f else 1f
            val x = cx + side * (1.05f + 1.30f * seed) * r
            val y = cy + (AuraEffects.hash(i * 7 + 1) - 0.55f) * 1.6f * r - 0.45f * life * r
            val tw = sin(life * PI.toFloat())
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.08f + 0.08f * seed) * r,
                GlowRenderState.SPARKLE, 0, argb(tip, light * tw * 0.9f)))
        }
    }

    /**
     * Any other valuable drop: a diagonal shower of luminous shooting stars streaking openly past
     * the item with gently curved gold and rarity-tinted comet tails, bright star heads, and
     * trailing sparks peeling off their wake.
     */
    private fun drawStarburst(sink: AlpakaGuiElementSink, pose: Matrix3x2f, drop: Drop, cx: Float, cy: Float, r: Float, t: Float, light: Float) {
        val accent = if (drop.accent == 0xFFAA00) 0xFF9E2C else vibrantRarity(drop.accent)
        val breathe = 0.5f + 0.5f * sin(t * 2.2f)
        val timeMs = (t.coerceIn(0f, 30f) * 1000f).toInt()

        // Radiant celestial backdrop glow + crisp 4-point star-flare framing the valuable drop cleanly by day & night.
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (1.90f + 0.16f * breathe) * r,
            GlowRenderState.GLOW, 0, argb(GOLD, light * 0.46f)))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, (1.28f + 0.10f * breathe) * r,
            GlowRenderState.GLOW, 0, argb(accent, light * 0.44f)))
        val starScale = (1.35f + 0.10f * breathe) * r
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, starScale,
            GlowRenderState.SPARKLE, 0, argb(AuraEffects.mix(accent, 0xFFFFFF, 0.55f), light * 0.55f)))
        sink.`alpaka$submitElement`(GlowRenderState.disc(pose, cx, cy, starScale * 0.72f,
            GlowRenderState.SPARKLE, 0, argb(GOLD_PALE, light * 0.65f)))

        // Diagonal shooting stars sweeping upper-right -> lower-left across open lanes around the item.
        val baseAngle = 2.74f // ~23° below horizontal, upper-right to lower-left
        val lanes = floatArrayOf(0.58f, -0.78f, 0.14f, -0.34f, 0.72f, -0.96f, -0.10f, 0.38f, -0.56f, 0.28f)
        val lengths = floatArrayOf(2.55f, 2.45f, 2.30f, 2.05f, 1.75f, 1.95f, 1.85f, 2.05f, 2.15f, 1.90f)
        val widths = floatArrayOf(0.36f, 0.34f, 0.32f, 0.30f, 0.27f, 0.30f, 0.27f, 0.29f, 0.31f, 0.28f)
        val periods = floatArrayOf(1.65f, 1.78f, 1.58f, 1.48f, 1.42f, 1.54f, 1.38f, 1.62f, 1.50f, 1.70f)
        val phases = floatArrayOf(0.02f, 0.12f, 0.22f, 0.32f, 0.42f, 0.52f, 0.62f, 0.72f, 0.82f, 0.92f)
        val headScales = floatArrayOf(1.22f, 1.18f, 1.10f, 1.00f, 0.94f, 1.02f, 0.92f, 0.98f, 1.06f, 0.95f)

        for (i in lanes.indices) {
            val seed = AuraEffects.hash(i * 37 + 13)
            val ang = baseAngle + (seed - 0.5f) * 0.08f
            val dx = cos(ang)
            val dy = sin(ang)
            val bx = -dx
            val by = -dy
            val px = -dy
            val py = dx

            val life = fract(t / periods[i] + phases[i])
            val vis = smooth((life / 0.14f).coerceIn(0f, 1f)) * smooth(((1f - life) / 0.18f).coerceIn(0f, 1f))
            if (vis <= 0.01f) continue

            // Center the comet + trailing tail around the item so both left and right sides stay lively.
            val travel = (-1.65f + 4.55f * life) * r
            val laneOff = lanes[i] * r
            val hx = cx + dx * travel + px * laneOff
            val hy = cy + dy * travel + py * laneOff

            val curLen = lengths[i] * r * (0.42f + 0.58f * smooth((life / 0.24f).coerceIn(0f, 1f)))
            val halfW = widths[i] * r
            // Slight natural gravity arc (curveParam > 500 curves the trailing tail gently upward).
            val curveParam = (605 + (seed * 70f).toInt()).coerceIn(560, 710)
            val curve = (curveParam / 1000f - 0.5f) * 0.72f

            val goldLead = (i % 2 == 0)
            val headCol = if (goldLead) GOLD_PALE else AuraEffects.mix(accent, 0xFFFFFF, 0.42f)
            val tailCol = if (goldLead) GOLD else accent

            // Curved luminous comet tail.
            sink.`alpaka$submitElement`(GlowRenderState.comet(pose, hx, hy, dx, dy, curLen, halfW,
                curveParam, timeMs + i * 310, argb(headCol, light * vis * 0.96f), tailCol))

            // Crisp cascade of sparks shedding off and drifting slightly downward behind each comet.
            val sparks = if (i < 4) 9 else 7
            for (k in 0 until sparks) {
                val u = ((k + 0.28f + 0.48f * AuraEffects.hash(i * 53 + k * 17 + 3)) / sparks).coerceIn(0.06f, 0.94f)
                val jitter = (AuraEffects.hash(i * 29 + k * 11 + 7) - 0.5f) * 0.85f
                val vOff = (curve * u * u + jitter * (0.34f + 0.65f * u)) * halfW
                val sx = hx + bx * (u * curLen) + px * vOff
                val sy = hy + by * (u * curLen) + py * vOff + 0.14f * u * u * r
                val tw = maxOf(0f, sin(t * (8.0f + 3.2f * seed) + i * 2.1f + k * 1.9f)).let { 0.48f + 0.52f * it * it }
                val sAlpha = light * vis * (1f - u * 0.62f) * tw
                if (sAlpha <= 0.03f) continue
                val sCol = if (k % 3 == 0) 0xFFFFFF else if (goldLead) GOLD_PALE else AuraEffects.mix(accent, 0xFFFFFF, 0.30f)
                val sSize = (0.085f + 0.085f * (1f - u * 0.65f)) * headScales[i] * r
                if (k % 2 == 0) {
                    sink.`alpaka$submitElement`(GlowRenderState.disc(pose, sx, sy, sSize * 1.65f,
                        GlowRenderState.GLOW, 0, argb(tailCol, sAlpha * 0.58f)))
                }
                sink.`alpaka$submitElement`(GlowRenderState.disc(pose, sx, sy, sSize,
                    GlowRenderState.SPARKLE, 0, argb(sCol, sAlpha)))
            }

            // Radiant star head at the leading tip of the shooting star.
            val hs = headScales[i]
            val pulse = 0.90f + 0.10f * sin(t * 14f + i * 1.7f)
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, hx, hy, 0.40f * hs * r,
                GlowRenderState.GLOW, 0, argb(tailCol, light * vis * 0.74f)))
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, hx, hy, 0.28f * hs * pulse * r,
                GlowRenderState.SPARKLE, 0, argb(0xFFFFFF, light * vis)))
        }

        // Balanced ambient starlight twinkles framing both sides of the meteor shower.
        val stars = 12
        for (i in 0 until stars) {
            val seed = AuraEffects.hash(i * 31 + 19)
            val life = fract(t / (1.8f + 1.1f * seed) + AuraEffects.hash(i * 17 + 5))
            val side = if (i % 2 == 0) -1f else 1f
            val x = cx + side * (0.95f + 1.55f * AuraEffects.hash(i * 13 + 3)) * r
            val y = cy + (AuraEffects.hash(i * 23 + 11) - 0.44f) * 2.0f * r
            val fade = sin(life * PI.toFloat()).let { it * it }
            if (fade < 0.04f) continue
            val col = when (i % 3) {
                0 -> 0xFFFFFF
                1 -> GOLD_PALE
                else -> AuraEffects.mix(accent, 0xFFFFFF, 0.42f)
            }
            sink.`alpaka$submitElement`(GlowRenderState.disc(pose, x, y, (0.07f + 0.075f * seed) * r,
                GlowRenderState.SPARKLE, 0, argb(col, light * fade * 0.88f)))
        }
    }

    /** Keeps dark or pure-white rarity colors vivid and legible on sculpted light effects. */
    private fun vibrantRarity(rgb: Int): Int = when (rgb) {
        0xAA00AA -> 0xB845FF // Epic: lift dark magenta into rich arcane violet
        0xFFFFFF -> 0x8CE4FF // Common: luminous crystal ice instead of flat white
        0x5555FF -> 0x4E82FF // Rare: crisp royal sapphire
        0x55FF55 -> 0x3CE86E // Uncommon: rich emerald
        else -> rgb
    }

    private fun argb(rgb: Int, alpha: Float): Int = ARGB.color((alpha * 255f).toInt().coerceIn(0, 255), rgb)

    private fun easeOutCubic(x: Float): Float {
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    private fun easeOutQuint(x: Float): Float {
        val inv = 1f - x
        return 1f - inv * inv * inv * inv * inv
    }

    private fun easeInOutCubic(x: Float): Float =
        if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it } / 2f

    /** Overshoots past 1 and settles back, by more the bigger [c1] is: what makes a move read as landing. */
    private fun easeOutBack(x: Float, c1: Float): Float {
        val c3 = c1 + 1f
        val m = x - 1f
        return 1f + c3 * m * m * m + c1 * m * m
    }

    /** Draws back a little below 0 first, then runs to 1: a last swell before something shrinks away. */
    private fun easeInBack(x: Float): Float {
        val c1 = 1.7f
        return (c1 + 1f) * x * x * x - c1 * x * x
    }

    private fun smooth(x: Float): Float = x * x * (3f - 2f * x)

    private fun fract(x: Float): Float = x - kotlin.math.floor(x)
}
