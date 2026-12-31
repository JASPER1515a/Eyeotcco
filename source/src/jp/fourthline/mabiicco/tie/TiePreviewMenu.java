package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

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
        JMenu menu = new JMenu(text("Slurs", "이음줄", "スラー"));
        menu.putClientProperty(MENU_KEY, Boolean.TRUE);
        JCheckBoxMenuItem option = new JCheckBoxMenuItem(text("Preview slurs", "연결음 미리듣기", "スラーを試聴"), TiePreview.isEnabled());
        option.putClientProperty(OPTION_KEY, Boolean.TRUE);
        option.setToolTipText(text(
                "Slurs sustain the first note’s sound. The preview compensates for root-pitch changes within a sample. In-game playback may differ.",
                "& 연결은 처음 음의 울림을 유지합니다. 같은 샘플의 기준 음높이 변화는 보정하며, 게임 재생을 완전히 재현하는 기능은 아닙니다.",
                "スラーでは最初の音の響きが続きます。試聴時は同じサンプル内の基準音高の変化を補正します。ゲーム内の再生とは異なる場合があります。"));
        option.addActionListener(event -> {
            if (running.getAsBoolean()) {
                option.setSelected(TiePreview.isEnabled());
                return;
            }
            TiePreview.setEnabled(option.isSelected());
            try { saveSettings(); }
            catch (IOException e) {
                JOptionPane.showMessageDialog(parent, text(
                        "Applied for this session. Could not save the setting.\n",
                        "이번 실행에는 적용됐지만 설정을 저장하지 못했습니다.\n",
                        "今回の起動中は適用されますが、設定を保存できませんでした。\n") + e.getMessage(),
                        text("Preview slurs", "연결음 미리듣기", "スラーを試聴"), JOptionPane.WARNING_MESSAGE);
            }
        });
        option.setEnabled(!running.getAsBoolean());
        menu.add(option);
        JMenuItem validate = new JMenuItem(text("Validate all tracks", "전체 트랙 오류 검증", "全トラックを検証"));
        validate.setToolTipText(text(
                "Check every track for export errors and slur issues, then jump to the affected notes.",
                "모든 트랙의 내보내기 오류와 이음줄을 검사하고 문제 위치로 이동합니다.",
                "全トラックの書き出しエラーとスラーを確認し、該当箇所へ移動します。"));
        validate.addActionListener(event -> {
            if (parent instanceof MainFrame owner) ScoreValidationDialog.show(owner, owner.getMMLSeqView());
        });
        validate.setEnabled(parent instanceof MainFrame);
        menu.add(validate);
        JMenuItem scorebook = new JMenuItem(text("Split scorebook / set cut points", "악보집 분할 · 직접 자르기", "楽譜集の分割・手動カット"));
        scorebook.setToolTipText(text(
                "Split automatically or set cut points to divide every selected part at the same positions.",
                "자동 분할하거나 자르기 위치를 직접 골라 모든 악보의 파트를 같은 시점에서 나눕니다.",
                "自動分割または手動カットで、各楽譜のパートを同じ位置で分割します。"));
        scorebook.setEnabled(parent instanceof MainFrame);
        scorebook.addActionListener(event -> {
            if (parent instanceof MainFrame owner) ScorebookExportDialog.show(owner);
        });
        menu.add(scorebook);
        menu.addSeparator();
        installBoundaryMenu(menu, parent);
        menu.addSeparator();
        JMenuItem help = new JMenuItem(text("Slur guide and measurement report", "이음줄 사용 안내 · 보고서 요약", "スラーの使い方・測定報告"));
        help.addActionListener(event -> TieGuidePanel.show(parent));
        menu.add(help);
        JMenuItem onboarding = new JMenuItem(text("Getting started", "이엇꼬 시작 안내", "はじめに"));
        onboarding.setEnabled(parent instanceof MainFrame);
        onboarding.addActionListener(event -> {
            if (parent instanceof MainFrame owner) EyeotccoOnboarding.show(owner);
        });
        menu.add(onboarding);
        // The right-hand appearance controls are not menus. Insert before Help.
        int at = bar.getMenuCount() - 1;
        while (at > 0 && bar.getMenu(at) == null) at--;
        bar.add(menu, Math.max(0, at));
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
            JOptionPane.showMessageDialog(parent, text("Could not save the display setting.\n", "표시 설정을 저장하지 못했습니다.\n", "表示設定を保存できませんでした。\n") + e.getMessage(),
                    text("Timbre boundaries", "음색 경계", "音色境界"), JOptionPane.WARNING_MESSAGE);
        }
        if (parent != null) parent.repaint();
    }

    private static void installBoundaryMenu(JMenu menu, Window parent) {
        JMenu profiles = new JMenu(text("Timbre boundary instrument", "음색 경계 악기", "音色境界の楽器"));
        profiles.addMenuListener(new MenuListener() {
            public void menuSelected(MenuEvent event) {
                profiles.removeAll();
                InstClass instrument = activeInstrument(parent);
                JMenuItem current = new JMenuItem(instrument == null ? text("No current instrument", "현재 악기 없음", "現在の楽器なし") : instrument.toString());
                current.setEnabled(false);
                profiles.add(current);
                profiles.addSeparator();
                ButtonGroup group = new ButtonGroup();
                addProfileChoice(profiles, group, parent, instrument, TieBoundarySettings.AUTO, text("Select automatically", "자동으로 선택", "自動選択"));
                addProfileChoice(profiles, group, parent, instrument, TieBoundarySettings.NONE, text(
                        "Hide boundaries for this instrument",
                        "이 악기의 경계 숨김",
                        "この楽器の境界を非表示"));
                profiles.addSeparator();
                for (var profile : GameInstrumentBoundaries.profiles())
                    addProfileChoice(profiles, group, parent, instrument, profile.instrumentKey(), profile.displayName());
            }
            public void menuDeselected(MenuEvent event) {}
            public void menuCanceled(MenuEvent event) {}
        });
        menu.add(profiles);
        JCheckBoxMenuItem local = new JCheckBoxMenuItem(text("Show local sample zones", "로컬 음원 구간도 표시", "ローカル音源のゾーンも表示"), TieBoundarySettings.showLocalZones());
        local.setToolTipText(text(
                "Gray lines mark zones in the current DLS file. They may differ from in-game timbre and slur boundaries.",
                "회색 선은 현재 DLS 파일의 구간이며 게임 음색·이음줄 경계와 다를 수 있습니다.",
                "灰色の線は現在の DLS ファイル内のゾーンを示します。ゲーム内の音色・スラーの境界とは異なる場合があります。"));
        local.addActionListener(event -> updateBoundarySetting(parent, () -> {
            TieBoundarySettings.setShowLocalZones(local.isSelected()); return null;
        }));
        menu.add(local);
        JMenuItem evidence = new JMenuItem(text("Boundary data and scope", "경계 자료와 검증 범위", "境界データと検証範囲"));
        evidence.addActionListener(event -> {
            var profile = TieBoundarySettings.profileFor(activeInstrument(parent));
            String notes = TieGuidePanel.boundaryList(profile);
            JOptionPane.showMessageDialog(parent,
                    text("Boundary instrument: ", "현재 경계 악기: ", "現在の境界楽器：") + profile.displayName() + "\n"
                    + (profile.hasDefinition() ? text("Timbre boundaries: ", "음색 경계: ", "音色境界：") + notes + "\n" : text("No verified profile is assigned. Choose one under Timbre boundary instrument.\n", "검증 자료가 연결되지 않았습니다. '음색 경계 악기'에서 지정하세요.\n", "検証済みのデータが割り当てられていません。「音色境界の楽器」で指定してください。\n"))
                    + text(
                            "\nMeasurement report: EarlGreyPie, timbre boundary measurements (2026-11-01)\n",
                            "\n일반음 측정 자료: EarlGreyPie, 음색 경계 실측 보고서 (2026-11-01)\n",
                            "\n通常音の測定資料：EarlGreyPie、音色境界の実測報告（2026-11-01）\n")
                    + text(
                            "The MIDI note numbers in the report are converted to score positions by subtracting 12.\n",
                            "보고서의 MIDI 번호에서 12를 빼 악보 위치로 변환했습니다.\n",
                            "報告書の MIDI ノート番号から12を引いて楽譜上の位置に変換しています。\n")
                    + text(
                            "The report covers MIDI 28–100. A player separately confirmed the flute boundary between o3b and o4c.\n",
                            "보고서의 측정 범위는 MIDI 28~100입니다. 플루트의 o3b와 o4c 사이 음색 한계는 사용자가 별도로 확인했습니다.\n",
                            "報告書の測定範囲は MIDI 28～100 です。フルートの o3b と o4c の間の音色境界はプレイヤーが別途確認しました。\n")
                    + text(
                            "\nThe report describes timbre and sample boundaries for separate notes. Octave shifts under & depend on the playing conditions.\n",
                            "\n이 보고서는 일반음의 음색·샘플 경계입니다. & 옥타브 변화의 전체 규칙은 아닙니다.\n",
                            "\n報告書は通常音の音色・サンプル境界を示しています。& によるオクターブ変化は演奏条件によって異なります。\n")
                    + text(
                            "Separate flute recordings showed direction-dependent octave shifts at O5D↔O5D+ and O6D↔O6D+.\n",
                            "별도 플루트 녹음에서 O5D↔O5D+, O6D↔O6D+의 방향별 옥타브 차이를 확인했습니다.\n",
                            "別途収録したフルート音では、O5D↔O5D+ と O6D↔O6D+ で方向によるオクターブ差が確認されています。\n")
                    + text(
                            "Conditions: v10, t120 and two connected eighth notes. Other conditions were not tested.\n",
                            "조건: v10, t120, 각 음 8분음표, 두 음 연결. 다른 조건으로 일반화하지 않습니다.\n",
                            "条件：v10、t120、8分音符2音を接続。他の条件は検証されていません。\n")
                    + text(
                            "\nBoundary display and instrument selection leave the score, soundbank and preview tuning unchanged.",
                            "\n경계 표시와 악기 지정은 악보·음원 파일·미리듣기 조율을 바꾸지 않습니다.",
                            "\n境界表示と楽器指定によって、楽譜・音源ファイル・試聴時の調律が変わることはありません。"),
                    text("Timbre boundary data", "음색 경계 자료", "音色境界データ"), JOptionPane.INFORMATION_MESSAGE);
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
