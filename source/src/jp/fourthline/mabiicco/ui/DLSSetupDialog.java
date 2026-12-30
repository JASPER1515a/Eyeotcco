/*
 * Copyright (C) 2025 たんらる
 */

package jp.fourthline.mabiicco.ui;

import static jp.fourthline.mabiicco.AppLanguage.text;

import jp.fourthline.mabiicco.AppResource;
import jp.fourthline.mabiicco.FixFileChooser;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mabiicco.midi.DLSLoader;
import jp.fourthline.mabiicco.midi.MabiDLS;
import jp.fourthline.mmlTools.MMLScore;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.SwingWorker;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.AbstractTableModel;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class DLSSetupDialog extends JDialog {
	private static final long serialVersionUID = -2667995940954447811L;

	private final FileTableModel tableModel;
	private final MMLScore score;
	private final JButton removeButton = new JButton(AppResource.appText("remove"));
	private final JButton replaceButton = new JButton(text("Replace all…", "전체 교체…", "すべて置換…"));
	private final JButton addButton = new JButton(AppResource.appText("add"));
	private final JButton defaultButton = new JButton(AppResource.appText("default"));
	private final JButton okButton = new JButton(AppResource.appText("ok"));
	private final JButton cancelButton = new JButton(AppResource.appText("cancel"));
	private final JLabel status = new JLabel(" ");
	private final JTable table;
	private boolean applying;
	private boolean changed = false;

	private static class FileTableModel extends AbstractTableModel {
		private static final long serialVersionUID = -6882861566466408372L;
		private final String[] columnNames = { AppResource.appText("file.dls") };
		private final List<File> files;

		public FileTableModel(List<File> files) {
			super();
			this.files = new ArrayList<>(files);
		}

		@Override
		public int getRowCount() {
			return files.size();
		}

		@Override
		public int getColumnCount() {
			return 1;
		}

		@Override
		public Object getValueAt(int rowIndex, int columnIndex) {
			var file = files.get(rowIndex).getAbsoluteFile();
			return file.getName() + "    (" + file.getParent() + ")";
		}

		@Override
		public boolean isCellEditable(int row, int column) {
			return false;
		}

		@Override
		public String getColumnName(int column) {
			return columnNames[column];
		}

		private void reset(List<File> fileList) {
			this.files.clear();
			this.files.addAll(new DLSLoader(fileList).getFileList());
			fireTableDataChanged();
		}

		private void addRow(List<File> fileList) {
			int position = 0;
			// New selections have priority over older files that supply the same preset.
			for (var file : fileList) {
				int current = files.indexOf(file);
				if (current >= 0 && current < position) continue;
				if (current >= 0) files.remove(current);
				if (files.size() < DLSLoader.DLS_LOAD_LIMIT) files.add(position++, file);
			}
			fireTableDataChanged();
		}

		private void removeRow(int row) {
			if ((row >= 0) && (row < files.size())) {
				files.remove(row);
			}
			fireTableDataChanged();
		}
	}

	/**
	 * Create the dialog.
	 */
	public DLSSetupDialog(JFrame parent) {
		this(parent, null);
	}

	public DLSSetupDialog(JFrame parent, MMLScore score) {
		super(parent, AppResource.appText("menu.select_dls"), true);
		this.score = score;

		// Table
		tableModel = new FileTableModel(MabiIccoProperties.getInstance().getDlsFile());
		table = new JTable(tableModel);
		if (table.getTableHeader().getDefaultRenderer() instanceof JLabel header) {
			header.setHorizontalAlignment(JLabel.LEADING);
		}
		table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
		table.getColumnModel().getColumn(0).setPreferredWidth(1050);
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				removeButton.setEnabled(!applying && table.getSelectedRow() != -1);
			}
		});

		// Buttons
		replaceButton.addActionListener(e -> {
			var files = showAddDLSFileDialog();
			if (files != null && !files.isEmpty() && withinLimit(files.size())) {
				tableModel.reset(files);
			}
		});
		addButton.addActionListener(e -> addDLSFile(showAddDLSFileDialog()));
		removeButton.setEnabled(false);
		removeButton.addActionListener(e -> removeRow(table.getSelectedRow()));
		defaultButton.addActionListener(e -> setDefault());
		replaceButton.setAlignmentX(Component.CENTER_ALIGNMENT);
		addButton.setAlignmentX(Component.CENTER_ALIGNMENT);
		removeButton.setAlignmentX(Component.CENTER_ALIGNMENT);
		defaultButton.setAlignmentX(Component.CENTER_ALIGNMENT);

		JPanel buttonPanel = new JPanel();
		buttonPanel.setLayout(new BoxLayout(buttonPanel, BoxLayout.Y_AXIS));
		buttonPanel.add(replaceButton);
		buttonPanel.add(Box.createVerticalStrut(10));
		buttonPanel.add(addButton);
		buttonPanel.add(Box.createVerticalStrut(10));
		buttonPanel.add(removeButton);
		buttonPanel.add(Box.createVerticalStrut(10));
		buttonPanel.add(defaultButton);

		// Layout
		var hint = text("Sound files in priority order", "음원 파일 우선순위", "音源ファイルの優先順位");
		JScrollPane scrollPane = new JScrollPane(table);
		JPanel centerPanel = UIUtils.createTitledPanel(hint, new BorderLayout(5, 5), 10);
		String info = text("Replace all to switch packs. Add puts new files first. The first matching instrument plays.",
				"음원팩을 바꾸려면 ‘전체 교체’를 누르세요. ‘추가’한 파일은 맨 위에 놓이며 같은 악기는 위쪽 파일을 사용합니다.",
				"音源を切り替えるには「すべて置換」を選択します。追加したファイルが先頭になり、同じ楽器は上のファイルが優先されます。");
		if (MabiIccoProperties.getInstance().pcMabinogiEditing.get()) {
			info += "<br>" + text("Applying DLS files turns off PC editing.",
					"적용하면 PC판 마비노기 악보 편집이 해제됩니다.", "適用するとPC版の楽譜編集がオフになります。");
		}
		centerPanel.add(new JLabel("<html><body style='width:410px'>" + info + "</body></html>"), BorderLayout.NORTH);
		centerPanel.add(scrollPane, BorderLayout.CENTER);
		centerPanel.add(buttonPanel, BorderLayout.EAST);

		// OK/Cancel
		okButton.addActionListener(e -> confirmSelection());
		cancelButton.addActionListener(e -> onCancel());

		JPanel bottomPanel = new JPanel();
		bottomPanel.add(status);
		bottomPanel.add(okButton);
		bottomPanel.add(cancelButton);

		getContentPane().setLayout(new BorderLayout());
		getContentPane().add(centerPanel, BorderLayout.CENTER);
		getContentPane().add(bottomPanel, BorderLayout.SOUTH);
		((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 5));

		pack();
		setSize(new Dimension(690, 355));
		setLocationRelativeTo(parent);
	}

	void addDLSFile(List<File> files) {
		if (files != null && withinLimit(java.util.stream.Stream.concat(
				tableModel.files.stream(), files.stream()).distinct().count())) {
			tableModel.addRow(files);
		}
	}

	private boolean withinLimit(long count) {
		if (count <= DLSLoader.DLS_LOAD_LIMIT) return true;
		status.setText(text("Too many files", "파일 수 초과", "ファイル数超過") + " (" + DLSLoader.DLS_LOAD_LIMIT + ")");
		return false;
	}

	private List<File> showAddDLSFileDialog() {
		JFileChooser fileChooser = new FixFileChooser();
		fileChooser.setMultiSelectionEnabled(true);
		fileChooser.setFileFilter(new FileNameExtensionFilter("DLS File (*.dls)", "dls"));
		String recentPath = MabiIccoProperties.getInstance().getRecentFile();
		if (recentPath != null && !recentPath.isEmpty()) {
			fileChooser.setCurrentDirectory(new File(recentPath).getParentFile());
		}

		int result = fileChooser.showOpenDialog(this);
		if (result == JFileChooser.APPROVE_OPTION) {
			return Arrays.asList(fileChooser.getSelectedFiles());
		}
		return null;
	}

	void removeRow(int selectedRow) {
		if (selectedRow != -1) {
			tableModel.removeRow(selectedRow);
		}
	}

	void setDefault() {
		tableModel.reset(MabiIccoProperties.getInstance().getDlsDefaultFile());
	}

	private void busy(boolean value) {
		applying = value;
		for (var control : List.of(replaceButton, addButton, defaultButton, okButton, cancelButton, table)) {
			control.setEnabled(!value);
		}
		removeButton.setEnabled(!value && table.getSelectedRow() >= 0);
		setDefaultCloseOperation(value ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
		status.setText(value ? text("Loading sound files…", "음원 불러오는 중…", "音源を読み込み中…") : " ");
	}

	void confirmSelection() {
		if (applying) return;
		var files = List.copyOf(tableModel.files);
		if (files.isEmpty()) {
			status.setText(text("Choose a DLS file.", "DLS 파일을 선택하세요.", "DLSファイルを選択してください。"));
			return;
		}
		busy(true);
		new SwingWorker<Void, Void>() {
			@Override protected Void doInBackground() throws Exception {
				MabiDLS.getInstance().replaceDlsFiles(files, score);
				return null;
			}

			@Override protected void done() {
				try {
					get();
					onOK();
				} catch (Exception ex) {
					busy(false);
					Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
					JOptionPane.showMessageDialog(DLSSetupDialog.this, text(
							"Could not apply the sound files. The previous selection was kept.",
							"음원 파일을 적용하지 못해 기존 음원을 유지합니다.",
							"音源を適用できなかったため、元の音源を維持します。") + "\n" + cause.getMessage(),
							getTitle(), JOptionPane.WARNING_MESSAGE);
				}
			}
		}.execute();
	}

	void onOK() {
		var loader = new DLSLoader(tableModel.files);
		var properties = MabiIccoProperties.getInstance();
		var selected = loader.getFileList();
		// Keep entries on disconnected drives unless the user removed their rows.
		properties.selectDlsFiles(selected.size() == tableModel.files.size() ? selected : tableModel.files);
		if (properties.pcMabinogiEditing.get()) properties.pcMabinogiEditing.set(false);
		changed = true;

		dispose();
	}

	private void onCancel() {
		dispose();
	}

	List<File> getFileList() {
		return tableModel.files;
	}

	/**
	 * Show the dialog.
	 * @return true if the DLS settings were changed, false otherwise.
	 */
	public boolean showDialog() {
		setVisible(true);
		return changed;
	}
}
