/*
 * Copyright (C) 2025 たんらる
 */

package jp.fourthline.mabiicco.midi;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;


public final class DLSLoader implements Comparator<File> {
	private final List<File> fileList;

	private static final List<String> priorityList = List.of("MSXspirit01.dls", "MSXspirit02.dls", "MSXspirit03.dls", "MSXspirit04.dls");
	public static boolean noParallel = false;
	public static final int DLS_LOAD_LIMIT = 64;

	public DLSLoader(List<File> list) {
		var fileList = new ArrayList<File>();
		for (var f : list) {
			var file = fixFile(f);
			if (!fileList.contains(file)) {
				if (file.exists()) {
					if (fileList.size() < DLS_LOAD_LIMIT) {
						fileList.add(file);
					} else {
						break;
					}
				}
			}
		}

		// The first bank providing each program wins. Keep the dialog's priority order.
		this.fileList = List.copyOf(fileList);
	}

	public List<File> getFileList() {
		return fileList;
	}

	@Override
	public int compare(File o1, File o2) {
		String s1 = o1.getName();
		String s2 = o2.getName();
		if (priorityList.contains(s1) && priorityList.contains(s2)) {
			return Integer.compare(priorityList.indexOf(s1), priorityList.indexOf(s2));
		} else if (priorityList.contains(s1)) {
			return -1;
		} else if (priorityList.contains(s2)) {
			return 1;
		} else {
			return s1.compareTo(s2);
		}
	}

	private File fixFile(File file) {
		if (!file.isAbsolute() && !file.exists()) {
			// 各Rootディレクトリを探索します.
			for (Path path : FileSystems.getDefault().getRootDirectories()) {
				File aFile = new File(path.toString() + file.getPath());
				if (aFile.exists()) {
					file = aFile;
					break;
				}
			}
		}
		return file;
	}

	private List<List<InstClass>> fileLoad(DoubleConsumer progress) throws IOException {
		List<PInputStream> ccList = new ArrayList<>();
		try {
			for (File file : fileList) {
				// Never drop a failed future: each result must match its original file.
				PInputStream stream = new PInputStream(file);
				ccList.add(stream);
				if (noParallel) stream.cf.join();
			}
			var futures = ccList.stream().map(t -> t.cf).toArray(CompletableFuture[]::new);
			var all = CompletableFuture.allOf(futures);
			int total = PInputStream.sumTotal(ccList);
			while (!all.isDone()) {
				updateProgress(PInputStream.sumCurrent(ccList), total, progress);
				TimeUnit.MILLISECONDS.sleep(100);
			}
			updateProgress(PInputStream.sumCurrent(ccList), total, progress);
			return ccList.stream().map(t -> t.cf.join()).toList();
		} catch (CompletionException e) {
			if (e.getCause() instanceof IOException failure) throw failure;
			throw new IOException("DLS load failed", e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("DLS load interrupted", e);
		}
	}

	private void updateProgress(int current, int total, DoubleConsumer progress) {
		if (progress != null) {
			if (total > 0) {
				double p = (double)current/total;
				progress.accept(p);
			}
		}
	}

	public List<File> load(DoubleConsumer progress, List<InstClass> insts, Map<File, List<InstClass>> instsMap) throws IOException {
		if (fileList.isEmpty()) throw new IOException("No available DLS files");
		var ccList = fileLoad(progress);

		// All files were opened and parsed successfully before replacing live data.
		insts.clear();
		instsMap.clear();
		for (int i = 0; i < fileList.size(); i++) {
			List<InstClass> addList = new ArrayList<>();
			for (InstClass inst : ccList.get(i)) {
				if (!insts.contains(inst)) {
					insts.add(inst);
					addList.add(inst);
				}
			}
			instsMap.put(fileList.get(i), addList);
		}

		return fileList;
	}

	private static class PInputStream extends BufferedInputStream {
		private final int total;
		private volatile int current = 0;
		private final CompletableFuture<List<InstClass>> cf;

		private static int sumTotal(List<PInputStream> list) {
			return list.stream().mapToInt(t -> t.total).sum();
		}
		private static int sumCurrent(List<PInputStream> list) {
			return list.stream().mapToInt(t -> t.current).sum();
		}

		public PInputStream(File file) throws IOException {
			super(new FileInputStream(file), 65536);
			this.total = (int)(file.length() >> 10);
			this.cf = CompletableFuture.supplyAsync(() -> {
				try (var input = this) {
					var r = InstClass.loadDLS(input, file.getName());
					current = total;
					return r;
				} catch (IOException e) {
					throw new CompletionException(e);
				}
			});
			System.out.println("[ " + file.getName() + " ]");
		}

		@Override
		public int read() throws IOException {
			int r = super.read();
			int pos = total - (available() >> 10);
			current = Math.max(current, pos);
			return r;
		}
	}
}
