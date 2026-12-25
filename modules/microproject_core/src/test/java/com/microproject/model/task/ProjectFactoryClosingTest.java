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
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.session.SaveOptions;
import com.microproject.session.LocalSession;
import com.microproject.util.Environment;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.transaction.ProjectMutationState;

class ProjectFactoryClosingTest {
	@Test
	void loaderFailuresKeepInvalidFilesDistinctFromMissingAndAccessDeniedReferences() throws Exception {
		assertEquals(SubProj.LoadStatus.INVALID, ProjectFactory.subprojectLoadFailureStatus(new IOException("invalid archive")));
		assertEquals(SubProj.LoadStatus.MISSING, ProjectFactory.subprojectLoadFailureStatus(new FileNotFoundException("moved.mpo")));
		assertEquals(SubProj.LoadStatus.ACCESS_DENIED,
			ProjectFactory.subprojectLoadFailureStatus(new AccessDeniedException("locked.mpo")));
	}

	@Test
	void loaderFailureDetailsAreSafeForOneLineWarnings() {
		assertEquals(Messages.format("Message.failureDetails", "broken archive"),
			ProjectFactory.failureDetail(new IOException("broken\narchive")));
	}

	@Test
	void standaloneLoadFailuresNameTheFileAndPreserveExistingDocuments() {
		String message = ProjectFactory.projectLoadFailureMessage("C:/plans/broken.mpo", new IOException("bad archive"));
		assertTrue(message.contains("C:/plans/broken.mpo"));
		assertTrue(message.contains(Messages.format("Message.projectInvalid", "C:/plans/broken.mpo")));
		assertTrue(message.contains(Messages.getString("Message.projectsUnchanged")));
	}

