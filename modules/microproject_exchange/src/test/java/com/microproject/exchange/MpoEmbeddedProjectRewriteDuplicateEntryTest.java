/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Rewriting an extracted embedded project must reject duplicate entry names instead of keeping the last one. */
class MpoEmbeddedProjectRewriteDuplicateEntryTest {

	@Test
	void duplicateEntryNameIsRejected(@TempDir Path directory) throws Exception {
		Path archive = directory.resolve("child.mpo");
		Files.write(archive, archiveWithDuplicateEntry("payload/a.txt", "payload/b.txt"));

		IOException failure = assertThrows(IOException.class,
			() -> MpoEmbeddedProjects.rewriteExtractedProjectReferences(archive, Map.of()));

		assertTrue(failure.getMessage().contains("duplicate entry"), failure.getMessage());
		assertTrue(failure.getMessage().contains("payload/a.txt"), failure.getMessage());
	}

	/**
	 * {@link ZipOutputStream} refuses duplicate names, so the archive is written with
	 * two names of the same length and the second name is then patched to the first.
	 */
	private static byte[] archiveWithDuplicateEntry(String name, String placeholder) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
			zip.putNextEntry(new ZipEntry(name));
			zip.write("first".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
			zip.putNextEntry(new ZipEntry(placeholder));
			zip.write("second".getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
		byte[] archive = bytes.toByteArray();
		byte[] from = placeholder.getBytes(StandardCharsets.UTF_8);
		byte[] to = name.getBytes(StandardCharsets.UTF_8);
		int replaced = 0;
		for (int index = 0; index + from.length <= archive.length; index++) {
			if (java.util.Arrays.equals(archive, index, index + from.length, from, 0, from.length)) {
				System.arraycopy(to, 0, archive, index, to.length);
				replaced++;
			}
		}
		assertTrue(replaced > 0, "placeholder name not found in the archive");
		return archive;
	}
}
