package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.alpaka.addons.features.chat.ChatPeekFeature;
import net.alpaka.addons.features.chat.MenuChatFeature;
import net.alpaka.addons.features.tooltip.ScrollableTooltipsFeature;
import net.alpaka.addons.features.zoom.ZoomFeature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void onMouseScroll(long window, double xoffset, double yoffset, CallbackInfo info) {
        if (ZoomFeature.handlesScroll()) {
            if (yoffset != 0) {
                ZoomFeature.onMouseScroll(yoffset);
            }
            info.cancel();
            return;
        }
        // Scrolls the held-open chat instead of the hotbar.
        if (ChatPeekFeature.onScroll(yoffset)) {
            info.cancel();
            return;
        }
        // Scrolls the chat open over a menu instead of the menu.
        if (MenuChatFeature.onScroll(yoffset)) {
            info.cancel();
            return;
        }
        // Scrolls an oversized tooltip instead of the screen under it.
        var screen = Minecraft.getInstance().gui.screen();
        if (screen != null && !(screen instanceof ScrollableTooltipsFeature.KeepsWheel) && ScrollableTooltipsFeature.onScroll(yoffset)) {
            info.cancel();
        }
    }

    /**
     * Chat in Menus: a click goes to the chat open over the menu when it lands on something of the
     * chat's - the input line, a suggestion, a tab, a clickable line - and to the menu otherwise.
     */
    @WrapOperation(
            method = "onButton",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z")
    )
    private boolean alpaka$menuChatClick(Screen screen, MouseButtonEvent event, boolean doubleClick, Operation<Boolean> original) {
        return MenuChatFeature.onMouseClicked(screen, event, doubleClick) || original.call(screen, event, doubleClick);
    }

    /**
     * Chat in Menus: the chat hears a release too, which ends a drag in its input line, and keeps
     * it from the menu when the press was the chat's.
     */
    @WrapOperation(
            method = "onButton",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseReleased(Lnet/minecraft/client/input/MouseButtonEvent;)Z")
    )
    private boolean alpaka$menuChatRelease(Screen screen, MouseButtonEvent event, Operation<Boolean> original) {
        return MenuChatFeature.onMouseReleased(screen, event) || original.call(screen, event);
    }

    /** Chat in Menus: a drag that started on the chat stays the chat's. */
    @WrapOperation(
            method = "handleAccumulatedMovement",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/Screen;mouseDragged(Lnet/minecraft/client/input/MouseButtonEvent;DD)Z")
    )
    private boolean alpaka$menuChatDrag(Screen screen, MouseButtonEvent event, double dx, double dy, Operation<Boolean> original) {
        return MenuChatFeature.onMouseDragged(screen, event, dx, dy) || original.call(screen, event, dx, dy);
    }
}
