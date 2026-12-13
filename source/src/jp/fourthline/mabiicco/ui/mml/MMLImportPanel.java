/*
 * Copyright (C) 2014-2023 たんらる
 */

package jp.fourthline.mabiicco.ui.mml;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.Insets;
import java.util.List;

import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JButton;
import javax.swing.JScrollPane;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.UIManager;
import javax.swing.BorderFactory;

import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.ui.IMMLManager;
import jp.fourthline.mabiicco.ui.UIUtils;
import jp.fourthline.mabiicco.ui.table.TrackListTable;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTrack;


public final class MMLImportPanel extends JPanel {
	private static final long serialVersionUID = -1504636951822574399L;
	private TrackListTable table;
	private final JDialog dialog;
	private final Frame parentFrame;

	private final MMLScore importedScore;
	private final IMMLManager mmlManager;
	private final int possibleImportTrackCount;
	private final boolean newImport;

	private final JLabel lblNewLabel = new JLabel(AppResource.appText("mml.input.import.possibleImport")+": XX/XX");

	private final Dimension prefSize = new Dimension(460, 300);

	/**
	 * インポートパネルを生成する
	 * @param parentFrame
	 * @param score
	 * @param mmlManager
	 * @param newImport     新規のファイルとしてインポートする. インポート時に既存トラックは削除される.
	 */
	public MMLImportPanel(Frame parentFrame, MMLScore score, IMMLManager mmlManager, boolean newImport) {
		this.dialog = new JDialog(parentFrame, AppResource.appText("mml.input.import"), true);
		this.importedScore = score;
		this.mmlManager = mmlManager;
		this.parentFrame = parentFrame;
		this.newImport = newImport;
		this.possibleImportTrackCount = newImport ?
				score.getTrackCount() :
					Math.min(MMLScore.MAX_TRACK - mmlManager.getMMLScore().getTrackCount(),
							score.getTrackCount());
		initializePanel(score.getTrackList());
	}

	private void initializePanel(List<MMLTrack> trackList) {
		setLayout(new BorderLayout());
		JPanel buttonPanel = new JPanel();
		JPanel p = new JPanel();
		p.setLayout(null);

		JButton importButton = new JButton(AppResource.appText("mml.input.import"));
		importButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(importButton);
		importButton.addActionListener((event) -> {
			importMMLTrack();
			dialog.setVisible(false);
		});

		JButton closeButton = new JButton(AppResource.appText("mml.output.closeButton"));
		closeButton.setMargin(new Insets(5, 10, 5, 10));
		buttonPanel.add(closeButton);
		closeButton.setFocusable(false);
		closeButton.addActionListener((event) -> {
			dialog.setVisible(false);
		});

		JScrollPane scrollPane = new JScrollPane();
		scrollPane.setBounds(12, 10, 422, 229);
		p.add(scrollPane);

		table = new TrackListTable(trackList, true);
		table.setInitialCheck(possibleImportTrackCount);
		importButton.setEnabled(table.getCheckCount() > 0);
		table.addPropertyChangeListener(evt -> {
			importButton.setEnabled( (table.getCheckCount() > 0) && (table.getCheckCount() <= possibleImportTrackCount) );
			updateLabel();
		});
		scrollPane.setViewportView(table);

		lblNewLabel.setBounds(22, 242, 300, 14);
		updateLabel();
		p.add(lblNewLabel);

		table.setDefaultEditor(Object.class, null);

		UIUtils.dialogCloseAction(dialog);

		add(buttonPanel, BorderLayout.SOUTH);
		add(p, BorderLayout.CENTER);
	}

	private void updateLabel() {
		lblNewLabel.setText(AppResource.appText("mml.input.import.possibleImport")+": "+table.getCheckCount()+"/"+possibleImportTrackCount);
	}

	void importMMLTrack() {
		var trackList = importedScore.getTrackList();
		MMLScore targetScore = mmlManager.getMMLScore();
		if (newImport) {
			while (targetScore.getTrackCount() > 0) {
				targetScore.removeTrack(0);
			}
			targetScore.getTempoEventList().clear();
			targetScore.getTimeSignatureList().clear();
			targetScore.setAuthor(importedScore.getAuthor());
			targetScore.setTitle(importedScore.getTitle());
			targetScore.setBaseTime(importedScore.getBaseTime());
			importedScore.getTimeSignatureList().forEach(targetScore::addTimeSignature);
		}
		boolean[] checkList = table.getCheckList();
		for (int i = 0; i < trackList.size(); i++) {
			if (checkList[i]) {
				targetScore.addTrack(trackList.get(i));
			}
		}
		mmlManager.updateActivePart(false);
	}

	@Override
	public Dimension getPreferredSize() {
		return prefSize;
	}

	/**
	 * ダイアログを表示する.
	 */
	public void showDialog() {
		showDialog(null);
	}

	public void showDialog(String report) {
		if (report != null && !report.isBlank()) {
			var info = new JTextArea(report);
			info.setFont(UIManager.getFont("Label.font"));
			info.setEditable(false);
			info.setLineWrap(true);
			info.setWrapStyleWord(true);
			info.setCaretPosition(0);
			info.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
			int rows = Math.min(7, info.getLineCount() + 1);
			var summary = new JScrollPane(info);
			summary.setPreferredSize(new Dimension(prefSize.width, 20 + rows * info.getFontMetrics(info.getFont()).getHeight()));
			dialog.getContentPane().add(summary, BorderLayout.NORTH);
		}
		dialog.getContentPane().add(this, BorderLayout.CENTER);
		dialog.pack();
		dialog.setResizable(false);
		dialog.setLocationRelativeTo(parentFrame);
		dialog.setVisible(true);
	}
}
