/*
 * Copyright (C) 2021-2024 たんらる
 */

package jp.fourthline.mabiicco.midi;

import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.Objects;

import javax.sound.midi.InvalidMidiDataException;
import javax.sound.midi.MidiMessage;
import javax.sound.midi.ShortMessage;

import jp.fourthline.mabiicco.ui.PolyphonyMonitor;

import javax.sound.midi.Receiver;


/**
 * MIDIチャネルを拡張したメッセージ.
 * っていうか, SoftShortMessage っていうのがあるのだが。
 */
public final class ExtendMessage extends ShortMessage {
	static public boolean debug = false;

	private final int channel;
	// The sequencer owns the event and its timestamp. Never mutate either from the UI thread.
	private volatile ExtendMessage liveValue;

	void setLiveValue(ExtendMessage value) {
		liveValue = value;
	}

	private ExtendMessage current() {
		var value = liveValue;
		return value == null ? this : value;
	}

	public ExtendMessage(int command, int channel, int data1, int data2) throws InvalidMidiDataException {
		super(command, channel & 0xf, data1, data2);
		this.channel = channel;
	}

	@Override
	public int getChannel() {
		return this.channel;
	}

	@Override
	public Object clone() {
		try {
			return new ExtendMessage(getCommand(), channel, getData1(), getData2());
		} catch (InvalidMidiDataException impossible) {
			throw new AssertionError(impossible);
		}
	}

	/**
	 * ExtendMessage以外を使わないようにするレシーバのラッパ.
	 */
	public static final class ExtendReceiver implements Receiver {
		private final Receiver target;
		private final boolean[][] cache;
		private final boolean[] touched;
		private boolean closed;

		public ExtendReceiver(Receiver target, int maxChannel) {
			this.target = Objects.requireNonNull(target);
			if (maxChannel <= 0) throw new IllegalArgumentException("maxChannel must be positive");
			cache = new boolean[maxChannel][];
			touched = new boolean[maxChannel];
			for (int i = 0; i < cache.length; i++) {
				cache[i] = new boolean[128];
				for (int j = 0; j < cache[i].length; j++) {
					cache[i][j] = false;
				}
			}
		}

		/**
		 * 停止動作エミュレート
		 * Note ON キャッシュより、ON = 0 送信する
		 */
		private void allStop() {
			for (int i = 0; i < cache.length; i++) {
				if (!touched[i]) continue;
				for (int j = 0; j < cache[i].length; j++) {
					if (cache[i][j]) {
						sendReset(ShortMessage.NOTE_ON, i, j, 0);
						cache[i][j] = false;
					}
				}
				// Stop release tails before resetting pitch. A later ordinary note,
				// stopped playback, or loop must never inherit a connected-note bend.
				sendReset(ShortMessage.CONTROL_CHANGE, i, 120, 0);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 64, 0);
				sendReset(ShortMessage.PITCH_BEND, i, 0, 64);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 11, 127);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 101, 0);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 100, 0);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 6, 2);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 38, 0);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 101, 127);
				sendReset(ShortMessage.CONTROL_CHANGE, i, 100, 127);
				touched[i] = false;
			}
			// The native synth also owns direct keyboard-click notes, which are
			// outside this receiver's cache. No synth is required for offline tests.
			// During a range loop the sequencer emits a stop for every wrap.
			// The touched channels above cover all preview voices. Reinitializing
			// every synth channel here would add a pause to each repetition.
			MabiDLS dls = MabiDLS.getInstance();
			if (!dls.isRangeLoopActive() && dls.getSynthesizer() != null) dls.allNoteOff();
		}

		private void sendReset(int command, int channel, int data1, int data2) {
			try {
				target.send(new ExtendMessage(command, channel, data1, data2), -1);
			} catch (InvalidMidiDataException impossible) {
				throw new AssertionError(impossible);
			}
		}

		private static boolean isPreviewControl(int controller) {
			return switch (controller) {
				case 6, 7, 10, 11, 38, 64, 100, 101, 120, 121, 123 -> true;
				default -> false;
			};
		}

		private String messageString(MidiMessage message, long timeStamp) {
			StringBuilder sb = new StringBuilder();
			int cmd = message.getStatus() & 0xf0;
			int ch = message.getStatus() & 0x0f;
			sb.append(message.getClass().getName()).append(' ');
			switch (cmd) {
			case ShortMessage.NOTE_OFF: sb.append("NOTE_OFF"); break;
			case ShortMessage.NOTE_ON:  sb.append("NOTE_ON"); break;
			case ShortMessage.PROGRAM_CHANGE: sb.append("PROGRAM_CHANGE"); break;
			case ShortMessage.PITCH_BEND: sb.append("PITCH_BEND"); break;
			case ShortMessage.CONTROL_CHANGE: sb.append("CONTROL_CHANGE"); break;
			default: sb.append("unkown(").append(cmd).append(")");
			}
			sb.append(' ');
			sb.append(ch).append(' ');
			if (message instanceof ExtendMessage e) {
				sb.append("ch=").append(e.getChannel()).append(' ');
			}
			for (var b : message.getMessage()) {
				sb.append(b).append(' ');
			}
			return sb.toString();
		}

		@Override
		public synchronized void send(MidiMessage message, long timeStamp) {
			if (closed) return;
			if (message instanceof RangePlayback.FirstPass attack) {
				attack.play(this, timeStamp);
				return;
			}
			if (message instanceof ExtendMessage original) {
				ExtendMessage e = original.current();
				message = e;
				int cmd = e.getCommand();
				int ch = e.getChannel();
				if (ch < 0 || ch >= cache.length) return;
				if ( (cmd == ShortMessage.NOTE_ON) || (cmd == ShortMessage.NOTE_OFF) ) {
					int note = e.getData1();
					cache[ch][note] = (cmd == ShortMessage.NOTE_ON) && e.getData2() > 0;
				} else if (cmd == ShortMessage.CONTROL_CHANGE && isPreviewControl(e.getData1())) {
					if (e.getData1() == 120 || e.getData1() == 123) Arrays.fill(cache[ch], false);
				} else if (cmd != ShortMessage.PITCH_BEND) {
					// Bank-aware program selection remains in MabiDLS. Do not pass
					// arbitrary CCs or accidental modulo-16 sequencer messages.
					return;
				}
				touched[ch] = true;
				target.send(message, timeStamp);
				if (debug) System.out.println(messageString(message, timeStamp));
			} else if (message instanceof ShortMessage e) {
				int cmd = e.getCommand();
				int ch = e.getChannel();
				int d = e.getData1();
				if ( (cmd == ShortMessage.CONTROL_CHANGE) && (ch == 0) && (d == 123) ) { // ch=0, all notes off
					// シーケンサーの停止が遅い場合があるため、ch0へのallnoteOffで全chノートOFFする.
					allStop();
				}
			}

			// The monitor already refreshes every 100 ms. Keep Swing work off
			// the sequencer thread during bursts of events at a loop boundary.
			if (!GraphicsEnvironment.isHeadless() && !MabiDLS.getInstance().isRangeLoopActive()
					&& MabiDLS.getInstance().getSynthesizer() != null) {
				PolyphonyMonitor.getInstance().update();
			}
		}

		@Override
		public synchronized void close() {
			if (closed) return;
			allStop();
			closed = true;
			target.close();
		}
	}
}
