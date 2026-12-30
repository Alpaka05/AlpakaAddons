package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.alpaka.addons.features.resourcepack.OriginalTextures;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * Original Textures puts SkyBlock's pack under the others. Only the opened packs are reordered, not
 * the selection, so the Resource Packs screen and the options keep theirs.
 */
@Mixin(PackRepository.class)
public class PackRepositoryMixin {
    @ModifyReturnValue(method = "openAllSelected", at = @At("RETURN"))
    private List<PackResources> alpaka$placeSkyblockPack(List<PackResources> packs) {
        // A singleplayer world's data packs have a repository of their own.
        if ((Object) this != Minecraft.getInstance().getResourcePackRepository()) return packs;
        return OriginalTextures.onPacksOpened(packs);
    }
}
