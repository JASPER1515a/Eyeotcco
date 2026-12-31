/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco;

import java.awt.Rectangle;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.InvalidPropertiesFormatException;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jp.fourthline.mabiicco.midi.DLSLoader;
import jp.fourthline.mabiicco.midi.MMLMidiTrack.OverlapMode;
import jp.fourthline.mabiicco.midi.SoundEnv;
import jp.fourthline.mabiicco.ui.PianoRollScaler.MouseScrollWidth;
import jp.fourthline.mabiicco.ui.PianoRollView;
import jp.fourthline.mabiicco.ui.MMLSeqView.ScrollFollowMode;
import jp.fourthline.mabiicco.ui.TimeBox;
import jp.fourthline.mabiicco.ui.TopUiScale;
import jp.fourthline.mabiicco.ui.color.ColorSet;
import jp.fourthline.mabiicco.ui.color.GrayNoteTone;
import jp.fourthline.mabiicco.ui.color.ScaleColor;
import jp.fourthline.mabiicco.ui.editor.VelocityEditor.VelocityWidth;
import jp.fourthline.mmlTools.MMLBuilder;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.core.MMLText;
import jp.fourthline.mmlTools.core.ResourceLoader;

public final class MabiIccoProperties {
	private final PreloadedProperties properties = new PreloadedProperties();
	public final Property<String> language = new StringProperty(AppLanguage.PROPERTY, AppLanguage.SYSTEM.code);

	private static final MabiIccoProperties instance = new MabiIccoProperties();
	private final static String CONFIG_FILE = ".mabiicco.config";


	/** 最近開いたファイル */
	private static final String RECENT_FILE = "app.recent_file";

	/** DLSファイル */
	private static final String BUNDLED_DLS = "@bundled-soundbank";
	private static final String SORISOMUN_DLS = "@sorisomun-soundbank";
	private static final String ESCAPED_DLS = "@dls-paths:";
	private final String installedDlsPath = System.getProperty("eyeotcco.soundpack");
	private final String bundledDlsPath = System.getProperty("eyeotcco.bundledSoundbank");
	private final String sorisomunDlsPath = System.getProperty("eyeotcco.sorisomunSoundbank");
	private final StringProperty dls_file = new StringProperty("app.dls_file", installedDlsPath == null && bundledDlsPath == null
			? AppResource.appText("default.dls_file") : BUNDLED_DLS);

	/** ウィンドウ最大化 */
	public final Property<String> seenRelease = new StringProperty("ui.seenRelease");
	public final Property<Boolean> windowMaximize = new BooleanProperty("window.maximize", false);

	/** ウィンドウ位置 x座標 */
	private static final String WINDOW_X = "window.x";

	/** ウィンドウ位置 y座標 */
	private static final String WINDOW_Y = "window.y";

	/** ウィンドウ位置 幅 */
	private static final String WINDOW_WIDTH = "window.width";

	/** ウィンドウ位置 高さ */
	private static final String WINDOW_HEIGHT = "window.height";

	/** ピアノロール表示の高さスケール */
	public final EnumProperty<PianoRollView.NoteHeight> pianoRollNoteHeight = new EnumProperty<>("view.pianoRoll.heightScale", PianoRollView.NoteHeight.values(), PianoRollView.NoteHeight.H12);

	/** timeBox Index */
	public final EnumProperty<TimeBox.Type> timebox = new EnumProperty<>("view.timeBox", TimeBox.Type.values(), TimeBox.Type.MEASURE);

	/** 音源設定 Index */
	public final EnumProperty<SoundEnv> soundEnv = new EnumProperty<>("function.sound_env", SoundEnv.values(), SoundEnv.MABINOGI);

	/** クリック再生機能の有効/無効 */
	public final Property<Boolean> enableClickPlay = new BooleanProperty("function.enable_click_play", true);

	/** テンポ表示の有効/無効 */
	public final Property<Boolean> enableViewTempo = new BooleanProperty("function.enable_view_tempo", true);

	/** マーカー表示の有効/無効 */
	public final Property<Boolean> enableViewMarker = new BooleanProperty("function.enable_view_marker", true);

	/** 編集モード. 非編集時はアクティブパートなし, MMLのTextPanel非表示. */
	public final Property<Boolean> enableEdit = new BooleanProperty("function.enable_edit", true);

	/** 音源境界 */
	public final Property<Boolean> viewRange = new BooleanProperty("view.pianoRoll.range", true);

