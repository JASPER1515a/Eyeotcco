package jp.fourthline.mabiicco.tie;

import java.util.ArrayList;
import java.util.List;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;

/** Explicit, previewable export-copy repair. Note onsets and the common end never move. */
public final class ScorebookTimingRepair {
    private ScorebookTimingRepair() {}

    public record Change(int trackIndex, int partIndex, int noteTick, int note, int oldEnd, int newEnd) {}
    public record Preview(List<List<ScorebookSplitter.SourcePart>> groups, List<Change> changes) {
        public Preview {
            groups = groups.stream().map(List::copyOf).toList();
            changes = List.copyOf(changes);
        }
    }

    public static Preview prepare(List<List<ScorebookSplitter.SourcePart>> groups) {
        int total = 0;
        for (var group : groups) for (var source : group)
            for (var note : source.events().getMMLNoteEventList()) total = Math.max(total, note.getEndTick());
        List<List<ScorebookSplitter.SourcePart>> repaired = new ArrayList<>();
        List<Change> changes = new ArrayList<>();
        for (var group : groups) {
            List<ScorebookSplitter.SourcePart> parts = new ArrayList<>();
            for (var source : group) {
                if (source.hasStructuralProblems()) {
                    parts.add(source);
                    continue;
                }
                int changesBefore = changes.size();
                MMLEventList copy = source.events();
                var all = copy.getMMLNoteEventList();
                if (structurallySafe(all)) {
                    for (int i = 0; i < all.size(); i++) {
                        MMLNoteEvent note = all.get(i);
                        boolean incomingTie = i > 0 && all.get(i - 1).isTieToNext();
                        if (note.getVelocity() <= 0 || note.isTieToNext() || incomingTie || note.getEndTick() == total) continue;
                        int nextStart = total;
                        for (int j = i + 1; j < all.size(); j++) if (all.get(j).getVelocity() > 0) {
                            nextStart = all.get(j).getTickOffset();
                            break;
                        }
                        if (possible(note.getTick()) && possible(nextStart - note.getEndTick())) continue;
                        int rawLimit = i + 1 < all.size() ? all.get(i + 1).getTickOffset() : total;
                        // Prefer the smallest alteration; on a tie, shorten instead of filling silence.
                        for (int delta : new int[]{-1, 1, -2, 2, -3, 3}) {
                            int end = note.getEndTick() + delta;
                            int length = note.getTick() + delta;
                            if (end > rawLimit || length <= 0 || !possible(length) || !possible(nextStart - end)) continue;
                            // Never silently discard a requested '&' when shortening a note.
                            if (note.getPreservedTieOffsets().stream().anyMatch(offset -> offset >= length)) continue;
                            if ((long)(note.getPreservedTieOffsets().size() + 1) * 6 > length) continue;
                            changes.add(new Change(source.trackIndex(), source.partIndex(), note.getTickOffset(),
                                    note.getNote(), note.getEndTick(), end));
                            note.setTick(length);
                            break;
                        }
                    }
                }
                parts.add(changes.size() == changesBefore ? source
                        : new ScorebookSplitter.SourcePart(source.trackIndex(), source.partIndex(), source.label(), copy));
            }
            repaired.add(parts);
        }
        return new Preview(repaired, changes);
    }

    private static boolean structurallySafe(List<MMLNoteEvent> notes) {
        int end = 0;
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.getTick() <= 0 || note.getTickOffset() < end || note.getEndTick() < note.getTickOffset()) return false;
            if (note.getNote() < -1 || note.getNote() >= 108) return false;
            if (note.getPreservedTieOffsets().stream().anyMatch(p -> p <= 0 || p >= note.getTick())) return false;
            if (note.isTieToNext() && (i + 1 == notes.size() || note.getEndTick() != notes.get(i + 1).getTickOffset())) return false;
            end = note.getEndTick();
        }
        return true;
    }

    private static boolean possible(int duration) {
        if (duration < 0) return false;
        return switch (duration) {
            case 1, 2, 3, 4, 5, 7, 10, 11, 13, 19 -> false;
            default -> true;
        };
    }
}
