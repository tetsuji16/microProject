/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.port.ExportPort;
import com.microproject.port.PortRegistry;
import com.microproject.port.PortResult;
import com.microproject.session.LocalSession;
import com.microproject.undo.DataFactoryUndoController;

class ProjectPortCoordinatorTest {
	@Test
	void mismatchedAndExportOnlySaveTargetsNeverReachTheirRegisteredPorts(@TempDir Path temp) throws Exception {
		List<ExportPort.ExportRequest> delegated = new ArrayList<>();
		ProjectPortCoordinator coordinator = coordinator(delegated);
		Project project = project();
		byte[] contents = { 1, 7, 3, 9 };
		Path existing = Files.write(temp.resolve("existing.xml"), contents);
		var before = Files.getLastModifiedTime(existing);

		var rejected = List.of(
			coordinator.saveProject(LocalSession.MPO_PROJECT_IMPORTER, project, temp.resolve("not-created/plan.pod")),
			coordinator.saveProject(LocalSession.MPO_PROJECT_IMPORTER, project, existing),
			coordinator.exportProject(LocalSession.MICROSOFT_PROJECT_IMPORTER, project, temp.resolve("not-created/plan.mpo")),
			coordinator.saveProject(LocalSession.MICROSOFT_PROJECT_IMPORTER, project, temp.resolve("not-created/table.xlsx")),
			coordinator.exportProject(LocalSession.MICROSOFT_PROJECT_IMPORTER, project, temp.resolve("not-created/.xlsx")));
		assertTrue(rejected.stream().noneMatch(PortResult::succeeded), () -> rejected.toString());
		assertTrue(rejected.stream().allMatch(result -> "EXPORT_FORMAT".equals(result.diagnostics().getFirst().code())));
		assertTrue(delegated.isEmpty(), "validation must run before dispatch even with a custom port");
		assertFalse(Files.exists(temp.resolve("not-created")));
		assertArrayEquals(contents, Files.readAllBytes(existing));
		assertEquals(before, Files.getLastModifiedTime(existing));
	}

	@Test
	void nativeAndMspdiCanSaveWhileWorkbookOnlyExports(@TempDir Path temp) {
		List<ExportPort.ExportRequest> delegated = new ArrayList<>();
		ProjectPortCoordinator coordinator = coordinator(delegated);
		Project project = project();
		Path nativeTarget = temp.resolve("plan.MPO");
		Path xml = temp.resolve("plan.XML");
		Path workbook = temp.resolve(".hidden.xlsx");
		assertTrue(coordinator.saveProject(LocalSession.MPO_PROJECT_IMPORTER, project, nativeTarget).succeeded());
		assertTrue(coordinator.saveProject(LocalSession.MICROSOFT_PROJECT_IMPORTER, project, xml).succeeded());
		assertTrue(coordinator.exportProject(LocalSession.MICROSOFT_PROJECT_IMPORTER, project, workbook).succeeded());
		assertEquals(List.of(new ExportPort.ExportRequest(nativeTarget, true),
			new ExportPort.ExportRequest(xml, true), new ExportPort.ExportRequest(workbook)), delegated);
	}

	@Test
	void linkedSaveDispatchesEachWritableTargetExactlyOnce(@TempDir Path temp) {
		List<ExportPort.ExportRequest> delegated = new ArrayList<>();
		var coordinator = coordinator(delegated);
		Project child = project();
		for (String name : List.of("child.mpo", "child.xml")) {
			Path target = temp.resolve(name);
			child.setFileName(target.toString());
			assertEquals(ProjectDocumentWorkflow.LinkedSaveStatus.SAVED,
					ProjectDocumentWorkflow.saveLinkedInPlace(child, coordinator).status());
			assertEquals(List.of(new ExportPort.ExportRequest(target, true)), delegated);
			delegated.clear();
		}
		child.setFileName(null);
		assertEquals(ProjectDocumentWorkflow.LinkedSaveStatus.NO_FILE,
				ProjectDocumentWorkflow.saveLinkedInPlace(child, coordinator).status());
		for (String name : List.of("child.pod", "child.mpp", "child.xlsx")) {
			child.setFileName(temp.resolve(name).toString());
			assertEquals(ProjectDocumentWorkflow.LinkedSaveStatus.NEEDS_SAVE_AS,
					ProjectDocumentWorkflow.saveLinkedInPlace(child, coordinator).status());
		}
		assertTrue(delegated.isEmpty());
		child.setFileName(temp.resolve("child.mpo").toString());
		var failed = ProjectDocumentWorkflow.saveLinkedInPlace(child, new ProjectPortCoordinator(new PortRegistry()));
		assertEquals(ProjectDocumentWorkflow.LinkedSaveStatus.FAILED, failed.status());
		assertEquals("EXPORT_PROVIDER_MISSING", failed.diagnostics().getFirst().code());
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		return Project.createProject(ResourcePool.createRourcePool("Coordinator test", undo), undo);
	}

	private static ProjectPortCoordinator coordinator(List<ExportPort.ExportRequest> delegated) {
		PortRegistry registry = new PortRegistry();
		for (String format : List.of(LocalSession.MPO_PROJECT_IMPORTER, LocalSession.MICROSOFT_PROJECT_IMPORTER)) {
			registry.registerExport(new ExportPort() {
				@Override public String formatKey() { return format; }
				@Override public PortResult<Path> exportProject(Project project, ExportRequest request) {
					delegated.add(request);
					return PortResult.success(request.target());
				}
			});
		}
		return new ProjectPortCoordinator(registry);
	}
}
