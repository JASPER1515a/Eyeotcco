package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import jp.fourthline.mabiicco.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.Arrays;
import javax.sound.midi.*;
import javax.swing.*;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Standalone desktop regression. Run with a graphics environment and an audio device. */
public final class ArrowNavigationRegression {
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        if (type == double.class) return 0d;
        if (type == int.class) return 0;
        return null;
    }
    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> defaultValue(method.getReturnType())));
    }
    private static void setMidi(String name, Object value) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name); field.setAccessible(true); field.set(MabiDLS.getInstance(), value);
    }
    private static Object member(Object owner, String name) throws Exception {
        var field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static Component named(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container nested) { Component found = named(nested, name); if (found != null) return found; }
        }
        return null;
    }
    private static final int UP = KeyEvent.VK_UP, DOWN = KeyEvent.VK_DOWN;
    private static final int LEFT = KeyEvent.VK_LEFT, RIGHT = KeyEvent.VK_RIGHT;

    private static void layout(MMLSeqView seq, int width) {
        var pane=seq.getPanel();
        pane.setSize(width,640);
        pane.doLayout();
    }

    private static void binding(MainFrame frame,int key,String command,String help) {
        var content=(JComponent)frame.getContentPane();
        var stroke=KeyStroke.getKeyStroke(key,0);
        for(int condition:new int[]{JComponent.WHEN_FOCUSED,JComponent.WHEN_IN_FOCUSED_WINDOW}) {
            var actual=content.getInputMap(condition).get(stroke);
            require(command.equals(actual),stroke+" expected "+command+" got "+actual);
        }
        var map=frame.getShortcutMap();
        require(map.get(AppResource.appText("shortcut."+help)).equals(java.util.List.of(stroke)),"help mismatch "+help);
        require(map.values().stream().flatMap(java.util.List::stream).filter(stroke::equals).count()==1,"duplicate "+stroke);
    }
    private static void mappings(MainFrame f,boolean sidebar) {
        var panel=f.getMMLSeqView().getPanel();
        require(Boolean.TRUE.equals(panel.getClientProperty("eyeotcco.sidebarShown"))==sidebar,"unexpected sidebar");
        binding(f,sidebar?DOWN:RIGHT,ActionDispatcher.SWITCH_TRACK_NEXT,"track_next");
        binding(f,sidebar?UP:LEFT,ActionDispatcher.SWITCH_TRACK_PREV,"track_prev");
        binding(f,sidebar?RIGHT:DOWN,ActionDispatcher.SWITCH_MMLPART_NEXT,"part_next");
        binding(f,sidebar?LEFT:UP,ActionDispatcher.SWITCH_MMLPART_PREV,"part_prev");
        var content=(JComponent)f.getContentPane();
        var input=content.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        require(ActionDispatcher.PLAY.equals(input.get(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE,0))),"Space");
        for(int key:new int[]{UP,DOWN}) for(int modifier:new int[]{InputEvent.SHIFT_DOWN_MASK,InputEvent.ALT_DOWN_MASK}) {
            var stroke=KeyStroke.getKeyStroke(key,modifier);
            require(input.get(stroke)==null,"modified arrow intercepted");
            require(f.getShortcutMap().values().stream().anyMatch(v->v.contains(stroke)),"modified command missing");
        }
    }
    private static void press(MainFrame f,int key,int track,int part) {
        var c=(JComponent)f.getContentPane();
        var stroke=KeyStroke.getKeyStroke(key,0);
        var name=c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(stroke);
        Action action=c.getActionMap().get(name);
        var event=new KeyEvent(c,KeyEvent.KEY_PRESSED,System.currentTimeMillis(),0,key,KeyEvent.CHAR_UNDEFINED);
        require(SwingUtilities.notifyAction(action,stroke,event,c,0),"action not dispatched "+stroke);
        var seq=f.getMMLSeqView();
        require(seq.getActiveTrackIndex()==track && seq.getActiveMMLPartIndex()==part,
                stroke+" expected "+track+"/"+part+" got "+seq.getActiveTrackIndex()+"/"+seq.getActiveMMLPartIndex());
    }

    private static void check(int trackCount) throws Exception {
        var prefs=MabiIccoProperties.getInstance();
        var dispatcher=ActionDispatcher.getInstance();
        dispatcher.setTestMode(true);
        MainFrame frame=new MainFrame(dispatcher,dispatcher);
        dispatcher.setMainFrame(frame);
        var seq=frame.getMMLSeqView();
        var panel=seq.getPanel();
        var tabs=(JTabbedPane)member(seq,"tabbedPane");
        layout(seq,1440);
        mappings(frame,true);
        press(frame,DOWN,0,0);
        while(seq.getMMLScore().getTrackCount()<trackCount) seq.addMMLTrack(null);
        tabs.setSelectedIndex(0);
        var score=seq.getMMLScore();
        var original=seq.getRecoveryData();
        press(frame,DOWN,1,0);
        press(frame,UP,0,0);
        press(frame,UP,trackCount-1,0);
        press(frame,DOWN,0,0);
        press(frame,RIGHT,0,1);
        press(frame,RIGHT,0,2);
        press(frame,RIGHT,0,0);
        press(frame,LEFT,0,2);
        press(frame,DOWN,1,0);
        press(frame,UP,0,2);
        press(frame,RIGHT,0,0);
        System.out.println("PASS sidebar arrows, wrapping, disabled song part, part selection per track");
        seq.toggleSidebar();
        mappings(frame,false);
        press(frame,RIGHT,1,0);
        press(frame,DOWN,1,1);
        press(frame,UP,1,0);
        press(frame,LEFT,0,0);
        seq.toggleSidebar();
        mappings(frame,true);
        for(int i=0;i<6;i++) {
            layout(seq,1079);mappings(frame,false);
            layout(seq,1080);mappings(frame,true);
        }
        layout(seq,1440);
        for(var theme:new Laf[]{Laf.LIGHT,Laf.GRAY,Laf.SYSTEM,Laf.DARK}) {
            dispatcher.doAction((java.util.function.Supplier<Laf>)()->theme,ActionDispatcher.CHANGE_ACTION);
            layout(seq,1440);
            mappings(frame,theme!=Laf.SYSTEM);
        }
        var visual=(AbstractButton)named(frame.getJMenuBar(),"eyeotcco.visual");
        visual.doClick(0);layout(seq,1440);mappings(frame,false);
        visual.doClick(0);layout(seq,1440);mappings(frame,true);
        require(seq.getMMLScore()==score && java.util.Objects.equals(seq.getRecoveryData(),original),"score changed");
        System.out.println("PASS hidden sidebar, 1079/1080 resize, layout and theme changes, shortcut help, modifiers, Space and score");
        frame.dispose();
    }
    public static void main(String[] args) {
        try {
            Path home=Files.createTempDirectory("eyeotcco-arrows-");
            System.setProperty("user.home",home.toString());
            var prefs=MabiIccoProperties.getInstance();
            prefs.newVisual.set(true);
            prefs.whitePalette.set("");
            prefs.laf.set(Laf.DARK); Laf.DARK.update();
            setMidi("sequencer",stub(Sequencer.class));
            MidiChannel[] channels=new MidiChannel[MMLScore.MAX_TRACK*8]; Arrays.fill(channels,stub(MidiChannel.class));
            setMidi("channel",channels);setMidi("midiChannelProgram",new int[channels.length]);setMidi("allLoaded",true);
            setMidi("synthesizer",MidiSystem.getSynthesizer());
            setMidi("wavout",new WavoutDataLine());
            MabiDLS.getInstance().getAllInst().add(new InstClass("Piano,N",0,0,null));
            var a=ActionDispatcher.getInstance(); a.initialize();
            SwingUtilities.invokeAndWait(()->{try {check(args.length==0?3:Integer.parseInt(args[0]));}catch(Exception ex){throw new RuntimeException(ex);}});
            SwingUtilities.invokeAndWait(() -> { for (Window w:Window.getWindows()) w.dispose(); });
            try (var paths=Files.walk(home)) {
                for (var path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
            System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
