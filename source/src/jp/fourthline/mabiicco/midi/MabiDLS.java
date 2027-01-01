/*
 * Copyright (C) 2013-2025 たんらる
 */

package jp.fourthline.mabiicco.midi;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;

import javax.sound.midi.*;
import javax.sound.sampled.LineUnavailableException;

import com.sun.media.sound.SoftSynthesizer;

import jp.fourthline.mabiicco.AppErrorHandler;
import jp.fourthline.mabiicco.MabiIccoProperties;
import jp.fourthline.mmlTools.MMLEventList;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLScore;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.MMLTrack;
import jp.fourthline.mmlTools.Marker;
import jp.fourthline.mmlTools.core.MMLTickTable;

/**
 * MabinogiのDLSファイルを使ってMIDIを扱います.
 */
public final class MabiDLS {
	private static MabiDLS instance = null;
	private Synthesizer synthesizer;
	private Sequencer sequencer;
	private MidiChannel[] channel;
	private int[] midiChannelProgram;
	private final List<MMLNoteEvent[]> playNoteList = new ArrayList<>();
	private final List<int[]> playMidiNoteList = new ArrayList<>();
	public static final int MAX_CHANNEL_PLAY_NOTE = 4;
	private static final int CHORUS_INDEX = 3;
	private static final int NUM_CHANNEL_ON_TRACK = 4;
	private static final int BASE_MIDI_PART = MMLScore.MAX_TRACK * NUM_CHANNEL_ON_TRACK;
	private static final int MAX_MIDI_PART = BASE_MIDI_PART * 4;
	private final Map<InstClass, CapturedSlurs> recordedSlurs = new java.util.IdentityHashMap<>();
	private final List<InstClass> insts = new ArrayList<>();
	private final List<InstClass> selectedInsts = new ArrayList<>();
	private final List<InstClass> pcInsts = new ArrayList<>();
	private boolean selectedProfileLoaded;
	private boolean pcProfileLoaded;
	private boolean usingRecordedPack;
	private final Map<Integer, InstClass> missingPreviews = new HashMap<>();
	private final Map<File, List<InstClass>> instsMap = new LinkedHashMap<>();
	public static final int DLS_BANK = (0x79 << 7);
	public static final int DRUM_BANK = (0x78 << 7);

	public static final String[] DEFALUT_DLS_PATH = {
			"Nexon/Mabinogi/mp3/MSXspirit01.dls",
			"Nexon/Mabinogi/mp3/MSXspirit02.dls",
			"Nexon/Mabinogi/mp3/MSXspirit03.dls",
			"Nexon/Mabinogi/mp3/MSXspirit04.dls"
	};

	private final ArrayList<Runnable> notifier = new ArrayList<>();
	private final boolean[] muteState = new boolean[ MMLScore.MAX_TRACK ];
	private WavoutDataLine wavout;
	private boolean allLoaded = false;

	public static MabiDLS getInstance() {
		if (instance == null) {
			instance = new MabiDLS();
		}
		return instance;
	}

	private MabiDLS() {}

	/**
	 * initialize
	 */
	public void initializeMIDI() throws MidiUnavailableException, InvalidMidiDataException, IOException, LineUnavailableException {
		this.synthesizer = MidiSystem.getSynthesizer();
		HashMap<String, Object> info = new HashMap<>();
		info.put("midi channels", MAX_MIDI_PART);
		info.put("large mode", "true");
		//		info.put("load default soundbank", "false");
		info.put("max polyphony", "256");
		((SoftSynthesizer)this.synthesizer).open(wavout = new WavoutDataLine(), info);
		addTrackEndNotifier(() -> wavout.stopRec());

		long latency = this.synthesizer.getLatency();
		int maxPolyphony = this.synthesizer.getMaxPolyphony();
		int midiChannels = this.synthesizer.getChannels().length;
		System.out.printf("Latency: %d\nMaxPolyphony: %d\nChannels: %d\n", latency, maxPolyphony, midiChannels);

		this.sequencer = MidiSystem.getSequencer(false);
		this.sequencer.open();
		this.sequencer.addMetaEventListener(meta -> {
			int type = meta.getType();
			if (type == MMLTempoEvent.META) {
				// テンポイベントを処理します.
				byte[] metaData = meta.getData();
				// Standard three-byte tempo events are applied synchronously by
				// the sequencer. Only the legacy four-byte payload needs decoding.
				if (metaData.length == 4 && !isRangeLoopActive()) {
					sequencer.setTempoInMPQ(ByteBuffer.wrap(metaData).getInt());
				}
			} else if (type == 0x2f) {
				// トラック終端, wav出力の場合はループしない.
				if (isRangeLoopActive()) return;
				if (loop && !wavout.isRec()) {
					sequenceStart();
				} else {
					notifier.forEach(t -> t.run());
				}
			}
		});

		// シーケンサとシンセサイザの初期化
		initializeSynthesizer();
		Transmitter transmitter = this.sequencer.getTransmitter();
		transmitter.setReceiver(new ExtendMessage.ExtendReceiver(this.synthesizer.getReceiver(), MAX_MIDI_PART));
	}

	// ループ再生時にも使用するパラメータ.
	private boolean loop = false;
	private long startTick;
	private int startTempo;
	private MMLScore previewScore;
	private volatile RangePlayback rangeLoop;

	public void setLoop(boolean b) {
		this.loop = b;
	}

	public boolean isLoop() {
		return this.loop;
	}

	/**
	 * MMLScoreからMIDIシーケンスに変換して, 再生を開始する.
	 * @param mmlScore
	 * @param startTick
	 */
	public void createSequenceAndStart(MMLScore mmlScore, long startTick) {
		createSequenceAndStart(mmlScore, startTick, -1, -1);
	}

