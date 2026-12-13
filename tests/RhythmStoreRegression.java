package jp.fourthline.mabiicco.ui.editor;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Bar;
import jp.fourthline.mabiicco.ui.editor.CustomRhythm.Hit;

/** Real file round trips, exact names, bounded records and isolation of unrelated data. */
public final class RhythmStoreRegression {
    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private interface Operation { void run() throws IOException; }

    private static void expectFailure(Operation attempt) {
        try {
            attempt.run();
            throw new AssertionError("Unexpected success");
        } catch (IOException expected) {}
    }

    private static CustomRhythm sample(String name, int volume) {
        return new CustomRhythm(name, List.of(
                new Bar(384, List.of(List.of(new Hit(0, 64, volume), new Hit(96, 48, 7)),
                        List.of(), List.of(new Hit(64, 32, 15)))),
                Bar.empty(288),
                new Bar(288, List.of(List.of(), List.of(new Hit(48, 144, 1)), List.of())),
                new Bar(384, List.of(List.of(), List.of(), List.of(new Hit(378, 6, 10))))));
    }

    private static void verify(Path home) throws Exception {
        var dir = home.resolve("rhythms");
        var store = new RhythmStore();
        check(store.load().isEmpty() && !Files.exists(dir), "opening the dialog wrote data");
        var first = sample("../밤의 곡 🎶 / ピアノ | 4", 10);
        var changed = sample(first.name(), 11);
        store.save(first, false);
        Path path;
        try (var files = Files.list(dir)) { path = files.findFirst().orElseThrow(); }
        check(path.getFileName().toString().matches("rhythm-[a-f0-9]{64}\\.eyr"), "name leaked into path");
        check(Files.readString(path).contains(first.name()), "Unicode name");
        check(new RhythmStore(dir).load().equals(List.of(first)), "four bars and silent parts");
        try {
            store.save(changed, false);
            throw new AssertionError("duplicate name");
        } catch (FileAlreadyExistsException expected) {}
        check(store.load().equals(List.of(first)), "unapproved overwrite");
        store.save(changed, true);
        check(new RhythmStore().load().equals(List.of(changed)), "replacement");

        var a = sample("pop", 6);
        var b = sample("Pop", 7);
        store.save(a, false);
        store.save(b, false);
        check(store.load().equals(List.of(changed, b, a)), "case and order");
        store.delete(a.name());
        check(store.load().equals(List.of(changed, b)), "case-sensitive removal");
        var unrelated = Files.writeString(dir.resolve("unrelated.eyr"), "untouched");
        var valid = Files.readAllBytes(path);
        Files.writeString(path, Files.readString(path).replace("0,64,11", "0,64,12"));
        var damaged = Files.readAllBytes(path);
        check(store.load().equals(List.of(b)) && store.unreadableCount() == 1, "checksum isolation");
        expectFailure(() -> store.save(first, true));
        expectFailure(() -> store.delete(first.name()));
        check(Arrays.equals(Files.readAllBytes(path), damaged), "damaged file replaced");
        Files.write(path, new byte[(1 << 20) + 1]);
        check(store.load().equals(List.of(b)) && store.unreadableCount() == 1, "oversized record");
        Files.write(path, new byte[]{(byte) 0xff});
        check(store.load().equals(List.of(b)) && store.unreadableCount() == 1, "malformed UTF-8");
        Files.write(path, valid);
        check(store.load().equals(List.of(changed, b)) && store.unreadableCount() == 0, "restore");
        store.delete(b.name());
        store.delete(first.name());
        check(store.load().isEmpty() && Files.readString(unrelated).equals("untouched"), "foreign file");

        var pair = new ArrayList<Bar>();
        for (int i = 0; i < 8; i++) {
            pair.add(new Bar(384, List.of(List.of(new Hit(i * 48, 48, 8 + i)),
                    List.of(new Hit(0, 48 * (i + 1), 15 - i)), List.of())));
            var cycle = new CustomRhythm("두 파트", pair);
            store.save(cycle, i != 0);
            check(new RhythmStore(dir).load().equals(List.of(cycle)), "two-part cycle at length " + (i + 1));
        }
        store.delete("두 파트");

        var full = new ArrayList<Hit>();
        for (int tick = 0; tick < CustomRhythm.MAX_TICKS; tick += CustomRhythm.MIN) {
            full.add(new Hit(tick, CustomRhythm.MIN, 15));
        }
        var dense = new Bar(CustomRhythm.MAX_TICKS, List.of(full, full, full));
        var maximum = new CustomRhythm("최대 밀도", Collections.nCopies(CustomRhythm.MAX_BARS, dense));
        store.save(maximum, false);
        check(new RhythmStore().load().equals(List.of(maximum)), "largest legal preset");
        store.delete(maximum.name());
        try (var files = Files.list(dir)) {
            check(files.toList().equals(List.of(unrelated)), "leftover temporary files");
        }
    }

    public static void main(String[] args) throws Exception {
        var home = Files.createTempDirectory("eyeotcco-rhythm-");
        String previous = System.getProperty("user.home");
        try {
            System.setProperty("user.home", home.toString());
            verify(home);
        } finally {
            System.setProperty("user.home", previous);
            try (var entries = Files.walk(home)) {
                for (var path : entries.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        System.out.println("PASS rhythm persistence, Unicode, safe replacement, damage isolation and maximum density");
    }
}
