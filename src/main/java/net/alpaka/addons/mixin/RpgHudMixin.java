package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.alpaka.addons.features.rpghud.RpgCluster;
import net.alpaka.addons.features.rpghud.RpgHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * RPG HUD: takes vanilla's hearts, armor, food, air and mount hearts, the action bar line and the
 * hotbar's texture off the screen while the mod's block stands in for them, and moves the held
 * item's name above it. (The experience bar is hidden in {@link ContextualBarsRpgHudMixin}.)
 *
 * Every element is stopped inside the method that draws it, never by skipping the call to that
 * method. Fabric API wraps those calls so that other mods can replace or frame an element, and
 * VanillaHUD (OneClient) records what an element drew to show it in a place of its own: with the
 * call skipped it never learned that the element had gone, and next to Gnetum it went on showing
 * the hearts, armor and food it had recorded last. An element that runs and draws nothing is
 * recorded as empty.
 *
 * The hooks are optional, so they are built to fail safe one by one: the action bar is only hidden
 * once {@link RpgHud#onOverlayMessage} has been reached, which is what proves its text arrives at
 * the chips, and the hotbar only loses its texture once the hook that draws the panel has run. A
 * missing hide hook leaves a vanilla element next to the bars, which is ugly but loses nothing.
 */
@Mixin(Hud.class)
public abstract class RpgHudMixin {

    /** Every overlay message, Hypixel's action bar and client-side ones (the dismount hint, other mods) alike. */
    @Inject(method = "setOverlayMessage", at = @At("HEAD"))
    private void alpaka$rpgHudReadsOverlay(Component message, boolean animateColor, CallbackInfo ci) {
        RpgHud.onOverlayMessage(message);
    }

    /**
     * The action bar's line: gone while the chips show what it says, and otherwise lifted with the
     * item name, above the block that stands where vanilla writes it.
     */
    @WrapMethod(method = "extractOverlayMessage")
    private void alpaka$rpgHudNoActionBar(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, Operation<Void> original) {
        if (RpgHud.hidesActionBar()) return;
        int lift = RpgHud.itemNameLift();
        if (lift == 0) {
            original.call(graphics, deltaTracker);
            return;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(0.0f, -lift);
        original.call(graphics, deltaTracker);
        graphics.pose().popMatrix();
    }

    /** The bar shows health. */
    @Inject(method = "extractHearts", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoHearts(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** SkyBlock's defense is not vanilla's armor points; the worn pieces have slots of their own. */
    @Inject(method = "extractArmor", at = @At("HEAD"), cancellable = true)
    private static void alpaka$rpgHudNoArmorRow(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** SkyBlock has no hunger. */
    @Inject(method = "extractFood", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoFood(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** The air is a chip. */
    @Inject(method = "extractAirBubbles", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoAirBubbles(CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** A mount's hearts would land in the bars; its health is a chip. */
    @Inject(method = "extractVehicleHealth", at = @At("HEAD"), cancellable = true)
    private void alpaka$rpgHudNoMountHearts(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (RpgHud.active()) ci.cancel();
    }

    /** The block's panel and selection mark, on screen before the hotbar's items. */
    @Inject(method = "extractItemHotbar", at = @At("HEAD"))
    private void alpaka$rpgHudPanelUnderHotbar(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        RpgCluster.drawUnderHotbar(graphics);
    }

    /** The hotbar's texture and its selection frame, which the panel and its mark replace. */
    @WrapOperation(
            method = "extractItemHotbar",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V")
    )
    private void alpaka$rpgHudOwnHotbar(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                        int x, int y, int width, int height, Operation<Void> original) {
        if (RpgCluster.replaces(sprite)) return;
        original.call(graphics, pipeline, sprite, x, y, width, height);
    }

    /**
     * The held item's name, lifted above the chips. While a second chip row is up it uses that
     * line, and the name - shown for two seconds after a switch - stays away for that time.
     */
    @WrapMethod(method = "extractSelectedItemName")
    private void alpaka$rpgHudLiftsItemName(GuiGraphicsExtractor graphics, Operation<Void> original) {
        int lift = RpgHud.itemNameLift();
        if (lift == 0) {
            original.call(graphics);
            return;
        }
        if (RpgHud.itemNameHidden()) return;
        graphics.pose().pushMatrix();
        graphics.pose().translate(0.0f, -lift);
        original.call(graphics);
        graphics.pose().popMatrix();
    }
}
