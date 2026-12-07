package net.alpaka.addons.features.dungeon.puzzle;

import net.alpaka.addons.features.dungeon.puzzle.BoulderBoard.Push;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Finds the fewest pushes that open a way from the corridor to the far row of a Boulder board.
 *
 * A breadth-first search over whole boards: each push of a box the player can reach, into an empty
 * cell, is one step, and walking costs nothing. The first board that lets the player walk through
 * ends it, so the plan has as few pushes as possible. On the eight layouts known so far that is at
 * most 9 pushes and about 11 000 boards (puzzles-floor.md 1.9); an unknown layout that would take
 * far more gives up at {@link #MAX_BOARDS} rather than stall the game.
 *
 * Pushes towards the chest and to either side are tried first. Backward pushes are only used when
 * nothing else works: no known plan needs one, and whether those faces have a handle at all is not
 * known. Boxes are never pushed into each other (critic.md 3.1).
 *
 * Pure: the caller reads the board, and says which first pushes really have a handle to click.
 */
public final class BoulderSearch {

    /** Boards looked at before the search gives up. */
    public static final int MAX_BOARDS = 200_000;

    private static final Set<Push> SIDEWAYS_AND_FORWARD = Collections.unmodifiableSet(EnumSet.of(Push.FORWARD, Push.RIGHT, Push.LEFT));
    private static final Set<Push> ALL_PUSHES = Collections.unmodifiableSet(EnumSet.allOf(Push.class));

    /** One push: the box in {@code cell} moves in {@code push}. */
    public record Step(int cell, Push push) {
        /** Where the box ends up. */
        public int target() {
            return BoulderBoard.targetCell(cell, push);
        }

        /** The board after this push. */
        public long apply(long boxes) {
            return (boxes & ~(1L << cell)) | (1L << target());
        }
    }

    public enum Outcome {
        /** The way is already open; nothing to push. */
        OPEN,
        /** A plan was found. */
        PLAN,
        /** No pushes can open this board. */
        NO_PLAN,
        /** The search gave up before finding a plan. */
        TOO_HARD
    }

    /** The search's answer; {@code steps} is empty unless the outcome is {@link Outcome#PLAN}. */
    public record Result(Outcome outcome, List<Step> steps, int boards) {
        public boolean found() {
            return outcome == Outcome.OPEN || outcome == Outcome.PLAN;
        }
    }

    /** Which of the pushes possible right now may start the plan (a handle is there to click). */
    @FunctionalInterface
    public interface FirstPush {
        boolean allowed(int cell, Push push);

        FirstPush ANY = (cell, push) -> true;
    }

    private BoulderSearch() {}

    /** The fewest pushes that open {@code boxes}; the first one must pass {@code firstPush}. */
    public static Result solve(long boxes, FirstPush firstPush) {
        Result result = solve(boxes, firstPush, SIDEWAYS_AND_FORWARD, MAX_BOARDS);
        if (result.outcome() != Outcome.NO_PLAN) return result;
        return solve(boxes, firstPush, ALL_PUSHES, MAX_BOARDS);
    }

    static Result solve(long boxes, FirstPush firstPush, Set<Push> pushes, int maxBoards) {
        boxes &= BoulderBoard.BOARD;
        long startReach = BoulderBoard.reachable(boxes);
        if ((startReach & BoulderBoard.BACK_ROW) != 0) return new Result(Outcome.OPEN, List.of(), 1);
        boolean allowForward = pushes.contains(Push.FORWARD);
        boolean allowRight = pushes.contains(Push.RIGHT);
        boolean allowLeft = pushes.contains(Push.LEFT);
        boolean allowBack = pushes.contains(Push.BACK);
        if (!allowForward && !allowRight && !allowLeft && !allowBack) return new Result(Outcome.NO_PLAN, List.of(), 1);

        // The boards in the order they were found, each with its cached reachable mask, parent,
        // and the push that made it, so reachable() is only computed once per board.
        int initCap = Math.max(1, Math.min(maxBoards, 2048));
        long[] boards = new long[initCap];
        long[] reaches = new long[initCap];
        int[] parent = new int[initCap];
        int[] move = new int[initCap];
        // Primitive open-addressing set avoids Long boxing and HashMap.Node overhead across up to 200k states.
        LongOpenHashSet seen = new LongOpenHashSet(Math.max(16, Math.min(maxBoards, 4096)));
        boards[0] = boxes;
        reaches[0] = startReach;
        parent[0] = -1;
        int size = 1;
        seen.add(boxes);

        final int cols = BoulderBoard.COLS;
        final long boardMask = BoulderBoard.BOARD;
        final long firstCol = BoulderBoard.FIRST_COL;
        final long lastCol = BoulderBoard.LAST_COL;
        final long backRow = BoulderBoard.BACK_ROW;

        for (int head = 0; head < size; head++) {
            long board = boards[head];
            long reach = reaches[head];
            long empty = boardMask & ~board;

            // Bitboard-parallel detection of every legal box push per direction, preserving exact
            // cell-ascending then Push-ordinal BFS visit order while skipping unpushable boxes.
            long fwdMask = allowForward ? (board & (empty << cols) & (reach >>> cols)) : 0L;
            long rightMask = allowRight ? (board & ((empty & ~firstCol) >>> 1) & ((reach & ~lastCol) << 1)) : 0L;
            long leftMask = allowLeft ? (board & ((empty & ~lastCol) << 1) & ((reach & ~firstCol) >>> 1)) : 0L;
            long backMask = allowBack ? (board & (empty >>> cols) & (reach << cols)) : 0L;

            // On the initial board with a custom FirstPush callback, consult firstPush for every
            // box and allowed direction before legality filtering so stateful callbacks see the exact same calls.
            boolean customFirst = head == 0 && firstPush != FirstPush.ANY;
            long iterMask = customFirst ? board : (fwdMask | rightMask | leftMask | backMask);

            for (long rest = iterMask; rest != 0; rest &= rest - 1) {
                int cell = Long.numberOfTrailingZeros(rest);
                long bit = 1L << cell;
                for (int pOrd = 0; pOrd < 4; pOrd++) {
                    long next;
                    if (pOrd == 0) {
                        if (!allowForward) continue;
                        if (customFirst && !firstPush.allowed(cell, Push.FORWARD)) continue;
                        if ((fwdMask & bit) == 0) continue;
                        next = (board ^ bit) | (bit >>> cols);
                    } else if (pOrd == 1) {
                        if (!allowRight) continue;
                        if (customFirst && !firstPush.allowed(cell, Push.RIGHT)) continue;
                        if ((rightMask & bit) == 0) continue;
                        next = (board ^ bit) | (bit << 1);
                    } else if (pOrd == 2) {
                        if (!allowLeft) continue;
                        if (customFirst && !firstPush.allowed(cell, Push.LEFT)) continue;
                        if ((leftMask & bit) == 0) continue;
                        next = (board ^ bit) | (bit >>> 1);
                    } else {
                        if (!allowBack) continue;
                        if (customFirst && !firstPush.allowed(cell, Push.BACK)) continue;
                        if ((backMask & bit) == 0) continue;
                        next = (board ^ bit) | (bit << cols);
                    }
                    if (!seen.add(next)) continue;
                    if (size == maxBoards) return new Result(Outcome.TOO_HARD, List.of(), size);
                    if (size == boards.length) {
                        int newCap = Math.min(maxBoards, size * 2);
                        boards = Arrays.copyOf(boards, newCap);
                        reaches = Arrays.copyOf(reaches, newCap);
                        parent = Arrays.copyOf(parent, newCap);
                        move = Arrays.copyOf(move, newCap);
                    }
                    long nextReach = BoulderBoard.reachable(next);
                    boards[size] = next;
                    reaches[size] = nextReach;
                    parent[size] = head;
                    move[size] = cell * 4 + pOrd;
                    size++;
                    if ((nextReach & backRow) != 0) return new Result(Outcome.PLAN, planTo(size - 1, parent, move), size);
                }
            }
        }
        return new Result(Outcome.NO_PLAN, List.of(), size);
    }

    private static List<Step> planTo(int node, int[] parent, int[] move) {
        List<Step> steps = new ArrayList<>();
        for (int at = node; parent[at] >= 0; at = parent[at]) {
            steps.add(new Step(move[at] / 4, Push.values()[move[at] % 4]));
        }
        Collections.reverse(steps);
        return List.copyOf(steps);
    }

    /**
     * The rest of {@code plan} when {@code board} is exactly what its first push makes of
     * {@code from}, otherwise null. The rest is then still a shortest plan: a shorter one from
     * {@code board} would have made a shorter one from {@code from} too.
     */
    public static List<Step> afterFirst(List<Step> plan, long from, long board) {
        if (plan.isEmpty() || plan.getFirst().apply(from) != board) return null;
        return plan.subList(1, plan.size());
    }

    /**
     * Whether {@code steps} can be done in order from {@code boxes}, each push legal at its turn, and
     * leaves the way open.
     */
    public static boolean works(long boxes, List<Step> steps) {
        long board = boxes & BoulderBoard.BOARD;
        for (Step step : steps) {
            long next = BoulderBoard.push(board, BoulderBoard.reachable(board), step.cell(), step.push());
            if (next < 0) return false;
            board = next;
        }
        return BoulderBoard.open(board);
    }
}
