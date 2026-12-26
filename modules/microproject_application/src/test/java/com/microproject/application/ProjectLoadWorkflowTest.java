/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.task.Project;
import com.microproject.session.LocalSession;
import com.microproject.session.LoadOptions;
import com.microproject.util.OpenProjectFileIdentity;

class ProjectLoadWorkflowTest {
	@TempDir
	Path temporaryDirectory;

	@Test
	void workspaceLooksUpTheOwnerBeforeOpeningAnUnregisteredIdSynchronously() {
		var owner = Project.getDummy();
		assertSame(owner, ProjectLoadWorkflow.restoreWorkspaceProject(17L, id -> {
			assertEquals(17L, id);
			return owner;
		}, options -> fail("owner already open")));
		List<Long> ids = new ArrayList<>();
		assertSame(owner, ProjectLoadWorkflow.restoreWorkspaceProject(19L, id -> null, options -> {
			assertTrue(options.isSync());
			assertNull(options.getFileName());
			ids.add(options.getId());
			return owner;
		}));
		assertEquals(List.of(19L), ids);
		assertNull(ProjectLoadWorkflow.restoreWorkspaceProject(20L, id -> null, options -> null));
	}

	@Test
	void rejectsMissingAndCorruptArchivesBeforeAnySessionAccess() throws IOException {
		Path path = temporaryDirectory.resolve("bad.mpo");
		for (var cause : List.of(NoSuchFileException.class, ZipException.class)) {
			var result = ProjectLoadWorkflow.prepareStandaloneOpen(path.toString(), null, false,
					() -> fail("looked up user"), (name, identity) -> fail("registered invalid file"));
			assertInstanceOf(cause, assertInstanceOf(ProjectLoadWorkflow.Rejected.class, result).cause());
			Files.writeString(path, "not an archive");
		}
	}

	@Test
	void registersOnceWithTheOriginalSelectionAfterResolvingTheUser() throws IOException {
		for (String name : List.of("file.mpo", "file.mpp", "file.pod")) {
			Path path = temporaryDirectory.resolve(name);
			try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
				zip.putNextEntry(new ZipEntry("content.xml"));
			}
			String file = path.toString();
			var selected = OpenProjectFileIdentity.capture(file);
			for (boolean explicit : new boolean[] { false, true }) {
				List<String> calls = new ArrayList<>();
				var result = ProjectLoadWorkflow.prepareStandaloneOpen(file, selected, explicit,
						() -> { calls.add("user"); return "alice"; }, (registered, identity) -> {
							calls.add("register");
							assertEquals(file, registered);
							assertSame(selected, identity);
							return 42L;
						});
				var options = assertInstanceOf(ProjectLoadWorkflow.Prepared.class, result).options();
				assertEquals(List.of("user", "register"), calls);
				assertSame(selected, options.getRequestedFileIdentity());
				assertEquals(42L, options.getId());
				assertEquals(explicit, options.isExplicitFileChooserOpen());
				assertEquals(ProjectFilePolicies.resolveLoadImporter(file), options.getImporter());
			}
		}
	}

	@Test
	void registrationErrorsAreNotArchiveRejections() {
		var failure = new IllegalStateException("session unavailable");
		assertSame(failure, assertThrows(IllegalStateException.class, () ->
				ProjectLoadWorkflow.prepareStandaloneOpen("file.xml", null, false, () -> "alice",
						(name, identity) -> { throw failure; })));
	}

	@Test
	void preparesLoadOptionsForMpoCollaborationFile() {
		LoadOptions options = ProjectLoadWorkflow.prepareLoadOptions("sample.MPO", "alice");

		assertEquals("sample.MPO", options.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, options.getImporter());
		assertTrue(options.isCollaborationEnabled());
		assertEquals("alice", options.getCollaborationUserKey());
		assertTrue(options.getSidecarFileName().endsWith(".microproject-sync.json"));
	}

	@Test
	void legacyAndExchangeFormatsDoNotEnableCollaboration() {
		for (String fileName : new String[] { "sample.pod", "sample.POD", "sample.xml", "sample.xlsx" }) {
			LoadOptions options = ProjectLoadWorkflow.prepareLoadOptions(fileName, "alice");
			assertFalse(options.isCollaborationEnabled(), fileName);
			assertEquals(null, options.getSidecarFileName(), fileName);
			if (fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".pod")) {
				assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, options.getImporter(), fileName);
			}
		}
	}

	@Test
	void retiredServerModeFlagDoesNotSelectServerImporter() {
		for (boolean localOnlySession : new boolean[] { true, false }) {
			LoadOptions options = ProjectLoadWorkflow.prepareLoadOptions("sample.pod", localOnlySession, "alice");
			assertEquals(LocalSession.LOCAL_PROJECT_IMPORTER, options.getImporter());
		}
	}

	@Test
	void preparesLoadOptionsForMicrosoftFile() {
		LoadOptions options = ProjectLoadWorkflow.prepareLoadOptions("sample.mpp", "alice");

		assertEquals("sample.mpp", options.getFileName());
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, options.getImporter());
		assertFalse(options.isCollaborationEnabled());
	}

	@Test
	void standalonePreflightRejectsInvalidLocalPathsWithoutThrowing() {
		assertInstanceOf(InvalidPathException.class, ProjectLoadWorkflow.preflightStandaloneFile("invalid\0.mpo"));
		assertInstanceOf(InvalidPathException.class, ProjectLoadWorkflow.preflightStandaloneFile("invalid\0.xml"));
		assertNull(ProjectLoadWorkflow.preflightStandaloneFile(null));
	}

	@Test
	void standalonePreflightValidatesOnlyMpoArchiveContainers() throws IOException {
		assertNull(ProjectLoadWorkflow.preflightStandaloneFile(temporaryDirectory.resolve("missing.xml").toString()));
		assertInstanceOf(NoSuchFileException.class,
			ProjectLoadWorkflow.preflightStandaloneFile(temporaryDirectory.resolve("missing.mpo").toString()));

		Path corruptArchive = temporaryDirectory.resolve("corrupt.MPO");
		Files.writeString(corruptArchive, "not a zip archive");
		assertInstanceOf(ZipException.class, ProjectLoadWorkflow.preflightStandaloneFile(corruptArchive.toString()));

		Path validArchive = temporaryDirectory.resolve("valid.mpo");
		try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(validArchive))) {
			output.putNextEntry(new ZipEntry("project.xml"));
			output.write("<project/>".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			output.closeEntry();
		}
		assertNull(ProjectLoadWorkflow.preflightStandaloneFile(validArchive.toString()));
	}
}
