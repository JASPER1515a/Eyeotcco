package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import jp.fourthline.mmlTools.MMLScore;

/** Publishes a complete scorebook in a new folder, never replacing existing files. */
final class ScorebookExportFiles {
    private ScorebookExportFiles() {}

    static Path write(Path parent, MMLScore timing, ScorebookSplitter.Result result,
            ScorebookSplitter.Options options) throws IOException {
        return write(parent, timing, result, options, List.of());
    }

    static Path write(Path parent, MMLScore timing, ScorebookSplitter.Result result,
            ScorebookSplitter.Options options, List<ScorebookTimingRepair.Change> adjustments) throws IOException {
        List<ScorebookTimingRepair.Change> changes = List.copyOf(adjustments);
        if (result == null || !result.success() || result.pages().isEmpty()) throw new IOException(text("No verified split results are available.", "검증된 분할 결과가 없습니다.", "検証済みの分割結果がありません。"));
        if (!Files.isDirectory(parent)) throw new IOException(text("The parent folder does not exist.", "저장할 상위 폴더가 없습니다.", "保存先の親フォルダーがありません。"));
        parent = parent.toAbsolutePath().normalize();
        Path staging = Files.createTempDirectory(parent, ".eyeotcco-scorebook-");
        List<Path> created = new ArrayList<>();
        boolean published = false;
        try {
            for (var page : result.pages()) {
                String number = String.format("%02d", page.index());
                for (int b = 0; b < page.bookCount(); b++) {
                    String prefix = text("Score", "악보", "楽譜") + String.format("%02d", b + 1) + text("-Page", "-장", "-ページ") + number;
                    write(staging.resolve(prefix + ".mml"), page.mml(b), created);
                    for (int p = page.partStart(b); p < page.partEnd(b); p++)
                        write(staging.resolve(prefix + text("-Part", "-파트", "-パート") + String.format("%02d", p - page.partStart(b) + 1) + ".txt"), page.partMml().get(p), created);
                }
            }
            String correctionNote = changes.isEmpty() ? "" : text("\nDuration adjustments to the export copy: ", "\n분할용 사본에 미세 길이 보정 ", "\n分割用コピーの長さ調整：") + changes.size()
                    + text(". The source score and all note starts are unchanged. See Adjustments.txt for details.\n",
                            "건을 적용했습니다. 원본은 그대로이며 모든 음의 시작 시점은 유지합니다. 자세한 변경은 보정내역.txt를 확인하세요.\n",
                            "件。元の楽譜と音の開始位置は保持されます。詳細は「調整内容.txt」を参照してください。\n");
            write(staging.resolve(text("Instructions.txt", "사용안내.txt", "使い方.txt")), instructions(timing, result, options) + correctionNote, created);
            write(staging.resolve(text("SplitMap.json", "분할표.json", "分割表.json")), manifest(timing, result, options, changes), created);
            if (!changes.isEmpty()) write(staging.resolve(text("Adjustments.txt", "보정내역.txt", "調整内容.txt")), correctionReport(timing, changes), created);
            Path destination = parent.resolve(text("Eyeotcco-Scorebook-", "Eyeotcco-악보집-", "Eyeotcco-楽譜集-") + UUID.randomUUID().toString().substring(0, 8));
            // The randomized destination is new. Never REPLACE_EXISTING or merge into an old export.
            if (Files.exists(destination)) throw new IOException(text("The new folder name is already in use. Try saving again.",
                    "새 저장 폴더 이름이 겹쳤습니다. 다시 저장해 주세요.",
                    "新しいフォルダー名が重複しました。もう一度保存してください。"));
            Files.move(staging, destination);
            published = true;
            return destination;
        } finally {
            if (!published) {
                // Only files created by this invocation; no recursive cleanup of user directories.
                for (Path file : created) try { Files.deleteIfExists(file); } catch (IOException ignored) { }
                try { Files.deleteIfExists(staging); } catch (IOException ignored) { }
            }
        }
    }

    private static void write(Path path, String text, List<Path> created) throws IOException {
        // Track before writing so a partially-written file is cleaned up after an I/O failure.
        Files.createFile(path);
        created.add(path);
        Files.writeString(path, text, StandardCharsets.UTF_8, StandardOpenOption.WRITE);
    }

