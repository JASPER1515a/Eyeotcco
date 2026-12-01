package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mmlTools.MMLBuilder;
import jp.fourthline.mmlTools.MMLConverter;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLExceptionList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.MMLVerifyException;
import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTickTable.Switch;
import jp.fourthline.mmlTools.optimizer.MMLStringOptimizer;

/**
 * Read-only export preflight. Run while the editor/export controls are modal:
 * the existing converter temporarily selects a process-wide duration table.
 * Never serialize the source score: that path normalizes ties and can use stale MML.
 */
public final class ScoreValidation {
    public enum Severity { ERROR, WARNING, INFO }
    public record Issue(Severity severity, String code, int trackIndex, int partIndex,
            int tick, int note, String message) {}
    public record Result(List<Issue> issues, int trackCount, int partCount) {
        public Result { issues = List.copyOf(issues); }
        public boolean hasErrors() { return errorCount() != 0; }
        public int errorCount() { return (int) issues.stream().filter(i -> i.severity() == Severity.ERROR).count(); }
        public int warningCount() { return (int) issues.stream().filter(i -> i.severity() == Severity.WARNING).count(); }
    }
    public record ExportResult(String text, List<Issue> issues) {
        public ExportResult { issues = List.copyOf(issues); }
        public boolean hasErrors() { return issues.stream().anyMatch(i -> i.severity() == Severity.ERROR); }
    }
    private record Location(int track, int part) {}
    private static final Location UNKNOWN = new Location(-1, -1);
    private ScoreValidation() {}

    public static Result validate(MMLScore score) { return validate(score, false); }
    public static synchronized Result validate(MMLScore score, boolean allowNopt) {
        return validateScore(score, true, allowNopt);
    }
    public static synchronized Result validateNative(MMLScore score) {
        return validateScore(score, false, false);
    }

    private static Result validateScore(MMLScore score, boolean mobile, boolean allowNopt) {
        List<Issue> issues = new ArrayList<>();
        if (score == null) return new Result(List.of(issue(Severity.ERROR, "NO_SCORE", UNKNOWN, null,
                text("There is no score to validate.", "검사할 악보가 없습니다.", "検証する楽譜がありません。"))), 0, 0);
        int tracks = score.getTrackCount(), parts = 0;
        var table = MMLTickTable.getInstance();
        Switch previous = table.getTableInvSwitch();
        try {
            table.tableInvSwitch(null);
            for (int trackIndex = 0; trackIndex < tracks; trackIndex++) {
                MMLTrack source = score.getTrack(trackIndex);
                if (source == null) {
                    issues.add(issue(Severity.ERROR, "INVALID_TRACK", new Location(trackIndex, -1), null,
                            text("Cannot read track information.", "트랙 정보를 읽을 수 없습니다.", "トラック情報を読み込めません。")));
                    continue;
                }
                parts += source.getMMLEventList().size();
                try {
                    for (int p = 0; p < source.getMMLEventList().size(); p++)
                        checkStructure(source.getMMLEventAtIndex(p), new Location(trackIndex, p),
                                TieBoundarySettings.profileFor(source, p), issues);
                    MMLTrack copy = detachedTrack(source);
                    // This invokes the same fix64 setting and native generator as a real export.
                    MMLScore isolated = new MMLScore();
                    isolated.getTrackList().add(copy);
                    try { isolated.generateAll(); }
                    catch (MMLExceptionList failure) {
                        addEntries(failure, copy.getMMLEventList(), copyLocations(trackIndex, copy),
                                "MML_GENERATION", text("MML generation error", "MML 생성 오류", "MML 生成エラー"), issues);
                    } catch (MMLVerifyException failure) { locateNativeVerify(copy, trackIndex, issues); }
                } catch (RuntimeException failure) {
                    issues.add(issue(Severity.ERROR, "VALIDATION_FAILED", new Location(trackIndex, -1), null,
                            text("Could not finish validating this track: ", "이 트랙의 검사를 완료하지 못했습니다: ", "このトラックの検証を完了できませんでした：") + concise(failure)));
                }
            }
            if (mobile) checkAllMobile(score, allowNopt, issues);
        } finally { table.tableInvSwitch(previous); }
        return new Result(ordered(issues), tracks, parts);
    }

