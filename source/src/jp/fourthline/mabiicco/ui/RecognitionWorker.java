package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Timer;
import java.util.TimerTask;
import java.util.function.Consumer;

/** One exclusive worker per import. Only a clean, idle model can be reused. */
final class RecognitionWorker {
    private static final Timer expiry = new Timer("Eyeotcco OMR idle timer", true);
    private static RecognitionWorker idle;
    private static TimerTask timeout;
    private final Process process;
    private final BufferedReader output;
    private final BufferedWriter input;
    private final String mode;

    private RecognitionWorker(Path reader, String mode) throws IOException {
        this.mode = mode;
        Path python = reader.resolve("python.exe");
        if (!Files.isRegularFile(python)) {
            throw new IOException(text("The omr folder is incomplete. Repair the installation or extract the entire ZIP.",
                    "omr 폴더에 필요한 파일이 없습니다. 설치를 복구하거나 ZIP 전체를 압축 해제해 주세요.",
                    "omr フォルダーに必要なファイルがありません。インストールを修復するか、ZIP 全体を展開してください。"));
        }
        process = new ProcessBuilder(python.toString(), "-B", "-X", "utf8", "-u",
                reader.resolve("recognize.py").toString(), "--worker", mode)
                .directory(reader.toFile()).redirectErrorStream(true).start();
        output = process.inputReader(StandardCharsets.UTF_8);
        input = process.outputWriter(StandardCharsets.UTF_8);
    }

    static synchronized RecognitionWorker acquire(String mode) throws IOException {
        if (idle != null) {
            var worker = idle;
            idle = null;
            timeout.cancel();
            if (worker.mode.equals(mode) && worker.process.isAlive()) return worker;
            worker.stop();
        }
        Path reader = Path.of(System.getProperty("app.path", "."), "omr").toAbsolutePath().normalize();
        return new RecognitionWorker(reader, mode);
    }

    void stop() {
        if (process.isAlive()) process.toHandle().destroyForcibly();
    }

    void terminate() throws InterruptedException {
        stop();
        process.waitFor();
    }

    void release() {
        synchronized (RecognitionWorker.class) {
            if (idle != null) {
                timeout.cancel();
                idle.stop();
            }
            idle = this;
            timeout = new TimerTask() {
                @Override public void run() {
                    synchronized (RecognitionWorker.class) {
                        if (timeout == this && idle != null) {
                            idle.stop();
                            idle = null;
                        }
                    }
                }
            };
            expiry.schedule(timeout, 90000);
        }
    }

    private static String explain(String message) {
        String[] fields = message.split(" ");
        if (fields.length == 4 && fields[3].matches("[0-9]+")) {
            if (fields[2].equals("NO_NOTES")) {
                return text("No notes on page %s. Remove blank or cover pages and try again.",
                        "%s쪽에 음표가 없습니다. 표지와 빈 쪽을 제외한 뒤 다시 시도해 주세요.",
                        "%s ページに音符がありません。表紙や空白ページを除いてください。").formatted(fields[3]);
            }
            if (fields[2].equals("PARTS")) {
                return text("Staff layout changes on page %s. Import that section separately.",
                        "%s쪽부터 파트 구성이 다릅니다. 해당 구간은 분리해 가져와 주세요.",
                        "%s ページでパート編成が変わります。分けて取り込んでください。").formatted(fields[3]);
            }
        }
        return message.substring(6);
    }

    void read(Path source, Path target, Consumer<String> progress, RecognitionReport report) throws IOException {
        for (Path path : new Path[]{source, target}) {
            String value = path.toAbsolutePath().toString();
            if (value.contains("\n") || value.contains("\r")) throw new IOException("Invalid file name");
            input.write(value);
            input.write('\n');
        }
        input.flush();
        String detail = "";
        String line;
        while ((line = output.readLine()) != null) {
            if (line.equals("DONE")) {
                if (report.markOnly || Files.size(target) > 0) return;
                throw new IOException("Empty MusicXML");
            }
            if (line.startsWith("ERROR ")) throw new IOException(explain(line));
            if (line.matches("(PAGE|CHECK) [0-9]+ [0-9]+")) progress.accept(line);
            else if (!report.record(line) && !line.isBlank()) detail = line.substring(0, Math.min(240, line.length()));
        }
        throw new IOException(detail.isEmpty() ? text("The reader stopped.", "악보 인식기가 종료됐습니다.",
                "認識処理が終了しました。") : detail);
    }
}
