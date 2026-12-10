/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.availability;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class DatedResourceCapacityTest {
	@Test
	void aFiniteRowAndExplicitClosureDoNotInheritTheExpiredValue() throws Exception {
		ResourceImpl resource = resource();
		long start = Instant.parse("2030-07-08T08:00:00Z").toEpochMilli();
		long hour = 3_600_000L;
		resource.setMaximumUnits(0.75D);
		Availability half = row(resource, start, 0.5D);
		Availability closed = row(resource, start + 2L * hour, 0D);
		row(resource, start + 3L * hour, 1D);
		half.setEnd(start + hour);
		closed.setEnd(start + 3L * hour);
		var capacity = new DatedResourceCapacity(resource);
		assertEquals(0.75D, capacity.unitsAt(start - 1L));
		assertEquals(0.50D, capacity.unitsAt(start));
		assertEquals(0D, capacity.unitsAt(start + hour), "a finite end is exclusive");
		assertEquals(0D, capacity.unitsAt(start + 2L * hour), "explicit zero is not a legacy default");
		assertEquals(1D, capacity.unitsAt(start + 3L * hour));
		assertEquals(1D, capacity.maximumPossibleUnits());
		var transitions = new ArrayList<Long>();
		capacity.forEachChange(start, start + 3L * hour, transitions::add);
		assertEquals(List.of(start + hour), transitions, "only effective changes inside the span");
	}

	@Test
	void whenLegacyRowsOverlapTheLatestCoveringOneWinsThenExpires() throws Exception {
		ResourceImpl resource = resource();
		long start = Instant.parse("2030-07-08T08:00:00Z").toEpochMilli();
		long hour = 3_600_000L;
		resource.setMaximumUnits(0.75D);
		Availability earlier = row(resource, start, 0.25D);
		Availability later = row(resource, start + hour, 0.5D);
		earlier.setEnd(start + 3L * hour);
		later.setEnd(start + 2L * hour);
		var capacity = new DatedResourceCapacity(resource);
		assertEquals(0.50D, capacity.unitsAt(start + hour));
		assertEquals(0.25D, capacity.unitsAt(start + 2L * hour));
		assertEquals(0D, capacity.unitsAt(start + 3L * hour));
		assertEquals(0.75D, capacity.maximumPossibleUnits());
		assertEquals(start + 3L * hour, earlier.getEnd());
		assertEquals(start + 2L * hour, later.getEnd());
	}

	@Test
	void emptyLegacyTableUsesTheStoredEnterpriseScalar() {
		ResourceImpl resource = resource();
		resource.getGlobalResource().setMaximumUnits(0.75D);
		resource.getAvailabilityTable().getValueObjects().clear();
		var capacity = new DatedResourceCapacity(resource);
		assertEquals(0.75D, capacity.unitsAt(Instant.parse("2030-07-08T08:00:00Z").toEpochMilli()));
		assertEquals(0.75D, capacity.maximumPossibleUnits());
	}

	private static ResourceImpl resource() {
		return ResourcePool.createRourcePool("capacity-test", new DataFactoryUndoController()).newResourceInstance();
	}

	private static Availability row(ResourceImpl resource, long start, double units) throws Exception {
		var row = (Availability) resource.getAvailabilityTable().newValueObject(start);
		row.setMaximumUnits(units);
		return row;
	}
}
