package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mmlTools.MMLScore;

/** Common page boundaries drawn on the original piano-roll time axis. No score edits. */
public final class ScorebookCutBar extends JComponent {
    private static final long serialVersionUID = 1L;
    private static final int HEIGHT = 34;
    private static final Color ACCENT = new Color(24, 143, 161);
    private static final Color INVALID = new Color(203, 108, 38);
    private static final Color OVER_LIMIT = new Color(196, 55, 53);
    private static final int MAX_COUNT_ROWS = 4;
    private final PianoRollView piano;
    private final Supplier<MMLScore> score;
    private final IntSupplier align;
    private final Consumer<List<Integer>> onChange;
    private final Runnable selectionChanged;
    private final TreeSet<Integer> cuts = new TreeSet<>();
    private final Deque<Plan> history = new ArrayDeque<>();
    private BooleanSupplier editableGuard = () -> true;
    private boolean editingEnabled = true;
    private int selectedTick, rangeStart = -1, rangeEnd = -1;
    private int pressedX, pressedTick, dragTick;
    private Integer pressedCut;
    private boolean pressed, dragged;
    private Plan gestureBefore;
    private record Plan(List<Integer> cuts, int selectedTick, int start, int end) {}

    /** Counts are selected exported parts, grouped back into their original track. */
    public record TrackCharacters(int trackIndex, String name, List<Integer> partIndices, List<Integer> counts, int limit) {
        public TrackCharacters {
            name = java.util.Objects.requireNonNullElse(name, text("Track", "트랙", "トラック"));
            partIndices = List.copyOf(partIndices); counts = List.copyOf(counts);
            if (partIndices.size() != counts.size() || counts.stream().anyMatch(count -> count < 0))
                throw new IllegalArgumentException(text("The character counts for the parts are invalid.", "파트별 글자 수가 올바르지 않습니다.", "パート別の文字数が正しくありません。"));
        }
        public long totalCharacters() { return counts.stream().mapToLong(Integer::longValue).sum(); }
        public boolean exceedsLimit() { return counts.stream().anyMatch(count -> count > limit); }
    }
    /** An error has no invented numeric total. Coordinates use the original score. */
    public record SegmentCharacters(int index, int startTick, int endTick, List<TrackCharacters> tracks, String error) {
        public SegmentCharacters { tracks = List.copyOf(tracks); }
    }
    private List<SegmentCharacters> characterCounts = List.of();
    private String countStatus;
    private int countRows;
    private int countEndTick = -1;