	/** Hide only the right-hand game timbre labels, independently of the boundary profile. */
	public final Property<Boolean> hideTimbreBoundaryLabels = new BooleanProperty("view.pianoRoll.hideTimbreBoundaryLabels", false);

	/** 音源属性 */
	public final Property<Boolean> instAttr = new BooleanProperty("view.instrument.attribute", true);

	/** すべての音量を表示 */
	public final Property<Boolean> showAllVelocity = new BooleanProperty("view.pianoRoll.show_all_velocity", false);

	/** 音量線 */
	public final Property<Boolean> viewVelocityLine = new BooleanProperty("view.velocity.line", true);

	/** ノートクリックによるアクティブパート切り替え */
	public final Property<Boolean> activePartSwitch = new BooleanProperty("function.active_part_switch", false);

	/** 精密なMML最適化 */
//	public final Property<Boolean> enableMMLPreciseOptimize = new BooleanProperty("function.mml_precise_optimize", true, (t) -> MMLStringOptimizer.setEnablePreciseOptimize(t.booleanValue()));

	/** MML最適化レベル */
	public final EnumProperty<MMLOptimizeLevel> mmlOptimizeLevel = new EnumProperty<>("function.mml_optimize_level", MMLOptimizeLevel.values(), MMLOptimizeLevel.LV2, t -> t.change());

	/** Midi Device */
	public final Property<String> midiInputDevice = new StringProperty("midi.input_device");

	/** Scale color */
	public final EnumProperty<ScaleColor> scaleColor = new EnumProperty<>("scale.color", ScaleColor.values(), ScaleColor.C_MAJOR);

	/** Midi キーボード 和音入力 */
	public final Property<Boolean> midiChordInput = new BooleanProperty("midi.chord_input", false);

	/** ファイル履歴 */
	public static final int MAX_FILE_HISTORY = 8;
	private static final String FILE_HISTORY = "file.history";

	/** 和音にテンポ出力を許可するかどうか */
	// 2024/08/05 廃止.
//	public final Property<Boolean> mmlTempoAllowChordPart = new BooleanProperty("function.mml_tempo_allow_chord_part", true, t -> MMLTrack.setTempoAllowChordPart(t.booleanValue()));

	/** 打楽器モーション補正 */
	public final Property<Boolean> percussionMotionFix = new BooleanProperty("function.percussion_motion_fix", false);

	/** MML空補正 */
	public final Property<String> mmlEmptyCorrection = new StringProperty("function.mml_empty_correction", AppResource.appText("mml.emptyCorrection.default"), t -> MMLText.setMelodyEmptyStr(t));

	/** VZero Tempo */
	public final Property<Boolean> mmlVZeroTempo = new BooleanProperty("function.mml_vzero_tempo", false, t -> MMLBuilder.setMMLVZeroTempo(t.booleanValue()));

	/** fix64 Tempo */
	public final Property<Boolean> mmlFix64Tempo = new BooleanProperty("function.mml_fix64_tempo", false, t -> MMLScore.setMMLFix64(t.booleanValue()));

	/** LAF */
	public final EnumProperty<Laf> laf = new EnumProperty<>("ui.laf", Laf.values(), Laf.LIGHT, t -> ColorSet.update(t.isLight(), t == Laf.GRAY));
	public final EnumProperty<GrayNoteTone> grayNoteTone = new EnumProperty<>("ui.gray_note_tone", GrayNoteTone.values(), GrayNoteTone.GRAYSCALE, t -> ColorSet.setGrayNotes(t == GrayNoteTone.GRAYSCALE));

	/** UIスケールを100%に固定する */
	// Both views share the editor. Keep each view's chosen theme when switching.
	public final Property<Boolean> newVisual = new BooleanProperty("ui.new_visual", false, VisualStyle::setModern);
	public final Property<String> whitePalette = new StringProperty("ui.white_palette", "", VisualStyle::load);
	public boolean switchVisual() {
		boolean wasModern = newVisual.get();
		Laf before = laf.get();
		String other = properties.getProperty("ui.alternate_laf", "LIGHT");
		Laf after;
		try { after = Laf.valueOf(other); } catch (IllegalArgumentException e) { after = Laf.LIGHT; }
		VisualStyle.setModern(!wasModern);
		if (after.update() == null) {
			VisualStyle.setModern(wasModern);
			before.update();
			return false;
		}
		// Write mode, theme, and return theme in one configuration save.
		properties.setProperty("ui.alternate_laf", before.name());
		properties.setProperty("ui.new_visual", Boolean.toString(!wasModern));
		laf.set(after);
		return true;
	}

