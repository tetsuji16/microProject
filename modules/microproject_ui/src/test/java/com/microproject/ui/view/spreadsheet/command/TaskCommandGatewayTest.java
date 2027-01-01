/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.List;

import javax.swing.SortOrder;
import javax.swing.SwingUtilities;
import javax.swing.table.TableRowSorter;

import org.junit.jupiter.api.Test;

import com.microproject.collaboration.CollaborationSession;
import com.microproject.document.ObjectEvent;
import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.datatype.PercentFormat;
import com.microproject.field.FieldParseException;
import com.microproject.schedule.SchedulingType;
import com.microproject.view.configuration.SpreadSheetCategories;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.node.model.NodeModel;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.model.cache.RevisionedProjectionIndex;
import com.microproject.ui.view.spreadsheet.PasteValuesCommand;
import com.microproject.ui.view.spreadsheet.SheetCellResolver;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetUtils;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectTaskKey;
import com.microproject.model.task.Task;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.schedule.Schedule;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.schedule.ScheduleEventListener;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;

class TaskCommandGatewayTest {

	@Test
	void actualAmbiguousInitialsCellCannotSwitchRetainedResource() throws Exception {
		var f = createDependencyFixture();
		var edt = new java.util.concurrent.FutureTask<Void>(() -> {
			var project = f.project();
			var task = f.task();
			long hour = 3_600_000L;
			long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			project.setStart(start);
			project.setStartConstraint(start);
			task.getCurrentSchedule().setStart(start);
			task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
			task.setEffortDriven(false);
			task.setDuration(Duration.setAsDays(80 * hour));
			project.recalculate();
			task.setActualWork(8 * hour, null);
			project.recalculate();
			var alpha = project.getResourcePool().createScriptedResource();
			alpha.setName("Alpha");
			alpha.setInitials("XX");
			var bravo = project.getResourcePool().createScriptedResource();
			bravo.setName("Bravo");
			bravo.setInitials("XX");
			var charlie = project.getResourcePool().createScriptedResource();
			charlie.setName("Charlie");
			charlie.setInitials("CC");
			task.setResourceNames("Bravo[50%]");
			project.recalculate();
			var kept = task.findAssignment(bravo);
			assertNotNull(kept);
			var field = FieldDictionary.getInstance().getFieldFromId("Field.resourceInitials");
			var sheet = f.sheet();
			var fields = ((com.microproject.view.configuration.SpreadSheetFieldArray) sheet.getFieldArray()).clone();
			fields = fields.insertField(1, field);
			var context = ((SpreadSheetModel) sheet.getModel()).getFieldContext();
			sheet.setCache(f.cache(), fields, fields.getCellStyle(), fields.getActionList());
			var model = (SpreadSheetModel) sheet.getModel();
			model.setFieldContext(context);
			f.cache().update();
			var node = project.getTaskModel().search(task);
			int row = sheet.convertRowIndexToView(model.findGraphicNodeRow(f.cache().getGraphicNode(node)));
			int col = sheet.convertColumnIndexToView(model.getModelColumnForField(field));
			assertTrue(row >= 0 && col >= 0);
			assertTrue(sheet.editCellAt(row, col));
			((javax.swing.text.JTextComponent) sheet.getEditorComponent()).setText("XX;CC");
			assertTrue(sheet.getCellEditor().stopCellEditing());
			assertFalse(sheet.isEditing());
			assertSame(kept, task.findAssignment(bravo));
			assertSame(kept, bravo.findAssignment(task));
			assertEquals(0.5D, kept.getUnits());
			assertEquals(8L * hour, kept.getActualWork(null));
			assertNotNull(task.findAssignment(charlie));
			assertNull(task.findAssignment(alpha));
			return null;
		});
		SwingUtilities.invokeAndWait(edt);
		edt.get();
	}

	@Test
	void actualInitialsCellEditorCommitsAndReplaysTheSameAssignments() throws Exception {
		var f = createDependencyFixture();
		var edt = new java.util.concurrent.FutureTask<Void>(() -> {
			var project = f.project();
			var task = f.task();
			long hour = 3_600_000L;
			long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			project.setStart(start);
			project.setStartConstraint(start);
			task.getCurrentSchedule().setStart(start);
			task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
			task.setEffortDriven(false);
			task.setDuration(Duration.setAsDays(80 * hour));
			project.recalculate();
			task.setActualWork(8 * hour, null);
			project.recalculate();
			var alpha = project.getResourcePool().createScriptedResource();
			alpha.setName("Alpha");
			alpha.setInitials("AA");
			var bravo = project.getResourcePool().createScriptedResource();
			bravo.setName("Bravo");
			bravo.setInitials("BB");
			task.setResourceNames("Alpha[50%]");
			project.recalculate();
			var kept = task.findAssignment(alpha);
			assertNotNull(kept);
			long plannedWork = kept.getWork(null);
			long stop = kept.getStop();
			Runnable checkRetained = () -> {
				assertEquals(0.5D, kept.getUnits());
				assertEquals(8L * hour, kept.getActualWork(null));
				assertEquals(plannedWork, kept.getWork(null));
				assertEquals(stop, kept.getStop());
				assertSame(kept, task.findAssignment(alpha));
				assertSame(kept, alpha.findAssignment(task));
				assertEquals(1, alpha.getAssignments().size());
			};
			checkRetained.run();
			var field = FieldDictionary.getInstance().getFieldFromId("Field.resourceInitials");
			var sheet = f.sheet();
			var fields = ((com.microproject.view.configuration.SpreadSheetFieldArray) sheet.getFieldArray()).clone();
			fields = fields.insertField(1, field);
			var context = ((SpreadSheetModel) sheet.getModel()).getFieldContext();
			sheet.setCache(f.cache(), fields, fields.getCellStyle(), fields.getActionList());
			var model = (SpreadSheetModel) sheet.getModel();
			model.setFieldContext(context);
			f.cache().update();
			var node = project.getTaskModel().search(task);
			int row = sheet.convertRowIndexToView(model.findGraphicNodeRow(f.cache().getGraphicNode(node)));
			int col = sheet.convertColumnIndexToView(model.getModelColumnForField(field));
			assertTrue(row >= 0 && col >= 0, "test needs visible row and field");

			// Assert the actual JTable editor's committed result without forcing a
			// recalculation: the user should not need another gesture to see the edit.
			java.util.function.Consumer<String> type = value -> {
				assertTrue(sheet.editCellAt(row, col), "Task Sheet editor should open");
				assertTrue(sheet.getEditorComponent() instanceof javax.swing.text.JTextComponent,
						"Unexpected editor: " + sheet.getEditorComponent());
				((javax.swing.text.JTextComponent) sheet.getEditorComponent()).setText(value);
				assertTrue(sheet.getCellEditor().stopCellEditing(), "Task Sheet commit should succeed");
				assertFalse(sheet.isEditing());
				checkRetained.run();
			};
			var undo = project.getUndoController();
			undo.clear();
			type.accept("AA;BB");
			var peer = task.findAssignment(bravo);
			assertNotNull(peer);
			assertSame(peer, bravo.findAssignment(task));
			assertEquals(2, task.getAssignments().size());
			assertEquals(1, bravo.getAssignments().size());
			undo.undo();
			checkRetained.run();
			assertEquals(1, task.getAssignments().size());
			assertNull(task.findAssignment(bravo));
			assertTrue(bravo.getAssignments().isEmpty());
			assertFalse(undo.canUndo(), "Adding a resource must be one Undo step");
			undo.redo();
			checkRetained.run();
			assertEquals(2, task.getAssignments().size());
			assertSame(peer, task.findAssignment(bravo));
			assertSame(peer, bravo.findAssignment(task));
			assertFalse(undo.canRedo());

			undo.clear();
			type.accept("AA");
			assertEquals(1, task.getAssignments().size());
			assertNull(task.findAssignment(bravo));
			assertTrue(bravo.getAssignments().isEmpty());
			undo.undo();
			checkRetained.run();
			assertEquals(2, task.getAssignments().size());
			assertSame(peer, task.findAssignment(bravo));
			assertSame(peer, bravo.findAssignment(task));
			assertFalse(undo.canUndo(), "Removing a resource must be one Undo step");
			undo.redo();
			checkRetained.run();
			assertEquals(1, task.getAssignments().size());
			assertNull(task.findAssignment(bravo));
			assertTrue(bravo.getAssignments().isEmpty());
			assertFalse(undo.canRedo());
			return null;
		});
		SwingUtilities.invokeAndWait(edt);
		edt.get();
	}

	@Test
	void hierarchyObserverFailureTakesThePasteBack() throws Exception {
		assertPasteObserverFailure(false);
	}

	@Test
	void undoObserverFailureDoesNotSkipOutlineOrDependencyFinalization() throws Exception {
		assertPasteObserverFailure(true);
	}

