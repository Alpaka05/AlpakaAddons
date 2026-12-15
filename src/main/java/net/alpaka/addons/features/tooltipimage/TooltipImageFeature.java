package net.alpaka.addons.features.tooltipimage;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.AlpakaAddons;
import net.alpaka.addons.client.AlpakaKeyBinds;
import net.alpaka.addons.client.AlpakaKeyCategory;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.mixin.AbstractContainerScreenAccessor;
import net.alpaka.addons.utils.AlpakaPrefix;
import net.alpaka.addons.utils.TextInputFocus;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Tooltip &amp; Menu Images: a key that saves the tooltip of the item under the mouse as a picture,
 * or with Shift the whole chest menu, ready to paste into Discord.
 *
 * The picture is not a crop of the screen. The tooltip, or the menu's box with its title and items,
 * is drawn again off screen by the game's own GUI renderer ({@link PictureRenderer}) onto a
 * transparent canvas, at a whole multiple of its GUI size (Picture Scale), so it looks exactly as in
 * the game - Hypixel's colors, the tooltip frame, enchantment glint - with nothing of the world or
 * the darkened screen behind it, however large the game's window or GUI scale is.
 *
 * It goes to {@code screenshots/alpaka/} under the item's or the menu's name and the time
 * ({@link PictureFiles}) and, with Copy to Clipboard on, onto the clipboard as a PNG
 * ({@link PictureClipboard}). A chat line says where it went, with links to the file and the folder.
 * Vanilla's screenshot code is not used at all, so a mod that replaces it (Screenshot Message
 * Enhancer in OneClient) changes nothing here.
 *
 * The tooltip is the one the menu shows: the hook in GuiGraphicsExtractorTooltipImageMixin notes
 * each tooltip as it is drawn, so other mods' lines and a scrolled tooltip's hidden lines are in
 * the picture too, all of them. Without a tooltip on screen (the hook missing, or another mod
 * hiding it) it is built from the hovered item the way the menu builds it.
 *
 * The key is unbound until the player picks one. Like the Item Value key it is read from the
 * menu's own key presses, since a key mapping hears nothing while a screen is open, and a key held
 * down takes one picture. Typing into a search or a sign never takes one. Nothing here sends
 * anything to the server.
 */
public final class TooltipImageFeature {
    private TooltipImageFeature() {}

    public static KeyMapping KEY;

    /** A tooltip older than this is no longer the one on screen; the item is used instead. */
    private static final long TOOLTIP_FRESH_NANOS = TimeUnit.MILLISECONDS.toNanos(250);
    /** A picture that never came back (a lost GPU callback) stops blocking the next after this. */
    private static final long BUSY_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(10);

    /** The tooltip drawn last, as it reached the screen. */
    private static List<ClientTooltipComponent> lastLines;
    private static Font lastFont;
    private static Identifier lastStyle;
    private static boolean lastGap;
    private static long lastTooltipAt;
    private static Screen lastTooltipScreen;

    /** The key is down: repeats while it is held take no further picture. */
    private static boolean held;
    /** When the picture under way was asked for, or 0. One at a time. */
    private static long busySince;
    /** Where the last picture went, for the screenshot tour. */
    private static volatile Path lastSaved;

