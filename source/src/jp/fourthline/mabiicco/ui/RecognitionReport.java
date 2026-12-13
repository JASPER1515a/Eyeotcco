package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import jp.fourthline.mmlTools.MMLScore;

/** Read-only notes above the ordinary track picker. Bar indices span the entire import. */
final class RecognitionReport {
    int bpm, swingUnit;
    boolean markOnly;

    boolean hasMark() { return bpm != 0 || swingUnit != 0; }

    private int glyphs, checked, reviewed;
    private final List<String> details = new ArrayList<>();
    private final List<String> corrections = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();

    boolean record(String line) {
        if (line.matches("MARK [0-9]{1,3} (0|8|16)")) {
            String[] r = line.split(" ");
            int tempo = Integer.parseInt(r[1]);
            bpm = tempo >= 20 && tempo <= 360 ? tempo : 0;
            swingUnit = Integer.parseInt(r[2]);
            return true;
        }
        if (line.equals("MARK_ONLY") && hasMark()) {
            markOnly = true;
            return true;
        }
        if (line.matches("RESULT [0-9]+ [0-9]+ [a-z]+ [0-9,-]+")) {
            String[] r = line.split(" ");
            glyphs += Integer.parseInt(r[2]);
            String page = text("Page %s", "%s쪽", "%s ページ").formatted(r[1]);
            switch (r[3]) {
                case "ok" -> checked++;
                case "layout" -> details.add(page + text(" · Check staff and bar lines.",
                        " · 두 결과의 파트 또는 마디 수가 달라 확인이 필요합니다.", " · パートまたは小節数の違いを確認してください。"));
                case "compare" -> details.add(page + text(" · Second reading unavailable.",
                        " · 교차 확인을 완료하지 못해 첫 결과를 사용했습니다.", " · 再確認できなかったため最初の結果を使いました。"));
                case "retry" -> details.add(page + text(" · Used the second reading.",
                        " · 첫 인식에서 음표를 찾지 못해 두 번째 결과를 사용했습니다.", " · 再認識の結果を使いました。"));
            }
            if (!r[4].equals("-")) corrections.addAll(Arrays.asList(r[4].split(",")));
            return true;
        }
        if (line.matches("UNMATCHED [0-9]+ [0-9]+")) {
            String[] r = line.split(" ");
            details.add(text("Page %s · Check %s unmatched PDF noteheads.",
                    "%s쪽 · PDF의 음표 머리 %s개가 인식 결과와 일치하지 않습니다.",
                    "%s ページ · PDF の符頭 %s 個が認識結果と一致しません。").formatted(r[1], r[2]));
            return true;
        }
        if (line.matches("REVIEW [0-9]+ [0-9]+ [a-z,]+")) {
            String[] r = line.split(" ");
            ++reviewed;
            String reason = Arrays.stream(r[3].split(",")).map(RecognitionReport::reason)
                    .distinct().collect(Collectors.joining(", "));
            details.add(text("Page %s, bar %s", "%s쪽 · %s마디", "%s ページ · 第%s小節").formatted(r[1], r[2]) + "  " + reason);
            return true;
        }
        return false;
    }

    private static String reason(String code) {
        return switch (code) {
            case "meter" -> text("time signature", "박자표", "拍子記号");
            case "short" -> text("too few beats", "박자 부족", "拍数不足");
            case "long" -> text("too many beats", "박자 초과", "拍数超過");
            case "gap" -> text("possible missing notes", "음표 누락 가능성", "音符の抜けの可能性");
            case "pitch" -> text("pitch", "음높이", "音高");
            case "duration" -> text("duration", "음 길이", "音価");
            case "accidental" -> text("accidental", "임시표", "臨時記号");
            case "chord" -> text("chord", "화음", "和音");
            case "staff" -> text("staff", "오선", "五線");
            case "overlap" -> text("overlap in voice", "성부 내 겹침", "声部の重複");
            case "tie" -> text("tie", "붙임줄", "タイ");
            case "disagree" -> text("readings differ", "두 해상도에서 결과가 다름", "解像度によって結果が異なります");
            default -> text("review", "확인 필요", "要確認");
        };
    }

    String describe(MMLScore score) {
        int notes = score.getTrackList().stream().flatMap(t -> t.getMMLEventList().stream())
                .mapToInt(p -> p.getMMLNoteEventList().size()).sum();
        List<String> summary = new ArrayList<>();
        summary.add(text("%d notes", "노트 %d개", "音符 %d 個").formatted(notes));
        if (glyphs > 0) summary.add(text("%d PDF symbols", "PDF 기호 %d개 반영", "PDF 記号 %d 個反映").formatted(glyphs));
        if (checked > 0) summary.add(text("Pages checked twice · %d", "%d쪽 교차 확인", "%d ページ照合").formatted(checked));
        if (reviewed > 0) summary.add(text("%d bars to review", "%d개 마디 확인 필요", "要確認 %d 小節").formatted(reviewed));
        List<String> result = new ArrayList<>();
        result.add(String.join("  ·  ", summary));
        if (!corrections.isEmpty()) result.add(text("Adjusted bars  ", "보완한 마디  ", "補正した小節  ")
                + String.join(", ", corrections));
        if (reviewed > 0) result.add(text("Check against the original. Bar numbers start at 1 on the first page.",
                "원본과 대조해 주세요. 마디 번호는 첫 쪽부터 순서대로 셉니다.", "原譜と照合してください。小節番号は最初からの通し番号です。"));
        result.addAll(details);
        result.addAll(warnings);
        return String.join("\n", result);
    }
}
