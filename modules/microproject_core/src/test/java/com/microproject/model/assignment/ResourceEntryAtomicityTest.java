/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.assignment;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.model.NodeModel;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class ResourceEntryAtomicityTest {
	private static final long HOUR = 3_600_000L;
	private final DataFactoryUndoController undo = new DataFactoryUndoController();
	private final ResourcePool pool = ResourcePool.createRourcePool("Resource entry atomicity", undo);
	private final Project project = Project.createProject(pool, undo);
	private final NormalTask task;

	ResourceEntryAtomicityTest() {
		project.initialize(false, false);
		long start = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(start);
		project.setStartConstraint(start);
		task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(start);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		task.setDuration(Duration.setAsDays(80 * HOUR));
		project.recalculate();
	}

	private void apply(String field, String text, boolean table) throws Exception {
		if (table) {
			var model = project.getTaskModel();
			var context = new FieldContext();
			context.setTaskSheetUpdate(true);
			model.setFieldValue(Configuration.getFieldFromId("Field." + field), model.search(task), this, text, context, NodeModel.NORMAL);
		} else if ("resourceNames".equals(field)) task.setResourceNames(text);
		else task.setResourceInitials(text);
	}

	private void assertRejectedUnchanged(String field, String text, boolean table) {
		undo.clear();
		task.setDirty(false);
		project.setGroupDirty(false);
		var before = pool.getResourceList();
		var allocations = List.copyOf(task.getAssignments().getList());
		long revision = project.getMutationState().revision();
		long poolRevision = pool.getCoordinationRevision();
		long actual = task.getActualWork(null);
		long work = task.getWork(null);
		long remaining = task.getRemainingWork();
		long start = task.getStart(), end = task.getEnd(), stop = task.getStop();
		assertThrows(FieldParseException.class, () -> apply(field, text, table));
		assertEquals(before, pool.getResourceList(), "no resources created on rejection");
		assertEquals(allocations.size(), task.getAssignments().size());
		for (int i = 0; i < allocations.size(); ++i) assertSame(allocations.get(i), task.getAssignments().getList().get(i));
		assertEquals(poolRevision, pool.getCoordinationRevision());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(actual, task.getActualWork(null));
		assertEquals(work, task.getWork(null));
		assertEquals(remaining, task.getRemainingWork());
		assertEquals(start, task.getStart());
		assertEquals(end, task.getEnd());
		assertEquals(stop, task.getStop());
		assertFalse(task.isDirty());
		assertFalse(project.isGroupDirty());
		assertFalse(undo.canUndo());
		assertFalse(undo.canRedo());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
		"resourceInitials|NEWBAD[50%]|false", "resourceInitials|NEWBAD[50%]|true",
		"resourceInitials|NEWONE；NEWBAD［５０％］|false", "resourceInitials|NEWONE；NEWBAD［５０％］|true",
		"resourceNames|New One;Bad[|false", "resourceNames|New One;Bad[|true",
		"resourceNames|New One;|false", "resourceNames|New One;|true",
		"resourceNames|New One;Bad[50%garbage]|false", "resourceNames|New One;Bad[50%garbage]|true",
		"resourceNames|New One;Bad[２５ｚ]|false", "resourceNames|New One;Bad[２５ｚ]|true",
		"resourceNames|Bad[50%garbage]|false", "resourceNames|Bad[50%garbage]|true"
	})
	void rejectedListLeavesPoolAndHistoryUntouched(String field, String text, boolean table) throws Exception {
		var existing = pool.createScriptedResource();
		existing.setName("Kept");
		existing.setInitials("KK");
		task.setResourceNames("Kept[50%]");
		var kept = task.findAssignment(existing);
		assertRejectedUnchanged(field, text, table);
		assertSame(kept, existing.findAssignment(task));
		assertEquals(0.5D, kept.getUnits());
	}

	private void recordEightHoursAgainstImplicitFixedWork() {
		task.setSchedulingType(SchedulingType.Kind.FIXED_WORK);
		task.setEffortDriven(true);
		task.setWork(80 * HOUR);
		project.recalculate();
		task.setActualWork(8 * HOUR, null);
		project.recalculate();
		assertEquals(8 * HOUR, task.getActualWork(null));
		assertEquals(72 * HOUR, task.getRemainingWork());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "resourceNames|One;Two|false", "resourceNames|One;Two|true",
		"resourceInitials|NX;NY|false", "resourceInitials|NX;NY|true" })
	void twoProspectivePeopleCannotReceiveTheOneImplicitRecordedAllocation(String field, String text, boolean table) {
		recordEightHoursAgainstImplicitFixedWork();
		assertRejectedUnchanged(field, text, table);
	}

	@Test void oneProspectivePersonCanReceiveTheRecordedWorkEvenWhenRepeated() throws Exception {
		recordEightHoursAgainstImplicitFixedWork();
		task.setResourceNames("One;One");
		project.recalculate();
		assertEquals(1, pool.getResourceList().size());
		var actual = task.findAssignment(pool.getResourceList().getFirst());
		assertNotNull(actual);
		assertEquals(8 * HOUR, actual.getActualWork(null));
		assertEquals(72 * HOUR, actual.getRemainingWork());
	}

	@Test void validNamesStillCreateDistinctResourcesAndReuseTheStoredResource() throws Exception {
		Resource existing = pool.createScriptedResource();
		existing.setName("Same person");
		task.setResourceNames("Same person[50%];New person[25%];Other person");
		assertEquals(3, pool.getResourceList().size());
		assertEquals(0.5D, task.findAssignment(existing).getUnits());
		var second = pool.getResourceList().stream().filter(r -> r.getName().equals("New person")).findFirst().orElseThrow();
		assertEquals(.25D, task.findAssignment(second).getUnits());
		task.setResourceNames("New person[25%]");
		assertEquals(3, pool.getResourceList().size());
		assertSame(second, ((Assignment) task.getAssignments().getFirst()).getResource());
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "12.5%|0.125", "25|0.25", "１２．５％|0.125", "20 %|0.2" })
	void validLaborPercentSpellingIsNotRejected(String spelling, double units) throws Exception {
		task.setResourceNames("New person[" + spelling + "]");
		assertEquals(1, pool.getResourceList().size());
		assertEquals(units, task.findAssignment(pool.getResourceList().getFirst()).getUnits());
	}

	@Test void materialRateStillUsesItsExistingUnitGrammar() throws Exception {
		var steel = pool.createScriptedResource();
		steel.setName("Steel");
		steel.setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);
		task.setResourceNames("Steel[2 kg]");
		assertSame(steel, ((Assignment) task.getAssignments().getFirst()).getResource());
		assertEquals(2D, task.findAssignment(steel).getUnits());
	}

	@Test void repeatedJapaneseNameStillRepresentsOneProspectivePerson() throws Exception {
		recordEightHoursAgainstImplicitFixedWork();
		task.setResourceNames("山田;山田");
		assertEquals(1, pool.getResourceList().size());
		var actual = task.findAssignment(pool.getResourceList().getFirst());
		assertNotNull(actual);
		assertEquals(8 * HOUR, actual.getActualWork(null));
		assertEquals(72 * HOUR, actual.getRemainingWork());
	}

	@Test void completePercentParserConsumesLocaleSpecificDecimalAndMarker() {
		String decimal = java.text.NumberFormat.getNumberInstance(java.util.Locale.getDefault()).format(12.5D);
		String percent = String.valueOf(java.text.DecimalFormatSymbols.getInstance().getPercent());
		var accepted = com.microproject.datatype.RateFormat.parseCompletePercent(decimal + percent);
		assertNotNull(accepted);
		assertEquals(0.125D, accepted.getValue());
		assertNull(com.microproject.datatype.RateFormat.parseCompletePercent(decimal + percent + "garbage"));
		assertNull(com.microproject.datatype.RateFormat.parseCompletePercent(decimal + "words"));
	}
}
