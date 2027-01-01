/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.datatype.Duration;
import com.microproject.exchange.WorkBoardCodec;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Task board coverage (#4061): columns and cards stay in the daily-management data,
 * column changes are undone, redone and reloaded identically, and a card move
 * never writes percent complete or the task schedule.
 */
@ResourceLock(Resources.LOCALE)
class TaskBoardTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private Project project;
	private NormalTask first;
	private NormalTask second;

	@BeforeEach
	void setUp() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("task-board-test", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("設計");
		first.setUniqueId(101L);
		first.getCurrentSchedule().setStart(MONDAY);
		first.setDuration(Duration.millis(8L * HOUR));
		first.setPercentComplete(0.4);
		second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		second.setName("レビュー");
		second.setUniqueId(102L);
		second.getCurrentSchedule().setStart(MONDAY + 8L * HOUR);
		second.setDuration(Duration.millis(4L * HOUR));
		project.recalculate();
		project.setUniqueId(741852963L);
		project.getUndoController().clear();
		project.setDirty(false);
		project.setGroupDirty(false);
		opened.open(project);
	}

	@Test
	void unreadableStoredBoardIsNotAnEditableEmptyBoard() throws Exception {
		WorkBoardCodec.restore(project, "unknown work-board".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		List<String> schedule = plan();
		long revision = project.getMutationState().revision();
		edt(() -> {
			TaskBoard board = new TaskBoard(project);
			assertFalse(board.canEditBoard());
			var toolbar = (java.awt.Container) board.getComponents()[0];
			assertTrue(java.util.Arrays.stream(toolbar.getComponents())
					.anyMatch(component -> component instanceof javax.swing.JLabel label
							&& Messages.getString("TaskBoard.unreadable").equals(label.getText())));
			assertFalse(board.moveCard(101L, TaskBoard.COLUMN_DONE));
			assertFalse(board.setCardFields(List.of("name")));
			assertEquals(0L, board.addCard("should not exist", TaskBoard.COLUMN_TODO));
			assertTrue(project.getWorkBoardData().isEmpty());
			return null;
		});
		assertEquals(schedule, plan());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.isGroupDirty());
	}

	@Test
	void sheetAndBoardReflectEachOtherAndColumnMovesKeepThePlan() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		assertEquals(List.of(TaskBoard.COLUMN_TODO, TaskBoard.COLUMN_DOING, TaskBoard.COLUMN_DONE),
				board.columns().stream().map(WorkBoardData.Column::id).toList());
		assertEquals(TaskBoard.COLUMN_TODO, board.columnOf(101L));

		// A card starts in the first column; the sheet and the board show the same task.
		List<String> planBefore = plan();
		assertEquals(List.of("設計", "レビュー"), board.cardsFor(TaskBoard.COLUMN_TODO).stream()
				.map(Task::getName).toList());

		// Move the card to In Progress: the stored column changes, nothing else does.
		assertTrue(edt(() -> board.moveCard(101L, TaskBoard.COLUMN_DOING)));
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(101L));
		assertEquals(0.4, first.getPercentComplete(), "a column move must not overwrite percent complete");
		assertEquals(planBefore, plan(), "a column move must not change the schedule or progress");
		assertEquals(List.of("設計"), board.cardsFor(TaskBoard.COLUMN_DOING).stream().map(Task::getName).toList());
		assertEquals(1, board.cardList(TaskBoard.COLUMN_DOING).getModel().getSize());

		// A sheet edit (task name) appears on the board card after refresh.
		edt(() -> { first.setName("設計更新"); return null; });
		edt(() -> { board.refresh(); return null; });
		assertTrue(board.cardList(TaskBoard.COLUMN_DOING).getModel().getElementAt(0).contains("設計更新"));

		// Undo and Redo keep both views consistent.
		assertTrue(edt(board::undo));
		assertEquals(TaskBoard.COLUMN_TODO, board.columnOf(101L));
		assertEquals(0, board.cardList(TaskBoard.COLUMN_DOING).getModel().getSize(),
				"the undone card leaves the In Progress column");
		assertTrue(edt(board::redo));
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(101L));
		assertEquals(0.4, first.getPercentComplete());
		assertEquals(planBefore, plan());

		// Save and reload through the MPO sidecar codec: columns and card columns match.
		byte[] saved = WorkBoardCodec.write(project.getWorkBoardData());
		edt(() -> { project.setWorkBoardData(null); return null; });
		WorkBoardCodec.restore(project, saved);
		TaskBoard reloaded = edt(() -> new TaskBoard(project));
		assertEquals(TaskBoard.COLUMN_DOING, reloaded.columnOf(101L));
		assertEquals(board.columns(), reloaded.columns());
		assertEquals(0.4, first.getPercentComplete());
		assertEquals(planBefore, plan(), "a card move never edits the existing plan");
	}

	@Test
	void columnAddRenameAndKeyMoveUndoRedoAndReload() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		// Keyboard move walks the default columns and stops at both ends.
		assertTrue(edt(() -> board.moveCardByKey(102L, 1)));
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(102L));
		assertTrue(edt(() -> board.moveCardByKey(102L, 1)));
		assertEquals(TaskBoard.COLUMN_DONE, board.columnOf(102L));
		assertFalse(edt(() -> board.moveCardByKey(102L, 1)), "the last column has no next column");
		assertTrue(edt(() -> board.moveCardByKey(102L, -1)));
		assertFalse(edt(() -> board.moveCardByKey(102L, -5)));
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(102L));

		String added = edt(() -> board.addColumn("レビュー待ち"));
		assertNotNull(added);
		assertEquals(List.of(TaskBoard.COLUMN_TODO, TaskBoard.COLUMN_DOING, TaskBoard.COLUMN_DONE, added),
				board.columns().stream().map(WorkBoardData.Column::id).toList());
		assertTrue(edt(() -> board.renameColumn(added, "保留")));
		assertFalse(edt(() -> board.renameColumn(added, "  ")), "a blank column name is refused");
		assertFalse(edt(() -> board.renameColumn("missing", "保留")));
		assertTrue(edt(() -> board.moveCard(102L, added)));
		assertEquals(added, board.columnOf(102L));
		assertEquals(0.0, second.getPercentComplete());

		// Undo the card move: the task returns to the previous column while the column stays.
		assertTrue(edt(board::undo));
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(102L));
		assertTrue(edt(board::redo));
		assertEquals(added, board.columnOf(102L));

		// Reload: renamed column and card column match after saving.
		byte[] saved = WorkBoardCodec.write(project.getWorkBoardData());
		edt(() -> { project.setWorkBoardData(null); return null; });
		WorkBoardCodec.restore(project, saved);
		TaskBoard reloaded = edt(() -> new TaskBoard(project));
		assertEquals("保留", reloaded.columns().stream().filter(c -> c.id().equals(added)).findFirst()
				.orElseThrow().name());
		assertEquals(added, reloaded.columnOf(102L));

		// Undo and redo across a reload still match the stored data.
		assertTrue(edt(reloaded::undo));
		assertEquals(TaskBoard.COLUMN_DOING, reloaded.columnOf(102L));
		assertTrue(edt(reloaded::redo));
		assertEquals(added, reloaded.columnOf(102L));
	}

	@Test
	void dragDropAddCardAndCardSettings() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		assertEquals(null, edt(() -> board.addColumn(" ")), "blank names are refused");
		assertFalse(edt(() -> board.addCard(" ", TaskBoard.COLUMN_TODO)) > 0L);

		long addedCard = edt(() -> board.addCard("新しいカード", TaskBoard.COLUMN_DOING));
		assertTrue(addedCard != 0L);
		Task created = project.getTaskList().stream().filter(task -> task.getUniqueId() == addedCard)
				.findFirst().orElseThrow();
		assertEquals("新しいカード", created.getName());
		assertEquals(TaskBoard.COLUMN_DOING, board.columnOf(addedCard));

		// Drag and drop calls the same move as the keyboard and the buttons.
		TransferHandlerDrop drop = new TransferHandlerDrop(board, addedCard, TaskBoard.COLUMN_DONE);
		assertTrue(drop.apply());
		assertEquals(TaskBoard.COLUMN_DONE, board.columnOf(addedCard));

		// Card fields: at most five, basic and optional, no duplicates.
		assertFalse(edt(() -> board.setCardFields(List.of("name", "finish", "start", "percentComplete", "duration", "labels"))));
		assertFalse(edt(() -> board.setCardFields(List.of("name", "name"))));
		assertFalse(edt(() -> board.setCardFields(List.of("unknown"))));
		assertFalse(edt(() -> board.setCardFields(List.of())));
		assertTrue(edt(() -> board.setCardFields(List.of("name", "start", "finish", "percentComplete", "duration"))));
		assertEquals(5, board.cardFields().size());
		String card = board.cardText(first);
		assertTrue(card.contains("設計"));
		assertTrue(card.contains("40%"));
		assertTrue(card.contains("Name: ") || card.startsWith("設計"), card);
		assertEquals(5, card.split("\n").length, card);

		// Visible tasks limit the board to the given cards and an empty list shows all.
		assertTrue(edt(() -> board.setVisibleTaskIds(List.of(101L))));
		assertEquals(List.of(101L), board.cardsFor(TaskBoard.COLUMN_TODO).stream()
				.map(Task::getUniqueId).toList());
		assertTrue(edt(() -> board.setVisibleTaskIds(List.of())));
		assertEquals(2, board.cardsFor(TaskBoard.COLUMN_TODO).stream()
				.filter(task -> task.getUniqueId() == 101L || task.getUniqueId() == 102L).count());
	}

	@Test
	void openingACardUsesTheGanttHost() throws Exception {
		List<Long> openedTasks = new ArrayList<>();
		TaskBoard board = edt(() -> new TaskBoard(project, new TaskBoard.Host() {
			@Override public void openTask(long taskId) {
				openedTasks.add(Long.valueOf(taskId));
			}
		}));
		edt(() -> { board.openTask(101L); return null; });
		assertEquals(List.of(101L), openedTasks);
	}

	@Test
	void columnLabelsFollowJapaneseEnglishAndGerman() throws Exception {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.JAPAN);
			Messages.reset();
			assertEquals(List.of("次に実施", "進行中", "完了"), names(new TaskBoard(project)));
			Locale.setDefault(Locale.US);
			Messages.reset();
			assertEquals(List.of("Next", "In Progress", "Done"), names(new TaskBoard(project)));
			Locale.setDefault(Locale.GERMANY);
			Messages.reset();
			assertEquals(List.of("Als Nächstes", "In Arbeit", "Erledigt"), names(new TaskBoard(project)));
		} finally {
			Locale.setDefault(previous);
			Messages.reset();
		}
	}

	private static List<String> names(TaskBoard board) {
		return board.columns().stream().map(WorkBoardData.Column::name).toList();
	}

	private List<String> plan() {
		return project.getTaskList().stream()
				.map(task -> task.getUniqueId() + ":" + task.getStart() + ":"
						+ task.getEnd() + ":" + task.getDuration() + ":" + task.getPercentComplete())
				.toList();
	}

	private static <T> T edt(Callable<T> action) throws Exception {
		AtomicReference<T> result = new AtomicReference<>();
		AtomicReference<Exception> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				result.set(action.call());
			} catch (Exception error) {
				failure.set(error);
			}
		});
		if (failure.get() != null) throw failure.get();
		return result.get();
	}

	/** Drives the board's drop handler as a drop on the target column's list. */
	private static final class TransferHandlerDrop {
		private final TaskBoard board;
		private final long taskId;
		private final String targetColumnId;

		TransferHandlerDrop(TaskBoard board, long taskId, String targetColumnId) {
			this.board = board;
			this.taskId = taskId;
			this.targetColumnId = targetColumnId;
		}

		boolean apply() throws Exception {
			return edt(() -> {
				javax.swing.JList<String> list = board.cardList(targetColumnId);
				java.awt.datatransfer.StringSelection transfer = new java.awt.datatransfer.StringSelection(
						Long.toString(taskId));
				javax.swing.TransferHandler handler = list.getTransferHandler();
				return handler.importData(new javax.swing.TransferHandler.TransferSupport(list, transfer));
			});
		}
	}
}