    private static String instructions(MMLScore timing, ScorebookSplitter.Result result, ScorebookSplitter.Options options) {
        StringBuilder text = new StringBuilder(text("Eyeotcco · Scorebook split\n", "Eyeotcco · 이엇꼬 악보집 분할\n", "Eyeotcco・楽譜集の分割\n"));
        text.append(text("Title: ", "곡: ", "曲名：")).append(timing.getTitle() == null ? "" : timing.getTitle()).append("\n")
                .append(text("Score ", "악보 ", "楽譜 ")).append(result.bookCount()).append(text(" × ", "개 × ", "冊 × ")).append(result.pages().size()).append(text(" pages · ", "장 · ", "ページ・")).append(result.sources().size())
                .append(text(" parts · Limit per part: ", "파트 · 파트당 최대 ", "パート・パートあたり最大")).append(options.charLimit()).append(text(" characters\n\n", "자\n\n", "文字\n\n"))
                .append(text("Create in-game scores in Page01, Page02, Page03 order. Put them in their corresponding scorebook in the same order.\n",
                        "각 악보의 장01, 장02, 장03 순서대로 게임 악보를 만들고 같은 순서로 해당 악보집에 넣으세요.\n",
                        "ゲーム内でページ01、ページ02、ページ03の順に楽譜を作成し、同じ順番で対応する楽譜集に入れてください。\n"))
                .append(text("For simultaneous playback, start scores 1, 2, 3, etc. together. All scores use the same cut points and page count.\n",
                        "다악보 동시 연주는 악보 1·2·3…을 게임에서 함께 시작하세요. 모든 악보는 같은 분할점과 장 수를 사용합니다.\n",
                        "同時演奏では楽譜1、2、3…をゲーム内で同時に開始してください。すべての楽譜で分割位置とページ数は共通です。\n"))
                .append(text("Part01 of each score maps to the same part on every page. Keep silent parts and pages in sequence.\n",
                        "각 악보의 ‘파트01’은 모든 장에서 아래 목록의 같은 파트입니다. 쉬는 파트나 장도 건너뛰거나 당겨 넣지 마세요.\n",
                        "各楽譜のパート01は全ページを通じて下記の同じパートに対応します。休みのパートやページも飛ばさず、順番を保ってください。\n"))
                .append(text("Each part TXT file contains code for one input field. Score01-Page01.mml contains the full MML for that score and page.\n",
                        "파트별 TXT는 해당 입력란에 넣는 코드이고, ‘악보01-장01.mml’은 해당 악보·장의 전체 MML 형식입니다.\n",
                        "パート別TXTは各入力欄に貼り付けるコードです。「楽譜01-ページ01.mml」にはその楽譜・ページの全体MMLが入っています。\n"))
                .append(text("Paste every selected part on each page into its matching field. Omitting parts may change the tempo.\n",
                        "각 장의 선택한 파트 코드를 모두 해당 입력란에 넣으세요. 일부만 옮기면 템포가 달라질 수 있습니다.\n",
                        "各ページの選択パートをすべて対応する入力欄に貼り付けてください。一部だけを移すとテンポが変わる場合があります。\n"))
                .append(text("The game briefly pauses between pages. Part durations are aligned and all notes and rests are preserved.\n",
                        "게임의 장 전환에는 짧은 공백이 있습니다. 파트별 시간을 맞췄으며 공백을 없애기 위해 음이나 쉼표를 삭제하지 않았습니다.\n",
                        "ゲームではページの切り替え時に短い間が入ります。パートの長さをそろえ、音符と休符をすべて保持しています。\n"))
                .append(text("The original score is unchanged. Check timbre boundaries and playback in the game.\n\nPart assignments\n",
                        "이 기능은 원본 악보를 수정하지 않습니다. 음색 경계와 실제 게임 소리는 별도로 확인하세요.\n\n파트 대응\n",
                        "元の楽譜は変更されません。音色境界と実際の音はゲーム内で確認してください。\n\nパートの対応\n"));
        for (int p = 0; p < result.sources().size(); p++)
            text.append(text("Score ", "악보 ", "楽譜 ")).append(result.bookIndexForPart(p) + 1).append(text(" · Part ", " · 파트 ", "・パート ")).append(result.partIndexInBook(p) + 1).append(": ").append(result.sources().get(p).label()).append('\n');
        text.append(text("\nPage ranges (start inclusive, end exclusive; bars start at 0, beats at 1)\n",
                "\n분할 구간 (시작 포함, 끝 미포함 / 눈금 0부터·박 1부터)\n",
                "\n各ページの範囲（開始位置を含み、終了位置を含まない。小節は0から、拍は1から）\n"));
        for (var page : result.pages()) {
            text.append(text("Page %d: ", "%d장: ", "%dページ：").formatted(page.index())).append(ScorebookExportDialog.position(timing, page.startTick()))
                    .append(" → ").append(ScorebookExportDialog.position(timing, page.endTick()))
                    .append(" / ").append(page.startTick()).append("~").append(page.endTick()).append(text(" ticks\n", "틱\n", "ティック\n"));
            for (var warning : page.warnings())
                text.append(text("  Warning · Score ", "  주의 · 악보 ", "  注意・楽譜 ")).append(result.bookIndexForPart(warning.partIndex()) + 1).append(text(" · Part ", " · 파트 ", "・パート ")).append(result.partIndexInBook(warning.partIndex()) + 1).append(" · ")
                        .append(ScorebookExportDialog.position(timing, warning.tick())).append(": ")
                        .append(warning.message()).append('\n');
        }
        return text.toString();
    }

