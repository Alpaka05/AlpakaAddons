package net.alpaka.addons.features.playernotes;

import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.TextAlignment;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2f;

/**
 * The style of the text under the mouse, whatever it carries. Vanilla's own finder
 * ({@link ActiveTextCollector.ClickableStyleFinder}) is built the same way, but only keeps text with
 * a click event, and a name in chat may only have a hover; the chat lays its lines out for either
 * through {@code ChatComponent.captureClickableText}, so the positions are the drawn ones.
 */
final class StyleUnderMouse implements ActiveTextCollector {
    private final Font font;
    private final int testX;
    private final int testY;
    private Parameters parameters = new Parameters(new Matrix3x2f());
    private Style result;

    StyleUnderMouse(Font font, int x, int y) {
        this.font = font;
        this.testX = x;
        this.testY = y;
    }

    Style result() {
        return this.result;
    }

    @Override
    public Parameters defaultParameters() {
        return this.parameters;
    }

    @Override
    public void defaultParameters(Parameters parameters) {
        this.parameters = parameters;
    }

    @Override
    public void accept(TextAlignment alignment, int x, int y, Parameters parameters, FormattedCharSequence text) {
        int left = alignment.calculateLeft(x, this.font, text);
        GuiTextRenderState state = new GuiTextRenderState(this.font, text, parameters.pose(), left, y,
                ARGB.white(parameters.opacity()), 0, true, true, parameters.scissor());
        ActiveTextCollector.findElementUnderCursor(state, this.testX, this.testY, style -> this.result = style);
    }

    @Override
    public void acceptScrolling(Component text, int centerX, int left, int right, int top, int bottom, Parameters parameters) {
        this.defaultScrollingHelper(text, centerX, left, right, top, bottom, this.font.width(text), this.font.lineHeight, parameters);
    }
}
