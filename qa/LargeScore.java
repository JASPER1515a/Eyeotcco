package jp.fourthline.mabiicco.ui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;
import javax.sound.midi.Sequencer;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import jp.fourthline.mabiicco.Laf;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mabiicco.ui.KeyboardView;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;


/** Headless transport benchmark; compare the same frame sequence on the base and candidate jars. */
public final class LargeScore {
    static long tick;
    static boolean running = true;
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        return null;
    }

    static void test(boolean optimized, boolean scroll) throws Exception {
        var modern = jp.fourthline.mabiicco.VisualStyle.class.getDeclaredMethod("setModern",boolean.class);
        modern.setAccessible(true);
        modern.invoke(null,true);
        var prefs = MabiIccoProperties.getInstance();
        prefs.viewRange.set(false); prefs.instAttr.set(false); prefs.showAllVelocity.set(true);
        var score = new MMLScore();
        int tracks=12, perPart=10000;
        for(int t=0;t<tracks;t++) {
            var tr = new MMLTrack().setMML("c","e","g","");
            score.addTrack(tr);
            for (int part=0;part<3;part++) {
                var notes = tr.getMMLEventAtIndex(part).getMMLNoteEventList();
                notes.clear();
                for(int i=0;i<perPart;i++) {
                    int pitch=44+part*12+(t+i)%12;
                    var n = new jp.fourthline.mmlTools.MMLNoteEvent(pitch,24,i*24,5+i%10);
                    if(i%53==0) n.setTieToNext(true);
                    notes.add(n);
                }
            }
        }
        var instrument = new InstClass("Piano,N", 0, 0, null);
        MabiDLS.getInstance().getAllInst().add(instrument);
        var sequencer = MabiDLS.class.getDeclaredField("sequencer");
        sequencer.setAccessible(true);
        sequencer.set(MabiDLS.getInstance(), Proxy.newProxyInstance(Sequencer.class.getClassLoader(),
                new Class<?>[]{Sequencer.class}, (proxy, method, arguments) -> switch(method.getName()) { case "isRunning" -> running; case "getTickPosition" -> tick; default -> defaultValue(method.getReturnType()); }));
        IMMLManager manager = (IMMLManager)Proxy.newProxyInstance(IMMLManager.class.getClassLoader(),
                new Class<?>[]{IMMLManager.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "getMMLScore" -> score;
                    case "getActiveTrack" -> score.getTrack(0);
                    case "getActiveMMLPart" -> score.getTrack(0).getMMLEventAtIndex(0);
                    default -> defaultValue(method.getReturnType());
                });
        var roll = new PianoRollView();
        roll.setNoteHeight(PianoRollView.NoteHeight.H14);
        var viewport = new JViewport();
        viewport.setSize(1100, 630);
        viewport.setExtentSize(new Dimension(1100, 630));
        viewport.setView(roll);
        roll.setViewportAndParent(viewport, manager);
        roll.setRelativeInst(instrument);
        roll.setWideScale(.8);
        roll.setSize(Math.max(1100, roll.getPreferredSize().width), roll.getTotalHeight());

        int x0=roll.convertTicktoX(220800);
        int y0=roll.convertNote2Y(84);
        viewport.setViewPosition(new Point(x0,y0));
        var frame = new BufferedImage(1100,630,BufferedImage.TYPE_INT_RGB);
        var full = new BufferedImage(1100,630,BufferedImage.TYPE_INT_RGB);
        PlaybackWindow window = optimized ? new PlaybackWindow() : null;
        long[] samples = new long[140];
        int previous = -1;
        var crc = new java.util.zip.CRC32();
        for(int i=-32;i<samples.length;i++) {
            tick = 220810 + Math.floorMod(i*5,820);
            if (scroll) {
                x0=roll.convertTicktoX(tick)-220;
                viewport.setViewPosition(new Point(x0,y0));
            }
            long start = System.nanoTime();
            roll.updateRunningSequencePosition();
            var g = frame.createGraphics();
            g.translate(-x0,-y0);
            g.setClip(x0,y0,1100,630);
            if (optimized && !scroll && previous>=0) {
                if (!window.damage(score,previous,(int)tick)) throw new AssertionError("Blood index unavailable");
                int left=roll.convertTicktoX(window.span[0])-5;
                g.clipRect(left,y0,roll.convertTicktoX(window.span[1])+6-left,630);
            }
            roll.paint(g);
            g.dispose();
            if(i>=0) samples[i]=System.nanoTime()-start;
            previous=(int)tick;
            if (i%11==0 || i==1) {
                var ref = full.createGraphics();
                ref.translate(-x0,-y0);
                ref.setClip(x0,y0,1100,630);
                roll.paint(ref);
                ref.dispose();
                for(int y=0;y<630;y++) for(int x=0;x<1100;x++) {
                    int value=frame.getRGB(x,y);
                    if (value!=full.getRGB(x,y)) throw new AssertionError("stale frame "+i+" x="+x+" y="+y);
                    crc.update(value); crc.update(value>>>8); crc.update(value>>>16);
                }
            }
        }
        Arrays.sort(samples);
        System.out.printf("scroll=%s optimized=%s notes=%d frames=%d median=%.3fms p95=%.3fms over25ms=%d crc=%08x%n",
                scroll,optimized,tracks*perPart*3,samples.length,samples[70]/1e6,samples[132]/1e6,Arrays.stream(samples).filter(v->v>25000000).count(),crc.getValue());
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("user.home",Files.createTempDirectory("eye-roll-").toString());
        SwingUtilities.invokeAndWait(()->{
            try { test(Boolean.parseBoolean(args[0]),args.length > 1 && args[1].equals("scroll")); } catch(Exception ex) { throw new RuntimeException(ex); }
        });
    }
}