    private static String quote(String text) {
        if (text == null) return "null";
        StringBuilder value = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '\\' -> value.append("\\\\"); case '"' -> value.append("\\\"");
                case '\n' -> value.append("\\n"); case '\r' -> value.append("\\r"); case '\t' -> value.append("\\t");
                default -> { if (c < 0x20) value.append(String.format("\\u%04x", (int)c)); else value.append(c); }
            }
        }
        return value.append('"').toString();
    }

    private static String correctionReport(MMLScore timing, List<ScorebookTimingRepair.Change> changes) {
        StringBuilder text = new StringBuilder(text("Duration adjustments in the export copy\n\nOnly the listed note endings were adjusted. The source score, pitches, volumes, note starts, tempos, and end of the piece were preserved.\nBar numbers start at 0 and beats at 1.\n\n",
                "분할용 사본의 미세 길이 보정\n\n원본 악보를 수정하지 않았습니다. 음높이·음량·음 시작 시점·템포·곡의 끝을 유지하고, 표시된 음의 끝만 조정했습니다.\n위치는 눈금 0부터·박 1부터입니다.\n\n",
                "分割用コピーの長さ調整\n\n一覧に示す音の終わりだけを調整しました。元の楽譜、音高、音量、音の開始位置、テンポ、曲の終了位置を保持しています。\n位置は小節を0から、拍を1から数えます。\n\n"));
        for (var change : changes) {
            text.append(text("Track ", "트랙 ", "トラック ")).append(change.trackIndex() + 1).append(" · ")
                    .append(change.partIndex() == 0 ? text("Melody", "멜로디", "メロディー") : text("Harmony ", "화음 ", "和音 ") + change.partIndex()).append(" · ")
                    .append(ScorebookExportDialog.musicalPosition(timing, change.noteTick()))
                    .append(text(" · Note end ", " · 음 끝 ", "・音の終わり ")).append(ScorebookExportDialog.musicalPosition(timing, change.oldEnd()))
                    .append(" → ").append(ScorebookExportDialog.musicalPosition(timing, change.newEnd())).append('\n');
        }
        return text.toString();
    }

    private static String manifest(MMLScore timing, ScorebookSplitter.Result result, ScorebookSplitter.Options options,
            List<ScorebookTimingRepair.Change> changes) {
        StringBuilder json = new StringBuilder("{\n  \"format\": \"EyeotccoScorebook-2\",\n  \"title\": ");
        json.append(quote(timing.getTitle())).append(",\n  \"charLimit\": ").append(options.charLimit())
                .append(",\n  \"allowSustainSplit\": ").append(options.allowSustainSplit())
                .append(",\n  \"simultaneousScores\": ").append(result.bookCount())
                .append(",\n  \"scorePartCounts\": ").append(result.bookPartCounts())
                .append(",\n  \"gamePageGapRemoved\": false,\n  \"tickUnit\": \"quarter=96\",\n  \"sources\": [\n");
        for (int p = 0; p < result.sources().size(); p++) {
            var source = result.sources().get(p);
            if (p > 0) json.append(",\n");
            json.append("    {\"sourceIndex\": ").append(p).append(", \"score\": ").append(result.bookIndexForPart(p) + 1)
                    .append(", \"slot\": ").append(result.partIndexInBook(p) + 1).append(", \"trackIndex\": ").append(source.trackIndex())
                    .append(", \"partIndex\": ").append(source.partIndex()).append(", \"label\": ").append(quote(source.label())).append('}');
        }
        json.append("\n  ],\n  \"timingCorrections\": [");
        for (int i = 0; i < changes.size(); i++) {
            if (i > 0) json.append(',');
            var change = changes.get(i);
            json.append("\n    {\"trackIndex\": ").append(change.trackIndex())
                    .append(", \"partIndex\": ").append(change.partIndex()).append(", \"noteTick\": ").append(change.noteTick())
                    .append(", \"note\": ").append(change.note()).append(", \"oldEndTick\": ").append(change.oldEnd())
                    .append(", \"newEndTick\": ").append(change.newEnd()).append('}');
        }
        json.append("\n  ],\n  \"pages\": [\n");
        for (int i = 0; i < result.pages().size(); i++) {
            var page = result.pages().get(i);
            if (i > 0) json.append(",\n");
            json.append("    {\"index\": ").append(page.index()).append(", \"startTick\": ").append(page.startTick())
                    .append(", \"endTickExclusive\": ").append(page.endTick()).append(", \"startTempo\": ")
                    .append(timing.getTempoOnTick(page.startTick())).append(", \"partCharacters\": [")
                    .append(page.partMml().stream().map(mml -> Integer.toString(mml.length())).collect(java.util.stream.Collectors.joining(", ")))
                    .append("], \"warnings\": [");
            for (int w = 0; w < page.warnings().size(); w++) {
                if (w > 0) json.append(", ");
                var warning = page.warnings().get(w);
                json.append("{\"sourceIndex\": ").append(warning.partIndex()).append(", \"score\": ").append(result.bookIndexForPart(warning.partIndex()) + 1)
                        .append(", \"slot\": ").append(result.partIndexInBook(warning.partIndex()) + 1).append(", \"tick\": ").append(warning.tick())
                        .append(", \"message\": ").append(quote(warning.message())).append('}');
            }
            json.append("]}");
        }
        return json.append("\n  ]\n}\n").toString();
    }
}
