/*
 * Copyright (C) 2022-2026 たんらる
 */

package jp.fourthline.mabiicco.ui.mml;

import static jp.fourthline.mabiicco.AppLanguage.text;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JScrollPane;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.SafeFileSave;
import jp.fourthline.mabiicco.tie.ScoreValidation;
import jp.fourthline.mabiicco.tie.ScoreValidationDialog;
import jp.fourthline.mabiicco.ui.MainFrame;
import jp.fourthline.mabiicco.ui.UIUtils;
import jp.fourthline.mabiicco.ui.table.PartListTable;
import jp.fourthline.mmlTools.MMLConverter;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.core.MMLTickTable.Switch;


public final class MMLExportPanel extends JPanel implements ActionListener {
	private static final long serialVersionUID = -1504636951822574399L;
	private PartListTable table;
	private final JDialog dialog;
	private final Frame parentFrame;
	private final MMLScore score;
	private final Supplier<File> fileSupplier;

	private final Dimension prefSize = new Dimension(480, 420);
	private final JLabel outputTextCountLabel = new JLabel();
	private final JLabel outputLimitLabel = new JLabel();
	private String outputText;
	private JButton fileExportButton;
	private JButton copyButton;

	private final JButton errDetailButton = new JButton(AppResource.appText("Err Detail"));
	private List<ScoreValidation.Issue> exportIssues = List.of();

	private final JCheckBox allowNopt = new JCheckBox(AppResource.appText("mml.export.options.allowNopt"));

	/**
	 * エクスポートパネルを生成する
	 * @param parentFrame
	 * @param score
	 * @param mmlManager
	 */
	public MMLExportPanel(Frame parentFrame, MMLScore score, Supplier<File> fileSupplier) {
		this.dialog = new JDialog(parentFrame, AppResource.appText("mml.export"), true);
		this.score = score;
		this.parentFrame = parentFrame;
		this.fileSupplier = fileSupplier;
		initializePanel(score.getTrackList());
	}

