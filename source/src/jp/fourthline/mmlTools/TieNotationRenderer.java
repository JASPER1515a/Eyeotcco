package jp.fourthline.mmlTools;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.MMLTicks;

/** Repairs only notation boundaries inside one sustained same-pitch event. */
final class TieNotationRenderer {

    @FunctionalInterface
    interface DurationRenderer { String render(int duration) throws MMLException; }

    private static final long INF = Long.MAX_VALUE / 4;
    private static final int MAX_RADIUS = 192;
    private static final int SEARCH_BUDGET = 2_000_000;

    static String render(int duration, List<Integer> boundaries, DurationRenderer renderer) throws MMLException {
        try {
            return renderExact(duration, boundaries, renderer);
        } catch (MMLException invalidOldSubdivision) {
            // Keep real duration errors visible. A legal total can nevertheless
            // have stale, unrepresentable subdivisions after resize/tempo crops,
            // or after switching to the narrower mobile duration vocabulary.
            String whole = renderer.render(duration);
            if (boundaries.isEmpty()) return whole;
            return new Repair(duration, boundaries, renderer, whole).render();
        }
    }

    private static String renderExact(int duration, List<Integer> boundaries, DurationRenderer renderer) throws MMLException {
        StringBuilder text = new StringBuilder();
        int previous = 0;
        for (int boundary : boundaries) {
            text.append(renderer.render(boundary - previous)).append('&');
            previous = boundary;
        }
        return text.append(renderer.render(duration - previous)).toString();
    }

    private static final class Repair {
        private final int duration;
        private final List<Integer> requested;
        private final DurationRenderer renderer;
        private final String whole;
        private final int minimum = MMLTicks.minimumTick();
        private final Map<Integer, String> legal = new HashMap<>();
        private final Set<Integer> illegal = new HashSet<>();
        private int budget = SEARCH_BUDGET;

        Repair(int duration, List<Integer> requested, DurationRenderer renderer, String whole) {
            this.duration = duration;
            this.requested = requested;
            this.renderer = renderer;
            this.whole = whole;
            legal.put(duration, whole);
        }

        private String part(int length) {
            if (length < minimum || illegal.contains(length)) return null;
            if (legal.containsKey(length)) return legal.get(length);
            try {
                String value = renderer.render(length);
                legal.put(length, value);
                return value;
            } catch (MMLException e) {
                illegal.add(length);
                return null;
            }
        }

        String render() {
            List<Integer> best = null;
            if ((long) (requested.size() + 1) * minimum <= duration) {
                int radius = minimum;
                while (budget > 0) {
                    List<Integer> candidate = nearest(radius);
                    if (candidate != null) best = candidate;
                    long distance = best == null ? INF : distance(best);
                    // Any solution outside this band costs more than radius, so
                    // this is the nearest legal solution when its cost fits.
                    if (distance <= radius || radius == MAX_RADIUS) break;
                    radius = (int) Math.min(MAX_RADIUS, Math.max(radius * 2L, Math.min(distance, MAX_RADIUS)));
                }
            }
            if (best != null) return assemble(best);

            // Bound work for exceptionally long imported tie chains. Retain the
            // requested number of separators whenever it can fit legal notes.
            // If a resize made that impossible, retain the most that still fit.
            int count = Math.min(requested.size() + 1, duration / minimum);
            for (; count > 1; count--) {
                int[] lengths = partition(count);
                if (lengths != null) {
                    List<Integer> boundaries = new ArrayList<>();
                    int position = 0;
                    for (int i = 0; i < lengths.length - 1; i++) {
                        position += lengths[i];
                        boundaries.add(position);
                    }
                    return assemble(boundaries);
                }
            }
            return whole;
        }

        private long distance(List<Integer> result) {
            long value = 0;
            for (int i = 0; i < result.size(); i++) value += Math.abs(result.get(i) - requested.get(i));
            return value;
        }

        private List<Integer> nearest(int radius) {
            int count = requested.size();
            List<int[]> positions = new ArrayList<>(count);
            List<int[]> parents = new ArrayList<>(count);
            long[] previousCosts = null;
            int[] previousPositions = null;
            for (int i = 0; i < count; i++) {
                int low = Math.max(minimum * (i + 1), requested.get(i) - radius);
                int high = Math.min(duration - minimum * (count - i), requested.get(i) + radius);
                if (low > high) return null;
                int[] values = new int[high - low + 1];
                int[] from = new int[values.length];
                long[] costs = new long[values.length];
                Arrays.fill(from, -1);
                Arrays.fill(costs, INF);
                for (int j = 0; j < values.length; j++) {
                    int value = values[j] = low + j;
                    long cost = Math.abs(value - requested.get(i));
                    if (i == 0) {
                        if (part(value) != null) costs[j] = cost;
                    } else {
                        for (int k = 0; k < previousPositions.length; k++) {
                            if (--budget < 0) return null;
                            if (previousCosts[k] < INF && previousCosts[k] + cost < costs[j]
                                    && part(value - previousPositions[k]) != null) {
                                costs[j] = previousCosts[k] + cost;
                                from[j] = k;
                            }
                        }
                    }
                }
                positions.add(values);
                parents.add(from);
                previousPositions = values;
                previousCosts = costs;
            }
            int winner = -1;
            long cost = INF;
            for (int j = 0; j < previousPositions.length; j++) {
                if (previousCosts[j] < cost && part(duration - previousPositions[j]) != null) {
                    winner = j;
                    cost = previousCosts[j];
                }
            }
            if (winner < 0) return null;
            Integer[] result = new Integer[count];
            for (int i = count - 1; i >= 0; i--) {
                result[i] = positions.get(i)[winner];
                winner = parents.get(i)[winner];
            }
            return Arrays.asList(result);
        }

        private String assemble(List<Integer> boundaries) {
            StringBuilder text = new StringBuilder();
            int previous = 0;
            for (int boundary : boundaries) {
                text.append(part(boundary - previous)).append('&');
                previous = boundary;
            }
            return text.append(part(duration - previous)).toString();
        }

        private int[] partition(int count) {
            int[] values = new int[count];
            Arrays.fill(values, minimum);
            int remaining = duration - minimum * (count - 1);
            if (part(remaining) != null) {
                values[count - 1] = remaining;
                return values;
            }
            // Both supported vocabularies include 6, 8 and 9 ticks. A short
            // illegal remainder can be repaired by redistributing the last few
            // pieces; no song-length dynamic-programming table is allocated.
            for (int tail = 2; tail <= Math.min(4, count); tail++) {
                if (tail(values, count - tail, remaining + minimum * (tail - 1))) return values;
            }
            return null;
        }

        private boolean tail(int[] values, int index, int remaining) {
            int count = values.length - index;
            if (count == 1) {
                if (part(remaining) == null) return false;
                values[index] = remaining;
                return true;
            }
            int maximum = Math.min(48, remaining - minimum * (count - 1));
            for (int value = minimum; value <= maximum; value++) {
                if (part(value) != null && tail(values, index + 1, remaining - value)) {
                    values[index] = value;
                    return true;
                }
            }
            return false;
        }
    }
}
