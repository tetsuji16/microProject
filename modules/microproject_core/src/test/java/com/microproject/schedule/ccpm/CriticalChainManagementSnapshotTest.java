/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class CriticalChainManagementSnapshotTest {
	private static final long DAY = 86_400_000L;

	@Test
	void derivedFieldsAreRegisteredReadOnlyAndHaveEnglishAndJapaneseLabels() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project(), "One task", fixture.project().getStart(), DAY);
		for (String id : CriticalChainManagementFields.OPTIONAL_FIELD_IDS) {
			Field field = Configuration.getFieldFromId(id);
			assertNotNull(field, id);
			assertTrue(field.isReadOnly(), id);
			field.getValue(task);
		}
		assertNotNull(Configuration.getFieldFromId(CriticalChainManagementFields.STATUS_FIELD_ID));
		assertEquals(List.of("Field.id", "Field.name", "Field.duration", "Field.finish", "Field.actualFinish"),
			CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS);
		ResourceBundle english = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.US,
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
		ResourceBundle japanese = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE);
		assertEquals("CCPM Status", english.getString(CriticalChainManagementFields.STATUS_FIELD_ID));
		assertEquals("CCPM \u72b6\u614b", japanese.getString(CriticalChainManagementFields.STATUS_FIELD_ID));
	}

	@Test
	void captureAndPublishKeepsReadOnlyRowsAndSummaryWithoutChangingProjectRevision() {
		Fixture fixture = fixture();
		NormalTask task = task(fixture.project(), "One task", fixture.project().getStart(), DAY);
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project()).setEnabled(true);
		service.settings(fixture.project()).setBufferFraction(0.5D);
		service.apply(fixture.project(), null);
		long revision = fixture.project().getMutationState().revision();

		CriticalChainManagementSnapshot snapshot = CriticalChainManagementSnapshot.capture(fixture.project(), service);
		CriticalChainManagementSnapshot.publish(fixture.project(), snapshot);

		assertEquals(revision, fixture.project().getMutationState().revision());
		assertSame(snapshot, CriticalChainManagementSnapshot.current(fixture.project()));
		assertTrue(snapshot.summary().applied());
		assertEquals(0D, snapshot.summary().progressPercent());
		assertEquals(0D, snapshot.summary().bufferConsumptionPercent());
		assertTrue(snapshot.row(task.getUniqueId()).criticalChain());
		assertTrue(snapshot.row(task.getUniqueId()).unfinished());
		assertNull(snapshot.row(task.getUniqueId()).resourceConflictCount(), "no assignment means conflicts are not assessed");
		Field status = Configuration.getFieldFromId(CriticalChainManagementFields.STATUS_FIELD_ID);
		assertEquals(task.getCcpmManagementStatus(), status.getValue(task));
		assertTrue(status.isReadOnly(task, null));

		fixture.project().runModelMutation(begin -> {
			begin.run();
			task.setName("Changed after snapshot");
			return true;
		});
		assertNull(CriticalChainManagementSnapshot.current(fixture.project()), "a model edit invalidates the cached projection");
		assertEquals(revision + 1, fixture.project().getMutationState().revision());
	}

	@Test
	void replayPointValuesAreAttachedToEveryTaskInTheSameCompletionGroupAndResourceConflictsAreSymmetric() {
		Fixture fixture = fixture();
		NormalTask first = task(fixture.project(), "First", fixture.project().getStart(), DAY);
		NormalTask second = task(fixture.project(), "Second", fixture.project().getStart(), DAY);
		ResourceImpl resource = fixture.project().getResourcePool().newResourceInstance();
		resource.setName("Shared");
		AssignmentService.getInstance().newAssignment(first, resource, 1D, 0L, this);
		AssignmentService.getInstance().newAssignment(second, resource, 1D, 0L, this);
		fixture.project().recalculate();
		CriticalChainService service = new CriticalChainService();
		service.settings(fixture.project()).setEnabled(true);
		service.settings(fixture.project()).setBufferFraction(0.5D);
		service.apply(fixture.project(), List.of(resource));
		first.setActualFinish(first.getEnd());
		// Planned after First, so it was started early: that start is recorded before the shared finish.
		second.setActualStart(first.getStart());
		second.setActualFinish(first.getActualFinish());
		CriticalChainManagementSnapshot snapshot = CriticalChainManagementSnapshot.capture(fixture.project(), service);

		var firstRow = snapshot.row(first.getUniqueId());
		var secondRow = snapshot.row(second.getUniqueId());
		assertEquals(firstRow.bufferConsumedMillis(), secondRow.bufferConsumedMillis());
		assertEquals(firstRow.bufferRemainingMillis(), secondRow.bufferRemainingMillis());
		assertEquals(firstRow.bufferDeltaMillis(), secondRow.bufferDeltaMillis());
		assertEquals(1, firstRow.resourceConflictCount());
		assertEquals(1, secondRow.resourceConflictCount());
		assertEquals(List.of(second.getUniqueId()), firstRow.competingTaskIds());
		assertEquals(List.of(first.getUniqueId()), secondRow.competingTaskIds());
	}

	private static Fixture fixture() {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("ccpm-management-test", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		return new Fixture(project);
	}

	private static NormalTask task(Project project, String name, long start, long duration) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.getCurrentSchedule().setStart(start);
		task.setDuration(duration);
		project.recalculate();
		return task;
	}

	private record Fixture(Project project) { }
}
