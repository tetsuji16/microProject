/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.microproject.model.task.ProgressLineSettings;
import com.microproject.model.task.Project;
import com.microproject.util.OpenProjectFileIdentity;

/** Per-owner baselines from actual file reads or replacements, never a dirty-state ACK. */
final class MpoSidecarReceipts {
	private record Receipt(String documentId, String noteHash, ProgressLineSettings progressLines,
		Map<String, String> sidecarHashes, Set<String> taskCellWraps) { }

	// A recovery snapshot or Save As physically writes a different archive. Its value is
	// not a baseline for the open file. Keep only bounded digests, never entire note strings.
	private static final int MAX_RECEIPTS = 8;
	private final Map<Path, Receipt> receipts = new LinkedHashMap<>();
	private Path first;

	// Open may use the verified real file while Save uses the selected directory alias.
	// Never infer a receipt from an unresolvable path or a name shared by two directories.
	private static Path verifiedKey(Path path) {
		if (path == null) return null; // streams have no authority over any named file
		var identity = OpenProjectFileIdentity.capture(path.toString());
		return identity == null ? null : identity.path();
	}
	/**
	 * @param sidecars the sidecar entries this archive holds, keyed by entry name; an absent
	 * entry is remembered as absent so that a later clear at the file is still recognized
	 */
	static void remember(Project p, Path path, String documentId, byte[] notes, ProgressLineSettings progressLines,
			Map<String, byte[]> sidecars, Set<String> taskCellWraps) {
		Path key = verifiedKey(path);
		if (key == null) return;
		var state = p.getOrCreateTransientDocumentState(MpoSidecarReceipts.class, MpoSidecarReceipts::new);
		Map<String, String> hashes = new LinkedHashMap<>();
		for (var entry : sidecars.entrySet())
			hashes.put(entry.getKey(), hash(entry.getValue()));
		Receipt receipt = new Receipt(documentId, hash(notes), progressLines,
			java.util.Collections.unmodifiableMap(hashes), Set.copyOf(taskCellWraps));
		var identity = p.getOpenedFileIdentity();
		synchronized (state) {
			if (state.first == null) state.first = key;
			state.receipts.remove(key);
			state.receipts.put(key, receipt);
			if (state.receipts.size() > MAX_RECEIPTS) {
				var active = identity == null ? state.first : identity.path();
				state.receipts.keySet().stream().filter(k -> !k.equals(active) && !k.equals(key))
					.findFirst().ifPresent(state.receipts::remove);
			}
		}
	}

	static boolean knowsNotes(Project p, Path path, byte[] remote) {
		Receipt value = lookup(p, path);
		return value != null && Objects.equals(value.noteHash(), hash(remote));
	}

	/**
	 * @return whether this owner last read or wrote {@code remote} at this exact file, or
	 * {@code null} when no receipt for the file covers the entry
	 */
	static Boolean knowsSidecar(Project p, Path path, String entry, byte[] remote) {
		Receipt value = lookup(p, path);
		if (value == null || !value.sidecarHashes().containsKey(entry)) return null;
		return Objects.equals(value.sidecarHashes().get(entry), hash(remote));
	}

	/** @return like {@link #knowsSidecar}, for the task sheet wrap fields of the layout */
	static Boolean knowsTaskCellWraps(Project p, Path path, Set<String> remote) {
		Receipt value = lookup(p, path);
		return value == null ? null : value.taskCellWraps().equals(remote);
	}

	private static String hash(byte[] value) {
		return value == null ? null : MpoFileImporter.sha256(value);
	}

	static boolean knowsProgressLines(Project p, Path path, ProgressLineSettings remote) {
		Receipt value = lookup(p, path);
		return value != null && Objects.equals(value.progressLines(), remote);
	}

	private static Receipt lookup(Project p, Path path) {
		var state = p.findTransientDocumentState(MpoSidecarReceipts.class);
		if (state == null) return null;
		Path key = verifiedKey(path);
		if (key == null) return null;
		Receipt value;
		synchronized (state) {
			value = state.receipts.get(key);
		}
		return value != null && Objects.equals(value.documentId(), p.getDocumentId()) ? value : null;
	}
}
