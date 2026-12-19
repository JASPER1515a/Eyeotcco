package jp.fourthline.mabiicco.midi;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.sound.sampled.AudioFormat;
import com.sun.media.sound.DLSInstrument;
import com.sun.media.sound.SoftSynthesizer;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

/** Score identity, profile persistence, namespace isolation, and optional real-bank audio rendering. */
public final class PcSoundProfileRegression {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    @SuppressWarnings("unchecked")
    private static List<InstClass> list(MabiDLS audio, String field) throws Exception {
        var member = MabiDLS.class.getDeclaredField(field);
        member.setAccessible(true);
        return (List<InstClass>) member.get(audio);
    }
    private static Properties read(Path config) throws Exception {
        var value = new Properties();
        try (var in = Files.newInputStream(config)) { value.load(in); }
        return value;
    }
    private static void set(MabiDLS audio, String name, Object value) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name); field.setAccessible(true); field.set(audio, value);
    }
    private static void renderProfiles(MabiDLS audio, MMLScore score) throws Exception {
        var synth = new SoftSynthesizer();
        try (var stream = synth.openStream(new AudioFormat(44100, 16, 2, true, false),
                Map.of("reverb", false, "chorus", false, "large mode", true, "midi channels", MMLScore.MAX_TRACK * 16))) {
            set(audio, "synthesizer", synth);
            set(audio, "channel", synth.getChannels());
            set(audio, "midiChannelProgram", new int[synth.getChannels().length]);
            for (boolean pc : new boolean[] {true, false}) {
                check(audio.setPcEditing(pc, score), "live profile switch failed");
                for (int index : new int[] {0, 4}) {
                    for (var channel : synth.getChannels()) channel.allSoundOff();
                    stream.readNBytes(44100 * 4 / 4);
                    synth.getChannels()[index].noteOn(60, 100);
                    byte[] data = stream.readNBytes(44100 * 4 / 2);
                    long energy = 0;
                    for (int i = 0; i + 1 < data.length; i += 2)
                        energy += Math.abs((short) ((data[i] & 255) | (data[i + 1] << 8)));
                    check(energy > 100000, "live switch silent: pc=" + pc + ", channel=" + index);
                }
            }
            // Explicit built-in sound keeps its old source when PC mode is switched back off.
            var original = List.copyOf(list(audio, "selectedInsts"));
            list(audio, "selectedInsts").clear();
            list(audio, "selectedInsts").addAll(InstClass.defaultSoundBank(true));
            audio.setPcEditing(true, score);
            var spiritPiano = audio.getInstByProgram(21).getInstrument();
            audio.setPcEditing(false, score);
            check(audio.getInstByProgram(21).getInstrument() != spiritPiano, "built-in source was not restored");
            check(java.util.Arrays.stream(synth.getLoadedInstruments()).noneMatch(inst -> inst == spiritPiano),
                    "superseded Spirit piano remained active over the built-in sound");
            list(audio, "selectedInsts").clear(); list(audio, "selectedInsts").addAll(original);
            audio.setPcEditing(false, score);
        } finally {
            set(audio, "synthesizer", null); set(audio, "channel", null); set(audio, "midiChannelProgram", null);
            synth.close();
        }
    }
    private static void render(InstClass instrument) throws Exception {
        var synth = new SoftSynthesizer();
        try (var stream = synth.openStream(new AudioFormat(44100, 16, 2, true, false),
                Map.of("reverb", false, "chorus", false, "large mode", true))) {
            check(synth.loadInstrument(instrument.getInstrument()), "instrument did not load");
            var patch = instrument.getInstrument().getPatch();
            var channel = synth.getChannels()[0];
            channel.programChange(patch.getBank(), patch.getProgram());
            channel.noteOn(60, 100);
            byte[] data = stream.readNBytes(44100 * 4);
            long energy = 0;
            for (int i = 0; i + 1 < data.length; i += 2)
                energy += Math.abs((short) ((data[i] & 255) | (data[i + 1] << 8)));
            check(energy > 100000, "silent render: " + instrument);
            System.out.println("Audio " + instrument.getProgram() + ": " + energy);
        } finally { synth.close(); }
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-pc-profile-");
        Path config = home.resolve(".mabiicco.config");
        try {
            System.setProperty("user.home", home.toString());
            File mobile = args.length == 2 ? new File(args[0]) : home.resolve("mobile, pack/Sorisomun_Complete.dls").toFile();
            System.setProperty("eyeotcco.sorisomunSoundbank", mobile.toString());
            System.setProperty("eyeotcco.soundpack", home.resolve("missing-old.dls").toString());
            System.setProperty("eyeotcco.spiritSoundbankDirectory", args.length == 2 ? args[1] : home.resolve("Spirit").toString());
            var saved = new Properties();
            saved.setProperty("app.dls_file", "@sorisomun-soundbank");
            saved.setProperty("function.sound_env", "MABINOGI");
            saved.setProperty("function.use_default_soundbank", "false");
            saved.setProperty("eyeotcco.soundbank.explicitMode", "true");
            try (var out = Files.newOutputStream(config)) { saved.store(out, null); }
            var preferences = MabiIccoProperties.getInstance();
            check(preferences.getDlsFile().equals(List.of(mobile)), "Sorisomun alias did not resolve");
            preferences.setDlsFile(List.of(mobile));
            check(read(config).getProperty("app.dls_file").equals("@sorisomun-soundbank"), "Sorisomun alias not portable");
            var audio = MabiDLS.getInstance();
            if (args.length == 2) {
                check(preferences.getPcDlsFiles().size() == 5, "all five Spirit banks must be discovered");
                check(audio.loadingDLSFiles(List.of(mobile), null).equals(List.of(mobile)), "startup returned merged pack paths");
                var piano = audio.getInstByProgram(21);
                check(((DLSInstrument) piano.getInstrument()).getRegions().get(0).getSample().getDataBuffer().getFile() != null,
                        "Spirit sample is not file-backed");
                render(audio.getInstByProgram(1045));
                render(piano);
            } else {
                list(audio, "selectedInsts").add(new InstClass("Mobile piano,N", 2, 1045, null));
                list(audio, "pcInsts").add(new InstClass("Spirit piano,N", 0, 21, null));
                audio.getAllInst().addAll(list(audio, "selectedInsts"));
                audio.getAllInst().addAll(list(audio, "pcInsts"));
            }
            check(audio.isPcSoundAvailable(), "Spirit profile unavailable");
            var mobileInstrument = audio.getInstByProgram(1045);
            var pcInstrument = audio.getInstByProgram(21);
            check(mobileInstrument.getProgram() == 1045 && pcInstrument.getProgram() == 21, "bank identity");
            check(audio.getInstByProgram(1025).isMissingPreview(), "missing mobile preset aliased PC bank");
            var score = new MMLScore();
            var mobileTrack = new MMLTrack().setMML("MML@cdef,,;"); mobileTrack.setProgram(1045);
            var pcTrack = new MMLTrack().setMML("MML@cdef,,;"); pcTrack.setProgram(21);
            score.addTrack(mobileTrack); score.addTrack(pcTrack);
            String original = mobileTrack.getOriginalMML();
            if (args.length == 2) renderProfiles(audio, score);
            for (boolean pc : new boolean[] {true, false, true, false}) {
                check(audio.setPcEditing(pc, score), "profile switch failed");
                check(preferences.pcMabinogiEditing.get() == pc, "mode did not persist");
                check(mobileTrack.getProgram() == 1045 && pcTrack.getProgram() == 21, "score programs changed");
                check(mobileTrack.getOriginalMML().equals(original), "score notes changed");
                check(audio.getInstByProgram(1045) == mobileInstrument, "mobile source changed");
                for (InstClass instrument : audio.getEditorInstByInstType(InstType.MAIN_INST_LIST))
                    check(InstClass.toMidiBank(instrument.getProgram()) == (pc ? 0 : 2), "menu contains other profile");
                check(InstClass.toMidiBank(audio.defaultTrackProgram()) == (pc ? 0 : 2), "new track default wrong bank");
                Properties current = read(config);
                for (String key : saved.stringPropertyNames())
                    check(saved.getProperty(key).equals(current.getProperty(key)), "mobile setting overwritten: " + key);
            }
            // A saved GM/custom PC sound may collide with Spirit: restore its exact source on uncheck.
            list(audio, "selectedInsts").clear();
            var legacy = new InstClass("Existing piano,N", 0, 21, null);
            list(audio, "selectedInsts").add(legacy);
            audio.setPcEditing(false, null);
            check(audio.getInstByProgram(21) == legacy, "legacy source not restored");
            audio.setPcEditing(true, null);
            check(audio.getInstByProgram(21) == pcInstrument, "Spirit source did not activate");
            audio.setPcEditing(false, null);
            check(audio.getInstByProgram(21) == legacy, "legacy source changed after round trip");
            // A ready PC bank must not silently replace a missing explicitly selected mobile pack.
            set(audio, "pcProfileLoaded", true);
            check(audio.loadingDLSFiles(List.of(home.resolve("missing-selected.dls").toFile()), null).isEmpty(),
                    "missing selected file reported loaded");
            check(audio.isPcSoundAvailable(), "optional PC profile was discarded");
            check(!audio.hasSelectedMainInstrument(), "Spirit hid selected-pack startup failure");
            check(audio.getEditorInstByInstType(InstType.MAIN_INST_LIST).length == 0,
                    "mobile menu silently fell back to PC instruments");
            check(read(config).getProperty("app.dls_file").equals("@sorisomun-soundbank"),
                    "missing selected pack token was overwritten");
            long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            System.out.println("PASS PC/mobile profiles, unchanged score and mobile settings, separate namespaces, menus and new-track defaults; heap=" + used);
        } finally {
            try (var paths = Files.walk(home)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }
}
