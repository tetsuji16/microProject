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
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Calendar;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.options.CalendarOption;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.RecurringTaskSpec;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

class RecurringTaskInsertionServiceTest {
	@Test
	void insertsSummaryImmediatelyAfterAnchorAndAddsOccurrencesAsChildren() {
		Project project = createProject();
		NodeModel nodeModel = project.getTaskModel();
		NormalTask anchorTask = project.createScriptedTask();
		anchorTask.setName("Anchor");
		Node anchorNode = nodeModel.search(anchorTask);
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Sprint Review",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.DAILY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			2,
			null);

		Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(
			project,
			nodeModel,
			anchorNode,
			project.getUndoController().getEditSupport(),
			spec);

		assertNotNull(summaryNode);
		assertSame(anchorNode.getParent(), summaryNode.getParent());
		assertEquals(anchorNode.getParent().getIndex(anchorNode) + 1, summaryNode.getParent().getIndex(summaryNode));
		assertEquals(spec.getName(), ((NormalTask) summaryNode.getImpl()).getName());
		assertTrue(((NormalTask) summaryNode.getImpl()).isSummary());
		List children = nodeModel.getChildren(summaryNode);
		assertEquals(2, children.size());
		assertEquals(start(2026, Calendar.JUNE, 1), ((NormalTask) ((Node) children.get(0)).getImpl()).getStart());
		assertEquals(start(2026, Calendar.JUNE, 2), ((NormalTask) ((Node) children.get(1)).getImpl()).getStart());
		assertTrue(((NormalTask) ((Node) children.get(1)).getImpl()).getStart()
			> ((NormalTask) ((Node) children.get(0)).getImpl()).getStart());
	}

	@Test
	void insertsAtRootWhenNoAnchorIsProvided() {
		Project project = createProject();
		NodeModel nodeModel = project.getTaskModel();
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Weekly Sync",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.WEEKLY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			3,
			Set.of(Integer.valueOf(Calendar.MONDAY)));

		Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(
			project,
			nodeModel,
			null,
			project.getUndoController().getEditSupport(),
			spec);

		List rootChildren = nodeModel.getChildren((Node) nodeModel.getRoot());
		assertEquals(summaryNode, rootChildren.get(rootChildren.size() - 1));
		assertEquals(3, nodeModel.getChildren(summaryNode).size());
	}

	@Test
	void insertsWithoutUndoSupport() {
		Project project = createProject();
		NodeModel nodeModel = project.getTaskModel();
		RecurringTaskSpec spec = new RecurringTaskSpec(
			"Milestone",
			start(2026, Calendar.JUNE, 1),
			0L,
			RecurringTaskSpec.PatternType.DAILY,
			RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
			0L,
			1,
			null);

		Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(
			project,
			nodeModel,
			null,
			null,
			spec);

		assertNotNull(summaryNode);
		assertEquals(1, nodeModel.getChildren(summaryNode).size());
	}

	/** #2446: occurrences are registered with the document and keep their dates through recalculation, Undo/Redo and MPO reload. */
	@Test
	void weeklyOccurrencesStayRegisteredAndKeepTheirDatesThroughRecalculationUndoAndMpoReload() throws Exception {
		for (long hours : new long[] { 0L, 2L, 8L }) {
			Project project = createProject();
			project.setStartDate(start(2026, Calendar.JUNE, 3));
			NodeModel nodeModel = project.getTaskModel();
			RecurringTaskSpec spec = new RecurringTaskSpec("Weekly review " + hours, start(2026, Calendar.JUNE, 15),
				hours * 3_600_000L, RecurringTaskSpec.PatternType.WEEKLY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES,
				0L, 3, Set.of(Integer.valueOf(Calendar.MONDAY)));
			int before = project.getTaskList().size();

			Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(project, nodeModel, null,
				project.getUndoController().getEditSupport(), spec);

			NormalTask summary = (NormalTask) summaryNode.getImpl();
			List<NormalTask> occurrences = new java.util.ArrayList<>();
			for (Object child : nodeModel.getChildren(summaryNode)) occurrences.add((NormalTask) ((Node) child).getImpl());
			assertEquals(3, occurrences.size());
			assertEquals(before + 4, project.getTaskList().size(), "summary and occurrences are document tasks");
			assertTrue(project.getTaskList().contains(summary));
			long[] expected = { start(2026, Calendar.JUNE, 15), start(2026, Calendar.JUNE, 22), start(2026, Calendar.JUNE, 29) };
			for (int i = 0; i < 3; i++) {
				assertTrue(project.getTaskList().contains(occurrences.get(i)));
				assertSame(summary, occurrences.get(i).getWbsParentTask());
			}
			assertStarts(expected, occurrences, "after insertion, " + hours + "h");
			project.recalculate();
			project.recalculate();
			assertStarts(expected, occurrences, "after recalculation, " + hours + "h");

			project.getUndoController().undo();
			assertEquals(before, project.getTaskList().size(), "Undo removes the summary and every occurrence");
			for (NormalTask occurrence : occurrences) assertTrue(!project.getTaskList().contains(occurrence));
			project.getUndoController().redo();
			assertEquals(before + 4, project.getTaskList().size(), "Redo restores them once");
			project.recalculate();
			assertStarts(expected, occurrences, "after Undo/Redo, " + hours + "h");

			java.io.File file = java.io.File.createTempFile("recurring-2446-", ".mpo");
			file.deleteOnExit();
			try (var output = new java.io.FileOutputStream(file)) {
				new com.microproject.exchange.MpoFileImporter().saveProject(project, output);
			}
			var reader = new com.microproject.exchange.MpoFileImporter();
			reader.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
			Project reopened;
			try (var input = new java.io.FileInputStream(file)) {
				reopened = reader.loadProject(input);
			}
			reopened.recalculate();
			List<NormalTask> reloaded = new java.util.ArrayList<>();
			for (NormalTask occurrence : occurrences)
				reloaded.add((NormalTask) reopened.findByUniqueId(occurrence.getUniqueId()));
			assertStarts(expected, reloaded, "after MPO reload and recalculation, " + hours + "h");
		}
	}

	/** #2446: in a project scheduled from its finish each occurrence starts on its own date (Start No Later Than). */
	@Test
	void occurrencesOfABackwardScheduledProjectDoNotCollapseOntoOneDate() {
		Project project = createProject();
		project.setForward(false);
		project.setFinishDate(start(2026, Calendar.JULY, 31));
		NodeModel nodeModel = project.getTaskModel();
		RecurringTaskSpec spec = new RecurringTaskSpec("Backward review", start(2026, Calendar.JUNE, 15), 2L * 3_600_000L,
			RecurringTaskSpec.PatternType.WEEKLY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, 3,
			Set.of(Integer.valueOf(Calendar.MONDAY)));
		Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(project, nodeModel, null,
			project.getUndoController().getEditSupport(), spec);
		project.recalculate();
		long[] earliest = { start(2026, Calendar.JUNE, 15), start(2026, Calendar.JUNE, 22), start(2026, Calendar.JUNE, 29) };
		List<?> children = nodeModel.getChildren(summaryNode);
		assertEquals(3, children.size());
		long previous = Long.MIN_VALUE;
		for (int i = 0; i < 3; i++) {
			NormalTask occurrence = (NormalTask) ((Node) children.get(i)).getImpl();
			assertTrue(project.getTaskList().contains(occurrence));
			assertEquals(new java.util.Date(earliest[i]), new java.util.Date(occurrence.getStart()), "occurrence " + (i + 1));
			assertTrue(occurrence.getStart() > previous, "occurrences keep their order");
			previous = occurrence.getStart();
		}
	}

	/** #2687: a series scheduled on a chosen base calendar keeps that calendar and its times on every occurrence. */
	@Test
	void seriesOnAChosenCalendarKeepsCalendarAndTimesThroughRecalculationUndoRedoAndMpoReload() throws Exception {
		long hours2 = 2L * 3_600_000L;
		long june3 = start(2030, Calendar.JUNE, 3);
		long june10 = start(2030, Calendar.JUNE, 10);
		long hour = 3_600_000L;

		for (boolean explicit : new boolean[] { false, true }) {
			Project project = createProject();
			// Reloading the previous MPO can replace the calendar registry.
			var night = explicit ? createEveningCalendar() : null;
			NodeModel nodeModel = project.getTaskModel();
			NormalTask other = project.createScriptedTask();
			other.setName("Other task");
			project.recalculate();
			long otherStart = other.getStart();
			var projectCalendar = project.getWorkCalendar();
			RecurringTaskSpec spec = new RecurringTaskSpec("Series 2687", june3, hours2,
				RecurringTaskSpec.PatternType.WEEKLY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, 2,
				Set.of(Integer.valueOf(Calendar.MONDAY)), night);
			int before = project.getTaskList().size();

			Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(project, nodeModel, null,
				project.getUndoController().getEditSupport(), spec);

			List<NormalTask> children = new java.util.ArrayList<>();
			for (Object child : nodeModel.getChildren(summaryNode)) children.add((NormalTask) ((Node) child).getImpl());
			assertEquals(2, children.size());
			long offset = explicit ? 10L * hour : 0L; // 08:00 or 18:00
			long[] starts = { june3 + offset, june10 + offset };
			assertSeries(children, starts, hours2, explicit ? night : null, "after insertion, explicit=" + explicit);
			project.recalculate();
			assertSeries(children, starts, hours2, explicit ? night : null, "after recalculation, explicit=" + explicit);

			project.getUndoController().undo();
			assertEquals(before, project.getTaskList().size(), "one Undo removes the whole series");
			project.getUndoController().redo();
			assertEquals(before + 3, project.getTaskList().size(), "one Redo restores the whole series");
			project.recalculate();
			assertSeries(children, starts, hours2, explicit ? night : null, "after Undo/Redo, explicit=" + explicit);
			assertSame(projectCalendar, project.getWorkCalendar(), "the project calendar is unchanged");
			assertEquals(otherStart, other.getStart(), "another task keeps its schedule");
			assertEquals(null, other.getTaskCalendar());

			java.io.File file = java.io.File.createTempFile("recurring-2687-", ".mpo");
			file.deleteOnExit();
			try (var output = new java.io.FileOutputStream(file)) {
				new com.microproject.exchange.MpoFileImporter().saveProject(project, output);
			}
			var reader = new com.microproject.exchange.MpoFileImporter();
			reader.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
			Project reopened;
			try (var input = new java.io.FileInputStream(file)) {
				reopened = reader.loadProject(input);
			}
			reopened.recalculate();
			List<NormalTask> reloaded = new java.util.ArrayList<>();
			for (NormalTask child : children) reloaded.add((NormalTask) reopened.findByUniqueId(child.getUniqueId()));
			for (int i = 0; i < reloaded.size(); i++) {
				assertEquals(new java.util.Date(starts[i]), new java.util.Date(reloaded.get(i).getStart()),
					"after MPO reload, explicit=" + explicit + ", occurrence " + (i + 1));
				if (explicit) {
					assertNotNull(reloaded.get(i).getTaskCalendar(), "the chosen calendar survives a reload");
					assertEquals(night.getName(), ((com.microproject.model.calendar.WorkingCalendar) reloaded.get(i).getTaskCalendar()).getName());
				} else
					assertEquals(null, reloaded.get(i).getTaskCalendar());
			}
		}
	}

	/** #2686: a biweekly series keeps its dates through recalculation, one Undo/Redo and MPO reload. */
	@Test
	void biweeklySeriesKeepsDatesThroughRecalculationUndoRedoAndMpoReload() throws Exception {
		Project project = createProject();
		NodeModel nodeModel = project.getTaskModel();
		RecurringTaskSpec spec = new RecurringTaskSpec("Biweekly review", start(2030, Calendar.JUNE, 3), 3_600_000L,
			RecurringTaskSpec.PatternType.WEEKLY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, 4,
			Set.of(Integer.valueOf(Calendar.MONDAY), Integer.valueOf(Calendar.WEDNESDAY)), null, 2);
		int before = project.getTaskList().size();

		Node summaryNode = new RecurringTaskInsertionService().insertRecurringTasks(project, nodeModel, null,
			project.getUndoController().getEditSupport(), spec);

		List<NormalTask> occurrences = new java.util.ArrayList<>();
		for (Object child : nodeModel.getChildren(summaryNode)) occurrences.add((NormalTask) ((Node) child).getImpl());
		assertEquals(4, occurrences.size());
		assertEquals(before + 5, project.getTaskList().size());
		long[] expected = { start(2030, Calendar.JUNE, 3), start(2030, Calendar.JUNE, 5),
			start(2030, Calendar.JUNE, 17), start(2030, Calendar.JUNE, 19) };
		assertStarts(expected, occurrences, "after insertion");
		for (int i = 0; i < 4; i++)
			assertEquals(new java.util.Date(expected[i] + 3_600_000L), new java.util.Date(occurrences.get(i).getEnd()));
		project.recalculate();
		assertStarts(expected, occurrences, "after recalculation");

		project.getUndoController().undo();
		assertEquals(before, project.getTaskList().size(), "one Undo removes the whole series");
		project.getUndoController().redo();
		assertEquals(before + 5, project.getTaskList().size(), "one Redo restores it");
		project.recalculate();
		assertStarts(expected, occurrences, "after Undo/Redo");

		java.io.File file = java.io.File.createTempFile("recurring-2686-", ".mpo");
		file.deleteOnExit();
		try (var output = new java.io.FileOutputStream(file)) {
			new com.microproject.exchange.MpoFileImporter().saveProject(project, output);
		}
		var reader = new com.microproject.exchange.MpoFileImporter();
		reader.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());
		Project reopened;
		try (var input = new java.io.FileInputStream(file)) {
			reopened = reader.loadProject(input);
		}
		reopened.recalculate();
		List<NormalTask> reloaded = new java.util.ArrayList<>();
		for (NormalTask occurrence : occurrences)
			reloaded.add((NormalTask) reopened.findByUniqueId(occurrence.getUniqueId()));
		assertStarts(expected, reloaded, "after MPO reload and recalculation");
	}

	private static com.microproject.model.calendar.WorkingCalendar createEveningCalendar() throws Exception {
		com.microproject.model.calendar.WorkingCalendar night =
			com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		// CalendarService rejects duplicate names, including an existing unnamed calendar.
		night.setName("Night series 2687");
		var calendars = com.microproject.model.calendar.CalendarService.getInstance();
		calendars.add(night);
		assertSame(night, com.microproject.model.calendar.CalendarService.findBaseCalendar(night.getName()));
		var evening = new com.microproject.model.calendar.WorkingHours();
		evening.setInterval(0, 18L * 3_600_000L, 22L * 3_600_000L);
		for (int day = java.util.Calendar.MONDAY; day <= java.util.Calendar.FRIDAY; day++) {
			var workDay = new com.microproject.model.calendar.WorkDay();
			workDay.setWorkingHours(evening);
			night.setWeekDay(day - 1, workDay);
		}
		return night;
	}

	@Test
	void seriesOnAMissingCalendarIsRejectedBeforeAnyChange() {
		Project project = createProject();
		int before = project.getTaskList().size();
		RecurringTaskSpec spec = new RecurringTaskSpec("Missing calendar", start(2030, Calendar.JUNE, 3), 0L,
			RecurringTaskSpec.PatternType.DAILY, RecurringTaskSpec.RangeType.END_AFTER_OCCURRENCES, 0L, 2, null,
			com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance());
		org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
			() -> new RecurringTaskInsertionService().insertRecurringTasks(project, project.getTaskModel(), null,
				project.getUndoController().getEditSupport(), spec));
		assertEquals(before, project.getTaskList().size());
	}

	private static void assertSeries(List<NormalTask> children, long[] starts, long duration,
			com.microproject.model.calendar.WorkingCalendar calendar, String when) {
		for (int i = 0; i < children.size(); i++) {
			NormalTask child = children.get(i);
			assertEquals(new java.util.Date(starts[i]), new java.util.Date(child.getStart()), when + ", start " + (i + 1));
			assertEquals(new java.util.Date(starts[i] + duration), new java.util.Date(child.getEnd()), when + ", finish " + (i + 1));
			assertSame(calendar, child.getTaskCalendar(), when + ", calendar " + (i + 1));
		}
	}

	private static void assertStarts(long[] expected, List<NormalTask> tasks, String when) {
		for (int i = 0; i < expected.length; i++)
			assertEquals(new java.util.Date(expected[i]), new java.util.Date(tasks.get(i).getStart()), when + ", occurrence " + (i + 1));
	}

	private Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool resourcePool = ResourcePool.createRourcePool("recurring-test", undoController);
		Project project = Project.createProject(resourcePool, undoController);
		project.initialize(false, false);
		// #1831: the recurrences use June 2026 dates; start the project on Monday 2026-06-01, not the run date.
		project.setStartDate(DateTime.calendarInstance(2026, Calendar.JUNE, 1).getTimeInMillis());
		return project;
	}

	private long start(int year, int month, int dayOfMonth) {
		return CalendarOption.getInstance().makeValidStart(
			DateTime.calendarInstance(year, month, dayOfMonth).getTimeInMillis(),
			true);
	}
}
