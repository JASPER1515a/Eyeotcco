/*
 * Copyright (C) 2013-2024 たんらる
 */

package jp.fourthline.mmlTools.parser;

import java.util.Iterator;

import jp.fourthline.mmlTools.MMLEvent;
import jp.fourthline.mmlTools.MMLNoteEvent;
import jp.fourthline.mmlTools.MMLTempoEvent;
import jp.fourthline.mmlTools.core.MMLTokenizer;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.core.ParserWarn3ML;
import jp.fourthline.mmlTools.core.TuningBase;
import jp.fourthline.mmlTools.core.MMLException;

public final class MMLEventParser implements Iterator<MMLEvent> {
	private final MMLTokenizer tokenizer;
	private final MelodyParser parser;

	public MMLEventParser(String mml) {
		this(mml, 0);
	}

	/**
	 * 開始オフセットを指定してパーサーを生成する
	 * @param mml
	 * @param startOffset
	 */
	public MMLEventParser(String mml, int startOffset) {
		this.totalTick = startOffset;
		this.startOffset = startOffset;
		tokenizer = new MMLTokenizer(mml);
		parser = new MelodyParser(mml);
	}

	public static int firstNoteNumber(String mml) {
		MMLEventParser parser = new MMLEventParser(mml);
		while (parser.hasNext()) {
			MMLEvent e = parser.next();
			if (e instanceof MMLNoteEvent) {
				return ((MMLNoteEvent)e).getNote();
			}
		}

		return -1;
	}

	private MMLEvent nextItem = null;

	// MMLパース用
	private boolean hasTie = false;
	private boolean explicitTie = false;
	private int totalTick = 0;
	private final int startOffset;
	private MMLNoteEvent prevNoteEvent = null;
	private int volume = MMLNoteEvent.INIT_VOL;
	private int tuningFirstTick = 0;
	private int tuningTiedCount = 0;

	/**
	 * @return すべてMMLパースが終っているときは、nullを返す.
	 */
	private MMLEvent parseNextEvent() {
		while (tokenizer.hasNext()) {
			String token = tokenizer.next();
			char firstC = token.charAt(0);
			if ( firstC == '&' ) {
				hasTie = true;
				explicitTie = false;
				continue;
			}
			// A redundant absolute octave is valid MML and marks an editable tie
			// boundary. Ordinary generated duration ties retain their old semantics.
			if (hasTie && (firstC == 'o' || firstC == 'O')) explicitTie = true;
			if ( (firstC == 'v') || (firstC == 'V') ) {
				try {
					int nextVolume = Integer.parseInt( token.substring(1) );
					if ( (nextVolume >= 0) && (nextVolume <= MMLNoteEvent.MAX_VOL) ) {
						volume = nextVolume;
					}
					continue;
				} catch (NumberFormatException e) {
					System.err.println(e.getMessage());
				}
			}
			if ( (firstC == 't') || (firstC == 'T') ) {
				try {
					int tempo = Integer.parseInt( token.substring(1) );
					nextItem = new MMLTempoEvent(tempo, totalTick, totalTick == startOffset);
				} catch (IllegalArgumentException e) {
					continue;
				}

				return nextItem;
			}
			try {
				int tick = parser.noteGT(token);
				if (MMLTokenizer.isNote(firstC)) {
					/* tie でかつ、同じノートであれば、前のNoteEventにTickを加算する */
					boolean linked = hasTie && prevNoteEvent != null && prevNoteEvent.getEndTick() == totalTick
							&& parser.getNoteNumber() >= -1;
					if ( linked && !explicitTie && (prevNoteEvent.getNote() == parser.getNoteNumber())) {
						int prevTick = prevNoteEvent.getTick();
						if (tuningTiedCount == 0) {
							tuningFirstTick = prevTick;
						}
						if ( (tuningFirstTick == tick) && (TuningBase.getInstance(tick) != null) ) {
							if (++tuningTiedCount >= 3) {
								// 同一4連以上場合調律符として扱う.
								prevNoteEvent.setTuningNote(TuningBase.getInstance(tick));
							}
						}
						prevNoteEvent.setTick(prevTick + tick);
						prevNoteEvent.addTieOffset(prevTick);
						prevNoteEvent.getIndexOfMMLString()[1] = tokenizer.getIndex()[1];
					} else if (parser.getNoteNumber() >= -1) {
						if (linked) prevNoteEvent.setTieToNext(true);
						nextItem = prevNoteEvent;
						prevNoteEvent = new MMLNoteEvent(parser.getNoteNumber(), tick, totalTick, volume);
						prevNoteEvent.setIndexOfMMLString(tokenizer.getIndex());
					}

					if (!hasTie) {
						tuningTiedCount = 0;
					}
					hasTie = false;
					explicitTie = false;
					totalTick += tick;
					if (nextItem != null) {
						return nextItem;
					}
				} 
			} catch (MMLException | ParserWarn3ML e) {
				System.err.println(e.getMessage());
			}

		}

		nextItem = prevNoteEvent;
		prevNoteEvent = null;

		return nextItem;
	}

	@Override
	public boolean hasNext() {
		if (nextItem == null) {
			parseNextEvent();
		}

		return nextItem != null;
	}

	@Override
	public MMLEvent next() {
		if (nextItem == null) {
			return parseNextEvent();
		}

		MMLEvent returnEvent = nextItem;
		nextItem = null;

		return returnEvent;
	}

	@Override
	public void remove() {
		tokenizer.remove();
	}
}
