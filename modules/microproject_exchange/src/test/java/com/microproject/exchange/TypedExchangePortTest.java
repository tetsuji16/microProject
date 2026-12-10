/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.port.ExportPort;
import com.microproject.port.ImportPort;
import com.microproject.port.PortRegistry;
import com.microproject.port.PortResult;
import com.microproject.port.SessionImporterRegistry;
import com.microproject.session.LocalSession;
import com.microproject.undo.DataFactoryUndoController;

class TypedExchangePortTest {
	@Test
	void exchangeProviderPublishesImportAndExportPorts() {
		PortRegistry registry = registry();
		assertTrue(registry.importKeys().contains(LocalSession.LOCAL_PROJECT_IMPORTER));
		assertTrue(registry.importKeys().contains(LocalSession.MPO_PROJECT_IMPORTER));
		assertEquals(Set.of(LocalSession.MPO_PROJECT_IMPORTER, LocalSession.MICROSOFT_PROJECT_IMPORTER), registry.exportKeys());
		assertNull(registry.exportPort(LocalSession.LOCAL_PROJECT_IMPORTER));
		assertInstanceOf(FileImporterPortAdapter.class, registry.importPort(LocalSession.LOCAL_PROJECT_IMPORTER));
		assertInstanceOf(MpoProjectArtifactLifecycleAdapter.class,
				registry.artifactLifecycle(LocalSession.MPO_PROJECT_IMPORTER));
	}

	@Test
	void typedNativeWriterRejectsImportOnlySuffixBeforeCreatingParentOrImporter(@TempDir Path temp) {
		AtomicInteger factoryCalls = new AtomicInteger();
		ExportPort nativeWriter = new FileImporterPortAdapter(LocalSession.MPO_PROJECT_IMPORTER, () -> {
			factoryCalls.incrementAndGet();
			return new MpoFileImporter();
		});
		Path target = temp.resolve("must-not-exist/Plan.POD");
		var result = nativeWriter.exportProject(newProject(), new ExportPort.ExportRequest(target, true));
		assertAll(() -> assertFormatFailure(result), () -> assertFalse(Files.exists(target.getParent())),
			() -> assertFalse(Files.exists(target)),
			() -> assertEquals(0, factoryCalls.get(), "reject the target before constructing a writer"));
	}

	@Test
	void typedNativeAndMspdiWritersCannotReplaceAnExistingFileOfTheWrongFormat(@TempDir Path temp) throws Exception {
		PortRegistry registry = registry();
		byte[] original = { 3, 5, 7, 9 };
		for (String name : List.of("existing.xml", "existing.mpo")) {
			Path target = Files.write(temp.resolve(name), original);
			Files.setLastModifiedTime(target, FileTime.from(Instant.parse("2020-01-01T00:00:00Z")));
			FileTime timestamp = Files.getLastModifiedTime(target);
			Project project = newProject();
			project.setGroupDirty(true);
			var result = mismatchedWriter(registry, name).exportProject(project, new ExportPort.ExportRequest(target, true));
			assertAll(name, () -> assertFormatFailure(result),
				() -> assertArrayEquals(original, Files.readAllBytes(target)),
				() -> assertEquals(timestamp, Files.getLastModifiedTime(target)),
				() -> assertTrue(project.needsSaving()));
		}
	}

	@Test
	void mismatchedTypedNativeAndMspdiTargetsDoNotCreateAFolder(@TempDir Path temp) {
		PortRegistry registry = registry();
		for (String name : List.of("plan.xml", "plan.mpo")) {
			Path target = temp.resolve(name + "-parent").resolve(name);
			var result = mismatchedWriter(registry, name).exportProject(newProject(), new ExportPort.ExportRequest(target, true));
			assertAll(name, () -> assertFormatFailure(result), () -> assertFalse(Files.exists(target.getParent())),
				() -> assertFalse(Files.exists(target)));
		}
	}

	@Test
	void aBareWorkbookSuffixNeverFallsBackToWritingXml(@TempDir Path temp) {
		ExportPort microsoft = registry().exportPort(LocalSession.MICROSOFT_PROJECT_IMPORTER);
		Path target = temp.resolve("not-created/.xlsx");
		var result = microsoft.exportProject(newProject(), new ExportPort.ExportRequest(target));
		assertAll(() -> assertFormatFailure(result), () -> assertFalse(Files.exists(target.getParent())),
			() -> assertFalse(Files.exists(target)));
	}

