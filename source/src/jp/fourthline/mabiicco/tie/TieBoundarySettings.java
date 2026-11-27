package jp.fourthline.mabiicco.tie;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Properties;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mmlTools.MMLTrack;

/** Display preferences only. No score, DLS, or playback settings are changed. */
public final class TieBoundarySettings {
    public static final String AUTO = "auto";
    public static final String NONE = "none";
    private static final Properties settings = new Properties();
    private TieBoundarySettings() {}

    private static Path path() {
        return Path.of(System.getProperty("user.home"), ".mabiicco-tie-boundaries.properties");
    }

    public static synchronized void loadSettings() {
        settings.clear();
        if (Files.isRegularFile(path())) {
            try (InputStream input = Files.newInputStream(path())) { settings.load(input); }
            catch (IOException e) { System.err.println("Boundary display settings: " + e.getMessage()); }
        }
    }

    private static String key(InstClass instrument) {
        if (instrument == null) return "unavailable";
        var raw = instrument.getInstrument();
        String bank = raw != null && raw.getSoundbank() != null ? raw.getSoundbank().getName() : "";
        String name = raw != null ? raw.getName() : instrument.toString();
        String identity = bank + "\n" + name;
        return "instrument." + instrument.getProgram() + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identity.getBytes(StandardCharsets.UTF_8));
    }

    public static synchronized String selection(InstClass instrument) {
        if (instrument == null) return AUTO;
        String value = settings.getProperty(key(instrument), AUTO);
        return AUTO.equals(value) || NONE.equals(value) || GameInstrumentBoundaries.forKey(value).hasDefinition()
                ? value : AUTO;
    }

    public static GameInstrumentBoundaries.Profile profileFor(MMLTrack track, int part) {
        MabiDLS dls = MabiDLS.getInstance();
        int program = track.getProgram();
        if (part == 3) program = dls.getInstByProgram(program) != null
                ? dls.selectSongProgram(program, track.getSongProgram())
                : (track.getSongProgram() >= 0 ? track.getSongProgram() : program);
        InstClass instrument = dls.getInstByProgram(program);
        if (instrument == null || instrument.getProgram() != program) {
            // The loaded DLS may only offer the same MIDI preset in another bank.
            var declared = GameInstrumentBoundaries.forProgram(program);
            if (instrument == null || declared.hasDefinition()) return declared;
        }
        return profileFor(instrument);
    }

    public static GameInstrumentBoundaries.Profile profileFor(InstClass instrument) {
        String selected = selection(instrument);
        return AUTO.equals(selected) ? GameInstrumentBoundaries.forInstrument(instrument)
                : GameInstrumentBoundaries.forKey(selected);
    }

    public static synchronized void selectProfile(InstClass instrument, String profileKey) throws IOException {
        if (instrument == null) throw new IllegalArgumentException("No selected instrument");
        if (!AUTO.equals(profileKey) && !NONE.equals(profileKey) && !GameInstrumentBoundaries.forKey(profileKey).hasDefinition())
            throw new IllegalArgumentException("Unknown report instrument");
        if (AUTO.equals(profileKey)) settings.remove(key(instrument));
        else settings.setProperty(key(instrument), profileKey);
        save();
    }

    public static synchronized boolean showLocalZones() {
        return Boolean.parseBoolean(settings.getProperty("show.local.zones", "false"));
    }

    public static synchronized void setShowLocalZones(boolean value) throws IOException {
        settings.setProperty("show.local.zones", Boolean.toString(value));
        save();
    }

    private static void save() throws IOException {
        Path destination = path();
        Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(destination.getParent(), ".tie-boundaries-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                settings.store(output, "Game report boundary display preferences; independent from MMI/MML");
            }
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary); }
    }
}
