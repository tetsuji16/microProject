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
import com.microproject.ui.dialog.UsabilityStrings;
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

		// Three 8 h tasks in series from Mon 2030-06-03 end Wed 06-05 17:00; one more day ends Thu 06-06.
		assertEquals(Instant.parse("2030-06-05T17:00:00Z").toEpochMilli(), finish);
		assertEquals(finish, trial.finish());
		assertEquals(Instant.parse("2030-06-06T17:00:00Z").toEpochMilli(), trial.trialFinish());
		assertEquals(8L * HOUR, trial.movedMillis());
		assertNull(trial.buffer(), "no applied plan, no buffer effect");
		assertEquals(plan, plan());
		assertEquals(finish, project.getEnd());
		assertFalse(project.needsSaving());
		assertEquals(revision, project.getMutationState().revision());
		assertFalse(project.getUndoController().canUndo());
		TaskBoard board = board();
		String report = edt(() -> board.delayReport(203L, 1));
		assertEquals(report("delayNoBuffer"), report);
		assertThrows(IllegalArgumentException.class, () -> BoardLimits.tryDelay(project, chain.getLast(), 0));
		assertThrows(IllegalArgumentException.class, () -> BoardLimits.tryDelay(project, chain.getLast(), 1000));
	}

	@Test
	void oneDayDelayConsumesEightHoursOfTheAppliedProjectBuffer() throws Exception {
		var service = new CriticalChainService();
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		edt(() -> { service.apply(project, null, settings); return null; });
		project.setStatusDate(MONDAY);
		quiet();
		List<String> plan = plan();

		var trial = edt(() -> BoardLimits.tryDelay(project, chain.getLast(), 1));

		// The buffer is half of the 24 h chain. The finish one day late uses 8 of its 12 h.
		assertEquals(new BoardLimits.ProjectBuffer(12L * HOUR, 0L, 12L * HOUR), trial.buffer());
		assertEquals(new BoardLimits.ProjectBuffer(12L * HOUR, 8L * HOUR, 4L * HOUR), trial.trialBuffer());
		TaskBoard board = board();
		// 8 / 12 = 66.7 %, shown as 67 %.
		assertEquals(report("delayBuffer", UsabilityStrings.ccpmDuration(12L * HOUR),
				UsabilityStrings.ccpmDuration(4L * HOUR), "0%", "67%"), edt(() -> board.delayReport(203L, 1)));
		assertEquals(plan, plan());
		assertFalse(project.needsSaving());
		assertFalse(project.getUndoController().canUndo());
	}

	/** The whole report of a one day delay of the last step, with the given buffer line. */
	private static String report(String bufferKey, Object... buffer) {
		return TaskBoard.limitText("delayNothing") + "\n\n"
				+ TaskBoard.limitText("delayCase", "Step 3", "1") + "\n"
				+ TaskBoard.limitText("delayFinish", "2030-06-05", "2030-06-06", UsabilityStrings.ccpmDuration(8L * HOUR))
				+ "\n" + TaskBoard.limitText(bufferKey, buffer);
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

		TaskBoard board = board();
		assertEquals(List.of("Step 1", "Step 2", "Step 3"), names(board));
		assertTrue(board.cardList(TaskBoard.COLUMN_TODO).getModel().getElementAt(0)
				.contains(TaskBoard.limitText("buffer.PROJECT", "").strip()), "project buffer on a chain card");
		long revision = project.getMutationState().revision();
		edt(() -> { board.setOrder(BoardInsight.Order.RECOMMENDED); return null; });
		// Only step 1 can start; the two blocked steps follow in the shared order, where the priority counts.
		assertEquals(List.of("Step 1", "Step 3", "Step 2"), names(board));
		edt(() -> { board.setOrder(BoardInsight.Order.BUFFER); return null; });
		// One project buffer for the whole chain, so the earlier due date decides between the blocked steps.
		assertEquals(List.of("Step 1", "Step 2", "Step 3"), names(board));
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

	@Test
	void startableWorkComesBeforeBlockedAndFinishedWorkInBothOrders() throws Exception {
		var active = addTask(204L, "Active");
		var service = new CriticalChainService();
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		edt(() -> { service.apply(project, null, settings); return null; });
		// Tuesday, so that the step after the finished one can start.
		project.setStatusDate(MONDAY + 24L * HOUR);
		edt(() -> {
			chain.get(0).setPriority(900);
			chain.get(2).setPriority(800);
			chain.get(1).setPriority(100);
			chain.get(0).setPercentComplete(1.0);
			active.setPercentComplete(0.5);
			return null;
		});
		var states = new java.util.HashMap<Long, CriticalChainDailyWorkService.State>();
		CriticalChainDailyWorkService.capture(project).rows().forEach(row -> states.put(row.taskId(), row.state()));
		assertEquals(java.util.Map.of(201L, CriticalChainDailyWorkService.State.DONE,
				202L, CriticalChainDailyWorkService.State.READY, 203L, CriticalChainDailyWorkService.State.ADJUST,
				204L, CriticalChainDailyWorkService.State.ACTIVE), states);

		var insight = edt(() -> BoardInsight.capture(project));
		var tasks = new ArrayList<Task>(chain);
		tasks.add(active);
		assertEquals(List.of(202L, 204L, 203L, 201L), ids(insight.sort(tasks, BoardInsight.Order.RECOMMENDED)));
		assertTrue(insight.hasBuffers());
		// No buffer is consumed yet, so the earlier due date goes first among the startable steps.
		assertEquals(List.of(204L, 202L, 203L, 201L), ids(insight.sort(tasks, BoardInsight.Order.BUFFER)));
	}

	@Test
	void choosingAnOrderInTheBoxKeepsItThroughUndoAndOnlySortsAgain() throws Exception {
		var service = new CriticalChainService();
		var settings = new CriticalChainService.Settings();
		settings.setEnabled(true);
		edt(() -> { service.apply(project, null, settings); return null; });
		TaskBoard board = board();
		var box = (javax.swing.JComboBox<?>) find(board, "taskBoardOrder");
		assertEquals(3, box.getItemCount(), "manual, recommended and buffer order");
		int analyses = board.analyses;

		edt(() -> { box.setSelectedIndex(1); return null; });
		assertEquals(analyses, board.analyses, "another order needs no new analysis");
		edt(() -> { board.refresh(); return null; });
		assertEquals(analyses, board.analyses, "an unchanged document needs no new analysis");

		assertTrue(edt(board::undo), "undo the application of the plan");
		assertEquals(2, box.getItemCount(), "no buffers, no buffer order, no duplicates");
		assertEquals(1, box.getSelectedIndex());
		assertEquals(TaskBoard.limitText("order.RECOMMENDED"), box.getSelectedItem().toString());
		assertTrue(edt(board::redo));
		assertEquals(3, box.getItemCount());
		assertEquals(1, box.getSelectedIndex());
	}

	@Test
	void theAnalysisIsRenewedWhenTheStatusDateChangesWithoutANewRevision() throws Exception {
		project.setStatusDate(MONDAY);
		TaskBoard board = board();
		int analyses = board.analyses;
		project.setStatusDate(MONDAY + 7L * 24L * HOUR);
		edt(() -> { board.refresh(); return null; });
		assertEquals(analyses + 1, board.analyses);
	}

	@Test
	void anElapsedDurationIsRefusedAndAnEstimatedOneIsTried() throws Exception {
		var last = chain.getLast();
		edt(() -> { last.setDuration(Duration.setAsEstimated(8L * HOUR, true)); project.recalculate(); return null; });
		assertEquals(8L * HOUR, edt(() -> BoardLimits.tryDelay(project, last, 1)).movedMillis());
		assertTrue(last.isEstimated());

		edt(() -> { last.setDuration(Duration.getInstance(2, com.microproject.datatype.TimeUnit.ELAPSED_DAYS)); return null; });
		assertEquals(BoardLimits.TrialBlock.UNSUPPORTED, BoardLimits.trialBlock(project, last));
		assertThrows(IllegalArgumentException.class, () -> BoardLimits.tryDelay(project, last, 1));
		TaskBoard board = board();
		assertEquals(TaskBoard.limitText("delayUnsupported"), edt(() -> board.delayReport(203L, 1)));
	}

	private NormalTask addTask(long id, String name) throws Exception {
		return edt(() -> {
			var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName(name);
			task.setUniqueId(id);
			task.setDuration(Duration.millis(8L * HOUR));
			project.recalculate();
			return task;
		});
	}

	private static List<Long> ids(List<Task> tasks) {
		return tasks.stream().map(Task::getUniqueId).toList();
	}

	private static java.awt.Component find(java.awt.Container root, String name) {
		for (var child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof java.awt.Container container) {
				var found = find(container, name);
				if (found != null) return found;
			}
		}
		return null;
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
