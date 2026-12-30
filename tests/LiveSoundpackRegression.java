package jp.fourthline.mabiicco.midi;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.sound.midi.Patch;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;

import com.sun.media.sound.DLSInstrument;
import com.sun.media.sound.DLSRegion;
import com.sun.media.sound.DLSSample;
import com.sun.media.sound.DLSSampleOptions;
import com.sun.media.sound.DLSSoundbank;
import com.sun.media.sound.SoftSynthesizer;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;

/** Exercise a live DLS swap on the same synth and channel, with no audio device or user files. */
public final class LiveSoundpackRegression {
    private static final String PACK_A = "Fury Sound Pack - Mabinogi Mobile Instrument Set";
    private static final String PACK_B = "BINOTE DLS Pack";
    private static final int PROGRAM = 1045; // mobile bank 2, piano 21

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    /** Different sine frequencies let the test catch stale samples even if names and patches match. */
    private static File bank(Path path, String name, int hz) throws IOException {
        var bank = new DLSSoundbank();
        bank.setName(name);
        var wave = new DLSSample(bank);
        wave.setName("Test tone");
        wave.setFormat(new AudioFormat(22050, 16, 1, true, false));
        byte[] pcm = new byte[22050 * 2];
        for (int n = 0; n < pcm.length / 2; n++) {
            int value = (int) (10000 * Math.sin(2 * Math.PI * hz * n / 22050));
            pcm[2 * n] = (byte) value;
            pcm[2 * n + 1] = (byte) (value >> 8);
        }
        var options = new DLSSampleOptions();
        options.setUnitynote(60);
        wave.setSampleoptions(options);
        wave.setData(pcm);
        bank.addResource(wave);
        var region = new DLSRegion();
        region.setKeyfrom(0);
        region.setKeyto(127);
        region.setVelfrom(0);
        region.setVelto(127);
        region.setSample(wave);
        region.setSampleoptions(options);
        var instrument = new DLSInstrument(bank);
        instrument.setName("Piano");
        instrument.setPatch(new Patch(0, 21));
        instrument.getRegions().add(region);
        bank.addInstrument(instrument);
        bank.save(path.toFile());
        return path.toFile();
    }

    private static void set(MabiDLS audio, String key, Object value) throws ReflectiveOperationException {
        var field = MabiDLS.class.getDeclaredField(key);
        field.setAccessible(true);
        field.set(audio, value);
    }

    private static void expect(MabiDLS audio, AudioInputStream stream, String pack, int hz) throws IOException {
        var selected = audio.getInstByProgram(PROGRAM);
        check(selected != null && !selected.isMissingPreview(), "No mobile piano");
        check(pack.equals(selected.getInstrument().getSoundbank().getName()), "Wrong active soundbank");
        // Do not load an instrument or send a program change after a swap. The editor must do both.
        var channel = audio.getSynthesizer().getChannels()[0];
        channel.allSoundOff();
        stream.readNBytes(44100);
        channel.noteOn(60, 100);
        byte[] data = stream.readNBytes(44100 * 2); // half a second of stereo PCM
        channel.allSoundOff();
        int cycles = 0;
        boolean high = false;
        for (int k = 0; k + 3 < data.length; k += 4) {
            int sample = (short) ((data[k] & 255) | (data[k + 1] << 8));
            if (!high && sample > 40) {
                high = true;
                cycles++;
            } else if (sample < -40) {
                high = false;
            }
        }
        int measured = 2 * cycles;
        check(Math.abs(measured - hz) < hz / 10, "Expected " + hz + " Hz, heard " + measured + " Hz");
    }

    public static void main(String[] args) throws Exception {
        var home = Files.createTempDirectory("eyeotcco-live-dls-");
        System.setProperty("user.home", home.toString());
        System.setProperty("app.path", home.toString());
        System.clearProperty("eyeotcco.spiritSoundbankDirectory");
        var synth = new SoftSynthesizer();
        try (var stream = synth.openStream(new AudioFormat(44100, 16, 2, true, false),
                Map.of("reverb", false, "chorus", false, "large mode", true, "midi channels", MMLScore.MAX_TRACK * 16))) {
            var audio = MabiDLS.getInstance();
            set(audio, "synthesizer", synth);
            set(audio, "channel", synth.getChannels());
            set(audio, "midiChannelProgram", new int[synth.getChannels().length]);
            var score = new MMLScore();
            var track = new MMLTrack().setMML("MML@c,,;");
            track.setProgram(PROGRAM);
            score.addTrack(track);
            String original = track.getOriginalMML();
            var a = bank(home.resolve("A.dls"), PACK_A, 220);
            var b = bank(home.resolve("B.dls"), PACK_B, 550);
            audio.loadingDLSFiles(List.of(a), null);
            audio.loadRequiredInstruments(score);
            audio.updateMidiControl(score);
            expect(audio, stream, PACK_A, 220);
            audio.replaceDlsFiles(List.of(b), score);
            expect(audio, stream, PACK_B, 550);
            File bad = Files.writeString(home.resolve("broken.dls"), "not a DLS bank").toFile();
            try {
                audio.replaceDlsFiles(List.of(a, bad), score);
                throw new AssertionError("A partly corrupt selection was accepted");
            } catch (IOException expected) {
                check(audio.getInstsMap().keySet().equals(java.util.Set.of(b)), "Failed load changed active files");
                expect(audio, stream, PACK_B, 550);
            }
            try {
                audio.replaceDlsFiles(List.of(home.resolve("missing.dls").toFile()), score);
                throw new AssertionError("Missing replacement was accepted");
            } catch (IOException expected) {
                expect(audio, stream, PACK_B, 550);
            }
            audio.replaceDlsFiles(List.of(b, a), score);
            expect(audio, stream, PACK_B, 550);
            audio.replaceDlsFiles(List.of(a, b), score);
            expect(audio, stream, PACK_A, 220);
            audio.replaceDlsFiles(List.of(a), score);
            expect(audio, stream, PACK_A, 220);
            bank(a.toPath(), PACK_A, 880);
            audio.replaceDlsFiles(List.of(a), score);
            expect(audio, stream, PACK_A, 880);
            check(track.getProgram() == PROGRAM && original.equals(track.getOriginalMML()), "Score was changed");
            System.out.println("PASS live DLS swap, invalid file rollback, same-path reload and score preservation");
        } finally {
            synth.close();
            try (var files = Files.walk(home)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
            }
        }
    }
}