	@Test
	void savePromptUsesTheExistingFileNameBeforeTheProjectInternalName() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("default-format", undo), undo);
		project.setName("CCPM Visualization Sample");
		project.setFileName("C:\\projects\\CCPM sample English.mpo");

		assertEquals("CCPM sample English.mpo", ProjectFactory.getDisplayNameForSavePrompt(project));
	}

	@Test
	void savePromptUsesTheProjectNameForAnUnsavedProject() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("default-format", undo), undo);
		project.setName("New project");

		assertEquals("New project", ProjectFactory.getDisplayNameForSavePrompt(project));
	}

	@Test
	void cancellingMppCloseSaveKeepsTheSourceAssociationAndDirtyState() {
		Project project = dirtyLocalProject("plan.mpp");
		assertTrue(project.needsSaving(), "fixture must be savable and dirty before cancellation");

		SaveOptions options = ProjectFactory.prepareLocalCloseSaveOptions(project, suggested -> {
			assertEquals("plan.mpo", suggested);
			return null;
		});

		assertNull(options, "cancelled Save As must not enqueue a close save");
		assertEquals("plan.mpp", project.getFileName());
		assertTrue(project.needsSaving(), "cancellation must preserve the dirty state");
	}

	@Test
	void preparingMppCloseSaveKeepsTheSourceUntilTheWriteCompletes() {
		Project project = dirtyLocalProject("plan.mpp");
		assertTrue(project.needsSaving(), "fixture must be savable and dirty before target selection");

		SaveOptions options = ProjectFactory.prepareLocalCloseSaveOptions(project, suggested -> {
			assertEquals("plan.mpo", suggested);
			return "plan.mpo";
		});

		assertEquals("plan.mpo", options.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, options.getImporter());
		assertTrue(options.isSaveAs());
		assertEquals("plan.mpp", project.getFileName(), "target selection must not change association before write success");
		assertTrue(project.needsSaving(), "target selection must not clear dirty state before write success");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = "plan.mpp")
	void closeSaveDeclinesXlsxAndKeepsTheDirtyDocumentUntilMpoIsChosen(String source) {
		Project project = dirtyLocalProject(source);
		assertTrue(project.needsSaving());
		assertNull(ProjectFactory.prepareLocalCloseSaveOptions(project, suggested -> {
			assertEquals("plan.mpo", suggested);
			return "plan.XLSX";
		}), "an export-only destination must not queue a save or close");
		assertEquals(source, project.getFileName());
		assertTrue(project.needsSaving());
		SaveOptions nativeSave = ProjectFactory.prepareLocalCloseSaveOptions(project, suggested -> "plan.mpo");
		assertEquals("plan.mpo", nativeSave.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, nativeSave.getImporter());
		assertFalse(nativeSave.isExportOnly());
		assertEquals(source, project.getFileName());
		assertTrue(project.needsSaving());
	}

	private static Project dirtyLocalProject(String source) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("local project", undo), undo);
		project.setLocal(true);
		project.setName("plan");
		if (source != null) project.setFileName(source);
		project.createScriptedTask().setManuallyScheduled(true);
		project.setGroupDirty(true);
		return project;
	}

	@Test
	void masterSaveIncludesADirtyChildEvenWhenTheMasterItselfIsClean() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("master pool", undo), undo);
		Project child = Project.createProject(ResourcePool.createRourcePool("child pool", undo), undo);
		master.setLocal(false);
		child.setLocal(false);
		master.setDirty(false);
		master.setGroupDirty(false);
		child.setDirty(true);
		SaveOptions options = new SaveOptions();

		assertFalse(master.needsSaving());
		assertTrue(child.needsSaving());
		assertFalse(ProjectFactory.shouldIncludeInBranchSave(master, options));
		assertTrue(ProjectFactory.shouldIncludeInBranchSave(child, options));
	}

	@Test
	void closeCallbacksRunOnlyAfterTheProjectLeavesTheClosingState() {
		ProjectFactory factory = ProjectFactory.createInstance();
		long projectId = 4242L;
		List<String> events = new ArrayList<>();

		factory.addClosingProject(projectId);
		factory.runAfterProjectClosed(projectId, () -> events.add("first"));
		factory.runAfterProjectClosed(projectId, () -> events.add("second"));

		assertTrue(factory.isProjectClosing(projectId));
		assertTrue(events.isEmpty());

		factory.completeProjectClosing(projectId);

		assertFalse(factory.isProjectClosing(projectId));
		assertEquals(List.of("first", "second"), events);
	}

	@Test
	void openOrLoadingProjectIdsExcludeProjectsBeingClosed() {
		ProjectFactory factory = ProjectFactory.createInstance();
		factory.addLoadingProject(6262L);
		assertTrue(factory.getOpenOrLoadingProjects().contains(6262L));

		factory.addClosingProject(6262L);
		Set<Long> openOrLoading = factory.getOpenOrLoadingProjects();
		assertFalse(openOrLoading.contains(6262L));

		factory.completeProjectClosing(6262L);
		assertTrue(factory.getOpenOrLoadingProjects().contains(6262L));
		factory.removeLoadingProject(6262L);
		assertFalse(factory.getOpenOrLoadingProjects().contains(6262L));
	}

	@Test
	void closeCallbackRunsImmediatelyWhenNoCloseIsPending() {
		ProjectFactory factory = ProjectFactory.createInstance();
		List<String> events = new ArrayList<>();

		factory.runAfterProjectClosed(5252L, () -> events.add("now"));

		assertEquals(List.of("now"), events);
	}

	@Test
	void completingABranchClearsEveryClosingIdBeforeCallbacksRun() {
		ProjectFactory factory = ProjectFactory.createInstance();
		Set<Long> ids = Set.of(6101L, 6102L);
		List<Boolean> childStillClosing = new ArrayList<>();
		factory.addClosingProjects(ids);
		factory.runAfterProjectClosed(6101L,
				() -> childStillClosing.add(factory.isProjectClosing(6102L)));

		factory.completeProjectClosings(ids);

		assertFalse(factory.isProjectClosing(6101L));
		assertFalse(factory.isProjectClosing(6102L));
		assertEquals(List.of(false), childStillClosing);
	}

	@Test
	void closeRemovalNotificationRunsAfterTheCoordinatorReleases() throws Exception {
		DefaultNodeModel model = new DefaultNodeModel();
		model.getHierarchy().setNbEndVoidNodes(0);
		Node node = NodeFactory.getInstance().createNode(new Object());
		model.add((Node)model.getHierarchy().getRoot(), node, NodeModel.SILENT);
		ExecutorService worker = Executors.newSingleThreadExecutor();
		AtomicInteger notifications = new AtomicInteger();
		model.getHierarchy().addHierarchyListener(new HierarchyListener() {
			@Override public void nodesChanged(HierarchyEvent event) { }
			@Override public void nodesInserted(HierarchyEvent event) { }
			@Override public void structureChanged(HierarchyEvent event) { }
			@Override public void nodesRemoved(HierarchyEvent event) {
				assertNull(node.getParent(), "the portfolio node must be detached before observers are notified");
				try {
					assertTrue(worker.submit(() -> ProjectMutationState.coordinated(() -> true))
						.get(2, TimeUnit.SECONDS), "a separate thread must acquire the mutation barrier during notification");
				} catch (Exception failure) {
					throw new AssertionError("hierarchy notification ran before the mutation barrier was released", failure);
				}
				notifications.incrementAndGet();
			}
		});

		try {
			ProjectMutationState.coordinated(() -> ProjectFactory.removePortfolioNodesAndPublish(model, List.of(node)));
			assertEquals(1, notifications.get());
			assertNull(node.getParent());
		} finally {
			worker.shutdownNow();
		}
	}
}
