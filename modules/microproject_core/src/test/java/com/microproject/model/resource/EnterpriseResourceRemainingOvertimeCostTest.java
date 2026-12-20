/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.resource;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;

import com.microproject.datatype.Rate;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.costing.Accrual;
import com.microproject.model.costing.CostRate;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;

class EnterpriseResourceRemainingOvertimeCostTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
	private static final long MONDAY_FINISH = Instant.parse("2026-12-14T17:00:00Z").toEpochMilli();
	private static final long TUESDAY = Instant.parse("2026-12-15T08:00:00Z").toEpochMilli();

	@Test
	void unassignedResourceHasZeroRemainingOvertime() throws Exception {
		Fixture fixture = fixture();
		assertEquals(0D, fixture.resource.getGlobalResource().getRemainingOvertimeCost());
		assertEquals(0D, fixture.resource.getRemainingOvertimeCost());
		assertEquals(0D, fixture.resource.getRemainingCost(null));
	}

	@Test
	void proratedCostsUseTheRatesAcrossTheActualStopAndIgnoreInactiveAssignments() throws Exception {
		Fixture fixture = fixture();
		Assignment first = assignment(fixture);
		assertEquals(18 * HOUR, first.getWork(null), "16 regular plus 2 planned overtime hours");
		assertEquals(0L, first.getActualWork(null));
		assertEquals(300D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(460D, fixture.resource.getRemainingCost(null), 1e-7);

		first.setActualWork(9 * HOUR, null);
		assertEquals(MONDAY_FINISH, first.getStop());
		assertEquals(9 * HOUR, first.getActualWork(null), "8 regular plus 1 overtime hour has been earned");
		assertEquals(200D, fixture.resource.getGlobalResource().getRemainingOvertimeCost(), 1e-7);
		assertEquals(200D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(280D, fixture.resource.getRemainingCost(null), 1e-7);

		Assignment inactive = assignment(fixture);
		inactive.getTask().setInactiveTask(true);
		assertEquals(200D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(280D, fixture.resource.getRemainingCost(null), 1e-7);

		first.setPercentComplete(1D);
		assertEquals(0D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(0D, fixture.resource.getRemainingCost(null), 1e-7);
	}

	@Test
	void startAndEndUseTheSameActualAccrualEvaluationAsOrdinaryCost() throws Exception {
		for (Accrual.Kind kind : new Accrual.Kind[] {Accrual.Kind.START, Accrual.Kind.END}) {
			Fixture fixture = fixture();
			Assignment first = assignment(fixture);
			fixture.resource.setAccrueAtKind(kind);
			assertEquals(300D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
			first.setActualWork(9 * HOUR, null);
			assertEquals(9 * HOUR, first.getActualWork(null));
			assertAccrualComponentsAgree(fixture, first);
			first.setActualWork(18 * HOUR, null);
			assertEquals(first.getFinish(), first.getStop());
			assertAccrualComponentsAgree(fixture, first);
		}
	}

	private static void assertAccrualComponentsAgree(Fixture fixture, Assignment assignment) {
		assertEquals(460D, assignment.getCost(null), 1e-7);
		double actual = assignment.getActualCost(null);
		// Point accrual is all-or-nothing for both components, through the same value/window query.
		double actualOvertime = actual == 0D ? 0D : 300D;
		assertEquals(actual == 0D ? 0D : 460D, actual, 1e-7);
		assertEquals(300D - actualOvertime, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(460D - actual, fixture.resource.getRemainingCost(null), 1e-7);
	}

	@Test
	void aNegativeDatedOvertimeRateIsACreditNotAClampedValue() throws Exception {
		Fixture fixture = fixture();
		Assignment first = assignment(fixture);
		((CostRate) fixture.resource.getCostRateTable(0).findActive(TUESDAY)).setOvertimeRate(new Rate(-25D / HOUR));
		first.setActualWork(9 * HOUR, null);
		assertEquals(-25D, fixture.resource.getRemainingOvertimeCost(), 1e-7);
		assertEquals(55D, fixture.resource.getRemainingCost(null), 1e-7);
	}

	private static Fixture fixture() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("overtime", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(MONDAY);
		var resource = pool.newResourceInstance();
		resource.setAccrueAtKind(Accrual.Kind.PRORATED);
		resource.setStandardRate(new Rate(10D / HOUR));
		resource.setOvertimeRate(new Rate(100D / HOUR));
		var later = (CostRate) resource.getCostRateTable(0).newValueObject(TUESDAY);
		later.setStandardRate(new Rate(10D / HOUR));
		later.setOvertimeRate(new Rate(200D / HOUR));
		return new Fixture(project, resource);
	}

	private static Assignment assignment(Fixture fixture) {
		var task = (NormalTask) fixture.project.createLocalTaskNode(null).getImpl();
		task.setDuration(16 * HOUR);
		var assignment = Assignment.getInstance(task, fixture.resource, 1D, 0L);
		task.addAssignment(assignment);
		fixture.resource.addAssignment(assignment);
		assignment.setStart(MONDAY);
		assignment.setDuration(16 * HOUR);
		assignment.setOvertimeWork(2 * HOUR);
		return assignment;
	}

	private record Fixture(Project project, ResourceImpl resource) { }
}
