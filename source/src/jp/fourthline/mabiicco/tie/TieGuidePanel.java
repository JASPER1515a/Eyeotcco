package jp.fourthline.mabiicco.tie;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.stream.Collectors;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;
import jp.fourthline.mabiicco.midi.GameInstrumentBoundaries;
import jp.fourthline.mmlTools.MMLNoteEvent;

/** Read-only help. Reported sample boundaries and observed tie behavior are separate evidence. */
public final class TieGuidePanel extends JPanel {
    private static final long serialVersionUID = 1L;

    public TieGuidePanel() {
        super(new BorderLayout(0, 14));
        setBorder(BorderFactory.createEmptyBorder(18, 20, 12, 20));
        JPanel heading = new JPanel(new BorderLayout(0, 6));
        JLabel title = new JLabel("이음줄 사용 안내 · EarlGreyPie님 보고서 요약");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        heading.add(title, BorderLayout.NORTH);
        heading.add(new JLabel("연결 방법부터 경계 표시까지, 악보를 바꾸지 않고 살펴보세요."), BorderLayout.CENTER);
        add(heading, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.getAccessibleContext().setAccessibleName("이음줄 안내 항목");
        tabs.addTab("연결 · 해제", page(usage()));
        tabs.addTab("잘못 이었을 때", page(consequences()));
        tabs.addTab("악기별 경계", boundaries());
        tabs.addTab("자료 · 검증 범위", page(evidence()));
        add(tabs, BorderLayout.CENTER);
        setPreferredSize(new Dimension(880, 570));
    }

    public static void show(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        JDialog dialog = new JDialog(owner, "이음줄 사용 안내 · 보고서 요약", Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.add(new TieGuidePanel(), BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 10));
        JButton close = new JButton("닫기");
        close.addActionListener(event -> dialog.dispose());
        footer.add(close);
        dialog.add(footer, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "closeGuide");
        dialog.getRootPane().getActionMap().put("closeGuide", new AbstractAction() {
            private static final long serialVersionUID = 1L;
            @Override public void actionPerformed(ActionEvent event) { dialog.dispose(); }
        });
        dialog.setMinimumSize(new Dimension(800, 540));
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static JScrollPane page(String content) {
        JEditorPane text = new JEditorPane();
        text.setEditable(false);
        text.setContentType("text/html");
        text.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        Font font = UIManager.getFont("Label.font");
        if (font != null) text.setFont(font.deriveFont(14f));
        Color foreground = UIManager.getColor("Label.foreground");
        Color background = UIManager.getColor("Panel.background");
        if (foreground == null) foreground = Color.BLACK;
        if (background == null) background = Color.WHITE;
        text.setForeground(foreground);
        text.setBackground(background);
        text.setBorder(BorderFactory.createEmptyBorder(6, 14, 12, 14));
        text.setText("<html><head><style>body { color: " + color(foreground) + "; background-color: "
                + color(background) + "; font-size: 14pt; } h2 { font-size: 17pt; margin-top: 13px; margin-bottom: 8px; } "
                + "p { margin-top: 5px; margin-bottom: 12px; } li { margin-bottom: 7px; } "
                + "td, th { padding: 6px; text-align: left; }</style></head><body>" + content + "</body></html>");
        text.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(text);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(20);
        return scroll;
    }

    private static String color(Color value) {
        return String.format("#%06x", value.getRGB() & 0xffffff);
    }

    private static String usage() {
        return "<h2>1. 이어 줄 노트를 고르세요</h2>"
                + "<p><b>노트 하나를 Alt+클릭</b>하면 바로 다음 노트와 연결하거나 해제합니다. "
                + "여러 노트를 선택한 뒤 그중 하나를 <b>Alt+클릭</b>하면 맞닿아 있는 선택 노트 사이를 모두 연결합니다. "
                + "쉼표나 선택하지 않은 노트는 건너뛰지 않습니다.</p>"
                + "<h2>2. 필요 없는 연결은 해제하세요</h2>"
                + "<p><b>Alt+Shift+클릭</b> 또는 오른쪽 메뉴의 <b>‘선택한 노트 사이 이음줄 해제’</b>를 사용하세요. "
                + "여러 연결을 해제할 때는 <b>각 연결의 양쪽 노트</b>를 모두 선택합니다. 한 번의 실행 취소로 되돌릴 수 있습니다.</p>"
                + "<p>복사·잘라내기에서도 양쪽 노트를 함께 선택하면 붙여넣은 곳에 이음줄이 유지됩니다.</p>"
                + "<h2>3. 연결음을 듣고 비교하세요</h2>"
                + "<p><b>이음줄 → 연결음 미리듣기</b>를 켜면 처음 음의 울림을 이어서 재생합니다. "
                + "일반 재생과 비교할 때는 재생을 멈춘 뒤 이 옵션을 끄세요. "
                + "이 옵션을 꺼도 악보에 붙인 &amp;는 남아 있습니다. 이엇꼬의 미리듣기는 게임의 모든 동작을 재현하지는 않습니다.</p>"
                + "<h2>4. 내보내기 전에 전체를 검사하세요</h2>"
                + "<p><b>이음줄 → 전체 트랙 오류 검증</b>을 실행하고, 결과를 두 번 클릭해 해당 위치로 이동하세요. "
                + "내보내기 오류와 음색 경계 주의를 나누어 확인할 수 있습니다. 기존 최적화는 유지하면서 &amp; 연결도 보존합니다.</p>";
    }

    private static String consequences() {
        return "<h2>음이 뭉개지거나 점점 작아져요</h2>"
                + "<p>&amp;는 뒤 음을 매번 새로 타격하지 않고 <b>처음 음의 샘플과 울림을 이어서</b> 음높이를 바꿉니다. "
                + "기타·피아노처럼 소리가 감쇠하는 악기를 길게 이으면 뒤 음이 작아지거나 또렷하게 시작하지 않을 수 있습니다. "
                + "새로 발음해야 하는 곳의 이음줄을 끊고 비교해 보세요. 이런 소리 차이 자체가 내보내기 문법 오류는 아닙니다.</p>"
                + "<h2>주황색 경계와 &amp;△가 보여요</h2>"
                + "<p>주황색 선은 보고서가 측정한 <b>일반음의 음색·샘플 구간 시작</b>입니다. "
                + "그 경계를 넘는 연결은 일반음으로 각각 칠 때와 다른 음색이 들릴 수 있어 주의 표시를 합니다. "
                + "<b>모든 경계에서 옥타브가 바뀐다는 뜻은 아니며, 경계 통과만으로 내보내기 오류가 되지는 않습니다.</b></p>"
                + "<h2>플루트의 옥타브가 달라져요</h2>"
                + "<p>일반음의 경계 보고서와 <b>별도의 게임 플루트 녹음 관측</b>을 구분합니다. "
                + "아래 결과는 <b>v10 · t120 · 각 음 8분음표(48틱) · 맞닿은 두 음만 연결</b>한 조건에서, "
                + "같은 뒤 음을 따로 쳤을 때와 비교한 것입니다.</p>"
                + "<table><tr><th>연결 방향</th><th>두 번째 음의 관측 결과</th></tr>"
                + "<tr><td>o5d → o5d+</td><td>약 1옥타브 낮음</td></tr>"
                + "<tr><td>o5d+ → o5d</td><td>약 1옥타브 높음</td></tr>"
                + "<tr><td>o6d → o6d+</td><td>약 1옥타브 낮음</td></tr>"
                + "<tr><td>o6d+ → o6d</td><td>약 1옥타브 높음</td></tr></table>"
                + "<p>모바일 플루트를 비교할 때는 악기도 <b>‘플루트 (모바일)’</b>를 선택하세요. "
                + "보라색 관측 표시와 툴팁의 조건을 확인하세요. <b>o3b ↔ o4c는 재검증이 필요한 잠정 관측</b>이며 "
                + "보고서의 확정 음색 경계가 아닙니다. 다른 음량·길이·속도나 긴 연결까지 이 결과를 일반화하지 않습니다.</p>"
                + "<h2>검증 결과에 ‘오류’가 있어요</h2>"
                + "<p>이어질 다음 노트가 없거나, 다음 노트와 시간상 맞닿지 않는 연결 등은 실제 이음줄 구조 오류입니다. "
                + "음 길이 표현이나 내보낸 악보의 재검증(Verify) 문제도 별도로 검사합니다. "
                + "<b>전체 트랙 오류 검증</b>에서 위치와 설명을 확인하고, 문제가 된 연결을 해제하거나 노트 위치를 고치세요.</p>"
                + "<p><b>먼저 확인할 순서:</b> 실제 악기와 ‘음색 경계 악기’ 설정 확인 → 연결을 끊은 일반음과 비교 → "
                + "필요한 곳만 다시 연결 → 전체 트랙 검사. 경계가 있다는 이유만으로 음높이를 일괄적으로 한 옥타브 옮기지 마세요.</p>";
    }

    private static JPanel boundaries() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 8, 4, 8));
        JLabel intro = new JLabel("<html>표의 음은 <b>새 음색 구간이 시작하는 음</b>입니다. 피아노 롤과 같은 경계 자료를 표시합니다.</html>");
        panel.add(intro, BorderLayout.NORTH);
        DefaultTableModel model = new DefaultTableModel(boundaryRows(), new String[]{"악기", "음색 경계 (MML)", "기존 음원 이름"}) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model);
        table.getAccessibleContext().setAccessibleName("13종 악기의 보고서 음색 경계");
        table.setRowHeight(Math.max(30, table.getFontMetrics(table.getFont()).getHeight() + 12));
        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(160);
        table.getColumnModel().getColumn(1).setPreferredWidth(370);
        table.getColumnModel().getColumn(2).setPreferredWidth(200);
        JScrollPane tableScroll = new JScrollPane(table);
        tableScroll.setColumnHeaderView(table.getTableHeader());
        panel.add(tableScroll, BorderLayout.CENTER);
        JLabel note = new JLabel("<html>10th 이름의 대응은 하모닉뮤즈 음원 기준입니다. 자동 선택이 맞지 않으면 ‘음색 경계 악기’에서 직접 지정하세요.<br>"
                + "다른 음원에 같은 이름이나 번호가 있어도 같은 경계라고 가정하지 않습니다. 회색 로컬 DLS 선은 별도 자료입니다.</html>");
        note.setBorder(BorderFactory.createEmptyBorder(6, 0, 2, 0));
        panel.add(note, BorderLayout.SOUTH);
        return panel;
    }

    static String[][] boundaryRows() {
        return GameInstrumentBoundaries.profiles().stream().map(profile -> new String[]{
                profile.displayName(),
                Arrays.stream(profile.mmlBoundaries()).mapToObj(MMLNoteEvent::keyToAbsNote)
                        .collect(Collectors.joining(" · ")),
                switch (profile.instrumentKey()) {
                    case "folk-guitar" -> "10th Lute";
                    case "harmonica" -> "10th Ukulele";
                    case "cat-harmonica" -> "10th Mandolin";
                    default -> "";
                }
        }).toArray(String[][]::new);
    }

    private static String evidence() {
        return "<h2>EarlGreyPie님 보고서 요약</h2>"
                + "<p><b>음색 경계 실측 보고서 · 2026-11-01 / 문서 작성자 표기: EarlGreyPie</b></p>"
                + "<p>음높이가 있는 악기 13종을 반음 단위로 다시 측정하고, 배음·음높이·음량·감쇠와 경계 양쪽의 6초 음을 비교한 자료입니다. "
                + "예전 자료에서 11곳이 반음 높게 표시되어 있었으며, 경계 바로 아래 음을 측정하지 않았던 것이 원인이었습니다.</p>"
                + "<p>바이올린 1곳, 플루트 2곳, 샬루모 2곳, 실로폰 2곳, 오르골 2곳, 고양이 하모니카 2곳이 수정되었습니다. "
                + "이엇꼬의 주황색 경계와 앞 표는 이 수정된 값을 사용합니다.</p>"
                + "<h2>어디까지 확인한 자료인가요?</h2>"
                + "<ul><li>보고서의 전체 측정 범위는 MIDI 28~100(MML o1e~o7e)이며, 고양이 하모니카는 o4a~o7e입니다. 북·심벌은 제외했습니다.</li>"
                + "<li>경계 음은 새 구간의 첫 음입니다. 보고서의 MIDI 번호를 이엇꼬의 MML 번호로 변환해 표시하므로 "
                + "숫자 번호를 그대로 악보 음높이로 사용하면 한 옥타브 어긋납니다.</li>"
                + "<li>압축 녹음, 앞 음의 잔향, 짧은 음의 분석 흔들림도 경계처럼 보일 수 있었습니다. "
                + "보고서에서 실로폰 o6f, 샬루모 o2f, 고양이 하모니카 o5c는 별도 경계가 아닌 것으로 정리했습니다.</li></ul>"
                + "<h2>표시와 실제 게임 재생을 구분하세요</h2>"
                + "<p>이 보고서는 <b>일반음의 샘플·음색 경계</b>이며, 모든 악기의 &amp; 옥타브 변화 규칙을 확정한 자료는 아닙니다. "
                + "플루트 연결음 관측은 별도 자료이고, 확인된 두 음·재생 조건에만 해당합니다.</p>"
                + "<p>보고서에 기록된 다른 프로젝트와 BINOTE DLS Pack v0.5의 변경이 현재 설치된 음원까지 자동으로 바꾸었다는 뜻은 아닙니다. "
                + "이 안내와 경계 표시 설정은 악보의 음높이, 저장·최적화·MML 내보내기 내용을 수정하지 않습니다.</p>";
    }
}
