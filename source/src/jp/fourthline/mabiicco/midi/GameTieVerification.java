package jp.fourthline.mabiicco.midi;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Accepted in-game observations, independent of DLS sample zones and preview
 * calculations. Each row proves only the recorded two-note test conditions.
 * The table must contain externally reviewed measurements, never inferred rows.
 */
public final class GameTieVerification {
    /** All bundled cases came from one reviewed capture at these exact timings. */
    public static final int BUNDLED_TEMPO = 120;
    public static final int BUNDLED_NOTE_TICKS = 48;
    public static final String BUNDLED_SCOPE = jp.fourthline.mabiicco.AppLanguage.text(
            "Single recording · v10 · t120 · two eighth notes", "단회 녹음 검토 · v10 · t120 · 8분음표 두 음",
            "録音1回での検証 · v10 · t120 · 8分音符2個");
    public enum Status { UNKNOWN, VERIFIED_CASES_AVAILABLE }
    public enum Classification { UNKNOWN, NO_DETECTED_SHIFT, OCTAVE_UP, OCTAVE_DOWN, OTHER_SHIFT }
    public enum Direction { UP, DOWN }

    /** A measured target pitch compared with the same target played normally. */
    public record Observation(int logicalProgram, int anchorMml, int fromMml, int toMml, int volume,
            LocalDate testedOn, String gameVersion, String evidenceVersion, String evidenceSha256,
            double normalTargetHz, double tiedTargetHz, double toleranceCents) {
        public Observation {
            if (!mobileProgram(logicalProgram)) throw new IllegalArgumentException("Expected a mobile logical program (1024..1151)");
            if (!validNote(fromMml) || !validNote(toMml) || Math.abs(toMml - fromMml) != 1 || anchorMml != fromMml)
                throw new IllegalArgumentException("Evidence must be an adjacent two-note chain starting at fromMml");
            if (volume < 1 || volume > 15) throw new IllegalArgumentException("MML volume must be 1..15");
            if (testedOn == null) throw new IllegalArgumentException("Missing test date");
            gameVersion = required(gameVersion, "game version");
            evidenceVersion = required(evidenceVersion, "evidence version");
            evidenceSha256 = required(evidenceSha256, "evidence SHA-256");
            if (!evidenceSha256.matches("[0-9a-fA-F]{64}")) throw new IllegalArgumentException("Invalid evidence SHA-256");
            evidenceSha256 = evidenceSha256.toLowerCase(java.util.Locale.ROOT);
            if (!Double.isFinite(normalTargetHz) || normalTargetHz <= 0 || !Double.isFinite(tiedTargetHz) || tiedTargetHz <= 0)
                throw new IllegalArgumentException("Measured pitches must be positive finite Hz values");
            if (!Double.isFinite(toleranceCents) || toleranceCents < 0 || toleranceCents > 100)
                throw new IllegalArgumentException("Measurement tolerance must be 0..100 cents");
        }

        public double differenceCents() {
            // Separate logs avoid overflow when a malformed ratio is very large.
            return 1200.0 * (Math.log(tiedTargetHz) - Math.log(normalTargetHz)) / Math.log(2.0);
        }
        public Classification classification() {
            double cents = differenceCents();
            if (Math.abs(cents) <= toleranceCents + 1e-7) return Classification.NO_DETECTED_SHIFT;
            int octave = (int) Math.round(cents / 1200.0);
            if (octave != 0 && Math.abs(cents - octave * 1200.0) <= toleranceCents + 1e-7)
                return octave > 0 ? Classification.OCTAVE_UP : Classification.OCTAVE_DOWN;
            return Classification.OTHER_SHIFT;
        }
        /** Signed octave residual, not the written interval; zero for other results. */
        public int octaveShift() {
            Classification classification = classification();
            return classification == Classification.OCTAVE_UP || classification == Classification.OCTAVE_DOWN
                    ? (int) Math.round(differenceCents() / 1200.0) : 0;
        }
        public int boundaryMml() { return Math.max(fromMml, toMml); }
        public Direction direction() { return toMml > fromMml ? Direction.UP : Direction.DOWN; }
    }

