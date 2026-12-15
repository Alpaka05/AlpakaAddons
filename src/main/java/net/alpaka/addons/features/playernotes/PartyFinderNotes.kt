package net.alpaka.addons.features.playernotes

import net.alpaka.addons.mixin.AbstractContainerScreenAccessor
import net.alpaka.addons.utils.TextInputFocus
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import java.util.WeakHashMap

/**
 * Notes in Hypixel's Party Finder: a group with a noted member gets a small tag in the corner of its
 * item, in the color of the first tag of the list any of its noted members has, and a line under
 * each noted member in the item's tooltip. The Player Notes key over a group opens the notes on its
 * members.
 *
 * A group is an item named after its leader, "Prinses's Party", whose lore lists the members under
 * "Members:", one per line as " Prinses: Archer (37)", then " Empty" for the free places. Read from
 * the item rather than from the menu's title, so it works in every menu that shows groups ("Party
 * Finder", "Need a party!", "Undersized party!").
 */
object PartyFinderNotes {
    /** A group: its leader and the members, the leader among them, in the lore's order. */
    data class Group(val leader: String, val members: List<String>)

    private class Verdict(val version: Int, val group: Group?, val color: Int?)

    /** Per item, while it is shown; render thread only. */
    private val cache = WeakHashMap<ItemStack, Verdict>()

    /** The group a Party Finder item stands for, from its name and lore as plain text; null for any other item. */
    @JvmStatic
    fun parse(name: String, lore: List<String>): Group? {
        val leader = PlayerNames.partyItemLeader(name) ?: return null
        val members = ArrayList<String>()
        val header = lore.indexOfFirst { it.trim().startsWith("Members:") }
        if (header < 0) return null
        for (line in lore.subList(header + 1, lore.size)) {
            if (line.isBlank()) break
            val member = PlayerNames.finderMember(line) ?: continue
            if (members.none { it.equals(member, ignoreCase = true) }) members.add(member)
        }
        if (members.none { it.equals(leader, ignoreCase = true) }) members.add(0, leader)
        return Group(leader, members)
    }

    @JvmStatic
    fun group(stack: ItemStack): Group? {
        if (stack.isEmpty) return null
        val lore = stack.get(DataComponents.LORE) ?: return null
        val name = plain(stack.hoverName)
        // Most items are no group; the name says so before the lore is read.
        if (!name.endsWith(" Party")) return null
        return parse(name, lore.lines().map { plain(it) })
    }

    /** The group of an item, and the color its corner tag gets (null for none). */
    private fun verdict(stack: ItemStack): Verdict {
        val version = PlayerNotesStore.version
        cache[stack]?.let { if (it.version == version) return it }
        val group = group(stack)
        val verdict = Verdict(version, group, group?.let { color(it) })
        cache[stack] = verdict
        return verdict
    }

    /** The color of the first tag in the list any noted member has, neutral for notes without tags, null without notes. */
    private fun color(group: Group): Int? {
        val notes = group.members.mapNotNull { PlayerNotesStore.findByName(it) }
        if (notes.isEmpty()) return null
        val tag = PlayerNotesStore.tags.firstOrNull { tag -> notes.any { tag.id in it.tags } }
        return tag?.color ?: NoteText.NEUTRAL
    }

    // ------------------------------------------------------------------------------- tooltip

    /** Adds a line under each noted member of a group's tooltip, and how to edit at the end. */
    @JvmStatic
    fun tooltip(stack: ItemStack, lines: MutableList<Component>) {
        if (!PlayerNotesFeature.partyFinderEnabled()) return
        // Tooltips are built on other threads too (the creative search); the notes are the client thread's.
        if (!Minecraft.getInstance().isSameThread) return
        val group = verdict(stack).group ?: return
        var appended = false
        for (member in group.members) {
            val note = PlayerNotesStore.findByName(member) ?: continue
            val line = Component.literal("   ").append(NoteText.summary(note, 48))
            val at = lines.indexOfFirst { memberLine(plain(it), member) }
            if (at >= 0) {
                lines.add(at + 1, line)
            } else {
                // Another mod rewrote the member lines: the notes go at the end, under the name.
                if (!appended) lines.add(Component.empty())
                appended = true
                lines.add(Component.literal(member).withStyle(ChatFormatting.GRAY))
                lines.add(line)
            }
        }
        val key = PlayerNotesFeature.KEY
        if (key != null && !key.isUnbound) {
            lines.add(Component.literal("Press ").withStyle(ChatFormatting.DARK_GRAY)
                .append(key.translatedKeyMessage.copy().withStyle(ChatFormatting.GRAY))
                .append(Component.literal(" to note these players").withStyle(ChatFormatting.DARK_GRAY)))
        }
    }

    private fun memberLine(text: String, member: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.length > member.length && trimmed.startsWith(member, ignoreCase = true) && trimmed[member.length] == ':'
    }

    // ------------------------------------------------------------------------------ corner tag

    private const val SHADOW = 0xC0000000.toInt()

    /** The tag in the corner of a group's item; called for every slot a menu draws. */
    @JvmStatic
    fun drawBadge(graphics: GuiGraphicsExtractor, slot: Slot) {
        if (!PlayerNotesFeature.partyFinderEnabled() || PlayerNotesStore.isEmpty() || !slot.hasItem()) return
        val color = verdict(slot.item).color ?: return
        // The top right corner, where neither the stack count nor Item Protection's lock goes.
        val x = slot.x + 9
        val y = slot.y
        tagShape(graphics, x + 1, y + 1, SHADOW)
        tagShape(graphics, x, y, color or 0xFF000000.toInt())
    }

    /** A price tag pointing left, 7 by 5 pixels, with its hole as a gap; the same shape as the text symbol. */
    private fun tagShape(g: GuiGraphicsExtractor, x: Int, y: Int, color: Int) {
        g.fill(x + 2, y, x + 7, y + 1, color)
        g.fill(x + 1, y + 1, x + 7, y + 2, color)
        g.fill(x, y + 2, x + 2, y + 3, color)
        g.fill(x + 3, y + 2, x + 7, y + 3, color)
        g.fill(x + 1, y + 3, x + 7, y + 4, color)
        g.fill(x + 2, y + 4, x + 7, y + 5, color)
    }

    // ------------------------------------------------------------------------------------ key

    /** The Player Notes key in a menu: over a group it opens the notes on the group's members. */
    @JvmStatic
    fun keyPressed(screen: Screen): Boolean {
        if (!PlayerNotesFeature.enabled() || TextInputFocus.isTyping(screen)) return false
        val container = screen as? AbstractContainerScreen<*> ?: return false
        val slot = (container as AbstractContainerScreenAccessor).`alpaka$hoveredSlot`() ?: return false
        if (!slot.hasItem()) return false
        val group = group(slot.item) ?: return false
        PlayerNotesFeature.openEditor(screen, group.members)
        return true
    }

    private fun plain(text: Component): String {
        val s = text.string
        return if (s.indexOf('§') < 0) s else s.replace(Regex("§."), "")
    }
}