	/** Loop an absolute, half-open selection. A cursor outside it starts at the left edge. */
	public synchronized void createSequenceAndStart(MMLScore score, long startTick, long loopStart, long loopEnd) {
		RangePlayback range = null;
		if (loopStart >= 0 && loopStart < score.getTotalTickLength() && loopEnd > loopStart) {
			range = new RangePlayback(loopStart, loopEnd, startTick);
			startTick = range.cursor;
		}
		if (createSequenceAndStandby(score, startTick, range)) sequenceStart();
	}

	public boolean isRangeLoopActive() {
		return rangeLoop != null;
	}

	/** A pause keeps the range armed. Explicit cancellation restores normal playback defaults. */
	public synchronized void clearRangeLoop() {
		if (rangeLoop == null) return;
		if (sequencer.isRunning()) sequencer.stop();
		sequencer.setLoopCount(0);
		sequencer.setLoopStartPoint(0);
		sequencer.setLoopEndPoint(-1);
		rangeLoop = null;
	}

	private boolean createSequenceAndStandby(MMLScore score, long startTick, RangePlayback range) {
		clearRangeLoop();
		if (range != null && sequencer.isRunning()) sequencer.stop();
		try {
			loadRequiredInstruments(score);
			Sequence sequence = createSequenceOnSepChannel(score, startTick, range);
			sequencer.setSequence(sequence);
			if (range != null) {
				sequencer.setLoopStartPoint(range.start);
				sequencer.setLoopEndPoint(-1);  // include the final releases, then wrap at end-of-track
				sequencer.setLoopCount(Sequencer.LOOP_CONTINUOUSLY);
				rangeLoop = range;
			}
			this.previewScore = score;
			this.startTick = startTick;
			this.startTempo = score.getTempoOnTick(startTick);
			updateMidiControl(score);
			return true;
		} catch (InvalidMidiDataException e) {
			e.printStackTrace();
			return false;
		}
	}