    /** Counts cover only recorded directed pairs, never an instrument's whole range. */
    public record Coverage(Status status, int verifiedCaseCount, int octaveShiftCaseCount,
            List<Integer> testedVolumes, List<String> gameVersions, List<String> evidenceVersions,
            LocalDate latestTestedOn) {
        public Coverage {
            testedVolumes = List.copyOf(testedVolumes);
            gameVersions = List.copyOf(gameVersions);
            evidenceVersions = List.copyOf(evidenceVersions);
        }
    }

    private record Key(int program, int from, int to, int volume) {}
    private static final String FORMAT = "# GameTieVerification TSV v1";
    private static final String HEADER = "logicalProgram\tanchorMml\tfromMml\ttoMml\tvolume\ttestedOn\tgameVersion\tevidenceVersion\tevidenceSha256\tnormalTargetHz\ttiedTargetHz\ttoleranceCents";
    // Four accepted directed cases from flute-game-01-independent-review.
    // Single capture only: v10, t120, 0.25 seconds (48 ticks) per note. A caller
    // must check both note lengths/volumes and tempo events before applying a
    // result to a score. Other timing, anchors and longer chains remain untested.
    // The confirmed timbre boundary at MML 48 has no measured octave-shift row.
    // Fifty cents is an octave-classification tolerance, not a confidence bound.
    private static final String BUILTIN_TSV = """
            # GameTieVerification TSV v1
            logicalProgram\tanchorMml\tfromMml\ttoMml\tvolume\ttestedOn\tgameVersion\tevidenceVersion\tevidenceSha256\tnormalTargetHz\ttiedTargetHz\ttoleranceCents
            1029\t62\t62\t63\t10\t2026-11-01\t미확인(2026-11-01)\tflute-game-01-single-pass-reviewed-v10-t120-l8-v1\t8c6cbdef0c2230bc13142da8bdef8bdbe267c82f39fc5dc9f1195a9814b3e970\t620.1315416825895\t311.0064373882497\t50
            1029\t63\t63\t62\t10\t2026-11-01\t미확인(2026-11-01)\tflute-game-01-single-pass-reviewed-v10-t120-l8-v1\t8c6cbdef0c2230bc13142da8bdef8bdbe267c82f39fc5dc9f1195a9814b3e970\t587.1046285530283\t1174.9729568497578\t50
            1029\t74\t74\t75\t10\t2026-11-01\t미확인(2026-11-01)\tflute-game-01-single-pass-reviewed-v10-t120-l8-v1\t8c6cbdef0c2230bc13142da8bdef8bdbe267c82f39fc5dc9f1195a9814b3e970\t1243.894767405765\t622.3338409865137\t50
            1029\t75\t75\t74\t10\t2026-11-01\t미확인(2026-11-01)\tflute-game-01-single-pass-reviewed-v10-t120-l8-v1\t8c6cbdef0c2230bc13142da8bdef8bdbe267c82f39fc5dc9f1195a9814b3e970\t1174.0982929781826\t2350.1120692142285\t50
            """;
    private static final Comparator<Observation> ORDER = Comparator.comparingInt(Observation::logicalProgram)
            .thenComparingInt(Observation::boundaryMml).thenComparingInt(Observation::fromMml)
            .thenComparingInt(Observation::toMml).thenComparingInt(Observation::volume);
    private final Map<Key, Observation> cases;
    private final List<Observation> observations;

    private GameTieVerification(Map<Key, Observation> cases) {
        this.cases = Map.copyOf(cases);
        this.observations = cases.values().stream().sorted(ORDER).toList();
    }
    private static final class Bundled {
        static final GameTieVerification INSTANCE = read();
        private static GameTieVerification read() {
            try { return parse(new StringReader(BUILTIN_TSV)); }
            catch (IOException e) { throw new ExceptionInInitializerError(e); }
        }
    }
    public static GameTieVerification loadBundled() { return Bundled.INSTANCE; }