    /** Raw deep copies: no normalization, sorting, add-note replacement, or MML round trip. */
    public static List<MMLEventList> detachedParts(List<MMLEventList> source) {
        List<MMLEventList> copies = new ArrayList<>();
        Map<List<MMLTempoEvent>, List<MMLTempoEvent>> tempos = new IdentityHashMap<>();
        for (MMLEventList part : source) {
            if (part == null) throw new IllegalArgumentException(text("Missing part information.", "파트 정보가 없습니다.", "パート情報がありません。"));
            List<MMLTempoEvent> tempoCopy = tempos.computeIfAbsent(part.getGlobalTempoList(), original -> {
                List<MMLTempoEvent> list = new ArrayList<>();
                for (MMLTempoEvent tempo : original) list.add(tempo.clone());
                return list;
            });
            MMLEventList copy = new MMLEventList("", tempoCopy);
            for (MMLNoteEvent note : part.getMMLNoteEventList()) copy.getMMLNoteEventList().add(note.clone());
            copies.add(copy);
        }
        return copies;
    }

    private static MMLTrack detachedTrack(MMLTrack source) {
        MMLTrack copy = new MMLTrack(source.getCommonStartOffset(), source.getStartDelta(), source.getStartSongDelta());
        copy.setProgram(source.getProgram());
        copy.setSongProgram(source.getSongProgram());
        copy.setTrackName(source.getTrackName());
        copy.setPanpot(source.getPanpot());
        copy.setVolume(source.getVolume());
        copy.setVisible(source.isVisible());
        copy.setAttackDelayCorrect(source.getAttackDelayCorrect());
        copy.setAttackSongDelayCorrect(source.getAttackSongDelayCorrect());
        copy.setDisableNopt(source.getDisableNopt());
        copy.setOptTempoOnlyMelody(source.getOptTempoMelodyOnly());
        copy.setImportedData(source.getImportedData());
        copy.setFix64(source.getFix64());
        copy.getMMLEventList().clear();
        copy.getMMLEventList().addAll(detachedParts(source.getMMLEventList()));
        List<MMLTempoEvent> tempos = new ArrayList<>();
        for (MMLTempoEvent tempo : source.getGlobalTempoList()) tempos.add(tempo.clone());
        copy.setGlobalTempoList(tempos);
        return copy;
    }



    private static void checkStructure(MMLEventList part, Location location,
            GameInstrumentBoundaries.Profile profile, List<Issue> issues) {
        if (part == null) throw new IllegalArgumentException(text("Missing part information.", "파트 정보가 없습니다.", "パート情報がありません。"));
        List<MMLNoteEvent> notes = part.getMMLNoteEventList();
        for (int index = 0; index < notes.size(); index++) {
            MMLNoteEvent note = notes.get(index);
            if (note == null) throw new IllegalArgumentException(text("Missing note information.", "음표 정보가 없습니다.", "音符情報がありません。"));
            if (note.getTick() <= 0)
                issues.add(issue(Severity.ERROR, "NOTE_DURATION", location, note, text(
                        "The note length must be greater than zero. Set its length again.",
                        "음표 길이가 0 이하입니다. 길이를 다시 지정하세요.",
                        "音符の長さが0以下です。長さを設定し直してください。")));
            if (note.getNote() < -1 || note.getNote() >= 108)
                issues.add(issue(Severity.ERROR, "NOTE_PITCH", location, note, text(
                        "This pitch cannot be represented in MML.",
                        "MML로 표현할 수 없는 음높이입니다.",
                        "MML で表現できない音高です。")));
            if (index > 0) {
                MMLNoteEvent before = notes.get(index - 1);
                if (note.getTickOffset() < before.getEndTick())
                    issues.add(issue(Severity.ERROR, "NOTE_OVERLAP", location, note,
                            text(
                                    "This note overlaps the previous note in the same part. Adjust the overlap or move the note to another part.",
                                    "같은 파트의 앞 음표와 겹칩니다. 겹침을 정리하거나 다른 파트로 옮기세요.",
                                    "同じパートの直前の音符と重なっています。重なりを修正するか、別のパートへ移動してください。")));
            }
            for (int offset : note.getPreservedTieOffsets()) {
                // Feasible duration repair inside a legal note is already supported. Only
                // structurally impossible offsets are errors, not unrepresentable fragments.
                if (offset <= 0 || offset >= note.getTick()) {
                    issues.add(issue(Severity.ERROR, "TIE_OFFSET", location, note,
                            text(
                                    "An internal & falls outside the note. Remove the connection and reconnect the notes.",
                                    "음표 내부의 & 위치가 음표 길이 밖에 있습니다. 이음줄을 해제하고 다시 연결하세요.",
                                    "音符内の & が音符の範囲外にあります。接続を解除してつなぎ直してください。")));
                    break;
                }
            }
            if (!note.isTieToNext()) continue;
            MMLNoteEvent next = index + 1 < notes.size() ? notes.get(index + 1) : null;
            if (next == null || note.getEndTick() != next.getTickOffset() || !note.isTieTargetCompatible(next)) {
                issues.add(issue(Severity.ERROR, "TIE_BROKEN", location, note,
                        next == null ? text(
                                "There is no following note for this &. Remove the slur or connect a following note.",
                                "&로 이어질 다음 음표가 없습니다. 이음줄을 해제하거나 다음 음표를 연결하세요.",
                                "この & でつなぐ次の音符がありません。スラーを解除するか、次の音符をつないでください。")
                                : text(
                                        "The two notes around & do not touch, or the target changed. Remove the slur and reconnect them.",
                                        "&의 양쪽 음표가 맞닿지 않거나 연결 대상이 바뀌었습니다. 이음줄을 해제하고 다시 연결하세요.",
                                        "& の両端の音符が接していないか、接続先が変わりました。スラーを解除してつなぎ直してください。")));
            } else if (profile != null && profile.crosses(note.getNote(), next.getNote())) {
                issues.add(issue(Severity.WARNING, "TIE_TIMBRE_BOUNDARY", location, note,
                        text("This slur crosses a timbre boundary for %s. You can export it. Check its sound in the game.",
                            "%s의 음색 경계를 넘는 이음줄입니다. 내보낼 수 있습니다. 게임에서 소리를 확인하세요.",
                            "%s の音色境界をまたぐスラーです。書き出しは可能です。ゲーム内で響きを確認してください。").formatted(profile.displayName())));
            }
        }
    }

