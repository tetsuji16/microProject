/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.Node;
import com.microproject.node.model.DefaultNodeModel;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** The task table and the Gantt chart install each committed change once and together (#409). */
class TableGanttPublicationTest {
	private static final long DAY = 8L * 60L * 60L * 1000L;
	private Project project;
	private DefaultNodeModel model;
	private ReferenceNodeModelCache reference;
	private View table;
	private View gantt;

	/** One bound view with the revisions its listeners were told about. */
	private final class View {
		final ViewNodeModelCache cache;
		final List<Long> notified = new ArrayList<>();
		int offEdt;

		View(String name) {
			cache = (ViewNodeModelCache) NodeModelCacheFactory.getInstance().createFilteredCache(reference, name, null);
			cache.addNodeModelListener(event -> {
				if (!SwingUtilities.isEventDispatchThread()) offEdt++;
				notified.add(index().modelRevision());
			});
		}

		RevisionedProjectionIndex index() { return cache.getVisibleNodes().getProjectionIndex(); }

		List<Long> rows() {
			List<Long> rows = new ArrayList<>();
			for (GraphicNode node : index().nodes())
				if (node.getNode().getImpl() instanceof NormalTask task) rows.add(Long.valueOf(task.getUniqueId()));
			return rows;
		}
	}

	@FunctionalInterface
	private interface Edit { void run() throws Exception; }

	@BeforeEach
	void openTableAndGantt() throws Exception {
		onEdt(() -> {
			DataFactoryUndoController undo = new DataFactoryUndoController();
			project = Project.createProject(ResourcePool.createRourcePool("table-gantt", undo), undo);
			project.initialize(false, false);
			model = (DefaultNodeModel) project.getTaskModel();
			NormalTask first = task("First");
			NormalTask second = task("Second");
			task("Third");
			DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
			project.getUndoController().clear();
			reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
			table = new View("published-table");
			gantt = new View("published-gantt");
		});
	}

	@AfterEach
	void closeViews() throws Exception {
		onEdt(() -> {
			table.cache.close();
			gantt.cache.close();
			reference.close();
		});
	}

	@Test
	void structuralEditsAndTheirUndoAndRedoReachBothViewsOnceWithTheSameRows() throws Exception {
		for (Edit edit : List.<Edit>of(
				() -> model.indent(List.of(row("Second")), 1, NodeModel.NORMAL),
				() -> model.relocate(List.of(row("Third")), root(), 0, NodeModel.NORMAL),
				() -> model.paste(root(), model.copy(List.of(row("Third")), NodeModel.NORMAL), 0, NodeModel.NORMAL),
				() -> model.remove(row("Third"), NodeModel.NORMAL))) {
			publishedOnce(edit, table, gantt);
			publishedOnce(() -> project.getUndoController().undo(), table, gantt);
			publishedOnce(() -> project.getUndoController().redo(), table, gantt);
		}
	}

	@Test
	void aMovedSuccessorIsShownWithTheEditThatMovedIt() throws Exception {
		onEdt(() -> {
			long before = ((NormalTask) row("Second").getImpl()).getStart();
			List<Long> starts = new ArrayList<>();
			gantt.cache.addNodeModelListener(event -> starts.add(((NormalTask) row("Second").getImpl()).getStart()));
			setDuration("First", 5L * DAY);
			long after = ((NormalTask) row("Second").getImpl()).getStart();
			assertTrue(after > before);
			assertTrue(!starts.isEmpty() && starts.stream().allMatch(start -> start == after),
				"no notification may show the edit with the old dates");
		});
		assertViewsAgree(table, gantt);
	}

	@Test
	void closingOneViewLeavesTheOtherOnTheCommittedRowsThroughUndoAndRedo() throws Exception {
		publishedOnce(() -> model.indent(List.of(row("Second")), 1, NodeModel.NORMAL), table, gantt);
		onEdt(() -> {
			gantt.cache.close();
			gantt.notified.clear();
		});
		publishedOnce(() -> project.getUndoController().undo(), table);
		publishedOnce(() -> project.getUndoController().redo(), table);
		publishedOnce(() -> model.remove(row("Third"), NodeModel.NORMAL), table);
		assertEquals(List.of(), gantt.notified, "a closed view must not be told anything");
		assertEquals(0, gantt.cache.getSize());
	}

	@Test
	void aBackgroundEditReachesBothViewsInOneEventThreadUpdate() throws Exception {
		AtomicInteger installs = new AtomicInteger();
		CountDownLatch published = new CountDownLatch(1);
		long[] before = new long[1];
		onEdt(() -> {
			table.notified.clear();
			gantt.notified.clear();
			table.cache.getVisibleNodes().addNodeModelListener(event -> installs.incrementAndGet());
			before[0] = project.getMutationState().revision();
			// The event thread is held here, so the whole burst has to wait for one delivery.
			Thread writer = new Thread(() -> {
				project.runModelMutation(markApplied -> {
					model.indent(List.of(row("Second")), 1, NodeModel.NORMAL);
					model.relocate(List.of(row("Third")), root(), 0, NodeModel.NORMAL);
					return true;
				});
				published.countDown();
			});
			writer.start();
			assertTrue(published.await(5, TimeUnit.SECONDS));
			assertEquals(List.of(), table.notified);
		});
		onEdt(() -> { });
		assertEquals(before[0] + 1L, project.getMutationState().revision());
		assertEquals(List.of(before[0] + 1L), table.notified);
		assertEquals(List.of(before[0] + 1L), gantt.notified);
		assertEquals(1, installs.get());
		assertViewsAgree(table, gantt);
	}

	@Test
	void anEditMadeByOneViewsListenerIsShownByBothViewsAsTheNextRevision() throws Exception {
		onEdt(() -> {
			boolean[] edited = { false };
			table.cache.addNodeModelListener(event -> {
				if (edited[0]) return;
				edited[0] = true;
				model.relocate(List.of(row("Third")), root(), 0, NodeModel.NORMAL);
			});
			long before = project.getMutationState().revision();
			model.indent(List.of(row("Second")), 1, NodeModel.NORMAL);
			assertTrue(edited[0]);
			assertEquals(before + 2L, project.getMutationState().revision());
		});
		assertViewsAgree(table, gantt);
	}

	private void publishedOnce(Edit edit, View... views) throws Exception {
		onEdt(() -> {
			for (View view : views) view.notified.clear();
			long before = project.getMutationState().revision();
			edit.run();
			assertEquals(before + 1L, project.getMutationState().revision(), "one edit is one revision");
			for (View view : views)
				assertEquals(List.of(before + 1L), view.notified, "one edit is one update of each view");
		});
		assertViewsAgree(views);
	}

	private void assertViewsAgree(View... views) throws Exception {
		onEdt(() -> {
			List<Long> rows = modelRows();
			for (View view : views) {
				assertEquals(rows, view.rows(), "the view shows the rows of the model in order");
				assertEquals(project.getMutationState().revision(), view.index().modelRevision());
				assertEquals(0, view.offEdt, "views are told on the event thread only");
			}
		});
	}

	private List<Long> modelRows() {
		List<Long> rows = new ArrayList<>();
		collect(root(), rows);
		return rows;
	}

	private static void collect(Node parent, List<Long> rows) {
		for (int i = 0; i < parent.getChildCount(); i++) {
			Node child = (Node) parent.getChildAt(i);
			if (child.getImpl() instanceof NormalTask task) rows.add(Long.valueOf(task.getUniqueId()));
			collect(child, rows);
		}
	}

	private NormalTask task(String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(DAY);
		return task;
	}

	private Node root() { return (Node) model.getRoot(); }

	private Node row(String name) {
		return project.getTaskList().stream().filter(task -> name.equals(task.getName()))
			.map(model::search).filter(java.util.Objects::nonNull).findFirst().orElseThrow();
	}

	private void setDuration(String name, long duration) throws Exception {
		model.setFieldValue(Configuration.getFieldFromId("Field.duration"), row(name), this, duration, null,
			NodeModel.NORMAL);
	}

	private static void onEdt(Edit edit) throws Exception {
		Throwable[] failure = new Throwable[1];
		SwingUtilities.invokeAndWait(() -> {
			try { edit.run(); }
			catch (Throwable current) { failure[0] = current; }
		});
		if (failure[0] instanceof Error error) throw error;
		if (failure[0] instanceof Exception exception) throw exception;
	}
}
