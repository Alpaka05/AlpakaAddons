package net.alpaka.addons.features.playernotes

import com.google.common.collect.ImmutableMultimap
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.PlayerFaceExtractor
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.core.UUIDUtil
import net.minecraft.world.item.component.ResolvableProfile
import java.util.UUID
import java.util.WeakHashMap

/**
 * The faces in the note menus. A player around you shows their skin as the game has it; anyone
 * else the skin kept with their note from when they were last seen, and failing that the default
 * skin. Nothing is looked up online for a face.
 */
internal object NoteHeads {
    private class Kept(val skin: String, val profile: ResolvableProfile)

    private val profiles = WeakHashMap<PlayerNote, Kept>()

    fun draw(graphics: GuiGraphicsExtractor, name: String, id: UUID?, note: PlayerNote?, x: Int, y: Int, size: Int) {
        val connection = Minecraft.getInstance().connection
        val online = connection?.getPlayerInfo(name)?.takeIf { info ->
            id == null || info.profile.id() == id
        }
        if (online != null) {
            PlayerFaceExtractor.extractRenderState(graphics, online.skin, x, y, size)
            return
        }
        val kept = note?.let { profileOf(it) }
        if (kept != null) {
            PlayerFaceExtractor.extractRenderState(graphics, kept, x, y, size)
            return
        }
        PlayerFaceExtractor.extractRenderState(graphics,
            DefaultPlayerSkin.get(id ?: UUIDUtil.createOfflinePlayerUUID(name)), x, y, size)
    }

    private fun profileOf(note: PlayerNote): ResolvableProfile? {
        if (note.skin.isEmpty()) return null
        profiles[note]?.takeIf { it.skin == note.skin }?.let { return it.profile }
        val id = note.id() ?: UUID.nameUUIDFromBytes(note.skin.toByteArray())
        val property = if (note.skinSignature.isEmpty()) Property("textures", note.skin)
        else Property("textures", note.skin, note.skinSignature)
        val profile = ResolvableProfile.createResolved(GameProfile(id, note.name.ifEmpty { "alpaka" },
            PropertyMap(ImmutableMultimap.of("textures", property))))
        profiles[note] = Kept(note.skin, profile)
        return profile
    }
}
