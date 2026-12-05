/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util.temporary;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeleteRetryMarkerTest {
	@TempDir
	Path tempDir;

	@Test
	void markerNameAndSuffixAreStable() {
		assertEquals(".delete", DeleteRetryMarker.SUFFIX);
		assertEquals(tempDir.resolve("a.tmp.delete"), DeleteRetryMarker.markerFor(tempDir.resolve("a.tmp")));
	}

	@Test
	void successfulDeleteRemovesTargetAndStaleMarker() throws Exception {
		Path target = Files.writeString(tempDir.resolve("a.tmp"), "x");
		Path marker = Files.writeString(DeleteRetryMarker.markerFor(target), "retryAt=old\n");

		DeleteRetryMarker.deleteOrMark(target, "artifact");

		assertFalse(Files.exists(target));
		assertFalse(Files.exists(marker));
	}

	@Test
	void missingTargetRemovesStaleMarkerAndWritesNone() throws Exception {
		Path target = tempDir.resolve("gone.tmp");
		Path marker = Files.writeString(DeleteRetryMarker.markerFor(target), "retryAt=old\n");

		DeleteRetryMarker.deleteOrMark(target, "artifact");
		assertFalse(Files.exists(marker));

		DeleteRetryMarker.deleteOrMark(target, "artifact");
		assertFalse(Files.exists(marker));
	}

	@Test
	void failedDeleteWritesRetryMarkerWithRetryAtContent() throws Exception {
		Path directory = Files.createDirectory(tempDir.resolve("busy"));
		Files.writeString(directory.resolve("child"), "x");

		DeleteRetryMarker.deleteOrMark(directory, "directory");

		Path marker = DeleteRetryMarker.markerFor(directory);
		assertTrue(Files.isRegularFile(marker));
		String content = Files.readString(marker, StandardCharsets.UTF_8);
		assertTrue(content.matches("retryAt=\\S+\\n"), content);
		assertDoesNotThrow(() -> Instant.parse(content.substring("retryAt=".length()).trim()));
		assertTrue(Files.exists(directory), "a directory that could not be deleted stays in place");
	}

	@Test
	void failedDeleteOfAMarkerNamedPathWritesNoFurtherMarker() throws Exception {
		Path directory = Files.createDirectory(tempDir.resolve("busy.delete"));
		Files.writeString(directory.resolve("child"), "x");

		DeleteRetryMarker.deleteOrMark(directory, "marker directory");

		assertFalse(Files.exists(DeleteRetryMarker.markerFor(directory)));
	}

	@Test
	void nullPathIsIgnored() {
		assertDoesNotThrow(() -> DeleteRetryMarker.deleteOrMark(null, "nothing"));
	}
}
