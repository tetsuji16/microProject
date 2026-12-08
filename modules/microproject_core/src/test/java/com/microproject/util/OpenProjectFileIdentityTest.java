/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OpenProjectFileIdentityTest {
	@Test
	void resolvedIdentityIsNotReevaluatedWhenLinkRetargets(@TempDir Path folder) throws Exception {
		Path first = Files.createFile(folder.resolve("alpha.mpo"));
		Path second = Files.createFile(folder.resolve("beta.mpo"));
		Path alias = folder.resolve("alias.mpo");
		symlink(alias, first);
		var original = OpenProjectFileIdentity.capture(alias.toString());
		assertNotNull(original);
		assertEquals(first.toRealPath(), original.path());

		Files.delete(alias);
		symlink(alias, second);
		var current = OpenProjectFileIdentity.capture(alias.toString());
		assertNotEquals(original, current);
		assertEquals(second.toRealPath(), current.path());
		assertEquals(first.toRealPath(), original.path());

		Files.delete(alias);
		symlink(alias, folder.resolve("missing.mpo"));
		assertNull(OpenProjectFileIdentity.capture(alias.toString()));
		assertNull(OpenProjectFileIdentity.capture("bad\0.mpo"));
	}

	@Test
	void followsPlatformOrderForLinksAndParentTraversal(@TempDir Path folder) throws Exception {
		Path actual = Files.createDirectories(folder.resolve("actual/deep"));
		Path symlinkFirst = Files.createFile(actual.getParent().resolve("plan.mpo"));
		Path lexicalFirst = Files.createFile(folder.resolve("plan.mpo"));
		Path alias = folder.resolve("alias");
		symlink(alias, actual);

		// Win32 folds ".." before following reparse points; POSIX follows this link first.
		boolean windows = "\\".equals(folder.getFileSystem().getSeparator());
		Path expected = windows ? lexicalFirst : symlinkFirst;
		Path opposite = windows ? symlinkFirst : lexicalFirst;
		var captured = OpenProjectFileIdentity.capture(alias.resolve("../plan.mpo").toString());
		assertNotNull(captured);
		assertEquals(expected.toRealPath(), captured.path());
		assertNotEquals(opposite.toRealPath(), captured.path());
	}

	private static void symlink(Path alias, Path target) throws IOException {
		try {
			Files.createSymbolicLink(alias, target);
		} catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
			assumeTrue(false, "Test requires symbolic link support: " + unavailable);
		}
	}
}
