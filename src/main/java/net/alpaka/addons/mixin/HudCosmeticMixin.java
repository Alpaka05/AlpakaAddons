package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.tooltip.OldMasterStarsFeature;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * How the held item's name above the hotbar looks: kept up, and with Old Master Stars. Optional;
 * the mod's HUD overlays and the chat's place in the HUD stay in {@link HudMixin}. The two hooks
 * are independent of each other.
 */
@Mixin(Hud.class)
public class HudCosmeticMixin {
    @Shadow private int toolHighlightTimer;
    @Shadow private ItemStack lastToolHighlight;

    /**
     * Keeps the held item's name up. Vanilla counts the highlight timer down every tick and fades
     * the name once it drops below ten; topping it up after that count keeps the fade from ever
     * starting, while an empty hand still clears the name the vanilla way.
     */
    @Inject(method = "tick()V", at = @At("TAIL"))
    private void alpaka$keepItemNameVisible(CallbackInfo ci) {
        if (AlpakaConfig.instance.persistentItemNameEnabled && !this.lastToolHighlight.isEmpty()) {
            this.toolHighlightTimer = Math.max(this.toolHighlightTimer, 20);
        }
    }

    /** Old Master Stars for the held item's name above the hotbar; the tooltip is done by its feature. */
    @WrapOperation(
            method = "extractSelectedItemName",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;")
    )
    private Component alpaka$oldMasterStars(ItemStack stack, Operation<Component> original) {
        return OldMasterStarsFeature.applyHeld(original.call(stack));
    }
}
