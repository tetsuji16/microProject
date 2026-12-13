/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;

import com.microproject.model.task.Project;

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

	private static IOException tooLarge() { return new IOException("Native project notes exceed 1 MiB of UTF-8 text"); }
}
