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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.job.JobQueue;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.session.LocalSession;
import com.microproject.session.SaveOptions;
import com.microproject.session.SessionFactory;
import com.microproject.undo.DataFactoryUndoController;

class ProjectDocumentWorkflowTest {
	@BeforeEach
	void initializeJobQueue() {
		SessionFactory.getInstance().setJobQueue(new JobQueue("test", false));
	}

	@Test
	void prepareSaveOptionsUsesFilePoliciesWithoutCollaboration() {
		Project project = project();

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(
			project,
			"plan.mpo",
			false,
			true,
			null,
			"user",
			null,
			null);

		assertNotNull(options);
		assertEquals("plan.mpo", options.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, options.getImporter());
		assertFalse(options.isSaveAs());
	}

	@Test
	void onlyOrdinaryAnnotationSaveOnTheCleanNativeOwnerLimitsBranchAdmission() {
		Project project = project();
		project.setFileName("plan.mpo");
		project.markSaved();
		assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.mpo", false, true,
			null, "user", null, null).getAnnotationOnlyNativeSaveOwner());

		project.chooseGanttAnnotation(Project.GanttAnnotation.TASK_NAME);
		var annotationSave = ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.mpo", false, true,
			null, "user", null, null);
		assertSame(project, annotationSave.getAnnotationOnlyNativeSaveOwner());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, annotationSave.getImporter());
		assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, "elsewhere.mpo", true, true,
			null, "user", null, null).getAnnotationOnlyNativeSaveOwner());
		assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.xlsx", true, true,
			null, "user", null, null).getAnnotationOnlyNativeSaveOwner());

		project.setGroupDirty(true);
		assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.mpo", false, true,
			null, "user", null, null).getAnnotationOnlyNativeSaveOwner());
		project.markSaved();
		project.setReadOnly(true);
		assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.mpo", false, true,
			null, "user", null, null).getAnnotationOnlyNativeSaveOwner());
	}

	@Test
	void workflowRejectsOrdinaryPodSaveOptions() {
		Project project = project();
		assertThrows(IllegalArgumentException.class, () -> ProjectDocumentWorkflow.prepareSaveOptions(
			project, "plan.pod", false, true, null, "user", null, null));
	}

	@Test
	void normalSaveRunsTheCompletionCallbackThatClearsTheDocumentDirtyState() {
		Project project = project();
		AtomicInteger completions = new AtomicInteger();
		ProjectDocumentWorkflow.SaveCallbacks callbacks = new ProjectDocumentWorkflow.SaveCallbacks() {
			@Override public void persistWorkspace(Project ignored) { }
			@Override public int resolveSaveDecision(Project ignored, com.microproject.collaboration.CollaborationSession session) { return 0; }
			@Override public String chooseSaveAsCopyFileName(Project ignored) { return null; }
			@Override public void afterSave(Project saved, boolean saveAs, boolean fileNameChanged, boolean collaborationEnabled) {
				completions.incrementAndGet();
			}
			@Override public void afterExport(Project exported, String fileName) { }
		};

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.mpo", false, true, null, "user", null, callbacks);

		assertNotNull(options.getPostSaving());
		options.getPostSaving().accept(null);
		assertEquals(1, completions.get(), "ordinary Save must run the same completion path as Save As");
	}

	@Test
	void mppImportSaveAsOptionsKeepSourceAssociationPendingSuccess() {
		Project project = project();
		project.setFileName("source.mpp");

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "source.mpo", true, true,
			null, "user", null, null);
		assertNotNull(options);
		assertEquals("source.mpo", options.getFileName());
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, options.getImporter());
		assertTrue(options.isSaveAs());
		assertEquals("source.mpp", project.getFileName(), "source association changes only after a successful save");
	}

	private static final class CountingCallbacks implements ProjectDocumentWorkflow.SaveCallbacks {
		final AtomicInteger saves = new AtomicInteger();
		final AtomicInteger exports = new AtomicInteger();
		final AtomicInteger persists = new AtomicInteger();
		final AtomicInteger decisions = new AtomicInteger();
		int decision = CollaborationSession.SAVE_PROCEED;
		String copyName;
		String exportedFileName;
		@Override public void persistWorkspace(Project ignored) { persists.incrementAndGet(); }
		@Override public int resolveSaveDecision(Project ignored, com.microproject.collaboration.CollaborationSession session) { decisions.incrementAndGet(); return decision; }
		@Override public String chooseSaveAsCopyFileName(Project ignored) { return copyName; }
		@Override public void afterSave(Project saved, boolean saveAs, boolean fileNameChanged, boolean collaborationEnabled) {
			saves.incrementAndGet();
		}
		@Override public void afterExport(Project exported, String fileName) {
			exports.incrementAndGet();
			exportedFileName = fileName;
		}
	}

	@Test
	void xlsxSaveAsIsAnExportAndSkipsTheSaveCompletionPath() {
		Project project = project();
		project.setFileName("plan.mpo");
		CountingCallbacks callbacks = new CountingCallbacks();

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "table.xlsx", true, true,
			null, "user", "table.sidecar", callbacks);

		assertTrue(options.isExportOnly());
		assertFalse(options.isCollaborationEnabled());
		options.getPostSaving().accept(project);
		assertEquals(0, callbacks.saves.get(), "afterSave discards recovery and records recent files");
		assertEquals(1, callbacks.exports.get());
		assertEquals("table.xlsx", callbacks.exportedFileName);
		assertEquals("plan.mpo", project.getFileName());
	}

	@Test
	void mppSaveAsIsAnExportAndSkipsTheSaveCompletionPath() {
		Project project = project();
		project.setFileName("plan.mpo");
		CountingCallbacks callbacks = new CountingCallbacks();

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "copy.mpp", true, true,
			null, "user", "table.sidecar", callbacks);

		assertTrue(options.isExportOnly());
		assertFalse(options.isCollaborationEnabled());
		options.getPostSaving().accept(project);
		assertEquals(0, callbacks.saves.get(), "afterSave discards recovery and records recent files");
		assertEquals(1, callbacks.exports.get());
		assertEquals("copy.mpp", callbacks.exportedFileName);
		assertEquals("plan.mpo", project.getFileName());
	}

	@Test
	void xlsxExportSkipsTheCollaborationSavePrompt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) {
		Project project = project();
		CountingCallbacks callbacks = new CountingCallbacks();
		com.microproject.collaboration.CollaborationSession session =
			new com.microproject.collaboration.CollaborationSession(project, tempDir.resolve("plan.mpo").toString(), "user");

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "b.xlsx", true, true,
			session, "user", "b.sidecar", callbacks);

		assertNotNull(options);
		assertTrue(options.isExportOnly());
		assertFalse(options.isCollaborationEnabled());
		assertEquals(0, callbacks.decisions.get(), "export must not ask the collaboration save question");
		assertEquals(0, callbacks.persists.get());
	}

	@Test
	void mpoAndXmlSavesKeepTheCollaborationSavePrompt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) {
		for (String name : new String[] { "plan.mpo", "c.xml" }) {
			Project project = project();
			CountingCallbacks callbacks = new CountingCallbacks();
			com.microproject.collaboration.CollaborationSession session =
				new com.microproject.collaboration.CollaborationSession(project, tempDir.resolve("plan.mpo").toString(), "user");

			SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, name, true, true,
				session, "user", "s.sidecar", callbacks);

			assertNotNull(options);
			assertEquals(1, callbacks.decisions.get(), name);
			assertEquals(1, callbacks.persists.get(), name);
		}
	}

	@Test
	void cancelledSaveAndCancelledCopyNeverAcknowledgeASave(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
		Project project = project();
		String source = dir.resolve("source.mpo").toString();
		project.setFileName(source);
		var session = new CollaborationSession(project, source, "user");
		for (int decision : new int[] { CollaborationSession.SAVE_CANCEL, CollaborationSession.SAVE_AS_COPY }) {
			var callbacks = new CountingCallbacks();
			callbacks.decision = decision;
			assertNull(ProjectDocumentWorkflow.prepareSaveOptions(project, source, false, true,
					session, "user", "s.sidecar", callbacks));
			assertEquals(1, callbacks.decisions.get());
			assertEquals(0, callbacks.saves.get());
			assertEquals(0, callbacks.exports.get());
		}

		var copy = new CountingCallbacks();
		copy.decision = CollaborationSession.SAVE_AS_COPY;
		copy.copyName = dir.resolve("copy.mpo").toString();
		var options = ProjectDocumentWorkflow.prepareSaveOptions(project, source, false, true,
				session, "user", "s.sidecar", copy);
		assertTrue(options.isSaveAs());
		assertEquals(copy.copyName, options.getFileName());
		assertEquals(source, project.getFileName());
		assertEquals(0, copy.saves.get());
		options.getPostSaving().accept(project);
		assertEquals(1, copy.saves.get());
		assertEquals(0, copy.exports.get());
	}

	@Test
	void xmlSaveAsStillRunsTheSaveCompletionPath() {
		Project project = project();
		CountingCallbacks callbacks = new CountingCallbacks();

		SaveOptions options = ProjectDocumentWorkflow.prepareSaveOptions(project, "plan.xml", true, true,
			null, "user", null, callbacks);

		assertFalse(options.isExportOnly());
		options.getPostSaving().accept(project);
		assertEquals(1, callbacks.saves.get());
		assertEquals(0, callbacks.exports.get());
	}

	private static Project project() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("document-workflow-test", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return project;
	}
}
