package jp.fourthline.mabiicco.ui.editor;

import java.util.Set;
import java.util.function.BiPredicate;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;

/** Recheck the incoming and outgoing requested links of the notes that changed pitch. */
final class TiePitchUpdate {
    int blocked;
    int restored;

    void apply(MMLEventList part, Set<MMLNoteEvent> changed, BiPredicate<Integer, Integer> crosses) {
        MMLNoteEvent from = null;
        for (var to : part.getMMLNoteEventList()) {
            if (from != null && (changed == null || changed.contains(from) || changed.contains(to))
                    && from.getEndTick() == to.getTickOffset()) {
                if (from.isTieToNext() && from.isTieTargetCompatible(to) && crosses.test(from.getNote(), to.getNote())) {
                    from.deferTieTo(to);
                    blocked++;
                } else if (from.hasDeferredTieTo(to) && !crosses.test(from.getNote(), to.getNote())) {
                    from.setTieToNext(true);
                    restored++;
                }
            }
            from = to;
        }
    }
}
