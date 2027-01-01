package net.alpaka.addons.features.dungeonrun;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The parts of a run worth comparing: its splits (blood open, boss entry, each boss phase, the
 * kill), the sections the timeline shows as bands, and which run is the best one on a floor.
 *
 * Pure, so the tests can check the arithmetic on runs built from real chat lines.
 */
public final class RunSplits {

    /** The label of the run's last split, when the boss was defeated. */
    public static final String BOSS_DOWN = "Boss Down";

    /** A moment of a run that runs are compared at. */
    public record Checkpoint(String label, long t) {}

    /**
     * One row of the splits table. {@code reference} and {@code referenceSegment} are the compared
     * run's, null where it has no such split.
     */
    public record Split(String label, long t, long segment, Long reference, Long referenceSegment) {
        /** How much later than the compared run this split came; negative is faster. Null without one. */
        public Long delta() {
            return reference == null ? null : t - reference;
        }

        /** How much longer this split's segment took than the compared run's; negative is faster. */
        public Long segmentDelta() {
            return referenceSegment == null ? null : segment - referenceSegment;
        }
    }

    /** What part of a run a band covers. */
    public enum Section { CLEAR, BLOOD, BOSS }

    /** A stretch of the run, drawn as a band over the timeline. */
    public record Band(Section section, String label, long from, long to) {
        public long length() {
            return to - from;
        }
    }

    private RunSplits() {}

    /** The run's splits in the order they happened, each label once. */
    public static List<Checkpoint> checkpoints(DungeonRun run) {
        List<Checkpoint> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (RunEvent event : run.events) {
            String label = label(event, run);
            if (label == null || !seen.add(label)) continue;
            long t = event.kind == RunEvent.Kind.END ? run.timeMs() : event.t;
            result.add(new Checkpoint(label, t));
        }
        return result;
    }

    /** The name of the split an event makes, or null when it makes none. */
    static String label(RunEvent event, DungeonRun run) {
        if (event.kind == null) return null;
        return switch (event.kind) {
            case BLOOD_OPEN -> "Blood Open";
            case WATCHER_DONE -> "Watcher Done";
            case BLOOD_CLEAR -> "Blood Clear";
            case BOSS_ENTER -> "Boss Entry";
            case BOSS_PHASE -> event.detail;
            case END -> run.completed ? BOSS_DOWN : null;
            default -> null;
        };
    }

    /**
     * The run's splits against {@code reference}'s (null for none). A segment runs from the split
     * before it in this run; it is compared only where the reference has the same two splits, so a
     * split missing in one of them never makes a segment look faster than it was.
     */
    public static List<Split> compare(DungeonRun run, DungeonRun reference) {
        List<Checkpoint> mine = checkpoints(run);
        Map<String, Long> theirs = new HashMap<>();
        if (reference != null) {
            for (Checkpoint checkpoint : checkpoints(reference)) theirs.put(checkpoint.label(), checkpoint.t());
        }
        List<Split> result = new ArrayList<>();
        String previous = null;
        long previousT = 0;
        for (Checkpoint checkpoint : mine) {
            Long ref = theirs.get(checkpoint.label());
            Long refSegment = null;
            if (ref != null) {
                Long refPrevious = previous == null ? Long.valueOf(0L) : theirs.get(previous);
                if (refPrevious != null) refSegment = ref - refPrevious;
            }
            result.add(new Split(checkpoint.label(), checkpoint.t(), checkpoint.t() - previousT, ref, refSegment));
            previous = checkpoint.label();
            previousT = checkpoint.t();
        }
        return result;
    }

    /**
     * The run's sections: the clear up to the blood door, the blood room until the Watcher lets the
     * team pass, the rest of the clear, and the boss. Sections whose line never came are left out.
     */
    public static List<Band> bands(DungeonRun run) {
        long end = run.durationMs;
        Long bloodOpen = first(run, RunEvent.Kind.BLOOD_OPEN);
        Long bloodClear = first(run, RunEvent.Kind.BLOOD_CLEAR);
        Long boss = first(run, RunEvent.Kind.BOSS_ENTER);
        List<Band> bands = new ArrayList<>();
        long clearEnd = bloodOpen != null ? bloodOpen : boss != null ? boss : end;
        addBand(bands, Section.CLEAR, "Clear", 0, clearEnd);
        if (bloodOpen != null) {
            long bloodEnd = bloodClear != null ? bloodClear : boss != null ? boss : end;
            addBand(bands, Section.BLOOD, "Blood", bloodOpen, bloodEnd);
            if (bloodClear != null) addBand(bands, Section.CLEAR, "Clear", bloodClear, boss != null ? boss : end);
        }
        if (boss != null) addBand(bands, Section.BOSS, "Boss", boss, end);
        return bands;
    }

    /** The boss fight's phases, each named after what was fought in it; empty when none were seen. */
    public static List<Band> bossPhases(DungeonRun run) {
        Long boss = first(run, RunEvent.Kind.BOSS_ENTER);
        if (boss == null) return List.of();
        List<Band> phases = new ArrayList<>();
        long from = boss;
        String last = null;
        for (RunEvent event : run.events) {
            if (event.kind != RunEvent.Kind.BOSS_PHASE || event.detail == null || event.t < boss) continue;
            addBand(phases, Section.BOSS, phaseName(event.detail), from, event.t);
            from = event.t;
            last = event.detail;
        }
        if (phases.isEmpty()) return phases;
        String finalPhase = finalPhase(run.floor, last);
        addBand(phases, Section.BOSS, finalPhase != null ? finalPhase : "Boss", from, run.durationMs);
        return phases;
    }

    /** "Maxor Down" names the phase fought before it "Maxor"; "Terminals Done" the fourth section. */
    static String phaseName(String label) {
        if (label.equals(RunChat.TERMINALS_DONE)) return "Section 4";
        if (label.endsWith(" Down")) return label.substring(0, label.length() - " Down".length());
        return label;
    }

    /** Who is fought after the floor's last phase line, when that line was the last one seen. */
    static String finalPhase(String floor, String lastLabel) {
        if (floor == null || lastLabel == null) return null;
        return switch (floor) {
            case "F1", "M1" -> lastLabel.equals("First Life Down") ? "Bonzo" : null;
            case "F2", "M2" -> lastLabel.equals("Minions Down") ? "Scarf" : null;
            case "F3", "M3" -> lastLabel.equals("Professor Down") ? "Transformed" : null;
            case "F6", "M6" -> lastLabel.equals("Giants Down") ? "Sadan" : null;
            case "F7" -> lastLabel.equals("Goldor Down") ? "Necron" : null;
            case "M7" -> lastLabel.equals("Necron Down") ? "Wither King" : lastLabel.equals("Goldor Down") ? "Necron" : null;
            default -> null;
        };
    }

    /** The fastest run that may be a best run, leaving out {@code except} (null for none). */
    public static DungeonRun best(Collection<DungeonRun> runs, DungeonRun except) {
        DungeonRun best = null;
        for (DungeonRun run : runs) {
            if (run == null || run == except || !run.eligibleForBest()) continue;
            if (except != null && except.id != null && except.id.equals(run.id)) continue;
            if (best == null || run.fasterThan(best)) best = run;
        }
        return best;
    }

    /** When the first event of a kind happened, or null. */
    public static Long first(DungeonRun run, RunEvent.Kind kind) {
        for (RunEvent event : run.events) {
            if (event.kind == kind) return event.t;
        }
        return null;
    }

    private static void addBand(List<Band> bands, Section section, String label, long from, long to) {
        if (to > from) bands.add(new Band(section, label, from, to));
    }
}
