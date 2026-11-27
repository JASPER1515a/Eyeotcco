package jp.fourthline.mabiicco.midi;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sample/timbre boundaries transcribed from the user's measured game report.
 * These are not verified '&' octave transitions and are not local DLS zones.
 * Neither playback nor score generation is changed by this read-only model.
 */
public final class GameInstrumentBoundaries {
    public enum EvidenceKind { UNKNOWN, REPORTED_SAMPLE_TIMBRE }

    public static final class Profile {
        private final String instrumentKey;
        private final String displayName;
        private final int[] midiBoundaries;
        private final int[] mmlBoundaries;
        private final EvidenceKind evidenceKind;

        private Profile(String instrumentKey, String displayName, int... midiBoundaries) {
            this.instrumentKey = instrumentKey;
            this.displayName = displayName;
            this.midiBoundaries = midiBoundaries.clone();
            this.mmlBoundaries = new int[midiBoundaries.length];
            for (int index = 0; index < midiBoundaries.length; index++) {
                int midi = midiBoundaries[index];
                if (midi < REPORT_MIN_MIDI || midi > REPORT_MAX_MIDI
                        || (index > 0 && midi <= midiBoundaries[index - 1]))
                    throw new IllegalArgumentException("Report boundaries must increase within MIDI 28..100");
                this.mmlBoundaries[index] = midi - 12;
            }
            this.evidenceKind = midiBoundaries.length == 0 ? EvidenceKind.UNKNOWN : EvidenceKind.REPORTED_SAMPLE_TIMBRE;
        }

        public boolean hasDefinition() { return evidenceKind != EvidenceKind.UNKNOWN; }
        public String instrumentKey() { return instrumentKey; }
        public String displayName() { return displayName; }
        public int[] reportMidiBoundaries() { return midiBoundaries.clone(); }
        /** MML note number, exactly the report's MIDI note number minus twelve. */
        public int[] mmlBoundaries() { return mmlBoundaries.clone(); }
        public EvidenceKind evidenceKind() { return evidenceKind; }
        public String sourceTitle() { return hasDefinition() ? SOURCE_TITLE : ""; }
        public String sourceAuthor() { return hasDefinition() ? SOURCE_AUTHOR : ""; }
        public LocalDate sourceDate() { return hasDefinition() ? SOURCE_DATE : null; }
        public String sourceSha256() { return hasDefinition() ? SOURCE_SHA256 : ""; }
        public int reportMinimumMidi() { return hasDefinition() ? REPORT_MIN_MIDI : -1; }
        public int reportMaximumMidi() { return hasDefinition() ? REPORT_MAX_MIDI : -1; }

        /** Crossing reaches the first upper-zone note; starting there is not another crossing. */
        public boolean crosses(int fromMml, int toMml) {
            if (!hasDefinition() || fromMml < 0 || fromMml >= 108 || toMml < 0 || toMml >= 108 || fromMml == toMml)
                return false;
            int low = Math.min(fromMml, toMml), high = Math.max(fromMml, toMml);
            for (int boundary : mmlBoundaries) if (low < boundary && boundary <= high) return true;
            return false;
        }
    }

