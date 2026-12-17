/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

class FilePathUtilsTest {
	@Test
	void canonicalizesWindowsSeparatorsAndDotSegments() {
		assertEquals("C:\\projects\\plan.mpp",
			FilePathUtils.canonicalPath("C:/projects/./draft/../plan.mpp"));
	}

	@Test
	void resolvesRelativeWindowsPathOnTheSameDrive() {
		assertEquals("child.mpo",
			FilePathUtils.relativePath("C:\\projects\\master.mpo", "C:\\projects\\child.mpo"));
		assertEquals("..\\child\\child.mpo",
			FilePathUtils.relativePath("C:\\projects\\master\\master.mpo", "C:\\projects\\child\\child.mpo"));
	}

	@Test
	void comparesWindowsProjectPathIdentityIndependentOfSeparatorDotSegmentsAndCase() {
		assertTrue(FilePathUtils.sameFileIdentity("C:/Plans/./Draft/../Plan.mpo", "c:\\plans\\plan.mpo"));
		assertFalse(FilePathUtils.sameFileIdentity("C:/Plans/Plan.mpo", "C:/Plans/Other.mpo"));
	}

	@Test
	void comparesUncProjectPathIdentityIndependentOfSeparatorDotSegmentsAndCase() {
		assertTrue(FilePathUtils.sameFileIdentity("\\\\Server\\Share\\Plans\\.\\Draft\\..\\Plan.mpo",
			"//server/share/plans/plan.mpo"));
		assertTrue(FilePathUtils.sameFileIdentity("\\\\server\\share\\\\plans\\plan.mpo", "\\\\SERVER\\SHARE\\Plans\\Plan.mpo"));
		assertFalse(FilePathUtils.sameFileIdentity("\\\\server\\share\\plan.mpo", "\\\\server\\other\\plan.mpo"));
		assertFalse(FilePathUtils.sameFileIdentity("\\\\server\\share\\plan.mpo", "\\\\backup\\share\\plan.mpo"));
		assertFalse(FilePathUtils.sameFileIdentity("\\\\server\\share\\plan.mpo", "C:\\share\\plan.mpo"));
	}

	@Test
	void canonicalizesUncPathsWithoutLeavingTheShare() {
		assertEquals("\\\\server\\share\\plans\\plan.mpo",
			FilePathUtils.canonicalPath("//server/share/plans/./draft/../plan.mpo"));
		assertEquals("\\\\server\\share\\plan.mpo", FilePathUtils.canonicalPath("\\\\server\\share\\..\\..\\plan.mpo"),
			"dot-dot segments stop at the share, like Windows");
		assertEquals("C:\\plan.mpo", FilePathUtils.canonicalPath("C:\\..\\..\\plan.mpo"), "and at the drive root");
		assertEquals("\\\\server\\share\\", FilePathUtils.canonicalPath("\\\\server\\share"));
	}

	@Test
	void resolvesRelativePathsOnlyInsideOneShareOrDrive() {
		assertEquals("..\\child\\child.mpo", FilePathUtils.relativePath("\\\\server\\share\\master\\master.mpo",
			"//SERVER/Share/child/child.mpo"));
		assertEquals("\\\\server\\other\\child.mpo",
			FilePathUtils.relativePath("\\\\server\\share\\master.mpo", "\\\\server\\other\\child.mpo"));
		assertEquals("\\\\server\\share\\child.mpo", FilePathUtils.relativePath("C:\\plans\\master.mpo", "\\\\server\\share\\child.mpo"));
		assertEquals("D:\\plans\\child.mpo", FilePathUtils.relativePath("C:\\plans\\master.mpo", "D:/plans/child.mpo"));
	}

	@Test
	void fileNameReadsTheLastSegmentOfWindowsAndUncPaths() {
		assertEquals("plan.mpo", FilePathUtils.fileName("\\\\server\\share\\plans\\plan.mpo"));
		assertEquals("plan.mpo", FilePathUtils.fileName("C:/plans\\plan.mpo"));
	}

	@Test
	void comparesHostPathsCanonicallyAndRejectsMissingIdentities() {
		Path projectFile = Path.of("plans", "project.mpo").toAbsolutePath();
		assertTrue(FilePathUtils.sameFileIdentity(projectFile.toString(),
			projectFile.getParent().resolve(".").resolve(projectFile.getFileName()).toString()));
		assertFalse(FilePathUtils.sameFileIdentity(null, projectFile.toString()));
		assertFalse(FilePathUtils.sameFileIdentity(" ", projectFile.toString()));
	}

	@Test
	void comparesAnExistingWindowsFileThroughItsGeneratedShortPath() throws Exception {
		Assumptions.assumeTrue(File.separatorChar == '\\', "Windows short-path aliases are only available on Windows.");
		Path directory = Files.createTempDirectory("microProjectLongIdentityPath-");
		Path projectFile = Files.createTempFile(directory, "canonical-window-", ".mpo");
		Process shortPathProcess = new ProcessBuilder("cmd.exe", "/d", "/c",
			"for %I in (\"" + projectFile + "\") do @echo %~sI").redirectErrorStream(true).start();
		try {
			assertTrue(shortPathProcess.waitFor(10, TimeUnit.SECONDS), "Windows short-path lookup timed out");
			String shortPath = new String(shortPathProcess.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
			Assumptions.assumeTrue(shortPath.contains("~"), "8.3 short paths are disabled on this volume");
			assertTrue(FilePathUtils.sameFileIdentity(projectFile.toString(), shortPath),
				"the existing file's long and 8.3 paths must resolve to one identity: " + projectFile + " / " + shortPath);
		} finally {
			shortPathProcess.destroyForcibly();
			Files.deleteIfExists(projectFile);
			Files.deleteIfExists(directory);
		}
	}
}