	public final Property<Boolean> trackSidebar = new BooleanProperty("ui.track_sidebar", true);
	public final Property<Boolean> reduceMotion = new BooleanProperty("ui.reduce_motion", false);
	public final Property<Boolean> uiscaleDisable = new BooleanProperty("ui.scale_disable", false);
	public final EnumProperty<TopUiScale> topUiScale = new EnumProperty<>("ui.top_ui_size", TopUiScale.values(), TopUiScale.P100);
	/** Compact mobile-export part summary; independent from piano roll and main toolbar scale. */
	public final Property<Boolean> compactTrackPanel = new BooleanProperty("ui.track_panel.compact", true);
	/** PC editing chooses Spirit without replacing the separately saved mobile soundpack. */
	public final Property<Boolean> pcMabinogiEditing = new BooleanProperty("ui.pc_mabinogi_editing", false);
	public final Property<Integer> trackPanelScale = new IntegerProperty("ui.track_panel.scale", 100, 75, 150);
	public final Property<Integer> trackCardWidth = new IntegerProperty("ui.track_panel.card_width", 148, 110, 260);
	public final Property<Integer> trackCardHeight = new IntegerProperty("ui.track_panel.card_height", 64, 64, 120);

	/** Overlap mode */
	/* 2023/04/19 のアップデートにより、重複音が問題なくできるようになったので固定値へ変更 */
	//	public final IndexProperty<OverlapMode> overlapMode = new IndexProperty<>("function.overlap_mode", OverlapMode.values(), OverlapMode.INST);
	public final Property<OverlapMode> overlapMode = new FixedProperty<>(OverlapMode.ALL);

	/** 内蔵音源を使用する */
	public final Property<Boolean> useDefaultSoundBank = new BooleanProperty("function.use_default_soundbank", false) {
		@Override
		public Boolean get() {
			if (installedDlsPath != null && soundEnv.get() == SoundEnv.MABINOGI
					&& !properties.containsKey("eyeotcco.soundbank.explicitMode")) {
				String saved = properties.getProperty("app.dls_file");
				if (isAutomaticDls(saved) && automaticDlsFiles(saved).isEmpty()) return true;
				// 1.4.1 saved an empty list when no game DLS loaded, then persisted its GM fallback.
				if ("".equals(saved) && currentPack() != null) return false;
			}
			return super.get();
		}

		@Override
		public void set(Boolean value) {
			if (installedDlsPath != null) properties.setProperty("eyeotcco.soundbank.explicitMode", "true");
			super.set(value);
		}
	};

	/** テンポ削除時にもTick変換のダイアログ表示をする */
	public final Property<Boolean> enableTempoDeleteWithConvert = new BooleanProperty("function.tempoDeleteWithConvert", false);

	/** マウスホイールによる横スクロール量 */
	public final EnumProperty<MouseScrollWidth> mouseScrollWidth = new EnumProperty<>("function.mouse_scroll_width", MouseScrollWidth.values(), MouseScrollWidth.AUTO);

	/** ファイルOpen時にMML再生成する (旧データとの比較をしない) */
	public final Property<Boolean> reGenerateWithOpen = new BooleanProperty("function.reGenerateWithOpen", true);

	/** Velocity Editor */
	public final Property<Boolean> velocityEditor = new BooleanProperty("function.velocityEditor", false);

	/** Velocity bar width */
	public final EnumProperty<VelocityWidth> velocityWidth = new EnumProperty<>("function.velocityEditor.velocity_width", VelocityWidth.values(), VelocityWidth.W4);

	/** DrumConverter: custom map */
	public final Property<String> drumConvertCustomMap = new StringProperty("function.drum_convert_custom_map");

	/** 再生時のスクロール追従モード */
	public final EnumProperty<ScrollFollowMode> scrollFollowMode = new EnumProperty<>("function.scroll_follow_mode", ScrollFollowMode.values(), ScrollFollowMode.NORMAL);

	public static MabiIccoProperties getInstance() {
		return instance;
	}

	private MabiIccoProperties() {
		initFileHistory();
	}

	public String getRecentFile() {
		return properties.getProperty(RECENT_FILE, "");
	}

	public void setRecentFile(String path) {
		properties.setProperty(RECENT_FILE, path);
		properties.save();
	}

