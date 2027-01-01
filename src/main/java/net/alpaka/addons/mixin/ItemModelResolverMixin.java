package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.alpaka.addons.features.resourcepack.OriginalTextures;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Every item is drawn through here, in menus, hands and the world; see OriginalTextures. */
@Mixin(ItemModelResolver.class)
public class ItemModelResolverMixin {
    @ModifyExpressionValue(method = {"appendItemLayers", "shouldPlaySwapAnimation", "swapAnimationScale"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;get(Lnet/minecraft/core/component/DataComponentType;)Ljava/lang/Object;"))
    private Object alpaka$originalModel(Object model, @Local(argsOnly = true) ItemStack stack) {
        return OriginalTextures.model(stack, (Identifier) model);
    }
}
