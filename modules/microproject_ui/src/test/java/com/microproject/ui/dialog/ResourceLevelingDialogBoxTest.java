/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.time.Instant;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.BookingType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.undo.DataFactoryUndoController;

@ResourceLock(Resources.TIME_ZONE)
class ResourceLevelingDialogBoxTest {
	@ParameterizedTest
	@ValueSource(strings = { "GMT", "Asia/Tokyo" })
	void previewKeepsBothStartColumnsOnTheProjectClock(String zone) throws Exception {
		var previous = TimeZone.getDefault();
		try {
			TimeZone.setDefault(TimeZone.getTimeZone(zone));
			var model = new ResourceLevelingDialogBox.ChangeTableModel();
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("preview", undo);
			pool.setLocal(true);
			var project = Project.createProject(pool, undo);
			project.initialize(false, false);
			long start = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();
			project.setStartDate(start);
			var resource = pool.newResourceInstance();
			resource.setName("Shared");
			resource.setBookingTypeKind(BookingType.Kind.COMMITTED);
			for (String name : new String[] { "First", "Second" }) {
				var task = (NormalTask)project.createLocalTaskNode(null).getImpl();
				task.setName(name);
				task.getCurrentSchedule().setStart(start);
				task.setDuration(("First".equals(name) ? 4L : 1L) * 8L * 3_600_000L);
				if ("First".equals(name)) task.setPriority(900);
				AssignmentService.getInstance().newAssignment(task, resource, 1.0, 0L, this);
			}
			project.recalculate();
			var service = new CriticalChainService();
			var settings = new CriticalChainService.Settings();
			settings.setEnabled(true);
			for (boolean assignments : new boolean[] { true, false }) {
				settings.setLevelAssignments(assignments);
				var plan = service.preview(project, null, settings).levelingPlan();
				// Issue #2352: the only assignment's delay is stored on its task in both modes.
				assertEquals(1, plan.changes().size());
				assertEquals(0, plan.assignmentChanges().size());
				model.setPlan(plan);
				assertEquals(1, model.getRowCount());
				assertEquals("2026-12-21 08:00", model.getValueAt(0, 1));
				assertEquals("2026-12-25 08:00", model.getValueAt(0, 2));
				plan.assertCurrent();
				model.setPlan(null);
				assertEquals(0, model.getRowCount());
			}
			long late = Instant.parse("2026-12-21T17:00:00Z").toEpochMilli();
			assertEquals("2026-12-21 17:00", ResourceLevelingDialogBox.ChangeTableModel.startText(late));
			var empty = service.preview(project, java.util.List.of(), settings).levelingPlan();
			assertFalse(empty.hasChanges());
			model.setPlan(empty);
			assertEquals(0, model.getRowCount());
		} finally {
			TimeZone.setDefault(previous);
		}
	}

	@Test
	void inputSummaryReadsLocalTaskActualsWithoutCreatingCcpmState() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("actuals", undo);
		pool.setLocal(true);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var done = (NormalTask) project.createLocalTaskNode(null).getImpl();
		project.createLocalTaskNode(null);
		long finish = Instant.parse("2026-12-21T17:00:00Z").toEpochMilli();
		// A new task starts at the current date; pin it so the fixed actual finish is never
		// before the start (the setter would clamp it to the start, making the test date-dependent).
		done.getCurrentSchedule().setStart(Instant.parse("2026-12-21T08:00:00Z").toEpochMilli());
		done.setActualFinish(finish);
		assertEquals(finish, done.getActualFinish());
		var service = new CriticalChainService();
		assertEquals(java.text.MessageFormat.format(UsabilityStrings.text("ccpm.planInputs"),
			1, 1, "2026-12-21", UsabilityStrings.text("ccpm.planNoDate")),
			ResourceLevelingDialogBox.projectInputsText(project, service.findBaseline(project)));
		assertNull(service.findSettings(project));
		assertNull(service.findBaseline(project));
	}

	@Test
	void emptyResourceSelectionUsesTheSameAllResourceScopeForPreviewAndApply() {
		// #2344: Preview and Apply both read the list through resourceScope, so an
		// empty selection can never mean "no resources" for Apply alone.
		assertNull(ResourceLevelingDialogBox.resourceScope(java.util.List.of()));
		assertNull(ResourceLevelingDialogBox.resourceScope(null));
		java.util.List<com.microproject.model.resource.Resource> explicit = java.util.List.of(
			ResourcePool.createRourcePool("scope", new DataFactoryUndoController()).newResourceInstance());
		assertSame(explicit, ResourceLevelingDialogBox.resourceScope(explicit));
	}
}