	/** Apply a live instrument or velocity edit without releasing the armed interval. */
	public synchronized void refreshRangeMix(MMLScore score, java.util.function.BooleanSupplier current) {
		RangePlayback previous = rangeLoop;
		if (previous == null || previewScore != score || !current.getAsBoolean()
				|| !sequencer.isRunning() || (wavout != null && wavout.isRec())) return;
		loadRequiredInstruments(score);
		if (!current.getAsBoolean()) return;
		try {
			// Prepare while the old loop continues. Most edits need no transport change.
			var range = new RangePlayback(previous.start, previous.end, sequencer.getTickPosition());
			Sequence plan = buildPreviewTracks(score, range.cursor, range);
			int tempo = score.getTempoOnTick(range.start);
			Sequence updated = range.clip(plan, tempo);
			if (!current.getAsBoolean() || !sequencer.isRunning()) return;
			if (RangePlayback.updateMessages(sequencer.getSequence(), updated)) {
				updateMidiControl(score);
				return;
			}
			// Different playable parts, transposition, tied voices or V0 can change the
			// event schedule. Reclip at the current cursor, including held notes.
			range = new RangePlayback(previous.start, previous.end, sequencer.getTickPosition());
			updated = range.clip(plan, tempo);
			if (!current.getAsBoolean() || !sequencer.isRunning()) return;
			sequencer.stop();
			sequencer.setSequence(updated);
			sequencer.setLoopStartPoint(range.start);
			sequencer.setLoopEndPoint(-1);
			sequencer.setLoopCount(Sequencer.LOOP_CONTINUOUSLY);
			rangeLoop = range;
			updateMidiControl(score);
			sequencer.setTickPosition(range.cursor);
			sequencer.setTempoInBPM(score.getTempoOnTick(range.cursor));
			sequencer.start();
		} catch (InvalidMidiDataException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public IWavoutState getWavout() {
		return wavout;
	}

	public void startWavout(MMLScore mmlScore, File outFile, Runnable endNotify, int bufSizeHint) throws IOException {
		if (!createSequenceAndStandby(mmlScore, 0, null)) throw new IOException("Invalid MIDI sequence");
		wavout.startRec(outFile, endNotify, bufSizeHint);
		sequenceStart();
	}

	public void stopWavout() {
		wavout.stopRec();
		sequencer.stop();
	}

	public void allNoteOff() {
		if (this.channel == null) return;
		for (int i = 0; i < this.channel.length; i++) {
			MidiChannel ch = this.channel[i];
			if (i >= BASE_MIDI_PART) ch.allSoundOff();
			ch.allNotesOff();

			// sustain off
			ch.controlChange(64, 0);
			ch.resetAllControllers();
			ch.setPitchBend(8192);
			ch.controlChange(11, 127);
			ch.controlChange(101, 0);
			ch.controlChange(100, 0);
			ch.controlChange(6, 2);
			ch.controlChange(38, 0);
			ch.controlChange(101, 127);
			ch.controlChange(100, 127);
		}
	}

	/** Rebuild an in-progress tied voice when the playback cursor is moved. */
	public synchronized void seekPreview(MMLScore score, long tick) {
		previewScore = score;
		seekPreview(tick);
	}

	public synchronized void seekPreview(long tick) {
		if (sequencer == null) return;
		RangePlayback range = rangeLoop;
		if (sequencer.isRunning() && previewScore != null && (range != null || TiePreview.isEnabled())) {
			sequencer.stop();
			if (range != null) {
				createSequenceAndStart(previewScore, tick, range.start, range.end);
			} else {
				createSequenceAndStart(previewScore, Math.max(0, tick));
			}
		} else {
			long position = range == null ? Math.max(0, tick) : range.position(tick);
			sequencer.setTickPosition(position);
			if (previewScore != null) sequencer.setTempoInBPM(previewScore.getTempoOnTick(position));
		}
	}

	private void sequenceStart() {
		allNoteOff();
		midiSetMuteState();
		sequencer.setTickPosition(startTick);
		sequencer.setTempoInBPM(startTempo);
		sequencer.start();
	}

	public void addTrackEndNotifier(Runnable n) {
		notifier.add(n);
	}

	public void loadingDefaultSound() {
		selectedProfileLoaded = true;
		selectedInsts.clear();
		try {
			boolean nameConvert = MabiIccoProperties.getInstance().soundEnv.get().nameConvertForDefaultSoundBank();
			List<InstClass> loadList = InstClass.defaultSoundBank(nameConvert);
			for (InstClass inst : loadList) {
				if (!selectedInsts.contains(inst)) {
					selectedInsts.add(inst);
				}
			}
		} catch (MidiUnavailableException e) {
			e.printStackTrace();
		}

		if (MabiIccoProperties.getInstance().soundEnv.get() == SoundEnv.MABINOGI) loadPcProfile();
		rebuildSoundProfile();
		for (var inst : selectedInsts) {
			this.synthesizer.loadInstrument(inst.getInstrument());
			loadRecordedSlurs(inst);
		}
		allLoaded = pcInsts.isEmpty();
	}

	public List<File> loadingDLSFiles(List<File> fileList, DoubleConsumer progress) throws IOException {
		var loader = new DLSLoader(fileList);
		// Startup must report an unavailable selection as empty so that the user
		// can choose another pack. Live replacements instead reject an empty bank.
		List<File> loaded;
		if (loader.getFileList().isEmpty()) {
			selectedInsts.clear();
			instsMap.clear();
			loaded = List.of();
		} else {
			loaded = loader.load(progress, selectedInsts, instsMap);
		}
		selectedProfileLoaded = true;
		recordedSlurs.clear();
		loadPcProfile();
		rebuildSoundProfile();
		allLoaded = false;
		return loaded;
	}

	/** Prepare the replacement before touching the active synth. A modal settings
	 * dialog prevents score edits while its worker reads the DLS files. */
	public void replaceDlsFiles(List<File> files, MMLScore score) throws IOException {
		var candidate = new ArrayList<InstClass>();
		var byFile = new LinkedHashMap<File, List<InstClass>>();
		new DLSLoader(files).load(null, candidate, byFile);
		if (candidate.stream().noneMatch(i -> InstType.MAIN_INST_LIST.contains(i.getType()))) {
			throw new IOException(jp.fourthline.mabiicco.AppLanguage.text(
					"No playable instruments were found.", "사용할 수 있는 악기가 없습니다.", "使用できる楽器がありません。"));
		}
		installDls(candidate, byFile, score);
	}

	private synchronized void installDls(List<InstClass> candidate, Map<File, List<InstClass>> byFile,
			MMLScore score) throws IOException {
		if ((sequencer != null && sequencer.isRunning()) || (wavout != null && wavout.isRec())) {
			throw new IOException(jp.fourthline.mabiicco.AppLanguage.text(
					"Stop playback or recording first.", "재생이나 녹음을 먼저 멈춰 주세요.", "再生または録音を停止してください。"));
		}
		var oldSelected = List.copyOf(selectedInsts);
		var oldFiles = new LinkedHashMap<>(instsMap);
		var oldSlurs = new java.util.IdentityHashMap<>(recordedSlurs);
		boolean oldProfile = selectedProfileLoaded;
		boolean oldAllLoaded = allLoaded;
		// Logical equality only compares program IDs. Compare actual soundbank
		// objects here, including the extra patches used for recorded slurs.
		var oldLoaded = synthesizer == null ? new Instrument[0] : synthesizer.getLoadedInstruments();
		var banks = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Soundbank, Boolean>());
		for (var inst : insts) {
			if (inst.getInstrument() != null) banks.add(inst.getInstrument().getSoundbank());
		}
		loadPcProfile();
		silencePreview();
		try {
			for (var inst : oldLoaded) {
				if (banks.contains(inst.getSoundbank())) synthesizer.unloadInstrument(inst);
			}
			selectedInsts.clear();
			selectedInsts.addAll(candidate);
			instsMap.clear();
			instsMap.putAll(byFile);
			selectedProfileLoaded = true;
			recordedSlurs.clear();
			allLoaded = false;
			rebuildSoundProfile(false);
			if (synthesizer != null && score != null) {
				loadRequiredInstruments(score);
				updateMidiControl(score);
			}
		} catch (RuntimeException failure) {
			selectedInsts.clear();
			selectedInsts.addAll(oldSelected);
			instsMap.clear();
			instsMap.putAll(oldFiles);
			selectedProfileLoaded = oldProfile;
			recordedSlurs.clear();
			recordedSlurs.putAll(oldSlurs);
			allLoaded = oldAllLoaded;
			rebuildSoundProfile();
			if (synthesizer != null) {
				for (var inst : synthesizer.getLoadedInstruments()) {
					if (Arrays.stream(oldLoaded).noneMatch(old -> old == inst)) synthesizer.unloadInstrument(inst);
				}
				for (var inst : oldLoaded) synthesizer.loadInstrument(inst);
				if (score != null) updateMidiControl(score);
			}
			throw new IOException(failure);
		}
		InstClass.useDlsNames();
	}

	private void loadPcProfile() {
		if (pcProfileLoaded) return;
		pcProfileLoaded = true;
		for (File file : MabiIccoProperties.getInstance().getPcDlsFiles()) {
			try {
				for (InstClass inst : InstClass.loadDLS(file)) {
					if (InstClass.toMidiBank(inst.getProgram()) == 0 && !pcInsts.contains(inst)) pcInsts.add(inst);
				}
			} catch (IOException e) {
				// A missing optional game bank must not replace or break the selected mobile pack.
				System.err.println("Eyeotcco Spirit: " + e.getMessage());
			}
		}
	}

	private void rebuildSoundProfile() {
		boolean pc = MabiIccoProperties.getInstance().pcMabinogiEditing.get() && isPcSoundAvailable();
		rebuildSoundProfile(pc);
	}

	private void rebuildSoundProfile(boolean pc) {
		insts.clear();
		List<InstClass> first = pc ? pcInsts : selectedInsts;
		List<InstClass> second = pc ? selectedInsts : pcInsts;
		insts.addAll(first);
		for (InstClass inst : second) if (!insts.contains(inst)) insts.add(inst);
		usingRecordedPack = insts.stream().anyMatch(inst -> inst.getInstrument() != null
				&& CapturedSlurs.hasRecordedPreviews(inst.getInstrument().getSoundbank().getName()));
		missingPreviews.clear();
	}

	public boolean isPcSoundAvailable() { return !pcInsts.isEmpty(); }

	/** Optional Spirit instruments cannot make a missing selected soundpack a successful startup. */
	public boolean hasSelectedMainInstrument() {
		return selectedInsts.stream().anyMatch(inst -> InstType.MAIN_INST_LIST.contains(inst.getType()));
	}

	/** Change the editor profile, retaining both score program IDs and the saved mobile pack. */
	public synchronized boolean setPcEditing(boolean pc, MMLScore score) {
		if (pc && !isPcSoundAvailable()) return false;
		if (sequencer != null) { sequencer.stop(); clearRangeLoop(); }
		if (wavout != null && wavout.isRec()) wavout.stopRec();
		silencePreview();
		MabiIccoProperties.getInstance().pcMabinogiEditing.set(pc);
		rebuildSoundProfile();
		allLoaded = false;
		if (synthesizer != null) {
			// A legacy/GM profile can share logical PC numbers. Remove only superseded sources.
			for (Instrument loaded : synthesizer.getLoadedInstruments()) {
				boolean owned = java.util.stream.Stream.concat(selectedInsts.stream(), pcInsts.stream())
						.anyMatch(inst -> inst.getInstrument() == loaded);
				if (owned && insts.stream().noneMatch(inst -> inst.getInstrument() == loaded)) synthesizer.unloadInstrument(loaded);
			}
			if (score != null) { loadRequiredInstruments(score); updateMidiControl(score); }
		}
		return true;
	}

	private void silencePreview() {
		allNoteOff();
		if (channel != null) for (MidiChannel ch : channel) ch.allSoundOff();
		for (MMLNoteEvent[] notes : playNoteList) Arrays.fill(notes, null);
		for (int[] notes : playMidiNoteList) Arrays.fill(notes, 0);
	}

	public Map<File, List<InstClass>> getInstsMap() {
		return this.instsMap;
	}

	public synchronized void loadRequiredInstruments(MMLScore score) {
		if (allLoaded) {
			return;
		}

		List<InstClass> requiredInsts = new ArrayList<>();
		List<MMLTrack> trackList = new ArrayList<>(score.getTrackList());
		for (MMLTrack track : trackList) {
			InstClass inst1 = getInstByProgram( track.getProgram() );
			InstClass inst2 = getInstByProgram( track.getSongProgram() );
			if ( (inst1 != null) && (!requiredInsts.contains(inst1)) ) {
				requiredInsts.add(inst1);
			}
			if ( (inst2 != null) && (!requiredInsts.contains(inst2)) ) {
				requiredInsts.add(inst2);
			}
		}

		loadRequiredInstruments(requiredInsts);
	}

	public synchronized void loadRequiredInstruments(List<InstClass> requiredInsts) {
		// load required Instruments
		List<Instrument> loadedList = Arrays.asList(synthesizer.getLoadedInstruments());
		for (InstClass inst : requiredInsts) {
			if (inst.isMissingPreview()) continue;
			try {
				Instrument instrument = inst.getInstrument();
				if (!loadedList.contains(instrument) && !synthesizer.loadInstrument(instrument)) {
					throw new IllegalStateException("Cannot load instrument: " + inst);
				}
				loadRecordedSlurs(inst);
			} catch (OutOfMemoryError e) {
				AppErrorHandler.getInstance().exec();
				System.exit(1);
			}
		}
	}

	public Sequencer getSequencer() {
		return sequencer;
	}

	private void loadRecordedSlurs(InstClass inst) {
		if (channel.length >= MAX_MIDI_PART && CapturedSlurs.isNativePack(inst)) {
			recordedSlurs.computeIfAbsent(inst, key -> new CapturedSlurs(key, synthesizer));
		}
	}

	public Synthesizer getSynthesizer() {
		return synthesizer;
	}

	private void initializeSynthesizer() throws InvalidMidiDataException, IOException, MidiUnavailableException {
		this.channel = this.synthesizer.getChannels();
		this.midiChannelProgram = new int[ this.channel.length ];
		for (int i = 0; i < this.channel.length; i++) {
			this.playNoteList.add(new MMLNoteEvent[MAX_CHANNEL_PLAY_NOTE]);
			this.playMidiNoteList.add(new int[MAX_CHANNEL_PLAY_NOTE]);
		}

		for (MidiChannel ch : this.channel) {
			ch.programChange(DLS_BANK, 0);

			/* ctrl 91 汎用エフェクト 1(リバーブ) */
			ch.controlChange(91, 0);

			// sustain off
			ch.controlChange(64, 0);
		}

		// デフォルトSoundBankのドラム以外をアンロードする.
		var sb = this.synthesizer.getDefaultSoundbank();
		var list = new ArrayList<Patch>();
		for (var inst : sb.getInstruments()) {
			var p = inst.getPatch();
			if (p instanceof com.sun.media.sound.ModelPatch patch) {
				if (!patch.isPercussion()) {
					list.add(patch);
				}
			}
		}
		this.synthesizer.unloadInstruments(sb, list.toArray(Patch[]::new));

		all();
	}

	public List<InstClass> getAllInst() {
		return insts;
	}

	public InstClass[] getAvailableInstByInstType(List<InstType> e) {
		return insts.stream()
				.filter(inst -> e.contains(inst.getType()))
				.toArray(size -> new InstClass[size]);
	}

	/** Menus follow editing mode; playback can still resolve the other bank's existing tracks. */
	public InstClass[] getEditorInstByInstType(List<InstType> types) {
		List<InstClass> source = MabiIccoProperties.getInstance().pcMabinogiEditing.get() && isPcSoundAvailable()
				? pcInsts : selectedInsts.isEmpty() && !selectedProfileLoaded ? insts : selectedInsts;
		return source.stream().filter(inst -> types.contains(inst.getType())).toArray(InstClass[]::new);
	}

	public synchronized InstClass getInstByProgram(int program) {
		for (InstClass inst : insts) {
			if (inst.getProgram() == program) {
				return inst;
			}
		}

		// Do not alias another bank's same numbered instrument to a recorded preview.
		if ((usingRecordedPack || isPcSoundAvailable() || (selectedProfileLoaded && !instsMap.isEmpty())) && program >= 0) {
			return missingPreviews.computeIfAbsent(program, InstClass::missingPreview);
		}

		// Bank情報を除去して比較する
		for (InstClass inst : insts) {
			if (InstClass.toMidiProram(inst.getProgram()) == InstClass.toMidiProram(program)) {
				return inst;
			}
		}

		return null;
	}

	public int defaultTrackProgram() {
		if (!selectedInsts.isEmpty() || isPcSoundAvailable()) {
			InstClass[] available = getEditorInstByInstType(InstType.MAIN_INST_LIST);
			for (InstClass inst : available) if (inst.getProgram() == 0) return 0;
			if (available.length > 0) return available[0].getProgram();
		}
		if (usingRecordedPack && getInstByProgram(0).isMissingPreview()) {
			return insts.stream().filter(inst -> InstType.MAIN_INST_LIST.contains(inst.getType()))
					.mapToInt(InstClass::getProgram).findFirst().orElse(0);
		}
		return 0;
	}

	/**
	 * トラックIndexとパートIndexからチャンネル番号を得る.
	 * @param trackIndex
	 * @param partIndex
	 * @return
	 */
	private int getChannel(int trackIndex, int partIndex) {
		return trackIndex * NUM_CHANNEL_ON_TRACK + partIndex;
	}

	/**
	 * 単音再生
	 */
	public void playNote(MMLScore score, int note, int velocity, int trackIndex, int partIndex) {
		int channel = getChannel(trackIndex, partIndex);
		MMLNoteEvent playNote = this.playNoteList.get(channel)[0];
		if ( (playNote == null) || (playNote.getNote() != note) ) {
			playNote = new MMLNoteEvent(note, 0, 0, velocity);
		}
		playNotes(score, new MMLNoteEvent[] { playNote }, trackIndex, partIndex);
	}

	public void playDrum(boolean isMidi, int note, int velocity, int program) {
		int channel = 9;
		int bank = 0;
		if (isMidi) {
			program = 0;
		} else {
			bank = DLS_BANK;
		}
		MidiChannel midiChannel = this.channel[channel];
		midiChannel.setMute(false);
		midiChannel.controlChange(10, 64);
		midiChannel.controlChange(7, 100);
		midiChannel.programChange(bank, program);
		if (note >= 0 && (isMidi || !getInstByProgram(program).isMissingPreview())) {
			midiChannel.noteOn(isMidi ? note : getInstByProgram(program).convertNoteMML2Midi(note), velocity);
		} else {
			midiChannel.allNotesOff();
		}
	}

	/** 和音再生 */
	public void playNotes(MMLScore score, MMLNoteEvent[] noteList, int trackIndex, int partIndex) {
		int channel = getChannel(trackIndex, partIndex);

		/* シーケンサによる再生中は鳴らさない */
		if (sequencer.isRunning()) {
			return;
		}
		if (channel >= this.channel.length) {
			return;
		}
		updateMidiControl(score);

		// Mute設定は変更せず, 一時的にチャンネルのミュートを解除する
		this.channel[channel].setMute(false); // TODO: ミュート & エレキギター/チェロ/ヴァイオリンなどのチャネルだと、残音が残ってしまう.

		setTrackPanpot(trackIndex, 64);
		setTrackVolume(trackIndex, MMLTrack.INITIAL_VOLUME);
		MMLNoteEvent[] playNoteEvents = this.playNoteList.get(channel);
		int[] playMidiNote = this.playMidiNoteList.get(channel);
		MidiChannel midiChannel = this.channel[channel];
		int program = midiChannelProgram[channel];
		var instClass = getInstByProgram(program);

		for (int i = 0; i < playNoteEvents.length; i++) {
			MMLNoteEvent note = null;
			if ( (noteList != null) && (i < noteList.length) ) {
				note = noteList[i];
			}
			if ( (note == null) || (!note.equals(playNoteEvents[i])) ) {
				if (playNoteEvents[i] != null) {
					midiChannel.noteOff( playMidiNote[i] );
					playNoteEvents[i] = null;
				}
			}
			if ( (note != null) && (!note.equals(playNoteEvents[i])) && !instClass.isMissingPreview()) {
				int velocity = convertVelocityOnAtt(instClass, note.getNote(), note.getVelocity());
				int midiNote = instClass.convertNoteMML2Midi(note.getNote());
				if (midiNote >= 0) {
					midiChannel.noteOn(midiNote, velocity);
				}
				playNoteEvents[i] = note;
				playMidiNote[i] = midiNote;
			}
		}
	}

	/**
	 * 歌パートのプログラム番号を選択する
	 * @param program
	 * @param songProgram
	 * @return
	 */
	public int selectSongProgram(int program, int songProgram) {
		int ret = program;
		if ((getInstByProgram(program).getType() != InstType.VOICE) && (songProgram >= 0)) {
			ret = songProgram;
		}
		return ret;
	}

	private void changeProgram(int trackIndex, int program, int songProgram) {
		int midiProgram = InstClass.toMidiProram(program);
		int bank = InstClass.toMidiBank(program);
		bank += DLS_BANK;

		if ((program & InstClass.DRUM) != 0) {
			bank = DRUM_BANK;
			program -= InstClass.DRUM;
		}
		int chorusChannel = getChannel(trackIndex, CHORUS_INDEX);
		for (int i = getChannel(trackIndex, 0); i < chorusChannel; i++) {
			channel[i].programChange(bank, midiProgram);
			midiChannelProgram[i] = program;
			channel[i + BASE_MIDI_PART].programChange(bank, midiProgram);
			midiChannelProgram[i + BASE_MIDI_PART] = program;
			if (channel.length >= BASE_MIDI_PART * 4) {
				channel[i + BASE_MIDI_PART * 2].programChange(CapturedSlurs.UP_BANK, midiProgram);
				channel[i + BASE_MIDI_PART * 3].programChange(CapturedSlurs.DOWN_BANK, midiProgram);
			}
		}

		int song = selectSongProgram(program, songProgram);
		channel[chorusChannel].programChange(DLS_BANK, song);
		channel[chorusChannel + BASE_MIDI_PART].programChange(DLS_BANK, song);
		if (channel.length >= BASE_MIDI_PART * 4) {
			channel[chorusChannel + BASE_MIDI_PART * 2].programChange(CapturedSlurs.UP_BANK, InstClass.toMidiProram(song));
			channel[chorusChannel + BASE_MIDI_PART * 3].programChange(CapturedSlurs.DOWN_BANK, InstClass.toMidiProram(song));
		}
	}

	/**
	 * 指定したトラックのパンポットを設定します.
	 * @param trackIndex
	 * @param panpot
	 */
	public void setTrackPanpot(int trackIndex, int panpot) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}