	@Test
	void typedNativeAndMspdiSaveProduceReadableFilesAndWorkbookOnlyExports(@TempDir Path temp) throws Exception {
		PortRegistry registry = registry();
		for (String name : List.of("Typed plan.MPO", "Typed plan.XML")) {
			String key = name.endsWith("MPO") ? LocalSession.MPO_PROJECT_IMPORTER : LocalSession.MICROSOFT_PROJECT_IMPORTER;
			Project project = newProject();
			project.setGroupDirty(true);
			Path target = temp.resolve("typed save").resolve(name);
			var saved = registry.exportPort(key).exportProject(project, new ExportPort.ExportRequest(target, true));
			assertTrue(saved.succeeded(), () -> saved.diagnostics().toString());
			assertFalse(project.needsSaving());
			assertTrue(Files.size(target) > 0);
			var reopened = registry.importPort(key).importProject(new ImportPort.ImportRequest(target, ProjectFactory.getInstance()));
			assertTrue(reopened.succeeded(), () -> reopened.diagnostics().toString());
			assertTrue(reopened.value().getTaskList().stream().anyMatch(task -> "Typed export task".equals(task.getName())));
		}
		Project workbookProject = newProject();
		workbookProject.setGroupDirty(true);
		ExportPort microsoft = registry.exportPort(LocalSession.MICROSOFT_PROJECT_IMPORTER);
		Path save = temp.resolve("invalid workbook save/table.xlsx");
		assertFormatFailure(microsoft.exportProject(workbookProject, new ExportPort.ExportRequest(save, true)));
		assertFalse(Files.exists(save.getParent()));
		Path workbook = temp.resolve("typed workbook/.hidden.xlsx");
		var exported = microsoft.exportProject(workbookProject, new ExportPort.ExportRequest(workbook));
		assertTrue(exported.succeeded(), () -> exported.diagnostics().toString());
		assertTrue(workbookProject.needsSaving(), "workbook export cannot mark the native project clean");
		try (ZipFile zip = new ZipFile(workbook.toFile())) {
			assertNotNull(zip.getEntry("xl/workbook.xml"));
		}
	}

	@Test
	void onlyExplicitLegacyPodAliasesAreAdapted() {
		SessionImporterRegistry registry = new SessionImporterRegistry();
		new DefaultFileImporterProvider().register(registry);
		assertInstanceOf(LocalFileImporter.class, registry.create("com.projectlibre1.exchange.LocalFileImporter"));
		assertThrows(IllegalArgumentException.class, () -> registry.create("com.example.UntrustedImporter"));
	}

	@Test
	void commercialConstructionPodLoadsThroughPortWithoutChangingSource(@TempDir Path temp) throws Exception {
		Path sample = Path.of("samples", "Commercial construction project plan.pod");
		if (!Files.isRegularFile(sample)) sample = Path.of("..", "..", sample.toString());
		sample = Files.copy(sample, temp.resolve("Historic plan.pod"));
		byte[] before = Files.readAllBytes(sample);
		FileTime modified = Files.getLastModifiedTime(sample);
		PortRegistry registry = registry();
		ImportPort importer = registry.importPort(LocalSession.LOCAL_PROJECT_IMPORTER);
		var result = importer.importProject(new ImportPort.ImportRequest(sample, ProjectFactory.getInstance()));
		assertTrue(result.succeeded(), () -> result.diagnostics().toString());
		Project loaded = result.value();
		assertTrue(loaded.getTaskList().size() > 100, "sample POD tasks must be imported");
		assertTrue(loaded.getResourcePool().getResourceList().size() > 0, "sample POD resources must be imported");
		int dependencies = 0;
		for (Iterator<?> tasks = loaded.getTaskOutlineIterator(); tasks.hasNext();) {
			Object value = tasks.next();
			if (value instanceof Task task) dependencies += task.getSuccessorList().size();
		}
		assertTrue(dependencies > 0);
		assertArrayEquals(before, Files.readAllBytes(sample));
		assertEquals(modified, Files.getLastModifiedTime(sample));

		Path mpo = temp.resolve("Migrated plan.mpo");
		ExportPort nativeWriter = registry.exportPort(LocalSession.MPO_PROJECT_IMPORTER);
		var saved = nativeWriter.exportProject(loaded, new ExportPort.ExportRequest(mpo, true));
		assertTrue(saved.succeeded(), () -> saved.diagnostics().toString());
		try (ZipFile zip = new ZipFile(mpo.toFile())) {
			var metadata = zip.getEntry(MpoFileImporter.META_ENTRY);
			assertNotNull(metadata);
			try (var input = zip.getInputStream(metadata)) {
				String xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
				assertTrue(xml.contains("formatVersion=\"" + MpoFileImporter.FORMAT_VERSION + "\""));
			}
		}
		var reopened = registry.importPort(LocalSession.MPO_PROJECT_IMPORTER)
			.importProject(new ImportPort.ImportRequest(mpo, ProjectFactory.getInstance()));
		assertTrue(reopened.succeeded(), () -> reopened.diagnostics().toString());
		assertEquals(loaded.getTaskList().size(), reopened.value().getTaskList().size());
		assertArrayEquals(before, Files.readAllBytes(sample));
		assertEquals(modified, Files.getLastModifiedTime(sample));
	}

	private static PortRegistry registry() {
		PortRegistry registry = new PortRegistry();
		new DefaultFileImporterProvider().registerPorts(registry);
		return registry;
	}

	private static ExportPort mismatchedWriter(PortRegistry registry, String name) {
		return registry.exportPort(name.endsWith(".xml") ? LocalSession.MPO_PROJECT_IMPORTER : LocalSession.MICROSOFT_PROJECT_IMPORTER);
	}

	private static void assertFormatFailure(PortResult<Path> result) {
		assertFalse(result.succeeded());
		assertEquals("EXPORT_FORMAT", result.diagnostics().getFirst().code());
	}

	private static Project newProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Typed export", undo), undo);
		project.setName("Typed export");
		project.createScriptedTask().setName("Typed export task");
		return project;
	}
}
