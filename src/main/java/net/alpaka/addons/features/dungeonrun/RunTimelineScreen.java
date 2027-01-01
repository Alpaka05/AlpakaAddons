package net.alpaka.addons.features.dungeonrun;

import com.mojang.blaze3d.platform.InputConstants;
import net.alpaka.addons.client.AlpakaConfirmScreen;
import net.alpaka.addons.client.gui.AlpakaStyle;
import net.alpaka.addons.client.gui.GuiFont;
import net.alpaka.addons.client.gui.ModernGuiUtils;
import net.alpaka.addons.client.gui.NoticeHost;
import net.alpaka.addons.config.AlpakaConfig;
import net.alpaka.addons.features.dungeonmap.DungeonParty;
import net.alpaka.addons.utils.MouseButtons;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The run timeline: the recorded runs of a floor on the left, and the chosen one on the right as a
 * horizontal timeline - the clear, blood and boss as bands, the splits, puzzles, and every player's
 * deaths in a row of their own, colored by class - with the splits table below, each split against
 * the best run on the floor.
 *
 * Drawn with {@link AlpakaStyle}, the config menu's look. Hovering anything on the timeline says
 * what it is; a split hovered in the table lights up on the timeline and the other way round.
 */
public final class RunTimelineScreen extends Screen implements NoticeHost {

    private static final int WIN_W = 640;
    private static final int WIN_H = 380;
    private static final int MIN_W = 380;
    private static final int MIN_H = 220;
    /** Space kept free around the window, as the config screen keeps. */
    private static final int MARGIN = 8;
    private static final int DONE_W = 56;
    private static final int LIST_W = 128;
    private static final int LIST_ROW_H = 24;
    private static final int LIST_GAP = 2;
    /** Room for the lane names left of the timeline: as wide as the longest name, within these. */
    private static final int LABEL_MIN_W = 46;
    private static final int LABEL_MAX_W = 96;
    private static final int BAND_H = 11;
    private static final int TABLE_ROW_H = 11;
    /** The splits table's number columns; below {@link #TABLE_WIDE} wide only time and difference fit. */
    private static final int COL_W = 54;
    private static final int COL_NARROW_W = 46;
    private static final int TABLE_WIDE = 300;
    private static final int CHIP_H = 16;
    private static final int ICON = 14;

    /** A split reached sooner than in the compared run, and later. */
    private static final int FASTER = 0xFF4CC38A;
    private static final int SLOWER = 0xFFE5534B;
    /** The best run, as the chat line's gold. */
    private static final int GOLD = 0xFFFFB347;
    private static final int PUZZLE_SOLVED = 0xFF5BE38A;
    private static final int CLEAR_TINT = 0x5A8DEE;
    private static final int BLOOD_TINT = 0xE5534B;
    private static final int BOSS_TINT = 0xB04FFF;

    private final Screen parent;
    private long openTimeMs;
    private long lastFrameMs = System.currentTimeMillis();

    private List<String> floors = new ArrayList<>();
    private String floor;
    private RunStore.Floor data;
    private final List<Row> rows = new ArrayList<>();
    private DungeonRun selected;
    private View view;

    private final Scroll listScroll = new Scroll();
    private final Scroll tableScroll = new Scroll();
    /** Where the mouse wheel goes, set while drawing. */
    private int listTop, listBottom, listLeft, listRight, tableTop, tableBottom, tableLeft, tableRight;

    /** The split under the mouse, in the table or on the timeline, or null. */
    private String hoveredSplit;
    private String hoveredSplitNext;
    private String tooltip;
    private final List<Hit> hits = new ArrayList<>();
    /** Where the first death and the boss entry split were drawn this frame; for the screenshot tour. */
    private int devDeathX = -1, devDeathY, devSplitX = -1, devSplitY;

    /**
     * A run in the list, its text worked out once when the floor is shown. {@code rightColor} is the
     * color of the right-hand note before {@link #ink}, 0 for a muted one.
     */
    private record Row(DungeonRun run, String when, String time, String left, String right, int rightColor) {}

    private record Hit(int x, int y, int w, int h, Runnable action) {}

    /** What a lane shows: the splits, the puzzles, or one player. */
    private enum LaneKind { SPLITS, PUZZLES, PLAYER }

    private record Lane(LaneKind kind, String label, int color, DungeonRun.Teammate player) {}

    /** Everything drawn for the chosen run, worked out once when it is chosen. */
    private static final class View {
        final DungeonRun run;
        final DungeonRun reference;
        final boolean referenceIsBest;
        final List<RunSplits.Split> splits;
        final List<RunSplits.Band> bands;
        final List<RunSplits.Band> phases;
        final List<Lane> lanes = new ArrayList<>();
        /** The span the axis covers: the run, or the compared run's splits where they came later. */
        final long axisMs;
        final int deaths;
        /** Each player's events by lowercased name, in time order: their row draws only these. */
        final Map<String, List<RunEvent>> byPlayer = new HashMap<>();

        View(DungeonRun run, DungeonRun reference, boolean referenceIsBest) {
            this.run = run;
            this.reference = reference;
            this.referenceIsBest = referenceIsBest;
            this.splits = RunSplits.compare(run, reference);
            this.bands = RunSplits.bands(run);
            this.phases = RunSplits.bossPhases(run);
            long axis = Math.max(1, run.durationMs);
            for (RunSplits.Split split : splits) {
                if (split.reference() != null) axis = Math.max(axis, split.reference());
            }
            this.axisMs = axis;
            int deathCount = 0;
            boolean puzzles = false;
            for (RunEvent event : run.events) {
                if (event.kind == RunEvent.Kind.DEATH) deathCount++;
                if (event.kind == RunEvent.Kind.PUZZLE_SOLVED || event.kind == RunEvent.Kind.PUZZLE_FAILED) puzzles = true;
                else if (event.player != null) {
                    byPlayer.computeIfAbsent(event.player.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(event);
                }
            }
            this.deaths = deathCount;
            lanes.add(new Lane(LaneKind.SPLITS, "Splits", AlpakaStyle.TEXT_SOFT, null));
            if (puzzles) lanes.add(new Lane(LaneKind.PUZZLES, "Puzzles", AlpakaStyle.TEXT_SOFT, null));
            List<DungeonRun.Teammate> party = new ArrayList<>(run.party);
            // The player's own row first: it is the one they look for.
            party.sort((a, b) -> Boolean.compare(b.self, a.self));
            for (DungeonRun.Teammate teammate : party) {
                lanes.add(new Lane(LaneKind.PLAYER, teammate.name, classColor(teammate.dungeonClass), teammate));
            }
        }
    }

