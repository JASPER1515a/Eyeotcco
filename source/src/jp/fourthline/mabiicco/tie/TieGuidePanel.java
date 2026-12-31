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
        JLabel title = new JLabel(text("Slur guide · EarlGreyPie’s measurements", "이음줄 사용 안내 · EarlGreyPie님 보고서 요약", "スラーの使い方・EarlGreyPie 氏の測定報告"));
        title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
        heading.add(title, BorderLayout.NORTH);
        heading.add(new JLabel(text(
                "Learn how to connect notes and read boundary markers.",
                "연결 방법부터 경계 표시까지, 악보를 바꾸지 않고 살펴보세요.",
                "音符のつなぎ方と境界表示の見方を確認できます。")), BorderLayout.CENTER);
        add(heading, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();
        tabs.getAccessibleContext().setAccessibleName(text("Slur guide topics", "이음줄 안내 항목", "スラーガイドの項目"));
        tabs.addTab(text("Add and remove slurs", "연결 · 해제", "スラーの追加・解除"), page(usage()));
        tabs.addTab(text("Sound and troubleshooting", "슬러 소리와 문제 해결", "響きとトラブル対処"), page(consequences()));
        tabs.addTab(text("Instrument boundaries", "악기별 경계", "楽器別の境界"), boundaries());
        tabs.addTab(text("Sources and scope", "자료 · 검증 범위", "資料と検証範囲"), page(evidence()));
        add(tabs, BorderLayout.CENTER);
        setPreferredSize(new Dimension(880, 570));
    }

    public static void show(Window owner) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Use Swing event thread");
        JDialog dialog = new JDialog(owner, text(
                "Slur guide and measurement report",
                "이음줄 사용 안내 · 보고서 요약",
                "スラーの使い方・測定報告"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.add(new TieGuidePanel(), BorderLayout.CENTER);
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 16, 10));
        JButton close = new JButton(text("Close", "닫기", "閉じる"));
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
        return text("""
            <h2>1. Select the notes to connect</h2>
            <p><b>Alt-click a note</b> to add or remove its slur to the next touching note. To connect several pairs, select the notes and Alt-click one of them. Slurs never jump over a rest or an unselected note. On Mac, use Option for Alt.</p>
            <h2>2. Remove unwanted connections</h2>
            <p>Use <b>Alt-Shift-click</b> or the context menu command to remove slurs between selected notes. Select <b>both ends of each slur</b>. One Undo restores the whole operation.</p>
            <p>When copying or cutting, select both ends to keep the slur after pasting.</p>
            <h2>3. Listen to the slur</h2>
            <p>Enable <b>Slurs → Preview slurs</b> to sustain the first note. Stop playback and turn the option off to compare. Disabling preview leaves &amp; in the score. The game may sound different.</p>
            <h2>4. Check the score before export</h2>
            <p>Choose <b>Slurs → Validate all tracks</b>. Double-click a result to visit the affected position. Export errors and timbre boundary notices appear separately. MML optimization preserves &amp; connections.</p>\
            """, """
            <h2>1. 이어 줄 노트를 고르세요</h2>
            <p><b>노트 하나를 Alt+클릭</b>하면 바로 다음 노트와 연결하거나 해제합니다. 여러 노트를 선택한 뒤 그중 하나를 <b>Alt+클릭</b>하면 맞닿아 있는 선택 노트 사이를 모두 연결합니다. 쉼표나 선택하지 않은 노트는 건너뛰지 않습니다. Mac에서는 Alt 대신 Option을 사용하세요.</p>
            <h2>2. 필요 없는 연결은 해제하세요</h2>
            <p><b>Alt+Shift+클릭</b> 또는 오른쪽 메뉴의 <b>‘선택한 노트 사이 이음줄 해제’</b>를 사용하세요. 여러 연결을 해제할 때는 <b>각 연결의 양쪽 노트</b>를 모두 선택합니다. 한 번의 실행 취소로 되돌릴 수 있습니다.</p>
            <p>복사·잘라내기에서도 양쪽 노트를 함께 선택하면 붙여넣은 곳에 이음줄이 유지됩니다.</p>
            <h2>3. 연결음을 듣고 비교하세요</h2>
            <p><b>이음줄 → 연결음 미리듣기</b>를 켜면 처음 음의 울림을 이어서 재생합니다. 일반 재생과 비교할 때는 재생을 멈춘 뒤 이 옵션을 끄세요. 이 옵션을 꺼도 악보에 붙인 &amp;는 남아 있습니다. 이엇꼬의 미리듣기는 게임의 모든 동작을 재현하지는 않습니다.</p>
            <h2>4. 내보내기 전에 전체를 검사하세요</h2>
            <p><b>이음줄 → 전체 트랙 오류 검증</b>을 실행하고, 결과를 두 번 클릭해 해당 위치로 이동하세요. 내보내기 오류와 음색 경계 주의를 나누어 확인할 수 있습니다. 기존 최적화는 유지하면서 &amp; 연결도 보존합니다.</p>\
            """, """
            <h2>1. つなぐ音符を選ぶ</h2>
            <p><b>音符を Alt＋クリック</b>すると、直後に接する音符とのスラーを切り替えます。複数の音符を選び、そのうちの1音を Alt＋クリックすると、選択内で接するすべての音符がつながります。休符や未選択の音符を飛び越えることはありません。Mac では Alt の代わりに Option を使います。</p>
            <h2>2. 不要なスラーを解除する</h2>
            <p><b>Alt＋Shift＋クリック</b>、または右クリックメニューで選択音符間のスラーを解除します。複数のスラーを解除するときは、<b>各スラーの両端の音符</b>を選択してください。1回の「元に戻す」で操作全体を戻せます。</p>
            <p>コピー・切り取りでも、両端の音符を選べば貼り付け先にスラーが引き継がれます。</p>
            <h2>3. スラーを聴き比べる</h2>
            <p><b>スラー → スラーを試聴</b>を有効にすると、最初の音の響きが続きます。通常再生と比較するには、再生を停止してから無効にします。試聴を無効にしても楽譜の &amp; は残ります。ゲーム内とは聴こえ方が異なる場合があります。</p>
            <h2>4. 書き出し前に楽譜を検証する</h2>
            <p><b>スラー → 全トラックを検証</b>を実行します。結果をダブルクリックすると該当箇所へ移動します。書き出しエラーと音色境界の注意を区別して確認できます。最適化の際も &amp; は保持されます。</p>\
            """);
    }

    private static String consequences() {
        return text("""
            <h2>Ties and slurs</h2>
            <p><code>c4&amp;c4</code> ties two notes of the same pitch into a longer note. <code>c4&amp;d4</code> slurs two different pitches. The second pitch sounds without a fresh attack, which can give the transition a slide-like effect.</p>
            <h2>The sound fades before the slur ends</h2>
            <p>A slur uses the first note’s sound for the whole chain, so its sustain limit still applies as the pitch changes. With a long mandolin slur, the sound can fade out before the last written note. The sustain can vary by instrument and register, and some higher notes can fade sooner. End the slur where you need a fresh attack.</p>
            <h2>The volume stays at the first note’s setting</h2>
            <p>In the game, <code>v15c&amp;v8d&amp;e</code> uses <code>v15</code> throughout the slur. The volume command takes effect on the next separately sounded note. With <code>v15c&amp;d v8e</code>, <code>e</code> starts at <code>v8</code>. To approximate a fade-out, make shorter slurs and lower the first note’s volume in each group. Each new group starts with a fresh attack.</p>
            <p>Mobile pitched instruments use the starting volume in preview. With <code>v15c&amp;v0de</code>, the slurred <code>d</code> keeps the original gain and the separate <code>e</code> is silent. With <code>v0c&amp;v15de</code>, the first two notes are silent and <code>e</code> sounds. In-game flute recordings confirm the behavior for positive volume changes. The preview applies the same rule to other instruments and to zero volume. Equivalent in-game measurements are still pending.</p>
            <p>To hear how long a sound lasts, start playback at or before the first note of the slur. Seeking into a sustained sample starts the sample again at the cursor. The decay you hear is that of the selected soundbank.</p>
            <p>The optional Eopneunbyeol Sound Pack covers 13 pitched instruments, bass drum and cymbals. The ordinary instrument recordings capture playback of the original sound files. Selected flute and piano passages also use in-game recordings. If a score uses an instrument marked <b>no preview recording</b>, add a DLS containing it to the DLS settings.</p>
            <h2>Reading the slur curves</h2>
            <p>Blue curves link notes. Orange marks a timbre boundary and violet marks a measured flute result. Point to a curve or its first note to see details in the status bar.</p>
            <p>Orange lines mark timbre boundaries. A slur crossing one can sound different from playing the notes separately. A crossing alone does not block export, and only some crossings produce an octave shift.</p>
            <h2>The flute changes octave</h2>
            <p>Flute slurs were tested in separate in-game recordings. The second note of a slurred pair was compared with the same note played on its own. Tests used <b>v10, t120 and two touching eighth notes (48 ticks each)</b>.</p>
            <table><tr><th>Direction</th><th>Second note</th></tr>
            <tr><td>o5d → o5d+</td><td>About an octave lower</td></tr><tr><td>o5d+ → o5d</td><td>About an octave higher</td></tr>
            <tr><td>o6d → o6d+</td><td>About an octave lower</td></tr><tr><td>o6d+ → o6d</td><td>About an octave higher</td></tr></table>
            <p>Select the <b>mobile flute</b> to compare these notes. A player also confirmed a timbre boundary between <b>o3b and o4c</b>. The editor marks it at o4c and checks slurs crossing it in either direction. The four recorded octave shifts above apply only to the listed pairs and conditions.</p>
            <h2>Validation reports an error</h2>
            <p>Check whether each slur has a target note and whether the notes touch. Validation also checks note lengths and whether the exported score can be read back correctly. Choose <b>Validate all tracks</b>, inspect the location and either remove the slur or adjust the notes.</p>
            <p>Check the instrument and the timbre boundary instrument, compare with separate notes, reconnect only the required pairs, then validate all tracks. A boundary marker alone is no reason to transpose a passage.</p>\
            """, """
            <h2>붙임줄과 슬러</h2>
            <p><code>c4&amp;c4</code>처럼 같은 높이의 음을 이으면 한 음의 길이가 늘어납니다. <code>c4&amp;d4</code>처럼 다른 높이의 음을 이으면 처음 소리가 이어진 채 음높이가 바뀝니다. 두 번째 음을 새로 발음하는 소리가 생략되어 슬라이드처럼 들릴 수 있습니다.</p>
            <h2>슬러가 끝나기 전에 소리가 작아지거나 사라져요</h2>
            <p>슬러로 이은 구간 전체가 처음 한 번 발음한 소리의 지속 시간에 영향을 받습니다. 만돌린에서 여러 음을 길게 이으면 악보의 마지막 음까지 가기 전에 소리가 사라질 수 있습니다. 지속 시간은 악기와 음역에 따라 다르며, 일부 고음에서는 소리가 더 빨리 사라질 수 있습니다. 다시 발음할 위치에서 이음줄을 끊어 주세요.</p>
            <h2>슬러 중간에서 볼륨을 바꿔도 첫 음의 볼륨이 유지돼요</h2>
            <p>게임에서 <code>v15c&amp;v8d&amp;e</code>를 연주하면 슬러 전체에 첫 음의 볼륨 값인 <code>v15</code>가 적용됩니다. 중간에 지정한 볼륨은 다음에 따로 발음하는 음부터 적용됩니다. <code>v15c&amp;d v8e</code>처럼 끊으면 <code>e</code>부터 <code>v8</code>로 시작합니다. 페이드아웃처럼 들리게 하려면 슬러를 짧게 나눈 뒤 각 묶음의 첫 음 볼륨을 단계적으로 낮춰 보세요. 묶음이 바뀔 때는 소리가 새로 시작됩니다.</p>
            <p>모바일 선율 악기 미리듣기도 첫 음의 볼륨을 따릅니다. <code>v15c&amp;v0de</code>에서는 슬러로 이은 <code>d</code>까지 원래 세기로 울리고 따로 치는 <code>e</code>부터 무음입니다. <code>v0c&amp;v15de</code>에서는 처음 두 음이 모두 무음이고 <code>e</code>에서 소리가 납니다. 게임 녹음으로 비교한 범위는 플루트에서 0보다 큰 볼륨끼리 바꾼 경우입니다. 다른 악기와 <code>v0</code>에도 같은 규칙을 적용하며, 이 조건의 게임 실측값은 아직 없습니다.</p>
            <p>발음 길이를 비교할 때는 슬러의 첫 음이나 그 앞에서 재생하세요. 이어지는 소리 중간에서 재생을 시작하면 커서 위치에서 샘플이 처음부터 울립니다. 미리듣기의 감쇠 시간은 선택한 음원에 따라 달라집니다.</p>
            <p>별도로 설치하는 없는별 사운드팩에는 원음 파일을 재생한 소리를 녹음해 만든 선율 악기 13종과 큰북·심벌즈가 들어 있습니다. 플루트와 피아노의 일부 구간에는 게임 연주를 녹음한 소리도 사용합니다. 악기에 <b>미리듣기 녹음 없음</b>이 표시되면 해당 악기의 DLS를 음원 설정에 추가해 들어 보세요.</p>
            <h2>이음줄 색과 음색 경계</h2>
            <p>파란 곡선은 일반 연결, 주황색은 음색 경계를 넘는 연결, 보라색은 게임에서 옥타브 변화를 실측한 플루트 연결입니다. 곡선이나 앞 음에 마우스를 올리면 아래 상태 표시줄에서 세부 정보를 볼 수 있습니다.</p>
            <p>주황색 선은 음색 경계입니다. 그 경계를 넘는 연결은 일반음으로 각각 칠 때와 다른 음색이 들릴 수 있어 주의 표시를 합니다. 경계 통과만으로 내보내기 오류가 되지는 않으며, 옥타브 변화는 일부 조건에서만 확인되었습니다.</p>
            <h2>플루트의 옥타브가 달라져요</h2>
            <p>일반음의 경계 보고서와 <b>별도의 게임 플루트 녹음 관측</b>을 구분합니다. 아래 결과는 <b>v10 · t120 · 각 음 8분음표(48틱) · 맞닿은 두 음만 연결</b>한 조건에서, 같은 뒤 음을 따로 쳤을 때와 비교한 것입니다.</p>
            <table><tr><th>연결 방향</th><th>두 번째 음의 관측 결과</th></tr>
            <tr><td>o5d → o5d+</td><td>약 1옥타브 낮음</td></tr>
            <tr><td>o5d+ → o5d</td><td>약 1옥타브 높음</td></tr>
            <tr><td>o6d → o6d+</td><td>약 1옥타브 낮음</td></tr>
            <tr><td>o6d+ → o6d</td><td>약 1옥타브 높음</td></tr></table>
            <p>비교할 때는 <b>‘플루트 (모바일)’</b>를 선택하세요. <b>o3b와 o4c 사이</b>에서도 플레이어가 음색 한계를 확인했습니다. 이엇꼬는 o4c에 경계를 표시하고 양방향으로 이 경계를 넘는 이음줄을 판정합니다. 위 표의 옥타브 변화량은 녹음한 네 가지 연결과 해당 연주 조건에만 적용됩니다.</p>
            <h2>검증 결과에 ‘오류’가 있어요</h2>
            <p>이어질 다음 노트가 없거나, 다음 노트와 시간상 맞닿지 않는 연결 등은 실제 이음줄 구조 오류입니다. 음 길이 표현이나 내보낸 악보의 재검증(Verify) 문제도 별도로 검사합니다. <b>전체 트랙 오류 검증</b>에서 위치와 설명을 확인하고, 문제가 된 연결을 해제하거나 노트 위치를 고치세요.</p>
            <p><b>먼저 확인할 순서:</b> 실제 악기와 ‘음색 경계 악기’ 설정 확인 → 연결을 끊은 일반음과 비교 → 필요한 곳만 다시 연결 → 전체 트랙 검사. 경계가 있다는 이유만으로 음높이를 일괄적으로 한 옥타브 옮기지 마세요.</p>\
            """, """
            <h2>タイとスラー</h2>
            <p><code>c4&amp;c4</code> のように同じ音高をつなぐと、タイで一音の長さが伸びます。<code>c4&amp;d4</code> のように異なる音高をつなぐと、最初の響きを保ったまま音高が変わります。2音目の立ち上がりが省かれ、スライドのように聴こえることがあります。</p>
            <h2>スラーが終わる前に音が小さくなる、または消える</h2>
            <p>スラー全体が最初の一度の発音を使うため、音高が変わっても持続時間の制限を受けます。マンドリンで長くつなぐと、楽譜上の最後の音符に届く前に音が消えることがあります。持続時間は楽器と音域によって異なり、高音では早く消えることもあります。改めて発音させたい位置でスラーを切ってください。</p>
            <h2>スラーの途中で音量を変えても、最初の音量が続く</h2>
            <p>ゲーム内では <code>v15c&amp;v8d&amp;e</code> のスラー全体が <code>v15</code> で鳴ります。途中の音量指定は次に独立して発音する音から適用されます。<code>v15c&amp;d v8e</code> のように区切ると <code>e</code> は <code>v8</code> で始まります。フェードアウトに近づけるには、短いスラーに分けて各グループの最初の音量を段階的に下げます。グループの先頭では新たに発音します。</p>
            <p>モバイル版の旋律楽器の試聴でも、最初の音量が続きます。<code>v15c&amp;v0de</code> では、スラーでつながった <code>d</code> まで元の音量で鳴り、独立した <code>e</code> は無音になります。<code>v0c&amp;v15de</code> では最初の2音が無音になり、<code>e</code> で音が出ます。ゲーム内録音で比較したのは、フルートの音量を正の値の間で変更した場合です。他の楽器と <code>v0</code> にも同じ規則を適用していますが、これらの条件のゲーム内測定値はまだありません。</p>
            <p>音の長さを比べるときは、スラーの先頭かその前から再生してください。持続音の途中から再生すると、カーソル位置でサンプルが最初から鳴ります。試聴時の減衰時間は選んだ音源によって変わります。</p>
            <p>別途インストールする Eopneunbyeol サウンドパックでは、旋律楽器13種と大太鼓・シンバルの元の音声ファイルを再生し、その出力を録音しています。フルートとピアノの一部にはゲーム内演奏の録音も使用しています。<b>試聴用録音なし</b> と表示される楽器は、その楽器を収録した DLS を音源設定に追加すると試聴できます。</p>
            <h2>スラーの色と音色境界</h2>
            <p>通常は青、音色境界をまたぐとオレンジ、ゲーム内で実測したフルートの接続は紫で表示します。曲線か前の音にポインターを置くと下部に詳細が表示されます。</p>
            <p>オレンジの線は音色境界を示します。境界をまたぐと、各音を単独で鳴らしたときと音色が異なる場合があります。境界をまたぐだけで書き出しエラーになることはなく、オクターブ変化が確認されたのは一部の条件のみです。</p>
            <h2>フルートのオクターブが変わる</h2>
            <p>通常音の境界報告とは別に、ゲーム内でフルートのスラーを録音し、後ろの音を単独で鳴らした場合と比較しました。測定条件は<b>v10、t120、接する8分音符（各48ティック）を2音だけ接続</b>です。</p>
            <table><tr><th>接続方向</th><th>2音目の観測結果</th></tr>
            <tr><td>o5d → o5d+</td><td>約1オクターブ低い</td></tr><tr><td>o5d+ → o5d</td><td>約1オクターブ高い</td></tr>
            <tr><td>o6d → o6d+</td><td>約1オクターブ低い</td></tr><tr><td>o6d+ → o6d</td><td>約1オクターブ高い</td></tr></table>
            <p>比較するときは<b>モバイル版のフルート</b>を選んでください。<b>o3b と o4c の間</b>にも音色境界があることがプレイヤーにより確認されました。エディターは o4c に境界を表示し、どちらの方向にまたいでもスラーを判定します。上の表のオクターブ差は、録音した4組の音符とその演奏条件に限られます。</p>
            <h2>検証結果にエラーがある</h2>
            <p>接続先がない、両端の音符が接していない、といったスラーの構造エラーを確認してください。音価や、書き出した MML を再読み込みした際の一致も検証します。<b>全トラックを検証</b>から該当箇所と説明を確認し、スラーを外すか音符の位置を修正します。</p>
            <p>実際の楽器と音色境界の楽器を確認し、スラーを外した音と比較してから、必要な箇所だけつなぎ直して全トラックを検証してください。境界線だけを理由に音高を一律に1オクターブずらす必要はありません。</p>\
            """);
    }

    private static JPanel boundaries() {
        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(10, 8, 4, 8));
        JLabel intro = new JLabel(text(
                "<html>Each note in the table is <b>the first note of a new timbre zone</b>. These are the boundaries shown on the piano roll.</html>",
                "<html>표의 음은 <b>새 음색 구간이 시작하는 음</b>입니다. 피아노 롤과 같은 경계 자료를 표시합니다.</html>",
                "<html>表の音は<b>新しい音色区間の最初の音</b>です。ピアノロールと同じ境界データを表示します。</html>"));
        panel.add(intro, BorderLayout.NORTH);
        DefaultTableModel model = new DefaultTableModel(boundaryRows(), new String[]{text("Instrument", "악기", "楽器"), text("Timbre boundaries (MML)", "음색 경계 (MML)", "音色境界（MML）"), text("Soundbank name", "기존 음원 이름", "音源上の名称")}) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model);
        table.getAccessibleContext().setAccessibleName(text("Timbre boundaries for 13 instruments", "13종 악기의 음색 경계", "13種類の楽器の音色境界"));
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
        JLabel note = new JLabel(text(
                "<html>The 10th names refer to the soundbank used for the measurements. If automatic selection is incorrect, choose a Timbre boundary instrument manually.<br>",
                "<html>10th 이름은 측정에 사용한 음원의 악기 이름입니다. 자동 선택이 맞지 않으면 ‘음색 경계 악기’에서 직접 지정하세요.<br>",
                "<html>「10th」は測定に使用した音源上の楽器名です。自動選択が合わない場合は「音色境界の楽器」で手動指定してください。<br>")
                + text(
                        "Matching names or numbers in another soundbank do not establish matching boundaries. Gray lines show the local DLS zones.</html>",
                        "다른 음원에 같은 이름이나 번호가 있어도 같은 경계라고 가정하지 않습니다. 회색 로컬 DLS 선은 별도 자료입니다.</html>",
                        "別の音源で名前や番号が同じでも、境界が一致するとは限りません。灰色の線はローカル DLS のゾーンです。</html>"));
        note.setBorder(BorderFactory.createEmptyBorder(6, 0, 2, 0));
        panel.add(note, BorderLayout.SOUTH);
        return panel;
    }

    static String[][] boundaryRows() {
        return GameInstrumentBoundaries.profiles().stream().map(profile -> new String[]{
                profile.displayName(),
                boundaryList(profile),
                switch (profile.instrumentKey()) {
                    case "folk-guitar" -> "10th Lute";
                    case "harmonica" -> "10th Ukulele";
                    case "cat-harmonica" -> "10th Mandolin";
                    default -> "";
                }
        }).toArray(String[][]::new);
    }

    static String boundaryList(GameInstrumentBoundaries.Profile profile) {
        return Arrays.stream(profile.mmlBoundaries()).mapToObj(boundary -> {
            String note = MMLNoteEvent.keyToAbsNote(boundary);
            return profile.isUserConfirmedBoundary(boundary)
                    ? note + text(" (player-confirmed)", " (사용자 확인)", "（プレイヤー確認）")
                    : note;
        }).collect(Collectors.joining(" · "));
    }

    private static String evidence() {
        return text("""
            <h2>EarlGreyPie’s measurement report</h2>
            <p><b>Timbre boundary measurements · November 1, 2026 · Author: EarlGreyPie</b></p>
            <p>The report remeasured 13 pitched instruments semitone by semitone, comparing overtones, pitch, volume, decay and six-second notes on both sides of each boundary. Earlier measurements placed 11 boundaries a semitone too high because the note directly below had not been measured.</p>
            <p>Revisions: violin (1), flute (2), chalumeau (2), xylophone (2), music box (2) and cat harmonica (2). The orange lines and the instrument table use these corrected values.</p>
            <h2>Measurement range</h2>
            <ul><li>MIDI 28–100 (MML o1e–o7e), except cat harmonica (o4a–o7e). Drums and cymbals were excluded.</li>
            <li>Each boundary is the first note of a new zone. The report’s MIDI numbers are converted to the editor’s MML numbering. Using them directly as MML numbers would place notes an octave too high.</li>
            <li>Recording compression, lingering resonance and uncertainty when analyzing short notes can resemble boundaries. Xylophone o6f, chalumeau o2f and cat harmonica o5c were ruled out as distinct boundaries.</li></ul>
            <h2>Interpreting the markers</h2>
            <p>The report measures sample and timbre boundaries for ordinary notes. The flute boundary at o4c was confirmed separately by a player. The recorded octave shifts apply only to the tested pairs at o5d+ and o6d+ under the listed conditions.</p>
            <p>Changes to other projects or BINOTE DLS Pack v0.5 mentioned in the report do not automatically update your installed soundbank. The guide and display settings leave note pitches, saved scores, optimization and MML output unchanged.</p>\
            """, """
            <h2>EarlGreyPie님 보고서 요약</h2>
            <p><b>음색 경계 실측 보고서 · 2026-11-01 / 문서 작성자 표기: EarlGreyPie</b></p>
            <p>음높이가 있는 악기 13종을 반음 단위로 다시 측정하고, 배음·음높이·음량·감쇠와 경계 양쪽의 6초 음을 비교한 자료입니다. 예전 자료에서 11곳이 반음 높게 표시되어 있었으며, 경계 바로 아래 음을 측정하지 않았던 것이 원인이었습니다.</p>
            <p>바이올린 1곳, 플루트 2곳, 샬루모 2곳, 실로폰 2곳, 오르골 2곳, 고양이 하모니카 2곳이 수정되었습니다. 이엇꼬의 주황색 경계와 앞 표는 이 수정된 값을 사용합니다.</p>
            <h2>어디까지 확인한 자료인가요?</h2>
            <ul><li>보고서의 전체 측정 범위는 MIDI 28~100(MML o1e~o7e)이며, 고양이 하모니카는 o4a~o7e입니다. 북·심벌은 제외했습니다.</li>
            <li>경계 음은 새 구간의 첫 음입니다. 보고서의 MIDI 번호를 이엇꼬의 MML 번호로 변환해 표시하므로 숫자 번호를 그대로 악보 음높이로 사용하면 한 옥타브 어긋납니다.</li>
            <li>압축 녹음, 앞 음의 잔향, 짧은 음의 분석 흔들림도 경계처럼 보일 수 있었습니다. 보고서에서 실로폰 o6f, 샬루모 o2f, 고양이 하모니카 o5c는 별도 경계가 아닌 것으로 정리했습니다.</li></ul>
            <h2>표시와 실제 게임 재생을 구분하세요</h2>
            <p>이 보고서는 <b>일반음의 샘플·음색 경계</b>이며, 모든 악기의 &amp; 옥타브 변화 규칙을 확정한 자료는 아닙니다. 플루트 o4c 경계는 사용자가 별도로 확인했습니다. 녹음으로 확인된 옥타브 변화량은 o5d+·o6d+에서 측정한 음 쌍과 연주 조건에만 해당합니다.</p>
            <p>보고서에 기록된 다른 프로젝트와 BINOTE DLS Pack v0.5의 변경이 현재 설치된 음원까지 자동으로 바꾸었다는 뜻은 아닙니다. 이 안내와 경계 표시 설정은 악보의 음높이, 저장·최적화·MML 내보내기 내용을 수정하지 않습니다.</p>\
            """, """
            <h2>EarlGreyPie 氏の測定報告</h2>
            <p><b>音色境界の実測報告 · 2026年11月1日 · 著者：EarlGreyPie</b></p>
            <p>音高をもつ13種類の楽器を半音単位で再測定し、倍音・音高・音量・減衰と、境界前後の6秒間の音を比較した資料です。以前の測定では境界の直下の音を測っていなかったため、11箇所が半音高く表示されていました。</p>
            <p>修正箇所はバイオリン1、フルート2、シャリュモー2、木琴2、オルゴール2、ネコのハーモニカ2です。オレンジの線と楽器一覧には修正後の値を使用しています。</p>
            <h2>測定範囲</h2>
            <ul><li>MIDI 28～100（MML o1e～o7e）で、ネコのハーモニカは o4a～o7e です。太鼓・シンバルは対象外です。</li>
            <li>境界音は新しい区間の最初の音です。報告書の MIDI 番号をエディターの MML 番号に変換して表示します。MIDI 番号をそのまま MML 番号に使うと1オクターブ高くなります。</li>
            <li>圧縮録音、前の音の残響、短い音の解析誤差が境界に見える場合があります。木琴の o6f、シャリュモーの o2f、ネコのハーモニカの o5c は独立した境界ではないと判断されました。</li></ul>
            <h2>表示とゲーム内再生</h2>
            <p>この報告書は通常音のサンプル・音色境界を測定したものです。フルートの o4c の境界はプレイヤーが別途確認しました。録音で確認したオクターブ差は、o5d+ と o6d+ で測定した音の組み合わせと演奏条件に限られます。</p>
            <p>報告書に記載された他のプロジェクトや BINOTE DLS Pack v0.5 の変更は、現在インストールされている音源に自動では反映されません。ガイドや表示設定によって、楽譜の音高・保存内容・最適化・MML 書き出し結果が変わることはありません。</p>\
            """);
    }
}
