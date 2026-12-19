package jp.fourthline.mabiicco.ui;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.swing.*;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.*;
import jp.fourthline.mmlTools.*;

/** Exercises the real shared track selector, reversible layouts, and persisted size controls. */
public final class CompactTrackPanelRegression {
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static Component named(Container parent, String name) {
        for (Component component : parent.getComponents()) {
            if (name.equals(component.getName())) return component;
            if (component instanceof Container child) { Component found = named(child, name); if (found != null) return found; }
        }
        return null;
    }
    private static void layout(Container container) {
        container.doLayout();
        for (Component component : container.getComponents()) if (component instanceof Container child) layout(child);
    }
    private static void draw(MMLTrackView view, Path file) throws Exception {
        view.setSize(1200, view.getPreferredSize().height); layout(view);
        var image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics(); view.paint(graphics); graphics.dispose();
        ImageIO.write(image, "png", file.toFile());
    }
    public static void main(String[] args) throws Exception {
        Path home = Files.createTempDirectory("eyeotcco-compact-ui-");
        System.setProperty("user.home", home.toString());
        if (Boolean.getBoolean("eyeotcco.test.flatlaf")) com.formdev.flatlaf.FlatLightLaf.setup();
        if (System.getProperty("eyeotcco.test.theme") != null) jp.fourthline.mabiicco.Laf.valueOf(System.getProperty("eyeotcco.test.theme")).update();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try { check(args.length > 0 ? Path.of(args[0]) : null); }
                catch (Exception e) { throw new RuntimeException(e); }
            });
            Properties saved = new Properties();
            try (var input = Files.newInputStream(home.resolve(".mabiicco.config"))) { saved.load(input); }
            require("true".equals(saved.getProperty("ui.track_panel.compact")), "compact mode persisted");
            require("200".equals(saved.getProperty("ui.track_panel.card_width")), "width persisted");
            require("80".equals(saved.getProperty("ui.track_panel.card_height")), "height persisted");
            require("125".equals(saved.getProperty("ui.track_panel.scale")), "scale persisted");
        } finally {
            try (var paths = Files.walk(home)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("PASS compact track panel: selection, instrument switching, legacy restore, narrow scrolling, scaling and persistence");
    }
    private static void check(Path images) throws Exception {
        var prefs = MabiIccoProperties.getInstance();
        require(prefs.compactTrackPanel.get(), "compact default");
        var normal = new InstClass("Piano,N", 0, 0, null);
        var percussion = new InstClass("Drum,P", 0, 1, null);
        MabiDLS.getInstance().getAllInst().add(normal);
        MabiDLS.getInstance().getAllInst().add(percussion);
        var score = new MMLScore(); var track = new MMLTrack().setMML("MML@cdefg,eg,ce;");
        score.addTrack(track);
        var callbacks = new AtomicInteger();
        IMMLManager manager = (IMMLManager)Proxy.newProxyInstance(IMMLManager.class.getClassLoader(), new Class<?>[]{IMMLManager.class},
                (proxy, method, values) -> switch (method.getName()) {
                    case "getMMLScore" -> score;
                    case "updateActiveTrackProgram" -> { track.setProgram((Integer)values[1]); track.setSongProgram((Integer)values[2]); yield null; }
                    default -> throw new AssertionError("unexpected manager method " + method.getName());
                });
        var view = MMLTrackView.getInstance(0, event -> callbacks.incrementAndGet(), manager);
        var melody = (PartSummaryCard)named(view, "eyeotcco.part.0");
        var chord = (PartSummaryCard)named(view, "eyeotcco.part.1");
        require(melody != null && chord != null, "compact cards present");
        require(!named(view, "eyeotcco.part.3").isVisible(), "unused song hidden");
        melody.doClick(0); require(melody.isSelected(), "repeated click retains selected card");
        chord.doClick(0); require(view.getSelectedMMLPartIndex() == 1 && chord.isSelected(), "card selects real part");
        require(callbacks.get() == 2, "selection listeners preserved");
        view.switchMMLPart(true); require(view.getSelectedMMLPartIndex() == 2 && !chord.isSelected(), "keyboard part switch sync");
        view.getComboBox().setSelectedItem(percussion);
        require(!chord.isEnabled() && view.getSelectedMMLPartIndex() == 0, "instrument limits keep valid selection");
        view.getComboBox().setSelectedItem(normal); require(chord.isEnabled(), "normal instrument restores parts");
        String original = track.getOriginalMML();
        int compactHeight = view.getPreferredSize().height;
        melody.count(2399); chord.count(2401);
        ((PartSummaryCard)named(view, "eyeotcco.part.2")).count(0);
        require(chord.countText().contains("2,401"), "overflow exact count");
        if (images != null) { Files.createDirectories(images); draw(view, images.resolve("compact-panel.png")); }
        prefs.compactTrackPanel.set(false); MMLTrackView.refreshLayoutPreferences();
        int legacyHeight = view.getPreferredSize().height;
        require(compactHeight <= legacyHeight * 0.80, "compact height " + compactHeight + " vs legacy " + legacyHeight);
        Dimension originalCombo = view.getComboBox().getPreferredSize();
        require(originalCombo.equals(new Dimension(200, 20)), "legacy instrument width restored");
        var returnButton = (JButton)named(view, "eyeotcco.trackPanel.toggle");
        require(returnButton != null && returnButton.isVisible(), "legacy has a visible compact return button");
        if (images != null) draw(view, images.resolve("legacy-panel.png"));
        returnButton.doClick(0);
        require(prefs.compactTrackPanel.get() && named(view, "eyeotcco.part.0") != null, "legacy return button restores compact view");
        int wideHeight = view.getPreferredSize().height;
        view.setSize(420, wideHeight); layout(view);
        var scroll = (JScrollPane)named(view, "eyeotcco.trackPanel.scroll");
        require(scroll.getHorizontalScrollBar().isVisible(), "narrow window scrolls horizontally");
        require(!scroll.getVerticalScrollBar().isVisible(), "narrow window avoids vertical expansion");
        require(view.getPreferredSize().height == wideHeight, "narrow layout keeps panel height");
        Rectangle melodyBounds = SwingUtilities.convertRectangle(melody.getParent(), melody.getBounds(), scroll.getViewport());
        require(melodyBounds.y >= 0 && melodyBounds.y + melodyBounds.height <= scroll.getViewport().getHeight(), "scrollbar must not clip card bottom");
        Rectangle toggleBounds = SwingUtilities.convertRectangle(returnButton.getParent(), returnButton.getBounds(), view);
        require(toggleBounds.x >= scroll.getX() + scroll.getWidth() && toggleBounds.x + toggleBounds.width <= view.getWidth(), "mode switch stays visible at far right outside narrow scroll");
        returnButton.doClick(0); require(!prefs.compactTrackPanel.get(), "compact button restores legacy");
        require(named(view, "eyeotcco.trackPanel.toggle").isVisible(), "toggle visible in legacy");
        returnButton.doClick(0); require(prefs.compactTrackPanel.get(), "legacy toggle returns again");
        view.setVisibleMMLTextPanel(false); require(view.getPreferredSize().height < wideHeight, "edit mode hides cards");
        view.setVisibleMMLTextPanel(true);
        for (int scale : new int[]{75, 100, 150}) {
            prefs.trackCardWidth.set(110); prefs.trackPanelScale.set(scale); MMLTrackView.refreshLayoutPreferences();
            view.setSize(420, view.getPreferredSize().height); layout(view);
            Rectangle cardBounds = SwingUtilities.convertRectangle(melody.getParent(), melody.getBounds(), scroll.getViewport());
            require(cardBounds.y + cardBounds.height <= scroll.getViewport().getHeight(), "card clipped at scale " + scale);
            require(melody.getPreferredSize().width == Math.round(110 * scale / 100f), "width at scale " + scale);
        }
        prefs.trackCardWidth.set(200); prefs.trackCardHeight.set(80); prefs.trackPanelScale.set(125);
        MMLTrackView.refreshLayoutPreferences();
        require(melody.getPreferredSize().equals(new Dimension(250, 100)), "width and height scale");
        prefs.compactTrackPanel.set(false); MMLTrackView.refreshLayoutPreferences();
        require(view.getComboBox().getPreferredSize().equals(originalCombo), "legacy unaffected by compact scale");
        prefs.compactTrackPanel.set(true); MMLTrackView.refreshLayoutPreferences();
        require(track.getOriginalMML().equals(original), "layout preserved score");
        require(prefs.topUiScale.get() == TopUiScale.P100, "track sizing independent of toolbar");
        System.out.println("Panel logical heights: compact=" + compactHeight + ", legacy=" + legacyHeight);
    }
}
