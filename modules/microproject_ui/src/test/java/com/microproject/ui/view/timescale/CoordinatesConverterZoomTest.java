/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.timescale;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.timescale.TimeScaleEvent;
import com.microproject.undo.DataFactoryUndoController;

class CoordinatesConverterZoomTest {
	@Test
	void zoomToReportsOneScaleChangeHoweverFarItMoves() {
		var undo = new DataFactoryUndoController();
		var coord = new CoordinatesConverter(Project.createProject(ResourcePool.createRourcePool("zoom-to", undo), undo));
		var scales = coord.getTimescaleManager();
		int coarsest = scales.getScaleCount() - 1;
		while (coord.canZoomIn())
			coord.zoomIn();
		int finest = scales.getCurrentScaleIndex();
		List<Object> events = new ArrayList<>();
		coord.addTimeScaleListener(event -> events.add(event.getType()));

		coord.zoomTo(finest + 4);
		assertEquals(finest + 4, scales.getCurrentScaleIndex());
		assertEquals(List.of(TimeScaleEvent.ChangeType.SCALE), events);

		coord.zoomTo(finest + 4);
		assertEquals(1, events.size(), "the same scale is not a change");

		coord.zoomTo(Integer.MAX_VALUE);
		assertEquals(coarsest, scales.getCurrentScaleIndex());
		coord.zoomTo(0);
		assertEquals(finest, scales.getCurrentScaleIndex(), "the limits of the zoom commands apply");
		assertEquals(3, events.size());
	}
}