    /** A smoothly scrolled offset. */
    private static final class Scroll {
        double current;
        double target;
        double max;

        void update(float deltaSec) {
            target = Math.max(0, Math.min(max, target));
            current += (target - current) * Math.min(1.0, deltaSec * 14.0);
            if (Math.abs(target - current) < 0.3) current = target;
        }

        int offset() {
            return (int) Math.round(current);
        }

        void by(double amount) {
            target = Math.max(0, Math.min(max, target + amount));
        }
    }

    /**
     * @param floor the floor to show, or null for the latest run of all
     * @param runId the run to show, or null for the floor's latest
     */
    public RunTimelineScreen(Screen parent, String floor, String runId) {
        super(GuiFont.text("Run Timeline"));
        this.parent = parent;
        this.floors = RunStore.floors();
        if (floor == null || !floors.contains(floor)) {
            DungeonRun latest = RunStore.latest();
            if (floor == null && latest != null) {
                floor = latest.floor;
                runId = latest.id;
            } else if (!floors.isEmpty() && !floors.contains(floor)) {
                floor = floors.get(0);
                runId = null;
            }
        }
        if (floor != null) showFloor(floor, runId);
    }

    // ------------------------------------------------------------------------------------- data

    private void showFloor(String floor, String runId) {
        this.floor = floor;
        this.data = RunStore.floor(floor);
        rows.clear();
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        // A best run older than all the latest ones stays on top of the list.
        if (data.best != null && !data.runs.contains(data.best)) rows.add(row(data.best, now, zone));
        for (DungeonRun run : data.runs) rows.add(row(run, now, zone));
        listScroll.target = 0;
        DungeonRun run = data.find(runId);
        select(run != null ? run : rows.isEmpty() ? null : rows.get(0).run());
    }

    private Row row(DungeonRun run, long now, ZoneId zone) {
        String time = RunFormat.clock(run.completed ? run.timeMs() : run.durationMs);
        String left;
        if (!run.completed) left = "Boss not defeated";
        else if (run.rank != null) left = run.rank + (run.score >= 0 ? " · " + run.score : "");
        else left = "";
        if (run.partial) left = left.isEmpty() ? "Joined late" : left + " · Joined late";
        String right = null;
        int rightColor = 0;
        if (data.isBest(run)) {
            right = "Best";
            rightColor = GOLD;
        } else if (data.best != null && run.eligibleForBest()) {
            long delta = run.timeMs() - data.best.timeMs();
            right = RunFormat.delta(delta);
            rightColor = delta <= 0 ? FASTER : SLOWER;
        }
        return new Row(run, RunFormat.played(run.startedAt, now, zone), time, left, right, rightColor);
    }

    private void select(DungeonRun run) {
        selected = run;
        tableScroll.target = 0;
        tableScroll.current = 0;
        if (run == null) {
            view = null;
            return;
        }
        DungeonRun reference;
        boolean isBest;
        if (data.isBest(run)) {
            List<DungeonRun> all = new ArrayList<>(data.runs);
            reference = RunSplits.best(all, run);
            isBest = false;
        } else {
            reference = data.best;
            isBest = true;
        }
        view = new View(run, reference, isBest);
        // The chosen run stays in view in the list.
        int index = indexOf(run);
        if (index >= 0) {
            int top = index * (LIST_ROW_H + LIST_GAP);
            int visible = Math.max(LIST_ROW_H, listBottom - listTop);
            if (top < listScroll.target) listScroll.target = top;
            else if (top + LIST_ROW_H > listScroll.target + visible) listScroll.target = top + LIST_ROW_H - visible;
        }
    }

