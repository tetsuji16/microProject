/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import com.microproject.datatype.Rate;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.costing.Accrual;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.field.FieldContext;
import org.junit.jupiter.api.Test;

class ManualActualCostTest {
	private static final long HOUR = 3_600_000L;
	private static final long START = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();

	@Test
	void manualAmountDoesNotDependOnRateOrProgressAndZeroIsExplicit() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("cost", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(START);
		var resource = pool.newResourceInstance();
		resource.setAccrueAtKind(Accrual.Kind.PRORATED);
		resource.setStandardRate(new Rate(50D / HOUR));
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(16 * HOUR);
		var assignment = Assignment.getInstance(task, resource, 1D, 0L);
		task.addAssignment(assignment);
		resource.addAssignment(assignment);
		assignment.setStart(START);
		assignment.setDuration(16 * HOUR);
		assignment.setActualWork(8 * HOUR, null);
		assertEquals(400D, assignment.getActualCost(null), 1e-7);
		project.setManualActualCostMode(true);
		assertNull(assignment.getManualActualCost());
		assignment.setManualActualCost(173.21D);
		assertEquals(173.21D, assignment.getActualCost(null), 1e-7);
		assertEquals(400D, assignment.getRemainingCost(null), 1e-7);
		assertEquals(573.21D, assignment.getCost(null), 1e-7);
		assertEquals(573.21D, assignment.getCost(), 1e-7);
		assertEquals(173.21D, task.getActualCost(null), 1e-7);
		assertEquals(173.21D, project.getActualCost(null), 1e-7);
		project.setStatusDate(assignment.getFinish());
		assertEquals(173.21D, assignment.acwp(FieldContext.defaultStart, FieldContext.defaultEnd), 1e-7);
		assertEquals(0D, assignment.actualCost(START, START + HOUR));
		var period = new FieldContext();
		period.setInterval(new com.microproject.model.time.MutableInterval(START, START + HOUR));
		assertTrue(assignment.fieldHideActualCost(period));
		assertTrue(assignment.fieldHideCost(period));
		assertTrue(task.fieldHideActualCost(period));
		assertTrue(task.fieldHideCost(period));
		assertTrue(project.fieldHideActualCost(period));
		assertTrue(project.fieldHideCost(period));
		assertTrue(resource.fieldHideActualCost(period));
		assertTrue(resource.fieldHideCost(period));
		assertFalse(assignment.fieldHideActualCost(null));
		assertFalse(project.fieldHideActualCost(null));
		assertEquals(0D, assignment.cost(START, START + HOUR));
		assertThrows(UnsupportedOperationException.class, () -> assignment.getDataSelect(
			com.microproject.model.assignment.TimeDistributedConstants.ACTUAL_COST,
			com.microproject.algorithm.SelectFrom.getInstance(), false));
		project.setStatusDate(START - 7 * 24 * HOUR);
		assertTrue(assignment.fieldHideAcwp(null));
		assertTrue(task.fieldHideAcwp(null));
		assertTrue(project.fieldHideAcwp(null));
		assertTrue(resource.fieldHideAcwp(null));
		project.setStatusDate(assignment.getFinish());
		assertFalse(assignment.fieldHideAcwp(null));
		assertFalse(project.fieldHideAcwp(null));
		var savedDetail = assignment.backupDetail();
		assignment.setActualWork(9 * HOUR, null);
		assertEquals(173.21D, assignment.getActualCost(null), 1e-7);
		assignment.restoreDetail(savedDetail);
		assertEquals(173.21D, assignment.getActualCost(null), 1e-7);
		resource.setStandardRate(new Rate(60D / HOUR));
		assertEquals(173.21D, assignment.getActualCost(null), 1e-7);
		resource.setStandardRate(new Rate(50D / HOUR));
		var clone = (Assignment) assignment.clone();
		assertEquals(173.21D, clone.getManualActualCost());
		assignment.setManualActualCost(0D);
		assertEquals(0D, assignment.getManualActualCost());
		assertEquals(0D, assignment.getActualCost(null));
		assignment.setManualActualCost(null);
		assertNull(assignment.getManualActualCost());
		project.setManualActualCostMode(false);
		assertEquals(400D, assignment.getActualCost(null), 1e-7);
	}

	@Test
	void placeholderReplacementAndOwnerContextDoNotLoseManualActualCost() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("owner-cost", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false,false);
		project.setStartDate(START);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setDuration(8 * HOUR);
		var placeholder = task.findAssignment(ResourceImpl.getUnassignedInstance());
		assertNotNull(placeholder);
		project.setManualActualCostMode(true);
		placeholder.setManualActualCost(173.21D);
		var resource = pool.newResourceInstance();
		var replacement = com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
		assertEquals(173.21D, replacement.getManualActualCost());
		assertEquals(173.21D, replacement.getActualCost(null), 1e-7);
		var display = Project.createProject(pool, undo);
		display.initialize(false,false);
		display.setManualActualCostMode(false);
		// The owning project remains authoritative even when display and owner settings differ.
		task.setOwningProject(display);
		assertFalse(replacement.usesManualActualCost());
		task.setOwningProject(project);
		assertTrue(replacement.usesManualActualCost());
		assertEquals(173.21D, replacement.getActualCost(null), 1e-7);
	}

}