    private static final int REPORT_MIN_MIDI = 28;
    private static final int REPORT_MAX_MIDI = 100;
    private static final String SOURCE_TITLE = "음색 경계 실측 보고서";
    private static final String SOURCE_AUTHOR = "EarlGreyPie";
    private static final LocalDate SOURCE_DATE = LocalDate.of(2026, 11, 1);
    private static final String SOURCE_SHA256 = "bb32cb7e54cb211a65547a3b1c519bbc9223090889f06a899a19a966cac80d50";
    private static final Profile UNKNOWN = new Profile("unknown", "미확인");
    // The report groups instruments with the same boundaries. Keep separate
    // profiles so the chosen instrument and its evidence remain unambiguous.
    private static final List<Profile> PROFILES = List.of(
            new Profile("piano", "피아노", 52, 64, 77, 89),
            new Profile("lute", "류트", 52, 64, 77),
            new Profile("mandolin", "만돌린", 52, 64, 77),
            new Profile("harp", "하프", 52, 64, 77, 89),
            new Profile("folk-guitar", "포크 기타", 52, 64, 77, 89),
            new Profile("harmonica", "하모니카", 52, 64, 77, 89),
            new Profile("phonograph", "축음기", 52, 65, 79, 89),
            new Profile("violin", "바이올린", 60, 66, 73),
            new Profile("flute", "플루트", 75, 87),
            new Profile("chalumeau", "샬루모", 55, 69, 82),
            new Profile("xylophone", "실로폰", 52, 65, 79),
            new Profile("music-box", "오르골", 52, 65, 79, 89),
            new Profile("cat-harmonica", "고양이 하모니카", 79, 83));
    private static final Map<String, Profile> BY_KEY = PROFILES.stream()
            .collect(Collectors.toUnmodifiableMap(Profile::instrumentKey, Function.identity()));
    // Original nine mappings: source/properties/instrument.properties (bank 2).
    // Additional four: independently audited BINOTE presets 40..43, mapped to
    // mobile bank 2 only by the exact bank/signature recognizer in InstClass.
    private static final Map<Integer, String> MOBILE_PROGRAM_KEYS = Map.ofEntries(
            Map.entry(1024, "lute"), Map.entry(1026, "mandolin"), Map.entry(1029, "flute"),
            Map.entry(1030, "chalumeau"), Map.entry(1045, "piano"), Map.entry(1046, "violin"),
            Map.entry(1048, "harp"), Map.entry(1053, "music-box"), Map.entry(1101, "xylophone"),
            Map.entry(1064, "folk-guitar"), Map.entry(1065, "harmonica"),
            Map.entry(1066, "cat-harmonica"), Map.entry(1067, "phonograph"));

    private GameInstrumentBoundaries() {}

    public static Profile forInstrument(InstClass instrument) {
        if (instrument == null) return UNKNOWN;
        Profile mobile = forProgram(instrument.getProgram());
        if (mobile.hasDefinition()) return mobile;
        // User-confirmed aliases in the older Harmonic pack. These occupy PC
        // slots in the editor, so program numbers or translated labels alone
        // must not assign these boundaries to unrelated PC instruments.
        var raw = instrument.getInstrument();
        if (raw == null || raw.getSoundbank() == null || raw.getSoundbank().getName() == null
                || !"Harmonic Muse Pack".equalsIgnoreCase(raw.getSoundbank().getName().trim())) return UNKNOWN;
        String presetName = raw.getName().trim();
        return switch (instrument.getProgram()) {
            case 30 -> "guitar".equalsIgnoreCase(presetName) ? BY_KEY.get("folk-guitar") : UNKNOWN;
            case 31 -> "harmonica_".equalsIgnoreCase(presetName) ? BY_KEY.get("harmonica") : UNKNOWN;
            case 32 -> "nyanmonica_".equalsIgnoreCase(presetName) ? BY_KEY.get("cat-harmonica") : UNKNOWN;
            default -> UNKNOWN;
        };
    }
    /** Exact mobile logical program only; PC programs and names do not substitute. */
    public static Profile forProgram(int logicalProgram) {
        String key = MOBILE_PROGRAM_KEYS.get(logicalProgram);
        return key == null ? UNKNOWN : BY_KEY.get(key);
    }
    /** Explicit stable selection key, not a guessed soundbank/display-name match. */
    public static Profile forKey(String key) {
        return key == null ? UNKNOWN : BY_KEY.getOrDefault(key, UNKNOWN);
    }
    public static List<Profile> profiles() { return PROFILES; }
    public static List<String> instrumentKeys() { return PROFILES.stream().map(Profile::instrumentKey).toList(); }
    public static int profileCount() { return PROFILES.size(); }
    public static int[] mappedMobilePrograms() { return MOBILE_PROGRAM_KEYS.keySet().stream().mapToInt(Integer::intValue).sorted().toArray(); }
}