    /** Strict versioned TSV parser; the caller owns and closes the reader. */
    @SuppressWarnings("resource")
    public static GameTieVerification parse(Reader reader) throws IOException {
        if (reader == null) throw new IllegalArgumentException("Missing reader");
        BufferedReader input = reader instanceof BufferedReader buffered ? buffered : new BufferedReader(reader);
        Map<Key, Observation> cases = new LinkedHashMap<>();
        boolean formatSeen = false, headerSeen = false;
        String line;
        int lineNumber = 0;
        while ((line = input.readLine()) != null) {
            lineNumber++;
            if (lineNumber == 1 && line.startsWith("\ufeff")) line = line.substring(1);
            if (line.isBlank()) continue;
            if (!formatSeen) {
                if (!FORMAT.equals(line)) throw invalid(lineNumber, "Missing or unsupported format version", null);
                formatSeen = true;
                continue;
            }
            if (line.startsWith("#")) continue;
            if (!headerSeen) {
                if (!HEADER.equals(line)) throw invalid(lineNumber, "Unexpected column header", null);
                headerSeen = true;
                continue;
            }
            String[] fields = line.split("\t", -1);
            if (fields.length != 12) throw invalid(lineNumber, "Expected 12 columns", null);
            try {
                Observation observation = new Observation(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]),
                        Integer.parseInt(fields[2]), Integer.parseInt(fields[3]), Integer.parseInt(fields[4]),
                        LocalDate.parse(fields[5]), fields[6], fields[7], fields[8], Double.parseDouble(fields[9]),
                        Double.parseDouble(fields[10]), Double.parseDouble(fields[11]));
                Key key = new Key(observation.logicalProgram(), observation.fromMml(), observation.toMml(), observation.volume());
                if (cases.putIfAbsent(key, observation) != null)
                    throw new IllegalArgumentException("Duplicate test conditions; conflicting evidence must be reviewed explicitly");
            } catch (RuntimeException e) {
                throw invalid(lineNumber, e.getMessage(), e);
            }
        }
        if (!formatSeen || !headerSeen) throw invalid(lineNumber, "Missing format version or column header", null);
        return new GameTieVerification(cases);
    }
    private static IOException invalid(int line, String message, Exception cause) {
        return new IOException("Game tie evidence line " + line + ": " + message, cause);
    }
    private static String required(String value, String name) {
        if (value == null || value.isBlank() || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\t') >= 0)
            throw new IllegalArgumentException("Missing or invalid " + name);
        return value.strip();
    }
    private static boolean mobileProgram(int program) { return program >= 1024 && program <= 1151; }
    private static boolean validNote(int note) { return note >= 0 && note < 108; }

    /**
     * Volume is the MML volume of both test notes, not a local MIDI velocity.
     * A longer chain, different anchor, leap, untested direction or volume is unknown.
     * This finds an evidence record, not unconditional applicability to a score:
     * bundled rows require two 48-tick notes at unchanged t120, checked by caller.
     */
    public Optional<Observation> findExact(int program, int anchor, int from, int to, int volume, int chainNoteCount) {
        if (chainNoteCount != 2 || anchor != from || !validNote(from) || !validNote(to) || Math.abs(to - from) != 1)
            return Optional.empty();
        return Optional.ofNullable(cases.get(new Key(program, from, to, volume)));
    }
    public Classification classifyExact(int program, int anchor, int from, int to, int volume, int chainNoteCount) {
        return findExact(program, anchor, from, to, volume, chainNoteCount)
                .map(Observation::classification).orElse(Classification.UNKNOWN);
    }
    /** Only measured directions at this exact volume; reverse directions are not inferred. */
    public List<Observation> octaveMarkers(int program, int volume) {
        return observations.stream().filter(row -> row.logicalProgram() == program && row.volume() == volume && row.octaveShift() != 0).toList();
    }
    public List<Observation> observations() { return observations; }
    public Status status(int program) { return coverage(program).status(); }
    public Status status(int program, int volume) { return coverage(program, volume).status(); }
    public Coverage coverage(int program) { return summarize(program, null); }
    public Coverage coverage(int program, int volume) { return summarize(program, volume); }
    private Coverage summarize(int program, Integer volume) {
        List<Observation> rows = new ArrayList<>();
        for (Observation observation : observations)
            if (observation.logicalProgram() == program && (volume == null || observation.volume() == volume)) rows.add(observation);
        return new Coverage(rows.isEmpty() ? Status.UNKNOWN : Status.VERIFIED_CASES_AVAILABLE,
                rows.size(), (int) rows.stream().filter(row -> row.octaveShift() != 0).count(),
                rows.stream().map(Observation::volume).distinct().sorted().toList(),
                rows.stream().map(Observation::gameVersion).distinct().sorted().toList(),
                rows.stream().map(Observation::evidenceVersion).distinct().sorted().toList(),
                rows.stream().map(Observation::testedOn).max(LocalDate::compareTo).orElse(null));
    }
}
