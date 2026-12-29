package net.alpaka.addons.features.market;

import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.features.notification.AlpakaNotifications;
import net.alpaka.addons.mixin.AbstractSignEditScreenAccessor;
import net.alpaka.addons.utils.MouseButtons;
import net.alpaka.addons.utils.SkyblockUtils;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * {@link PriceGuard} on the vanilla sign editor: the warning beside the sign, and the answer held back.
 *
 * Vanilla sends the sign's lines however the editor closes - Done, Escape, or the sign being gone all
 * just clear the screen, and the lines go out as it is removed. So there are two gates, both in
 * {@link net.alpaka.addons.mixin.AbstractSignEditScreenPriceGuardMixin}:
 * <ul>
 * <li>Done, and Enter where another mod makes it close the sign (Skyblocker does), are held: the
 * editor stays open until the price is confirmed again.</li>
 * <li>Any other way out, Escape above all, closes at once as it always did, but a suspicious price
 * that was not confirmed is taken off the sign first. Hypixel takes the empty line as no answer.</li>
 * </ul>
 * The gate looks at the line as it is about to be sent, after Skyblocker's sign calculator has put
 * its result there, so "64*20k" is judged by what it comes to.
 */
public final class SignPriceGuard {
    /** The line of Hypixel's price signs that takes the answer. */
    private static final int ANSWER = 0;
    /** Darker than the menus' red, which is made for dark panels and hard to read on oak. */
    private static final int PRICE_RED = 0xFFA80000;

    /** What the player did that may be closing the editor right now. */
    private enum Input { NONE, KEY, CLICK }

    /** The guard of the sign editor that is open, null for a sign that is no price prompt. */
    private static SignPriceGuard current = null;

    private final AbstractSignEditScreen screen;
    private final Supplier<PriceCheck.Market> market;
    private final PriceHold hold = new PriceHold();
    private Input input = Input.NONE;
    /** What had the focus: a line of the sign, or Done reached with Tab. */
    private GuiEventListener focusBefore = null;
    /** The answer as typed, before anything that hooks Done rewrites the line. */
    private String typedBefore = "";
    /** Whether this key press or click was held back. */
    private boolean heldNow = false;
    /** The value held back: with a calculator it is not what the typed text says by itself. */
    private Double heldValue = null;
    /** The player confirmed twice: the price goes out as it is. */
    private boolean confirmed = false;

    /** The suggestion's button, as last drawn; no width while there is none. */
    private int buttonX;
    private int buttonY;
    private int buttonW = 0;
    private double suggestion = Double.NaN;