    private static List<Location> copyLocations(int track, MMLTrack copy) {
        List<Location> result = new ArrayList<>();
        for (int p = 0; p < copy.getMMLEventList().size(); p++) result.add(new Location(track, p));
        return result;
    }

    private static void locateNativeVerify(MMLTrack copy, int track, List<Issue> issues) {
        MMLTrack reparsed = new MMLTrack(copy.getCommonStartOffset(), copy.getStartDelta(), copy.getStartSongDelta())
                .setMML(copy.getOriginalMML());
        reparsed.setGlobalTempoList(copy.getGlobalTempoList());
        int beforeCount = issues.size();
        for (int p = 0; p < copy.getMMLEventList().size(); p++) {
            MMLEventList expected = copy.getMMLEventAtIndex(p), actual = reparsed.getMMLEventAtIndex(p);
            if (!expected.equals(actual)) {
                MMLNoteEvent differing = firstDifference(expected.getMMLNoteEventList(), actual.getMMLNoteEventList(), true);
                issues.add(issue(Severity.ERROR, "VERIFY", new Location(track, p), differing,
                        text(
                                "Verification failed: the notes, lengths or slurs changed after converting to MML and reading it back. Check this note and the previous one for overlap and length.",
                                "Verify error: MML로 바꾼 뒤 다시 읽은 음표·길이·이음줄이 원본과 다릅니다. 이 위치와 앞 음표의 겹침·길이를 확인하세요.",
                                "検証エラー：MML を再読み込みすると、音符・音価・スラーが元の楽譜と一致しません。この音符と直前の音符の重なりや長さを確認してください。")));
            }
        }
        if (beforeCount == issues.size()) issues.add(issue(Severity.ERROR, "VERIFY", new Location(track, -1), null,
                text(
                        "Verification failed for this track’s MML. The exact note could not be identified.",
                        "Verify error: 이 트랙의 MML 재검증에 실패했습니다. 정확한 음표 위치를 특정하지 못했습니다.",
                        "このトラックの MML 再検証に失敗しました。該当する音符を特定できませんでした。")));
    }

    /** Selected instrument parts, together, with exactly the mobile converter and option. */
    public static synchronized ExportResult validateMobileExport(MMLScore score, List<MMLEventList> selectedParts,
            boolean allowNopt) {
        var table = MMLTickTable.getInstance();
        Switch previous = table.getTableInvSwitch();
        try { return mobileExport(score, selectedParts, allowNopt); }
        finally { table.tableInvSwitch(previous); }
    }

