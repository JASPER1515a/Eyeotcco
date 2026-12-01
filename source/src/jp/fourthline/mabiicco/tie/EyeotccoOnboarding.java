package jp.fourthline.mabiicco.tie;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import jp.fourthline.mabiicco.ui.MainFrame;

/** A read-only introduction. Its own flag never changes a score or MabiIcco settings. */
public final class EyeotccoOnboarding {
    static final String STATE_FILE = ".eyeotcco-onboarding.properties";
    // Keep this independent of app versions: ordinary updates must not repeat the introduction.
    static final String INTRO_VERSION = "intro-1";
    private static final Set<Path> handledHomes = new HashSet<>();
    private static JDialog activeDialog;

    private static final String[] TITLES = {
        text("Welcome to Eyeotcco", "이엇꼬에 오신 것을 환영해요", "Eyeotcco へようこそ"),
        text("Editing notes and slurs", "익숙한 편집에, 이음줄을 더했어요", "音符とスラーの編集"),
        text("Connecting and checking notes", "이음줄을 연결하고 확인하는 방법", "スラーの追加と確認"),
        text("Checking and exporting your score", "편집을 마치면, 검사하고 내보내세요", "楽譜の検証と書き出し")
    };
    private static final String[] BODIES = {
        text("""
            <p><b>Eyeotcco</b> is a MabiIcco-based editor for Mabinogi Mobile. Use &amp; to slur notes of different pitches and export them as mobile MML.</p>
            <p><b>In this guide</b><br>Explore the editing tools, learn how to add slurs and check your score before export. Your open score stays as it is.</p>\
            """, """
            <p><b>Eyeotcco · 이엇꼬</b>는 마비꼬를 바탕으로 만든 마비노기 모바일용 악보 편집기입니다. 서로 다른 음높이 사이의 &amp;(슬러 표기)를 편집하고 모바일 MML로 내보낼 수 있습니다.</p>
            <p><b>이 안내에서 알아볼 내용</b><br>마비꼬와 달라진 점, 이음줄 조작법, 화면 구성과 내보내기 순서를 살펴봅니다. 안내를 보는 동안 열려 있는 악보는 바뀌지 않습니다.</p>\
            """, """
            <p><b>Eyeotcco</b> は、MabiIcco をベースにしたマビノギモバイル用の楽譜エディターです。音高の異なる音符を &amp; でつなぐスラーを編集し、モバイル用 MML として書き出せます。</p>
            <p><b>このガイドの内容</b><br>MabiIcco との違い、スラーの操作、画面の見方、書き出しの手順を紹介します。ガイドを開いても編集中の楽譜は変わりません。</p>\
            """)
        + "<p>" + EyeotccoBrand.ORIGIN_NOTICE + "<br>" + EyeotccoBrand.SUPPORT_NOTICE + "<br>" + EyeotccoBrand.SUPPORT_URL + "</p>"
        + text("""
            <p>You can skip this guide and reopen it later from <b>Slurs → Getting started</b>.</p>\
            """, """
            <p>언제든 건너뛰어도 됩니다. 나중에 <b>이음줄 → 이엇꼬 시작 안내</b>에서 다시 열 수 있습니다.</p>\
            """, """
            <p>ガイドはいつでもスキップできます。<b>スラー → はじめに</b>から再度開けます。</p>\
            """),

        text("""
            <p><b>Existing scores and editing tools</b><br>Open and edit MMI scores as usual. All three optimization levels preserve the <b>&amp;</b> connections you entered when you save, optimize or export.</p>
            <p><b>Editor layout</b><br>Use the playback buttons to listen, then choose the edit tool, note length and view. Select a track and part below the piano roll before editing notes.</p>
            <p><b>Slurs menu</b><br>Open preview settings, instrument boundary information and validation for all tracks. MabiIcco tools remain in their usual menus.</p>\
            """, """
            <p><b>기존 악보와 편집 방식</b><br>MMI 악보를 열고 편집하는 기본 흐름과 기존 최적화 1·2·3단계를 유지합니다. 직접 넣은 <b>&amp;</b> 연결은 저장·최적화·내보내기에서 보존합니다.</p>
            <p><b>상단 화면</b><br>재생·정지로 미리 듣고, 편집·길이·보기 도구로 노트를 다듬습니다. 아래 트랙과 파트에서 작업할 대상을 고른 뒤 피아노롤에서 편집하세요.</p>
            <p><b>‘이음줄’ 메뉴에서 찾을 수 있어요</b><br>미리듣기 설정, 악기별 경계 안내, 전체 트랙 검사를 한곳에서 열 수 있습니다. 원래 마비꼬 기능은 기존 메뉴에서 계속 사용합니다.</p>\
            """, """
            <p><b>これまでの楽譜と編集操作</b><br>従来と同じように MMI 楽譜を開いて編集できます。最適化のレベルは従来どおり3段階で、手動で追加した <b>&amp;</b> は保存・最適化・書き出しの際も保持されます。</p>
            <p><b>編集画面</b><br>再生・停止で試聴し、編集ツール・音符の長さ・表示を切り替えます。画面下部でトラックとパートを選び、ピアノロールで編集してください。</p>
            <p><b>「スラー」メニュー</b><br>試聴設定、楽器ごとの音色境界、全トラックの検証を開けます。MabiIcco の既存機能は従来のメニューから使えます。</p>\
            """),

        text("""
            <p><b>Add or remove a slur</b><br><b>Alt-click</b> a note to toggle its connection to the next touching note. Select several notes and Alt-click one to connect all touching pairs in the selection. <b>Alt-Shift-click</b> removes those connections. On Mac, use Option for Alt.</p>
            <p><b>Copy and cut</b><br>Select both ends of a slur to preserve it when pasting. Adding a slur leaves the notes’ pitches and lengths intact.</p>
            <p><b>Sound duration</b><br>A slur changes pitch within one sustained sound. Long chains can fade out before the last written note, especially on instruments such as the mandolin. End the slur where you want a fresh attack.</p>
            <p><b>Volume</b><br>Mobile slur preview keeps the first note’s volume. Try <code>v15c&amp;v8d&amp;e</code> and <code>v15c&amp;d v8e</code>. In the second example, the separate <code>e</code> starts at <code>v8</code>. See <b>Slurs → Slur guide and measurement report</b> for silent notes, in-game measurements and timbre boundaries.</p>\
            """, """
            <p><b>연결·해제</b><br><b>Alt + 클릭</b>: 해당 노트와 바로 다음의 맞닿은 노트를 연결하거나 해제합니다. 여러 노트를 선택한 뒤 Alt + 클릭하면 선택한 노트 사이의 맞닿은 연결을 모두 추가합니다.<br><b>Alt + Shift + 클릭</b>: 선택한 노트 사이의 연결을 해제합니다. Mac에서는 Alt 대신 Option을 사용하세요.</p>
            <p><b>복사·잘라내기</b><br>연결된 양쪽 노트를 함께 선택하면 붙여넣을 때도 이음줄이 따라옵니다. 이음줄을 넣어도 노트의 음높이와 길이를 자동으로 바꾸지는 않습니다.</p>
            <p><b>발음 길이</b><br>슬러로 이은 음은 한 번 발음한 소리 안에서 음높이가 바뀝니다. 만돌린처럼 소리가 감쇠하는 악기는 길게 이으면 마지막 음에 도달하기 전에 소리가 사라질 수 있습니다. 다시 발음할 위치에서 이음줄을 끊어 주세요.</p>
            <p><b>볼륨</b><br>모바일 슬러 미리듣기에서는 첫 음의 볼륨이 이어집니다. <code>v15c&amp;v8d&amp;e</code>와 <code>v15c&amp;d v8e</code>를 비교해 보세요. 두 번째 예에서는 따로 발음하는 <code>e</code>에 <code>v8</code>이 적용됩니다. 무음 처리, 게임 실측 범위와 음색 경계는 <b>이음줄 → 이음줄 사용 안내 · 보고서 요약</b>에서 확인할 수 있습니다.</p>\
            """, """
            <p><b>スラーの追加と解除</b><br>音符を <b>Alt＋クリック</b>すると、直後に接する音符とのスラーを切り替えます。複数選択してそのうちの1音を Alt＋クリックすると、選択内で接するすべての音符がつながります。<b>Alt＋Shift＋クリック</b>で選択内のスラーを解除します。Mac では Alt の代わりに Option を使います。</p>
            <p><b>コピーと切り取り</b><br>スラーの両端を選択すると、貼り付け先にもスラーが引き継がれます。スラーを追加しても音高と音価は変わりません。</p>
            <p><b>発音の長さ</b><br>スラーでつないだ音符は、一度の発音の中で音高が変わります。マンドリンのように音が減衰する楽器では、長くつなぐと最後の音符に届く前に音が消えることがあります。改めて発音させたい位置でスラーを切ってください。</p>
            <p><b>音量</b><br>モバイル版のスラーを試聴すると、最初の音量が続きます。<code>v15c&amp;v8d&amp;e</code> と <code>v15c&amp;d v8e</code> を聴き比べてください。後者では、独立して発音する <code>e</code> に <code>v8</code> が適用されます。無音の扱い、ゲーム内で測定した条件、音色境界は <b>スラー → スラーの使い方・測定報告</b>で確認できます。</p>\
            """),

        text("""
            <p><b>1. Validate all tracks</b><br>From the Slurs menu, run Validate all tracks to check MML generation, export and slurs. Double-click a result to jump to its track, part and position.</p>
            <p><b>2. Review errors and notices</b><br>Fix errors that block export. You can continue after reviewing notices such as timbre boundary crossings. Standard and mobile MML checks can yield different results.</p>
            <p><b>3. Export for mobile</b><br>Use <b>Mobile export</b> on the toolbar. Check the boundary and slur notices, then listen to important passages in the game.</p>
            <p><b>Split long scores</b><br>Use the scorebook split tool for a single score or several scores played together. To play three scores together, choose three simultaneous scores and assign the parts. All parts are split at the same point. Review the MML and character count for each page before saving. There is a brief pause when turning pages in the game.</p>
            <p>Select <b>Start editing</b> to return to your score.</p>\
            """, """
            <p><b>1. 전체 트랙 검사</b><br>내보내기 전에 ‘이음줄’ 메뉴의 전체 트랙 검사로 생성·내보내기 오류와 이음줄 문제를 함께 확인하세요. 목록의 항목을 두 번 클릭하면 해당 트랙·파트·위치로 이동합니다.</p>
            <p><b>2. 오류와 안내를 구분하기</b><br>내보내기를 막는 오류는 먼저 수정해야 합니다. 음색 경계처럼 확인이 필요한 안내는 내용을 살핀 뒤 계속할 수 있습니다. 일반 MML과 모바일용 형식의 검사 결과는 다를 수 있습니다.</p>
            <p><b>3. 모바일로 내보내기</b><br>상단의 <b>모바일 내보내기</b>에서 결과를 확인합니다. 경계 표시와 이음줄 안내를 참고하고, 중요한 구간은 게임에서도 직접 들어 보세요.</p>
            <p><b>긴 곡은 ‘악보집 분할’</b><br>상단의 악보집 분할에서 악보 하나 또는 다악보 동시 연주를 선택합니다. 3개 악보를 함께 연주하려면 동시 악보 수를 3으로 정하고 각 파트를 배정하세요. 모든 선택 파트가 같은 시점에서 나뉘며, 장별 코드와 글자 수를 확인하고 저장할 수 있습니다. 게임에서 장을 넘길 때 생기는 짧은 공백은 남습니다.</p>
            <p>준비가 끝났습니다. <b>편집 시작</b>을 누르면 열려 있던 화면으로 돌아갑니다.</p>\
            """, """
            <p><b>1. 全トラックを検証する</b><br>「スラー」メニューの「全トラックを検証」で、生成・書き出しのエラーとスラーを確認します。結果をダブルクリックすると、該当するトラック・パート・位置へ移動します。</p>
            <p><b>2. エラーと注意事項を確認する</b><br>書き出しを妨げるエラーは先に修正してください。音色境界などの注意事項は内容を確認して先へ進めます。通常の MML とモバイル用 MML では検証結果が異なることがあります。</p>
            <p><b>3. モバイル用に書き出す</b><br>上部のモバイル用書き出しから結果を確認します。境界とスラーの表示を参考に、大切な箇所はゲーム内でも試聴してください。</p>
            <p><b>長い曲を楽譜集に分割する</b><br>上部の楽譜集分割ツールで、単独の楽譜か複数楽譜の同時演奏を選べます。3冊で演奏する場合は同時演奏する楽譜数を3にして各パートを割り当てます。すべてのパートが同じ位置で分割されます。ページごとの MML と文字数を確認して保存してください。ゲームでページをめくる際には短い間が入ります。</p>
            <p><b>編集を始める</b>を押すと、元の編集画面に戻ります。</p>\
            """)
    };

