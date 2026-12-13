package jp.fourthline.mabiicco.ui.editor;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;

/** One independently recoverable UTF-8 file per named rhythm in the application's settings folder. */
final class RhythmStore {
    private static final Pattern FILE = Pattern.compile("rhythm-[0-9a-f]{64}\\.eyr");
    private static final String HEADER = "Eyeotcco rhythm 1 ";
    private static final int ROWS_PER_BAR = 4; // Meter length and three part rows, even for rests.
    private static final int MAX_ROWS = CustomRhythm.MAX_BARS * ROWS_PER_BAR;
    private static final int MAX_BYTES = 1 << 20;
    private static final int MAX_HITS = CustomRhythm.MAX_TICKS / CustomRhythm.MIN;
    private final Path directory;
    private int unreadable;

    RhythmStore() { this(Path.of(System.getProperty("user.home"), "rhythms")); }
    RhythmStore(Path directory) { this.directory = directory; }

    int unreadableCount() { return unreadable; }

    List<CustomRhythm> load() throws IOException {
        unreadable = 0;
        if (Files.notExists(directory, NOFOLLOW_LINKS)) return List.of();
        checkDirectory();
        var result = new ArrayList<CustomRhythm>();
        try (var entries = Files.newDirectoryStream(directory, p -> FILE.matcher(p.getFileName().toString()).matches())) {
            for (Path path : entries) {
                try {
                    result.add(read(path));
                } catch (IOException ex) {
                    unreadable++;
                }
            }
        } catch (DirectoryIteratorException ex) {
            throw ex.getCause();
        }
        result.sort(Comparator.comparing(CustomRhythm::name));
        return List.copyOf(result);
    }

    void save(CustomRhythm rhythm, boolean replace) throws IOException {
        Files.createDirectories(directory);
        checkDirectory();
        Path target = file(rhythm.name());
        boolean exists = !Files.notExists(target, NOFOLLOW_LINKS);
        if (exists && !replace) throw new FileAlreadyExistsException(target.toString());
        Path temporary = Files.createTempFile(directory, ".rhythm-", ".tmp");
        try {
            Files.writeString(temporary, encode(rhythm), UTF_8, java.nio.file.StandardOpenOption.WRITE, NOFOLLOW_LINKS);
            if (!decode(temporary).equals(rhythm)) throw new IOException("Rhythm verification failed");
            if (exists) {
                // Don't replace a damaged, renamed or unknown file, even after confirmation.
                verifyOwner(target, rhythm.name());
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(temporary, target);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    void delete(String name) throws IOException {
        checkDirectory();
        Path target = file(name);
        verifyOwner(target, name);
        Files.delete(target);
    }

    private void checkDirectory() throws IOException {
        if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw new IOException("Invalid rhythm folder");
    }

    private Path file(String name) {
        return directory.resolve("rhythm-" + digest(name) + ".eyr");
    }

    private void verifyOwner(Path path, String name) throws IOException {
        if (!read(path).name().equals(name)) throw new IOException("Rhythm name mismatch");
    }

    private CustomRhythm read(Path path) throws IOException {
        var rhythm = decode(path);
        if (!file(rhythm.name()).equals(path)) throw new IOException("Rhythm filename mismatch");
        return rhythm;
    }

    private static String digest(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    // Header with checksum, name, then four lines for each bar. Empty lines retain silent parts.
    private static String encode(CustomRhythm rhythm) {
        var body = new StringBuilder(rhythm.name()).append('\n');
        for (var bar : rhythm.bars()) {
            body.append(bar.ticks()).append('\n');
            for (var part : bar.parts()) {
                for (int i = 0; i < part.size(); i++) {
                    if (i > 0) body.append(' ');
                    var hit = part.get(i);
                    body.append(hit.start()).append(',').append(hit.length()).append(',').append(hit.volume());
                }
                body.append('\n');
            }
        }
        return HEADER + digest(body.toString()) + "\n" + body;
    }

    private static CustomRhythm decode(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) throw new IOException("Invalid rhythm file");
        byte[] bytes;
        try (var in = Files.newInputStream(path, NOFOLLOW_LINKS)) {
            bytes = in.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("Rhythm file too large");
        String text = UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        int delimiter = text.indexOf('\n');
        String body = text.substring(delimiter + 1);
        if (delimiter < 0 || !text.substring(0, delimiter).equals(HEADER + digest(body))) {
            throw new IOException("Invalid rhythm version or checksum");
        }
        String[] lines = body.split("\n", MAX_ROWS + 3); // Keep the final empty line and detect overflow.
        int rows = lines.length - 2; // Name and trailing blank line.
        if (rows < ROWS_PER_BAR || rows > MAX_ROWS || rows % ROWS_PER_BAR != 0 || !lines[lines.length - 1].isEmpty()) {
            throw new IOException("Invalid rhythm size");
        }
        try {
            var bars = new ArrayList<Bar>();
            for (int i = 1; i <= rows; i += ROWS_PER_BAR) {
                var parts = new ArrayList<List<Hit>>();
                for (int j = 1; j < ROWS_PER_BAR; j++) {
                    var hits = new ArrayList<Hit>();
                    String row = lines[i+j];
                    String[] tokens = row.isEmpty() ? new String[0] : row.split(" ", MAX_HITS + 1);
                    if (tokens.length > MAX_HITS) throw new IOException("Invalid rhythm part");
                    for (String token : tokens) {
                        String[] fields = token.split(",", 4);
                        if (fields.length != 3) throw new IOException("Invalid rhythm note");
                        hits.add(new Hit(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2])));
                    }
                    parts.add(hits);
                }
                bars.add(new Bar(Integer.parseInt(lines[i]), parts));
            }
            return new CustomRhythm(lines[0], bars);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid rhythm data", ex);
        }
    }
}