    private static ExportResult mobileExport(MMLScore score, List<MMLEventList> selectedParts, boolean allowNopt) {
        List<Issue> issues = new ArrayList<>();
        List<Location> locations = new ArrayList<>();
        try {
            // A native score can retain a song part, but mobile output never includes it.
            selectedParts = selectedParts.stream().filter(part -> locate(score, part).part() != 3).toList();
            for (MMLEventList part : selectedParts) {
                Location location = locate(score, part);
                locations.add(location);
                checkStructure(part, location, null, issues);
            }
            List<MMLEventList> copies = detachedParts(selectedParts);
            MMLConverter converter = new MMLConverter(Switch.MB);
            converter.setOption(allowNopt);
            String text;
            try { text = converter.convertMML(copies); }
            catch (MMLExceptionList failure) {
                addEntries(failure, copies, locations, "MOBILE_MML", text("Mobile export error", "모바일 내보내기 오류", "モバイル用書き出しエラー"), issues);
                return new ExportResult(null, ordered(issues));
            }
            if (text == null) {
                Issue detail = locateMobileVerify(selectedParts, locations, allowNopt);
                issues.add(detail == null ? issue(Severity.ERROR, "MOBILE_VERIFY", UNKNOWN, null,
                        text(
                                "Mobile verification failed: the converted parts differ from the original. The exact position could not be identified.",
                                "모바일 Verify error: 선택한 파트를 변환한 결과가 원본과 다릅니다. 정확한 위치를 특정하지 못했습니다.",
                                "モバイル用の検証エラー：選択したパートを変換した結果が元の楽譜と異なります。位置を特定できませんでした。")) : detail);
            } else { checkExportedTies(selectedParts, locations, text, issues); }
            boolean errors = issues.stream().anyMatch(i -> i.severity() == Severity.ERROR);
            return new ExportResult(errors ? null : text, ordered(issues));
        } catch (RuntimeException failure) {
            issues.add(issue(Severity.ERROR, "MOBILE_CHECK_FAILED", UNKNOWN, null,
                    text("Could not finish validating mobile export: ", "모바일 내보내기 검사를 완료하지 못했습니다: ", "モバイル用書き出しの検証を完了できませんでした：") + concise(failure)));
            return new ExportResult(null, ordered(issues));
        }
    }

    private static void checkAllMobile(MMLScore score, boolean allowNopt, List<Issue> issues) {
        List<MMLEventList> remaining = new ArrayList<>();
        for (MMLTrack track : score.getTrackList()) if (track != null)
            for (int p = 0; p < Math.min(3, track.getMMLEventList().size()); p++) {
                MMLEventList part = track.getMMLEventAtIndex(p);
                if (part != null && !part.isEmpty()) remaining.add(part);
            }
        while (!remaining.isEmpty()) {
            ExportResult result = mobileExport(score, remaining, allowNopt);
            issues.addAll(result.issues());
            if (!result.hasErrors()) break;
            int size = remaining.size();
            remaining.removeIf(part -> {
                Location location = locate(score, part);
                return result.issues().stream().anyMatch(i -> i.severity() == Severity.ERROR
                        && i.trackIndex() == location.track() && i.partIndex() == location.part());
            });
            if (size == remaining.size()) break; // Unknown locations must not be guessed or loop forever.
        }
    }

    private static void addEntries(MMLExceptionList failure, List<MMLEventList> parts,
            List<Location> locations, String code, String title, List<Issue> issues) {
        for (MMLExceptionList.Entry entry : failure.getErr()) {
            int index = identityIndex(parts, entry.getRelationPart());
            Location location = index >= 0 ? locations.get(index) : UNKNOWN;
            issues.add(issue(Severity.ERROR, code, location, entry.getNote(),
                    title + ": " + entry.getException().getLocalizedMessage()
                    + text(
                            " · Check the length of this note or the preceding rest, and the position of tempo changes.",
                            " · 음표 또는 앞 쉼표의 길이와 템포 위치를 확인하세요.",
                            " · 音符または直前の休符の長さとテンポ変更の位置を確認してください。")));
        }
    }

    /** Reproduces the converter's per-part pipeline only to locate an observed null/Verify result. */
    private static Issue locateMobileVerify(List<MMLEventList> source, List<Location> locations, boolean allowNopt) {
        List<MMLEventList> parts = detachedParts(source);
        if (parts.isEmpty()) return null;
        List<MMLTempoEvent> tempos = new ArrayList<>(parts.get(0).getGlobalTempoList());
        MMLTickTable.getInstance().tableInvSwitch(Switch.MB);
        try {
            for (int i = 0; i < parts.size(); i++) {
                List<MMLEventList> related = new ArrayList<>();
                for (int n = 1; n < parts.size(); n++) related.add(parts.get((i + n) % parts.size()));
                String raw = MMLBuilder.create(parts.get(i), 0, MMLBuilder.INIT_OCT).setNoTempoVZeroCombine()
                        .toMMLStringMusicQ(tempos, related);
                String output = new MMLStringOptimizer(raw).setDisableNopt(!allowNopt).optimizeGen2();
                var expected = audible(parts.get(i));
                var actual = audible(new MMLEventList(output));
                MMLNoteEvent mismatch = firstDifference(expected, actual, false);
                if (mismatch != null) return issue(Severity.ERROR, "MOBILE_VERIFY", locations.get(i), mismatch,
                        text(
                                "Mobile verification failed: pitch, length or start position changed during conversion. Check this note and the previous one for overlap and length.",
                                "모바일 Verify error: 변환 전후의 음높이·길이·시작 위치가 다릅니다. 이 음표와 앞 음표의 겹침·길이를 확인하세요.",
                                "モバイル用の検証エラー：変換前後で音高・長さ・開始位置が異なります。この音符と直前の音符の重なりや長さを確認してください。"));
            }
        } catch (MMLExceptionList | RuntimeException failure) {
            // Do not promote a diagnostic-only conversion problem to a guessed location.
        } finally { MMLTickTable.getInstance().tableInvSwitch(null); }
        return null;
    }