	public List<File> getDlsFile() {
		String saved = dls_file.get();
		if (installedDlsPath != null && soundEnv.get() == SoundEnv.MABINOGI && isAutomaticDls(saved)) {
			return automaticDlsFiles(saved);
		}
		return convertDLSList(saved);
	}

	public List<File> getDlsDefaultFile() {
		// An explicit reset should restore the mobile pack distributed with the editor.
		// Do not change the legacy automatic selection of existing installations.
		if (sorisomunDlsPath != null) {
			File bundled = new File(sorisomunDlsPath);
			if (bundled.isFile()) return List.of(bundled);
		}
		if (installedDlsPath != null && soundEnv.get() == SoundEnv.MABINOGI) return automaticDlsFiles(null);
		return convertDLSList(dls_file.getDefault());
	}

	private List<File> automaticDlsFiles(String saved) {
		File pack = currentPack();
		if (pack != null) return List.of(pack);
		if (!System.getProperty("os.name", "").startsWith("Windows")) return List.of();
		String paths = saved != null && saved.regionMatches(true, 0, "Nexon\\", 0, 6)
				? saved : AppResource.appText("default.dls_file");
		var loader = new DLSLoader(convertDLSList(paths));
		return loader.getFileList().stream().sorted(loader).toList();
	}

	private boolean isAutomaticDls(String saved) {
		if (saved == null || saved.isEmpty() || BUNDLED_DLS.equals(saved) || isPackPath(saved)) return true;
		// Some older profiles stored the untranslated, drive-relative Nexon defaults.
		// Absolute paths and custom or mixed lists remain an explicit selection.
		for (String entry : saved.split(",", -1)) {
			if (!entry.matches("(?i)Nexon\\\\(?:Library\\\\mabinogi\\\\appdata|Mabinogi)\\\\mp3\\\\MSXspirit0[1-5]\\.dls")) {
				return false;
			}
		}
		return true;
	}

	private File currentPack() {
		if (installedDlsPath != null && new File(installedDlsPath).isFile()) return new File(installedDlsPath);
		if (bundledDlsPath != null && new File(bundledDlsPath).isFile()) return new File(bundledDlsPath);
		return null;
	}

	private boolean isPackPath(String path) {
		if (path.equals(installedDlsPath) || path.equals(bundledDlsPath)) return true;
		try {
			var file = new File(path).toPath().toAbsolutePath().normalize();
			return (installedDlsPath != null && file.equals(new File(installedDlsPath).toPath().toAbsolutePath().normalize()))
					|| (bundledDlsPath != null && file.equals(new File(bundledDlsPath).toPath().toAbsolutePath().normalize()));
		} catch (java.nio.file.InvalidPathException e) {
			return false;
		}
	}

	private List<File> convertDLSList(String str) {
		// A legacy editor or standalone installer can store the full pack path, including commas.
		if (isSorisomunPath(str)) str = SORISOMUN_DLS;
		else if (isPackPath(str)) str = BUNDLED_DLS;
		boolean escaped = str.startsWith(ESCAPED_DLS);
		if (escaped) str = str.substring(ESCAPED_DLS.length());
		String[] filenames = str.split(",", DLSLoader.DLS_LOAD_LIMIT);
		ArrayList<File> fileArray = new ArrayList<>();
		for (String filename : filenames) {
			if (escaped) filename = filename.replace("%2C", ",").replace("%25", "%");
			if (SORISOMUN_DLS.equals(filename) || isSorisomunPath(filename)) {
				// Keep an unavailable explicit selection; never silently substitute a different pack.
				if (sorisomunDlsPath != null) fileArray.add(new File(sorisomunDlsPath));
			} else if (BUNDLED_DLS.equals(filename) || isPackPath(filename)) {
				File pack = currentPack();
				if (pack != null) fileArray.add(pack);
			} else if (filename.toLowerCase().endsWith(".dls")) {
				fileArray.add(new File(filename));
			}
		}
		return fileArray;
	}

	private boolean isSorisomunPath(String path) {
		if (sorisomunDlsPath == null) return false;
		try {
			return new File(path).toPath().toAbsolutePath().normalize()
					.equals(new File(sorisomunDlsPath).toPath().toAbsolutePath().normalize());
		} catch (java.nio.file.InvalidPathException e) { return false; }
	}

