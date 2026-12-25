/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static com.microproject.exchange.MpoAssignmentValuesRoundTripTest.schedule;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;
import com.microproject.datatype.TimeUnit;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** Changing the type of an assigned resource gives its assignments the values of the new type (#3255). */
class ResourceTypeChangeTest {
	private static final long HOUR = 3_600_000L;
	private static final int WORK = ResourceType.Kind.WORK.code();
	private static final int MATERIAL = ResourceType.Kind.MATERIAL.code();
	private static final int COST = ResourceType.Kind.COST.code();
	private static final int[][] CHANGES = { { WORK, MATERIAL }, { WORK, COST }, { MATERIAL, WORK },
		{ MATERIAL, COST }, { COST, WORK }, { COST, MATERIAL } };

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void everyChangeGivesValuesThatAreTheSameAfterReopening(@TempDir Path directory) throws Exception {
		for (int[] change : CHANGES) {
			Example example = example(change[0]);
			example.resource.setResourceType(change[1]);
			example.project.recalculate();
			String expected = state(example.project);

			Project reopened = roundTrip(example.project, directory.resolve(change[0] + "-" + change[1] + ".mpo"));

			assertEquals(expected, state(reopened), change[0] + " to " + change[1]);
			reopened.recalculate();
			assertEquals(expected, state(reopened), change[0] + " to " + change[1] + " after recalculation");
		}
	}

	@Test
	void goingBackRestoresTheAssignmentsAndRates(@TempDir Path directory) throws Exception {
		for (int[] change : CHANGES) {
			Example example = example(change[0]);
			String expected = state(example.project);

			// Undo of the field edit sets the old type again; Redo sets the new one.
			example.resource.setResourceType(change[1]);
			String changed = state(example.project);
			example.resource.setResourceType(change[0]);

			assertEquals(expected, state(example.project), change[0] + " to " + change[1] + " and back");
			example.resource.setResourceType(change[1]);
			assertEquals(changed, state(example.project), change[0] + " to " + change[1] + " again");
		}
	}

	@Test
	void aConsumptionPerTimeSurvivesGoingToACostResourceAndBack() throws Exception {
		Example example = example(MATERIAL);
		Assignment assignment = (Assignment) example.tasks.getFirst().getAssignments().getFirst();
		assignment.setRate(new Rate(5.0D / Duration.timeUnitFactor(TimeUnit.DAYS), TimeUnit.DAYS));
		example.project.recalculate();
		String expected = state(example.project);

		example.resource.setResourceType(COST);
		assertEquals(TimeUnit.NON_TEMPORAL, assignment.getRate().getTimeUnit());
		assertEquals(5.0D, assignment.getUnits(), 1.0e-9, "the number stays");
		example.resource.setResourceType(MATERIAL);

		assertEquals(expected, state(example.project));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {TimeUnit.DAYS, TimeUnit.WEEKS, TimeUnit.MONTHS})
	void resourceTypeEditUsesOwningDocumentLengthsAndUndoRedo(int unit, @TempDir Path directory) throws Exception {
		var options = com.microproject.options.CalendarOption.getInstance();
		double oldDay = options.getHoursPerDay(), oldWeek = options.getHoursPerWeek(), oldMonth = options.getDaysPerMonth();
		long oldDefault = options.getDefaultDuration();
		try {
			options.setHoursPerDay(8D);
			options.setHoursPerWeek(40D);
			options.setDaysPerMonth(20D);
			var undo = new DataFactoryUndoController();
			var pool = ResourcePool.createRourcePool("document lengths", undo);
			Project project = Project.createProject(pool, undo);
			project.initialize(false, false);
			project.setLocal(true);
			pool.setLocal(true);
			pool.addProject(project);
			opened.open(project);
			var defaults = new com.microproject.datatype.DurationDefaults(360D, 1800D, 18D);
			project.restoreImportedDurationDefaults(defaults);
			var resource = (ResourceImpl) pool.createScriptedResource();
			resource.setName("Material");
			resource.setResourceType(MATERIAL);
			resource.setStandardRate(new Rate(100D, TimeUnit.NON_TEMPORAL));
			NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("Consumption");
			task.setDuration(2L * HOUR);
			Assignment a = AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, this);
			double rate = 5D / Duration.timeUnitFactor(unit, defaults);
			a.setRate(new Rate(rate, unit));
			project.recalculate();
			double originalCost = a.getCost(null);
			assertTrue(originalCost > 0D);
			var model = pool.getResourceOutline();
			model.setUndoController(undo);
			undo.clear();
			model.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.resourceType"),
				model.search(resource), this, Integer.valueOf(COST), null, com.microproject.node.model.NodeModel.NORMAL);
			project.recalculate();
			assertEquals(COST, resource.getResourceType());
			assertEquals(TimeUnit.NON_TEMPORAL, a.getRate().getTimeUnit());
			assertEquals(5D, a.getUnits(), 1E-9D, "displayed quantity in document units must survive conversion");
			assertEquals(500D, a.getCost(null), 1E-8D);
			undo.undo();
			project.recalculate();
			assertEquals(MATERIAL, resource.getResourceType());
			assertEquals(unit, a.getRate().getTimeUnit());
			assertEquals(rate, a.getUnits());
			assertEquals(originalCost, a.getCost(null), 1E-8D);
			undo.redo();
			project.recalculate();
			assertEquals(COST, resource.getResourceType());
			assertEquals(TimeUnit.NON_TEMPORAL, a.getRate().getTimeUnit());
			assertEquals(5D, a.getUnits(), 1E-9D);
			assertEquals(500D, a.getCost(null), 1E-8D);
			Project reopened = roundTrip(project, directory.resolve("converted.mpo"));
			Assignment restored = (Assignment) ((NormalTask) reopened.getTaskOutlineIterator().next()).getAssignments().getFirst();
			assertEquals(defaults, reopened.getDurationDefaults());
			assertEquals(COST, restored.getResource().getResourceType());
			assertEquals(TimeUnit.NON_TEMPORAL, restored.getRate().getTimeUnit());
			assertEquals(5D, restored.getUnits(), 1E-9D);
			assertEquals(500D, restored.getCost(null), 1E-8D);
		} finally {
			options.setHoursPerDay(oldDay);
			options.setHoursPerWeek(oldWeek);
			options.setDaysPerMonth(oldMonth);
			options.setDefaultDuration(oldDefault);
		}
	}

	@Test
	void clonedResourceDoesNotConsumeOriginalTypeHistory() {
		// A clone of a cost resource has no user-authored work-rate history.
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("clone isolation", undo), undo);
		project.initialize(false, false);
		var resource = project.getResourcePool().newResourceInstance();
		resource.setStandardRate(new Rate(100D, TimeUnit.HOURS));
		resource.setOvertimeRate(new Rate(150D, TimeUnit.HOURS));
		resource.setResourceType(COST);
		var clone = (ResourceImpl) resource.clone();
		clone.setResourceType(WORK);
		assertEquals(0D, clone.getStandardRate().getValue(), "clone invented another resource's rate");
		assertEquals(0D, clone.getOvertimeRate().getValue());
		resource.setResourceType(WORK);
		assertEquals(100D, resource.getStandardRate().getValue(), "source history was consumed by clone");
		assertEquals(150D, resource.getOvertimeRate().getValue());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"direct", "copy", "paste", "convertThenPaste"})
	void assignedResourceCopyDoesNotEditTheOriginalTask(String route) throws Exception {
		class CountingTask extends NormalTask {
			private static final long serialVersionUID = 1L;
			int durationUpdates, dirtyCalls;
			CountingTask(Project project) { super(project); }
			@Override public void updateCachedDuration() { durationUpdates++; super.updateCachedDuration(); }
			@Override public void setDirty(boolean dirty) {
				if (dirty) dirtyCalls++;
				super.setDirty(dirty);
			}
		}
		Example example = example(WORK, CountingTask::new);
		CountingTask observed = (CountingTask) example.tasks.getLast();
		ResourceImpl source = example.resource;
		source.setResourceType(MATERIAL);
		source.setStandardRate(new Rate(7D, TimeUnit.NON_TEMPORAL));
		source.setOvertimeRate(new Rate(11D, TimeUnit.NON_TEMPORAL));
		var sourceAssignments = List.copyOf(source.getAssignments());
		ResourceImpl clone;
		List<com.microproject.node.Node> copied;
		var model = example.project.getResourcePool().getResourceOutline();
		if (route.equals("direct")) { clone = (ResourceImpl) source.clone(); copied = List.of(); }
		else {
			var originalNode = model.search(source);
			copied = model.copy(List.of(originalNode), com.microproject.node.model.NodeModel.NORMAL);
			assertEquals(1, copied.size());
			clone = (ResourceImpl) copied.getFirst().getImpl();
			if (route.equals("paste")) {
				model.paste((com.microproject.node.Node) model.getHierarchy().getRoot(), copied, -1,
					com.microproject.node.model.NodeModel.NORMAL);
				assertTrue(example.project.getResourcePool().getResourceList().stream().anyMatch(r -> r == clone));
				assertTrue(model.search(clone) != null);
			}
		}
		assertEquals(2, clone.getAssignments().size());
		for (int i = 0; i < sourceAssignments.size(); i++) {
			Assignment live = (Assignment) sourceAssignments.get(i);
			Assignment detached = (Assignment) clone.getAssignments().get(i);
			org.junit.jupiter.api.Assertions.assertNotSame(live, detached);
			org.junit.jupiter.api.Assertions.assertSame(live.getTask(), detached.getTask());
			org.junit.jupiter.api.Assertions.assertSame(clone.getGlobalResource(), detached.getResource());
			assertTrue(((NormalTask)live.getTask()).getAssignments().stream().anyMatch(row -> row == live));
			assertTrue(((NormalTask)live.getTask()).getAssignments().stream().noneMatch(row -> row == detached));
			assertEquals(TimeUnit.NON_TEMPORAL, detached.getRate().getTimeUnit());
			assertEquals(8.5D, detached.getCost(null), 1E-9);
		}
		sourceAssignments.forEach(row -> ((Assignment) row).setDirty(false));
		example.tasks.forEach(task -> task.setDirty(false));
		example.project.markSaved();
		var undo = example.project.getUndoController();
		undo.clear();
		List<String> before = List.copyOf(schedule(example.project));
		long revision = example.project.getMutationState().revision();
		observed.durationUpdates = 0;
		observed.dirtyCalls = 0;
		Runnable sourceUnchanged = () -> {
			assertEquals(MATERIAL, source.getResourceType());
			assertEquals(new Rate(7D, TimeUnit.NON_TEMPORAL), source.getStandardRate());
			assertEquals(new Rate(11D, TimeUnit.NON_TEMPORAL), source.getOvertimeRate());
			assertEquals(sourceAssignments, List.copyOf(source.getAssignments()));
			for (Object row : source.getAssignments()) {
				Assignment live = (Assignment) row;
				assertEquals(0.5D, live.getUnits());
				assertEquals(TimeUnit.NON_TEMPORAL, live.getRate().getTimeUnit());
				assertEquals(8.5D, live.getCost(null), 1E-9);
				assertFalse(live.isDirty());
			}
			assertEquals(before, schedule(example.project));
			assertTrue(example.tasks.stream().noneMatch(NormalTask::isDirty), "copied assignment must not dirty the source task");
			assertEquals(0, observed.dirtyCalls, "no dirty calls, not merely cleanup afterward");
			assertEquals(0, observed.durationUpdates, "no recalculation of a source task");
		};
		clone.setResourceType(WORK);
		assertEquals(WORK, clone.getResourceType());
		assertEquals(0D, clone.getStandardRate().getValue(), "clone must not inherit source conversion history");
		for (Object row : clone.getAssignments()) {
			Assignment detached = (Assignment) row;
			assertEquals(0.5D, detached.getUnits());
			assertEquals(TimeUnit.PERCENT, detached.getRate().getTimeUnit());
			assertEquals(5D, detached.getCost(null), 1E-9);
		}
		sourceUnchanged.run();
		assertFalse(example.project.isDirty());
		assertFalse(example.project.isGroupDirty());
		assertEquals(revision, example.project.getMutationState().revision());
		assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
		if (route.equals("convertThenPaste")) {
			model.paste((com.microproject.node.Node) model.getHierarchy().getRoot(), copied, -1,
				com.microproject.node.model.NodeModel.NORMAL);
			assertTrue(example.project.getResourcePool().getResourceList().stream().anyMatch(r -> r == clone));
			assertTrue(model.search(clone) != null);
			assertEquals(WORK, clone.getResourceType());
			assertEquals(0D, clone.getStandardRate().getValue());
			for (Object row : clone.getAssignments()) {
				Assignment detached = (Assignment) row;
				assertEquals(0.5D, detached.getUnits());
				assertEquals(TimeUnit.PERCENT, detached.getRate().getTimeUnit());
				assertEquals(5D, detached.getCost(null), 1E-9);
			}
			sourceUnchanged.run();
			// Pasting a resource is itself a model change; the next type edit must still
			// neither dirty nor recalculate the original tasks.
			example.project.markSaved();
			undo.clear();
			revision = example.project.getMutationState().revision();
		}
		clone.setResourceType(MATERIAL);
		assertEquals(new Rate(7D, TimeUnit.NON_TEMPORAL), clone.getStandardRate());
		assertEquals(new Rate(11D, TimeUnit.NON_TEMPORAL), clone.getOvertimeRate());
		for (Object row : clone.getAssignments()) {
			Assignment detached = (Assignment) row;
			assertEquals(0.5D, detached.getUnits());
			assertEquals(TimeUnit.NON_TEMPORAL, detached.getRate().getTimeUnit());
			assertEquals(8.5D, detached.getCost(null), 1E-9);
		}
		sourceUnchanged.run();
		assertFalse(example.project.isDirty());
		assertFalse(example.project.isGroupDirty());
		assertEquals(revision, example.project.getMutationState().revision());
		assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void protectedSecondAssignmentRejectsWholeConversion(boolean historical) throws Exception {
		Example example = example(WORK);
		Assignment first = (Assignment) example.tasks.getFirst().getAssignments().getFirst();
		Assignment second = (Assignment) example.tasks.getLast().getAssignments().getFirst();
		assertTrue(example.resource.getAssignments().getFirst() == first);
		assertTrue(example.resource.getAssignments().getLast() == second);
		var totals = new Assignment.ImportedAggregateWork(20L * HOUR, 10L * HOUR, 10L * HOUR, 0);
		if (historical) second.restoreHistoricalFlatWork(second.getStart(), second.getEnd(), totals);
		else second.restoreImportedAggregateWork(totals);
		double firstUnits = first.getUnits(), secondUnits = second.getUnits();
		long firstStart = first.getStart(), firstEnd = first.getEnd(), secondStart = second.getStart(), secondEnd = second.getEnd();
		int firstUnit = first.getRate().getTimeUnit(), secondUnit = second.getRate().getTimeUnit();
		double rate = example.resource.getStandardRate().getValue();
		int rateUnit = example.resource.getStandardRate().getTimeUnit();
		first.setDirty(false); second.setDirty(false);
		example.tasks.forEach(task -> task.setDirty(false));
		var dirty = example.project.captureDirtyState();
		assertThrows(IllegalStateException.class, () -> example.resource.setResourceType(MATERIAL));
		assertEquals(WORK, example.resource.getResourceType(), "failed edit must not change resource type");
		assertEquals(rate, example.resource.getStandardRate().getValue());
		assertEquals(rateUnit, example.resource.getStandardRate().getTimeUnit());
		assertEquals(firstUnits, first.getUnits()); assertEquals(secondUnits, second.getUnits());
		assertEquals(firstUnit, first.getRate().getTimeUnit()); assertEquals(secondUnit, second.getRate().getTimeUnit());
		assertEquals(firstStart, first.getStart()); assertEquals(firstEnd, first.getEnd());
		assertEquals(secondStart, second.getStart()); assertEquals(secondEnd, second.getEnd());
		assertEquals(historical, second.hasHistoricalFlatWork());
		if (!historical) assertEquals(totals, second.getImportedAggregateWork());
		assertFalse(first.isDirty()); assertFalse(second.isDirty());
		assertTrue(example.tasks.stream().noneMatch(NormalTask::isDirty));
		assertEquals(dirty, example.project.captureDirtyState());
	}

	@Test
	void importedTimephasedAssignmentCannotBeReinterpretedAsMaterial() throws Exception {
		Example example = example(WORK, NormalTask::new);
		Assignment first = (Assignment) example.tasks.getFirst().getAssignments().getFirst();
		Assignment second = (Assignment) example.tasks.getLast().getAssignments().getFirst();
		long totalWork = second.getWork(null), actualWork = second.getActualWork(null);
		assertTrue(actualWork > 0L && totalWork > actualWork);
		var actual = com.microproject.model.assignment.contour.PersonalContour.getInstance(
			new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(actualWork, 1D) });
		var remaining = com.microproject.model.assignment.contour.PersonalContour.getInstance(
			new com.microproject.model.assignment.contour.AbstractContourBucket[] {
				com.microproject.model.assignment.contour.PersonalContourBucket.getInstance(totalWork - actualWork, 1D) });
		second.setImportedTimephasedWork(actual, remaining);
		assertTrue(second.hasImportedTimephasedWork());
		String before = state(example.project);
		first.setDirty(false); second.setDirty(false);
		example.tasks.forEach(task -> task.setDirty(false));
		example.project.markSaved();
		var undo = example.project.getUndoController();
		var model = example.project.getResourcePool().getResourceOutline();
		model.setUndoController(undo);
		undo.clear();
		long revision = example.project.getMutationState().revision();
		var ex = assertThrows(com.microproject.field.FieldParseException.class, () ->
			model.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.resourceType"),
				model.search(example.resource), this, Integer.valueOf(MATERIAL), null, com.microproject.node.model.NodeModel.NORMAL));
		String expected = java.util.Locale.getDefault().getLanguage().equals("ja")
			? "作業時間の配分が不明または期間別に記録されたインポート済み割当があるため、リソースの種類を変更できません。"
			: "Resource type cannot be changed while an assignment has imported work with an unknown or timephased distribution.";
		// Assert literal text through the actual resource outline field, not a second bundle lookup.
		if (java.util.Set.of("en", "ja").contains(java.util.Locale.getDefault().getLanguage()))
			assertEquals(expected, ex.getMessage());
		assertEquals(before, state(example.project));
		assertTrue(second.hasImportedTimephasedWork());
		assertFalse(first.isDirty()); assertFalse(second.isDirty());
		assertTrue(example.tasks.stream().noneMatch(NormalTask::isDirty));
		assertFalse(example.project.isDirty()); assertFalse(example.project.isGroupDirty());
		assertEquals(revision, example.project.getMutationState().revision());
		assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
	}

	@Test
	void failedLaterAssignmentRestoresModelRatesDirtyHistoryAndAllowsRetry() throws Exception {
		class FailingTask extends NormalTask {
			private static final long serialVersionUID = 1L;
			boolean fail, sawFirstConverted;
			Assignment first;
			FailingTask(Project project) { super(project); }
			@Override public void updateCachedDuration() {
				super.updateCachedDuration();
				if (fail) {
					sawFirstConverted = first.getRate().getTimeUnit() == TimeUnit.PERCENT;
					throw new IllegalStateException("second assignment failed after changing rate");
				}
			}
		}
		Example example = example(WORK, FailingTask::new);
		Assignment first = (Assignment) example.tasks.getFirst().getAssignments().getFirst();
		FailingTask failing = (FailingTask) example.tasks.getLast();
		Assignment second = (Assignment) failing.getAssignments().getFirst();
		failing.first = first;
		String original = state(example.project);
		example.resource.setResourceType(MATERIAL);
		example.resource.setStandardRate(new Rate(7D, TimeUnit.NON_TEMPORAL));
		example.resource.setOvertimeRate(new Rate(11D, TimeUnit.NON_TEMPORAL));
		var secondaryRow = (com.microproject.model.costing.CostRate) example.resource.getCostRateTable(1).findCurrent();
		secondaryRow.setStandardRate(new Rate(0D, TimeUnit.NON_TEMPORAL));
		secondaryRow.setOvertimeRate(new Rate(3D, TimeUnit.NON_TEMPORAL));
		var secondaryStandard = secondaryRow.getStandardRate();
		var secondaryOvertime = secondaryRow.getOvertimeRate();
		String before = state(example.project);
		double a = first.getUnits(), b = second.getUnits();
		first.setDirty(false); second.setDirty(false);
		example.tasks.forEach(task -> task.setDirty(false));
		example.project.markSaved();
		var undo = example.project.getUndoController();
		var model = example.project.getResourcePool().getResourceOutline();
		model.setUndoController(undo);
		undo.clear();
		long revision = example.project.getMutationState().revision();
		failing.fail = true;
		var ex = assertThrows(com.microproject.field.FieldParseException.class, () ->
			model.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.resourceType"),
				model.search(example.resource), this, Integer.valueOf(WORK), null, com.microproject.node.model.NodeModel.NORMAL));
		assertEquals("second assignment failed after changing rate", ex.getMessage());
		assertTrue(failing.sawFirstConverted, "the first assignment must really have changed before rollback");
		assertEquals(before, state(example.project));
		assertEquals(a, first.getUnits()); assertEquals(b, second.getUnits());
		assertEquals(TimeUnit.NON_TEMPORAL, first.getRate().getTimeUnit());
		assertEquals(TimeUnit.NON_TEMPORAL, second.getRate().getTimeUnit());
		assertEquals(new Rate(11D, TimeUnit.NON_TEMPORAL), example.resource.getOvertimeRate());
		org.junit.jupiter.api.Assertions.assertSame(secondaryStandard, secondaryRow.getStandardRate());
		org.junit.jupiter.api.Assertions.assertSame(secondaryOvertime, secondaryRow.getOvertimeRate());
		assertEquals(new Rate(0D, TimeUnit.NON_TEMPORAL), secondaryStandard);
		assertEquals(new Rate(3D, TimeUnit.NON_TEMPORAL), secondaryOvertime);
		assertFalse(first.isDirty()); assertFalse(second.isDirty());
		assertTrue(example.tasks.stream().noneMatch(NormalTask::isDirty));
		assertFalse(example.project.isDirty()); assertFalse(example.project.isGroupDirty());
		assertEquals(revision, example.project.getMutationState().revision());
		assertFalse(undo.canUndo()); assertFalse(undo.canRedo());
		failing.fail = false;
		example.resource.setResourceType(WORK);
		assertEquals(original, state(example.project), "failed attempt must not consume previous type history");
	}

	private record Example(Project project, ResourceImpl resource, List<NormalTask> tasks) { }

	private Example example(int type) throws Exception {
		return example(type, null);
	}

	private Example example(int type, java.util.function.Function<Project, NormalTask> laterTask) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("change", undo), undo);
		project.initialize(false, false);
		ResourceImpl resource = laterTask == null ? project.getResourcePool().newResourceInstance()
			: (ResourceImpl) project.getResourcePool().createScriptedResource();
		resource.setName("R");
		resource.setResourceType(type);
		resource.setStandardRate(new Rate(100.0D, type == WORK ? TimeUnit.HOURS : TimeUnit.NON_TEMPORAL));
		resource.setCostPerUse(10.0D);
		List<NormalTask> tasks = new ArrayList<>();
		for (int percent : new int[] { 0, 50 }) {
			NormalTask task;
			if (percent == 50 && laterTask != null) {
				task = laterTask.apply(project);
				project.connectTask(task);
				project.addToDefaultOutline(null, com.microproject.node.NodeFactory.getInstance().createNode(task));
				project.getSchedulingAlgorithm().addObject(task);
			} else task = (NormalTask) project.createLocalTaskNode(null).getImpl();
			task.setName("T" + percent);
			task.setDuration(5L * 8 * HOUR);
			AssignmentService.getInstance().newAssignments(List.of(task), List.of(resource), 0.5D, 0L, this, true);
			project.recalculate();
			if (percent > 0) task.setPercentComplete(percent / 100.0D);
			tasks.add(task);
		}
		project.recalculate();
		assertTrue(tasks.stream().allMatch(task -> task.getCost(null) > 0.0D), "the example has a cost");
		return new Example(project, resource, tasks);
	}

	private static String state(Project project) {
		List<String> lines = new ArrayList<>(schedule(project));
		for (java.util.Iterator<?> tasks = project.getTaskOutlineIterator(); tasks.hasNext();) {
			for (Object value : ((NormalTask) tasks.next()).getAssignments()) {
				Assignment assignment = (Assignment) value;
				if (!assignment.isDefault()) lines.add("per=" + assignment.getRate().getTimeUnit());
			}
		}
		ResourceImpl resource = (ResourceImpl) project.getResourcePool().getResourceList().stream()
			.filter(value -> !((ResourceImpl) value).isDefault()).findFirst().orElseThrow();
		lines.add("type=" + resource.getResourceType() + " rate=" + resource.getStandardRate().getValue() + "/"
			+ resource.getStandardRate().getTimeUnit() + " perUse=" + resource.getCostPerUse());
		return String.join("\n", lines);
	}

	private Project roundTrip(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