    private static void checkExportedTies(List<MMLEventList> source, List<Location> locations,
            String text, List<Issue> issues) {
        if (!text.startsWith("MML@") || !text.endsWith(";")) return;
        List<MMLEventList> parsed = new ArrayList<>();
        for (String part : text.substring(4, text.length() - 1).split(",", -1)) {
            MMLEventList events = new MMLEventList(part);
            if (!audible(events).isEmpty()) parsed.add(events);
        }
        List<Integer> sounding = new ArrayList<>();
        for (int i = 0; i < source.size(); i++) if (!audible(source.get(i)).isEmpty()) sounding.add(i);
        if (parsed.size() != sounding.size()) return; // Empty/tempo-only parts have no reliable output-column identity.
        for (int p = 0; p < sounding.size(); p++) {
            int index = sounding.get(p);
            List<MMLNoteEvent> expected = audible(source.get(index)), actual = audible(parsed.get(p));
            if (firstDifference(expected, actual, false) != null) continue; // Native converter owns pitch/timing verification.
            for (int n = 0; n + 1 < expected.size(); n++) {
                MMLNoteEvent before = expected.get(n), after = expected.get(n + 1);
                if (before.isTieToNext() && before.getEndTick() == after.getTickOffset() && !actual.get(n).isTieToNext())
                    issues.add(issue(Severity.ERROR, "MOBILE_TIE_LOST", locations.get(index), before,
                            text(
                                    "The slur was lost during mobile conversion. Check this connection and export again.",
                                    "모바일 변환 결과에서 이음줄이 유지되지 않았습니다. 이 연결을 확인한 뒤 다시 내보내세요.",
                                    "モバイル用に変換するとスラーが失われます。この接続を確認してからもう一度書き出してください。")));
            }
        }
    }

    private static List<MMLNoteEvent> audible(MMLEventList part) {
        return part.getMMLNoteEventList().stream().filter(n -> n.getVelocity() > 0).toList();
    }
    private static MMLNoteEvent firstDifference(List<MMLNoteEvent> expected, List<MMLNoteEvent> actual, boolean notation) {
        for (int i = 0; i < Math.max(expected.size(), actual.size()); i++) {
            if (i >= expected.size()) return actual.get(i);
            if (i >= actual.size()) return expected.get(i);
            MMLNoteEvent left = expected.get(i), right = actual.get(i);
            if (notation ? !left.equals(right) : !left.toString().equals(right.toString())) return left;
        }
        return null;
    }
    private static Location locate(MMLScore score, MMLEventList part) {
        if (score != null) for (int t = 0; t < score.getTrackCount(); t++) {
            MMLTrack track = score.getTrack(t);
            if (track == null) continue;
            int p = identityIndex(track.getMMLEventList(), part);
            if (p >= 0) return new Location(t, p);
        }
        return UNKNOWN;
    }
    private static int identityIndex(List<MMLEventList> parts, MMLEventList target) {
        for (int i = 0; i < parts.size(); i++) if (parts.get(i) == target) return i;
        return -1;
    }
    private static Issue issue(Severity severity, String code, Location at, MMLNoteEvent note, String message) {
        return new Issue(severity, code, at.track(), at.part(), note == null ? -1 : note.getTickOffset(),
                note == null ? Integer.MIN_VALUE : note.getNote(), message);
    }
    private static String concise(Throwable failure) {
        String message = failure.getMessage();
        return failure.getClass().getSimpleName() + (message == null || message.isBlank() ? "" : ": " + message);
    }
    private static List<Issue> ordered(List<Issue> issues) {
        return new LinkedHashSet<>(issues).stream().sorted(Comparator.comparing(Issue::severity)
                .thenComparingInt(Issue::trackIndex).thenComparingInt(Issue::partIndex)
                .thenComparingInt(Issue::tick).thenComparing(Issue::code).thenComparing(Issue::message)).toList();
    }
}