    private EyeotccoOnboarding() {}

    /** Called by the startup hook only after MabiIcco startup has returned. */
    public static void maybeShow(MainFrame owner) { maybeShowForWindow(owner); }

    /** Reopen at any time from the help menu, independently of the first-run flag. */
    public static void show(MainFrame owner) { showForWindow(owner); }

    static void maybeShowForWindow(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> maybeShowForWindow(owner));
            return;
        }
        if (owner == null || !owner.isShowing() || !owner.isActive() || activeDialog != null) return;
        Path home = settingsHome();
        if (handledHomes.contains(home)) return;
        if (wasSeen(home)) {
            handledHomes.add(home);
            return;
        }
        // Startup loaders and file dialogs may be modal or modeless. Never cover either.
        for (Window window : Window.getWindows()) {
            if (window instanceof Dialog && window.isShowing()) return;
        }
        open(owner, home);
    }

    static void showForWindow(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> showForWindow(owner));
            return;
        }
        if (owner == null || !owner.isShowing()) return;
        if (activeDialog != null) {
            activeDialog.toFront();
            return;
        }
        open(owner, settingsHome());
    }

    private static Path settingsHome() {
        return Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
    }

    static boolean wasSeen(Path home) {
        Properties values = new Properties();
        Path state = home.resolve(STATE_FILE);
        if (!Files.isRegularFile(state)) return false;
        try (Reader reader = Files.newBufferedReader(state, StandardCharsets.UTF_8)) {
            values.load(reader);
            String result = values.getProperty("result", "");
            return INTRO_VERSION.equals(values.getProperty("intro"))
                    && ("completed".equals(result) || "dismissed".equals(result));
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    static void recordSeen(Path home, boolean completed) throws IOException {
        Properties values = new Properties();
        values.setProperty("intro", INTRO_VERSION);
        values.setProperty("result", completed ? "completed" : "dismissed");
        Files.createDirectories(home);
        Path temporary = Files.createTempFile(home, ".eyeotcco-intro-", ".tmp");
        try {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                values.store(writer, "Eyeotcco first-run introduction only");
            }
            Path target = home.resolve(STATE_FILE);
            try {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void open(Window owner, Path home) {
        JDialog dialog = new JDialog(owner, text("Getting started", "이엇꼬 시작 안내", "はじめに"), Dialog.ModalityType.DOCUMENT_MODAL);
        activeDialog = dialog; // Guard before setVisible starts a nested event loop.
        try {
            var icon = EyeotccoBrand.icon(64);
            if (icon != null) dialog.setIconImage(icon.getImage());
            WizardPanel panel = new WizardPanel(completed -> {
                // Mark the session before closing: another timer tick cannot reopen the guide.
                handledHomes.add(home);
                IOException saveFailure = null;
                try { recordSeen(home, completed); }
                catch (IOException e) { saveFailure = e; }
                dialog.dispose();
                if (saveFailure != null) {
                    JOptionPane.showMessageDialog(owner,
                            text(
                                    "Could not save your guide preference.\nThe guide may open again at next launch.",
                                    "시작 안내를 본 기록을 저장하지 못했습니다.\n다음 실행 때 안내가 다시 열릴 수 있습니다.",
                                    "ガイドの表示設定を保存できませんでした。\n次回の起動時に再び表示されることがあります。"),
                            text("Getting started", "이엇꼬 시작 안내", "はじめに"), JOptionPane.INFORMATION_MESSAGE);
                }
            });
            dialog.setContentPane(panel);
            dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            dialog.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) { panel.finish(false); }
                @Override public void windowOpened(WindowEvent event) { panel.next.requestFocusInWindow(); }
            });
            dialog.getRootPane().setDefaultButton(panel.next);
            dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(KeyStroke.getKeyStroke("ESCAPE"), "dismissIntro");
            dialog.getRootPane().getActionMap().put("dismissIntro", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent event) { panel.finish(false); }
            });
            dialog.pack();
            Dimension available = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
            dialog.setSize(Math.min(dialog.getWidth(), available.width - 48),
                    Math.min(dialog.getHeight(), available.height - 80));
            dialog.setLocationRelativeTo(owner);
            dialog.setVisible(true);
        } finally {
            // A failed display or an owner disposed elsewhere is not an explicit dismissal.
            if (dialog.isDisplayable()) dialog.dispose();
            activeDialog = null;
        }
    }

    @FunctionalInterface interface Completion { void finish(boolean completed); }

    static final class WizardPanel extends JPanel {
        private static final long serialVersionUID = 1L;
        private final Completion completion;
        private final JLabel step = new JLabel();
        private final JLabel title = new JLabel();
        private final JEditorPane body = new JEditorPane("text/html", "");
        private final JButton previous = new JButton(text("Back", "이전", "戻る"));
        private final JButton next = new JButton(text("Next", "다음", "次へ"));
        private int page;
        private boolean finished;

        WizardPanel(Completion completion) {
            super(new BorderLayout(0, 16));
            this.completion = completion;
            setBorder(BorderFactory.createEmptyBorder(22, 26, 20, 26));
            setPreferredSize(new Dimension(730, 555));
            JPanel heading = new JPanel(new BorderLayout(14, 0));
            var icon = EyeotccoBrand.icon(54);
            if (icon != null) heading.add(new JLabel(icon), BorderLayout.WEST);
            JPanel words = new JPanel();
            words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
            JLabel brand = new JLabel(EyeotccoBrand.TITLE);
            brand.setFont(brand.getFont().deriveFont(Font.BOLD, 17f));
            words.add(brand);
            heading.add(words, BorderLayout.CENTER);
            heading.add(step, BorderLayout.EAST);
            add(heading, BorderLayout.NORTH);

            JPanel content = new JPanel(new BorderLayout(0, 10));
            title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
            content.add(title, BorderLayout.NORTH);
            body.setEditable(false);
            body.setFocusable(false);
            body.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
            body.setFont(UIManager.getFont("Label.font").deriveFont(14f));
            body.setOpaque(false);
            body.setBorder(BorderFactory.createEmptyBorder());
            JScrollPane scroll = new JScrollPane(body);
            scroll.setBorder(BorderFactory.createEmptyBorder());
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
            scroll.getVerticalScrollBar().setUnitIncrement(18);
            content.add(scroll, BorderLayout.CENTER);
            add(content, BorderLayout.CENTER);

            JPanel footer = new JPanel(new BorderLayout());
            JButton skip = new JButton(text("Skip", "건너뛰기", "スキップ"));
            skip.setToolTipText(text(
                    "Close the guide. Reopen it from the Slurs menu. (Esc)",
                    "안내를 닫습니다. 이음줄 메뉴에서 다시 열 수 있습니다. (Esc)",
                    "ガイドを閉じます。「スラー」メニューから再度開けます。（Esc）"));
            skip.addActionListener(event -> finish(false));
            footer.add(skip, BorderLayout.WEST);
            JPanel navigation = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            previous.addActionListener(event -> changePage(page - 1));
            next.addActionListener(event -> {
                if (page == TITLES.length - 1) finish(true);
                else changePage(page + 1);
            });
            navigation.add(previous);
            navigation.add(next);
            footer.add(navigation, BorderLayout.EAST);
            add(footer, BorderLayout.SOUTH);
            changePage(0);
        }

        void changePage(int index) {
            page = Math.max(0, Math.min(TITLES.length - 1, index));
            step.setText((page + 1) + " / " + TITLES.length);
            title.setText(TITLES[page]);
            Color foreground = UIManager.getColor("Label.foreground");
            if (foreground == null) foreground = Color.BLACK;
            String color = String.format("#%06x", foreground.getRGB() & 0xffffff);
            body.setText("<html><body style='color:" + color
                    + "; margin:0;'><div>" + BODIES[page] + "</div></body></html>");
            body.setCaretPosition(0);
            body.getAccessibleContext().setAccessibleName(TITLES[page]);
            previous.setEnabled(page > 0);
            next.setText(page == TITLES.length - 1 ? text("Start editing", "편집 시작", "編集を始める") : text("Next", "다음", "次へ"));
            getAccessibleContext().setAccessibleName(text("Getting started ", "이엇꼬 시작 안내 ", "はじめに") + step.getText());
        }

        void finish(boolean completed) {
            if (finished) return;
            finished = true;
            completion.finish(completed);
        }
    }
}