    public ScorebookCutBar(PianoRollView piano, Supplier<MMLScore> score, IntSupplier align,
            Consumer<List<Integer>> onChange, Runnable selectionChanged) {
        this.piano = java.util.Objects.requireNonNull(piano);
        this.score = java.util.Objects.requireNonNull(score);
        this.align = java.util.Objects.requireNonNull(align);
        this.onChange = onChange == null ? values -> {} : onChange;
        this.selectionChanged = selectionChanged == null ? () -> {} : selectionChanged;
        setOpaque(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        setName("eyeotcco.scorebook.cutbar");
        // Register only this bar for details; note-area mouse movement is untouched.
        setToolTipText("");
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || !editable()) return;
                gestureBefore = new Plan(cuts(), selectedTick, rangeStart, rangeEnd);
                pressed = true; dragged = false; pressedX = event.getX();
                pressedCut = markerAt(event.getX());
                pressedTick = pressedCut == null ? snap(event.getX()) : pressedCut;
                dragTick = pressedTick;
                selectedTick = pressedTick; rangeStart = rangeEnd = -1;
                changedSelection();
            }
            @Override public void mouseDragged(MouseEvent event) {
                if (!pressed || !editable()) return;
                if (Math.abs(event.getX() - pressedX) >= 3) dragged = true;
                if (!dragged) return;
                dragTick = snap(event.getX()); selectedTick = dragTick;
                if (pressedCut == null) {
                    rangeStart = Math.min(pressedTick, dragTick);
                    rangeEnd = Math.max(pressedTick, dragTick);
                }
                // The note viewport is authoritative. Scrolling only its column
                // header can leave the ruler and notes at different x offsets.
                piano.scrollRectToVisible(new Rectangle(Math.max(0, event.getX() - 16),
                        piano.getVisibleRect().y, 32, 1));
                changedSelection();
            }
            @Override public void mouseReleased(MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || !pressed) return;
                if (!editable()) { cancelGesture(); return; }
                if (dragged) {
                    if (pressedCut == null) commitRange();
                    else moveCut();
                } else if (pressedCut != null) removeCut(pressedCut);
                else addCut(pressedTick);
                pressed = false; dragged = false; pressedCut = null; gestureBefore = null;
                changedSelection();
            }
        };
        addMouseListener(mouse); addMouseMotionListener(mouse);
    }

    @Override public Dimension getPreferredSize() {
        int height = countsVisible() ? Math.max(HEIGHT, 8 + (countRows + 1) * countLineHeight()) : HEIGHT;
        return new Dimension(Math.max(1, piano.getPreferredSize().width), height);
    }
    private boolean countsVisible() { return countStatus != null || !characterCounts.isEmpty(); }
    private Font countFont() {
        Font font = getFont();
        if (font == null) font = UIManager.getFont("Label.font");
        return font == null ? new Font(Font.SANS_SERIF, Font.PLAIN, 12) : font;
    }
    private int countLineHeight() { return Math.max(15, getFontMetrics(countFont()).getHeight()); }

    /** The selected export parts can end before other tracks in the original document. */
    public void setCountEndTick(int tick) { countEndTick = tick < 0 ? -1 : tick; revalidate(); repaint(); }
    public boolean isGestureActive() { return pressed; }

    /** Clears stale values synchronously before background work starts. Null disables the rows. */
    public void setCountState(String status) {
        characterCounts = List.of();
        countStatus = status == null || status.isBlank() ? null : status;
        countRows = countStatus == null ? 0 : Math.max(1, countRows);
        revalidate(); repaint();
        if (getParent() != null) getParent().revalidate();
    }

    public void setCharacterCounts(List<SegmentCharacters> values) {
        characterCounts = List.copyOf(values);
        countStatus = null;
        int tracks = characterCounts.stream().mapToInt(segment -> segment.tracks().size()).max().orElse(0);
        countRows = Math.max(1, Math.min(MAX_COUNT_ROWS, tracks) + (tracks > MAX_COUNT_ROWS ? 1 : 0));
        if (characterCounts.isEmpty()) { countStatus = text("No count available", "계산 결과 없음", "計算結果なし"); countRows = 1; }
        revalidate(); repaint();
        if (getParent() != null) getParent().revalidate();
    }
    public List<Integer> cuts() { return List.copyOf(cuts); }
    public int selectedTick() { return selectedTick; }
    public boolean isSelectedCut() { return cuts.contains(selectedTick); }
    public boolean isSelectedCutOutsideScore() { return isSelectedCut() && !internal(selectedTick); }
    private BooleanSupplier documentCanUndo;
    private Runnable documentUndo;

    public void useDocumentUndo(BooleanSupplier canUndo, Runnable undo) {
        documentCanUndo = canUndo;
        documentUndo = undo;
        history.clear();
    }
    public boolean canUndo() { return documentCanUndo == null ? !history.isEmpty() : documentCanUndo.getAsBoolean(); }
    public boolean hasSelectionRange() { return rangeStart >= 0 && rangeEnd > rangeStart; }
    public int selectionStart() { return rangeStart; }
    public int selectionEnd() { return rangeEnd; }

    /** Programmatic restore never changes a stored boundary or emits a plan mutation. */
    public void setCuts(List<Integer> values) {
        if (countsVisible()) setCountState(text("Counting characters…", "글자 수 계산 중…", "文字数を計算中…"));
        cuts.clear(); cuts.addAll(values); history.clear(); cancelGesture();
        rangeStart = rangeEnd = -1; changedSelection();
    }
    public void setSelectedTick(int tick) {
        selectedTick = Math.max(0, tick); rangeStart = rangeEnd = -1; changedSelection();
    }
    public void setEditingEnabled(boolean enabled) {
        editingEnabled = enabled;
        if (!enabled && pressed) cancelGesture();
        setCursor(Cursor.getPredefinedCursor(enabled ? Cursor.CROSSHAIR_CURSOR : Cursor.DEFAULT_CURSOR));
    }
    public void setEditGuard(BooleanSupplier guard) {
        editableGuard = guard == null ? () -> true : guard;
    }
    private boolean editable() { return editingEnabled && editableGuard.getAsBoolean(); }

    public void undo() {
        if (!editable()) return;
        if (documentUndo != null) {
            if (canUndo()) documentUndo.run();
            return;
        }
        if (history.isEmpty()) return;
        Plan previous = history.removeLast();
        cuts.clear(); cuts.addAll(previous.cuts()); selectedTick = previous.selectedTick();
        rangeStart = previous.start(); rangeEnd = previous.end();
        notifyPlan();
    }
    public void removeSelected() { if (editable()) removeCut(selectedTick); }
    public void reset() {
        if (!editable() || cuts.isEmpty()) return;
        remember(); cuts.clear(); rangeStart = rangeEnd = -1; notifyPlan();
    }
    private void remember() {
        if (documentUndo != null) return;
        history.addLast(pressed && gestureBefore != null ? gestureBefore : new Plan(cuts(), selectedTick, rangeStart, rangeEnd));
        while (history.size() > 100) history.removeFirst();
    }
    private void notifyPlan() {
        if (countsVisible()) setCountState(text("Counting characters…", "글자 수 계산 중…", "文字数を計算中…"));
        onChange.accept(cuts()); changedSelection();
    }
    private void changedSelection() { repaint(); piano.repaint(); selectionChanged.run(); }
    private void cancelGesture() {
        if (pressed && gestureBefore != null) {
            selectedTick = gestureBefore.selectedTick(); rangeStart = gestureBefore.start(); rangeEnd = gestureBefore.end();
        }
        pressed = false; dragged = false; pressedCut = null; gestureBefore = null;
        changedSelection();
    }
    private boolean internal(int tick) { return tick > 0 && tick < total(); }
    private void addCut(int tick) {
        if (!internal(tick) || cuts.contains(tick)) return;
        remember(); cuts.add(tick); selectedTick = tick; notifyPlan();
    }
    private void removeCut(int tick) {
        if (!cuts.contains(tick)) return;
        remember(); cuts.remove(tick); selectedTick = tick; rangeStart = rangeEnd = -1; notifyPlan();
    }
    private void moveCut() {
        if (dragTick == pressedCut || !internal(dragTick) || cuts.contains(dragTick)) {
            selectedTick = pressedCut; return;
        }
        remember(); cuts.remove(pressedCut); cuts.add(dragTick); selectedTick = dragTick; notifyPlan();
    }
    private void commitRange() {
        int start = Math.min(pressedTick, dragTick), end = Math.max(pressedTick, dragTick);
        if (start == end) return;
        TreeSet<Integer> next = new TreeSet<>(cuts);
        if (internal(start)) next.add(start);
        if (internal(end)) next.add(end);
        rangeStart = start; rangeEnd = end;
        if (next.equals(cuts)) return;
        remember(); cuts.clear(); cuts.addAll(next); notifyPlan();
    }
    private int total() {
        if (countEndTick >= 0) return countEndTick;
        MMLScore current = score.get();
        int end = 0;
        if (current != null) for (var track : current.getTrackList()) for (int p = 0; p < Math.min(3, track.getMMLEventList().size()); p++)
            for (var note : track.getMMLEventAtIndex(p).getMMLNoteEventList()) end = Math.max(end, note.getEndTick());
        return end;
    }
    private int snap(int x) {
        long raw = Math.max(0L, piano.convertXtoTick(x));
        int step = Math.max(1, align.getAsInt());
        long tick = Math.round(raw / (double)step) * (long)step;
        return (int)Math.max(0L, Math.min(total(), tick));
    }
    private Integer markerAt(int x) {
        Integer found = null; long distance = 6;
        for (int tick : cuts) {
            long difference = Math.abs((long)piano.convertTicktoX(tick) - x);
            if (difference < distance) { found = tick; distance = difference; }
        }
        return found;
    }
    private static Color color(String name, Color fallback) {
        Color value = UIManager.getColor(name); return value == null ? fallback : value;
    }
    private static Color accentColor() {
        Color background = UIManager.getColor("Panel.background");
        boolean dark = background != null
                && background.getRed() * 299 + background.getGreen() * 587 + background.getBlue() * 114 < 128000;
        return color("Eyeotcco.accent", dark ? new Color(109, 209, 222) : ACCENT);
    }
    private static Color invalidColor() { return color("Eyeotcco.warning", INVALID); }
    private static Color overLimitColor() { return color("Eyeotcco.error", OVER_LIMIT); }
    private static Color mix(Color a, Color b, double amount) {
        return new Color((int)(a.getRed() * (1 - amount) + b.getRed() * amount),
                (int)(a.getGreen() * (1 - amount) + b.getGreen() * amount),
                (int)(a.getBlue() * (1 - amount) + b.getBlue() * amount));
    }
    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D)graphics.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setFont(countFont());
            Color background = color("Panel.background", Color.WHITE), foreground = color("Label.foreground", Color.DARK_GRAY);
            g.setColor(background); g.fillRect(0, 0, getWidth(), getHeight());
            Rectangle clip = g.getClipBounds();
            int total = total();
            List<Integer> boundaries = new ArrayList<>(); boundaries.add(0);
            for (int tick : cuts) if (tick > 0 && tick < total) boundaries.add(tick);
            boundaries.add(total);
            for (int page = 0; page + 1 < boundaries.size(); page++) {
                int left = piano.convertTicktoX(boundaries.get(page)), right = piano.convertTicktoX(boundaries.get(page + 1));
                if (right < clip.x || left > clip.x + clip.width) continue;
                g.setColor(mix(background, accentColor(), (page & 1) == 0 ? .12 : .055));
                g.fillRect(left, 1, Math.max(1, right - left), getHeight() - 2);
                int textX = Math.max(left + 9, clip.x + 9);
                Graphics2D segmentGraphics = (Graphics2D)g.create();
                try {
                    segmentGraphics.clipRect(left + 3, 1, Math.max(0, right - left - 6), getHeight() - 2);
                    int available = Math.max(0, Math.min(right - 7, clip.x + clip.width - 4) - textX);
                    int titleBaseline = countsVisible() ? 4 + segmentGraphics.getFontMetrics().getAscent()
                            : Math.max(20, (getHeight() + segmentGraphics.getFontMetrics().getAscent()) / 2 - 2);
                    segmentGraphics.setColor(foreground);
                    drawFitted(segmentGraphics, text("Page %d", "%d장", "%dページ").formatted(page + 1), textX, titleBaseline, available);
                    if (countsVisible()) paintCharacters(segmentGraphics, boundaries.get(page), boundaries.get(page + 1),
                            textX, titleBaseline + countLineHeight(), available, foreground);
                } finally { segmentGraphics.dispose(); }
            }
            paintRange(g, getHeight(), .20f);
            paintLines(g, getHeight(), true);
            g.setColor(mix(background, foreground, .25)); g.drawLine(clip.x, getHeight() - 1, clip.x + clip.width, getHeight() - 1);
        } finally { g.dispose(); }
    }

    private SegmentCharacters charactersAt(int start, int end) {
        for (SegmentCharacters segment : characterCounts)
            if (segment.startTick() == start && segment.endTick() == end) return segment;
        return null;
    }
    private static String number(long value) { return String.format(Locale.ROOT, "%,d", value); }
    private static String trackLabel(TrackCharacters track) { return (track.trackIndex() + 1) + " " + track.name(); }
    private static String ellipsis(FontMetrics metrics, String value, int width) {
        if (width <= 0) return "";
        if (metrics.stringWidth(value) <= width) return value;
        if (metrics.stringWidth("…") > width) return "";
        int end = value.length();
        while (end > 0 && metrics.stringWidth(value.substring(0, end) + "…") > width) end = value.offsetByCodePoints(end, -1);
        return value.substring(0, end) + "…";
    }
    private static void drawFitted(Graphics2D g, String value, int x, int baseline, int width) {
        g.drawString(ellipsis(g.getFontMetrics(), value, width), x, baseline);
    }
    /** A dash is an unselected part, never a selected part with an empty result. */
    static String partCharactersText(TrackCharacters track, int part) {
        int index = track.partIndices().indexOf(part);
        return index < 0 ? "—" : number(track.counts().get(index)) + " / " + number(track.limit());
    }
    private static boolean partExceedsLimit(TrackCharacters track, int part) {
        int index = track.partIndices().indexOf(part);
        return index >= 0 && track.counts().get(index) > track.limit();
    }
    private static int countColumnWidth(FontMetrics metrics, SegmentCharacters segment) {
        int width = 0;
        for (int part = 0; part < 3; part++) {
            width = Math.max(width, metrics.stringWidth(partName(part)));
            for (TrackCharacters track : segment.tracks())
                width = Math.max(width, metrics.stringWidth(partCharactersText(track, part)));
        }
        return width + 12;
    }
    private void paintCharacters(Graphics2D g, int start, int end, int x, int baseline, int width, Color foreground) {
        if (pressed && dragged) { drawFitted(g, text("Choosing a cut point…", "위치 선택 중…", "分割位置を選択中…"), x, baseline, width); return; }
        if (countStatus != null) { drawFitted(g, countStatus, x, baseline, width); return; }
        SegmentCharacters segment = charactersAt(start, end);
        if (segment == null) { drawFitted(g, text("Counting characters…", "글자 수 계산 중…", "文字数を計算中…"), x, baseline, width); return; }
        if (segment.error() != null && !segment.error().isBlank()) {
            g.setColor(invalidColor()); drawFitted(g, text("Count unavailable · check position", "계산 불가 · 위치 확인", "計算不可・位置を確認"), x, baseline, width); return;
        }
        if (segment.tracks().isEmpty()) { drawFitted(g, text("No tracks selected", "선택한 트랙 없음", "選択されているトラックはありません"), x, baseline, width); return; }
        int columnWidth = countColumnWidth(g.getFontMetrics(), segment);
        int nameWidth = Math.min(210, width - 3 * columnWidth);
        boolean columnsFit = nameWidth >= g.getFontMetrics().stringWidth("24 …") + 10;
        if (columnsFit) for (int part = 0; part < 3; part++) {
            g.setColor(foreground);
            g.drawString(partName(part), x + nameWidth + part * columnWidth, baseline - countLineHeight());
        }
        int row = 0;
        for (TrackCharacters track : segment.tracks()) {
            if (row == MAX_COUNT_ROWS) break;
            int rowBaseline = baseline + row * countLineHeight();
            g.setColor(foreground);
            if (columnsFit) {
                drawFitted(g, trackLabel(track), x, rowBaseline, nameWidth - 10);
                for (int part = 0; part < 3; part++) {
                    boolean over = partExceedsLimit(track, part);
                    g.setColor(over ? overLimitColor() : foreground);
                    int left = x + nameWidth + part * columnWidth;
                    // Give an over-limit count a shape cue within the existing column gutter.
                    if (over) g.fillRoundRect(left - 7, rowBaseline - 10, 3, 11, 3, 3);
                    g.drawString(partCharactersText(track, part), left, rowBaseline);
                }
            } else {
                // Never truncate a numeric field into a plausible but incorrect count.
                drawFitted(g, trackLabel(track) + text(" · Hover for part counts", " · 파트별 글자 수는 마우스로 확인", "・パート別の文字数はマウスを合わせて確認"), x, rowBaseline, width);
            }
            row++;
        }
        if (segment.tracks().size() > MAX_COUNT_ROWS) {
            g.setColor(foreground);
            drawFitted(g, text("+", "외 ", "ほか ") + (segment.tracks().size() - MAX_COUNT_ROWS) + text(" more tracks · hover for details", "트랙 · 마우스로 확인", "トラック・マウスを合わせて詳細を表示"), x,
                    baseline + row * countLineHeight(), width);
        }
    }

    private static String html(String text) {
        return java.util.Objects.requireNonNullElse(text, "").replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
    private static String partName(int part) { return part == 0 ? text("Melody", "멜로디", "メロディー") : text("Harmony ", "화음 ", "和音 ") + part; }
    private static String shortLabel(String text) {
        return text.codePointCount(0, text.length()) <= 36 ? text : text.substring(0, text.offsetByCodePoints(0, 36)) + "…";
    }
    @Override public String getToolTipText(MouseEvent event) {
        if (!countsVisible() || event == null || event.getY() < 0 || event.getY() >= getHeight()) return null;
        int tick = (int)Math.max(0L, piano.convertXtoTick(event.getX()));
        if (event.getX() < 0 || tick < 0 || tick >= total()) return null;
        if (pressed && dragged) return text("Release the cut marker to update character counts.", "자르기 선을 놓으면 글자 수를 다시 계산합니다.", "分割線を放すと文字数を再計算します。");
        if (countStatus != null) return "<html>" + html(countStatus) + "</html>";
        int start = 0, end = total();
        for (int cut : cuts) if (cut > 0 && cut < end) {
            if (cut <= tick) start = cut;
            else { end = cut; break; }
        }
        SegmentCharacters segment = charactersAt(start, end);
        if (segment == null) return text("Counting characters…", "글자 수 계산 중…", "文字数を計算中…");
        StringBuilder text = new StringBuilder("<html><b>").append(text("Page %d · Characters per part</b><br>", "%d장 · 파트별 글자 수</b><br>", "%dページ・パート別文字数</b><br>").formatted(segment.index()));
        if (segment.error() != null && !segment.error().isBlank())
            return text.append(text("Cannot count: ", "계산 불가: ", "計算不可：")).append(html(segment.error())).append("</html>").toString();
        text.append(text("<table cellspacing='0' cellpadding='1'><tr><td><b>Track</b></td>",
                "<table cellspacing='0' cellpadding='1'><tr><td><b>트랙</b></td>",
                "<table cellspacing='0' cellpadding='1'><tr><td><b>トラック</b></td>"));
        for (int part = 0; part < 3; part++) text.append("<td>&nbsp;&nbsp;<b>").append(partName(part)).append("</b></td>");
        text.append("</tr>");
        for (TrackCharacters track : segment.tracks()) {
            text.append("<tr><td>").append(html(shortLabel(trackLabel(track)))).append("</td>");
            for (int part = 0; part < 3; part++) {
                text.append("<td>&nbsp;&nbsp;");
                boolean over = partExceedsLimit(track, part);
                if (over) text.append("<font color='#").append(String.format(Locale.ROOT, "%06x", overLimitColor().getRGB() & 0xffffff)).append("'>");
                text.append(partCharactersText(track, part));
                if (over) text.append("</font>");
                text.append("</td>");
            }
            text.append("</tr>");
        }
        text.append(text("</table><br>Optimized character counts for the selected parts.<br>— Unselected part · Red indicates that the part exceeds its limit.",
                "</table><br>선택한 파트의 최적화된 내보내기 글자 수입니다.<br>— 선택하지 않은 파트 · 빨간색은 파트 제한 초과",
                "</table><br>選択パートの最適化後の出力文字数です。<br>— 未選択のパート・赤は文字数の上限超過"));
        return text.append("</html>").toString();
    }
    /** Called after the real piano-roll note rendering; shares its exact x coordinate system. */
    public void paintOverlay(Graphics2D graphics, int height) {
        Graphics2D g = (Graphics2D)graphics.create();
        try { paintRange(g, height, .09f); paintLines(g, height, false); }
        finally { g.dispose(); }
    }
    private void paintRange(Graphics2D g, int height, float opacity) {
        if (!hasSelectionRange()) return;
        int left = piano.convertTicktoX(rangeStart), right = piano.convertTicktoX(rangeEnd);
        Color accent = accentColor();
        g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), Math.round(opacity * 255)));
        g.fillRect(left, 0, Math.max(1, right - left), height);
    }
    private void paintLines(Graphics2D g, int height, boolean header) {
        int total = total();
        for (int tick : cuts) {
            if (pressed && dragged && pressedCut != null && pressedCut == tick) continue;
            Color color = tick <= 0 || tick >= total ? invalidColor() : accentColor();
            drawLine(g, tick, height, header, color, tick == selectedTick);
        }
        if (pressed && dragged && pressedCut != null) drawLine(g, dragTick, height, header, accentColor(), true);
        if (pressed && dragged && pressedCut == null) {
            drawLine(g, rangeStart, height, header, accentColor(), true);
            drawLine(g, rangeEnd, height, header, accentColor(), true);
        }
    }
    private void drawLine(Graphics2D g, int tick, int height, boolean header, Color color, boolean selected) {
        int x = piano.convertTicktoX(tick); Rectangle clip = g.getClipBounds();
        if (clip != null && (x < clip.x - 8 || x > clip.x + clip.width + 8)) return;
        g.setColor(header ? color : new Color(color.getRed(), color.getGreen(), color.getBlue(), selected ? 210 : 150));
        g.setStroke(header ? new BasicStroke(selected ? 2.4f : 1.5f)
                : new BasicStroke(selected ? 1.8f : 1.1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{5, 4}, 0));
        g.drawLine(x, 0, x, height);
        if (header) g.fillPolygon(new int[]{x - 5, x + 5, x}, new int[]{1, 1, 8}, 3);
    }
}
