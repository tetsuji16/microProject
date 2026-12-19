/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.spreadsheet.time;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.FieldDictionary;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.SchedulingType;
import com.microproject.timescale.TimeInterval;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

class ResourceUsageWorkBucketsTest {
	private static final long HOUR = 3_600_000L;
	private static final long MONDAY = Instant.parse("2030-03-04T00:00:00Z").toEpochMilli();
	private static final long DAY = 24 * HOUR;

	@Test
	void resourceAndAssignmentWorkIsAggregatedForEachInterval() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				verifyBuckets();
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		});
	}

	private static void verifyBuckets() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("usage buckets", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStart(MONDAY + 8 * HOUR);
		project.setStartConstraint(MONDAY + 8 * HOUR);
		NormalTask first = task(project, 8);
		NormalTask second = task(project, 6);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, project);
		Resource alex = pool.createScriptedResource();
		Resource blake = pool.createScriptedResource();
		alex.setName("Alex");
		blake.setName("Blake");
		Assignment a = AssignmentService.getInstance().newAssignment(first, alex, 1D, 0L, project);
		Assignment b = AssignmentService.getInstance().newAssignment(first, blake, 0.5D, 0L, project);
		Assignment c = AssignmentService.getInstance().newAssignment(second, alex, 1D, 0L, project);
		a.forceUnits(1D);
		b.forceUnits(0.5D);
		c.forceUnits(1D);
		project.recalculate();

		var reference = NodeModelCacheFactory.createResourceNodeModelCache(pool, project.getResourceModel());
		var cache = NodeModelCacheFactory.getInstance().createFilteredCache(reference, "ResourceUsageDetail", null);
		try {
			cache.update();
			var work = FieldDictionary.getInstance().getFieldFromId("Field.work");
			var model = new TimeSpreadSheetModel(cache, new ArrayList<>(List.of(work)), null, null);
			var context = new FieldContext();
			context.setLeftAssociation(false);
			context.setDurationDefaultsResolver(project::getDurationDefaults);
			model.setFieldContext(context);
			Map<Object, long[]> expected = new IdentityHashMap<>();
			expected.put(alex, new long[] { 8, 6 });
			expected.put(blake, new long[] { 4, 0 });
			expected.put(a, new long[] { 8, 0 });
			expected.put(b, new long[] { 4, 0 });
			expected.put(c, new long[] { 0, 6 });
			for (int span : new int[] { 1, 7 }) {
				model.resetTimeIntervals();
				for (int day = 0; day < 14; day += span) {
					long start = MONDAY + day * DAY;
					long end = start + span * DAY;
					model.addTimeInterval(new TimeInterval(start, end, "", start, end, ""));
				}
				int seen = 0;
				for (int row = 0; row < model.getRowCount(); row++) {
					Object item = model.getNode(row).getNode().getImpl();
					long[] hours = expected.get(item);
					if (hours == null) continue;
					seen++;
					long sum = 0;
					for (int col = 1; col <= 14 / span; col++) {
						long wanted = span == 7 ? (col == 1 ? hours[0] + hours[1] : 0)
							: (col == 1 ? hours[0] : col == 2 ? hours[1] : 0);
						Object value = model.getValueAt(row, col);
						long actual = value == null ? 0 : Duration.millis(((Duration) value).getEncodedMillis());
						assertEquals(wanted * HOUR, actual, "row " + row + ", bucket " + col + ", days " + span);
						sum += actual;
					}
					assertEquals((hours[0] + hours[1]) * HOUR, sum);
				}
				assertEquals(expected.size(), seen, "both resources and all assignments must be expanded");
			}

		} finally {
			cache.close();
			reference.close();
		}
	}

	private static NormalTask task(Project project, long hours) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		task.setDuration(hours * HOUR);
		return task;
	}
}
