package jp.fourthline.mabiicco.ui.editor;

import java.util.HashMap;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.Measure;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** Recognize a repeated bar-relative split from live attacks, without changing the score. */
public final class SwingGrid {
    private static final int[][] RATIOS = {{1, 1}, {3, 2}, {2, 1}, {3, 1}, {1, 2}};

    private SwingGrid() {}

    /** Shared by the conversion, preview and detector. 28 + 20 avoids a fragile 19-tick note. */
    static int split(int unit, int a, int b) {
        if ((unit != 8 && unit != 16) || a <= 0 || b <= 0) return 0;
        if (unit == 16 && 2L * a == 3L * b) return 28;
        long total = (long) a + b;
        int pair = 8 * MMLTickTable.TPQN / unit;
        return (int) ((pair * (long) a + total / 2) / total);
    }

    /** One vote per time slot across the entire score, even for doubled chords. */
    private static final class Pair {
        boolean anchored;
        int earliest = Integer.MAX_VALUE;
        int latest;

        void merge(Pair other) {
            anchored |= other.anchored;
            earliest = Math.min(earliest, other.earliest);
            latest = Math.max(latest, other.latest);
        }

        int match(int[] splits, int tolerance) {
            // An extra attack (a full triplet, for example) must not be mistaken for swing.
            int best = -1;
            int distance = tolerance + 1;
            for (int i = 0; i < splits.length; i++) {
                int error = Math.max(Math.abs(earliest - splits[i]), Math.abs(latest - splits[i]));
                if (error < distance) {
                    best = i;
                    distance = error;
                } else if (error == distance) {
                    best = -1;
                }
            }
            return best;
        }
    }

    /**
     * Return a fresh {first, second} ratio or null for weak, conflicting or unsupported evidence.
     * Only onsets count: releases, internal ties and staccato lengths are not new attacks.
     */
    public static int[] detect(MMLScore score, int unit) {
        if (score == null || (unit != 8 && unit != 16)) return null;
        int pair = 8 * MMLTickTable.TPQN / unit;
        int tolerance = unit == 8 ? 3 : 2;
        int[] splits = new int[RATIOS.length];
        for (int i = 0; i < splits.length; i++) splits[i] = split(unit, RATIOS[i][0], RATIOS[i][1]);

        var pairs = new HashMap<Integer, Pair>();
        for (var track : score.getTrackList()) {
            for (var part : track.getMMLEventList()) {
                var local = new HashMap<Integer, Pair>();
                boolean shortGrid = false;
                for (var note : part.getMMLNoteEventList()) {
                    if (note.getVelocity() == 0 || note.isMute() || note.getTick() <= 0) continue;
                    int tick = note.getTickOffset();
                    if (tick < 0) continue;
                    // A slightly early downbeat belongs to the following pair, even at a bar line.
                    var measure = new Measure(score, tick + tolerance);
                    int bar = measure.measuredTick();
                    int start = bar + (tick + tolerance - bar) / pair * pair;
                    if (start + pair > bar + measure.getMeasureTick()) continue;
                    var slot = local.computeIfAbsent(start, ignored -> new Pair());
                    int offset = tick - start;
                    if (offset <= tolerance) {
                        slot.anchored = true;
                        // Reverse eighth swing also places onsets at 0, 32, 96, 128, ...
                        // Require evidence of the intervening eighth grid for sixteenth swing.
                        if ((start - bar) % MMLTickTable.TPQN != 0 || measure.getMeasureTick() == pair) {
                            shortGrid = true;
                        }
                    } else {
                        slot.earliest = Math.min(slot.earliest, offset);
                        slot.latest = Math.max(slot.latest, offset);
                    }
                }
                // A sixteenth accompaniment must not obscure a concurrent
                // eighth rhythm, or vice versa. Still count a doubled slot once.
                if (unit == 16 && !shortGrid) continue;
                for (var entry : local.entrySet()) {
                    var slot = entry.getValue();
                    if (slot.latest > 0 && slot.latest - slot.earliest > 2 * tolerance) continue;
                    pairs.computeIfAbsent(entry.getKey(), ignored -> new Pair()).merge(slot);
                }
            }
        }

        int[] votes = new int[splits.length];
        int[] anchored = new int[splits.length];
        int divided = 0;
        for (var slot : pairs.values()) {
            if (slot.latest == 0) continue; // Undivided beats give no information.
            divided++;
            int index = slot.match(splits, tolerance);
            if (index >= 0) {
                votes[index]++;
                if (slot.anchored) anchored[index]++;
            }
        }
        // Sparse offbeats can corroborate a ratio but cannot establish one on their own.
        // Two independently anchored competing patterns suggest a change within the score.
        int winner = -1;
        for (int i = 0; i < splits.length; i++) {
            if (anchored[i] < 2) continue;
            if (winner >= 0) return null;
            winner = i;
        }
        return winner >= 0 && 5 * votes[winner] >= 4 * divided ? RATIOS[winner].clone() : null;
    }
}