    private int indexOf(DungeonRun run) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).run() == run) return i;
        return -1;
    }

    private void reload() {
        String keep = floor;
        floors = RunStore.floors();
        if (keep != null && floors.contains(keep)) showFloor(keep, null);
        else if (!floors.isEmpty()) showFloor(floors.get(0), null);
        else {
            floor = null;
            data = null;
            rows.clear();
            select(null);
        }
    }

    // ---------------------------------------------------------------------------------- frame

    @Override
    protected void init() {
        if (openTimeMs == 0L) openTimeMs = System.currentTimeMillis();
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) this.minecraft.gui.setScreen(parent);
    }

    private int winW() {
        return Math.max(Math.min(MIN_W, this.width - 4), Math.min(WIN_W, this.width - MARGIN * 2));
    }

    private int winH() {
        return Math.max(Math.min(MIN_H, this.height - 4), Math.min(WIN_H, this.height - MARGIN * 2));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        long now = System.currentTimeMillis();
        float deltaSec = Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        hits.clear();
        tooltip = null;
        hoveredSplitNext = null;
        devDeathX = -1;
        devSplitX = -1;

        AlpakaStyle.backdrop(graphics, this.width, this.height);
        boolean pushed = AlpakaStyle.beginOpen(graphics, openTimeMs, this.width, this.height);

        int winW = winW();
        int winH = winH();
        int winX = (this.width - winW) / 2;
        int winY = Math.max(2, (this.height - winH) / 2);
        AlpakaStyle.panel(graphics, winX, winY, winW, winH);
        AlpakaStyle.header(graphics, this.font, "Run Timeline", winX, winY, winW);

        int doneX = winX + winW - DONE_W - AlpakaStyle.PAD;
        int doneY = AlpakaStyle.headerButtonY(winY);
        boolean hoverDone = inside(mouseX, mouseY, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H);
        AlpakaStyle.button(graphics, this.font, doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H, "Done", hoverDone, AlpakaStyle.ButtonKind.PRIMARY);
        hits.add(new Hit(doneX, doneY, DONE_W, AlpakaStyle.BUTTON_H, () -> {
            AlpakaStyle.click();
            onClose();
        }));
        int titleEnd = winX + AlpakaStyle.PAD + 2 + GuiFont.width(this.font, "Run Timeline") + 14;
        drawFloorChips(graphics, mouseX, mouseY, titleEnd, winY, doneX - 10 - titleEnd);

        int bodyY = winY + AlpakaStyle.HEADER_H + 6;
        int bodyBottom = winY + winH - AlpakaStyle.PAD;
        if (rows.isEmpty()) {
            drawEmpty(graphics, winX, bodyY, winW, bodyBottom - bodyY);
        } else {
            int listW = Math.min(LIST_W, winW / 3);
            int listX = winX + AlpakaStyle.PAD;
            drawList(graphics, mouseX, mouseY, listX, bodyY, listW, bodyBottom - bodyY, deltaSec);
            int dividerX = listX + listW + 5;
            ModernGuiUtils.drawRect(graphics, dividerX, bodyY, 1, bodyBottom - bodyY, AlpakaStyle.LINE);
            int mainX = dividerX + 7;
            int mainW = winX + winW - AlpakaStyle.PAD - mainX;
            if (view != null) drawMain(graphics, mouseX, mouseY, mainX, bodyY, mainW, bodyBottom - bodyY, deltaSec);
        }

        AlpakaStyle.endOpen(graphics, pushed);
        hoveredSplit = hoveredSplitNext;
        if (tooltip != null) AlpakaStyle.tooltip(graphics, this.font, this.width, this.height, mouseX, mouseY, tooltip);
        net.alpaka.addons.features.notification.AlpakaNotifications.renderOverScreen(graphics);
    }

    // ------------------------------------------------------------------------------- the header

    /** The floors with runs, as small chips; a stepper when they do not all fit. */
    private void drawFloorChips(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int winY, int room) {
        if (floors.isEmpty() || room < 40) return;
        int y = winY + (AlpakaStyle.HEADER_H - CHIP_H) / 2;
        int total = 0;
        for (String f : floors) total += chipW(f) + 2;
        if (total <= room) {
            int cx = x;
            for (String f : floors) {
                int w = chipW(f);
                boolean hover = inside(mouseX, mouseY, cx, y, w, CHIP_H);
                boolean chosen = f.equals(floor);
                if (hover && !chosen) ModernGuiUtils.drawRoundedRect(graphics, cx, y, w, CHIP_H, AlpakaStyle.ROW_RADIUS, AlpakaStyle.ROW_HOVER);
                int color = chosen ? AlpakaStyle.accent() : hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT;
                // Chosen as the config's sidebar marks it: a dot, and the name in the accent.
                if (chosen) ModernGuiUtils.drawRoundedRect(graphics, cx + 3, y + CHIP_H / 2 - 1, 2, 2, 1, color);
                graphics.text(this.font, GuiFont.text(f), cx + 8, y + (CHIP_H - 8) / 2, color, false);
                hits.add(new Hit(cx, y, w, CHIP_H, () -> {
                    if (!f.equals(floor)) {
                        AlpakaStyle.click();
                        showFloor(f, null);
                    }
                }));
                if (hover) tooltip = DungeonRun.floorName(f);
                cx += w + 2;
            }
            return;
        }
        // Too many floors for the header: step through them.
        int index = Math.max(0, floors.indexOf(floor));
        int ly = winY + (AlpakaStyle.HEADER_H - ICON) / 2;
        boolean hoverLeft = inside(mouseX, mouseY, x, ly, ICON, ICON);
        AlpakaStyle.chevronButton(graphics, x, ly, ICON, true, hoverLeft, index > 0);
        String name = floor == null ? "" : floor;
        int nameW = Math.max(GuiFont.width(this.font, "M7"), GuiFont.width(this.font, name));
        graphics.text(this.font, GuiFont.text(name), x + ICON + 4 + (nameW - GuiFont.width(this.font, name)) / 2,
                winY + (AlpakaStyle.HEADER_H - 8) / 2, AlpakaStyle.accent(), false);
        int rx = x + ICON + 8 + nameW;
        boolean hoverRight = inside(mouseX, mouseY, rx, ly, ICON, ICON);
        AlpakaStyle.chevronButton(graphics, rx, ly, ICON, false, hoverRight, index < floors.size() - 1);
        if (index > 0) hits.add(new Hit(x, ly, ICON, ICON, () -> stepFloor(-1)));
        if (index < floors.size() - 1) hits.add(new Hit(rx, ly, ICON, ICON, () -> stepFloor(1)));
    }

    private int chipW(String floor) {
        return GuiFont.width(this.font, floor) + 12;
    }

    private void stepFloor(int by) {
        if (floors.isEmpty()) return;
        int index = floors.indexOf(floor) + by;
        if (index < 0 || index >= floors.size()) return;
        AlpakaStyle.click();
        showFloor(floors.get(index), null);
    }

    private void drawEmpty(GuiGraphicsExtractor graphics, int winX, int y, int winW, int h) {
        int cx = winX + winW / 2;
        int cy = y + h / 2 - 14;
        ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text("No runs recorded yet."), cx, cy, AlpakaStyle.TEXT_SOFT);
        String hint = AlpakaConfig.instance.dungeonRunTimelineEnabled
                ? "Finish a Catacombs run, and its timeline shows up here."
                : "Switch on Dungeon Run Timeline in the config, then finish a Catacombs run.";
        ModernGuiUtils.centeredText(graphics, this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, hint, winW - 24)),
                cx, cy + 14, AlpakaStyle.TEXT_MUTED);
    }

    // ---------------------------------------------------------------------------------- the list

    private void drawList(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h, float deltaSec) {
        AlpakaStyle.groupLabel(graphics, this.font, rows.size() == 1 ? "1 Run" : rows.size() + " Runs", x + 2, y);
        int clipY = y + 12;
        int clipH = h - 12;
        listLeft = x;
        listRight = x + w;
        listTop = clipY;
        listBottom = clipY + clipH;
        listScroll.max = Math.max(0, rows.size() * (LIST_ROW_H + LIST_GAP) - LIST_GAP - clipH);
        listScroll.update(deltaSec);

        boolean inList = inside(mouseX, mouseY, x, clipY, w, clipH);
        graphics.enableScissor(x, clipY, x + w, clipY + clipH);
        for (int i = 0; i < rows.size(); i++) {
            int ry = clipY + i * (LIST_ROW_H + LIST_GAP) - listScroll.offset();
            if (ry + LIST_ROW_H < clipY || ry > clipY + clipH) continue;
            Row row = rows.get(i);
            DungeonRun run = row.run();
            boolean chosen = run == selected;
            boolean hover = inList && inside(mouseX, mouseY, x, ry, w, LIST_ROW_H);
            if (hover && !chosen) ModernGuiUtils.drawRoundedRect(graphics, x, ry, w, LIST_ROW_H, AlpakaStyle.ROW_RADIUS, AlpakaStyle.ROW_HOVER);
            int nameColor = chosen ? AlpakaStyle.accent() : hover ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT;
            ModernGuiUtils.drawRoundedRect(graphics, x + 3, ry + 7, 2, 2, 1, nameColor);

            int timeW = GuiFont.width(this.font, row.time());
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, row.when(), w - 16 - timeW)), x + 9, ry + 3, nameColor, false);
            graphics.text(this.font, GuiFont.text(row.time()), x + w - 4 - timeW, ry + 3,
                    run.completed ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_MUTED, false);

            String right = row.right();
            int rightW = right == null ? 0 : GuiFont.width(this.font, right);
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, row.left(), w - 18 - rightW)), x + 9, ry + 13,
                    run.completed ? AlpakaStyle.TEXT_MUTED : ink(SLOWER), false);
            if (right != null) {
                int rightColor = row.rightColor() == 0 ? AlpakaStyle.TEXT_MUTED : ink(row.rightColor());
                graphics.text(this.font, GuiFont.text(right), x + w - 4 - rightW, ry + 13, rightColor, false);
            }

            if (inside(mouseX, mouseY, x, Math.max(ry, clipY), w, Math.min(ry + LIST_ROW_H, clipY + clipH) - Math.max(ry, clipY))) {
                hits.add(new Hit(x, Math.max(ry, clipY), w, LIST_ROW_H, () -> {
                    if (run != selected) {
                        AlpakaStyle.click();
                        select(run);
                    }
                }));
            }
        }
        AlpakaStyle.scrollFades(graphics, x, clipY, w, clipH, listScroll.offset() > 0, listScroll.offset() < listScroll.max - 0.5);
        graphics.disableScissor();
    }

    // -------------------------------------------------------------------------- the chosen run

    private void drawMain(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h, float deltaSec) {
        View v = view;
        DungeonRun run = v.run;

        // Summary: the floor and time, then when, who and how it compares.
        String title = DungeonRun.floorName(run.floor) + "  " + RunFormat.clock(run.completed ? run.timeMs() : run.durationMs);
        graphics.text(this.font, GuiFont.text(title), x, y, AlpakaStyle.TEXT, false);
        int afterTitle = x + GuiFont.width(this.font, title) + 6;
        if (run.rank != null) {
            String rank = run.rank + (run.score >= 0 ? " (" + run.score + ")" : "");
            graphics.text(this.font, GuiFont.text(rank), afterTitle, y, AlpakaStyle.TEXT_SOFT, false);
        }

        int trashX = x + w - ICON;
        boolean hoverTrash = inside(mouseX, mouseY, trashX, y - 3, ICON, ICON);
        AlpakaStyle.trashButton(graphics, trashX, y - 3, ICON, hoverTrash);
        if (hoverTrash) tooltip = "Delete this run.";
        hits.add(new Hit(trashX, y - 3, ICON, ICON, this::askDelete));

        StringBuilder facts = new StringBuilder(RunFormat.played(run.startedAt, System.currentTimeMillis(), ZoneId.systemDefault()));
        facts.append(" · ").append(run.party.size()).append(run.party.size() == 1 ? " player" : " players");
        facts.append(" · ").append(v.deaths).append(v.deaths == 1 ? " death" : " deaths");
        String factText = facts.toString();
        int line2 = y + 11;
        graphics.text(this.font, GuiFont.text(factText), x, line2, AlpakaStyle.TEXT_MUTED, false);
        int verdictX = x + GuiFont.width(this.font, factText);
        String verdict = null;
        int verdictColor = AlpakaStyle.TEXT_MUTED;
        if (data.isBest(run)) {
            verdict = v.reference != null
                    ? "Your best, " + RunFormat.deltaWords(run.timeMs() - v.reference.timeMs()) + " your next best"
                    : "Your best run on this floor";
            verdictColor = ink(GOLD);
        } else if (!run.completed) {
            verdict = "Boss not defeated";
            verdictColor = ink(SLOWER);
        } else if (run.partial) {
            verdict = "Joined late: the start is missing";
        } else if (v.reference != null) {
            long delta = run.timeMs() - v.reference.timeMs();
            verdict = RunFormat.deltaWords(delta) + " your best";
            verdictColor = ink(delta <= 0 ? FASTER : SLOWER);
        }
        if (verdict != null) {
            int gap = GuiFont.width(this.font, " ");
            String shown = AlpakaStyle.ellipsize(this.font, "· " + verdict, x + w - verdictX - gap);
            graphics.text(this.font, GuiFont.text(shown), verdictX + gap, line2, verdictColor, false);
        }

        // The timeline, then the table in whatever height is left.
        int lanes = v.lanes.size();
        int timelineTop = y + 26;
        int fixed = BAND_H + 4 + 14;
        int tableMin = TABLE_ROW_H * 4 + 6;
        int laneH = Math.max(9, Math.min(13, (h - (timelineTop - y) - fixed - tableMin) / Math.max(1, lanes)));
        int timelineH = fixed + laneH * lanes;
        drawTimeline(graphics, mouseX, mouseY, x, timelineTop, w, laneH);
        int tableY = timelineTop + timelineH + 6;
        drawTable(graphics, mouseX, mouseY, x, tableY, w, y + h - tableY, deltaSec);
    }

    private void askDelete() {
        DungeonRun run = selected;
        if (run == null || this.minecraft == null) return;
        AlpakaStyle.click();
        String when = RunFormat.played(run.startedAt, System.currentTimeMillis(), ZoneId.systemDefault());
        String message = "Deletes the " + DungeonRun.floorName(run.floor) + " run from " + when + ". It can't be brought back.";
        if (data.isBest(run)) message += " It is your best run on this floor; the fastest of the others takes its place.";
        String floorName = run.floor;
        String id = run.id;
        this.minecraft.gui.setScreen(new AlpakaConfirmScreen(this, "Delete Run", message, "Delete", true, () -> {
            RunStore.delete(floorName, id);
            reload();
        }));
    }

    // ------------------------------------------------------------------------------ the timeline

    private void drawTimeline(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int laneH) {
        View v = view;
        DungeonRun run = v.run;
        int widest = 0;
        for (Lane lane : v.lanes) widest = Math.max(widest, GuiFont.width(this.font, lane.label()));
        int labelW = Math.max(LABEL_MIN_W, Math.min(Math.min(LABEL_MAX_W, w / 4), widest + 10));
        int plotX = x + labelW;
        int plotW = Math.max(20, w - labelW - 4);
        long axis = v.axisMs;

        // Bands: the clear, the blood room and the boss, the boss split into its phases.
        int bandY = y;
        for (RunSplits.Band band : v.bands) {
            if (band.section() == RunSplits.Section.BOSS && !v.phases.isEmpty()) continue;
            drawBand(graphics, mouseX, mouseY, band, plotX, plotW, axis, bandY, tint(band.section()), 0x50, band.label());
        }
        for (int i = 0; i < v.phases.size(); i++) {
            RunSplits.Band phase = v.phases.get(i);
            drawBand(graphics, mouseX, mouseY, phase, plotX, plotW, axis, bandY, BOSS_TINT, i % 2 == 0 ? 0x58 : 0x38, phase.label());
        }

        // Lanes: names on the left, a soft stripe behind every other one.
        int lanesY = y + BAND_H + 4;
        int lanesH = laneH * v.lanes.size();
        for (int i = 0; i < v.lanes.size(); i++) {
            Lane lane = v.lanes.get(i);
            int ly = lanesY + i * laneH;
            if (i % 2 == 0) ModernGuiUtils.drawRect(graphics, x, ly, w, laneH, AlpakaStyle.fade(AlpakaStyle.ROW, 0.55f));
            String label = lane.label();
            int color = lane.kind() == LaneKind.PLAYER ? laneColor(lane) : AlpakaStyle.TEXT_MUTED;
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, label, labelW - 8)), x + 3,
                    ly + (laneH - 8) / 2, color, false);
            if (lane.kind() == LaneKind.PLAYER && inside(mouseX, mouseY, x, ly, labelW - 4, laneH)) {
                DungeonRun.Teammate teammate = lane.player();
                String cls = teammate.dungeonClass == null || teammate.dungeonClass.isEmpty() ? "Class not seen" : teammate.dungeonClass;
                tooltip = teammate.name + (teammate.self ? " (you)" : "") + "\n" + cls;
            }
        }

        // A faint line down from every split, lit while the split is hovered.
        for (RunSplits.Split split : v.splits) {
            int sx = xOf(split.t(), plotX, plotW, axis);
            boolean lit = split.label().equals(hoveredSplit);
            ModernGuiUtils.drawRect(graphics, sx, lanesY, 1, lanesH, lit ? AlpakaStyle.accentDim() : AlpakaStyle.fade(AlpakaStyle.LINE, 0.8f));
        }

        for (int i = 0; i < v.lanes.size(); i++) {
            Lane lane = v.lanes.get(i);
            int cy = lanesY + i * laneH + laneH / 2;
            switch (lane.kind()) {
                case SPLITS -> drawSplitLane(graphics, mouseX, mouseY, plotX, plotW, axis, cy, laneH);
                case PUZZLES -> drawPuzzleLane(graphics, mouseX, mouseY, plotX, plotW, axis, cy, laneH);
                case PLAYER -> drawPlayerLane(graphics, mouseX, mouseY, lane, plotX, plotW, axis, cy, laneH);
            }
        }

        // A cursor with its time while the mouse is over the timeline, unless a marker under it already
        // says what happened when. Worked out first, so the axis labels leave its time chip alone.
        int axisY = lanesY + lanesH + 1;
        boolean cursor = tooltip == null && inside(mouseX, mouseY, plotX, y, plotW + 1, axisY + 12 - y);
        int cursorX = Math.max(plotX, Math.min(plotX + plotW, mouseX));
        String cursorLabel = cursor ? RunFormat.clock(Math.round((cursorX - plotX) / (double) plotW * axis)) : "";
        int chipW = GuiFont.width(this.font, cursorLabel) + 6;
        int chipX = Math.max(plotX - 3, Math.min(plotX + plotW - chipW + 3, cursorX - chipW / 2));

        // The axis.
        ModernGuiUtils.drawRect(graphics, plotX, axisY, plotW, 1, AlpakaStyle.DIVIDER);
        long step = RunFormat.axisStep(axis, plotW, 40);
        int lastLabelEnd = Integer.MIN_VALUE;
        for (long t = 0; t <= axis; t += step) {
            int tx = xOf(t, plotX, plotW, axis);
            ModernGuiUtils.drawRect(graphics, tx, axisY + 1, 1, 2, AlpakaStyle.DIVIDER);
            String label = RunFormat.clock(t);
            int lw = GuiFont.width(this.font, label);
            int lx = Math.max(plotX - 2, Math.min(plotX + plotW - lw + 2, tx - lw / 2));
            boolean underChip = cursor && lx < chipX + chipW + 2 && lx + lw > chipX - 2;
            if (lx > lastLabelEnd + 4 && !underChip) {
                graphics.text(this.font, GuiFont.text(label), lx, axisY + 4, AlpakaStyle.TEXT_MUTED, false);
                lastLabelEnd = lx + lw;
            }
        }
        // The run's end, where the axis goes on for the compared run.
        if (axis > run.durationMs) {
            int ex = xOf(run.durationMs, plotX, plotW, axis);
            ModernGuiUtils.drawRect(graphics, ex, lanesY, 1, lanesH + 3, AlpakaStyle.TEXT_MUTED);
        }

        if (cursor) {
            ModernGuiUtils.drawRect(graphics, cursorX, lanesY, 1, lanesH, AlpakaStyle.fade(AlpakaStyle.accent(), 0.45f));
            graphics.nextStratum();
            ModernGuiUtils.drawRoundedRect(graphics, chipX, axisY + 2, chipW, 11, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.PANEL);
            ModernGuiUtils.drawRoundedOutline(graphics, chipX, axisY + 2, chipW, 11, AlpakaStyle.FIELD_RADIUS, AlpakaStyle.accentDim());
            graphics.text(this.font, GuiFont.text(cursorLabel), chipX + 3, axisY + 4, AlpakaStyle.accent(), false);
        }
    }

    private void drawBand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, RunSplits.Band band, int plotX, int plotW,
                          long axis, int y, int tint, int alpha, String label) {
        int bx = xOf(band.from(), plotX, plotW, axis);
        int ex = xOf(band.to(), plotX, plotW, axis);
        int bw = Math.max(1, ex - bx - 1);
        ModernGuiUtils.drawRoundedRect(graphics, bx, y, bw, BAND_H, 2, (alpha << 24) | tint);
        int lw = GuiFont.width(this.font, label);
        if (lw + 6 <= bw) {
            graphics.text(this.font, GuiFont.text(label), bx + (bw - lw) / 2, y + (BAND_H - 8) / 2 + 1, AlpakaStyle.TEXT, false);
        }
        if (inside(mouseX, mouseY, bx, y, bw, BAND_H)) {
            tooltip = label + "\n" + RunFormat.clock(band.from()) + " to " + RunFormat.clock(band.to())
                    + "\n" + RunFormat.clock(band.length()) + " long";
        }
    }

    private void drawSplitLane(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int plotX, int plotW, long axis, int cy, int laneH) {
        View v = view;
        String refName = v.referenceIsBest ? "your best" : "your next best";
        for (RunSplits.Split split : v.splits) {
            int sx = xOf(split.t(), plotX, plotW, axis);
            boolean lit = split.label().equals(hoveredSplit);
            Long delta = split.delta();
            if (split.reference() != null) {
                int rx = xOf(split.reference(), plotX, plotW, axis);
                int color = ink(delta != null && delta <= 0 ? FASTER : SLOWER);
                // From the compared run's moment to this run's: green where this run was there first.
                if (rx != sx) ModernGuiUtils.drawRect(graphics, Math.min(rx, sx), cy, Math.abs(rx - sx), 2, AlpakaStyle.fade(color, lit ? 1f : 0.75f));
                ModernGuiUtils.drawRect(graphics, rx, cy - laneH / 2 + 2, 1, laneH - 4, AlpakaStyle.TEXT_MUTED);
            }
            if (split.label().equals("Boss Entry")) {
                devSplitX = sx;
                devSplitY = cy + 1;
            }
            int size = lit ? 7 : 5;
            ModernGuiUtils.drawRoundedRect(graphics, sx - size / 2, cy + 1 - size / 2, size, size, 1,
                    split.label().equals(RunSplits.BOSS_DOWN) ? ink(GOLD) : AlpakaStyle.accent());
            if (inside(mouseX, mouseY, sx - 3, cy - laneH / 2, 7, laneH)) {
                hoveredSplitNext = split.label();
                StringBuilder tip = new StringBuilder(split.label()).append("\nat ").append(RunFormat.clock(split.t()));
                if (delta != null) {
                    tip.append("\n").append(RunFormat.deltaWords(delta)).append(' ').append(refName)
                            .append(" (").append(RunFormat.clock(split.reference())).append(')');
                }
                tooltip = tip.toString();
            }
        }
    }

    private void drawPuzzleLane(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int plotX, int plotW, long axis, int cy, int laneH) {
        for (RunEvent event : view.run.events) {
            boolean solved = event.kind == RunEvent.Kind.PUZZLE_SOLVED;
            if (!solved && event.kind != RunEvent.Kind.PUZZLE_FAILED) continue;
            int ex = xOf(event.t, plotX, plotW, axis);
            int color = ink(solved ? PUZZLE_SOLVED : SLOWER);
            dot(graphics, ex, cy + 1, 5, color);
            if (inside(mouseX, mouseY, ex - 3, cy - laneH / 2, 7, laneH)) {
                String name = event.detail == null ? "Puzzle" : event.detail;
                tooltip = name + (solved ? " solved" : " failed")
                        + (event.player != null ? "\nby " + event.player : "")
                        + "\nat " + RunFormat.clock(event.t);
            }
        }
    }

    private void drawPlayerLane(GuiGraphicsExtractor graphics, int mouseX, int mouseY, Lane lane, int plotX, int plotW,
                                long axis, int cy, int laneH) {
        DungeonRun run = view.run;
        String name = lane.player().name;
        int color = laneColor(lane);
        List<RunEvent> mine = view.byPlayer.getOrDefault(name.toLowerCase(Locale.ROOT), List.of());
        // F7/M7 terminals: small ticks, under everything else.
        for (RunEvent event : mine) {
            if (event.kind != RunEvent.Kind.TERMINAL) continue;
            int ex = xOf(event.t, plotX, plotW, axis);
            ModernGuiUtils.drawRect(graphics, ex, cy - 2, 1, 5, AlpakaStyle.fade(color, 0.7f));
            if (inside(mouseX, mouseY, ex - 2, cy - laneH / 2, 5, laneH)) {
                tooltip = (event.detail == null ? "Terminal" : event.detail) + "\nby " + name + "\nat " + RunFormat.clock(event.t);
            }
        }
        // Deaths, the time spent as a ghost, and the revive.
        for (int i = 0; i < mine.size(); i++) {
            RunEvent death = mine.get(i);
            if (death.kind != RunEvent.Kind.DEATH) continue;
            RunEvent revive = null;
            for (int j = i + 1; j < mine.size(); j++) {
                RunEvent next = mine.get(j);
                if (next.kind == RunEvent.Kind.REVIVE) {
                    revive = next;
                    break;
                }
                if (next.kind == RunEvent.Kind.DEATH) break;
            }
            int dx = xOf(death.t, plotX, plotW, axis);
            long ghostEnd = revive != null ? revive.t : run.durationMs;
            int gx = xOf(ghostEnd, plotX, plotW, axis);
            if (gx > dx) ModernGuiUtils.drawRect(graphics, dx, cy, gx - dx, 2, AlpakaStyle.fade(color, 0.4f));
            if (inside(mouseX, mouseY, dx - 3, cy - laneH / 2, 7, laneH)) {
                tooltip = name + " died\n" + (death.detail == null ? "Died" : death.detail) + "\nat " + RunFormat.clock(death.t)
                        + (revive != null ? ", a ghost for " + RunFormat.clock(revive.t - death.t) : ", not revived");
            }
        }
        for (RunEvent event : mine) {
            int ex = xOf(event.t, plotX, plotW, axis);
            if (event.kind == RunEvent.Kind.DEATH) {
                dot(graphics, ex, cy + 1, 6, color);
                if (devDeathX < 0) {
                    devDeathX = ex;
                    devDeathY = cy + 1;
                }
            } else if (event.kind == RunEvent.Kind.REVIVE) {
                dot(graphics, ex, cy + 1, 6, color);
                dot(graphics, ex, cy + 1, 4, AlpakaStyle.PANEL);
                if (inside(mouseX, mouseY, ex - 3, cy - laneH / 2, 7, laneH)) {
                    tooltip = name + " back\n" + (event.detail == null ? "Revived" : event.detail) + "\nat " + RunFormat.clock(event.t);
                }
            }
        }
    }

    // --------------------------------------------------------------------------------- the table

    private void drawTable(GuiGraphicsExtractor graphics, int mouseX, int mouseY, int x, int y, int w, int h, float deltaSec) {
        View v = view;
        if (h < TABLE_ROW_H * 2) return;
        ModernGuiUtils.drawRect(graphics, x, y - 3, w, 1, AlpakaStyle.LINE);
        // Split | Time | vs Best | Segment | vs Best; a narrow window keeps the first three.
        boolean wide = w >= TABLE_WIDE;
        int colW = wide ? COL_W : COL_NARROW_W;
        int segDeltaR = x + w - 4;
        int segR = segDeltaR - colW;
        int deltaR = wide ? segR - colW : segDeltaR;
        int timeR = deltaR - colW;
        int labelRoom = timeR - GuiFont.width(this.font, "00:00") - 6 - x;
        String refHeader = v.reference == null ? "+/-" : v.referenceIsBest ? "vs Best" : "vs Next";
        graphics.text(this.font, GuiFont.text("Split"), x + 3, y + 1, AlpakaStyle.TEXT_MUTED, false);
        rightText(graphics, "Time", timeR, y + 1, AlpakaStyle.TEXT_MUTED);
        rightText(graphics, refHeader, deltaR, y + 1, AlpakaStyle.TEXT_MUTED);
        if (wide) {
            rightText(graphics, "Segment", segR, y + 1, AlpakaStyle.TEXT_MUTED);
            rightText(graphics, refHeader, segDeltaR, y + 1, AlpakaStyle.TEXT_MUTED);
        }

        int clipY = y + TABLE_ROW_H + 1;
        int clipH = h - TABLE_ROW_H - 1;
        tableLeft = x;
        tableRight = x + w;
        tableTop = clipY;
        tableBottom = clipY + clipH;
        tableScroll.max = Math.max(0, v.splits.size() * TABLE_ROW_H - clipH);
        tableScroll.update(deltaSec);
        if (v.splits.isEmpty()) {
            graphics.text(this.font, GuiFont.text("No splits in this run."), x + 3, clipY + 2, AlpakaStyle.TEXT_MUTED, false);
            return;
        }
        boolean inTable = inside(mouseX, mouseY, x, clipY, w, clipH);
        graphics.enableScissor(x, clipY, x + w, clipY + clipH);
        for (int i = 0; i < v.splits.size(); i++) {
            RunSplits.Split split = v.splits.get(i);
            int ry = clipY + i * TABLE_ROW_H - tableScroll.offset();
            if (ry + TABLE_ROW_H < clipY || ry > clipY + clipH) continue;
            boolean hover = inTable && inside(mouseX, mouseY, x, ry, w, TABLE_ROW_H);
            boolean lit = hover || split.label().equals(hoveredSplit);
            if (lit) ModernGuiUtils.drawRoundedRect(graphics, x, ry, w, TABLE_ROW_H, 2, AlpakaStyle.ROW_HOVER);
            if (hover) hoveredSplitNext = split.label();
            int ty = ry + (TABLE_ROW_H - 8) / 2 + 1;
            int labelColor = split.label().equals(RunSplits.BOSS_DOWN) ? ink(GOLD) : lit ? AlpakaStyle.TEXT : AlpakaStyle.TEXT_SOFT;
            graphics.text(this.font, GuiFont.text(AlpakaStyle.ellipsize(this.font, split.label(), labelRoom)), x + 3, ty, labelColor, false);
            rightText(graphics, RunFormat.clock(split.t()), timeR, ty, AlpakaStyle.TEXT);
            deltaText(graphics, split.delta(), deltaR, ty);
            if (wide) {
                rightText(graphics, RunFormat.clock(split.segment()), segR, ty, AlpakaStyle.TEXT_SOFT);
                deltaText(graphics, split.segmentDelta(), segDeltaR, ty);
            }
        }
        AlpakaStyle.scrollFades(graphics, x, clipY, w, clipH, tableScroll.offset() > 0, tableScroll.offset() < tableScroll.max - 0.5);
        graphics.disableScissor();
    }

    private void deltaText(GuiGraphicsExtractor graphics, Long delta, int right, int y) {
        if (delta == null) {
            rightText(graphics, "-", right, y, AlpakaStyle.TEXT_MUTED);
            return;
        }
        rightText(graphics, RunFormat.delta(delta), right, y, ink(delta <= 0 ? FASTER : SLOWER));
    }

    private void rightText(GuiGraphicsExtractor graphics, String text, int right, int y, int color) {
        graphics.text(this.font, GuiFont.text(text), right - GuiFont.width(this.font, text), y, color, false);
    }

    // ---------------------------------------------------------------------------------- drawing

    private static int xOf(long t, int plotX, int plotW, long axis) {
        return plotX + (int) Math.round(Math.max(0, Math.min(axis, t)) / (double) axis * plotW);
    }

    private static void dot(GuiGraphicsExtractor graphics, int cx, int cy, int size, int color) {
        ModernGuiUtils.drawRoundedRect(graphics, cx - size / 2, cy - size / 2, size, size, size / 2, color);
    }

    private static int tint(RunSplits.Section section) {
        return switch (section) {
            case CLEAR -> CLEAR_TINT;
            case BLOOD -> BLOOD_TINT;
            case BOSS -> BOSS_TINT;
        };
    }

    /** Hypixel's class color, the one the Leap Menu and the map use; 0 for a class not seen. */
    static int classColor(String dungeonClass) {
        Integer color = DungeonParty.INSTANCE.classColor(dungeonClass);
        return color != null ? color : 0;
    }

    /** A player's row color as it reads on the panel; soft text when their class was never seen. */
    private static int laneColor(Lane lane) {
        return lane.color() == 0 ? AlpakaStyle.TEXT_SOFT : ink(lane.color());
    }

    /** Whether the menus are light: their panel is brighter than mid-gray. */
    private static boolean lightTheme() {
        int c = AlpakaStyle.PANEL;
        return ((c >> 16) & 0xFF) * 299 + ((c >> 8) & 0xFF) * 587 + (c & 0xFF) * 114 > 128 * 1000;
    }

    /** A bright color as it reads on the panel: unchanged on a dark theme, darker on a light one. */
    private static int ink(int argb) {
        if (!lightTheme()) return argb;
        int a = argb & 0xFF000000;
        int r = ((argb >> 16) & 0xFF) * 55 / 100;
        int g = ((argb >> 8) & 0xFF) * 55 / 100;
        int b = (argb & 0xFF) * 55 / 100;
        return a | r << 16 | g << 8 | b;
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return AlpakaStyle.inside(mx, my, x, y, w, h);
    }

    /** Where the first death, or the boss entry split, was drawn: for the screenshot tour's hover. */
    public int[] devPoint(boolean death) {
        return death ? new int[] {devDeathX, devDeathY} : new int[] {devSplitX, devSplitY};
    }

    // ------------------------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean isDoubleClick) {
        if (event.button() != MouseButtons.LEFT) return super.mouseClicked(event, isDoubleClick);
        int mx = (int) event.x();
        int my = (int) event.y();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit hit = hits.get(i);
            if (inside(mx, my, hit.x(), hit.y(), hit.w(), hit.h())) {
                hit.action().run();
                return true;
            }
        }
        return super.mouseClicked(event, isDoubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int mx = (int) mouseX;
        int my = (int) mouseY;
        if (mx >= listLeft && mx < listRight && my >= listTop && my < listBottom) {
            listScroll.by(-scrollY * 20);
            return true;
        }
        if (mx >= tableLeft && mx < tableRight && my >= tableTop && my < tableBottom) {
            tableScroll.by(-scrollY * TABLE_ROW_H * 2);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            int index = indexOf(selected) + (key == InputConstants.KEY_UP ? -1 : 1);
            if (index >= 0 && index < rows.size()) select(rows.get(index).run());
            return true;
        }
        if (key == InputConstants.KEY_LEFT || key == InputConstants.KEY_RIGHT) {
            stepFloor(key == InputConstants.KEY_LEFT ? -1 : 1);
            return true;
        }
        return super.keyPressed(event);
    }
}
