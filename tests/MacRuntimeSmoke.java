import com.sun.media.sound.AudioSynthesizer;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Map;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Patch;
import javax.sound.midi.Soundbank;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import jp.fourthline.mmlTools.core.MMLTickTable;

/** Exercise the distributed editor classpath and synth without an audio device. */
public final class MacRuntimeSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--output-device")) {
            var format = new AudioFormat(44100, 16, 2, true, false);
            try (var line = AudioSystem.getSourceDataLine(format)) {
                line.open(format);
                line.start();
                line.write(new byte[2048], 0, 2048);
                System.out.println(line.getLineInfo());
            }
            return;
        }
        Class.forName("jp.fourthline.mabiicco.tie.TieLauncher");
        Class.forName("jp.fourthline.mabiicco.MabiIcco");
        Class.forName("com.formdev.flatlaf.FlatLightLaf");
        Class.forName("org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream");
        if (!MMLTickTable.getInstance().verify()) throw new AssertionError("Missing editor tick table");
        if (args.length == 0) {
            render(null, 0, null);
            return;
        }
        if (args.length != 2) throw new IllegalArgumentException("Expected a DLS file and evidence directory");
        Soundbank bank = MidiSystem.getSoundbank(Path.of(args[0]).toFile());
        if (!"Eopneunbyeol Playback Sound Pack".equals(bank.getName())) throw new AssertionError(bank.getName());
        Path evidence = Path.of(args[1]);
        for (int program : new int[] {0, 2, 5, 6, 21, 22, 24, 29, 40, 41, 42, 43, 66, 68, 77}) {
            String filename = switch (program) {
                case 5 -> "flute.wav";
                case 21 -> "piano.wav";
                default -> "program-" + program + ".wav";
            };
            render(bank, program, evidence.resolve(filename));
        }
    }

    private static void render(Soundbank bank, int program, Path output) throws Exception {
        var format = new AudioFormat(44100, 16, 2, true, false);
        try (var synth = (AudioSynthesizer) MidiSystem.getSynthesizer();
             var audio = synth.openStream(format, Map.of("load default soundbank", bank == null))) {
            if (bank != null) {
                var patch = bank.getInstrument(new Patch(0, program));
                if (patch == null || !synth.loadInstrument(patch)) throw new AssertionError("Missing preset " + program);
            }
            var channel = synth.getChannels()[0];
            channel.programChange(0, program);
            // The mobile percussion presets use virtual keys 60–63 for their four recorded hits.
            channel.noteOn(program == 66 || program == 68 ? 60 : 72, 100);
            byte[] pcm = audio.readNBytes(44100 * format.getFrameSize());
            var samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            int peak = 0;
            while (samples.hasRemaining()) peak = Math.max(peak, Math.abs((int) samples.get()));
            if (peak <= 256) throw new AssertionError("Silent preset " + program + " (peak " + peak + ")");
            if (output != null) {
                try (var wav = new AudioInputStream(new ByteArrayInputStream(pcm), format, pcm.length / format.getFrameSize())) {
                    AudioSystem.write(wav, AudioFileFormat.Type.WAVE, output.toFile());
                }
            }
            System.out.println("Preset " + program + ": peak " + peak);
        }
    }
}
