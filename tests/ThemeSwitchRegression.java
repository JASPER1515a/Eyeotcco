package jp.fourthline.mabiicco.ui;

import java.awt.*;
import jp.fourthline.mabiicco.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.Arrays;
import javax.sound.midi.*;
import javax.swing.*;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Standalone desktop regression. Run with a graphics environment and an audio device. */
public final class ThemeSwitchRegression {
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
    static int lafChanges;
    static int treeChanges;
    static void change(ActionDispatcher d,Laf laf) {
        d.doAction((java.util.function.Supplier<Laf>)()->laf,ActionDispatcher.CHANGE_ACTION);
        require(MabiIccoProperties.getInstance().laf.get()==laf, "theme change "+laf);
    }
    static void palette(MainFrame f,boolean save) throws Exception {
        palette(f,save,1);
    }
    static void palette(MainFrame f,boolean save,int preset) throws Exception {
        Throwable[] failure = new Throwable[1];
        var choice=(AbstractButton)named(f.getJMenuBar(),"eyeotcco.palette");
        SwingUtilities.invokeLater(()-> {
            for(Window w:Window.getWindows()) if(w.isShowing() && w instanceof JDialog d && d.getContentPane() instanceof PalettePanel panel) {
                try {
                    var active = VisualStyle.current();
                    for (int i : new int[]{1,2,3,4,5,preset}) {
                        ((AbstractButton)named(panel,"eyeotcco.palette.preset."+i)).doClick(0);
                        require(VisualStyle.current()==active, "a preview changed global colors");
                        require(named(panel, "eyeotcco.palette.preview").getBackground().equals(
                                VisualStyle.PRESETS.get(i).background()), "stale preview");
                    }
                    ((AbstractButton)named(panel,"eyeotcco.palette."+(save?"apply":"cancel"))).doClick(0);
                } catch(Throwable t) { failure[0]=t; d.dispose(); }
                return;
            }
            failure[0]=new AssertionError("No palette");
        });
        choice.doClick(0);
        if(failure[0]!=null)throw new AssertionError(failure[0]);
    }
    static void check(int tracks) throws Exception {
        var a=ActionDispatcher.getInstance(); a.setTestMode(true);
        MainFrame f=new MainFrame(a,a);
        a.setMainFrame(f);
        var seq=f.getMMLSeqView();
        while (seq.getMMLScore().getTrackCount()<tracks) seq.addMMLTrack(null);
        f.setSize(1440,900); f.setLocation(-5000,-5000);
        f.getRootPane().setSize(1440,900); f.getRootPane().doLayout();
        f.getRootPane().addPropertyChangeListener("UI",e->treeChanges++);
        UIManager.addPropertyChangeListener(e->{if(e.getPropertyName().equals("lookAndFeel")){lafChanges++;}});
        regression(f,a);
        f.dispose();
    }
    static void regression(MainFrame f, ActionDispatcher a) throws Exception {
        var prefs = MabiIccoProperties.getInstance();
        var seq = f.getMMLSeqView();
        var doc = seq.getMMLScore();
        var selected = seq.getSelectedTrack();
        var original = VisualStyle.current();
        var expected = VisualStyle.PRESETS.get(1);
        var ui = f.getRootPane().getUI();
        palette(f, false);
        require(lafChanges == 0 && treeChanges == 0 && f.getRootPane().getUI() == ui, "cancel must never leave dark or refresh the editor");
        require(prefs.laf.get()==Laf.DARK && VisualStyle.current().equals(original),"cancel changed settings");
        palette(f, true);
        require(lafChanges == 0 && treeChanges == 0 && prefs.laf.get()==Laf.DARK && !VisualStyle.custom(),"save must preserve dark");
        require(VisualStyle.current().equals(expected) && prefs.whitePalette.get().equals(expected.encode()),"saved palette");
        change(a,Laf.DARK);
        require(lafChanges==0 && treeChanges==0, "reselect should be free");
        for (var theme: new Laf[]{Laf.GRAY,Laf.SYSTEM,Laf.LIGHT,Laf.DARK,Laf.LIGHT}) {
            change(a,theme);
            int l=lafChanges,t=treeChanges;
            palette(f,false);
            palette(f,true);
            require(lafChanges==l && treeChanges==t, "cancel/unchanged save refreshed "+theme);
            require(prefs.laf.get()==theme && VisualStyle.custom()==(theme==Laf.LIGHT),"wrong theme "+theme);
        }
        int l=lafChanges,t=treeChanges;
        palette(f,true,3);
        require(VisualStyle.current().equals(VisualStyle.PRESETS.get(3)) && VisualStyle.custom(),"new palette in light");
        require(lafChanges-l<=1 && treeChanges-t==1,"only one refresh on light apply");
        require(UIManager.getColor("Panel.background").equals(VisualStyle.background()),"light colors not installed");
        require(doc==seq.getMMLScore() && selected==seq.getSelectedTrack(), "must keep document and track");
        change(a,Laf.DARK);
        int before=lafChanges;
        palette(f,false,2);
        require(lafChanges==before && prefs.laf.get()==Laf.DARK, "cancel after switching back");
        require(VisualStyle.current().equals(VisualStyle.PRESETS.get(3)), "cancel leaked colors");
        var tabs = (JTabbedPane)member(seq, "tabbedPane");
        var last = (MMLTrackView)tabs.getSelectedComponent();
        int count = tabs.getTabCount();
        require(count >= 2 && tabs.getSelectedIndex()==count-1, "expected last track active");
        seq.removeMMLTrack();
        require(last.getParent()==null, "retired track must be detached");
        var chooserMethod = ActionDispatcher.class.getDeclaredMethod("openChooser");
        chooserMethod.setAccessible(true);
        require(member(a, "openFileChooser")==null, "chooser created during theme change");
        var chooser = (JFileChooser)chooserMethod.invoke(a);
        require(Arrays.stream(chooser.getChoosableFileFilters()).anyMatch(
            filter -> filter.accept(new java.io.File("score.mmi")) && !filter.accept(new java.io.File("sample.exe"))),
            "missing score filter");
        change(a, Laf.DARK);
        require(chooserMethod.invoke(a)==chooser, "reselect discarded the open dialog");
        change(a, Laf.LIGHT);
        require(member(a, "openFileChooser")==null && ((java.util.Map<?,?>)member(a,"saveChoosers")).isEmpty(),
                "theme must invalidate dialogs without recreating them");
        seq.addMMLTrack(null);
        require(tabs.getSelectedComponent()==last, "track not reused");
        var first = (MMLTrackView)tabs.getComponentAt(0);
        require(first.getComboBox().getBackground().equals(last.getComboBox().getBackground()),"stale instrument selector");
        require(((JPanel)member(last,"mmlTextPanel")).getBackground().equals(UIManager.getColor("Panel.background")),
                "hidden MML panel did not update");
        require(chooserMethod.invoke(a)!=chooser, "old dialog reused across themes");
        var visual = (AbstractButton)named(f.getJMenuBar(),"eyeotcco.visual");
        visual.doClick(0);
        require(!VisualStyle.modern(),"classic layout");
        change(a,Laf.DARK);
        change(a,Laf.SYSTEM);
        change(a,Laf.LIGHT);
        visual.doClick(0);
        require(VisualStyle.modern() && tabs.getTabCount()==count && doc==seq.getMMLScore(),"modern layout");
        require(last.getComboBox().getBorder() instanceof javax.swing.plaf.UIResource, "Windows border leaked to FlatLaf");
        System.out.println("PASS detached track, cached dialogs, classic and modern layouts");
        System.out.println("PASS appearance, cancel, save, reselect, editor continuity");
    }
    public static void main(String[] args) {
        try {
            Path home=Files.createTempDirectory("eyeotcco-appearance-");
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
            SwingUtilities.invokeAndWait(()->{try {check(args.length==0?8:Integer.parseInt(args[0]));}catch(Exception ex){throw new RuntimeException(ex);}});
            SwingUtilities.invokeAndWait(() -> { for (Window w:Window.getWindows()) w.dispose(); });
            try (var paths=Files.walk(home)) {
                for (var path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
            System.exit(0);
        }catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}
