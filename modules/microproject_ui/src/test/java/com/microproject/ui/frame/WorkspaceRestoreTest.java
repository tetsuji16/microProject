/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import javax.swing.JComboBox;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.LoadOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.workspace.SavableToWorkspace;

/** #3426: restoring a workspace shows what it loaded and goes on past a document that cannot be loaded. */
class WorkspaceRestoreTest {
	private static final AtomicLong IDS = new AtomicLong(987654321L);
	// Each test has its own IDs: the portfolio is shared by every test in the process.
	private final long stored = IDS.getAndAdd(10);
	private final long missing = stored + 1;
	private final List<Project> loaded = new ArrayList<>();
	private final List<Long> requested = new ArrayList<>();

	/** Like a synchronous load: the project is published to the open documents before it is returned. */
	private final Function<LoadOptions, Project> open = options -> {
		requested.add(options.getId());
		if (options.getId() != stored) return null;
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("stored", undo), undo);
		project.initialize(false, false);
		project.setName("stored");
		project.setUniqueId(stored);
		loaded.add(project);
		ProjectFactory.getInstance().addProject(project, false);
		return project;
	};

	@BeforeEach
	void installJobQueue() {
		// removeProject schedules on the session's queue
		SessionFactory.getInstance().getLocalSession().setJobQueue(new JobQueue("restore", false));
	}

	@AfterEach
	void closeLoaded() throws Exception {
		SwingUtilities.invokeAndWait(() -> loaded.forEach(
			project -> ProjectFactory.getInstance().removeProject(project, false, false, true)));
	}

	@Test
	void anUnregisteredDocumentIsLoadedIntoOneFrameAndSelected() throws Exception {
		try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("Task A")) {
			long registered = register(fixture);
			SwingUtilities.invokeAndWait(() -> {
				String view = viewState(fixture.frame);
				restore(fixture, 1, registered, stored);
				List<?> frames = fixture.manager.getFrameManager().getAllFrames();
				assertEquals(2, frames.size());
				assertSame(fixture.frame, frames.get(0));
				assertSame(fixture.project, fixture.frame.getProject());
				assertEquals(view, viewState(fixture.frame));
				DocumentFrame second = (DocumentFrame) frames.get(1);
				assertSame(loaded.get(1), second.getProject());
				assertSame(second, selection(fixture));
				assertEquals(List.of(stored), requested, "the registered document is not loaded again");

				// Both documents are registered now: the same frames stay and nothing is loaded.
				restore(fixture, 0, registered, stored);
				assertEquals(frames, fixture.manager.getFrameManager().getAllFrames());
				assertSame(fixture.frame, selection(fixture));
				assertEquals(List.of(stored), requested);
			});
		}
	}

	@Test
	void aDocumentThatCannotBeLoadedIsSkipped() throws Exception {
		try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("Task A")) {
			long registered = register(fixture);
			SwingUtilities.invokeAndWait(() -> {
				restore(fixture, 2, missing, registered, stored);
				assertEquals(2, fixture.manager.getFrameManager().getAllFrames().size());
				Object second = fixture.manager.getFrameManager().getAllFrames().get(1);
				assertSame(second, selection(fixture), "the selected document keeps the selection");

				restore(fixture, 0, missing, registered, stored);
				assertSame(fixture.frame, selection(fixture), "first document failed");

				restore(fixture, 1, registered, missing, stored);
				assertSame(fixture.frame, selection(fixture), "middle document failed");

				restore(fixture, 0, missing, missing + 1);
				assertNull(selection(fixture), "every document failed");
				assertEquals(2, fixture.manager.getFrameManager().getAllFrames().size());
			});
		}
	}

	/** The application registers every open document; the fixture does not. */
	private long register(HeadlessDocumentFixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> ProjectFactory.getInstance().addProject(fixture.project, false));
		loaded.add(fixture.project);
		return fixture.project.getUniqueId();
	}

	private static String viewState(DocumentFrame frame) {
		var workspace = (DocumentFrame.Workspace) frame.createWorkspace(SavableToWorkspace.VIEW);
		return workspace.getTopViewName() + "/" + workspace.getBottomViewName() + "/" + workspace.isTimelineVisible();
	}

	private static Object selection(HeadlessDocumentFixture fixture) {
		return ((JComboBox<?>) ((DefaultFrameManager) fixture.manager.getFrameManager()).getProjectComboPanel()
			.getComponent(0)).getSelectedItem();
	}

	private void restore(HeadlessDocumentFixture fixture, int selected, long... ids) {
		DefaultFrameManager frames = (DefaultFrameManager) fixture.manager.getFrameManager();
		var workspace = (DefaultFrameManager.FrameWorkspace) frames.createWorkspace(SavableToWorkspace.VIEW);
		workspace.getList().clear();
		for (long id : ids) {
			var document = (DocumentFrame.Workspace) fixture.frame.createWorkspace(SavableToWorkspace.VIEW);
			document.projectId = id;
			workspace.getList().add(document);
		}
		try {
			var field = DefaultFrameManager.FrameWorkspace.class.getDeclaredField("selectedIndex");
			field.setAccessible(true);
			field.setInt(workspace, selected);
		} catch (ReflectiveOperationException unexpected) {
			throw new AssertionError(unexpected);
		}
		frames.restoreWorkspace(workspace, SavableToWorkspace.VIEW, open);
	}
}
