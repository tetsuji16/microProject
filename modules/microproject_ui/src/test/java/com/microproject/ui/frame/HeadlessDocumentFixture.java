/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertAll;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.function.Executable;

import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/**
 * Headless harness that drives a real {@link DocumentFrame} over a real
 * {@link Project}: select tasks in the task spreadsheet, run a canonical
 * document command, then inspect the model and the real undo controller.
 */
final class HeadlessDocumentFixture implements AutoCloseable {
	private final boolean previousNewLook = Environment.isNewLook();
	final DataFactoryUndoController undo = new DataFactoryUndoController();
	final Project project;
	final List<NormalTask> tasks = new ArrayList<>();
	final GraphicManager manager;
	final DocumentFrame frame;
	private boolean closed;

	HeadlessDocumentFixture(String... taskNames) throws Exception {
		this(GraphicManager::new, taskNames);
	}

	HeadlessDocumentFixture(java.util.function.Function<JPanel, GraphicManager> managerFactory, String... taskNames) throws Exception {
		AtomicReference<GraphicManager> managerRef = new AtomicReference<>();
		AtomicReference<DocumentFrame> frameRef = new AtomicReference<>();
		// New-look builds the frame's filter toolbar itself; the classic path needs initView().
		Environment.setNewLook(true);
		try {
			project = Project.createProject(ResourcePool.createRourcePool("headless-fixture", undo), undo);
			project.initialize(false, false);
			for (String name : taskNames) {
				NormalTask task = project.createScriptedTask();
				task.setName(name);
				tasks.add(task);
			}
			project.recalculate();
			onEdt(() -> {
				JPanel host = new JPanel();
				GraphicManager created = managerFactory.apply(host);
				// Register ownership before the remaining setup can fail.
				managerRef.set(created);
				// initView() installs the ribbon shell, which needs a real JFrame. The
				// frame manager is the only part of it that document commands require.
				created.setFrameManager(new DefaultFrameManager(host, new JPanel(), created));
				DocumentFrame createdFrame = created.addProjectFrame(project);
				frameRef.set(createdFrame);
				createdFrame.activateGanttView();
			});
			manager = managerRef.get();
			frame = frameRef.get();
		} catch (Exception | Error failure) {
			try {
				closeOwnedManager(managerRef.get());
			} catch (Exception | Error cleanupFailure) {
				failure.addSuppressed(cleanupFailure);
			} finally {
				Environment.setNewLook(previousNewLook);
			}
			throw failure;
		}
	}

	@Override
	public void close() throws Exception {
		if (closed) return;
		closed = true;
		try {
			closeOwnedManager(manager);
		} finally {
			Environment.setNewLook(previousNewLook);
		}
	}

	private static void closeOwnedManager(GraphicManager manager) throws Exception {
		if (manager == null) return;
		onEdt(() -> {
			// Some tests explicitly exercise the real manager's close/rebuild
			// route before the fixture ends. Do not tear down that owner twice.
			if (GraphicManager.getGraphicManagers().stream().noneMatch(existing -> existing == manager))
				return;
			List<Executable> cleanup = new ArrayList<>();
			var frames = manager.getFrameManager();
			if (frames != null) {
				for (Object value : frames.getAllFrames()) {
					if (value instanceof DocumentFrame document && document.getProject() != null) {
						Project ownedProject = document.getProject();
						cleanup.add(() -> manager.closeProjectArtifacts(ownedProject));
					}
				}
			}
			// Close the manager's own frame manager, listeners and workspace
			// without the ordinary desktop shutdown's process-wide closeAll.
			cleanup.add(manager::cleanUpForWorkspaceRebuild);
			assertAll("headless fixture ownership", cleanup);
		});
		// Let queued activation/filter work finish before the next fixture starts.
		onEdt(() -> {});
	}

	NormalTask task(int index) {
		return tasks.get(index);
	}

	/** Reads the active sheet on the EDT, where the view state is published. */
	SpreadSheet sheet() throws Exception {
		AtomicReference<SpreadSheet> sheet = new AtomicReference<>();
		onEdt(() -> sheet.set(frame.getActiveSpreadSheet()));
		return sheet.get();
	}

	int rowCount() throws Exception {
		AtomicReference<Integer> rows = new AtomicReference<>();
		onEdt(() -> rows.set(frame.getActiveSpreadSheet().getRowCount()));
		return rows.get();
	}

	/** Selects exactly the given tasks in the task spreadsheet (model rows to view rows). */
	void select(NormalTask... selected) throws Exception {
		onEdt(() -> {
			SpreadSheet sheet = sheet();
			sheet.clearSelection();
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			for (NormalTask task : selected) {
				int row = -1;
				for (int i = 0; i < sheet.getRowCount() && row < 0; i++) {
					GraphicNode node = model.getNode(i);
					if (node != null && node.getNode().getImpl() == task)
						row = i;
				}
				if (row < 0)
					throw new AssertionError("Task not visible in spreadsheet: " + task.getName());
				sheet.addRowSelectionInterval(row, row);
			}
		});
	}

	RibbonCommandResult run(CommandId command) throws Exception {
		AtomicReference<RibbonCommandResult> result = new AtomicReference<>();
		onEdt(() -> result.set(frame.routeTaskCommand(command)));
		return result.get();
	}

	void undo() throws Exception {
		onEdt(undo::undo);
	}

	void redo() throws Exception {
		onEdt(undo::redo);
	}

	static void onEdt(ThrowingRunnable action) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try {
				action.run();
			} catch (Throwable t) {
				failure[0] = t;
			}
		});
		if (failure[0] instanceof Exception e)
			throw e;
		if (failure[0] instanceof Error e)
			throw e;
	}

	@FunctionalInterface
	interface ThrowingRunnable {
		void run() throws Exception;
	}
}
