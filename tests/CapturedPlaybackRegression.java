import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javax.sound.midi.*;
import javax.sound.sampled.*;
import com.sun.media.sound.SoftSynthesizer;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Use the editor's real DLS loader, score sequence, extended receiver and Java audio synth. */
public final class CapturedPlaybackRegression {
    static final MabiDLS editor = MabiDLS.getInstance();
    static final int parts = MMLScore.MAX_TRACK * 4;
    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void set(String name, Object value) throws Exception {
        Field field = MabiDLS.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(editor, value);
    }
    static MMLScore score(int from, int to, int volume, int duration, int tempo, boolean chain) {
        MMLTrack track = new MMLTrack();
        track.setProgram(1029); track.setSongProgram(-1); track.setVolume(100); track.setPanpot(64);
        var part = track.getMMLEventAtIndex(0);
        MMLNoteEvent a = new MMLNoteEvent(from, duration, 0, volume);
        MMLNoteEvent b = new MMLNoteEvent(to, duration, duration, volume);
        a.setTieToNext(true); b.setTieToNext(chain);
        part.addMMLNoteEvent(a); part.addMMLNoteEvent(b);
        if (chain) part.addMMLNoteEvent(new MMLNoteEvent(from, duration, duration * 2, volume));
        MMLScore score = new MMLScore();
        score.addTrack(track);
        score.getTempoEventList().add(new MMLTempoEvent(tempo, 0));
        return score;
    }
    static List<MidiEvent> events(MMLScore score, long seek) throws Exception {
        var events = new ArrayList<MidiEvent>();
        for (var track : editor.createSequenceOnSepChannel(score, seek).getTracks())
            for (int i = 0; i < track.size(); i++)
                if (track.get(i).getMessage() instanceof ShortMessage) events.add(track.get(i));
        events.sort(Comparator.comparingLong(MidiEvent::getTick));
        return events;
    }
    static int capturedNotes(MMLScore score, long seek) throws Exception {
        int count = 0;
        for (var event : events(score, seek)) {
            var note = (ShortMessage) event.getMessage();
            if (note.getCommand() == ShortMessage.NOTE_ON && note.getChannel() >= 2 * parts) count++;
        }
        return count;
    }
    static void checkMissingRecording() throws Exception {
        MMLScore score = new MMLScore();
        var track = new MMLTrack().setMML("MML@v15c&v1de,,;");
        track.setProgram(2); // legacy PC mandolin, distinct from mobile program 1026
        track.setSongProgram(100); // chorus previously selected in the score
        score.addTrack(track);
        String mml = track.getOriginalMML();
        require(editor.defaultTrackProgram() == 1024, "new blank track selects recorded mobile lute");
        var missing = editor.getInstByProgram(2);
        require(missing.isMissingPreview() && missing.getProgram() == 2, "legacy mandolin identity");
        require(editor.getInstByProgram(5).isMissingPreview(), "PC flute must not silently select mobile flute");
        editor.loadRequiredInstruments(score);
        editor.updateMidiControl(score);
        require(events(score, 0).isEmpty(), "missing recording emitted audio events");
        // Updating the real track selector used to replace unsupported programs with the first preset.
        var managerType = jp.fourthline.mabiicco.ui.IMMLManager.class;
        var manager = (jp.fourthline.mabiicco.ui.IMMLManager) java.lang.reflect.Proxy.newProxyInstance(
                managerType.getClassLoader(), new Class<?>[]{managerType}, (proxy, method, args) -> {
                    if (method.getName().equals("getMMLScore")) return score;
                    throw new AssertionError("unexpected manager call " + method.getName());
                });
        javax.swing.SwingUtilities.invokeAndWait(() ->
                jp.fourthline.mabiicco.ui.MMLTrackView.getInstance(0, event -> {}, manager).updateTrack());
        require(track.getProgram() == 2 && track.getSongProgram() == 100, "selector rewrote a saved program");
        require(track.getOriginalMML().equals(mml), "selector rewrote MML");
        boolean exported = false;
        for (var part : editor.createSequenceForMidi(score).getTracks()) {
            for (int i = 0; i < part.size(); i++) {
                if (part.get(i).getMessage() instanceof ShortMessage m && m.getCommand() == ShortMessage.NOTE_ON)
                    exported = true;
            }
        }
        require(exported, "unrecorded instrument lost score notes during MIDI export");
    }
    static void checkPackPrograms() throws Exception {
        int[] melodies = GameInstrumentBoundaries.mappedMobilePrograms();
        require(melodies.length == 13, "expected thirteen pitched instruments");
        require(editor.getAllInst().size() == melodies.length + 2, "expected fifteen distinct playable programs");
        for (int raw : new int[]{0, 2, 5, 6, 21, 22, 24, 29, 40, 41, 42, 43, 66, 68, 77}) {
            int program = 1024 + raw;
            var inst = editor.getInstByProgram(program);
            require(!inst.isMissingPreview() && inst.getProgram() == program, "missing exact program " + raw);
            require(inst.getInstrument().getPatch().getProgram() == raw &&
                    "Eopneunbyeol Playback Sound Pack".equals(inst.getInstrument().getSoundbank().getName()),
                    "wrong source for " + raw);
            require(editor.getInstByProgram(raw).isMissingPreview(), "cross-bank alias " + raw);
            if (raw == 66 || raw == 68) {
                require(inst.getType() == InstType.PERCUSSION_MOBILE && !TiePreview.supportsPitchConnection(inst),
                        "detached percussion " + raw);
                continue;
            }
            require(TiePreview.supportsPitchConnection(inst), "pitched slur capability " + raw);
            for (int first : new int[]{1, 15}) {
                MMLScore slur = score(48, 49, first, 96, 120, true);
                slur.getTrackList().get(0).setProgram(program);
                var notes = slur.getTrackList().get(0).getMMLEventAtIndex(0).getMMLNoteEventList();
                editor.loadRequiredInstruments(slur);
                var flat = events(slur, 0);
                notes.get(1).setVelocity(first == 1 ? 15 : 1);
                notes.get(2).setVelocity(0);
                var changed = events(slur, 0);
                require(changed.size() == flat.size(), "volume changed event count for " + raw);
                int attacks = 0, releases = 0;
                for (int i = 0; i < changed.size(); i++) {
                    var actual = (ShortMessage) changed.get(i).getMessage();
                    var baseline = (ShortMessage) flat.get(i).getMessage();
                    require(changed.get(i).getTick() == flat.get(i).getTick() &&
                            actual.getChannel() == baseline.getChannel() &&
                            java.util.Arrays.equals(actual.getMessage(), baseline.getMessage()),
                            "volume changed a slurred sample for " + raw);
                    if (actual.getCommand() == ShortMessage.NOTE_ON) {
                        require(actual.getChannel() == parts && actual.getData1() == 60, "anchor " + raw);
                        attacks++;
                    }
                    if (actual.getCommand() == ShortMessage.NOTE_OFF) releases++;
                }
                require(attacks == 1 && releases == 1, "one continuous sample " + raw);
            }
        }
    }
    static void checkFallbackPitch(int program, int fromMidi, int toMidi, int semitones) throws Exception {
        // Sixteenths use the continuous first-sample route; exact recordings are eighths.
        var score = score(fromMidi-12, toMidi-12, 10, 24, 120, false);
        score.getTrackList().get(0).setProgram(program);
        editor.loadRequiredInstruments(score);
        var changes = events(score, 0);
        int range = -1;
        for (var change : changes) {
            var message = (ShortMessage) change.getMessage();
            if (message.getCommand() == ShortMessage.CONTROL_CHANGE && message.getData1() == 6)
                range = message.getData2();
            if (message.getCommand() == ShortMessage.PITCH_BEND && change.getTick() == 24) {
                int bend = message.getData1() + (message.getData2() << 7);
                require(range > 0 && bend == TiePreview.pitchBendValue(semitones, range),
                        "recorded fallback " + program + " " + fromMidi + " -> " + toMidi + " expected " + semitones);
                return;
            }
        }
        throw new AssertionError("missing fallback bend for " + fromMidi + " -> " + toMidi);
    }
    static void render(Path wav, SoftSynthesizer synth, AudioInputStream audio, MMLScore score, boolean captured) throws Exception {
        editor.updateMidiControl(score);
        ArrayList<Integer> onChannels = new ArrayList<>();
        try (Receiver receiver = new ExtendMessage.ExtendReceiver(synth.getReceiver(), parts * 4)) {
            long base = synth.getMicrosecondPosition();
            for (var event : events(score, 0)) {
                ShortMessage message = (ShortMessage) event.getMessage();
                if (message.getCommand() == ShortMessage.NOTE_ON) onChannels.add(message.getChannel());
                receiver.send(message, base + Math.round(event.getTick() * 500000.0 / 96));
            }
            require(onChannels.size() == 1 && ((onChannels.get(0) >= parts * 2) == captured), wav + ": attack routing " + onChannels);
            long frames = (long) (audio.getFormat().getSampleRate());
            try (var out = Files.newOutputStream(wav)) {
                AudioSystem.write(new AudioInputStream(audio, audio.getFormat(), frames), AudioFileFormat.Type.WAVE, out);
            }
        }
    }
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[1]);
        Files.createDirectories(output);
        File bank = new File(args[0]).getAbsoluteFile();
        System.setProperty("eyeotcco.bundledSoundbank", bank.getPath());
        var settings = MabiIccoProperties.getInstance();
        require(!settings.useDefaultSoundBank.get(), "fresh install selected the built-in GM bank");
        require(settings.getDlsFile().equals(List.of(bank)), "fresh install did not select the packaged DLS");
        settings.setDlsFile(List.of(bank));
        require(settings.getDlsFile().equals(List.of(bank)), "saved selection cannot resolve the packaged DLS");
        SoftSynthesizer synth = new SoftSynthesizer();
        var format = new AudioFormat(48000f, 16, 2, true, false);
        Map<String, Object> options = Map.of("midi channels", parts * 4, "max polyphony", 256);
        try (var stream = synth.openStream(format, options)) {
            set("synthesizer", synth);
            var init = MabiDLS.class.getDeclaredMethod("initializeSynthesizer");
            init.setAccessible(true); init.invoke(editor);
            editor.loadingDLSFiles(settings.getDlsFile(), null);
            checkPackPrograms();
            checkMissingRecording();
            MMLScore reference = score(62, 63, 10, 48, 120, false);
            editor.loadRequiredInstruments(reference);
            for (int from=12; from<107; from++) {
                require(capturedNotes(score(from, from+1, 10, 48, 120, false), 0) == 1, "up " + from);
                require(capturedNotes(score(from+1, from, 10, 48, 120, false), 0) == 1, "down " + from);
            }
            require(capturedNotes(score(62, 63, 9, 48, 120, false), 0) == 0, "unmeasured volume");
            for (int edge : new int[]{28,40,60,75,87,101,113}) {
                checkFallbackPitch(1029, edge-1, edge, -11);
                checkFallbackPitch(1029, edge, edge-1, 11);
            }
            checkFallbackPitch(1029, 72, 73, 1);
            checkFallbackPitch(1029, 73, 76, -9);
            checkFallbackPitch(1045, 63, 64, -11);
            checkFallbackPitch(1045, 64, 63, 11);
            checkFallbackPitch(1045, 62, 63, 1);
            for (int joinedVolume : new int[] {0, 1, 15}) {
                MMLScore joined = score(62, 63, 10, 48, 120, false);
                joined.getTrackList().get(0).getMMLEventAtIndex(0).getMMLNoteEventList().get(1).setVelocity(joinedVolume);
                require(capturedNotes(joined, 0) == 1, "joined volume must keep the recorded route");
            }
            require(capturedNotes(score(62, 63, 10, 96, 120, false), 0) == 0, "unmeasured duration");
            require(capturedNotes(score(62, 63, 10, 48, 110, false), 0) == 0, "unmeasured tempo");
            require(capturedNotes(score(62, 64, 10, 48, 120, false), 0) == 0, "unmeasured interval");
            require(capturedNotes(score(62, 63, 10, 48, 120, true), 0) == 0, "interior of chain");
            require(capturedNotes(reference, 48) == 0, "seek within pair");
            MMLScore tempoChange = score(62, 63, 10, 48, 120, false);
            tempoChange.getTempoEventList().add(new MMLTempoEvent(135, 60));
            require(capturedNotes(tempoChange, 0) == 0, "tempo change inside target");
            for (int[] pair : new int[][] {{62,63},{63,62},{74,75},{75,74}}) {
                MMLScore test = score(pair[0], pair[1], 10, 48, 120, false);
                render(output.resolve("editor-" + (pair[0]+12) + "-" + (pair[1]+12) + ".wav"), synth, stream, test, true);
            }
            if (args.length > 2 && args[2].equals("piano")) {
                for (int[] pair : new int[][] {{51,52},{52,51}}) {
                    MMLScore piano = score(pair[0], pair[1], 10, 48, 120, false);
                    piano.getTrackList().get(0).setProgram(1045);
                    editor.loadRequiredInstruments(piano);
                    require(capturedNotes(piano, 0) == 1, "piano " + pair[0]);
                    render(output.resolve("editor-piano-" + (pair[0]+12) + "-" + (pair[1]+12) + ".wav"), synth, stream, piano, true);
                }
            }
            var captures = MabiDLS.class.getDeclaredField("recordedSlurs");
            captures.setAccessible(true);
            ((Map<?, ?>) captures.get(editor)).clear();
            render(output.resolve("editor-model-74-75.wav"), synth, stream, reference, false);
            System.out.println("PASS packaged DLS, directional routes, duration, tempo, volume, interval, chain, seek, single attacks and audio rendering");
        } finally { synth.close(); }
    }
}
