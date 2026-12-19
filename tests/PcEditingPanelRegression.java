package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.List;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Mode controls must filter menus without rewriting existing PC/mobile scores. */
public final class PcEditingPanelRegression {
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    private static Component named(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container nested) { Component found = named(nested, name); if (found != null) return found; }
        }
        return null;
    }
    @SuppressWarnings("unchecked")
    private static List<InstClass> cache(String name) throws Exception {
        var field = MabiDLS.class.getDeclaredField(name); field.setAccessible(true);
        return (List<InstClass>)field.get(MabiDLS.getInstance());
    }
    private static boolean contains(JComboBox<InstClass> box, int program) {
        for (int i = 0; i < box.getItemCount(); i++) if (box.getItemAt(i).getProgram() == program) return true;
        return false;
    }
    private static void layout(Container parent) {
        parent.doLayout(); for (Component child : parent.getComponents()) if (child instanceof Container nested) layout(nested);
    }
    private static void check() throws Exception {
        var dls = MabiDLS.getInstance(); var prefs = MabiIccoProperties.getInstance();
        var mobile = new InstClass("Mobile piano,N", 2, 1045, null);
        var mobileFlute = new InstClass("Mobile flute,N", 2, 1029, null);
        var spirit = new InstClass("Spirit piano,N", 0, 21, null);
        var spiritFlute = new InstClass("Spirit flute,N", 0, 5, null);
        cache("selectedInsts").addAll(List.of(mobile, mobileFlute));
        cache("pcInsts").addAll(List.of(spirit, spiritFlute));
        dls.getAllInst().addAll(List.of(mobile, mobileFlute, spirit, spiritFlute));
        var score = new MMLScore();
        var mobileTrack = new MMLTrack().setMML("MML@cdefg,eg,ce;"); mobileTrack.setProgram(1045); score.addTrack(mobileTrack);
        var pcTrack = new MMLTrack().setMML("MML@edc,ce,g;"); pcTrack.setProgram(21); score.addTrack(pcTrack);
        String mobileMml = mobileTrack.getOriginalMML(), pcMml = pcTrack.getOriginalMML();
        IMMLManager manager = (IMMLManager)Proxy.newProxyInstance(IMMLManager.class.getClassLoader(), new Class<?>[]{IMMLManager.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getMMLScore")) return score;
                    throw new AssertionError("Mode switch must not edit score: " + method.getName());
                });
        var first = MMLTrackView.getInstance(0, e -> {}, manager);
        var second = MMLTrackView.getInstance(1, e -> {}, manager);
        var check = (JCheckBox)named(first, "eyeotcco.trackPanel.pcEditing");
        var other = (JCheckBox)named(second, "eyeotcco.trackPanel.pcEditing");
        require(check != null && check.isEnabled() && !check.isFocusable(), "bottom PC checkbox available without taking Space");
        require(contains(first.getComboBox(), 1045) && !contains(first.getComboBox(), 21), "mobile menu initially");
        require(((InstClass)second.getComboBox().getSelectedItem()).getProgram() == 21, "PC score retains an out-of-mode selection on open");
        check.doClick(0);
        require(prefs.pcMabinogiEditing.get() && other.isSelected(), "mode synchronized across tabs");
        require(contains(first.getComboBox(), 21) && !contains(first.getComboBox(), 1045), "Spirit menu enabled");
        require(((InstClass)first.getComboBox().getSelectedItem()).getProgram() == 1045, "mobile selection preserved outside PC menu");
        require(dls.defaultTrackProgram() == 21, "new PC tracks use Spirit");
        ((JButton)named(first, "eyeotcco.trackPanel.toggle")).doClick(0);
        first.setSize(500, 170); layout(first);
        require(check.isVisible() && check.getWidth() >= check.getPreferredSize().width, "checkbox remains readable in narrow classic layout");
        check.doClick(0);
        require(!prefs.pcMabinogiEditing.get() && !other.isSelected(), "return to mobile mode from classic layout");
        require(contains(first.getComboBox(), 1045) && !contains(first.getComboBox(), 21), "mobile menu restored");
        require(dls.defaultTrackProgram() == 1045, "new mobile tracks use selected pack");
        require(mobileTrack.getProgram() == 1045 && pcTrack.getProgram() == 21, "existing program IDs unchanged");
        require(mobileMml.equals(mobileTrack.getOriginalMML()) && pcMml.equals(pcTrack.getOriginalMML()), "existing MML unchanged");
        require(mobileTrack.getSongProgram() == MMLTrack.NO_CHORUS && pcTrack.getSongProgram() == MMLTrack.NO_CHORUS, "chorus settings unchanged");
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-pc-panel-"); System.setProperty("user.home", home.toString());
        try {
            jp.fourthline.mabiicco.Laf.LIGHT.update();
            SwingUtilities.invokeAndWait(() -> { try { check(); } catch (Exception e) { throw new RuntimeException(e); } });
            System.out.println("PASS bottom PC checkbox, both layouts, synchronized menus, Space-safe focus, existing score preservation and default new-track instrument");
        } finally {
            try (var paths = Files.walk(home)) { for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
        }
    }
}
