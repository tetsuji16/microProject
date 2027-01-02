/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.taskboard;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.datatype.Duration;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** WIP limits, card advice and the delay trial of the task board (#4069). */
@ResourceLock(Resources.LOCALE)
class BoardLimitsTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private Project project;
	/** A serial chain: every task follows the one before it without slack. */
	private final List<NormalTask> chain = new ArrayList<>();
	private final List<String> messages = new ArrayList<>();

	@BeforeEach
	void setUp() throws Exception {
		var undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("board-limits", undo), undo);
		project.initialize(false, false);
		project.setLocal(true);
		project.setStart(MONDAY);
		project.setStartConstraint(MONDAY);
		for (int i = 0; i < 3; i++) {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("Step " + (i + 1));
			task.setUniqueId(201L + i);
			task.setDuration(Duration.millis(8L * HOUR));
			if (i > 0) DependencyService.getInstance().newDependency(chain.get(i - 1), task,
					DependencyType.Kind.FS.code(), 0L, this);
			chain.add(task);
		}
		project.recalculate();
		project.setUniqueId(963852741L);
		quiet();
		opened.open(project);
	}

	private void quiet() {
		project.getUndoController().clear();
		project.setDirty(false);
		project.setGroupDirty(false);
	}

	private TaskBoard board() throws Exception {
		TaskBoard board = edt(() -> new TaskBoard(project));
		board.notifier = messages::add;
		return board;
	}

	@Test
	void aColumnAtItsLimitTakesNoThirdCardByAnyRoute() throws Exception {
		TaskBoard board = board();
		assertTrue(edt(() -> board.setWipLimit(TaskBoard.COLUMN_DOING, 2)));
		assertTrue(edt(() -> board.moveCard(201L, TaskBoard.COLUMN_DOING)));
		assertTrue(edt(() -> board.moveCard(202L, TaskBoard.COLUMN_DOING)));
		var stored = project.getWorkBoardData();
		int tasks = project.getTaskList().size();
		assertTrue(messages.isEmpty());

		assertFalse(edt(() -> board.moveCard(203L, TaskBoard.COLUMN_DOING)), "move");
		assertFalse(edt(() -> board.moveCardByKey(203L, 1)), "keyboard");
		assertFalse(edt(() -> {
			var list = board.cardList(TaskBoard.COLUMN_DOING);
			var transfer = new java.awt.datatransfer.StringSelection("203");
			return list.getTransferHandler().importData(new javax.swing.TransferHandler.TransferSupport(list, transfer));
		}), "drop");
		assertEquals(0L, (long) edt(() -> board.addCard("New", TaskBoard.COLUMN_DOING)), "add");
		edt(() -> null);

		assertEquals(stored, project.getWorkBoardData());
		assertEquals(tasks, project.getTaskList().size());
		assertEquals(4, messages.size(), messages.toString());
		assertTrue(messages.getFirst().contains("2"), messages.getFirst());
		assertEquals(TaskBoard.COLUMN_TODO, board.columnOf(203L));
		assertTrue(texts(board).contains(TaskBoard.limitText("limitReached")), texts(board).toString());
		assertTrue(texts(board).stream().anyMatch(text -> text.endsWith("(2 / 2)")), texts(board).toString());
		// A card stays in its own column, and leaving is always possible.
		assertTrue(BoardLimits.admits(2, 2, true));
		assertTrue(edt(() -> board.moveCard(202L, TaskBoard.COLUMN_DONE)));
		assertTrue(edt(() -> board.moveCard(203L, TaskBoard.COLUMN_DOING)));
	}

	@Test
	void aColumnAboveItsLimitKeepsItsCardsAndHiddenCardsCount() throws Exception {
		TaskBoard board = board();
		assertTrue(edt(() -> board.moveCard(201L, TaskBoard.COLUMN_DOING)));
		assertTrue(edt(() -> board.moveCard(202L, TaskBoard.COLUMN_DOING)));
		assertTrue(edt(() -> board.setWipLimit(TaskBoard.COLUMN_DOING, 1)));
		assertEquals(2, board.cardsFor(TaskBoard.COLUMN_DOING).size());
		assertTrue(texts(board).contains(TaskBoard.limitText("limitExceeded")));
		assertTrue(edt(() -> board.setVisibleTaskIds(List.of(203L))));
		assertFalse(edt(() -> board.moveCard(203L, TaskBoard.COLUMN_DOING)), "hidden cards still count");
		assertFalse(edt(() -> board.setWipLimit(TaskBoard.COLUMN_DOING, 0)));
		assertTrue(edt(() -> board.setWipLimit(TaskBoard.COLUMN_DOING, null)));
		assertTrue(edt(() -> board.moveCard(203L, TaskBoard.COLUMN_DOING)));
		// Setting a limit is one undoable board change.
		assertTrue(edt(() -> board.setWipLimit(TaskBoard.COLUMN_DONE, 5)));
		assertTrue(edt(board::undo));
		assertNull(board.columns().get(2).wipLimit());
	}

	@Test
	void oneDayDelayOfTheLastChainTaskMovesTheFinishByOneDayAndChangesNothing() throws Exception {
		List<String> plan = plan();
		long revision = project.getMutationState().revision();
		long finish = project.getEnd();

		var trial = edt(() -> BoardLimits.tryDelay(project, chain.getLast(), 1));

		assertEquals(finish, trial.finish());
		assertEquals(8L * HOUR, trial.movedMillis());
		assertTrue(trial.trialFinish() > finish);
		assertNull(trial.buffer(), "no applied plan, no buffer effect");
		assertEquals(plan, plan());
		assertEquals(finish, project.getEnd());
		assertFalse(project.needsSaving());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.getUndoController().canUndo());
		TaskBoard board = board();
		String report = edt(() -> board.delayReport(203L, 1));
		assertTrue(report.startsWith(TaskBoard.limitText("delayNothing")), report);
		assertThrows(IllegalArgumentException.class, () -> BoardLimits.tryDelay(project, chain.getLast(), 0));
		assertThrows(IllegalArgumentException.class, () -> BoardLimits.tryDelay(project, chain.getLast(), 1000));
	}

	@Test
	void aTrialWorksInAReadOnlyDocumentAndNotForACompletedTask() throws Exception {
		project.setReadOnly(true);
		try {
			assertEquals(8L * HOUR, edt(() -> BoardLimits.tryDelay(project, chain.getLast(), 1)).movedMillis());
		} finally {
			project.setReadOnly(false);
		}
		edt(() -> { chain.getFirst().setPercentComplete(1.0); return null; });
		assertEquals(BoardLimits.TrialBlock.COMPLETED, BoardLimits.trialBlock(project, chain.getFirst()));
		assertEquals(BoardLimits.TrialBlock.NONE, BoardLimits.trialBlock(project, chain.getLast()));
	}

	@Test
	void showingAndReorderingTheBoardChangesNothing() throws Exception {
		List<String> plan = plan();
		long revision = project.getMutationState().revision();
		var stored = project.getWorkBoardData();

		TaskBoard board = board();
		edt(() -> { board.setOrder(BoardInsight.Order.RECOMMENDED); board.refresh(); return null; });

		assertEquals(plan, plan());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(stored, project.getWorkBoardData());
		assertFalse(project.needsSaving());
		assertFalse(project.getUndoController().canUndo());
		// The successor says why it cannot start.
		String last = board.cardList(TaskBoard.COLUMN_TODO).getModel().getElementAt(2);
		var labels = java.util.ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement");
		assertTrue(last.contains(labels.getString("daily.reason.PREDECESSOR")), last);
	}

	@Test
	void recommendedAndBufferOrdersFollowTheSharedAnalysisOnlyWhenChosen() throws Exception {
		var service = new CriticalChainService();
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		edt(() -> { service.apply(project, null, settings); return null; });
		project.setStatusDate(MONDAY);
		// A higher priority puts the last task first in both derived orders only where the rules say so.
		edt(() -> { chain.getLast().setPriority(900); return null; });
		quiet();
		var recommended = CriticalChainDailyWorkService.capture(project).rows().stream().map(row -> row.taskId()).toList();

		TaskBoard board = board();
		assertEquals(List.of("Step 1", "Step 2", "Step 3"), names(board));
		assertTrue(board.cardList(TaskBoard.COLUMN_TODO).getModel().getElementAt(0)
				.contains(TaskBoard.limitText("buffer.PROJECT", "").strip()), "project buffer on a chain card");
		long revision = project.getMutationState().revision();
		edt(() -> { board.setOrder(BoardInsight.Order.RECOMMENDED); return null; });
		assertEquals(recommended.stream().map(id -> "Step " + (id - 200L)).toList(), names(board));
		edt(() -> { board.setOrder(BoardInsight.Order.BUFFER); return null; });
		assertEquals(3, names(board).size());
		edt(() -> { board.setOrder(BoardInsight.Order.MANUAL); return null; });
		assertEquals(List.of("Step 1", "Step 2", "Step 3"), names(board));
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.needsSaving());

		var trial = edt(() -> BoardLimits.tryDelay(project, chain.getLast(), 1));
		assertNotNull(trial.buffer());
		assertTrue(trial.trialBuffer().consumedMillis() >= trial.buffer().consumedMillis());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.needsSaving());
	}

	private List<String> names(TaskBoard board) {
		var model = board.cardList(TaskBoard.COLUMN_TODO).getModel();
		var result = new ArrayList<String>();
		for (int i = 0; i < model.getSize(); i++) result.add(model.getElementAt(i).split("\n")[0]);
		return result;
	}

	private static List<String> texts(java.awt.Container root) {
		var result = new ArrayList<String>();
		for (var child : root.getComponents()) {
			if (child instanceof javax.swing.JLabel label) result.add(label.getText());
			if (child instanceof java.awt.Container container) result.addAll(texts(container));
		}
		return result;
	}

	private List<String> plan() {
		return project.getTaskList().stream().map((Task task) -> task.getUniqueId() + ":" + task.getStart() + ":"
				+ task.getEnd() + ":" + task.getDuration() + ":" + task.getPercentComplete()).toList();
	}

	private static <T> T edt(Callable<T> action) throws Exception {
		var result = new AtomicReference<T>();
		var failure = new AtomicReference<Exception>();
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
}
