/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.myday;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.datatype.Duration;
import com.microproject.exchange.WorkBoardCodec;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DailyWorkPlanner;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.State;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/**
 * MyDay coverage (#4062): only the selected assignee's work is shown, a date change
 * switches only the manual today list while incomplete overdue work stays, the shared
 * #4053 situation day and reasons drive the start decision, and viewing or editing
 * My Day never writes task dates or progress.
 */
@ResourceLock(Resources.LOCALE)
class MyDayTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long DAY = 24L * HOUR;

	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private Project project;
	private Resource dev;
	private Resource qa;
	private NormalTask overdue;
	private NormalTask today;
	private NormalTask done;
	private NormalTask blocked;
	private NormalTask future;
	private NormalTask other;

	@BeforeEach
	void setUp() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("my-day-test", undo);
		project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setLocal(true);
		long start = Instant.parse("2030-05-27T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		project.restoreStatusDate(MONDAY);
		dev = pool.newResourceInstance();
		dev.setName("開発者");
		pool.setResourceUniqueId(dev, 201L);
		qa = pool.newResourceInstance();
		qa.setName("テスト担当");
		pool.setResourceUniqueId(qa, 202L);

		overdue = task("遅れ設計", 101L, MONDAY - 3 * DAY, 8 * HOUR, 0.5);
		today = task("本日レビュー", 102L, MONDAY, 8 * HOUR, 0.0);
		done = task("完了済み", 103L, MONDAY - 4 * DAY, 8 * HOUR, 1.0);
		blocked = task("後続作業", 104L, MONDAY + DAY, 8 * HOUR, 0.0);
		future = task("将来作業", 105L, MONDAY + 3 * DAY, 8 * HOUR, 0.0);
		other = task("他担当作業", 106L, MONDAY, 8 * HOUR, 0.0);

		assign(overdue, dev);
		assign(today, dev);
		assign(done, dev);
		assign(blocked, dev);
		assign(future, dev);
		assign(other, qa);
		DependencyService.getInstance().newDependency(today, blocked, DependencyType.Kind.FS, 0L, this);
		project.recalculate();
		project.setUniqueId(741852963L);
		project.getUndoController().clear();
		project.setDirty(false);
		project.setGroupDirty(false);
		opened.open(project);
	}

	private NormalTask task(String name, long uid, long start, long duration, double percent) {
		NormalTask created = (NormalTask) project.createLocalTaskNode(null).getImpl();
		created.setName(name);
		created.setUniqueId(uid);
		created.getCurrentSchedule().setStart(start);
		created.setMustStartOn(start);
		created.setDuration(Duration.millis(duration));
		if (percent > 0.0) created.setPercentComplete(percent);
		return created;
	}

	private void assign(NormalTask task, Resource resource) {
		AssignmentService.getInstance().newAssignment(task, resource, 1.0D, 0L, this);
	}

	@Test
	void onlyAssignedWorkIsShownAndDateChangeSwitchesOnlyTheManualList() throws Exception {
		MyDay myDay = edt(() -> new MyDay(project));
		edt(() -> myDay.selectAssignee(201L));
		assertEquals(201L, myDay.assigneeId());
		assertEquals(List.of("遅れ設計", "本日レビュー", "完了済み", "後続作業", "将来作業"),
				names(myDay.myTasks()), "other assignee work must not be mixed in");
		assertEquals(List.of("遅れ設計"), names(myDay.overdueTasks()),
				"only unfinished work before the situation day is overdue");
		assertEquals(List.of("本日レビュー"), names(myDay.dueTodayTasks()));

		assertTrue(edt(() -> myDay.addToToday(101L)));
		assertTrue(edt(() -> myDay.addToToday(102L)));
		assertFalse(edt(() -> myDay.addToToday(106L)), "work of another assignee cannot be added");
		assertFalse(edt(() -> myDay.addToToday(101L)), "a task is added once");
		assertEquals(List.of("遅れ設計", "本日レビュー"), names(myDay.todayTasks()));
		assertTrue(edt(() -> myDay.moveToday(102L, -1)));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));
		assertFalse(edt(() -> myDay.moveToday(102L, -1)), "the first row has no row above");

		// Change the day: only the manual list switches, incomplete overdue work stays.
		edt(() -> myDay.setDate(myDay.situationDate().plusDays(1)));
		assertTrue(myDay.todayTasks().isEmpty(), "another day has its own manual list");
		assertEquals(List.of("遅れ設計"), names(myDay.overdueTasks()), "incomplete overdue work remains");
		assertEquals(List.of("本日レビュー"), names(myDay.dueTodayTasks()));
		assertTrue(edt(() -> myDay.addToToday(101L)));
		assertEquals(List.of("遅れ設計"), names(myDay.todayTasks()));
		edt(() -> myDay.setDate(myDay.situationDate()));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));

		// Another assignee sees only their own work and cannot add this assignee's work.
		edt(() -> myDay.selectAssignee(202L));
		assertEquals(List.of("他担当作業"), names(myDay.myTasks()));
		assertTrue(myDay.overdueTasks().isEmpty());
		assertEquals(List.of("他担当作業"), names(myDay.dueTodayTasks()));
		assertTrue(myDay.todayTasks().isEmpty());
		assertFalse(edt(() -> myDay.addToToday(101L)), "another assignee's task stays out");
		edt(() -> myDay.selectAssignee(201L));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));
		assertEquals(List.of("遅れ設計"), names(myDay.overdueTasks()));
	}

	@Test
	void manualListUndoRedoAndReloadKeepTheStoredOrder() throws Exception {
		MyDay myDay = edt(() -> new MyDay(project));
		edt(() -> myDay.selectAssignee(201L));
		assertTrue(edt(() -> myDay.addToToday(101L)));
		assertTrue(edt(() -> myDay.addToToday(102L)));
		assertTrue(edt(() -> myDay.moveToday(102L, -1)));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));

		assertTrue(edt(myDay::undo));
		assertEquals(List.of("遅れ設計", "本日レビュー"), names(myDay.todayTasks()));
		assertTrue(edt(myDay::redo));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));
		assertTrue(edt(() -> myDay.removeFromToday(101L)));
		assertEquals(List.of("本日レビュー"), names(myDay.todayTasks()));
		assertTrue(edt(myDay::undo));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));

		// Save and reload through the MPO sidecar codec: the manual list matches.
		byte[] saved = WorkBoardCodec.write(project.getWorkBoardData());
		edt(() -> { project.setWorkBoardData(null); return null; });
		WorkBoardCodec.restore(project, saved);
		MyDay reloaded = edt(() -> new MyDay(project));
		edt(() -> reloaded.selectAssignee(201L));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(reloaded.todayTasks()));
		assertTrue(edt(reloaded::undo));
		assertEquals(List.of("遅れ設計", "本日レビュー"), names(reloaded.todayTasks()));
		assertTrue(edt(reloaded::redo));
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(reloaded.todayTasks()));
	}

	@Test
	void sharedSituationDayStartDecisionReasonsAndConsumptionOrder() throws Exception {
		MyDay myDay = edt(() -> new MyDay(project));
		edt(() -> myDay.selectAssignee(201L));
		assertEquals(LocalDate.of(2030, 6, 3), myDay.situationDate(),
				"the situation day comes from the shared CCPM daily work view");
		assertEquals(State.READY, myDay.stateOf(today));
		assertEquals(State.ADJUST, myDay.stateOf(future));
		assertEquals(List.of("遅れ設計", "本日レビュー"), names(myDay.recommendedTasks()),
				"recommended work keeps the default CCPM order");

		assertEquals(State.ADJUST, myDay.stateOf(blocked));
		List<String> warnings = myDay.predecessorWarnings(blocked);
		assertFalse(warnings.isEmpty(), "an unfinished predecessor is a warning");
		assertTrue(myDay.recommendationReason(blocked).contains(warnings.getFirst()));
		assertTrue(myDay.recommendationReason(today).length() > 0);

		List<String> recommended = names(myDay.recommendedTasks());
		List<String> one = names(myDay.consumptionOrder(1));
		List<String> two = names(myDay.consumptionOrder(2));
		assertEquals(List.of("遅れ設計"), one, "the WIP limit keeps the earliest due work");
		assertEquals(List.of("遅れ設計", "本日レビュー"), two);
		assertEquals(recommended, two, "the alternative order is shown separately from the default order");
		assertFalse(names(myDay.consumptionOrder(0)).contains("本日レビュー"));
	}

	@Test
	void tabsAndReasonsFollowJapaneseEnglishAndGerman() throws Exception {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.JAPAN);
			Messages.reset();
			ResourceBundle.clearCache();
			MyDay ja = edt(() -> new MyDay(project));
			assertEquals(List.of("ホーム", "マイタスク", "今日の予定"), ja.tabTitles());
			assertTrue(ja.recommendationReason(today).contains("着手可能"), ja.recommendationReason(today));
			assertTrue(ja.predecessorWarnings(blocked).getFirst().contains("先行"));

			Locale.setDefault(Locale.US);
			Messages.reset();
			ResourceBundle.clearCache();
			MyDay en = edt(() -> new MyDay(project));
			assertEquals(List.of("Home", "My Tasks", "Today's Schedule"), en.tabTitles());
			assertTrue(en.recommendationReason(today).contains("Ready"), en.recommendationReason(today));
			assertTrue(en.predecessorWarnings(blocked).getFirst().contains("Predecessor"));

			Locale.setDefault(Locale.GERMANY);
			Messages.reset();
			ResourceBundle.clearCache();
			MyDay de = edt(() -> new MyDay(project));
			assertEquals(List.of("Start", "Meine Aufgaben", "Heutiger Plan"), de.tabTitles());
			assertTrue(de.recommendationReason(today).contains("Startbereit"), de.recommendationReason(today));
		} finally {
			Locale.setDefault(previous);
			Messages.reset();
			ResourceBundle.clearCache();
		}
	}

	@Test
	void viewingAndEditingMyDayNeverChangesThePlan() throws Exception {
		List<Long> openedTasks = new ArrayList<>();
		List<String> planBefore = plan();
		MyDay myDay = edt(() -> new MyDay(project, taskId -> openedTasks.add(Long.valueOf(taskId))));
		edt(() -> myDay.selectAssignee(201L));
		edt(() -> myDay.setDate(myDay.situationDate().plusDays(2)));
		edt(() -> myDay.setDate(myDay.situationDate()));
		edt(() -> { myDay.recommendedTasks(); myDay.consumptionOrder(MyDay.DEFAULT_WIP_LIMIT); return null; });
		edt(() -> { myDay.stateOf(today); myDay.recommendationReason(today); myDay.predecessorWarnings(blocked); return null; });
		assertTrue(edt(() -> myDay.addToToday(101L)));
		assertTrue(edt(() -> myDay.addToToday(102L)));
		assertTrue(edt(() -> myDay.moveToday(102L, -1)));
		assertTrue(edt(() -> myDay.removeFromToday(101L)));
		edt(myDay::undo);
		edt(myDay::redo);
		edt(() -> { myDay.openTask(102L); return null; });
		assertEquals(List.of(102L), openedTasks);
		assertEquals(planBefore, plan(), "My Day must not change task dates, duration or progress");
	}

	@Test
	void buttonsAndEveryHomeListDriveTheSameActionsAsTheApi() throws Exception {
		List<Long> openedTasks = new ArrayList<>();
		MyDay myDay = edt(() -> new MyDay(project, taskId -> openedTasks.add(Long.valueOf(taskId))));
		edt(() -> myDay.selectAssignee(201L));
		JList<?> myTasksList = edt(() -> component(myDay, "myDayList-MyDay.myTasks", JList.class));
		JList<?> todayList = edt(() -> component(myDay, "myDayList-MyDay.todayList", JList.class));
		JList<?> overdueList = edt(() -> component(myDay, "myDayList-MyDay.overdue", JList.class));
		JList<?> recommendedList = edt(() -> component(myDay, "myDayList-MyDay.recommended", JList.class));
		assertNotNull(myTasksList);
		assertNotNull(todayList);
		assertNotNull(overdueList);
		assertNotNull(recommendedList);

		// Buttons on My Tasks and Today's schedule change the manual list.
		edt(() -> { myTasksList.setSelectedIndex(0); component(myDay, "myDayAddToToday", JButton.class).doClick(); });
		edt(() -> { myTasksList.setSelectedIndex(1); component(myDay, "myDayAddToToday", JButton.class).doClick(); });
		assertEquals(List.of("遅れ設計", "本日レビュー"), names(myDay.todayTasks()));
		edt(() -> { todayList.setSelectedIndex(1); component(myDay, "myDayMoveUp", JButton.class).doClick(); });
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()));
		assertEquals(0, todayList.getSelectedIndex(), "the moved row stays selected");
		edt(() -> component(myDay, "myDayOpenFromToday", JButton.class).doClick());
		edt(() -> { todayList.setSelectedIndex(1); component(myDay, "myDayMoveDown", JButton.class).doClick(); });
		assertEquals(List.of("本日レビュー", "遅れ設計"), names(myDay.todayTasks()), "the last row cannot move down");
		edt(() -> { todayList.setSelectedIndex(0); component(myDay, "myDayRemove", JButton.class).doClick(); });
		assertEquals(List.of("遅れ設計"), names(myDay.todayTasks()));

		// Every Home list opens its selected row: button, double click and Enter.
		edt(() -> { overdueList.setSelectedIndex(0); component(myDay, "myDayOpenFromHome", JButton.class).doClick(); });
		edt(() -> { recommendedList.setSelectedIndex(1); component(myDay, "myDayOpenFromHome", JButton.class).doClick(); });
		edt(() -> overdueList.dispatchEvent(new MouseEvent(overdueList, MouseEvent.MOUSE_CLICKED, 0L, 0, 5, 5,
				2, false, MouseEvent.BUTTON1)));
		edt(() -> { recommendedList.setSelectedIndex(0); recommendedList.getActionMap().get("myDayOpen")
				.actionPerformed(new ActionEvent(recommendedList, ActionEvent.ACTION_PERFORMED, "myDayOpen")); });
		assertEquals(List.of(102L, 101L, 102L, 101L, 101L), openedTasks);

		// Read-only work disables the edit buttons and blocks changes from them.
		edt(() -> { project.setReadOnly(true); myDay.refresh(); });
		assertFalse(edt(() -> component(myDay, "myDayAddToToday", JButton.class).isEnabled()));
		assertFalse(edt(() -> component(myDay, "myDayMoveUp", JButton.class).isEnabled()));
		assertFalse(edt(() -> component(myDay, "myDayMoveDown", JButton.class).isEnabled()));
		assertFalse(edt(() -> component(myDay, "myDayRemove", JButton.class).isEnabled()));
		edt(() -> { myTasksList.setSelectedIndex(0); component(myDay, "myDayAddToToday", JButton.class).doClick(); });
		assertEquals(List.of("遅れ設計"), names(myDay.todayTasks()), "read-only work keeps the manual list");
	}

	@SuppressWarnings("unchecked")
	private static <T extends Component> T component(Container root, String name, Class<T> type) {
		for (Component child : root.getComponents()) {
			if (name.equals(child.getName()) && type.isInstance(child)) return (T) child;
			if (child instanceof Container container) {
				T found = component(container, name, type);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static List<String> names(List<Task> tasks) {
		return tasks.stream().map(Task::getName).toList();
	}

	private List<String> plan() {
		return project.getTaskList().stream()
				.map(task -> task.getUniqueId() + ":" + task.getStart() + ":" + task.getEnd() + ":"
						+ task.getDuration() + ":" + task.getPercentComplete())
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

	private static void edt(Runnable action) throws Exception {
		AtomicReference<Exception> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				action.run();
			} catch (Exception error) {
				failure.set(error);
			}
		});
		if (failure.get() != null) throw failure.get();
	}
}