    private SignPriceGuard(AbstractSignEditScreen screen, Supplier<PriceCheck.Market> market) {
        this.screen = screen;
        this.market = market;
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            // The input bar is a sign editor too, and guards itself.
            if (!(screen instanceof AbstractSignEditScreen sign) || screen instanceof MarketInputScreen) return;
            // A resize runs init again on the same screen, which also drops its listeners.
            if (current == null || current.screen != sign) {
                Supplier<PriceCheck.Market> market = PriceGuard.market(SignPrompt.of(cleanLines(sign)));
                current = market == null ? null : new SignPriceGuard(sign, market);
            }
            if (current != null) current.listen();
        });
    }

    private static String[] cleanLines(AbstractSignEditScreen sign) {
        String[] lines = ((AbstractSignEditScreenAccessor) sign).alpaka$messages().clone();
        for (int i = 0; i < lines.length; i++) lines[i] = SkyblockUtils.cleanColor(lines[i]);
        return lines;
    }

    private void listen() {
        ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
            begin(event.isEscape() ? Input.NONE : Input.KEY);
            return true;
        });
        ScreenKeyboardEvents.afterKeyPress(screen).register((s, event) -> end());
        ScreenKeyboardEvents.afterKeyRelease(screen).register((s, event) -> {
            if (event.isSelection()) hold.keyReleased();
        });
        ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
            if (event.button() == MouseButtons.LEFT && buttonW > 0
                    && AlpakaStyle.inside(event.x(), event.y(), buttonX, buttonY, buttonW, AlpakaStyle.BUTTON_H)) {
                AlpakaStyle.click();
                accept();
                return false;
            }
            begin(Input.CLICK);
            return true;
        });
        ScreenMouseEvents.afterMouseClick(screen).register((s, event, consumed) -> {
            end();
            return consumed;
        });
        ScreenEvents.afterExtract(screen).register((s, graphics) -> {
            // No key or click is being handled while a frame is drawn, whatever became of the last one.
            input = Input.NONE;
            draw(graphics, graphics.mouseX(), graphics.mouseY());
        });
    }

    private AbstractSignEditScreenAccessor sign() {
        return (AbstractSignEditScreenAccessor) screen;
    }

    private String line() {
        String line = sign().alpaka$messages()[ANSWER];
        return line == null ? "" : line;
    }

    /**
     * The sign's lines as the editor types them: since 26.4 each is a text field of its own. By
     * their class, so a field another mod put on the screen is not taken for one.
     */
    private List<EditBox> fields() {
        List<EditBox> fields = new ArrayList<>();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox field && field.getClass().getEnclosingClass() == AbstractSignEditScreen.class) fields.add(field);
        }
        return fields;
    }

    /** Writes the answer on the sign and into its field, which would otherwise keep the old one. */
    private void write(String text) {
        List<EditBox> fields = fields();
        if (fields.size() > ANSWER && !fields.get(ANSWER).getValue().equals(text)) fields.get(ANSWER).setValue(text);
        sign().alpaka$setMessage(ANSWER, text);
    }

    private void begin(Input by) {
        input = by;
        heldNow = false;
        focusBefore = screen.getFocused();
        typedBefore = line();
    }

    /** After a held Enter, vanilla still steps to the sign's next line; back to where the player was typing. */
    private void end() {
        input = Input.NONE;
        if (!heldNow) return;
        heldNow = false;
        if (focusBefore instanceof EditBox field && fields().contains(field)) {
            moveTo(field);
        } else if (focusBefore != null) {
            screen.setFocused(focusBefore);
        }
    }

    private void moveTo(EditBox field) {
        screen.setFocused(field);
        field.moveCursorToEnd(false);
    }

    /**
     * The number on the line. Commas only separate thousands here: whether Hypixel reads "1,5" as one
     * and a half is not ours to say, and the line goes out as it is.
     */
    private static Double value(String line) {
        return Coins.parseInput(line.replace(",", ""));
    }

    /** The guard of this editor, or null: another sign, or Price Guard switched off. */
    private static SignPriceGuard of(Object screen) {
        return current != null && current.screen == screen && PriceGuard.enabled() ? current : null;
    }

    /** Whether Done may close the editor now. If not, the warning shows and the typed text is put back. */
    public static boolean mayClose(AbstractSignEditScreen screen) {
        SignPriceGuard guard = of(screen);
        return guard == null || guard.mayClose();
    }

    private boolean mayClose() {
        Double value = value(line());
        if (PriceCheck.check(value, market.get()) == null) return true;
        // Escape, or the sign is gone: it closes as ever, and removed() takes the price off.
        if (input == Input.NONE) return true;
        if (hold.confirm(typedBefore, input == Input.KEY, System.currentTimeMillis())) {
            confirmed = true;
            return true;
        }
        heldNow = true;
        heldValue = value;
        write(typedBefore);
        return false;
    }

    /** The editor is closing and vanilla is about to send its lines: a price nobody confirmed stays here. */
    public static void closing(AbstractSignEditScreen screen) {
        SignPriceGuard guard = of(screen);
        if (current != null && current.screen == screen) current = null;
        if (guard == null || guard.confirmed) return;
        PriceCheck.Warning warning = PriceCheck.check(value(guard.line()), guard.market.get());
        if (warning == null) return;
        guard.sign().alpaka$messages()[ANSWER] = "";
        AlpakaNotifications.sendLines("Price Not Sent", warning.notSent().stream().map(line -> (Component) Component.literal(line)).toList());
    }

    /** Writes the answer in red while the warning shows, and in the sign's own color again after. */
    private void mark(boolean suspicious) {
        List<EditBox> fields = fields();
        if (fields.size() > ANSWER) fields.get(ANSWER).setTextColor(suspicious ? PRICE_RED : sign().alpaka$textColor());
    }

    /** The warning to show for what is typed, null for none or while the player is still typing. */
    private PriceCheck.Warning warning() {
        long now = System.currentTimeMillis();
        String line = line();
        hold.typed(line, now);
        if (!hold.shows(now)) return null;
        return PriceCheck.check(hold.held() ? heldValue : value(line), market.get());
    }

    /** Puts the suggested price on the sign, in plain digits: not every prompt of Hypixel's reads "1.27m". */
    private void accept() {
        write(Coins.plain(suggestion, true));
        List<EditBox> fields = fields();
        if (fields.size() > ANSWER) moveTo(fields.get(ANSWER));
        buttonW = 0;
    }

    private void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        buttonW = 0;
        PriceCheck.Warning warning = warning();
        mark(warning != null && PriceGuard.enabled() && !line().isEmpty());
        if (warning == null) return;
        Font font = Minecraft.getInstance().font;
        // Right of the sign, which is 94 wide: under it sits Done, and over it Skyblocker writes its sum.
        int x = screen.width / 2 + 57;
        int w = Math.min(190, screen.width - x - 6);
        int inner = w - 2 * AlpakaStyle.PAD;
        PriceWarning.Table table = PriceWarning.fit(warning, text -> GuiFont.width(font, text), inner);
        List<FormattedCharSequence> hint = new ArrayList<>(font.split(GuiFont.text(PriceWarning.keep(font, warning, hold.held(), inner)), inner));
        String escape = "Esc sends no price";
        if (hint.size() == 1 && GuiFont.width(font, escape) <= inner) hint.add(GuiFont.text(escape).getVisualOrderText());
        int buttonH = warning.hasSuggestion() ? AlpakaStyle.BUTTON_H + 7 : 0;
        int h = 2 * AlpakaStyle.PAD + PriceWarning.TITLE_H + table.height() + 4 + buttonH + hint.size() * 10 - 2;
        // Level with the sign, which stands in the middle, and higher where it would otherwise reach
        // over Done, which vanilla puts in a footer of this height.
        int done = screen.height - HeaderAndFooterLayout.DEFAULT_HEADER_AND_FOOTER_HEIGHT;
        int y = Math.max(6, Math.min((screen.height - h) / 2, done - 6 - h));

        AlpakaStyle.panel(graphics, x, y, w, h);
        int tx = x + AlpakaStyle.PAD;
        int ty = y + AlpakaStyle.PAD;
        PriceWarning.drawTitle(graphics, font, warning, tx, ty, inner);
        ty += PriceWarning.TITLE_H;
        PriceWarning.drawTable(graphics, font, table, tx, ty, inner);
        ty += table.height() + 4;
        if (warning.hasSuggestion()) {
            suggestion = warning.suggestion();
            buttonX = tx;
            buttonY = ty;
            buttonW = inner;
            boolean hover = AlpakaStyle.inside(mouseX, mouseY, buttonX, buttonY, buttonW, AlpakaStyle.BUTTON_H);
            AlpakaStyle.button(graphics, font, buttonX, buttonY, buttonW, AlpakaStyle.BUTTON_H,
                    AlpakaStyle.ellipsize(font, warning.fix(), inner - 8), hover, AlpakaStyle.ButtonKind.PRIMARY);
            ty += buttonH;
        }
        for (FormattedCharSequence line : hint) {
            graphics.text(font, line, tx, ty, AlpakaStyle.TEXT_MUTED, false);
            ty += 10;
        }
    }
}