	/** Bundle first, then either common game installation layout on any local drive. */
	public List<File> getPcDlsFiles() {
		String directory = System.getProperty("eyeotcco.spiritSoundbankDirectory");
		if (directory == null) return List.of(); // The launcher explicitly enables this profile.
		List<File> files = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			String name = String.format(java.util.Locale.ROOT, "MSXspirit%02d.dls", i);
			File bundled = new File(directory, name);
			if (bundled.isFile()) { files.add(bundled); continue; }
			if (!System.getProperty("os.name", "").startsWith("Windows")) continue;
			for (String layout : List.of("Nexon/Mabinogi/mp3/", "Nexon/Library/mabinogi/appdata/mp3/")) {
				List<File> available = new DLSLoader(List.of(new File(layout + name))).getFileList();
				if (!available.isEmpty()) { files.add(available.get(0)); break; }
			}
		}
		return files;
	}

	public void setDlsFile(List<File> fileArray) {
		if (fileArray != null) dls_file.set(serializeDls(fileArray));
	}

	/** Commit the validated selection and the matching playback mode in a single save. */
	public void selectDlsFiles(List<File> files) {
		String paths = serializeDls(files);
		synchronized (properties) {
			properties.setProperty(dls_file.name, paths);
			properties.setProperty(soundEnv.name, SoundEnv.MABINOGI.name());
			useDefaultSoundBank.set(false);
		}
	}

	private String serializeDls(List<File> files) {
		var paths = new ArrayList<String>();
		boolean escaped = false;
		for (File file : files) {
			// Keep bundled paths relocatable and leave ordinary legacy lists readable.
			String path = file.getPath();
			if (isSorisomunPath(path)) path = SORISOMUN_DLS;
			else if (isPackPath(path)) path = BUNDLED_DLS;
			paths.add(path);
			escaped |= path.contains(",") || path.startsWith(ESCAPED_DLS);
		}
		if (!escaped) return String.join(",", paths);
		paths.replaceAll(path -> path.replace("%", "%25").replace(",", "%2C"));
		return ESCAPED_DLS + String.join(",", paths);
	}

	public Rectangle getWindowRect() {
		String x = properties.getProperty(WINDOW_X, null);
		String y = properties.getProperty(WINDOW_Y, null);
		String width = properties.getProperty(WINDOW_WIDTH, null);
		String height = properties.getProperty(WINDOW_HEIGHT, null);

		if ( (x == null) || (y == null) || (width == null) || (height == null) ) {
			return null;
		}
		try {
			return new Rectangle(Integer.parseInt(x), Integer.parseInt(y), Integer.parseInt(width), Integer.parseInt(height));
		} catch (NumberFormatException invalid) {
			return null;
		}
	}

	public void setWindowRect(Rectangle rect) {
		if (!windowMaximize.get()) saveWindowState(rect, false);
	}

	public void saveWindowState(Rectangle rect, boolean maximized) {
		if (rect != null && rect.width > 0 && rect.height > 0) {
			properties.setProperty(WINDOW_X, Integer.toString(rect.x));
			properties.setProperty(WINDOW_Y, Integer.toString(rect.y));
			properties.setProperty(WINDOW_WIDTH, Integer.toString(rect.width));
			properties.setProperty(WINDOW_HEIGHT, Integer.toString(rect.height));
		}
		windowMaximize.set(maximized);
	}

	private final LinkedList<File> fileHistory = new LinkedList<>();
	private void initFileHistory() {
		for (int i = 0; i < MAX_FILE_HISTORY; i++) {
			String s = properties.getProperty(FILE_HISTORY+i);
			if (s != null) {
				fileHistory.addLast( new File(s) );
			}
		}
	}

	public File[] getFileHistory() {
		File[] list = new File[ fileHistory.size() ];
		return fileHistory.toArray( list );
	}

	public void setFileHistory(File file) {
		fileHistory.remove(file);
		fileHistory.addFirst(file);
		while (fileHistory.size() > MAX_FILE_HISTORY) {
			fileHistory.removeLast();
		}
		for (int i = 0; i < fileHistory.size(); i++) {
			properties.setProperty(FILE_HISTORY+i, fileHistory.get(i).getAbsolutePath());
		}
		properties.save();
	}

	public interface Property<T> extends Supplier<T> {
		void set(T value);
	}

	public static class FixedProperty<T> implements Property<T> {
		private final T value;
		private FixedProperty(T v) {
			value = v;
		}

		@Override
		public void set(T value) {
			throw new AssertionError();
		}

		@Override
		public T get() {
			return value;
		}
	}

	private abstract class AbstractProperty<T> implements Property<T> {
		protected final String name;
		protected final T defaultValue;
		protected Consumer<T> optDo;

		private AbstractProperty(String name, T defaultValue, Consumer<T> optDo) {
			this.name = name;
			this.defaultValue = defaultValue;
			this.optDo = optDo;
			if (optDo != null) {
				optDo.accept(get());
			}
		}

		@Override
		public void set(T str) {
			properties.setProperty(name, stringValue(str));
			properties.save();
			if (optDo != null) {
				optDo.accept(str);
			}
		}

		@Override
		public T get() {
			String str = properties.getProperty(name, stringValue(defaultValue));
			T value = parseValue(str);
			if (value == null) {
				value = defaultValue;
			}
			return value;
		}

		public T getDefault() {
			return this.defaultValue;
		}

		abstract protected T parseValue(String str);
		abstract protected String stringValue(T v);
	}

	private final class StringProperty extends AbstractProperty<String> {
		private StringProperty(String name) {
			super(name, "", null);
		}

		private StringProperty(String name, String defaultValue) {
			super(name, defaultValue, null);
		}

		private StringProperty(String name, String defaultValue, Consumer<String> optDo) {
			super(name, defaultValue, optDo);
		}

		@Override
		protected String parseValue(String str) {
			return str;
		}

		@Override
		protected String stringValue(String v) {
			return v == null ? defaultValue : v;
		}
	}

	private final class IntegerProperty extends AbstractProperty<Integer> {
		private final int min, max;
		private IntegerProperty(String name, int value, int min, int max) {
			super(name, value, null); this.min = min; this.max = max;
		}
		@Override protected Integer parseValue(String str) {
			try { return Math.max(min, Math.min(max, Integer.parseInt(str))); }
			catch (NumberFormatException e) { return defaultValue; }
		}
		@Override protected String stringValue(Integer value) {
			return Integer.toString(value == null ? defaultValue : Math.max(min, Math.min(max, value)));
		}
	}

	private class BooleanProperty extends AbstractProperty<Boolean> {
		private BooleanProperty(String name, boolean defaultValue) {
			super(name, defaultValue, null);
		}

		private BooleanProperty(String name, boolean defaultValue, Consumer<Boolean> optDo) {
			super(name, defaultValue, optDo);
		}

		@Override
		protected Boolean parseValue(String str) {
			return Boolean.parseBoolean(str);
		}

		@Override
		protected String stringValue(Boolean v) {
			return Boolean.toString(v);
		}
	}

	public final class EnumProperty<T extends Enum<T>> extends AbstractProperty<T> {
		private final T[] values;

		private EnumProperty(String name, T[] values, T defaultValue) {
			this(name, values, defaultValue, null);
		}

		private EnumProperty(String name, T[] values, T defaultValue, Consumer<T> optDo) {
			super(name, defaultValue, null); // values代入前なので optDo処理は行わせない.
			this.values = values;
			this.optDo = optDo;
			if (optDo != null) {
				optDo.accept(get());
			}
		}

		@Override
		protected T parseValue(String str) {
			for (T t : values) {
				if (stringValue(t).equals(str)) {
					return t;
				}
			}
			try {
				int index = Integer.parseInt(str);
				if ((index >= 0) && (index < values.length)) {
					var t = values[index];
					set(t);
					return t;
				}
			} catch (NumberFormatException e2) {}
			return defaultValue;
		}

		@Override
		protected String stringValue(T v) {
			return v.name();
		}

		public T[] getValues() {
			return values;
		}

		public T getDefault() {
			return defaultValue;
		}
	}

	private static final class PreloadedProperties extends Properties {
		private static final long serialVersionUID = 7450043736414817020L;
		private final boolean test_mode;
		private final String path;
		private PreloadedProperties() {
			test_mode = System.getProperty("mabiicco.test_mode") != null;
			path = ResourceLoader.getAppConfigPath(CONFIG_FILE);
			if (!test_mode) {
				try (FileInputStream in = new FileInputStream(path)) {
					super.load(in);
				} catch (InvalidPropertiesFormatException e) {
				} catch (FileNotFoundException e) {
				} catch (IOException e) {
					e.printStackTrace();
				}
			}
		}

		private void save() {
			if (!test_mode) {
				try (FileOutputStream out = new FileOutputStream(path)) {
					store(out, "");
				} catch (FileNotFoundException e) {
					e.printStackTrace();
				} catch (IOException e) {
					e.printStackTrace();
				}
			}
		}
	}
}
