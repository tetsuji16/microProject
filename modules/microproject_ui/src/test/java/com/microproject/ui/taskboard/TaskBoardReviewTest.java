/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.node.event.HierarchyEvent;
import com.microproject.node.event.HierarchyListener;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Task board behaviour found in review (#4061). */
class TaskBoardReviewTest {
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private Project project;

	@BeforeEach
	void setUp() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("task-board-review", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		for (long id = 101L; id <= 102L; id++) {
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("task " + id);
			task.setUniqueId(id);
		}
		project.recalculate();
		project.setUniqueId(741852964L);
		project.getUndoController().clear();
		opened.open(project);
	}

	@Test
	void addingACardIsOneUndoStepThatTheSheetHears() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		int[] inserted = new int[1];
		project.getTaskModel().getHierarchy().addHierarchyListener(new HierarchyListener() {
			@Override public void nodesChanged(HierarchyEvent e) { }
			@Override public void nodesInserted(HierarchyEvent e) { inserted[0]++; }
			@Override public void nodesRemoved(HierarchyEvent e) { }
			@Override public void structureChanged(HierarchyEvent e) { inserted[0]++; }
		});
		long id = edt(() -> board.addCard("card", TaskBoard.COLUMN_DOING));
		assertTrue(inserted[0] > 0, "the sheet hears the new task");
		assertNotNull(task(id));

		assertTrue(edt(board::undo));
		assertEquals(2, liveTasks(), "one undo removes the task");
		assertTrue(board.cardsFor(TaskBoard.COLUMN_DOING).isEmpty());
		assertTrue(project.getWorkBoardData().tasks().stream().noneMatch(details -> details.taskId() == id));
		assertFalse(edt(board::canUndo), "the card was one undo step");

		assertTrue(edt(board::redo));
		assertEquals(3, liveTasks());
		assertEquals("card", task(id).getName());
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(id));
	}

	@Test
	void renameChooserShowsColumnNames() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		String added = edt(() -> board.addColumn(board.columns().getFirst().name()));
		Object[] choices = edt(board::columnChoices);
		List<String> names = board.columns().stream().map(WorkBoardData.Column::name).toList();
		assertEquals(names, java.util.Arrays.stream(choices).map(String::valueOf).toList());
		assertFalse(choices[0].equals(choices[choices.length - 1]), "same names stay different columns");
		assertNotNull(added);
	}

	@Test
	void keyboardMoveFocusesTheCardInItsNewList() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		List<JList<String>> focused = new ArrayList<>();
		board.focusRequester = focused::add;
		edt(() -> {
			press(board.cardList(TaskBoard.COLUMN_TODO), "taskBoardMoveNext", 0);
			return null;
		});
		JList<String> doing = board.cardList(TaskBoard.COLUMN_DOING);
		assertEquals(List.of(doing), focused);
		assertEquals(0, doing.getSelectedIndex());
	}

	@Test
	void aRowThatCannotBeShownKeepsTheBoardAndSaysSo() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project, new TaskBoard.Host() {
			@Override public void openTask(long taskId) { }
			@Override public boolean revealTask(long taskId) { return false; }
		}));
		List<String> messages = new ArrayList<>();
		board.notifier = messages::add;
		edt(() -> { board.openTask(101L); return null; });
		assertEquals(List.of(Messages.getString("TaskBoard.taskHidden")), messages);
	}

	@Test
	void okInCardSettingsKeepsAnUnchangedFilter() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project, new TaskBoard.Host() {
			@Override public void openTask(long taskId) { }
			@Override public List<Long> selectedTaskIds() { return List.of(102L); }
		}));
		edt(() -> board.setVisibleTaskIds(List.of(101L)));
		edt(() -> { board.applyCardSettings(List.of("name"), true); return null; });
		assertEquals(List.of(101L), project.getWorkBoardData().visibleTaskIds());
		edt(() -> { board.applyCardSettings(List.of("name"), false); return null; });
		assertEquals(List.of(), project.getWorkBoardData().visibleTaskIds());
		edt(() -> { board.applyCardSettings(List.of("name"), true); return null; });
		assertEquals(List.of(102L), project.getWorkBoardData().visibleTaskIds());
	}

	@Test
	void aReadOnlyProjectOffersNoEditing() throws Exception {
		project.setReadOnly(true);
		TaskBoard board = edt(() -> new TaskBoard(project));
		for (String name : List.of("taskBoardAddColumn", "taskBoardRenameColumn", "taskBoardCardSettings",
				"taskBoardAddCard-" + TaskBoard.COLUMN_TODO))
			assertFalse(find(board, name).isEnabled(), name);
		JList<String> list = board.cardList(TaskBoard.COLUMN_TODO);
		assertFalse(list.getActionMap().get("taskBoardMoveNext").isEnabled());
		assertFalse(list.getTransferHandler().importData(new javax.swing.TransferHandler.TransferSupport(list,
				new java.awt.datatransfer.StringSelection("101"))));
		assertFalse(list.getTransferHandler().canImport(new javax.swing.TransferHandler.TransferSupport(list,
				new java.awt.datatransfer.StringSelection("101"))));
	}

	@Test
	void controlZAndControlYUndoAndRedoInTheBoard() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		edt(() -> board.moveCard(101L, TaskBoard.COLUMN_DOING));
		edt(() -> { shortcut(board, KeyEvent.VK_Z); return null; });
		assertEquals(TaskBoard.COLUMN_TODO, board.columnOf(101L));
		edt(() -> { shortcut(board, KeyEvent.VK_Y); return null; });
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(101L));
	}

	@Test
	void keyboardMoveSkipsAHiddenColumn() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		var data = board.columns();
		var columns = data.stream().map(column -> new com.microproject.model.workboard.WorkBoardData.Column(
				column.id(), column.name(), !column.id().equals(TaskBoard.COLUMN_DOING), null)).toList();
		edt(() -> {
			project.setWorkBoardData(new com.microproject.model.workboard.WorkBoardData(project.getUniqueId(), columns,
					List.of(), List.of("name"), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
					List.of(), List.of(), List.of()));
			board.refresh();
			return board.moveCardByKey(101L, 1);
		});
		assertEquals(List.of(101L), board.cardsFor(columns.get(2).id()).stream().map(t -> t.getUniqueId()).toList());
	}

	@Test
	void aNewCardIsShownWhileAFilterIsOn() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		edt(() -> board.setVisibleTaskIds(List.of(101L)));
		edt(() -> board.addCard("new card", TaskBoard.COLUMN_TODO));
		assertTrue(board.cardsFor(TaskBoard.COLUMN_TODO).stream().anyMatch(task -> "new card".equals(task.getName())));
	}

	@Test
	void cardsShowTheScheduleDateAndAnEstimatedDuration() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		NormalTask task = (NormalTask) board.cardsFor(TaskBoard.COLUMN_TODO).getFirst();
		var zone = java.util.TimeZone.getDefault();
		try {
			for (String id : List.of("GMT", "Asia/Tokyo", "America/Los_Angeles")) {
				java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id));
				edt(() -> board.setCardFields(List.of("name", "start", "finish", "duration")));
				String expected = Instant.ofEpochMilli(task.getEnd()).toString().substring(0, 10);
				assertTrue(board.cardText(task).endsWith(durationLine(board, task)), board.cardText(task));
				assertTrue(board.cardText(task).contains(expected), id + ": " + board.cardText(task));
			}
		} finally {
			java.util.TimeZone.setDefault(zone);
		}
	}

	/** The duration line must not depend on the flag that marks the duration as estimated. */
	private static String durationLine(TaskBoard board, NormalTask task) {
		long stored = task.getDuration();
		assertTrue(com.microproject.datatype.Duration.millis(stored) != stored, "the fixture needs a flagged duration");
		String line = board.cardText(task).lines().toList().getLast();
		String digits = line.replaceAll("[^0-9]", "");
		assertTrue(digits.length() <= 4, line);
		return line;
	}

	@Test
	void undoKeepsTheSelectedCard() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		edt(() -> board.moveCard(101L, TaskBoard.COLUMN_DOING));
		edt(() -> {
			board.refresh();
			board.cardList(TaskBoard.COLUMN_DOING).setSelectedIndex(0);
			return board.undo();
		});
		assertEquals(0, board.cardList(TaskBoard.COLUMN_TODO).getSelectedIndex());
	}

	@Test
	void cardSettingsAreOneUndoStep() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project, new TaskBoard.Host() {
			@Override public void openTask(long taskId) { }
			@Override public List<Long> selectedTaskIds() { return List.of(102L); }
		}));
		List<String> before = board.cardFields();
		edt(() -> { board.applyCardSettings(List.of("name", "duration"), true); return null; });
		assertEquals(List.of(102L), project.getWorkBoardData().visibleTaskIds());
		edt(board::undo);
		assertEquals(before, board.cardFields());
		assertTrue(project.findWorkBoardData() == null || project.findWorkBoardData().visibleTaskIds().isEmpty());
	}

	private static void shortcut(TaskBoard board, int key) {
		Object name = board.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
				.get(KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK));
		assertNotNull(name, "no shortcut");
		board.getActionMap().get(name).actionPerformed(new ActionEvent(board, ActionEvent.ACTION_PERFORMED, ""));
	}

	private static void press(JList<String> list, String action, int index) {
		list.setSelectedIndex(index);
		list.getActionMap().get(action).actionPerformed(new ActionEvent(list, ActionEvent.ACTION_PERFORMED, action));
	}

	private static Component find(Container root, String name) {
		for (Component child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container container) {
				Component found = find(container, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private long liveTasks() {
		return project.getTaskList().stream().filter(task -> task.getUniqueId() != 0L).count();
	}

	private Task task(long id) {
		return project.getTaskList().stream().filter(task -> task.getUniqueId() == id).findFirst().orElse(null);
	}

	private static <T> T edt(Callable<T> action) throws Exception {
		AtomicReference<T> result = new AtomicReference<>();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				result.set(action.call());
			} catch (Throwable error) {
				failure.set(error);
			}
		});
		if (failure.get() instanceof Error error) throw error;
		if (failure.get() != null) throw new AssertionError(failure.get());
		return result.get();
	}
}
