/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import com.microproject.model.task.Project;
import com.microproject.util.OpenProjectFileIdentity;

/** The full document note has no Project-level Notes field in MSPDI. */
final class MpoProjectNotes {
	static final String ENTRY = "microproject/project-notes-v1.txt";
	private static final int MAX_BYTES = 1024 * 1024;

	private MpoProjectNotes() { }

	static String value(Project project) {
		String value = project.getNotes();
		return value == null ? "" : value;
	}
	static byte[] capture(Project project, boolean previouslyPresent) throws IOException {
		String note = value(project);
		// Absence means an older/never-set field. Empty bytes explicitly clear an existing note.
		if (note.isEmpty()) return previouslyPresent ? new byte[0] : null;
		if (note.length() > MAX_BYTES) throw tooLarge();
		var encoded = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(note));
		if (encoded.remaining() > MAX_BYTES) throw tooLarge();
		byte[] result = new byte[encoded.remaining()];
		encoded.get(result);
		return result;
	}
	static void restore(Project project, byte[] bytes) throws IOException {
		if (bytes == null) return;
		if (bytes.length > MAX_BYTES) throw tooLarge();
		project.setNotes(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
	}
	// A recovery snapshot or Save As physically writes a different archive. Its value is
	// not a baseline for the open file. Keep only bounded digests, never entire note strings.
	private static final int MAX_RECEIPTS = 8;
	private final Map<Path, String> receipts = new LinkedHashMap<>();
	private Path first;

	// Open may use the verified real file while Save uses the selected directory alias.
	// Never infer a receipt from an unresolvable path or a name shared by two directories.
	private static Path verifiedKey(Path path) {
		if (path == null) return null; // streams have no authority over any named file
		var identity = OpenProjectFileIdentity.capture(path.toString());
		return identity == null ? null : identity.path();
	}
	static void remember(Project p, Path path, byte[] bytes) {
		Path key = verifiedKey(path);
		if (key == null) return;
		var state = p.getOrCreateTransientDocumentState(MpoProjectNotes.class, MpoProjectNotes::new);
		String hash = bytes == null ? null : MpoFileImporter.sha256(bytes);
		var identity = p.getOpenedFileIdentity();
		synchronized (state) {
			if (state.first == null) state.first = key;
			state.receipts.remove(key);
			state.receipts.put(key, hash);
			if (state.receipts.size() > MAX_RECEIPTS) {
				var active = identity == null ? state.first : identity.path();
				state.receipts.keySet().stream().filter(k -> !k.equals(active) && !k.equals(key))
					.findFirst().ifPresent(state.receipts::remove);
			}
		}
	}
	static boolean knows(Project p, Path path, byte[] remote) {
		var state = p.findTransientDocumentState(MpoProjectNotes.class);
		if (state == null) return false;
		Path key = verifiedKey(path);
		if (key == null) return false;
		String hash = remote == null ? null : MpoFileImporter.sha256(remote);
		synchronized (state) {
			return state.receipts.containsKey(key) && Objects.equals(state.receipts.get(key), hash);
		}
	}

	private static IOException tooLarge() { return new IOException("Native project notes exceed 1 MiB of UTF-8 text"); }
}
