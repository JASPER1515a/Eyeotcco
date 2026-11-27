package jp.fourthline.mabiicco.tie;

import java.awt.Component;
import java.awt.Frame;
import java.awt.Window;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.ButtonGroup;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mabiicco.midi.InstClass;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mabiicco.midi.TiePreview;
import jp.fourthline.mabiicco.ui.MainFrame;

/** Small preview menu; it never writes a score or changes MML optimization. */
public final class TiePreviewMenu {
    static final String MENU_KEY = "mabiicco.tie.preview.menu";
    static final String OPTION_KEY = "mabiicco.tie.preview.enabled";
    private TiePreviewMenu() {}

    private static Path settingsPath() {
        return Path.of(System.getProperty("user.home"), ".mabiicco-tie-preview.properties");
    }

    public static void loadSettings() {
        TieBoundarySettings.loadSettings();
        Properties settings = new Properties();
        Path file = settingsPath();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) { settings.load(in); }
            catch (IOException e) { System.err.println("Tie preview settings: " + e.getMessage()); }
        }
        TiePreview.setEnabled(!"false".equalsIgnoreCase(settings.getProperty("enabled")));
    }

    private static void saveSettings() throws IOException {
        Properties settings = new Properties();
        settings.setProperty("enabled", Boolean.toString(TiePreview.isEnabled()));
        Path file = settingsPath();
        Files.createDirectories(file.getParent());
        try (OutputStream out = Files.newOutputStream(file)) {
            settings.store(out, "MabiIcco Tie preview preference");
        }
    }

    static JCheckBoxMenuItem installMenu(JMenuBar bar, Window parent, BooleanSupplier running) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        if (bar == null) return null;
        for (Component component : bar.getComponents()) {
            if (component instanceof JMenu existing && Boolean.TRUE.equals(existing.getClientProperty(MENU_KEY))) {
                for (Component child : existing.getMenuComponents()) {
                    if (child instanceof JCheckBoxMenuItem option && Boolean.TRUE.equals(option.getClientProperty(OPTION_KEY))) {
                        option.setEnabled(!running.getAsBoolean());
                        option.setSelected(TiePreview.isEnabled());
                        return option;
                    }
                }
            }
        }
        JMenu menu = new JMenu("이음줄");
        menu.putClientProperty(MENU_KEY, Boolean.TRUE);
        JCheckBoxMenuItem option = new JCheckBoxMenuItem("연결음 미리듣기", TiePreview.isEnabled());
        option.putClientProperty(OPTION_KEY, Boolean.TRUE);
        option.setToolTipText("& 연결은 처음 음의 울림을 유지합니다. 같은 샘플의 기준 음높이 변화는 보정하며, 게임 재생을 완전히 재현하는 기능은 아닙니다.");
        option.addActionListener(event -> {
            if (running.getAsBoolean()) {
                option.setSelected(TiePreview.isEnabled());
                return;
            }
            TiePreview.setEnabled(option.isSelected());
            try { saveSettings(); }
            catch (IOException e) {
                JOptionPane.showMessageDialog(parent, "이번 실행에는 적용됐지만 설정을 저장하지 못했습니다.\n" + e.getMessage(),
                        "연결음 미리듣기", JOptionPane.WARNING_MESSAGE);
            }
        });
        option.setEnabled(!running.getAsBoolean());
        menu.add(option);
        JMenuItem validate = new JMenuItem("전체 트랙 오류 검증");
        validate.setToolTipText("모든 트랙의 내보내기 오류와 이음줄을 검사하고 문제 위치로 이동합니다.");
        validate.addActionListener(event -> {
            if (parent instanceof MainFrame owner) ScoreValidationDialog.show(owner, owner.getMMLSeqView());
        });
        validate.setEnabled(parent instanceof MainFrame);
        menu.add(validate);
        JMenuItem scorebook = new JMenuItem("악보집 분할 · 직접 자르기");
        scorebook.setToolTipText("자동 분할하거나 자르기 위치를 직접 골라 모든 악보의 파트를 같은 시점에서 나눕니다.");
        scorebook.setEnabled(parent instanceof MainFrame);
        scorebook.addActionListener(event -> {
            if (parent instanceof MainFrame owner) ScorebookExportDialog.show(owner);
        });
        menu.add(scorebook);
        menu.addSeparator();
        installBoundaryMenu(menu, parent);
        menu.addSeparator();
        JMenuItem help = new JMenuItem("이음줄 사용 안내 · 보고서 요약");
        help.addActionListener(event -> TieGuidePanel.show(parent));
        menu.add(help);
        JMenuItem onboarding = new JMenuItem("이엇꼬 시작 안내");
        onboarding.setEnabled(parent instanceof MainFrame);
        onboarding.addActionListener(event -> {
            if (parent instanceof MainFrame owner) EyeotccoOnboarding.show(owner);
        });
        menu.add(onboarding);
        bar.add(menu, Math.max(0, bar.getMenuCount() - 1));
        bar.revalidate();
        bar.repaint();
        return option;
    }

    private static InstClass activeInstrument(Window parent) {
        if (!(parent instanceof MainFrame owner)) return null;
        return MabiDLS.getInstance().getInstByProgram(owner.getMMLSeqView().getActivePartProgram());
    }

    private static void updateBoundarySetting(Window parent, java.util.concurrent.Callable<Void> action) {
        try { action.call(); }
        catch (Exception e) {
            JOptionPane.showMessageDialog(parent, "표시 설정을 저장하지 못했습니다.\n" + e.getMessage(),
                    "음색 경계", JOptionPane.WARNING_MESSAGE);
        }
        if (parent != null) parent.repaint();
    }

    private static void installBoundaryMenu(JMenu menu, Window parent) {
        JMenu profiles = new JMenu("음색 경계 악기");
        profiles.addMenuListener(new MenuListener() {
            public void menuSelected(MenuEvent event) {
                profiles.removeAll();
                InstClass instrument = activeInstrument(parent);
                JMenuItem current = new JMenuItem(instrument == null ? "현재 악기 없음" : instrument.toString());
                current.setEnabled(false);
                profiles.add(current);
                profiles.addSeparator();
                ButtonGroup group = new ButtonGroup();
                addProfileChoice(profiles, group, parent, instrument, TieBoundarySettings.AUTO, "자동으로 선택");
                addProfileChoice(profiles, group, parent, instrument, TieBoundarySettings.NONE, "이 악기의 경계 숨김");
                profiles.addSeparator();
                for (var profile : GameInstrumentBoundaries.profiles())
                    addProfileChoice(profiles, group, parent, instrument, profile.instrumentKey(), profile.displayName());
            }
            public void menuDeselected(MenuEvent event) {}
            public void menuCanceled(MenuEvent event) {}
        });
        menu.add(profiles);
        JCheckBoxMenuItem local = new JCheckBoxMenuItem("로컬 음원 구간도 표시", TieBoundarySettings.showLocalZones());
        local.setToolTipText("회색 선은 현재 DLS 파일의 구간이며 게임 음색·이음줄 경계와 다를 수 있습니다.");
        local.addActionListener(event -> updateBoundarySetting(parent, () -> {
            TieBoundarySettings.setShowLocalZones(local.isSelected()); return null;
        }));
        menu.add(local);
        JMenuItem evidence = new JMenuItem("경계 자료와 검증 범위");
        evidence.addActionListener(event -> {
            var profile = TieBoundarySettings.profileFor(activeInstrument(parent));
            String notes = java.util.Arrays.stream(profile.mmlBoundaries())
                    .mapToObj(jp.fourthline.mmlTools.MMLNoteEvent::keyToAbsNote)
                    .collect(java.util.stream.Collectors.joining(" · "));
            JOptionPane.showMessageDialog(parent,
                    "현재 경계 악기: " + profile.displayName() + "\n"
                    + (profile.hasDefinition() ? "음색 경계: " + notes + "\n" : "검증 자료가 연결되지 않았습니다. '음색 경계 악기'에서 지정하세요.\n")
                    + "\n출처: EarlGreyPie, 음색 경계 실측 보고서 (2026-11-01)\n"
                    + "보고서의 MIDI 번호에서 12를 빼 악보 위치로 변환했습니다.\n"
                    + "보고서 측정 범위는 MIDI 28~100이며, 표에 없는 경계는 확인하지 않았습니다.\n"
                    + "\n이 보고서는 일반음의 음색·샘플 경계입니다. & 옥타브 변화의 전체 규칙은 아닙니다.\n"
                    + "별도 플루트 녹음에서 O5D↔O5D+, O6D↔O6D+의 방향별 옥타브 차이를 확인했습니다.\n"
                    + "조건: v10, t120, 각 음 8분음표, 두 음 연결. 다른 조건으로 일반화하지 않습니다.\n"
                    + "O3B↔O4C의 추가 관측은 재검증 전까지 잠정 표시합니다.\n"
                    + "\n경계 표시와 악기 지정은 악보·음원 파일·미리듣기 조율을 바꾸지 않습니다.",
                    "음색 경계 자료", JOptionPane.INFORMATION_MESSAGE);
        });
        menu.add(evidence);
    }

    private static void addProfileChoice(JMenu menu, ButtonGroup group, Window parent,
            InstClass instrument, String key, String label) {
        JRadioButtonMenuItem item = new JRadioButtonMenuItem(label, key.equals(TieBoundarySettings.selection(instrument)));
        item.setEnabled(instrument != null);
        item.addActionListener(event -> updateBoundarySetting(parent, () -> {
            TieBoundarySettings.selectProfile(instrument, key); return null;
        }));
        group.add(item);
        menu.add(item);
    }

    static void startHook(AtomicBoolean startupReturned) {
        SwingUtilities.invokeLater(() -> {
            AtomicBoolean seen = new AtomicBoolean(false);
            Timer hook = new Timer(300, event -> {
                boolean found = false;
                for (Frame frame : Frame.getFrames()) {
                    if (frame instanceof MainFrame owner && owner.isDisplayable()) {
                        found = true;
                        seen.set(true);
                        installMenu(owner.getJMenuBar(), owner, () -> {
                            var sequencer = MabiDLS.getInstance().getSequencer();
                            return sequencer != null && sequencer.isRunning();
                        });
                        if (startupReturned.get() && owner.isShowing()) EyeotccoOnboarding.maybeShow(owner);
                    }
                }
                if (!found && (seen.get() || startupReturned.get())) ((Timer) event.getSource()).stop();
            });
            hook.setInitialDelay(0);
            hook.start();
        });
    }
}