	private void initializePanel(List<MMLTrack> trackList) {
		setLayout(new BorderLayout());
		JPanel buttonPanel = new JPanel();
		JPanel p = new JPanel(new BorderLayout(0, 8));
		p.setBorder(new EmptyBorder(10, 12, 8, 12));

		// button panel (south)
		fileExportButton = new JButton(AppResource.appText("mml.export.file"));
		fileExportButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(fileExportButton);
		fileExportButton.addActionListener((t) -> exportFileMMLTrack());

		copyButton = new JButton(AppResource.appText("mml.export.clipboard"));
		copyButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(copyButton);
		copyButton.addActionListener(t -> exportClipboardMMLTrack());

		errDetailButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(errDetailButton);
		errDetailButton.setText(text("Show error location", "오류 위치 보기", "エラー位置を表示"));
		errDetailButton.setToolTipText(text("Show export errors and their locations in the selected part.",
		        "현재 선택한 파트의 내보내기 오류와 위치를 확인합니다.",
		        "選択したパートの書き出しエラーと位置を表示します。"));
		errDetailButton.addActionListener(event -> showExportIssues());
		errDetailButton.setEnabled(false);

		JButton closeButton = new JButton(AppResource.appText("mml.output.closeButton"));
		closeButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(closeButton);
		closeButton.setFocusable(false);
		closeButton.addActionListener((t) -> dialog.setVisible(false));

		// track table (center)
		JScrollPane scrollPane = new JScrollPane();
		p.add(scrollPane, BorderLayout.CENTER);

		UIUtils.dialogCloseAction(dialog);

		// format panel (north)
		JPanel formatPanel = new JPanel();
		formatPanel.setLayout(new BoxLayout(formatPanel, BoxLayout.Y_AXIS));
		formatPanel.setBorder(new EmptyBorder(0, 10, 0, 10));
		var typeMb = new MMLConverterSelectButton("mml.export.mabi_mobile", () -> new MMLConverter(Switch.MB), "mml.export.mabi_mobile_done");
		formatPanel.add(typeMb);
		ButtonGroup buttonGroup = new ButtonGroup();
		buttonGroup.add(typeMb);

		typeMb.addActionListener(this);

		typeMb.setSelected(true);
		sup = typeMb;

		table = new PartListTable(trackList, true, 6, false);
		scrollPane.setViewportView(table);

		JPanel counts = new JPanel(new java.awt.GridLayout(2, 1, 0, 4));
		counts.add(outputTextCountLabel);
		counts.add(outputLimitLabel);
		p.add(counts, BorderLayout.SOUTH);

		table.setDefaultEditor(Object.class, null);
		table.addPropertyChangeListener(t -> updateText());

		// Option
		var optionPanel = UIUtils.createTitledPanel("mml.export.options");
		optionPanel.setLayout(new BoxLayout(optionPanel, BoxLayout.Y_AXIS));
		optionPanel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(2, 20, 2, 20), optionPanel.getBorder()));
		optionPanel.add(allowNopt);
		allowNopt.setSelected(true);
		allowNopt.setFocusable(false);
		allowNopt.addActionListener(t -> updateText());
		var wP = new JPanel(new BorderLayout());
		wP.add(formatPanel, BorderLayout.CENTER);
		wP.add(optionPanel, BorderLayout.SOUTH);

		// panel
		add(buttonPanel, BorderLayout.SOUTH);
		add(p, BorderLayout.CENTER);
		add(wP, BorderLayout.NORTH);

		// 初回更新
		updateText();
	}

	public static class MMLConverterSelectButton extends JRadioButton {
		private static final long serialVersionUID = -6467870455274074888L;
		private final Supplier<MMLConverter> converter;
		private final String doneMessage;
		public MMLConverterSelectButton(String name, Supplier<MMLConverter> converter, String doneMessage) {
			super(AppResource.appText(name));
			this.converter = converter;
			this.doneMessage = AppResource.appText(doneMessage);
		}
	}

	private String lengthText(String mml) {
		StringBuilder sb = new StringBuilder();
		var lengths = MobileExportLimit.partLengths(mml);
			for (int i = 0; i < lengths.length; i++) {
				if (i != 0) {
					sb.append(", ");
				}
				sb.append(lengths[i]);
			}
		return sb.toString();
	}

	private void updateText() {
		var list = table.getCheckedEventList();
		table.repaint();

		if (sup != null) {
			// Convert a detached copy of this exact selection. Validation must not
			// normalize live ties or clear another track's red error markers.
			var result = ScoreValidation.validateMobileExport(score, list, allowNopt.isSelected());
			exportIssues = result.issues();
			outputText = result.text() == null ? "" : result.text();
			boolean valid = exportIssues.stream().noneMatch(issue -> issue.severity() == ScoreValidation.Severity.ERROR);
			errDetailButton.setEnabled(!exportIssues.isEmpty());
			outputTextCountLabel.setText(valid ? lengthText(outputText) : text("Export error — click Show error location", "내보내기 오류 — 오류 위치 보기를 누르세요", "書き出しエラー：エラー位置を表示してください"));
			var lengths = MobileExportLimit.partLengths(outputText);
			var over = new java.util.ArrayList<String>();
			for (int i = 0; i < lengths.length; i++) if (lengths[i] > MobileExportLimit.MAX_CHARACTERS)
				over.add(Integer.toString(i + 1));
			boolean fits = MobileExportLimit.canExport(outputText);
			String limitMessage = !over.isEmpty()
					? text("Part %s exceeds 2,400. Split it into scorebook pages.", "%s번 탭이 2,400자를 넘습니다. 악보집에서 분할해 주세요.", "%s パートが2400文字を超えます。楽譜集で分割してください。")
							.formatted(String.join(", ", over))
					: text("Actual copied characters · up to 2,400 per part", "실제 복사 글자 수 · 탭마다 최대 2,400자", "実際のコピー文字数・各パート2400文字まで");
			outputLimitLabel.setText(limitMessage);
			outputLimitLabel.setToolTipText(limitMessage);
			var errorColor = UIManager.getColor("Eyeotcco.error");
			outputLimitLabel.setForeground(over.isEmpty() || errorColor == null
					? UIManager.getColor("Label.foreground") : errorColor);

			// 出力できるものがない場合は出力系ボタンを無効にする
			boolean b = !list.isEmpty() && fits && valid;
			fileExportButton.setEnabled(b);
			copyButton.setEnabled(b);
			fileExportButton.setToolTipText(over.isEmpty() ? null : limitMessage);
			copyButton.setToolTipText(over.isEmpty() ? null : limitMessage);
		}
	}

	private void showExportIssues() {
		if (exportIssues.isEmpty()) return;
		if (parentFrame instanceof MainFrame owner) {
			var selected = table.getCheckedEventList();
			int checkedTracks = 0;
			for (var track : score.getTrackList()) {
				if (track.getMMLEventList().stream().anyMatch(part -> selected.stream().anyMatch(item -> item == part)))
					checkedTracks++;
			}
			dialog.dispose();
			ScoreValidationDialog.showResult(parentFrame, owner.getMMLSeqView(),
					new ScoreValidation.Result(exportIssues, checkedTracks, selected.size()));
		} else {
			String detail = exportIssues.stream().map(ScoreValidation.Issue::message)
					.collect(java.util.stream.Collectors.joining("\n"));
			JOptionPane.showMessageDialog(dialog, detail, text("Export error", "내보내기 오류", "書き出しエラー"), JOptionPane.ERROR_MESSAGE);
		}
	}

	private void exportFileMMLTrack() {
		if (!MobileExportLimit.canExport(outputText) || exportIssues.stream().anyMatch(i -> i.severity() == ScoreValidation.Severity.ERROR)) return;
		boolean loop = true;
		File file = fileSupplier.get();
		while (loop && (file != null)) {
			try {
				SafeFileSave.write(file.toPath(), outputText.getBytes(StandardCharsets.UTF_8));
				JOptionPane.showMessageDialog(parentFrame, sup.doneMessage + "\n"+file.getAbsolutePath());
				loop = false;
			} catch (IOException e) {
				String message = e.getLocalizedMessage();
				message += "\n" + AppResource.appText("mml.export.retry");
				int ret = JOptionPane.showConfirmDialog(parentFrame, message, text("Save error", "저장 오류", "保存エラー"),
						JOptionPane.YES_NO_OPTION, JOptionPane.ERROR_MESSAGE);
				if (!shouldRetryExport(ret)) {
					loop = false;
				}
			}
		}
	}

	static boolean shouldRetryExport(int response) {
		return response == JOptionPane.YES_OPTION;
	}

	private void exportClipboardMMLTrack() {
		if (!MobileExportLimit.canExport(outputText) || exportIssues.stream().anyMatch(i -> i.severity() == ScoreValidation.Severity.ERROR)) return;
		MMLOutputPanel.copyToClipboard(parentFrame, outputText, AppResource.appText("mml.output.done"));
	}

	@Override
	public Dimension getPreferredSize() {
		return prefSize;
	}

	/**
	 * ダイアログを表示する.
	 */
	public void showDialog() {
		dialog.getContentPane().add(this);
		dialog.pack();
		dialog.setResizable(false);
		dialog.setLocationRelativeTo(parentFrame);
		dialog.setVisible(true);
	}

	private MMLConverterSelectButton sup;
	@Override
	public void actionPerformed(ActionEvent e) {
		var source = e.getSource();
		if (source instanceof MMLConverterSelectButton s) {
			sup = s;
			updateText();
		}
	}
}
