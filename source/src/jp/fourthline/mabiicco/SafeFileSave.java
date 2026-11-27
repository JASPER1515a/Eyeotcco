package jp.fourthline.mabiicco;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLScoreSerializer;

/** Publish only completely written files; a failed save must keep the old score. */
public final class SafeFileSave {
    private SafeFileSave() {}

    public static void writeScore(Path target, MMLScore score) throws IOException {
        // The legacy serializer uses PrintStream, which hides disk I/O failures.
        // Serialize in memory, then perform checked disk writes separately.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        new MMLScoreSerializer(score).writeToOutputStream(bytes);
        write(target, bytes.toByteArray());
    }

    public static void write(Path target, byte[] bytes) throws IOException {
        write(target, bytes, (temporary, contents) -> {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                ByteBuffer buffer = ByteBuffer.wrap(contents);
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
        });
    }

    @FunctionalInterface interface StagedWriter {
        void write(Path temporary, byte[] bytes) throws IOException;
    }

    static void write(Path target, byte[] bytes, StagedWriter writer) throws IOException {
        Objects.requireNonNull(bytes);
        target = target.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(target)) target = target.toRealPath();
        if (Files.exists(target) && !Files.isRegularFile(target))
            throw new IOException("파일로 저장할 수 없는 위치입니다. 다른 파일 이름을 선택해 주세요.");
        Path temporary = Files.createTempFile(target.getParent(), ".eyeotcco-save-", ".tmp");
        try {
            writer.write(temporary, bytes);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException failure) {
                // Do not fall back to deleting/replacing the original before publication succeeds.
                throw new IOException("이 위치는 안전한 파일 교체를 지원하지 않습니다. 다른 폴더에 저장해 주세요.", failure);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
