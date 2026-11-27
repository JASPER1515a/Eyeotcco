package jp.fourthline.mabiicco.tie;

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
        "이엇꼬에 오신 것을 환영해요",
        "익숙한 편집에, 이음줄을 더했어요",
        "이음줄을 연결하고 확인하는 방법",
        "편집을 마치면, 검사하고 내보내세요"
    };
    private static final String[] BODIES = {
        "<p><b>Eyeotcco · 이엇꼬</b>는 마비꼬를 바탕으로 만든 하모닉뮤즈 전용 편집기입니다. "
        + "서로 다른 음높이 사이의 &amp;(슬러 표기)를 편집하고 모바일 MML로 내보낼 수 있습니다.</p>"
        + "<p><b>이 안내에서 알아볼 내용</b><br>마비꼬와 달라진 점, 이음줄 조작법, 화면 구성과 내보내기 순서를 살펴봅니다. "
        + "안내를 보는 동안 열려 있는 악보는 바뀌지 않습니다.</p>"
        + "<p>" + EyeotccoBrand.ORIGIN_NOTICE + "<br>" + EyeotccoBrand.SUPPORT_NOTICE + "<br>" + EyeotccoBrand.SUPPORT_URL + "</p>"
        + "<p>언제든 건너뛰어도 됩니다. 나중에 <b>이음줄 → 이엇꼬 시작 안내</b>에서 다시 열 수 있습니다.</p>",

        "<p><b>기존 악보와 편집 방식</b><br>MMI 악보를 열고 편집하는 기본 흐름과 기존 최적화 1·2·3단계를 유지합니다. "
        + "직접 넣은 <b>&amp;</b> 연결은 저장·최적화·내보내기에서 보존합니다.</p>"
        + "<p><b>상단 화면</b><br>재생·정지로 미리 듣고, 편집·길이·보기 도구로 노트를 다듬습니다. "
        + "아래 트랙과 파트에서 작업할 대상을 고른 뒤 피아노롤에서 편집하세요.</p>"
        + "<p><b>‘이음줄’ 메뉴에서 찾을 수 있어요</b><br>미리듣기 설정, 악기별 경계 안내, 전체 트랙 검사를 한곳에서 열 수 있습니다. "
        + "원래 마비꼬 기능은 기존 메뉴에서 계속 사용합니다.</p>",

        "<p><b>연결·해제</b><br><b>Alt + 클릭</b>: 해당 노트와 바로 다음의 맞닿은 노트를 연결하거나 해제합니다. "
        + "여러 노트를 선택한 뒤 Alt + 클릭하면 선택한 노트 사이의 맞닿은 연결을 모두 추가합니다.<br>"
        + "<b>Alt + Shift + 클릭</b>: 선택한 노트 사이의 연결을 해제합니다.</p>"
        + "<p><b>복사·잘라내기</b><br>연결된 양쪽 노트를 함께 선택하면 붙여넣을 때도 이음줄이 따라옵니다. "
        + "이음줄을 넣어도 노트의 음높이와 길이를 자동으로 바꾸지는 않습니다.</p>"
        + "<p><b>소리와 경계 표시</b><br>이음줄 미리듣기는 처음 음의 소리를 이어서 재생합니다. "
        + "악기에 따라 소리가 점점 줄어들 수 있으며, 게임과 완전히 같지는 않습니다. "
        + "경계 표시는 음색이 달라지는 구간을 참고하는 안내이며, 모든 경계에서 옥타브가 바뀐다는 뜻은 아닙니다.</p>",

        "<p><b>1. 전체 트랙 검사</b><br>내보내기 전에 ‘이음줄’ 메뉴의 전체 트랙 검사로 생성·내보내기 오류와 이음줄 문제를 함께 확인하세요. "
        + "목록의 항목을 두 번 클릭하면 해당 트랙·파트·위치로 이동합니다.</p>"
        + "<p><b>2. 오류와 안내를 구분하기</b><br>내보내기를 막는 오류는 먼저 수정해야 합니다. "
        + "음색 경계처럼 확인이 필요한 안내는 내용을 살핀 뒤 계속할 수 있습니다. "
        + "일반 MML과 모바일용 형식의 검사 결과는 다를 수 있습니다.</p>"
        + "<p><b>3. 모바일로 내보내기</b><br>상단의 <b>모바일 내보내기</b>에서 결과를 확인합니다. "
        + "경계 표시와 이음줄 안내를 참고하고, 중요한 구간은 게임에서도 직접 들어 보세요.</p>"
          + "<p><b>긴 곡은 ‘악보집 분할’</b><br>상단의 악보집 분할에서 악보 하나 또는 다악보 동시 연주를 선택합니다. "
          + "3개 악보를 함께 연주하려면 동시 악보 수를 3으로 정하고 각 파트를 배정하세요. "
        + "모든 선택 파트가 같은 시점에서 나뉘며, 장별 코드와 글자 수를 확인하고 저장할 수 있습니다. "
        + "게임에서 장을 넘길 때 생기는 짧은 공백은 남습니다.</p>"
        + "<p>준비가 끝났습니다. <b>편집 시작</b>을 누르면 열려 있던 화면으로 돌아갑니다.</p>"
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
        JDialog dialog = new JDialog(owner, "이엇꼬 시작 안내", Dialog.ModalityType.DOCUMENT_MODAL);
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
                            "시작 안내를 본 기록을 저장하지 못했습니다.\n다음 실행 때 안내가 다시 열릴 수 있습니다.",
                            "이엇꼬 시작 안내", JOptionPane.INFORMATION_MESSAGE);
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
        private final JButton previous = new JButton("이전");
        private final JButton next = new JButton("다음");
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
            JLabel brand = new JLabel("Eyeotcco · 이엇꼬");
            brand.setFont(brand.getFont().deriveFont(Font.BOLD, 17f));
            JLabel audience = new JLabel("하모닉뮤즈 전용");
            words.add(brand);
            words.add(audience);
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
            JButton skip = new JButton("건너뛰기");
            skip.setToolTipText("안내를 닫습니다. 이음줄 메뉴에서 다시 열 수 있습니다. (Esc)");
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
            body.setText("<html><body style='font-family:sans-serif; color:" + color
                    + "; margin:0;'><div>" + BODIES[page] + "</div></body></html>");
            body.setCaretPosition(0);
            body.getAccessibleContext().setAccessibleName(TITLES[page]);
            previous.setEnabled(page > 0);
            next.setText(page == TITLES.length - 1 ? "편집 시작" : "다음");
            getAccessibleContext().setAccessibleName("이엇꼬 시작 안내 " + step.getText());
        }

        void finish(boolean completed) {
            if (finished) return;
            finished = true;
            completion.finish(completed);
        }
    }
}
