package net.alpaka.addons.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.alpaka.addons.client.gui.GuiFont;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The scoreboard's title in the menu font when that is switched on; the lines below are done in
 * {@link ScoreboardEntryFontMixin}. The sidebar is measured from the same components it draws, so
 * it sizes itself to the new font.
 */
@Mixin(Hud.class)
public abstract class HudScoreboardFontMixin {

    /** The last title restyled, the font style then, and what it gave back. Render thread only. */
    @Unique private static Component alpaka$titleIn;
    @Unique private static Style alpaka$titleStyle;
    @Unique private static Component alpaka$titleOut;

    /*
     * The objective keeps its title component until the server changes it, so the restyled one is
     * kept for it rather than built again every frame; a new title or a new font builds it anew.
     */
    @ModifyExpressionValue(method = "displayScoreboardSidebar", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/scores/Objective;getDisplayName()Lnet/minecraft/network/chat/Component;"))
    private Component alpaka$titleInMenuFont(Component title) {
        if (!GuiFont.inScoreboard()) return title;
        Style style = GuiFont.style();
        if (title != alpaka$titleIn || style != alpaka$titleStyle) {
            alpaka$titleIn = title;
            alpaka$titleStyle = style;
            alpaka$titleOut = GuiFont.restyle(title);
        }
        return alpaka$titleOut;
    }
}
