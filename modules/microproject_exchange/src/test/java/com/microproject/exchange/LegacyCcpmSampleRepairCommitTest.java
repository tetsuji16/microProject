// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LegacyCcpmSampleRepairCommitTest {
	@TempDir Path folder;

	@Test void completeStageBecomesNewFileAndStageCanBeRemoved() throws Exception {
		Path stage = Files.writeString(folder.resolve("complete-stage.tmp"), "new repaired content");
		Path dest = folder.resolve("new-copy.mpo");
		LegacyCcpmSampleRepair.publishNew(stage, dest);
		assertTrue(Files.isSameFile(stage, dest));
		Files.delete(stage);
		assertEquals("new repaired content", Files.readString(dest));
	}

	@Test void destinationCreatedAfterStageIsNeverReplaced() throws Exception {
		Path stage = Files.writeString(folder.resolve("complete-stage.tmp"), "new repaired content");
		Path dest = Files.writeString(folder.resolve("late.mpo"), "a separate writer appeared after staging");
		assertThrows(FileAlreadyExistsException.class, () -> LegacyCcpmSampleRepair.publishNew(stage, dest));
		assertEquals("a separate writer appeared after staging", Files.readString(dest));
		assertEquals("new repaired content", Files.readString(stage));
	}

	@Test void hardLinkedAliasOfOriginalRemainsBoundToOriginal() throws Exception {
		Path source = Files.writeString(folder.resolve("legacy.mpo"), "original document");
		Path alias = Files.createLink(folder.resolve("alias.mpo"), source);
		Path stage = Files.writeString(folder.resolve("complete-stage.tmp"), "new repaired content");
		assertThrows(FileAlreadyExistsException.class, () -> LegacyCcpmSampleRepair.publishNew(stage, alias));
		assertTrue(Files.isSameFile(source, alias));
		assertEquals("original document", Files.readString(source));
	}

	@Test void danglingSymbolicLinkStillReservesDestinationName() throws Exception {
		Path stage = Files.writeString(folder.resolve("complete-stage.tmp"), "new repaired content");
		Path missing = folder.resolve("absent.mpo");
		Path alias = folder.resolve("link.mpo");
		try {
			Files.createSymbolicLink(alias, missing);
		} catch (UnsupportedOperationException | IOException unsupported) {
			Assumptions.abort("The test volume does not allow creation of symbolic links: " + unsupported);
		}
		assertThrows(FileAlreadyExistsException.class, () -> LegacyCcpmSampleRepair.publishNew(stage, alias));
		assertEquals(missing, Files.readSymbolicLink(alias));
		assertFalse(Files.exists(missing));
	}
}
