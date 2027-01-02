package jp.fourthline.mabiicco.ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import com.sun.jna.Native;

import jp.fourthline.mmlTools.MMLScore;

/** A transport-only index. The editor and MIDI events remain the source of truth. */
final class PlaybackWindow {
    private static final class Kernel {
        static native int eye_window(IntBuffer data, long len, int old, int now, int[] span, long capacity);
        static boolean load() {
            if (Boolean.getBoolean("eyeotcco.disableBlood") || !System.getProperty("os.name").startsWith("Windows")
                    || !System.getProperty("os.arch").equals("amd64")) return false;
            try {
                Path jar = Path.of(PlaybackWindow.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                Path dll = jar.resolveSibling("eyeperf.dll");
                if (!Files.isRegularFile(dll)) return false;
                Native.register(Kernel.class, dll.toAbsolutePath().toString());
                return true;
            } catch (Exception | LinkageError unavailable) { return false; }
        }
        static final boolean READY = load();
    }

    private IntBuffer data;
    private MMLScore source;
    private boolean enabled = Kernel.READY;
    final int[] span = new int[2];

    void clear() {
        data = null;
        source = null;
    }

    // Build once per playback/edit, never once per frame. A failed or unavailable
    // native index requests a full visible repaint, never a partially lit note.
    private void prepare(MMLScore score) {
        clear();
        source = score;
        long words = 0;
        for (var track : score.getTrackList()) for (var part : track.getMMLEventList())
            words += 1 + 2L * part.getMMLNoteEventList().size();
        if (words == 0 || words > 8_000_000) return;
        IntBuffer packed = ByteBuffer.allocateDirect((int)words * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        for (var track : score.getTrackList()) for (var part : track.getMMLEventList()) {
            var notes = part.getMMLNoteEventList();
            packed.put(notes.size());
            int last = Integer.MIN_VALUE;
            for (var note : notes) {
                if (note.getTickOffset() < last) return;
                last = note.getEndTick();
                packed.put(note.getTickOffset()).put(last);
            }
        }
        if (!packed.hasRemaining()) data = packed.flip();
    }

    boolean damage(MMLScore score, int old, int now) {
        if (!enabled || old < 0 || now < 0) return false;
        try {
            if (source != score) prepare(score);
            return data != null && Kernel.eye_window(data, data.remaining(), old, now, span, 2) == 1
                && span[0] <= Math.min(old, now) && span[1] >= Math.max(old, now);
        } catch (RuntimeException | LinkageError failure) {
            clear();
            enabled = false;
            return false;
        }
    }
}