		for (int i = getChannel(trackIndex, 0); i < getChannel(trackIndex+1, 0); i++) {
			for (int voice = i; voice < channel.length; voice += BASE_MIDI_PART)
				channel[voice].controlChange(10, panpot);
		}
	}

	/**
	 * 指定したトラックのメイン・ボリュームを設定します.
	 * @param trackIndex
	 * @param volume
	 */
	public void setTrackVolume(int trackIndex, int volume) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}

		for (int i = getChannel(trackIndex, 0); i < getChannel(trackIndex+1, 0); i++) {
			for (int voice = i; voice < channel.length; voice += BASE_MIDI_PART)
				channel[voice].controlChange(7, volume);
		}
	}

	public void toggleMute(int trackIndex) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}

		muteState[trackIndex] = !muteState[trackIndex];
		midiSetMuteState();
	}

	public void setMute(int trackIndex, boolean mute) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}

		muteState[trackIndex] = mute;
		midiSetMuteState();
	}

	public boolean getMute(int trackIndex) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}
		return muteState[trackIndex];
	}

	public void solo(int trackIndex) {
		if ( (trackIndex < 0) || (trackIndex >= MMLScore.MAX_TRACK) ) {
			throw new IllegalArgumentException("trackIndex: " + trackIndex);
		}

		for (int i = 0; i < muteState.length; i++) {
			muteState[i] = (i != trackIndex);
		}
		midiSetMuteState();
	}

	public void all() {
		for (int i = 0; i < muteState.length; i++) {
			muteState[i] = false;
		}
		midiSetMuteState();
	}

	/** MIDIにMuteStateを反映する. */
	private void midiSetMuteState() {
		for (int i = 0; i < muteState.length; i++) {
			for (int chIndex = getChannel(i, 0); chIndex < getChannel(i+1, 0); chIndex++) {
				for (int voice = chIndex; voice < channel.length; voice += BASE_MIDI_PART)
					channel[voice].setMute(muteState[i]);
			}
		}
	}

	public void updateMidiControl(MMLScore score) {
		int trackCount = 0;
		for (MMLTrack mmlTrack : score.getTrackList()) {
			this.setTrackPanpot(trackCount, mmlTrack.getPanpot());
			this.setTrackVolume(trackCount, mmlTrack.getVolume());
			this.changeProgram(trackCount, mmlTrack.getProgram(), mmlTrack.getSongProgram());
			trackCount++;
		}
	}

	/**
	 * MIDIシーケンスを作成します。
	 * チャンネル構成変更後したので使用できない。
	 * @throws InvalidMidiDataException 
	 */
	public Sequence createSequenceForPlay(MMLScore score) throws InvalidMidiDataException {
		return createSequence(score, 1, true, false, true);
	}

	/**
	 * MIDIシーケンスを作成します。
	 * @throws InvalidMidiDataException 
	 */
	public Sequence createSequenceForMidi(MMLScore score) throws InvalidMidiDataException {
		return createSequence(score, 0, false, true, false);
	}

	/**
	 * MIDIシーケンスを作成します。
	 * @param score
	 * @param startOffset
	 * @param attackDelayCorrect
	 * @param withMeta
	 * @return
	 * @throws InvalidMidiDataException
	 */
	private Sequence createSequence(MMLScore score, int startOffset, boolean attackDelayCorrect, boolean withMeta, boolean withMute) throws InvalidMidiDataException {
		Sequence sequence = new Sequence(Sequence.PPQ, MMLTickTable.TPQN);
		int totalTick = score.getTotalTickLength();
		Track track = sequence.createTrack();
		// A silent V0 tail creates no note messages. Keep the conductor track
		// alive through the last written note, including when seeking into it.
		track.add(new MidiEvent(new MetaMessage(0x2f, new byte[0], 0), totalTick));

		// マーカー
		if (withMeta) {
			for (Marker marker : score.getMarkerList()) {
				var data = marker.getMetaData();
				track.add(new MidiEvent(new MetaMessage(Marker.META, data, data.length), marker.getTickOffset()));
			}
		}

		// グローバルテンポ
		List<MMLTempoEvent> globalTempoList = score.getTempoEventList();
		for (MMLTempoEvent tempoEvent : globalTempoList) {
			byte[] tempo = tempoEvent.getMetaData();
			int tickOffset = tempoEvent.getTickOffset();
			if (tickOffset >= totalTick) {
				break;
			}
			track.add(new MidiEvent(new MetaMessage(MMLTempoEvent.META, tempo, tempo.length), tickOffset));
		}

		int trackCount = 0;
		for (MMLTrack mmlTrack : score.getTrackList()) {
			convertMidiTrack(sequence.createTrack(), mmlTrack, trackCount, mmlTrack.getProgram(), startOffset, attackDelayCorrect, withMeta, withMute);
			if (mmlTrack.getSongProgram() >= 0) {
				convertMidiTrack(sequence.createTrack(), mmlTrack, trackCount+MMLScore.MAX_TRACK, mmlTrack.getSongProgram(), startOffset, attackDelayCorrect, withMeta, withMute);
			}
			trackCount++;
			if (trackCount >= this.channel.length) {
				break;
			}
		}

		return sequence;
	}

	/**
	 * 全パートを単独チャンネルで鳴らすシーケンスを作成する
	 * @param score
	 * @return
	 * @throws InvalidMidiDataException
	 */
	public Sequence createSequenceOnSepChannel(MMLScore score) throws InvalidMidiDataException {
		return createSequenceOnSepChannel(score, 0);
	}

	public Sequence createSequenceOnSepChannel(MMLScore score, long resumeTick) throws InvalidMidiDataException {
		return createSequenceOnSepChannel(score, resumeTick, null);
	}

	private Sequence createSequenceOnSepChannel(MMLScore score, long resumeTick, RangePlayback range) throws InvalidMidiDataException {
		Sequence result = buildPreviewTracks(score, resumeTick, range);
		return range == null ? result : range.clip(result, score.getTempoOnTick(range.start));
	}

	private Sequence buildPreviewTracks(MMLScore score, long resumeTick, RangePlayback range) throws InvalidMidiDataException {
		Sequence sequence = new Sequence(Sequence.PPQ, MMLTickTable.TPQN);
		int totalTick = score.getTotalTickLength();
		Track track = sequence.createTrack();
		// A silent V0 tail creates no note messages. Keep the conductor track
		// alive through the last written note, including when seeking into it.
		track.add(new MidiEvent(new MetaMessage(0x2f, new byte[0], 0), totalTick));

		// グローバルテンポ
		List<MMLTempoEvent> globalTempoList = score.getTempoEventList();
		for (MMLTempoEvent tempoEvent : globalTempoList) {
			byte[] tempo = tempoEvent.getMetaData();
			int tickOffset = tempoEvent.getTickOffset();
			if (tickOffset >= totalTick) {
				break;
			}
			track.add(new MidiEvent(new MetaMessage(MMLTempoEvent.META, tempo, tempo.length), tickOffset));
		}

		int trackIndex = 0;
		for (MMLTrack mmlTrack : score.getTrackList()) {
			for (int i = 0; i < NUM_CHANNEL_ON_TRACK; i++) {
				int program = mmlTrack.getProgram();
				if ((i == CHORUS_INDEX) && (mmlTrack.getSongProgram() >= 0)) {
					program = mmlTrack.getSongProgram();
				}
				boolean[] enablePart = InstClass.getEnablePartByProgram(program);
				if (enablePart[i]) {
					var eventList = mmlTrack.getMMLEventAtIndex(i).getMMLNoteEventList();
					if (eventList.size() > 0) {
						int channel = getChannel(trackIndex, i);
						var instClass = getInstByProgram(program);
						if (instClass.isMissingPreview()) continue;
						if (TiePreview.isEnabled() && TiePreview.supportsPitchConnection(instClass)) {
							TiePreview.appendPart(sequence.createTrack(), eventList, instClass,
									channel, channel + BASE_MIDI_PART, mmlTrack.getAttackDelayCorrect(i), resumeTick,
									(note, velocity) -> convertVelocityOnAtt(instClass, note, velocity),
									instClass.getProgram() == program ? recordedSlurs.get(instClass) : null,
									globalTempoList, BASE_MIDI_PART, range);
						} else {
							MMLMidiTrack midiTrack = new MMLMidiTrack(instClass);
							midiTrack.setAttackDelayCorrect(mmlTrack.getAttackDelayCorrect(i));
							midiTrack.add(eventList);
							convertMidiPart(sequence.createTrack(), midiTrack.getNoteEventList(), channel, instClass, range == null ? 1 : 0, true);
						}
					}
				}
			}
			trackIndex++;
		}

		return sequence;
	}

	/**
	 * トラックに含まれるすべてのMMLEventListを1つのMIDIトラックに変換します.
	 * @param track
	 * @param channel
	 * @throws InvalidMidiDataException
	 */
	private void convertMidiTrack(Track track, MMLTrack mmlTrack, int channel, int targetProgram, int startOffset, boolean attackDelayCorrect, boolean withMeta, boolean withMute) throws InvalidMidiDataException {
		// トラック名
		if (withMeta) {
			var nameData = mmlTrack.getTrackName().getBytes();
			MetaMessage nameMessage = new MetaMessage(3, nameData, nameData.length);
			track.add(new MidiEvent(nameMessage, 0));
		}

		boolean[] enablePart = InstClass.getEnablePartByProgram(targetProgram);
		InstClass instClass = getInstByProgram(targetProgram);
		MMLMidiTrack midiTrack = new MMLMidiTrack(instClass);
		for (int i = 0; i < enablePart.length; i++) {
			if (enablePart[i]) {
				if (attackDelayCorrect) {
					midiTrack.setAttackDelayCorrect(mmlTrack.getAttackDelayCorrect(i));
				}
				MMLEventList eventList = mmlTrack.getMMLEventAtIndex(i);
				midiTrack.add(eventList.getMMLNoteEventList());
			}
		}
		convertMidiPart(track, midiTrack.getNoteEventList(), channel, instClass, startOffset, withMute);
	}

	private void convertMidiPart(Track track, List<MMLNoteEvent> eventList, int channel, InstClass inst, int startOffset, boolean withMute) throws InvalidMidiDataException {
		if (withMute && inst.isMissingPreview()) return;
		int velocity = MMLNoteEvent.INIT_VOL;
		int targetProgram = inst.getProgram();

		// Program Change
		ShortMessage pcMessage = new ExtendMessage(ShortMessage.PROGRAM_CHANGE, 
				channel,
				targetProgram & 0xff,
				0);
		track.add(new MidiEvent(pcMessage, 0));

		// Noteイベントの変換
		for ( MMLNoteEvent noteEvent : eventList ) {
			if (withMute && noteEvent.isMute()) {
				continue;
			}
			int note = noteEvent.getNote();
			int tick = noteEvent.getTick();
			int tickOffset = noteEvent.getTickOffset() + startOffset;
			int endTickOffset = tickOffset + tick - startOffset;

			// ボリュームの変更
			if (noteEvent.getVelocity() >= 0) {
				velocity = convertVelocityOnAtt(inst, note, noteEvent.getVelocity());
			}

			try {
				int midiNote = inst.convertNoteMML2Midi(note);
				// ON イベント作成
				MidiMessage message1 = new ExtendMessage(ShortMessage.NOTE_ON, 
						channel,
						midiNote,
						velocity);
				track.add(new MidiEvent(message1, tickOffset));

				// Off イベント作成
				MidiMessage message2 = new ExtendMessage(ShortMessage.NOTE_OFF,
						channel, 
						midiNote,
						0);
				track.add(new MidiEvent(message2, endTickOffset));
			} catch (InvalidMidiDataException e) {
				e.printStackTrace();
			}
		}
	}

	/**
	 * 音源のAttenuationをVelocityに反映する.
	 * @param inst  音源
	 * @param note  変換前のNote
	 * @param velocity  変換前のVelocity
	 * @return  変換後のVelocity
	 */
	private int convertVelocityOnAtt(InstClass inst, int note, int velocity) {
		velocity = inst.getType().convertVelocityMML2Midi(velocity);
		if (velocity == 0) {
			return 0;
		}

		double attenuation = inst.getAttention(note);
		velocity = (int) Math.sqrt( Math.pow(10.0, attenuation/20) * (double)(velocity * velocity) );

		return velocity;
	}

	public List<MidiDevice.Info> getMidiInDevice() {
		ArrayList<MidiDevice.Info> midiDeviceList = new ArrayList<>();
		for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
			try {
				MidiDevice device = MidiSystem.getMidiDevice(info);
				if ( (device.getMaxTransmitters() != 0) && (device.getMaxReceivers() == 0) ) {
					// -1は制限なし.
					midiDeviceList.add(device.getDeviceInfo());
				}
			} catch (MidiUnavailableException e) {
				e.printStackTrace();
			}
		}
		return midiDeviceList;
	}

	public static void main(String[] args) {
		try {
			InstClass.debug = true;
			MabiDLS midi = new MabiDLS();
			midi.initializeMIDI();
			for (MidiDevice.Info info : MidiSystem.getMidiDeviceInfo()) {
				System.out.println(info);
			}
			var fileList = new ArrayList<File>();
//			for (String t : DEFALUT_DLS_PATH) {
			for (var file : MabiIccoProperties.getInstance().getDlsFile()) {
				fileList.add(file);
			}
			DLSLoader.noParallel = true;
			midi.loadingDLSFiles(fileList, null);
			System.exit(0);
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
}
