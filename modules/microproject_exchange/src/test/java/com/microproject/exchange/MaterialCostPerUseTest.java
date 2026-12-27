/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.costing.Accrual;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Cost per use (#3385). Microsoft: for a material resource it "accrues at one time, regardless of the number of
 * units"; for a work resource it is added for each unit assigned.
 */
class MaterialCostPerUseTest {
	private static final long HOUR = 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void aMaterialIsChargedOncePerAssignment() throws Exception {
		for (Accrual.Kind accrue : Accrual.Kind.values()) {
			// 2.5 units at 2.00 and 1.00 once.
			Assignment assignment = assignment(ResourceType.Kind.MATERIAL, accrue, 2.0D, 2.5D);

			assertEquals(6.0D, assignment.getCost(null), 0.005D, accrue.name());
			assignment.setPercentComplete(1.0D);
			// Actual cost is compared for prorated accrual only: a completed material assignment accrued at the
			// start or end reports no actual cost, before and after #3385.
			if (accrue != Accrual.Kind.PRORATED) continue;
			assertEquals(6.0D, assignment.getActualCost(null), 0.005D, accrue + " actual");
		}
	}

	/** 2 units an hour for 8 hours at 2.00 is 32.00, and 1.00 once. */
	@Test
	void aMaterialConsumedPerTimeIsChargedOnce() throws Exception {
		for (Accrual.Kind accrue : Accrual.Kind.values()) {
			Assignment assignment = assignment(ResourceType.Kind.MATERIAL, accrue, 2.0D, 10.0D);
			assignment.forceUnits(2.0D / HOUR);
			assignment.setRateUnit(TimeUnit.HOURS);

			assertEquals(33.0D, assignment.getCost(null), 0.005D, accrue.name());
		}
	}

	/** A cost resource without a rate holds its amount as units of a cost per use of 1 (#3290). */
	@Test
	void workAndCostResourcesAreChargedForEachUnit() throws Exception {
		for (Accrual.Kind accrue : Accrual.Kind.values()) {
			assertEquals(500.0D, assignment(ResourceType.Kind.COST, accrue, 0.0D, 500.0D).getCost(null), 0.005D,
				accrue.name());
			// Two people, 8 hours each at no rate, 1.00 for each of them.
			assertEquals(2.0D, assignment(ResourceType.Kind.WORK, accrue, 0.0D, 2.0D).getCost(null), 0.005D, accrue.name());
		}
	}

	private Assignment assignment(ResourceType.Kind kind, Accrual.Kind accrue, double rate, double units)
			throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("p", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		ResourceImpl resource = project.getResourcePool().newResourceInstance();
		resource.setName("r");
		resource.setResourceTypeKind(kind);
		resource.setAccrueAt(accrue.code());
		resource.setStandardRate(new Rate(rate, TimeUnit.NON_TEMPORAL));
		resource.setCostPerUse(1.0D);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("t");
		task.setDuration(8L * HOUR);
		AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), units, 0L, this, false);
		return (Assignment) task.getAssignments().getFirst();
	}
}
