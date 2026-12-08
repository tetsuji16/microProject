/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.ImportPort.ImportRequest;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.session.LocalSession;

/** All routes that know the actual MPO file must accept the old published ZIP layout. */
class MpoLegacyPathCompatibilityTest {
	private static final String LEGACY_SHA256 = "b6c88bcadcb98660493f188e81f471b449b3393ba8983197c396d86724aaf862";
	private static final String TASK_RENAME = "Updated in the current MPO writer";
	private final ProjectFactory factory = ProjectFactory.createInstance();
	private Path file;
	private byte[] original;
	private FileTime originalModified;

	@BeforeEach
	void copyOriginal(@TempDir Path folder) throws Exception {
		file = folder.resolve("legacy.mpo");
		try (var resource = getClass().getResourceAsStream("legacy/ccpm-sample-english-before-2090.mpo")) {
			assertNotNull(resource);
			original = resource.readAllBytes();
		}
		assertEquals(LEGACY_SHA256, MpoFileImporter.sha256(original));
		Files.write(file, original);
		Files.setLastModifiedTime(file, FileTime.from(Instant.parse("2004-01-01T00:00:00Z")));
		originalModified = Files.getLastModifiedTime(file);
	}

	@Test
	void typedPathMatchesDesktopWithoutRewritingTheOldArchive() throws Exception {
		Project desktop = openLikeDesktop(file);
		var typed = new FileImporterPortAdapter(LocalSession.MPO_PROJECT_IMPORTER, MpoFileImporter::new);
		var imported = typed.importProject(new ImportRequest(file, factory));
		assertTrue(imported.succeeded(), () -> imported.diagnostics().toString());
		assertSameContent(desktop, imported.value());
		assertOriginalUnchanged();
	}

	@Test
	void mergePathMatchesDesktopWithoutRewritingTheOldArchive() throws Exception {
		Project desktop = openLikeDesktop(file);
		var merge = new ProjectMergeService().loadExternalProjectResult(file.toString());
		assertTrue(merge.isSuccess(), () -> merge.getStatus() + ": " + merge.getCause());
		assertSameContent(desktop, merge.getProject());
		assertOriginalUnchanged();
	}

	@Test
	void savingExistingLegacyPathWritesCurrentArchiveAndPreservesIdentities() throws Exception {
		Project desktop = openLikeDesktop(file);
		assertOriginalUnchanged();
		String documentId = desktop.getDocumentId();
		var before = describe(desktop);
		var firstTask = desktop.getTaskOutlineIterator().next();
		long taskId = firstTask.getUniqueId();
		firstTask.setName(TASK_RENAME);
		desktop.setDirty(true);
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(desktop);
		writer.setFileName(file.toString());
		writer.exportFile();
		assertTrue(writer.confirmSavedState());

		Project reopened = openLikeDesktop(file);
		assertEquals(documentId, reopened.getDocumentId());
		assertEquals(TASK_RENAME, reopened.findByUniqueId(taskId).getName());
		assertEquals(before.stream().map(TaskState::id).toList(), describe(reopened).stream().map(TaskState::id).toList());
		assertEquals(before.stream().map(TaskState::assignments).toList(),
			describe(reopened).stream().map(TaskState::assignments).toList());
		assertTrue(new CriticalChainService().findSettings(reopened).isEnabled());
		try (ZipFile zip = new ZipFile(file.toFile())) {
			try (var manifest = zip.getInputStream(zip.getEntry(MpoFileImporter.MANIFEST_ENTRY))) {
				String xml = new String(manifest.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
				assertTrue(xml.contains("formatVersion=\"" + MpoFileImporter.FORMAT_VERSION + "\""));
			}
			try (var operations = zip.getInputStream(zip.getEntry(MpoFileImporter.OPERATIONS_ENTRY))) {
				assertTrue(new String(operations.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).contains(TASK_RENAME));
			}
		}
		MpoFileImporter streamLoader = new MpoFileImporter();
		streamLoader.setProjectFactory(factory);
		var currentStream = new CallerOwned(Files.readAllBytes(file));
		assertSameContent(reopened, streamLoader.loadProject(currentStream));
		assertFalse(currentStream.closed);
	}

	@Test
	void trueStreamRemainsCallerOwnedWhenTheLegacyZipCannotBeReadSequentially() throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setFileName("not-a-real-file.mpo");
		importer.setProjectFactory(factory);
		CallerOwned input = new CallerOwned(original);
		assertThrows(IOException.class, () -> importer.loadProject(input));
		assertFalse(input.closed);
	}

	@Test
	void typedPortKeepsStreamSupportForAPathWithoutALocalFile(@TempDir Path folder) throws Exception {
		Project desktop = openLikeDesktop(file);
		Path zipPath = folder.resolve("outer.zip");
		try (var zipFs = FileSystems.newFileSystem(zipPath, Map.of("create", "true"))) {
			Path embedded = zipFs.getPath("/virtual.mpo");
			var writer = new MpoFileImporter();
			try (var out = Files.newOutputStream(embedded)) {
				assertTrue(writer.saveProject(desktop, out));
			}
			var typed = new FileImporterPortAdapter(LocalSession.MPO_PROJECT_IMPORTER, MpoFileImporter::new);
			var imported = typed.importProject(new ImportRequest(embedded, factory));
			assertTrue(imported.succeeded(), () -> imported.diagnostics().toString());
			assertSameContent(desktop, imported.value());
		}
		assertOriginalUnchanged();
	}

	private void assertOriginalUnchanged() throws IOException {
		assertArrayEquals(original, Files.readAllBytes(file));
		assertEquals(originalModified, Files.getLastModifiedTime(file), "opening must not rewrite even identical bytes");
	}

	private Project openLikeDesktop(Path path) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setFileName(path.toString());
		importer.setProjectFactory(factory);
		importer.importFile();
		return importer.getProject();
	}

	private static void assertSameContent(Project expected, Project actual) {
		assertNotNull(actual);
		assertEquals(expected.getDocumentId(), actual.getDocumentId());
		assertEquals(expected.getUniqueId(), actual.getUniqueId());
		assertEquals(expected.getDurationDefaults(), actual.getDurationDefaults());
		assertEquals(expected.getWorkCalendar().getName(), actual.getWorkCalendar().getName());
		assertEquals(expected.getWorkCalendar().compare(expected.getEnd(), expected.getStart(), false),
			actual.getWorkCalendar().compare(actual.getEnd(), actual.getStart(), false));
		assertEquals(describe(expected), describe(actual));
		assertFalse(describe(expected).isEmpty());
		assertTrue(describe(expected).stream().anyMatch(task -> !task.assignments().isEmpty()));
		assertTrue(new CriticalChainService().findSettings(actual).isEnabled());
	}

	private static List<TaskState> describe(Project project) {
		List<TaskState> result = new ArrayList<>();
		for (var tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			var task = tasks.next();
			List<AssignmentState> assignments = new ArrayList<>();
			for (var value : ((NormalTask) task).getAssignments()) {
				var assignment = (Assignment) value;
				assignments.add(new AssignmentState(assignment.getResource().getName(), assignment.getUnits(),
					assignment.getWork(null)));
			}
			result.add(new TaskState(task.getUniqueId(), task.getName(), task.getStart(), task.getEnd(), assignments));
		}
		return result;
	}

	private record AssignmentState(String resource, double units, long work) { }
	private record TaskState(long id, String name, long start, long end, List<AssignmentState> assignments) { }

	private static final class CallerOwned extends ByteArrayInputStream {
		boolean closed;
		CallerOwned(byte[] bytes) { super(bytes); }
		@Override public void close() { closed = true; }
	}
}
