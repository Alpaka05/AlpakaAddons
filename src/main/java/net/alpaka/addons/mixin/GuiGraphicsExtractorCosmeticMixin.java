package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.client.gui.GuiItemFade;
import net.alpaka.addons.features.chat.ChatBlurFeature;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The looks the mod adds while GUI elements are extracted: faded items and the note that a screen
 * blurs the world. Optional; the scissor mirror and the element sink, which the mod's own drawing
 * relies on, stay in {@link GuiGraphicsExtractorMixin}.
 *
 * Each of these hooks only ever makes something look a little different. If one of them finds no
 * target the others still work: an item fades without its count, or the HUD's blurred panels
 * blur behind themselves under a menu that already blurs them.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class GuiGraphicsExtractorCosmeticMixin {

    /**
     * A screen asks for vanilla's menu blur, which goes over the whole HUD: the HUD's own blurred
     * panels can skip theirs while it is open (ChatBlurFeature#requestForHud).
     */
    @Inject(method = "blurBeforeThisStratum", at = @At("HEAD"))
    private void alpaka$noteMenuBlur(CallbackInfo ci) {
        ChatBlurFeature.onMenuBlur();
    }

    /** Notes a faded item as it is extracted; its atlas blit is drawn later. See {@link GuiItemFade}. */
    @WrapOperation(
            method = "item(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;addItem(Lnet/minecraft/client/renderer/state/gui/GuiItemRenderState;)V")
    )
    private void alpaka$noteFadedItem(GuiRenderState renderState, GuiItemRenderState item, Operation<Void> original) {
        GuiItemFade.onItemExtracted(item);
        original.call(renderState, item);
    }

    /** The durability and cooldown bars fade with their item. */
    @ModifyArg(
            method = {"itemBar", "itemCooldown"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;IIIII)V"),
            index = 5
    )
    private int alpaka$fadeItemBar(int color) {
        return GuiItemFade.decorationColor(color);
    }

    /** And so does the stack count. */
    @ModifyArg(
            method = "itemCount",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;IIIZ)V"),
            index = 4
    )
    private int alpaka$fadeItemCount(int color) {
        return GuiItemFade.decorationColor(color);
    }
}