	private void assertPasteObserverFailure(boolean failUndo) throws Exception {
		Fixture f = createFixture();
		var h = f.project().getTaskModel().getHierarchy();
		var index = f.cache().getVisibleNodes().getProjectionIndex();
		var sentinels = new java.util.concurrent.atomic.AtomicInteger();
		var pasted = new NormalTask(f.project()) {
			@Override public void updateEndSentinel() {
				sentinels.incrementAndGet();
				super.updateEndSentinel();
			}
		};
		var dependency = com.microproject.model.dependency.Dependency.getInstance(pasted, f.task());
		dependency.updateDependencyLists();
		var facts = new java.util.concurrent.atomic.AtomicInteger();
		com.microproject.document.ObjectEvent.Listener factListener = e -> {
			if (e.isCreate() && e.getObject() == dependency) facts.incrementAndGet();
		};
		boolean oldKeep = com.microproject.util.Environment.isKeepExternalLinks();
		com.microproject.util.Environment.setKeepExternalLinks(true);
		f.project().getObjectEventManager().addListener(factListener);
		pasted.setName("Committed despite observer");
		var node = NodeFactory.getInstance().createNode(pasted);
		long revision = f.project().getMutationState().revision();
		var undo = List.copyOf(f.project().getUndoController().getEditNames());
		var inserted = new java.util.concurrent.atomic.AtomicInteger();
		var observer = new HierarchyListener() {
			public void nodesChanged(HierarchyEvent e) { }
			public void nodesInserted(HierarchyEvent e) {
				inserted.incrementAndGet();
				if (!failUndo) throw new IllegalStateException("after paste commit");
			}
			public void nodesRemoved(HierarchyEvent e) { }
			public void structureChanged(HierarchyEvent e) { }
		};
		h.addHierarchyListener(observer);
		com.microproject.undo.EditListener undoObserver = e -> {
			throw new IllegalStateException("after undo committed");
		};
		if (failUndo) f.project().getUndoController().getEditSupport().addEditListener(undoObserver);
		var failure = new AtomicReference<Throwable>();
		try {
			SwingUtilities.invokeAndWait(() -> {
				try {
					TaskCommandGateway.execute(f.sheet(), new TaskPasteIntent(List.of(node),
						List.of(taskRowFor(index,f.task())), index.topologyRevision(), TaskPasteIntent.PASTE_INSERT));
				} catch (RuntimeException e) { failure.set(e); }
			});
		} finally {
			h.removeHierarchyListener(observer);
			if (failUndo) f.project().getUndoController().getEditSupport().removeEditListener(undoObserver);
			f.project().getObjectEventManager().removeListener(factListener);
			com.microproject.util.Environment.setKeepExternalLinks(oldKeep);
		}
		assertNotNull(failure.get());
		assertEquals(failUndo ? "after undo committed" : "after paste commit", failure.get().getMessage());
		if (!failUndo) {
			// A hierarchy listener runs before the commit, an Undo listener after it.
			org.junit.jupiter.api.Assertions.assertAll(
				() -> assertEquals(revision, f.project().getMutationState().revision()),
				() -> assertFalse(f.project().getTaskList().contains(pasted)),
				() -> assertNull(node.getParent()),
				() -> assertNull(f.project().getTaskModel().search(pasted)),
				() -> assertEquals(undo, List.copyOf(f.project().getUndoController().getEditNames())),
				() -> assertEquals(1, inserted.get(), "hierarchy delivery"),
				() -> assertEquals(0, facts.get(), "no fact of a paste that was taken back"));
			return;
		}
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(revision + 1, f.project().getMutationState().revision()),
			() -> assertTrue(f.project().getTaskList().contains(pasted)),
			() -> assertEquals(h.getRoot(), node.getParent()),
			() -> assertEquals(node, f.project().getTaskModel().search(pasted)),
			() -> assertEquals(undo.size() + 1, f.project().getUndoController().getEditNames().size()),
			() -> assertEquals(1, inserted.get(), "hierarchy delivery"),
			() -> assertTrue(sentinels.get() > 0, "dependency sentinel update did not run"),
			() -> assertEquals(1, facts.get(), "dependency create fact was not published"));
	}

	@Test
	void duplicatePasteRootsAreRejectedBeforeLockAndSelectionChanges() throws Exception {
		Fixture f = createFixture();
		var session = new RejectingCollaborationSession(f.project());
		f.project().setCollaborationSession(session);
		var anchor = f.project().getTaskModel().search(f.task());
		var projection = f.cache().getVisibleNodes().getProjectionIndex();
		f.sheet().restoreTaskRowSelection(List.of(anchor));
		var selection = f.sheet().getSelectedRows();
		var revision = f.project().getMutationState().revision();
		var undo = List.copyOf(f.project().getUndoController().getEditNames());
		var tasks = List.copyOf(f.project().getTaskList());
		var intent = new TaskPasteIntent(List.of(anchor, anchor), List.of(taskRowFor(projection, f.task())),
			projection.topologyRevision());
		assertEquals(new TaskCommandResult(TaskCommandResult.Status.INVALID_INTENT, "invalid-task-paste-batch"),
			TaskCommandGateway.execute(f.sheet(), intent));
		assertEquals(0, session.attempts);
		assertEquals(revision, f.project().getMutationState().revision());
		assertEquals(undo, f.project().getUndoController().getEditNames());
		assertEquals(tasks, List.copyOf(f.project().getTaskList()));
		org.junit.jupiter.api.Assertions.assertArrayEquals(selection, f.sheet().getSelectedRows());
	}

	@Test
	void invalidNonTaskPasteDoesNotAdvanceRevision() throws Exception {
		Fixture f = createFixture();
		var index = f.cache().getVisibleNodes().getProjectionIndex();
		var nonTask = NodeFactory.getInstance().createNode(new Object());
		long revision = f.project().getMutationState().revision();
		boolean dirty = f.project().isDirty();
		var undo = List.copyOf(f.project().getUndoController().getEditNames());
		assertEquals(TaskCommandResult.Status.INVALID_INTENT, TaskCommandGateway.execute(f.sheet(),
			new TaskPasteIntent(List.of(nonTask), List.of(taskRowFor(index,f.task())), index.topologyRevision(),
				TaskPasteIntent.PASTE_INSERT)).status());
		f.project().getTaskModel().paste(null,List.of(nonTask),0,NodeModel.NORMAL);
		assertEquals(revision, f.project().getMutationState().revision());
		assertEquals(dirty, f.project().isDirty());
		assertEquals(undo, f.project().getUndoController().getEditNames());
	}

	@Test
	void pasteFailureBeforeCommitLeavesRevisionAndOutlineUnchanged() throws Exception {
		Fixture f = createFixture();
		NormalTask first = new NormalTask(f.project());
		first.setName("First paste");
		NormalTask second = new NormalTask(f.project()) {
			private boolean armed = true;
			@Override public void markTaskAsNeedingRecalculation() {
				if (armed) { armed = false; throw new IllegalStateException("before paste commit"); }
				super.markTaskAsNeedingRecalculation();
			}
		};
		var index = f.cache().getVisibleNodes().getProjectionIndex();
		var anchor = taskRowFor(index, f.task());
		var root = (Node) f.project().getTaskModel().getHierarchy().getRoot();
		var tasks = List.copyOf(f.project().getTaskList());
		var children = root.getChildCount();
		var revision = f.project().getMutationState().revision();
		var dirty = f.project().isDirty();
		var undo = f.project().getUndoController().getEditNames();
		var error = new AtomicReference<Throwable>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				TaskCommandGateway.execute(f.sheet(), new TaskPasteIntent(
					List.of(NodeFactory.getInstance().createNode(first), NodeFactory.getInstance().createNode(second)),
					List.of(anchor), index.topologyRevision(), TaskPasteIntent.PASTE_INSERT));
			} catch (RuntimeException e) { error.set(e); }
		});
		assertNotNull(error.get());
		assertEquals("before paste commit", error.get().getMessage());
		org.junit.jupiter.api.Assertions.assertAll(
			() -> assertEquals(tasks, f.project().getTaskList()),
			() -> assertEquals(children, root.getChildCount()),
			() -> assertEquals(undo, f.project().getUndoController().getEditNames()),
			() -> assertEquals(dirty, f.project().isDirty()),
			() -> assertEquals(revision, f.project().getMutationState().revision()));
	}

	@Test
	void emptyPasteLeavesRevisionAndUndoUnchanged() throws Exception {
		Fixture f = createFixture();
		var index = f.cache().getVisibleNodes().getProjectionIndex();
		long revision = f.project().getMutationState().revision();
		var undo = f.project().getUndoController().getEditNames();
		f.project().getTaskModel().paste(null, List.of(), 0, NodeModel.NORMAL);
		assertEquals(revision, f.project().getMutationState().revision());
		assertEquals(undo, f.project().getUndoController().getEditNames());
	}

	@Test
	void restoringTaskSelectionConvertsCacheModelRowToSortedViewRow() throws Exception {
		Fixture fixture = createDependencyFixture();
		Task finalTask = fixture.project().getTaskList().stream()
			.filter(task -> "Final task".equals(task.getName())).findFirst().orElseThrow();
		Node finalNode = fixture.project().getTaskModel().search(finalTask);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				int nameColumn = -1;
				for (int column = 0; column < fixture.model().getColumnCount(); column++) {
					if ("Field.name".equals(fixture.model().getFieldInColumn(column).getId())) {
						nameColumn = column;
						break;
					}
				}
				assertTrue(nameColumn >= 0, "task sheet must expose its Name field");
				TableRowSorter<SpreadSheetModel> sorter = new TableRowSorter<>(fixture.model());
				sorter.setSortKeys(List.of(new javax.swing.RowSorter.SortKey(nameColumn, SortOrder.ASCENDING)));
				fixture.sheet().setRowSorter(sorter);
				int modelRow = fixture.model().findGraphicNodeRow(
					fixture.cache().getGraphicNode(finalNode));
				int expectedViewRow = sorter.convertRowIndexToView(modelRow);
				assertNotEquals(modelRow, expectedViewRow,
					"the fixture must distinguish transformed model coordinates from sorted view coordinates");
				fixture.sheet().restoreTaskRowSelection(List.of(finalNode));
				assertArrayEquals(new int[] { expectedViewRow }, fixture.sheet().getSelectedRows());
				assertEquals(modelRow, sorter.convertRowIndexToModel(fixture.sheet().getSelectedRow()),
					"the selected view row must still resolve to the requested task's model identity");
			} catch (Throwable thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() != null) throw new AssertionError("sorted task selection restoration failed", failure.get());
	}

	/**
	 * Microsoft defines task % Complete as Actual Duration / Duration; it is distinct
	 * from % Work Complete and an assignment's completion percentage. See
	 * https://support.microsoft.com/en-us/project/percent-complete-fields.
	 */
	@Test
	void sampleTaskPercentInputSurvivesAssignmentReconciliationUndoRedoAndMpoReload() throws Exception {
		MpoFileImporter serializer = new MpoFileImporter();
		Project project;
		try (InputStream sample = getClass().getResourceAsStream("ccpm-progress-sample.mpo")) {
			assertNotNull(sample, "the regression sample must be the pinned c573 MPO fixture");
			project = serializer.loadProject(sample);
		}
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "ccpm-percent-edit", null);
		cache.update();
		SpreadSheet[] sheet = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			sheet[0] = new SpreadSheet();
			sheet[0].setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet[0], cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.summary", true);
		});
		SpreadSheetModel model = (SpreadSheetModel) sheet[0].getModel();
		int percentColumn = -1;
		for (int column = 1; column < model.getColumnCount(); column++) {
			if ("Field.percentComplete".equals(model.getFieldInColumn(column).getId())) {
				percentColumn = column;
				break;
			}
		}
		assertTrue(percentColumn > 0, "the task sheet must expose Percent Complete");
		List<Task> leaves = project.getTaskList().stream().filter(task -> !task.isSummary()).map(Task.class::cast).toList();
		AtomicReference<Throwable> editFailure = new AtomicReference<>();
		int committedColumn = percentColumn;
		SwingUtilities.invokeAndWait(() -> {
			try {
				for (double target : new double[] { 0.0d, 0.25d }) {
					Object value = PercentFormat.getInstance().parseObject(target == 0.0d ? "0%" : "25%");
					for (Task task : leaves) {
						var projection = cache.getVisibleNodes().getProjectionIndex();
						int row = projection.rowForKey(taskRowFor(projection, task));
						model.setValueAt(value, row, committedColumn);
					}
				}
				for (Task task : leaves) {
					var projection = cache.getVisibleNodes().getProjectionIndex();
					int row = projection.rowForKey(taskRowFor(projection, task));
					assertEquals(0.25d, ((Number) model.getValueAt(row, committedColumn)).doubleValue(), 0.00001d,
						"the task-sheet model must render the entered Percent Complete for " + task.getName());
				}
			} catch (Throwable failure) {
				editFailure.set(failure);
			}
		});
		if (editFailure.get() != null) throw new AssertionError("canonical task-field edit failed", editFailure.get());
		for (Task task : leaves) {
			assertEquals(0.25d, task.getPercentComplete(), 0.00001d,
				"task Percent Complete must remain the entered duration percentage: " + task.getName());
		}
		assertProjectPercent(project, leaves);
		Task completion = leaves.stream().filter(task -> "プロジェクト完了".equals(task.getName())).findFirst().orElseThrow();
		SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
		assertEquals(0.0d, completion.getPercentComplete(), 0.00001d,
			"one Undo must restore the last task's previous Percent Complete value");
		assertProjectPercent(project, leaves);
		SwingUtilities.invokeAndWait(() -> project.getUndoController().redo());
		assertEquals(0.25d, completion.getPercentComplete(), 0.00001d,
			"one Redo must restore the edited task Percent Complete value");
		assertProjectPercent(project, leaves);
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(serializer.saveProject(project, saved), "edited progress must serialize as MPO");
		Project reopened = serializer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		for (Task task : reopened.getTaskList().stream().filter(task -> !task.isSummary()).toList()) {
			assertEquals(0.25d, task.getPercentComplete(), 0.00001d,
				"task Percent Complete must survive MPO reload: " + task.getName());
		}
		List<Task> reopenedLeaves = reopened.getTaskList().stream().filter(task -> !task.isSummary()).map(Task.class::cast).toList();
		assertProjectPercent(reopened, reopenedLeaves);
	}

	private static void assertProjectPercent(Project project, List<Task> leaves) {
		double completed = 0.0D;
		double planned = 0.0D;
		for (Task task : leaves) {
			double duration = Duration.millis(task.getDuration());
			completed += duration * task.getPercentComplete();
			planned += duration;
		}
		assertTrue(planned > 0.0D, "the sample summary must have planned leaf duration");
		assertEquals(completed / planned, project.getPercentComplete(), 0.00001D,
			"project summary Percent Complete must be weighted by task duration, not assignment calendar duration");
	}

	@Test
	void dependencyIntentUsesStableTaskRowsAndSharesUndoAndPersistencePath() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = fixture.project().getTaskList().stream()
			.filter(task -> "Successor".equals(task.getName())).map(NormalTask.class::cast).findFirst().orElseThrow();
		NormalTask finalTask = fixture.project().getTaskList().stream()
			.filter(task -> "Final task".equals(task.getName())).map(NormalTask.class::cast).findFirst().orElseThrow();
		var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		List<ProjectionRowKey.TaskRow> rows = List.of(taskRowFor(projection, fixture.task()),
			taskRowFor(projection, successor), taskRowFor(projection, finalTask));
		TaskDependencyIntent link = new TaskDependencyIntent(TaskDependencyIntent.Operation.LINK, rows,
			projection.topologyRevision(), null);
		TaskDependencyIntent staleLink = new TaskDependencyIntent(TaskDependencyIntent.Operation.LINK, rows,
			projection.topologyRevision() + 1, null);
		AtomicReference<TaskCommandResult> stale = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				stale.set(TaskCommandGateway.execute(fixture.sheet(), staleLink, this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.STALE_PROJECTION, stale.get().status());
		assertTrue(successor.getPredecessorList().isEmpty(), "stale task rows must not create a dependency");
		AtomicReference<TaskCommandResult> linked = new AtomicReference<>();

		SwingUtilities.invokeAndWait(() -> {
			try {
				linked.set(TaskCommandGateway.execute(fixture.sheet(), link, this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.CHANGED, linked.get().status());
		assertEquals(1, successor.getPredecessorList().size());
		assertEquals(1, finalTask.getPredecessorList().size());
		assertTrue(fixture.project().getUndoController().canUndo());
		AtomicReference<TaskCommandResult> unchanged = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				unchanged.set(TaskCommandGateway.execute(fixture.sheet(), link, this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.NO_CHANGE, unchanged.get().status(),
			"repeating the same link must not publish a second mutation");

		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertTrue(successor.getPredecessorList().isEmpty(), "one Undo must remove the created dependency");
		assertTrue(finalTask.getPredecessorList().isEmpty(), "one Undo must remove every dependency in the batch");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertEquals(1, successor.getPredecessorList().size(), "one Redo must restore the created dependency");
		assertEquals(1, finalTask.getPredecessorList().size(), "one Redo must restore every dependency in the batch");

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter serializer = new MpoFileImporter();
		assertTrue(serializer.saveProject(fixture.project(), saved));
		Project reopened = serializer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(1, reopened.getTaskList().stream().filter(task -> "Successor".equals(task.getName()))
			.findFirst().orElseThrow().getPredecessorList().size(), "linked dependency must survive MPO reload; ids="
				+ fixture.project().getTaskList().stream().map(task -> task.getName() + "=" + task.getUniqueId()).toList());
		assertEquals(1, reopened.getTaskList().stream().filter(task -> "Final task".equals(task.getName()))
			.findFirst().orElseThrow().getPredecessorList().size(), "every dependency in the batch must survive MPO reload");

		var currentProjection = fixture.cache().getVisibleNodes().getProjectionIndex();
		TaskDependencyIntent.DependencyTarget dependency = TaskDependencyIntent.DependencyTarget.from(
			(Dependency) successor.getPredecessorList().iterator().next());
		TaskDependencyIntent unlink = new TaskDependencyIntent(TaskDependencyIntent.Operation.UNLINK,
			List.of(taskRowFor(currentProjection, successor)), currentProjection.topologyRevision(), dependency);
		AtomicReference<TaskCommandResult> unlinked = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				unlinked.set(TaskCommandGateway.execute(fixture.sheet(), unlink, this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.CHANGED, unlinked.get().status());
		assertTrue(successor.getPredecessorList().isEmpty(), "stable endpoint keys must remove the selected dependency");
		assertEquals(1, finalTask.getPredecessorList().size(), "targeted unlink must leave the other batch dependency intact");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertEquals(1, successor.getPredecessorList().size(), "Undo must restore the specifically unlinked dependency");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertTrue(successor.getPredecessorList().isEmpty(), "Redo must remove the specifically unlinked dependency");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());

		TaskDependencyIntent unlinkAll = new TaskDependencyIntent(TaskDependencyIntent.Operation.UNLINK, rows,
			currentProjection.topologyRevision(), null);
		AtomicReference<TaskCommandResult> allUnlinked = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				allUnlinked.set(TaskCommandGateway.execute(fixture.sheet(), unlinkAll, this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.CHANGED, allUnlinked.get().status());
		assertTrue(successor.getPredecessorList().isEmpty());
		assertTrue(finalTask.getPredecessorList().isEmpty());
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertEquals(1, successor.getPredecessorList().size(), "one Undo must restore every removed link");
		assertEquals(1, finalTask.getPredecessorList().size(), "one Undo must restore every removed link");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertTrue(successor.getPredecessorList().isEmpty());
		assertTrue(finalTask.getPredecessorList().isEmpty());
	}

	@Test
	void viewCacheDependencyCreationUsesTheStableTaskCommandGateway() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = fixture.project().getTaskList().stream()
			.filter(task -> "Successor".equals(task.getName())).map(NormalTask.class::cast).findFirst().orElseThrow();
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		var predecessorNode = projection.nodeAt(projection.rowForKey(taskRowFor(projection, fixture.task())));
		var successorNode = projection.nodeAt(projection.rowForKey(taskRowFor(projection, successor)));
		assertTrue(successor.getPredecessorList().isEmpty());

		SwingUtilities.invokeAndWait(() -> {
			try {
				fixture.cache().createDependency(predecessorNode, successorNode);
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});

		assertEquals(1, successor.getPredecessorList().size(),
			"Gantt/Network cache route must share the canonical dependency mutation");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertTrue(successor.getPredecessorList().isEmpty());
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertEquals(1, successor.getPredecessorList().size());
	}

	@Test
	void structuralTaskPasteUsesStableAnchorAndOneUndoAcrossSaveReload() throws Exception {
		Fixture fixture = createFixture();
		DataFactoryUndoController sourceUndo = new DataFactoryUndoController();
		Project sourceProject = Project.createProject(ResourcePool.createRourcePool("task-paste-source", sourceUndo), sourceUndo);
		sourceProject.initialize(false, false);
		NormalTask sourceTask = sourceProject.createScriptedTask();
		sourceTask.setName("Pasted");
		sourceProject.connectTask(sourceTask);
		sourceProject.getTaskOutlines().addToAll(sourceTask, null);
		List<Node> copiedRoots = sourceProject.getTaskModel().copy(
			List.of(sourceProject.getTaskModel().search(sourceTask)), NodeModel.SILENT);
		fixture.sheet().selectRowAndAllColumns(0);
		int taskCountBefore = fixture.project().getTaskList().size();
		ByteArrayOutputStream baseline = new ByteArrayOutputStream();
		MpoFileImporter serializer = new MpoFileImporter();
		assertTrue(serializer.saveProject(fixture.project(), baseline));
		int persistedTaskCountBefore = serializer.loadProject(new ByteArrayInputStream(baseline.toByteArray())).getTaskList().size();
		List<Long> existingTaskIds = fixture.project().getTaskList().stream().map(Task::getUniqueId).toList();
		boolean[] pasted = new boolean[1];

		SwingUtilities.invokeAndWait(() -> pasted[0] = fixture.sheet().pasteNodesFromClipboard(copiedRoots));
		assertTrue(pasted[0]);
		assertEquals(taskCountBefore + 1, fixture.project().getTaskList().size());
		assertTrue(fixture.project().getTaskList().stream().anyMatch(task -> "Pasted".equals(task.getName())));
		Task pastedTask = fixture.project().getTaskList().stream().filter(task -> "Pasted".equals(task.getName())).findFirst().orElseThrow();
		assertTrue(existingTaskIds.stream().noneMatch(id -> id == pastedTask.getUniqueId()),
			"pasted task identity must not collide with existing task identities");
		assertTrue(fixture.project().getUndoController().canUndo());

		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertEquals(taskCountBefore, fixture.project().getTaskList().size());
		assertNull(fixture.project().getTaskModel().search(copiedRoots.getFirst().getImpl()));
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertEquals(taskCountBefore + 1, fixture.project().getTaskList().size());

		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		assertTrue(serializer.saveProject(fixture.project(), saved), "pasted task batch must serialize successfully");
		Project reopened = serializer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertEquals(persistedTaskCountBefore + 1, reopened.getTaskList().size(),
			"paste must add one persisted task even when the fixture contains duplicate legacy entries");
		assertTrue(reopened.getTaskList().stream().anyMatch(task -> "Pasted".equals(task.getName())));
	}

	@Test
	void taskPasteGatewayReturnsCommandAndStableSelectedAndAffectedIds() throws Exception {
		Fixture fixture = createFixture();
		DataFactoryUndoController sourceUndo = new DataFactoryUndoController();
		Project sourceProject = Project.createProject(ResourcePool.createRourcePool("task-paste-metadata", sourceUndo), sourceUndo);
		sourceProject.initialize(false, false);
		NormalTask sourceTask = sourceProject.createScriptedTask();
		sourceTask.setName("Metadata pasted");
		sourceProject.connectTask(sourceTask);
		sourceProject.getTaskOutlines().addToAll(sourceTask, null);
		List<Node> copiedRoots = sourceProject.getTaskModel().copy(
			List.of(sourceProject.getTaskModel().search(sourceTask)), NodeModel.SILENT);
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		ProjectionRowKey.TaskRow selected = taskRowFor(projection, fixture.task());
		fixture.sheet().restoreTaskRowSelection(List.of(fixture.project().getTaskModel().search(fixture.task())));

		TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), new TaskPasteIntent(copiedRoots,
			List.of(selected), projection.topologyRevision(), TaskPasteIntent.PASTE_INSERT));

		assertEquals(TaskCommandResult.Status.CHANGED, result.status());
		assertEquals(TaskPasteIntent.PASTE_INSERT, result.commandId());
		assertEquals(List.of(fixture.task().getUniqueId()), result.selectedTaskIds());
		Task pasted = fixture.project().getTaskList().stream()
			.filter(task -> "Metadata pasted".equals(task.getName())).findFirst().orElseThrow();
		assertEquals(List.of(pasted.getUniqueId()), result.affectedTaskIds());
	}

	@Test
	void spreadsheetModelRoutesTaskFieldInputThroughStableIntent() throws Exception {
		Fixture fixture = createFixture();
		List<TaskCommandResult> publishedOutcomes = new java.util.ArrayList<>();
		List<List<Long>> publishedSelectionSnapshots = new java.util.ArrayList<>();
		List<Long> selectedBeforeEdit = List.of(fixture.task().getUniqueId());
		fixture.model().setTaskFieldEditOutcomeHandler(new SpreadSheetModel.TaskFieldEditOutcomeHandler() {
			private int captureCount;

			@Override
			public SpreadSheetModel.TaskFieldEditOutcomeContext capture() {
				assertEquals(captureCount++ == 0 ? "Before" : "After", fixture.task().getName(),
					"field outcome selection must be captured before gateway mutation");
				return new SpreadSheetModel.TaskFieldEditOutcomeContext(selectedBeforeEdit);
			}

			@Override
			public void publish(TaskCommandResult result, Task task,
					SpreadSheetModel.TaskFieldEditOutcomeContext context) {
				assertEquals(fixture.task(), task, "field outcome must retain the edited task identity");
				publishedSelectionSnapshots.add(context.selectedTaskIds());
				publishedOutcomes.add(result);
			}
		});
		var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		int row = projection.rowForKey(new com.microproject.ui.view.model.cache.ProjectionRowKey.TaskRow(
			fixture.taskKey(), 0));
		int nameColumn = -1;
		for (int column = 1; column < fixture.model().getColumnCount(); column++) {
			if ("Field.name".equals(fixture.model().getFieldInColumn(column).getId())) {
				nameColumn = column;
				break;
			}
		}
		if (row < 0 || nameColumn < 0)
			throw new AssertionError("task projection or name field is missing");
		int committedRow = row;
		int committedColumn = nameColumn;

		SwingUtilities.invokeAndWait(() -> fixture.model().setValueAt("After", committedRow, committedColumn));
		SwingUtilities.invokeAndWait(() -> fixture.model().setValueAt("After", committedRow, committedColumn));

		assertEquals("After", fixture.task().getName());
		assertEquals(List.of(TaskCommandResult.Status.CHANGED, TaskCommandResult.Status.NO_CHANGE),
			publishedOutcomes.stream().map(TaskCommandResult::status).toList(),
			"the shared UI outcome hook must publish both a mutation and a no-op from the gateway");
		assertEquals(List.of(selectedBeforeEdit, selectedBeforeEdit), publishedSelectionSnapshots,
			"field edit outcomes must retain the immutable selection snapshot captured before gateway execution");
		assertTrue(fixture.project().getUndoController().canUndo(), "task field command must preserve the canonical Undo edit");
		ByteArrayOutputStream saved = new ByteArrayOutputStream();
		MpoFileImporter serializer = new MpoFileImporter();
		assertTrue(serializer.saveProject(fixture.project(), saved), "edited task must serialize successfully");
		Project reopened = serializer.loadProject(new ByteArrayInputStream(saved.toByteArray()));
		assertTrue(reopened.getTaskList().stream().map(Task::getName).anyMatch("After"::equals),
			"task field intent value must survive native project serialization");
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertEquals("Before", fixture.task().getName(), "one Undo must restore the pre-edit task value");
	}

	@Test
	void recordedWorkRejectionLeavesBothTaskSheetRoutesUnchanged() throws Exception {
		var fixture = createDependencyFixture();
		var project = fixture.project();
		var task = fixture.task();
		long hour = 3_600_000L;
		var names = FieldDictionary.getInstance().getFieldFromId("Field.resourceNames");
		SwingUtilities.invokeAndWait(() -> {
			long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			project.setStart(start);
			project.setStartConstraint(start);
			task.getCurrentSchedule().setStart(start);
			task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
			task.setEffortDriven(true);
			task.setDuration(Duration.setAsDays(80 * hour));
			task.setWork(80 * hour);
			project.recalculate();
			task.setActualWork(8 * hour, null);
			project.recalculate();
			var service = new CriticalChainService();
			service.settings(project).setEnabled(true);
			service.settings(project).setLevelAssignments(false);
			service.apply(project, List.of());
			project.getUndoController().clear();
			task.setDirty(false);
			project.setGroupDirty(false);
			var node = project.getTaskModel().search(task);
			var model = fixture.model();
			var value = names.getValue(node, fixture.cache().getWalkersModel(), model.getFieldContext());
			var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
			var intent = new TaskFieldEditIntent(fixture.taskKey(), 0, projection.topologyRevision(),
				names, value, "New[33%]");
			var pending = service.prepareAnalysis(project);
			assertNotNull(pending);
			long before = project.getMutationState().revision();
			assertThrows(FieldParseException.class, () -> TaskCommandGateway.execute(model, intent, this));
			assertThrows(FieldParseException.class, () ->
				TaskCommandGateway.executeOnResolvedTask(model, node, names, "New[33%]", this));
			var options = com.microproject.options.GeneralOption.getInstance();
			boolean autoAdd = options.isAutomaticallyAddNewResourcesAndTasks();
			try {
				options.setAutomaticallyAddNewResourcesAndTasks(false);
				var blocked = new TaskFieldEditIntent(fixture.taskKey(), 0, projection.topologyRevision(),
					names, value, "New[50%]");
				assertThrows(FieldParseException.class, () -> TaskCommandGateway.execute(model, blocked, this));
				assertThrows(FieldParseException.class, () ->
					TaskCommandGateway.executeOnResolvedTask(model, node, names, "New[50%]", this));
				var initials = FieldDictionary.getInstance().getFieldFromId("Field.resourceInitials");
				assertThrows(FieldParseException.class, () ->
					TaskCommandGateway.executeOnResolvedTask(model, node, initials, "NN", this));
			} finally {
				options.setAutomaticallyAddNewResourcesAndTasks(autoAdd);
			}
			// A valid first row must not create a resource when a later row is rejected.
			var sheet = fixture.sheet();
			var resolver = SheetCellResolver.of(sheet);
			int column = sheet.convertColumnIndexToView(model.getModelColumnForField(names));
			int row = sheet.convertRowIndexToView(model.findGraphicNodeRow(fixture.cache().getGraphicNode(node)));
			assertTrue(resolver.isEditable(resolver.resolve(row + 1, column)));
			assertTrue(resolver.isEditable(resolver.resolve(row, column)));
			assertFalse(PasteValuesCommand.pasteIntoSelection(resolver, pass -> {
				throw new AssertionError("invalid paste must stop before the first write");
			}, new String[][] { { "New[50%]" }, { "New[33%]" } }, new int[] { row + 1, row }, new int[] { column }));
			assertEquals(before, project.getMutationState().revision());
			assertNotNull(service.finishAnalysis(pending, pending.work().compute()));
			assertFalse(project.getUndoController().canUndo());
			assertFalse(project.isGroupDirty());
			assertFalse(task.isDirty());
			assertEquals("", task.getResourceNames());
			assertEquals(80 * hour, task.getWork(null));
			assertEquals(8 * hour, task.getActualWork(null));
			assertEquals(72 * hour, task.getRemainingWork(null));
			assertTrue(project.getResourcePool().getResourceList().isEmpty());
		});
	}

	@Test
	void rejectedPasteCannotChangeTheFirstRowsCalendarChoice() throws Exception {
		var fixture = createDependencyFixture();
		var project = fixture.project();
		var first = fixture.task();
		var second = (NormalTask) project.getTasks().stream()
			.filter(task -> "Successor".equals(task.getName())).findFirst().orElseThrow();
		SwingUtilities.invokeAndWait(() -> {
			long hour = 3_600_000L;
			long start = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			project.setStart(start);
			project.setStartConstraint(start);
			var taskCalendar = WorkingCalendar.getStandardBasedInstance();
			var resourceCalendar = WorkingCalendar.getStandardBasedInstance();
			for (int day = java.util.Calendar.MONDAY; day <= java.util.Calendar.WEDNESDAY; day++)
				resourceCalendar.setWeekDay(day - 1, new WorkDay());
			for (int day = java.util.Calendar.THURSDAY; day <= java.util.Calendar.FRIDAY; day++)
				taskCalendar.setWeekDay(day - 1, new WorkDay());
			var pool = project.getResourcePool();
			var resource = pool.createScriptedResource();
			resource.setName("R");
			resource.setWorkCalendar(resourceCalendar);
			first.setWorkCalendar(taskCalendar);
			for (var task : List.of(first, second)) {
				task.getCurrentSchedule().setStart(start);
				task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
				task.setEffortDriven(true);
				task.setDuration(Duration.setAsDays(80 * hour));
				task.setWork(80 * hour);
				project.recalculate();
				task.setActualWork(8 * hour, null);
				project.recalculate();
			}
			project.getUndoController().clear();
			first.setDirty(false);
			second.setDirty(false);
			project.setGroupDirty(false);
			var original = first.getAssignments().getFirst();
			var other = second.getAssignments().getFirst();
			var model = fixture.model();
			var sheet = fixture.sheet();
			var resolver = SheetCellResolver.of(sheet);
			var names = FieldDictionary.getInstance().getFieldFromId("Field.resourceNames");
			int column = sheet.convertColumnIndexToView(model.getModelColumnForField(names));
			int row = sheet.convertRowIndexToView(model.findGraphicNodeRow(
				fixture.cache().getGraphicNode(project.getTaskModel().search(first))));
			assertEquals(row + 1, sheet.convertRowIndexToView(model.findGraphicNodeRow(
				fixture.cache().getGraphicNode(project.getTaskModel().search(second)))));
			assertTrue(resolver.isEditable(resolver.resolve(row, column)));
			assertTrue(resolver.isEditable(resolver.resolve(row + 1, column)));
			assertFalse(first.isIgnoreResourceCalendar());
			long stop = first.getStop();
			long end = first.getEnd();
			long before = project.getMutationState().revision();
			long poolBefore = pool.getCoordinationRevision();
			assertFalse(PasteValuesCommand.pasteIntoSelection(resolver, pass -> {
				throw new AssertionError("invalid paste must stop before the first write");
			}, new String[][] { { "R[50%]" }, { "New[33%]" } }, new int[] { row, row + 1 }, new int[] { column }));
			assertFalse(first.isIgnoreResourceCalendar());
			assertEquals(before, project.getMutationState().revision());
			assertEquals(poolBefore, pool.getCoordinationRevision());
			assertSame(original, first.getAssignments().getFirst());
			assertSame(other, second.getAssignments().getFirst());
			assertEquals(1, pool.getResourceList().size());
			assertEquals(0, resource.getAssignments().size());
			assertFalse(project.getUndoController().canUndo());
			assertFalse(project.isGroupDirty());
			assertEquals(stop, first.getStop());
			assertEquals(end, first.getEnd());
			for (var task : List.of(first, second)) {
				assertFalse(task.isDirty());
				assertEquals("", task.getResourceNames());
				assertEquals(80 * hour, task.getWork(null));
				assertEquals(8 * hour, task.getActualWork(null));
				assertEquals(72 * hour, task.getRemainingWork(null));
			}
		});
	}

	@Test
	void readOnlyAfterCaptureBlocksBothTaskFieldRoutesWithoutPublishing() throws Exception {
		Fixture f = createFixture();
		var projection = f.cache().getVisibleNodes().getProjectionIndex();
		var field = FieldDictionary.getInstance().getFieldFromId("Field.name");
		var intent = new TaskFieldEditIntent(f.taskKey(), 0, projection.topologyRevision(), field, "Before", "After");
		var node = f.cache().getModel().search(f.task());
		var run = new java.util.concurrent.FutureTask<Void>(() -> {
			f.project().setReadOnly(true);
			var undo = f.project().getUndoController();
			var before = undo.getUndoPresentationName();
			var revision = f.project().getMutationState().revision();
			boolean dirty = f.project().isDirty();
			var notifications = new AtomicInteger();
			ObjectEvent.Listener listener = event -> notifications.incrementAndGet();
			f.project().addObjectListener(listener);
			try {
				assertEquals(TaskCommandResult.Status.NO_CHANGE,
					TaskCommandGateway.executeOnResolvedTask(f.model(), node, field, "Before", this).status());
				assertEquals(TaskCommandResult.Status.NO_CHANGE,
					TaskCommandGateway.execute(f.model(), new TaskFieldEditIntent(f.taskKey(), 0,
						projection.topologyRevision(), field, "Before", "Before"), this).status());
				assertEquals(TaskCommandResult.Status.STALE_VALUE,
					TaskCommandGateway.execute(f.model(), new TaskFieldEditIntent(f.taskKey(), 0,
						projection.topologyRevision(), field, "Outdated", "After"), this).status());
				var stableKeyRejection = TaskCommandGateway.execute(f.model(), intent, this);
				assertEquals(TaskCommandResult.Status.REJECTED, stableKeyRejection.status());
				assertEquals("document-read-only", stableKeyRejection.reason());
				var resolvedRejection = TaskCommandGateway.executeOnResolvedTask(f.model(), node, field, "After", this);
				assertEquals(TaskCommandResult.Status.REJECTED, resolvedRejection.status());
				assertEquals("document-read-only", resolvedRejection.reason());
			} finally {
				f.project().removeObjectListener(listener);
			}
			assertEquals(0, notifications.get());
			assertEquals("Before", f.task().getName());
			assertEquals(revision, f.project().getMutationState().revision());
			assertEquals(before, undo.getUndoPresentationName());
			assertEquals(dirty, f.project().isDirty());

			f.project().setReadOnly(false);
			assertEquals(TaskCommandResult.Status.CHANGED,
				TaskCommandGateway.executeOnResolvedTask(f.model(), node, field, "After", this).status());
			assertEquals("After", f.task().getName());
			assertEquals(revision + 1, f.project().getMutationState().revision());
			return null;
		});
		SwingUtilities.invokeAndWait(run);
		run.get();
	}

	@Test
	void stableKeyEditUpdatesTheIntendedTaskAndNoOpDoesNotCreateAnotherMutation() throws Exception {
		Fixture fixture = createFixture();
		long revisionBefore = fixture.project().getMutationState().revision();
		var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		TaskFieldEditIntent intent = new TaskFieldEditIntent(fixture.taskKey(), 0,
			projection.topologyRevision(), FieldDictionary.getInstance().getFieldFromId("Field.name"),
			"Before", "After");

		AtomicReference<TaskCommandResult> changed = new AtomicReference<>();
		AtomicReference<TaskCommandResult> unchanged = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				changed.set(TaskCommandGateway.execute(fixture.model(), intent, this));
				unchanged.set(TaskCommandGateway.execute(fixture.model(),
					new TaskFieldEditIntent(fixture.taskKey(), 0, projection.topologyRevision(), intent.field(), "After", "After"), this));
			} catch (Exception failure) {
				throw new RuntimeException(failure);
			}
		});

		assertEquals(TaskCommandResult.Status.CHANGED, changed.get().status());
		assertEquals(TaskCommandResult.Status.NO_CHANGE, unchanged.get().status());
		assertEquals(revisionBefore + 1, fixture.project().getMutationState().revision(),
			"the changed edit advances one revision and the subsequent no-op does not");
		assertEquals("After", fixture.task().getName());
		var history = fixture.project().getWorkBoardData().history();
		assertEquals(1, history.size(), "one real field edit, not the no-op");
		assertEquals(fixture.task().getUniqueId(), history.getFirst().taskId());
		assertEquals("Before", history.getFirst().before());
		assertEquals("After", history.getFirst().after());
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		assertEquals(revisionBefore + 2, fixture.project().getMutationState().revision(),
			"Undo must publish one outer revision even when the edit emits nested events");
		assertEquals("Before", fixture.task().getName(), "no-op must not add a second Undo edit");
		assertEquals(history, fixture.project().getWorkBoardData().history());
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().redo());
		assertEquals(revisionBefore + 3, fixture.project().getMutationState().revision(),
			"Redo must publish one outer revision even when the edit emits nested events");
		assertEquals("After", fixture.task().getName());
		assertEquals(history, fixture.project().getWorkBoardData().history());
	}

	@Test
	void scheduleApplyFailureRestoresProgressUndoAndObserversBeforeReleasingProjectBarrier() throws Exception {
		Fixture fixture = createFixture();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		fixture.task().setDuration(8L * day);
		ResourceImpl resource = fixture.project().getResourcePool().newResourceInstance();
		resource.setName("Schedule atomicity resource");
		AssignmentService.getInstance().newAssignment(fixture.task(), resource, 1.0d, 0L, this);
		Assignment assignment = (Assignment) fixture.task().getAssignments().iterator().next();
		SwingUtilities.invokeAndWait(() -> fixture.cache().update());

		var nameField = FieldDictionary.getInstance().getFieldFromId("Field.name");
		RevisionedProjectionIndex seedProjection = fixture.cache().getVisibleNodes().getProjectionIndex();
		AtomicReference<TaskCommandResult> seedEdit = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				seedEdit.set(TaskCommandGateway.execute(fixture.model(), new TaskFieldEditIntent(fixture.taskKey(), 0,
					seedProjection.topologyRevision(), nameField, "Before", "Undo/Redo seed"), this));
			} catch (com.microproject.field.FieldParseException failure) {
				throw new RuntimeException(failure);
			}
		});
		assertEquals(TaskCommandResult.Status.CHANGED, seedEdit.get().status());
		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		SwingUtilities.invokeAndWait(() -> fixture.cache().update());
		assertTrue(fixture.project().getUndoController().canUndo());
		assertTrue(fixture.project().getUndoController().canRedo(), "the failure must preserve a pre-existing Redo state");

		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		Schedule schedule = (Schedule) fixture.task();
		ProjectionRowKey.TaskRow row = taskRowFor(projection, fixture.task());
		long completedThrough = fixture.task().getEffectiveWorkCalendar().add(schedule.getStart(), 4L * day, false);
		long[] scheduleBefore = scheduleState(fixture.task());
		List<Long> calculatedBefore = calculatedScheduleState(fixture.task());
		int schedulerGeneration = fixture.project().getSchedulingAlgorithm().getCalculationStateCount();
		double progressBefore = fixture.task().getPercentComplete();
		long[] assignmentBefore = { assignment.getCompletedThrough(), assignment.getActualStart() };
		double assignmentProgressBefore = assignment.getPercentComplete();
		TaskScheduleEditIntent intent = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			TaskScheduleEditIntent.Operation.PROGRESS, schedule.getStart(), schedule.getEnd(),
			schedule.getCompletedThrough(), schedule.getStart(), schedule.getEnd(), fixture.task().getConstraintType(),
			fixture.task().getConstraintDate(), schedule.getStart(), schedule.getEnd(), completedThrough);
		long revisionBefore = fixture.project().getMutationState().revision();
		List<String> undoNamesBefore = undoNames(fixture.project());
		boolean canUndoBefore = fixture.project().getUndoController().canUndo();
		boolean canRedoBefore = fixture.project().getUndoController().canRedo();
		String undoNameBefore = fixture.project().getUndoController().getUndoName();
		String redoNameBefore = fixture.project().getUndoController().getRedoName();
		int pendingEventsBefore = fixture.project().pendingEventCount();
		AtomicInteger publishedObjects = new AtomicInteger();
		AtomicInteger publishedSchedules = new AtomicInteger();
		AtomicReference<Boolean> mutationChanged = new AtomicReference<>(false);
		ObjectEvent.Listener objectListener = event -> publishedObjects.incrementAndGet();
		ScheduleEventListener scheduleListener = event -> publishedSchedules.incrementAndGet();
		fixture.project().addObjectListener(objectListener);
		fixture.project().addScheduleListener(scheduleListener);
		try {
			assertThrows(IllegalStateException.class, () -> TaskCommandGateway.executeScheduleEdit(fixture.cache(), intent,
				fixture.sheet(), () -> {
					mutationChanged.set(ScheduleService.getInstance().setCompleted(this, schedule, completedThrough,
						fixture.project().getUndoController().getEditSupport()));
					throw new IllegalStateException("injected after progress mutation");
				}));
			assertTrue(mutationChanged.get(), "the injected exception must follow a real progress mutation");
			assertArrayEquals(scheduleBefore, scheduleState(fixture.task()), "schedule rollback must restore task dates and completion");
			assertEquals(calculatedBefore, calculatedScheduleState(fixture.task()));
			assertEquals(schedulerGeneration, fixture.project().getSchedulingAlgorithm().getCalculationStateCount());
			assertEquals(progressBefore, fixture.task().getPercentComplete(), 0.00001d,
				"schedule rollback must restore task progress");
			assertArrayEquals(assignmentBefore, new long[] { assignment.getCompletedThrough(), assignment.getActualStart() },
				"schedule rollback must restore assignment completion dates");
			assertEquals(assignmentProgressBefore, assignment.getPercentComplete(), 0.00001d,
				"schedule rollback must restore assignment progress");
			assertEquals(undoNamesBefore, undoNames(fixture.project()), "failed schedule edits must not append Undo history");
			assertEquals(canUndoBefore, fixture.project().getUndoController().canUndo());
			assertEquals(canRedoBefore, fixture.project().getUndoController().canRedo());
			assertEquals(undoNameBefore, fixture.project().getUndoController().getUndoName());
			assertEquals(redoNameBefore, fixture.project().getUndoController().getRedoName());
			assertEquals(revisionBefore, fixture.project().getMutationState().revision(), "failed schedule edits must not publish a revision");
			assertEquals(pendingEventsBefore, fixture.project().pendingEventCount(), "failed schedule edits must clear their deferred events");
			assertEquals(0, publishedObjects.get(), "failed schedule edits must not notify object observers");
			assertEquals(0, publishedSchedules.get(), "failed schedule edits must not notify schedule observers");
			CountDownLatch barrierAvailable = new CountDownLatch(1);
			Thread writer = new Thread(() -> {
				try (var _ = fixture.project().getMutationState().begin()) { barrierAvailable.countDown(); }
			}, "gateway-failed-schedule-barrier-check");
			writer.setDaemon(true);
			writer.start();
			assertTrue(barrierAvailable.await(2, TimeUnit.SECONDS), "failed schedule edit must release the project barrier");
			writer.join(2_000);
			assertFalse(writer.isAlive(), "barrier probe must complete");
		} finally {
			fixture.project().removeObjectListener(objectListener);
			fixture.project().removeScheduleListener(scheduleListener);
		}
	}

	/** A failure after the real inner service succeeds must also restore the outer gateway's engine state. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = { "RESIZE_END", "SPLIT" })
	void gatewayFailureAfterRealLinkedScheduleMutationRestoresAllCalculatedState(String operationName) throws Exception {
		Fixture fixture = createDependencyFixture();
		Project project = fixture.project();
		NormalTask first = fixture.task();
		NormalTask second = project.getTaskList().stream().filter(task -> "Successor".equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
		NormalTask unrelated = project.getTaskList().stream().filter(task -> "Final task".equals(task.getName()))
			.map(NormalTask.class::cast).findFirst().orElseThrow();
		long monday = java.time.Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
		long wednesday = java.time.Instant.parse("2026-06-10T17:00:00Z").toEpochMilli();
		long thursday = java.time.Instant.parse("2026-06-11T08:00:00Z").toEpochMilli();
		long friday = java.time.Instant.parse("2026-06-12T17:00:00Z").toEpochMilli();
		long nextMonday = java.time.Instant.parse("2026-06-15T08:00:00Z").toEpochMilli();
		long splitFrom = java.time.Instant.parse("2026-06-09T08:00:00Z").toEpochMilli();
		long splitTo = java.time.Instant.parse("2026-06-10T08:00:00Z").toEpochMilli();
		long oneDay = 8L * 60L * 60L * 1000L;
		SwingUtilities.invokeAndWait(() -> {
			project.setStart(monday);
			project.setStartConstraint(monday);
			first.setScheduleConstraint(com.microproject.schedule.ConstraintType.Kind.SNET, monday);
			first.setDuration(3 * oneDay);
			second.setDuration(oneDay);
			unrelated.setDuration(oneDay);
		});
		var dependency = com.microproject.model.dependency.DependencyService.getInstance()
			.newDependency(first, second, com.microproject.model.dependency.DependencyType.Kind.FS, 0L, this);
		SwingUtilities.invokeAndWait(() -> {
			project.recalculate();
			project.getUndoController().discardAllEdits();
			project.markSaved();
			fixture.cache().update();
		});
		assertEquals(wednesday, first.getEnd());
		assertEquals(thursday, second.getStart());
		var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		var row = taskRowFor(projection, first);
		TaskScheduleEditIntent.Operation operation = TaskScheduleEditIntent.Operation.valueOf(operationName);
		boolean split = operation == TaskScheduleEditIntent.Operation.SPLIT;
		var intent = new TaskScheduleEditIntent(row, projection.topologyRevision(), operation,
			first.getStart(), first.getEnd(), first.getCompletedThrough(), monday, wednesday,
			first.getConstraintType(), first.getConstraintDate(), split ? splitFrom : monday,
			split ? splitTo : friday, split ? splitTo : 0L);
		List<NormalTask> tasks = List.of(first, second, unrelated);
		tasks.forEach(task -> task.setDirty(false));
		List<List<Long>> before = tasks.stream().map(TaskCommandGatewayTest::calculatedScheduleState).toList();
		int generation = project.getSchedulingAlgorithm().getCalculationStateCount();
		boolean marker = project.getSchedulingAlgorithm().getMarkerStatus();
		long end = project.getEnd();
		long revision = project.getMutationState().revision();
		List<Long> dates = List.of(dependency.getDate(true), dependency.getDate(false));
		var observed = new AtomicInteger();
		var objectEvents = new AtomicInteger();
		ScheduleEventListener scheduleListener = event -> observed.incrementAndGet();
		ObjectEvent.Listener objectListener = event -> objectEvents.incrementAndGet();
		project.addScheduleListener(scheduleListener);
		project.addObjectListener(objectListener);
		AtomicReference<Throwable> injected = new AtomicReference<>();
		long[] actual = new long[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				try {
					TaskCommandGateway.executeScheduleEdit(fixture.cache(), intent, fixture.sheet(), () -> {
						boolean changed = split
							? ScheduleService.getInstance().split(this, first, splitFrom, splitTo,
								project.getUndoController().getEditSupport())
							: ScheduleService.getInstance().setInterval(this, first, monday, friday,
								new ScheduleInterval(monday, wednesday), project.getUndoController().getEditSupport(),
								com.microproject.schedule.IntervalDragRequest.resize(
									com.microproject.schedule.IntervalDragRequest.Operation.RESIZE_END,
									com.microproject.schedule.IntervalIdentity.of(0, 1)));
						assertTrue(changed);
						actual[0] = second.getStart();
						unrelated.getLateStart();
						throw new IllegalStateException("injected after linked schedule mutation");
					});
				} catch (Throwable failure) {
					injected.set(failure);
				}
			});
			assertTrue(injected.get() instanceof IllegalStateException);
			assertEquals("injected after linked schedule mutation", injected.get().getMessage());
			assertEquals(split ? java.time.Instant.parse("2026-06-12T08:00:00Z").toEpochMilli() : nextMonday,
				actual[0], "the failure must follow a real dependency recalculation");
			assertEquals(before, tasks.stream().map(TaskCommandGatewayTest::calculatedScheduleState).toList());
			assertEquals(dates, List.of(dependency.getDate(true), dependency.getDate(false)));
			assertEquals(generation, project.getSchedulingAlgorithm().getCalculationStateCount());
			assertEquals(marker, project.getSchedulingAlgorithm().getMarkerStatus());
			assertEquals(end, project.getEnd());
			assertEquals(revision, project.getMutationState().revision());
			assertFalse(project.getUndoController().canUndo());
			assertTrue(tasks.stream().noneMatch(NormalTask::isDirty));
			assertEquals(0, observed.get());
			assertEquals(0, objectEvents.get());
		} finally {
			project.removeScheduleListener(scheduleListener);
			project.removeObjectListener(objectListener);
		}
	}

	private static List<Long> calculatedScheduleState(Task task) {
		long lateStart = task.getLateStart(); // resolve any deferred late pass before recording the generation
		long lateFinish = task.getLateFinish();
		return List.of(task.getStart(), task.getEnd(), task.getEarlyStart(), task.getEarlyFinish(),
			lateStart, lateFinish, task.getTotalSlack(), task.getFreeSlack(),
			task.isCritical() ? 1L : 0L, (long) task.getCalculationStateCount());
	}

	@Test
	void staleProjectionAndStaleValueAreRejectedWithoutChangingTheTask() throws Exception {
		Fixture fixture = createFixture();
		var projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		var name = FieldDictionary.getInstance().getFieldFromId("Field.name");

		TaskCommandResult staleProjection = TaskCommandGateway.execute(fixture.model(),
			new TaskFieldEditIntent(fixture.taskKey(), 0, projection.topologyRevision() + 1, name, "Before", "Wrong"), this);
		TaskCommandResult staleValue = TaskCommandGateway.execute(fixture.model(),
			new TaskFieldEditIntent(fixture.taskKey(), 0, projection.topologyRevision(), name, "Other", "Wrong"), this);

		assertEquals(TaskCommandResult.Status.STALE_PROJECTION, staleProjection.status());
		assertEquals(TaskCommandResult.Status.STALE_VALUE, staleValue.status());
		assertEquals("Before", fixture.task().getName());
	}

	@Test
	void ganttScheduleIntentRejectsStaleProjectionAndScheduleBeforeInvokingMutation() throws Exception {
		Fixture fixture = createFixture();
		fixture.task().setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		Schedule schedule = (Schedule)fixture.task();
		ProjectionRowKey.TaskRow row = taskRowFor(projection, fixture.task());
		TaskScheduleEditIntent current = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			TaskScheduleEditIntent.Operation.PROGRESS, schedule.getStart(), schedule.getEnd(),
			schedule.getCompletedThrough(), schedule.getStart(), schedule.getEnd(), fixture.task().getConstraintType(),
			fixture.task().getConstraintDate(), schedule.getStart(), schedule.getEnd(),
			schedule.getCompletedThrough() + 1);
		TaskScheduleEditIntent staleProjection = new TaskScheduleEditIntent(row, projection.topologyRevision() + 1,
			current.operation(), current.expectedScheduleStart(), current.expectedScheduleEnd(),
			current.expectedCompletedThrough(), current.expectedIntervalStart(), current.expectedIntervalEnd(),
			current.expectedConstraintType(), current.expectedConstraintDate(), current.requestedStart(),
			current.requestedEnd(), current.requestedValue());
		TaskScheduleEditIntent staleSchedule = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			current.operation(), current.expectedScheduleStart() + 1, current.expectedScheduleEnd(),
			current.expectedCompletedThrough(), current.expectedIntervalStart(), current.expectedIntervalEnd(),
			current.expectedConstraintType(), current.expectedConstraintDate(), current.requestedStart(),
			current.requestedEnd(), current.requestedValue());
		TaskScheduleEditIntent noOp = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			current.operation(), current.expectedScheduleStart(), current.expectedScheduleEnd(),
			current.expectedCompletedThrough(), current.expectedIntervalStart(), current.expectedIntervalEnd(),
			current.expectedConstraintType(), current.expectedConstraintDate(), current.expectedIntervalStart(),
			current.expectedIntervalEnd(), current.expectedCompletedThrough());
		TaskScheduleEditIntent staleSplitInterval = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			TaskScheduleEditIntent.Operation.SPLIT, current.expectedScheduleStart(), current.expectedScheduleEnd(),
			current.expectedCompletedThrough(), Long.MIN_VALUE, Long.MAX_VALUE, current.expectedConstraintType(),
			current.expectedConstraintDate(), Long.MIN_VALUE, Long.MAX_VALUE, 1L);
		long[] splitPointHolder = { Long.MIN_VALUE };
		schedule.consumeIntervals(interval -> {
			long candidate = Math.max(interval.getStart() + (interval.getEnd() - interval.getStart()) / 2L,
				current.expectedCompletedThrough());
			if (splitPointHolder[0] == Long.MIN_VALUE && candidate < interval.getEnd()) splitPointHolder[0] = candidate;
		});
		long splitPoint = splitPointHolder[0];
		assertTrue(splitPoint != Long.MIN_VALUE, "test fixture must expose a current work interval");
		TaskScheduleEditIntent splitPointWithinWork = new TaskScheduleEditIntent(row, projection.topologyRevision(),
			TaskScheduleEditIntent.Operation.SPLIT, current.expectedScheduleStart(), current.expectedScheduleEnd(),
			current.expectedCompletedThrough(), Long.MIN_VALUE, Long.MAX_VALUE, current.expectedConstraintType(),
			current.expectedConstraintDate(), Long.MIN_VALUE, Long.MAX_VALUE, splitPoint);
		AtomicReference<TaskCommandResult> staleProjectionResult = new AtomicReference<>();
		AtomicReference<TaskCommandResult> staleScheduleResult = new AtomicReference<>();
		AtomicReference<TaskCommandResult> noOpResult = new AtomicReference<>();
		AtomicReference<TaskCommandResult> staleSplitResult = new AtomicReference<>();
		AtomicReference<TaskCommandResult> splitPointResult = new AtomicReference<>();
		AtomicReference<Boolean> mutationCalled = new AtomicReference<>(false);
		AtomicReference<Boolean> splitMutationCalled = new AtomicReference<>(false);
		SwingUtilities.invokeAndWait(() -> {
			staleProjectionResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), staleProjection,
				fixture.sheet(), () -> { mutationCalled.set(true); return true; }));
			staleScheduleResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), staleSchedule,
				fixture.sheet(), () -> { mutationCalled.set(true); return true; }));
			noOpResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), noOp,
				fixture.sheet(), () -> { mutationCalled.set(true); return true; }));
			staleSplitResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), staleSplitInterval,
				fixture.sheet(), () -> { mutationCalled.set(true); return true; }));
			splitPointResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), splitPointWithinWork,
				fixture.sheet(), () -> { splitMutationCalled.set(true); return true; }));
		});
		assertEquals(TaskCommandResult.Status.STALE_PROJECTION, staleProjectionResult.get().status());
		assertEquals(TaskCommandResult.Status.STALE_VALUE, staleScheduleResult.get().status());
		assertEquals(TaskCommandResult.Status.NO_CHANGE, noOpResult.get().status());
		assertEquals(TaskCommandResult.Status.STALE_VALUE, staleSplitResult.get().status(),
			"split must reject a point outside the current work interval");
		assertEquals(TaskCommandResult.Status.CHANGED, splitPointResult.get().status(),
			"split must validate its actual point even when the rendered interval is visually expanded");
		assertTrue(splitMutationCalled.get(), "a current split point must reach the shared mutation callback");
		assertFalse(mutationCalled.get(), "a stale gesture must not enter the scheduling mutation");

		AtomicReference<TaskCommandResult> currentResult = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> currentResult.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), current,
			fixture.sheet(), () -> { mutationCalled.set(true); return true; })));
		assertEquals(TaskCommandResult.Status.CHANGED, currentResult.get().status());
		assertTrue(mutationCalled.get(), "a current, validated gesture must reach the single mutation callback");
	}

	@Test
	void ganttScheduleIntentRejectsReadOnlyProjectWithoutMutationOrUndoChange() throws Exception {
		Fixture fixture = createFixture();
		fixture.task().setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		TaskScheduleEditIntent intent = currentProgressIntent(fixture);
		fixture.project().setReadOnly(true);
		boolean canUndoBefore = fixture.project().getUndoController().canUndo();
		String undoNameBefore = fixture.project().getUndoController().getUndoPresentationName();
		long[] scheduleBefore = scheduleState(fixture.task());
		AtomicReference<Boolean> mutationCalled = new AtomicReference<>(false);
		AtomicReference<TaskCommandResult> result = new AtomicReference<>();

		SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), intent,
			fixture.sheet(), () -> { mutationCalled.set(true); return true; })));

		assertEquals(TaskCommandResult.Status.REJECTED, result.get().status());
		assertFalse(mutationCalled.get(), "read-only rejection must happen before the mutation callback");
		assertArrayEquals(scheduleBefore, scheduleState(fixture.task()), "read-only rejection must preserve schedule and constraints");
		assertEquals(canUndoBefore, fixture.project().getUndoController().canUndo());
		assertEquals(undoNameBefore, fixture.project().getUndoController().getUndoPresentationName());
	}

	@Test
	void ganttScheduleIntentRejectsReadOnlyTaskTargetWithoutMutationOrUndoChange() throws Exception {
		Fixture fixture = createFixture();
		fixture.task().setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		fixture.task().setExternal(true);
		TaskScheduleEditIntent intent = currentProgressIntent(fixture);
		String undoNameBefore = fixture.project().getUndoController().getUndoPresentationName();
		long[] scheduleBefore = scheduleState(fixture.task());
		AtomicReference<Boolean> mutationCalled = new AtomicReference<>(false);
		AtomicReference<TaskCommandResult> result = new AtomicReference<>();

		SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), intent,
			fixture.sheet(), () -> { mutationCalled.set(true); return true; })));

		assertEquals(TaskCommandResult.Status.REJECTED, result.get().status());
		assertEquals("task-read-only", result.get().reason());
		assertFalse(mutationCalled.get(), "read-only target rejection must happen before the mutation callback");
		assertArrayEquals(scheduleBefore, scheduleState(fixture.task()), "read-only target must retain its schedule");
		assertEquals(undoNameBefore, fixture.project().getUndoController().getUndoPresentationName());
	}

	@Test
	void ganttScheduleIntentRejectsCollaborationLockWithoutMutationOrUndoChange() throws Exception {
		Fixture fixture = createFixture();
		fixture.task().setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay());
		TaskScheduleEditIntent intent = currentProgressIntent(fixture);
		fixture.project().setCollaborationSession(new RejectingCollaborationSession(fixture.project()));
		boolean canUndoBefore = fixture.project().getUndoController().canUndo();
		String undoNameBefore = fixture.project().getUndoController().getUndoPresentationName();
		long[] scheduleBefore = scheduleState(fixture.task());
		AtomicReference<Boolean> mutationCalled = new AtomicReference<>(false);
		AtomicReference<TaskCommandResult> result = new AtomicReference<>();

		SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.executeScheduleEdit(fixture.cache(), intent,
			fixture.sheet(), () -> { mutationCalled.set(true); return true; })));

		assertEquals(TaskCommandResult.Status.LOCKED, result.get().status());
		assertFalse(mutationCalled.get(), "lock rejection must happen before the mutation callback");
		assertArrayEquals(scheduleBefore, scheduleState(fixture.task()), "lock rejection must preserve schedule and constraints");
		assertEquals(canUndoBefore, fixture.project().getUndoController().canUndo());
		assertEquals(undoNameBefore, fixture.project().getUndoController().getUndoPresentationName());
	}

	/**
	 * Every Gantt schedule operation shares one optimistic contract: a gesture whose
	 * captured projection, schedule values, constraint or work interval changed, and
	 * a gesture that resolves to the already rendered value, must be rejected before
	 * the scheduling mutation runs. Neither outcome may publish a domain revision,
	 * dirty the project or append an Undo entry.
	 */
	@Test
	void everyGanttScheduleOperationRejectsStaleAndNoOpGesturesBeforeMutation() throws Exception {
		Fixture fixture = createFixture();
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		long hour = 60L * 60_000L;
		fixture.task().setDuration(8L * day);
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		ProjectionRowKey.TaskRow row = taskRowFor(projection, fixture.task());
		Schedule schedule = (Schedule) fixture.task();
		ScheduleInterval interval = firstInterval(schedule);
		assertTrue(interval.getStart() < interval.getEnd(), "the fixture must render one non-empty work interval");
		long[] untouched = scheduleState(fixture.task());

		for (TaskScheduleEditIntent.Operation operation : TaskScheduleEditIntent.Operation.values()) {
			Gesture changed = changedGesture(operation, schedule, interval, day, hour);
			Gesture noOp = noOpGesture(operation, schedule, interval, hour);

			List<RejectedGesture> stale = new ArrayList<>();
			stale.add(new RejectedGesture(scheduleIntent(fixture, projection, row, operation, changed,
				ScheduleExpectation.STALE_PROJECTION), TaskCommandResult.Status.STALE_PROJECTION,
				"projection-revision-changed"));
			stale.add(new RejectedGesture(scheduleIntent(fixture, projection, row, operation, changed,
				ScheduleExpectation.STALE_SCHEDULE_START), TaskCommandResult.Status.STALE_VALUE,
				"schedule-value-changed"));
			stale.add(new RejectedGesture(scheduleIntent(fixture, projection, row, operation, changed,
				ScheduleExpectation.STALE_CONSTRAINT), TaskCommandResult.Status.STALE_VALUE,
				"schedule-value-changed"));
			if (operation != TaskScheduleEditIntent.Operation.PROGRESS
					&& operation != TaskScheduleEditIntent.Operation.SPLIT)
				stale.add(new RejectedGesture(scheduleIntent(fixture, projection, row, operation, changed,
					ScheduleExpectation.STALE_INTERVAL), TaskCommandResult.Status.STALE_VALUE,
					"schedule-interval-changed"));

			for (RejectedGesture gesture : stale) {
				AtomicInteger mutationCalls = new AtomicInteger();
				ScheduleEditBaseline baseline = baseline(fixture);
				AtomicReference<TaskCommandResult> result = new AtomicReference<>();
				SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.executeScheduleEdit(
					fixture.cache(), gesture.intent(), fixture.sheet(), () -> {
						mutationCalls.incrementAndGet();
						return true;
					})));
				assertEquals(gesture.expected(), result.get().status(),
					operation + " must report " + gesture.expected() + " for a stale gesture");
				assertEquals(gesture.reason(), result.get().reason(),
					operation + " must reject the gesture through its own stale check");
				assertEquals(0, mutationCalls.get(),
					operation + " must not enter the scheduling mutation for a stale gesture");
				assertScheduleEditHadNoSideEffects(fixture, baseline, operation + " stale gesture");
			}

			AtomicInteger noOpCalls = new AtomicInteger();
			ScheduleEditBaseline noOpBaseline = baseline(fixture);
			AtomicReference<TaskCommandResult> noOpResult = new AtomicReference<>();
			TaskScheduleEditIntent noOpIntent = scheduleIntent(fixture, projection, row, operation, noOp,
				ScheduleExpectation.CURRENT);
			SwingUtilities.invokeAndWait(() -> noOpResult.set(TaskCommandGateway.executeScheduleEdit(
				fixture.cache(), noOpIntent, fixture.sheet(), () -> {
					noOpCalls.incrementAndGet();
					return true;
				})));
			assertEquals(TaskCommandResult.Status.NO_CHANGE, noOpResult.get().status(),
				operation + " must report NO_CHANGE when the gesture resolves to the rendered value");
			assertEquals(0, noOpCalls.get(), operation + " must not enter the scheduling mutation for a no-op gesture");
			assertScheduleEditHadNoSideEffects(fixture, noOpBaseline, operation + " no-op gesture");

			AtomicInteger changedCalls = new AtomicInteger();
			AtomicReference<TaskCommandResult> changedResult = new AtomicReference<>();
			TaskScheduleEditIntent changedIntent = scheduleIntent(fixture, projection, row, operation, changed,
				ScheduleExpectation.CURRENT);
			SwingUtilities.invokeAndWait(() -> changedResult.set(TaskCommandGateway.executeScheduleEdit(
				fixture.cache(), changedIntent, fixture.sheet(), () -> {
					changedCalls.incrementAndGet();
					return true;
				})));
			assertEquals(TaskCommandResult.Status.CHANGED, changedResult.get().status(),
				operation + " must apply a current gesture");
			assertEquals(1, changedCalls.get(),
				operation + " must run exactly one scheduling mutation for one gesture");
			assertArrayEquals(untouched, scheduleState(fixture.task()),
				operation + " must leave the domain mutation to its single command callback");
		}
	}

	private record Gesture(long start, long end, long value) { }

	private record RejectedGesture(TaskScheduleEditIntent intent, TaskCommandResult.Status expected,
			String reason) { }

	private record ScheduleEditBaseline(long[] schedule, boolean dirty, String undoName, boolean canUndo,
			boolean canRedo, long revision, int pendingEvents) { }

	private enum ScheduleExpectation { CURRENT, STALE_PROJECTION, STALE_SCHEDULE_START, STALE_INTERVAL, STALE_CONSTRAINT }

	/** A gesture that would change the schedule, shaped the way the Gantt routes build it. */
	private Gesture changedGesture(TaskScheduleEditIntent.Operation operation, Schedule schedule,
			ScheduleInterval interval, long day, long hour) {
		return switch (operation) {
			case MOVE -> new Gesture(interval.getStart() + day, interval.getEnd() + day, 0L);
			case RESIZE_START -> new Gesture(interval.getStart() + day, interval.getEnd(), 0L);
			case RESIZE_END -> new Gesture(schedule.getStart(), interval.getEnd() + day, 0L);
			case PROGRESS -> new Gesture(schedule.getStart(), schedule.getEnd(),
				schedule.getCompletedThrough() + day);
			case SPLIT -> new Gesture(interval.getStart() + hour, interval.getStart() + 2 * hour,
				interval.getStart() + hour);
		};
	}

	/** A gesture that resolves to the values the view already renders. */
	private Gesture noOpGesture(TaskScheduleEditIntent.Operation operation, Schedule schedule,
			ScheduleInterval interval, long hour) {
		return switch (operation) {
			case MOVE, RESIZE_START -> new Gesture(interval.getStart(), interval.getEnd(), 0L);
			case RESIZE_END -> new Gesture(schedule.getStart(), interval.getEnd(), 0L);
			case PROGRESS -> new Gesture(schedule.getStart(), schedule.getEnd(), schedule.getCompletedThrough());
			// A split without a resume-date drag leaves an empty nonworking gap.
			case SPLIT -> new Gesture(interval.getStart() + hour, interval.getStart() + hour,
				interval.getStart() + hour);
		};
	}

	private TaskScheduleEditIntent scheduleIntent(Fixture fixture, RevisionedProjectionIndex projection,
			ProjectionRowKey.TaskRow row, TaskScheduleEditIntent.Operation operation, Gesture gesture,
			ScheduleExpectation expectation) {
		Schedule schedule = (Schedule) fixture.task();
		ScheduleInterval interval = firstInterval(schedule);
		return new TaskScheduleEditIntent(row,
			projection.topologyRevision() + (expectation == ScheduleExpectation.STALE_PROJECTION ? 1 : 0),
			operation,
			schedule.getStart() + (expectation == ScheduleExpectation.STALE_SCHEDULE_START ? 1 : 0),
			schedule.getEnd(), schedule.getCompletedThrough(),
			interval.getStart() + (expectation == ScheduleExpectation.STALE_INTERVAL ? 1 : 0),
			interval.getEnd(),
			fixture.task().getConstraintType() + (expectation == ScheduleExpectation.STALE_CONSTRAINT ? 1 : 0),
			fixture.task().getConstraintDate(), gesture.start(), gesture.end(), gesture.value());
	}

	private ScheduleInterval firstInterval(Schedule schedule) {
		ScheduleInterval[] found = { null };
		schedule.consumeIntervals(interval -> {
			if (found[0] == null) found[0] = interval;
		});
		assertNotNull(found[0], "the fixture task must expose a work interval");
		return found[0];
	}

	private ScheduleEditBaseline baseline(Fixture fixture) {
		return new ScheduleEditBaseline(scheduleState(fixture.task()), fixture.project().isDirty(),
			fixture.project().getUndoController().getUndoPresentationName(),
			fixture.project().getUndoController().canUndo(), fixture.project().getUndoController().canRedo(),
			fixture.project().getMutationState().revision(), fixture.project().pendingEventCount());
	}

	private void assertScheduleEditHadNoSideEffects(Fixture fixture, ScheduleEditBaseline baseline, String gesture) {
		assertArrayEquals(baseline.schedule(), scheduleState(fixture.task()),
			gesture + " must preserve the schedule and constraint");
		assertEquals(baseline.dirty(), fixture.project().isDirty(), gesture + " must not change the project dirty state");
		assertEquals(baseline.undoName(), fixture.project().getUndoController().getUndoPresentationName(),
			gesture + " must not append Undo history");
		assertEquals(baseline.canUndo(), fixture.project().getUndoController().canUndo(),
			gesture + " must not change Undo availability");
		assertEquals(baseline.canRedo(), fixture.project().getUndoController().canRedo(),
			gesture + " must not change Redo availability");
		assertEquals(baseline.revision(), fixture.project().getMutationState().revision(),
			gesture + " must not publish a domain revision");
		assertEquals(baseline.pendingEvents(), fixture.project().pendingEventCount(),
			gesture + " must not leave deferred events pending");
	}

	private TaskScheduleEditIntent currentProgressIntent(Fixture fixture) {
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		Schedule schedule = (Schedule) fixture.task();
		return new TaskScheduleEditIntent(taskRowFor(projection, fixture.task()), projection.topologyRevision(),
			TaskScheduleEditIntent.Operation.PROGRESS, schedule.getStart(), schedule.getEnd(),
			schedule.getCompletedThrough(), schedule.getStart(), schedule.getEnd(), fixture.task().getConstraintType(),
			fixture.task().getConstraintDate(), schedule.getStart(), schedule.getEnd(), schedule.getCompletedThrough() + 1);
	}

	private long[] scheduleState(Task task) {
		Schedule schedule = (Schedule) task;
		return new long[] { schedule.getStart(), schedule.getEnd(), schedule.getCompletedThrough(),
			task.getActualStart(), task.getConstraintType(), task.getConstraintDate() };
	}

	private List<String> undoNames(Project project) {
		List<String> editNames = project.getUndoController().getEditNames();
		return editNames == null ? List.of() : List.copyOf(editNames);
	}

	private static final class RejectingCollaborationSession extends CollaborationSession {
		private int attempts;
		private RejectingCollaborationSession(Project project) {
			super(project, new java.io.File(System.getProperty("java.io.tmpdir"),
				"microproject-schedule-lock-test.mpo").getAbsolutePath(), "test-user");
		}

		@Override
		public Task tryAcquireTasks(Iterable<Task> tasks) {
			attempts++;
			return tasks.iterator().next();
		}

		@Override
		public String describeLockOwner(Task task) {
			return "test-user";
		}
	}

	private static final class RejectingSpecificTaskSession extends CollaborationSession {
		private final Task lockedTask;
		private RejectingSpecificTaskSession(Project project, Task lockedTask) {
			super(project, new java.io.File(System.getProperty("java.io.tmpdir"),
				"microproject-specific-task-lock-test.mpo").getAbsolutePath(), "test-user");
			this.lockedTask = lockedTask;
		}
		@Override
		public Task tryAcquireTasks(Iterable<Task> tasks) {
			for (Task task : tasks) if (task == lockedTask) return task;
			return null;
		}
		@Override
		public String describeLockOwner(Task task) { return "test-user"; }
	}

	@Test
	void keyThatDoesNotBelongToTheCurrentProjectionIsPruned() throws Exception {
		Fixture fixture = createFixture();
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		TaskCommandResult result = TaskCommandGateway.execute(fixture.model(),
			new TaskFieldEditIntent(new ProjectTaskKey(fixture.project(), fixture.project().getUniqueId(), fixture.task().getUniqueId() + 1000),
				0, projection.topologyRevision(), FieldDictionary.getInstance().getFieldFromId("Field.name"), "Before", "Wrong"), this);

		assertEquals(TaskCommandResult.Status.MISSING_TASK, result.status());
		assertEquals("Before", fixture.task().getName());
	}

	@Test
	void failedHierarchyCommandLeavesRevisionUndoHistoryAndOutlineUnchanged() throws Exception {
		Fixture fixture = createDependencyFixture();
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		NormalTask successor = fixture.project().getTaskList().stream()
			.filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Successor".equals(task.getName())).findFirst().orElseThrow();
		ProjectionRowKey.TaskRow row = taskRowFor(projection, successor);
		TaskHierarchyEditIntent intent = new TaskHierarchyEditIntent(TaskHierarchyEditIntent.Operation.INDENT,
			List.of(row), projection.topologyRevision(), null, false, 0);
		Node root = (Node) fixture.cache().getModel().getHierarchy().getRoot();
		assertTrue(TaskCommandGateway.canExecute(fixture.sheet(), intent),
			"the fixture must allow the move this test injects a failure into");
		long revisionBefore = fixture.project().getMutationState().revision();
		List<String> undoBefore = fixture.project().getUndoController().getEditNames();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		HierarchyListener failing = new HierarchyListener() {
			public void nodesChanged(HierarchyEvent e) {
				throw new IllegalStateException("injected hierarchy failure");
			}

			public void nodesInserted(HierarchyEvent e) { }

			public void nodesRemoved(HierarchyEvent e) { }

			public void structureChanged(HierarchyEvent e) { }
		};
		fixture.project().getTaskModel().getHierarchy().addHierarchyListener(failing);
		try {
			SwingUtilities.invokeAndWait(() -> {
				try {
					TaskCommandGateway.execute(fixture.sheet(), intent);
				} catch (RuntimeException | Error thrown) {
					failure.set(thrown);
				}
			});
		} finally {
			fixture.project().getTaskModel().getHierarchy().removeHierarchyListener(failing);
		}

		assertNotNull(failure.get(), "the injected failure must reach the caller");
		assertEquals(revisionBefore, fixture.project().getMutationState().revision(),
			"a rolled-back hierarchy command must not commit a revision");
		assertEquals(undoBefore, fixture.project().getUndoController().getEditNames(),
			"a rolled-back hierarchy command must not post an Undo entry");
		assertEquals(List.of("Before", "Successor", "Final task"), rootNames(fixture.project()),
			"a rolled-back indent must restore the original outline order");
		assertEquals(root, fixture.cache().getModel().search(successor).getParent(),
			"a failed indent must restore the selected task to its original parent");
	}

	@Test
	void outlineLevelCommandIndentsUnderThePrecedingSiblingAndOneUndoRestoresTheOutline() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = fixture.project().getTaskList().stream()
			.filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Successor".equals(task.getName())).findFirst().orElseThrow();
		Node root = (Node) fixture.cache().getModel().getHierarchy().getRoot();
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		TaskHierarchyEditIntent indent = new TaskHierarchyEditIntent(TaskHierarchyEditIntent.Operation.INDENT,
			List.of(taskRowFor(projection, successor)), projection.topologyRevision(), null, false, 0);
		assertTrue(TaskCommandGateway.canExecute(fixture.sheet(), indent),
			"a task with a preceding sibling must be indented");
		List<String> undoBefore = fixture.project().getUndoController().getEditNames();
		AtomicReference<TaskCommandResult> result = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.execute(fixture.sheet(), indent)));

		assertEquals(TaskCommandResult.Status.CHANGED, result.get().status());
		Node indented = fixture.cache().getModel().search(successor);
		assertNotNull(indented, "the indented task must stay in the outline");
		assertEquals("Before", ((Task) ((Node) indented.getParent()).getImpl()).getName(),
			"an indent must move the task under its preceding sibling");
		assertEquals(undoBefore.size() + 1, fixture.project().getUndoController().getEditNames().size(),
			"one indent must post exactly one Undo entry");

		SwingUtilities.invokeAndWait(() -> fixture.project().getUndoController().undo());
		Node restored = fixture.cache().getModel().search(successor);
		assertEquals(root, restored.getParent(), "one Undo must return the task to the captured outline level");
	}

	@Test
	void outdentKeepsTheFollowingTaskCohortInRowOrderAndOneUndoRedoRestoresIt() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = hierarchyTarget(fixture);
		NormalTask finalTask = fixture.project().getTaskList().stream().filter(NormalTask.class::isInstance)
			.map(NormalTask.class::cast).filter(task -> "Final task".equals(task.getName())).findFirst().orElseThrow();
		prepareOutdentCohort(fixture, successor, finalTask);
		fixture.project().getUndoController().clear();
		List<Long> uniqueIds = fixture.project().getTaskList().stream().map(Task::getUniqueId).toList();
		TaskHierarchyEditIntent outdent = hierarchyIntent(fixture, successor, TaskHierarchyEditIntent.Operation.OUTDENT);
		List<String> undoBefore = undoNames(fixture.project());

		assertTrue(TaskCommandGateway.canExecute(fixture.sheet(), outdent));
		TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), outdent);

		assertEquals(TaskCommandResult.Status.CHANGED, result.status());
		assertEquals(List.of("Before", "Successor", "Final task"), fixture.project().getTaskList().stream()
			.map(Task::getName).toList());
		assertEquals(List.of(1L, 2L, 3L), fixture.project().getTaskList().stream().map(Task::getId).toList());
		assertEquals(uniqueIds, fixture.project().getTaskList().stream().map(Task::getUniqueId).toList());
		assertEquals(fixture.project().getTaskModel().getHierarchy().getRoot(),
			fixture.project().getTaskModel().search(successor).getParent());
		assertSame(successor, finalTask.getWbsParentTask());
		assertEquals(undoBefore.size() + 1, undoNames(fixture.project()).size());
		assertEquals(List.of(successor.getUniqueId(), finalTask.getUniqueId()), result.affectedTaskIds());

		fixture.project().getUndoController().undo();
		assertSame(fixture.project().getTaskModel().search(fixture.task()),
			fixture.project().getTaskModel().search(successor).getParent());
		assertSame(fixture.task(), finalTask.getWbsParentTask());
		fixture.project().getUndoController().redo();
		assertEquals(fixture.project().getTaskModel().getHierarchy().getRoot(),
			fixture.project().getTaskModel().search(successor).getParent());
		assertSame(successor, finalTask.getWbsParentTask());
	}

	@Test
	void outdentRejectsReadOnlyFollowingTaskBeforeMutationOrUndo() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = hierarchyTarget(fixture);
		NormalTask finalTask = fixture.project().getTaskList().stream().filter(NormalTask.class::isInstance)
			.map(NormalTask.class::cast).filter(task -> "Final task".equals(task.getName())).findFirst().orElseThrow();
		prepareOutdentCohort(fixture, successor, finalTask);
		fixture.project().getUndoController().clear();
		finalTask.setExternal(true);
		Node successorParent = (Node) fixture.project().getTaskModel().search(successor).getParent();
		List<String> undoBefore = undoNames(fixture.project());
		long revisionBefore = fixture.project().getMutationState().revision();
		TaskHierarchyEditIntent outdent = hierarchyIntent(fixture, successor, TaskHierarchyEditIntent.Operation.OUTDENT);

		assertFalse(TaskCommandGateway.canExecute(fixture.sheet(), outdent));
		TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), outdent);

		assertEquals(TaskCommandResult.Status.REJECTED, result.status());
		assertEquals("task-read-only", result.reason());
		assertEquals(successorParent, fixture.project().getTaskModel().search(successor).getParent());
		assertSame(fixture.task(), finalTask.getWbsParentTask());
		assertEquals(undoBefore, undoNames(fixture.project()));
		assertEquals(revisionBefore, fixture.project().getMutationState().revision());
	}

	@Test
	void outdentLocksEveryTaskWhoseParentWillChange() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = hierarchyTarget(fixture);
		NormalTask finalTask = fixture.project().getTaskList().stream().filter(NormalTask.class::isInstance)
			.map(NormalTask.class::cast).filter(task -> "Final task".equals(task.getName())).findFirst().orElseThrow();
		prepareOutdentCohort(fixture, successor, finalTask);
		fixture.project().getUndoController().clear();
		fixture.project().setCollaborationSession(new RejectingSpecificTaskSession(fixture.project(), finalTask));
		Node successorParent = (Node) fixture.project().getTaskModel().search(successor).getParent();
		List<String> undoBefore = undoNames(fixture.project());
		TaskHierarchyEditIntent outdent = hierarchyIntent(fixture, successor, TaskHierarchyEditIntent.Operation.OUTDENT);

		TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), outdent);

		assertEquals(TaskCommandResult.Status.LOCKED, result.status());
		assertEquals(successorParent, fixture.project().getTaskModel().search(successor).getParent());
		assertSame(fixture.task(), finalTask.getWbsParentTask());
		assertEquals(undoBefore, undoNames(fixture.project()));
	}

	@Test
	void outdentRejectsNewAncestorDependencyAndPreservesLinkAndOutline() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask successor = hierarchyTarget(fixture);
		NormalTask finalTask = fixture.project().getTaskList().stream().filter(NormalTask.class::isInstance)
			.map(NormalTask.class::cast).filter(task -> "Final task".equals(task.getName())).findFirst().orElseThrow();
		DependencyService.getInstance().newDependency(successor, finalTask, DependencyType.Kind.FS, 0L,
			this, fixture.project());
		prepareOutdentCohort(fixture, successor, finalTask);
		fixture.project().getUndoController().clear();
		Node successorParent = (Node) fixture.project().getTaskModel().search(successor).getParent();
		List<String> undoBefore = undoNames(fixture.project());
		long revisionBefore = fixture.project().getMutationState().revision();
		TaskHierarchyEditIntent outdent = hierarchyIntent(fixture, successor, TaskHierarchyEditIntent.Operation.OUTDENT);

		assertFalse(TaskCommandGateway.canExecute(fixture.sheet(), outdent));
		TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), outdent);

		assertEquals(TaskCommandResult.Status.REJECTED, result.status());
		assertEquals("outdent-creates-ancestor-dependency", result.reason());
		assertEquals(successorParent, fixture.project().getTaskModel().search(successor).getParent());
		assertSame(fixture.task(), finalTask.getWbsParentTask());
		assertSame(finalTask, ((Dependency) successor.getSuccessorList().getFirst()).getSuccessor());
		assertEquals(undoBefore, undoNames(fixture.project()));
		assertEquals(revisionBefore, fixture.project().getMutationState().revision());
	}

	@Test
	void outlineLevelCommandRejectsStaleProjectionAndRootOutdentWithoutMutationOrUndo() throws Exception {
		Fixture fixture = createDependencyFixture();
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		ProjectionRowKey.TaskRow row = taskRowFor(projection, fixture.task());
		Node root = (Node) fixture.cache().getModel().getHierarchy().getRoot();
		List<String> undoBefore = fixture.project().getUndoController().getEditNames();
		long revisionBefore = fixture.project().getMutationState().revision();

		TaskHierarchyEditIntent stale = new TaskHierarchyEditIntent(TaskHierarchyEditIntent.Operation.INDENT,
			List.of(row), projection.topologyRevision() + 1, null, false, 0);
		assertEquals(TaskCommandResult.Status.STALE_PROJECTION, TaskCommandGateway.execute(fixture.sheet(), stale).status(),
			"an outline command must be rejected when its projection revision is no longer current");

		TaskHierarchyEditIntent outdentRoot = new TaskHierarchyEditIntent(TaskHierarchyEditIntent.Operation.OUTDENT,
			List.of(row), projection.topologyRevision(), null, false, 0);
		assertFalse(TaskCommandGateway.canExecute(fixture.sheet(), outdentRoot),
			"a top-level task has no outline parent to leave");
		assertEquals(TaskCommandResult.Status.REJECTED, TaskCommandGateway.execute(fixture.sheet(), outdentRoot).status());
		assertEquals(root, fixture.cache().getModel().search(fixture.task()).getParent(),
			"rejected outline commands must not move the task");
		assertEquals(undoBefore, fixture.project().getUndoController().getEditNames(),
			"rejected outline commands must not post an Undo entry");
		assertEquals(revisionBefore, fixture.project().getMutationState().revision(),
			"rejected outline commands must not commit a revision");
	}

	@Test
	void outlineLevelCommandRejectsReadOnlyAndCollaborationLockWithoutMutationOrUndo() throws Exception {
		for (TaskHierarchyEditIntent.Operation operation : List.of(TaskHierarchyEditIntent.Operation.INDENT,
				TaskHierarchyEditIntent.Operation.OUTDENT)) {
			Fixture readOnlyFixture = createDependencyFixture();
			NormalTask readOnlyTarget = hierarchyTarget(readOnlyFixture);
			prepareHierarchyOperation(readOnlyFixture, readOnlyTarget, operation);
			Node readOnlyParent = (Node) readOnlyFixture.cache().getModel().search(readOnlyTarget).getParent();
			List<String> readOnlyUndo = undoNames(readOnlyFixture.project());
			readOnlyFixture.project().setReadOnly(true);
			TaskCommandResult readOnlyResult = TaskCommandGateway.execute(readOnlyFixture.sheet(),
				hierarchyIntent(readOnlyFixture, readOnlyTarget, operation));
			assertEquals(TaskCommandResult.Status.REJECTED, readOnlyResult.status(), operation.toString());
			assertEquals(readOnlyParent, readOnlyFixture.cache().getModel().search(readOnlyTarget).getParent());
			assertEquals(readOnlyUndo, undoNames(readOnlyFixture.project()));

			Fixture lockedFixture = createDependencyFixture();
			NormalTask lockedTarget = hierarchyTarget(lockedFixture);
			prepareHierarchyOperation(lockedFixture, lockedTarget, operation);
			Node lockedParent = (Node) lockedFixture.cache().getModel().search(lockedTarget).getParent();
			List<String> lockedUndo = undoNames(lockedFixture.project());
			lockedFixture.project().setCollaborationSession(new RejectingCollaborationSession(lockedFixture.project()));
			TaskCommandResult lockedResult = TaskCommandGateway.execute(lockedFixture.sheet(),
				hierarchyIntent(lockedFixture, lockedTarget, operation));
			assertEquals(TaskCommandResult.Status.LOCKED, lockedResult.status(), operation + ": " + lockedResult.reason());
			assertEquals(lockedParent, lockedFixture.cache().getModel().search(lockedTarget).getParent());
			assertEquals(lockedUndo, undoNames(lockedFixture.project()));
		}
	}

	@Test
	void outlineLevelIndentOfFirstChildDoesNotCreateNoOpMutationOrUndo() throws Exception {
		Fixture fixture = createDependencyFixture();
		NormalTask target = hierarchyTarget(fixture);
		AtomicReference<TaskCommandResult> initial = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> initial.set(TaskCommandGateway.execute(fixture.sheet(),
			hierarchyIntent(fixture, target, TaskHierarchyEditIntent.Operation.INDENT))));
		assertEquals(TaskCommandResult.Status.CHANGED, initial.get().status());
		Node parent = (Node) fixture.cache().getModel().search(target).getParent();
		List<String> undoBefore = undoNames(fixture.project());
		long revisionBefore = fixture.project().getMutationState().revision();
		TaskCommandResult repeatedIndent = TaskCommandGateway.execute(fixture.sheet(),
			hierarchyIntent(fixture, target, TaskHierarchyEditIntent.Operation.INDENT));

		assertEquals(TaskCommandResult.Status.REJECTED, repeatedIndent.status(),
			"a first child cannot be indented again because the outline would not change");
		assertEquals(parent, fixture.cache().getModel().search(target).getParent());
		assertEquals(undoBefore, undoNames(fixture.project()));
		assertEquals(revisionBefore, fixture.project().getMutationState().revision());
	}

	@Test
	void outlineLevelCommandRejectsIndentAndOutdentWhileFilterSortOrGroupIsActive() throws Exception {
		List<String> transforms = List.of("filter", "sort", "group");
		for (String transform : transforms) {
			for (TaskHierarchyEditIntent.Operation operation : List.of(TaskHierarchyEditIntent.Operation.INDENT,
					TaskHierarchyEditIntent.Operation.OUTDENT)) {
				String label = transform + " " + operation;
				Fixture fixture = createDependencyFixture();
				NormalTask target = hierarchyTarget(fixture);
				prepareHierarchyOperation(fixture, target, operation);
				com.microproject.node.transform.ViewTransformer transformer =
					((com.microproject.ui.view.model.cache.ViewNodeModelCache) fixture.cache()).getViewTransformer();
				SwingUtilities.invokeAndWait(() -> {
					fixture.model().fireTableDataChanged();
					switch (transform) {
						case "filter" -> transformer.setUserFilterId("Filter.IncompleteTasks");
						case "sort" -> transformer.setUserSorter("Sorter.Name", true);
						default -> transformer.setUserGrouperId("Grouper.CompleteIncomplete");
					}
				});
				assertFalse(fixture.cache().isTaskOrderEditable(), label);

				Node parentBefore = (Node) fixture.cache().getModel().search(target).getParent();
				List<String> undoBefore = undoNames(fixture.project());
				long revisionBefore = fixture.project().getMutationState().revision();
				TaskHierarchyEditIntent intent = hierarchyIntent(fixture, target, operation);
				assertFalse(TaskCommandGateway.canExecute(fixture.sheet(), intent), label);
				TaskCommandResult result = TaskCommandGateway.execute(fixture.sheet(), intent);

				assertEquals(TaskCommandResult.Status.REJECTED, result.status(), label);
				assertEquals(parentBefore, fixture.cache().getModel().search(target).getParent(),
					label + " must not change the hierarchy");
				assertEquals(undoBefore, undoNames(fixture.project()), label + " must not post an Undo entry");
				assertEquals(revisionBefore, fixture.project().getMutationState().revision(), label);
			}
		}
	}

	private static NormalTask hierarchyTarget(Fixture fixture) {
		return fixture.project().getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> "Successor".equals(task.getName())).findFirst().orElseThrow();
	}

	private static void prepareHierarchyOperation(Fixture fixture, NormalTask task,
			TaskHierarchyEditIntent.Operation operation) throws Exception {
		if (operation != TaskHierarchyEditIntent.Operation.OUTDENT) return;
		AtomicReference<TaskCommandResult> result = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> result.set(TaskCommandGateway.execute(fixture.sheet(),
			hierarchyIntent(fixture, task, TaskHierarchyEditIntent.Operation.INDENT))));
		assertEquals(TaskCommandResult.Status.CHANGED, result.get().status());
	}

	private static void prepareOutdentCohort(Fixture fixture, NormalTask selected, NormalTask following) throws Exception {
		prepareHierarchyOperation(fixture, selected, TaskHierarchyEditIntent.Operation.OUTDENT);
		prepareHierarchyOperation(fixture, following, TaskHierarchyEditIntent.Operation.OUTDENT);
		assertSame(fixture.task(), following.getWbsParentTask(),
			"the following task must be a sibling of the selected task before outdent");
	}

	private static TaskHierarchyEditIntent hierarchyIntent(Fixture fixture, NormalTask task,
			TaskHierarchyEditIntent.Operation operation) {
		RevisionedProjectionIndex projection = fixture.cache().getVisibleNodes().getProjectionIndex();
		return new TaskHierarchyEditIntent(operation, List.of(taskRowFor(projection, task)),
			projection.topologyRevision(), null, false, 0);
	}

	private static List<String> rootNames(Project project) {
		List<String> names = new java.util.ArrayList<>();
		Node root = (Node)project.getTaskModel().getHierarchy().getRoot();
		for (int index = 0; index < root.getChildCount(); index++) {
			Node child = (Node)root.getChildAt(index);
			if (child.getImpl() instanceof NormalTask task)
				names.add(task.getName());
		}
		return names;
	}

	private Fixture createFixture() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("task-field-edit", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		task.setName("Before");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "task-field-edit", null);
		cache.update();
		SpreadSheet[] sheet = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			sheet[0] = new SpreadSheet();
			sheet[0].setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet[0], cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
		});
		return new Fixture(project, task, cache, (SpreadSheetModel) sheet[0].getModel(), sheet[0],
			ProjectTaskKey.from(task).orElseThrow());
	}

	private Fixture createDependencyFixture() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("task-dependency-edit", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		NormalTask predecessor = project.createScriptedTask();
		predecessor.setName("Before");
		NormalTask successor = project.createScriptedTask();
		successor.setName("Successor");
		NormalTask finalTask = project.createScriptedTask();
		finalTask.setName("Final task");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "task-dependency-edit", null);
		cache.update();
		SpreadSheet[] sheet = new SpreadSheet[1];
		SwingUtilities.invokeAndWait(() -> {
			sheet[0] = new SpreadSheet();
			sheet[0].setSpreadSheetCategory(SpreadSheetCategories.taskSpreadsheetCategory);
			SpreadSheetUtils.setFieldsAndContext(sheet[0], cache, SpreadSheetCategories.taskSpreadsheetCategory,
				"Spreadsheet.Task.entry", true);
		});
		return new Fixture(project, predecessor, cache, (SpreadSheetModel) sheet[0].getModel(), sheet[0],
			ProjectTaskKey.from(predecessor).orElseThrow());
	}

	private static ProjectionRowKey.TaskRow taskRowFor(RevisionedProjectionIndex projection, Task task) {
		for (int row = 0; row < projection.size(); row++) {
			if (projection.nodeAt(row).getNode().getImpl() == task
					&& projection.keyAt(row) instanceof ProjectionRowKey.TaskRow taskRow)
				return taskRow;
		}
		throw new AssertionError("Task is absent from the current visible projection: " + task.getName());
	}

	private record Fixture(Project project, NormalTask task, NodeModelCache cache, SpreadSheetModel model, SpreadSheet sheet,
			ProjectTaskKey taskKey) { }
}
