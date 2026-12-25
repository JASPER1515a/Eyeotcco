/*
 * Copyright (C) 2025-2026 たんらる
 */

package jp.fourthline.mmlTools;

import java.util.ArrayList;
import java.util.List;

import jp.fourthline.mmlTools.core.MMLTickTable;
import jp.fourthline.mmlTools.core.MMLTickTable.Switch;
import jp.fourthline.mmlTools.optimizer.MMLStringOptimizer;

public class MMLConverter {
	private final Switch useTable;
	private boolean allowNOpt = false;

	public MMLConverter(Switch useTable) {
		this.useTable = useTable;
	}

	public void setOption(boolean allowNOpt) {
		this.allowNOpt = allowNOpt;
	}

	public String convertMML(List<MMLEventList> list) throws MMLExceptionList {
		// A background character count must not change the live editor's duration table.
		try (var scope = MMLTickTable.getInstance().useThreadTable(useTable == null ? Switch.FULL : useTable)) {
			List<MMLEventList> baselineParts = MobileExportOptimizer.copyParts(list, false);
			String[] baseline;
			try { baseline = getGenericMMLStrings(baselineParts); }
			catch (MMLExceptionList failure) {
				// Preserve caller-side part identity so validation can still locate failed notes.
				List<MMLExceptionList.Entry> errors = new ArrayList<>();
				for (var entry : failure.getErr()) {
					MMLEventList relation = entry.getRelationPart();
					for (int i = 0; i < baselineParts.size(); i++)
						if (baselineParts.get(i) == relation) { relation = list.get(i); break; }
					errors.add(new MMLExceptionList.Entry(relation, entry.getNote(), entry.getException()));
				}
				throw new MMLExceptionList(errors);
			}
			if (baseline == null) return null;
			if (useTable == Switch.MB) {
				if (!verifyGroup(list, baseline)) return null;
				if (MobileExportOptimizer.hasNotationTies(list)) {
					try {
						String[] candidate = getGenericMMLStrings(MobileExportOptimizer.copyParts(list, true));
						if (candidate != null && verifyGroup(list, candidate)) {
							for (int i = 0; i < baseline.length; i++) baseline[i] =
									MobileExportOptimizer.chooseShorter(list.get(i), baseline[i], candidate[i]);
						}
					} catch (MMLExceptionList | RuntimeException ignored) {
						// Some valid stored tie decompositions cannot be regenerated as a whole.
						// Keep the valid baseline when the optional compact candidate fails.
					}
				}
				for (int i = 0; i < baseline.length; i++) {
					baseline[i] = MobileExportOptimizer.compact(list.get(i), baseline[i], allowNOpt);
				}
				if (!verifyGroup(list, baseline)) return null;
			}
			List<String> nonempty = new ArrayList<>();
			for (String part : baseline) if (!part.isEmpty()) nonempty.add(part);
			return "MML@" + String.join(",", nonempty) + ";";
		}
	}

	private static boolean verifyGroup(List<MMLEventList> expected, String[] codes) {
		if (expected.size() != codes.length) return false;
		List<MMLEventList> parsed = new ArrayList<>();
		for (int i = 0; i < codes.length; i++) {
			MMLEventList part = new MMLEventList(codes[i]);
			if (!MobileExportOptimizer.sameNotes(expected.get(i), part, false)
					|| !MobileExportOptimizer.usesMobileLengths(codes[i])) return false;
			parsed.add(part);
		}
		return MobileExportOptimizer.sameGroupTempo(expected, parsed);
	}

	private String optimize(String mml) {
		var optimizer = new MMLStringOptimizer(mml).setDisableNopt(!allowNOpt);
		var r = optimizer.optimizeGen2();
		return r;
	}

	private boolean verify(MMLEventList eventList, String mml) {
		var verifyList = new MMLEventList(mml, null, 0);
		var s1 = verifyList.getMMLNoteEventList().stream().filter(t -> t.getVelocity() > 0).toList().toString();
		var s2 = eventList.getMMLNoteEventList().stream().filter(t -> t.getVelocity() > 0).toList().toString();
		var r = s1.equals(s2);
		if (!r) {
			System.out.println(mml);
			System.out.println(s2);
			System.out.println(s1);
		}
		return r;
	}

	private List<MMLEventList> makeRelationPart(List<MMLEventList> eventList, int index) {
		var list = new ArrayList<MMLEventList>();
		int n = eventList.size();
		for (int i = 1; i < n; i++) {
			list.add(eventList.get((index + i) % n));
		}
		return list;
	}

	/**
	 * 最適化済みのMML列を取得する.
	 * @return
	 * @throws MMLExceptionList 
	 */
	private String[] getGenericMMLStrings(List<MMLEventList> eventList) throws MMLExceptionList {
		String[] parts = new String[eventList.size()];
		var errList = new ArrayList<MMLExceptionList.Entry>();
		List<MMLTempoEvent> localTempoList = !eventList.isEmpty() ? new ArrayList<>(eventList.get(0).getGlobalTempoList()) : List.of();

		try {
			for (int i = 0; i < eventList.size(); i++) {
				var t = eventList.get(i);
				var mml = MMLBuilder.create(t, 0, MMLBuilder.INIT_OCT).setNoTempoVZeroCombine().toMMLStringMusicQ(localTempoList, makeRelationPart(eventList, i));
				mml = optimize(mml);

				// verify
				if (!verify(t, mml)) {
					return null;
				}
				parts[i] = mml;
			}
		} catch (MMLExceptionList e) {
			errList.addAll(e.getErr());
		}
		if (!errList.isEmpty()) {
			throw new MMLExceptionList(errList);
		}
		return parts;
	}
}