    public static void register() {
        KEY = AlpakaKeyBinds.register(new KeyMapping("key.alpaka.tooltip_image", InputConstants.Type.KEYBOARD,
                InputConstants.UNKNOWN.getValue(), AlpakaKeyCategory.CATEGORY));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?>)) return;
            // A key let go while no menu was open never reached the release below.
            held = false;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
                    !KEY.matches(event) || !keyPressed(s, event.hasShiftDown()));
            ScreenKeyboardEvents.afterKeyRelease(screen).register((s, event) -> {
                if (KEY.matches(event)) held = false;
            });
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                    !KEY.matchesMouse(event) || !keyPressed(s, event.hasShiftDown()));
            ScreenMouseEvents.afterMouseRelease(screen).register((s, event, consumed) -> {
                if (KEY.matchesMouse(event)) held = false;
                return consumed;
            });
        });
    }

    /**
     * Called by GuiGraphicsExtractorTooltipImageMixin for every tooltip the game draws. Only keeps
     * references: the lists are built new each frame, so nothing is copied here.
     */
    public static void onTooltipDrawn(Font font, List<ClientTooltipComponent> lines, Identifier style, boolean extraSpaceAfterFirstLine) {
        if (!AlpakaConfig.instance.tooltipImageEnabled || KEY == null || KEY.isUnbound()) return;
        lastLines = lines;
        lastFont = font;
        lastStyle = style;
        lastGap = extraSpaceAfterFirstLine;
        lastTooltipAt = System.nanoTime();
        lastTooltipScreen = Minecraft.getInstance().gui.screen();
    }

    /** For the screenshot tour: the key pressed in the open menu, with Shift for the menu. */
    public static void devCapture(boolean menu) {
        Screen screen = Minecraft.getInstance().gui.screen();
        held = false;
        if (screen != null) keyPressed(screen, menu);
        held = false;
    }

    /** For the screenshot tour: the last picture's file, or null. */
    public static Path lastSaved() {
        return lastSaved;
    }

    /** The key in a menu. True when it was this feature's, so the menu does not get it too. */
    static boolean keyPressed(Screen screen, boolean shift) {
        if (!AlpakaConfig.instance.tooltipImageEnabled) return false;
        if (TextInputFocus.isTyping(screen)) return false;
        if (!(screen instanceof AbstractContainerScreen<?> container)) return false;
        if (held) return true;
        held = true;

        long now = System.nanoTime();
        if (busySince != 0L && now - busySince < BUSY_TIMEOUT_NANOS) return true;
        if (!PictureRenderer.available()) {
            notice(Component.literal("Pictures are off: another mod changed how the game draws menus.").withStyle(ChatFormatting.RED));
            return true;
        }

        Capture capture = shift ? menuCapture(container) : tooltipCapture(container, now);
        if (capture == null) return true;
        int scale = PictureLayout.scale(capture.guiWidth, capture.guiHeight,
                AlpakaConfig.instance.tooltipImageScale, PictureRenderer.maxEdge());
        if (scale < 1) {
            notice(Component.literal("That one is too big for a picture.").withStyle(ChatFormatting.RED));
            return true;
        }
        busySince = now;
        LocalDateTime time = LocalDateTime.now();
        PictureRenderer.submit(new PictureRenderer.Job(capture.guiWidth, capture.guiHeight, scale, capture.draw,
                pixels -> Util.ioPool().execute(() -> save(capture, pixels, time)),
                reason -> failed(reason)));
        return true;
    }

    /** What goes on a picture: its GUI size, how to draw it, and what it shows. */
    private record Capture(int guiWidth, int guiHeight, Consumer<GuiGraphicsExtractor> draw,
                           Component title, String fallbackName) {}

    // --- tooltip ---

    private static Capture tooltipCapture(AbstractContainerScreen<?> screen, long now) {
        ItemStack hovered = hoveredItem(screen);
        List<ClientTooltipComponent> lines;
        Font font;
        Identifier style;
        boolean gap;
        if (lastLines != null && lastTooltipScreen == screen && now - lastTooltipAt < TOOLTIP_FRESH_NANOS) {
            lines = new ArrayList<>(lastLines);
            font = lastFont;
            style = lastStyle;
            gap = lastGap;
        } else if (!hovered.isEmpty()) {
            Minecraft mc = Minecraft.getInstance();
            lines = itemTooltip(mc, hovered);
            font = mc.font;
            style = hovered.get(DataComponents.TOOLTIP_STYLE);
            gap = true;
        } else {
            notice(Component.literal("Hover over an item for its tooltip, or hold Shift for the whole menu.").withStyle(ChatFormatting.GRAY));
            return null;
        }
        if (lines.isEmpty()) return null;

        int textWidth = 0;
        int textHeight = gap && lines.size() != 1 ? 0 : -2;
        for (ClientTooltipComponent line : lines) {
            textWidth = Math.max(textWidth, line.getWidth(font));
            textHeight += line.getHeight(font);
        }
        int width = textWidth;
        int height = textHeight;
        int at = PictureLayout.TOOLTIP_MARGIN;
        Component title = hovered.isEmpty() ? Component.literal("the tooltip") : hovered.getHoverName();
        return new Capture(PictureLayout.tooltipCanvas(width), PictureLayout.tooltipCanvas(height),
                g -> drawTooltip(g, font, lines, style, gap, at, width, height),
                title, hovered.isEmpty() ? "Tooltip" : hovered.getHoverName().getString());
    }

    /** The tooltip a menu builds for an item, as AbstractContainerScreen does: its lines, the picture part second. */
    private static List<ClientTooltipComponent> itemTooltip(Minecraft mc, ItemStack stack) {
        List<ClientTooltipComponent> lines = new ArrayList<>();
        for (Component text : Screen.getTooltipFromItem(mc, stack)) {
            FormattedCharSequence line = text.getVisualOrderText();
            lines.add(ClientTooltipComponent.create(line));
        }
        stack.getTooltipImage().ifPresent(image -> lines.add(lines.isEmpty() ? 0 : 1, ClientTooltipComponent.create(image)));
        return lines;
    }

    /**
     * The tooltip as {@code GuiGraphicsExtractor.tooltip} draws it, at a fixed place instead of next
     * to the mouse: the box, then every line's text, then every line's picture part (a bundle's
     * items, a map). Drawn here rather than through that method so mods that move or cut the
     * tooltip on screen (Scrollable Tooltips) leave the picture whole.
     */
    private static void drawTooltip(GuiGraphicsExtractor g, Font font, List<ClientTooltipComponent> lines, Identifier style,
                                    boolean gap, int at, int width, int height) {
        TooltipRenderUtil.extractTooltipBackground(g, at, at, width, height, style);
        int y = at;
        for (int i = 0; i < lines.size(); i++) {
            ClientTooltipComponent line = lines.get(i);
            line.extractText(g, font, at, y);
            y += line.getHeight(font) + (gap && i == 0 ? 2 : 0);
        }
        y = at;
        for (int i = 0; i < lines.size(); i++) {
            ClientTooltipComponent line = lines.get(i);
            line.extractImage(font, at, y, width, height, g);
            y += line.getHeight(font) + (gap && i == 0 ? 2 : 0);
        }
    }

    private static ItemStack hoveredItem(AbstractContainerScreen<?> screen) {
        Slot slot = ((AbstractContainerScreenAccessor) screen).alpaka$hoveredSlot();
        return slot != null && slot.hasItem() ? slot.getItem() : ItemStack.EMPTY;
    }

    // --- menu ---

    private static final Identifier CHEST = Identifier.withDefaultNamespace("textures/gui/container/generic_54.png");
    private static final int CHEST_WIDTH = 176;
    /** Where the bottom edge of the chest texture starts: the strip under the hotbar row. */
    private static final int CHEST_EDGE_V = 215;
    /** Where the player's part of the chest texture starts. */
    private static final int CHEST_INVENTORY_V = 126;
    private static final int LABEL_COLOR = 0xFF404040;

    /** One slot's item, copied at the key press: the menu may change before the picture is drawn. */
    private record SlotItem(ItemStack stack, int x, int y, boolean fake, Identifier emptyIcon) {}

    /**
     * The chest menu as ContainerScreen draws it, without the hovered slot's highlight and the
     * tooltip: the box, the title and the rows. The player's inventory under it only with Include
     * Your Inventory on; otherwise the box is closed with the texture's bottom edge. Every SkyBlock
     * menu is a chest menu; other menus (a furnace, the player's own inventory) are not taken.
     */
    private static Capture menuCapture(AbstractContainerScreen<?> screen) {
        if (!(screen.getMenu() instanceof ChestMenu chest)) {
            notice(Component.literal("Only chest menus can be taken as a whole, like every SkyBlock menu.").withStyle(ChatFormatting.GRAY));
            return null;
        }
        boolean withInventory = AlpakaConfig.instance.tooltipImageInventory;
        int rows = chest.getRowCount();
        int height = PictureLayout.chestHeight(rows, withInventory);
        List<SlotItem> items = new ArrayList<>();
        for (Slot slot : chest.slots) {
            if (!slot.isActive()) continue;
            if (slot.container instanceof Inventory && !withInventory) continue;
            if (slot.x < 0 || slot.y < 0 || slot.x + 16 > CHEST_WIDTH || slot.y + 16 > height) continue;
            ItemStack stack = slot.getItem();
            items.add(new SlotItem(stack.copy(), slot.x, slot.y, slot.isFake(), stack.isEmpty() ? slot.getNoItemIcon() : null));
        }
        Component title = screen.getTitle().copy();
        Component inventoryLabel = Component.translatable("container.inventory");
        Font font = Minecraft.getInstance().font;
        return new Capture(CHEST_WIDTH, height,
                g -> drawChest(g, font, rows, withInventory, title, inventoryLabel, items),
                title, title.getString());
    }

    private static void drawChest(GuiGraphicsExtractor g, Font font, int rows, boolean withInventory,
                                  Component title, Component inventoryLabel, List<SlotItem> items) {
        int top = PictureLayout.CHEST_TOP + rows * PictureLayout.CHEST_ROW;
        g.blit(RenderPipelines.GUI_TEXTURED, CHEST, 0, 0, 0.0f, 0.0f, CHEST_WIDTH, top, 256, 256);
        if (withInventory) {
            g.blit(RenderPipelines.GUI_TEXTURED, CHEST, 0, top, 0.0f, CHEST_INVENTORY_V, CHEST_WIDTH, PictureLayout.CHEST_INVENTORY, 256, 256);
        } else {
            g.blit(RenderPipelines.GUI_TEXTURED, CHEST, 0, top, 0.0f, CHEST_EDGE_V, CHEST_WIDTH, PictureLayout.CHEST_BOTTOM_EDGE, 256, 256);
        }
        g.text(font, title, 8, 6, LABEL_COLOR, false);
        if (withInventory) {
            // Where ContainerScreen puts it: 94 above the bottom of its image, which is 114 + 18 a row
            // high, one more than the texture it draws.
            int imageHeight = 114 + rows * PictureLayout.CHEST_ROW;
            g.text(font, inventoryLabel, 8, imageHeight - 94, LABEL_COLOR, false);
        }
        for (SlotItem item : items) {
            if (item.stack.isEmpty()) {
                if (item.emptyIcon != null) g.blitSprite(RenderPipelines.GUI_TEXTURED, item.emptyIcon, item.x, item.y, 16, 16);
                continue;
            }
            int seed = item.x + item.y * CHEST_WIDTH;
            if (item.fake) {
                g.fakeItem(item.stack, item.x, item.y, seed);
            } else {
                g.item(item.stack, item.x, item.y, seed);
            }
            g.itemDecorations(font, item.stack, item.x, item.y);
        }
    }

    // --- saving ---

    /**
     * On the IO pool: the pixels into a PNG on disk, cropped to what was drawn (a tooltip frame of a
     * resource pack may be smaller than the margin left for it). Then back to the game's thread for
     * the clipboard, which SDL only serves there, and the chat line.
     */
    private static void save(Capture capture, PictureRenderer.Pixels pixels, LocalDateTime time) {
        Minecraft mc = Minecraft.getInstance();
        try {
            int[] argb = pixels.argb();
            for (int i = 0; i < argb.length; i++) argb[i] = PictureLayout.straightAlpha(argb[i]);
            int[] bounds = PictureLayout.contentBounds(argb, pixels.width(), pixels.height());
            if (bounds == null) {
                mc.execute(() -> failed("it came out empty"));
                return;
            }
            int width = bounds[2] - bounds[0];
            int height = bounds[3] - bounds[1];
            byte[] png = PngEncoder.encode(PictureLayout.crop(argb, pixels.width(), bounds), width, height);
            Path dir = mc.gameDirectory.toPath().resolve("screenshots").resolve(PictureFiles.FOLDER);
            Files.createDirectories(dir);
            String base = PictureFiles.baseName(capture.fallbackName, "Picture", time);
            Path file = write(dir, base, png);
            mc.execute(() -> saved(capture, file, png));
        } catch (IOException | RuntimeException e) {
            AlpakaAddons.LOGGER.error("Tooltip & Menu Images: saving the picture failed", e);
            mc.execute(() -> failed("it could not be saved"));
        }
    }

    /** Writes under a free name; another picture taking the name in between moves it to the next one. */
    private static Path write(Path dir, String base, byte[] png) throws IOException {
        while (true) {
            Path file = PictureFiles.uniquePath(dir, base);
            try {
                Files.write(file, png, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                return file;
            } catch (FileAlreadyExistsException taken) {
                // Taken since uniquePath looked; look again.
            }
        }
    }

    private static void saved(Capture capture, Path file, byte[] png) {
        busySince = 0L;
        lastSaved = file;
        Minecraft mc = Minecraft.getInstance();
        boolean copied = AlpakaConfig.instance.tooltipImageClipboard && PictureClipboard.offer(png);

        MutableComponent line = Component.literal("Picture of ").withStyle(ChatFormatting.GRAY)
                .append(capture.title.copy())
                .append(Component.literal(copied ? " copied, ready to paste. " : " saved. ").withStyle(ChatFormatting.GRAY));
        if (AlpakaConfig.instance.tooltipImageClipboard && !copied) {
            line.append(Component.literal("(The clipboard did not take it.) ").withStyle(ChatFormatting.DARK_GRAY));
        }
        line.append(link("[Open]", ChatFormatting.GREEN, file, "Open " + file.getFileName()));
        line.append(Component.literal(" "));
        line.append(link("[Folder]", ChatFormatting.YELLOW, file.getParent(), "Open screenshots/" + PictureFiles.FOLDER));
        notice(line);
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.0f, 0.6f));
    }

    private static Component link(String label, ChatFormatting color, Path target, String hover) {
        return Component.literal(label).withStyle(style -> style.withColor(color)
                .withClickEvent(new ClickEvent.OpenFile(target.toAbsolutePath()))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    private static void failed(String reason) {
        busySince = 0L;
        notice(Component.literal("No picture: " + reason + ".").withStyle(ChatFormatting.RED));
    }

    private static void notice(Component message) {
        AlpakaPrefix.send(message);
    }
}
