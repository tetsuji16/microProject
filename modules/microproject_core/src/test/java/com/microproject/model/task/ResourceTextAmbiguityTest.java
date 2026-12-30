/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.model.NodeModel;
import com.microproject.options.GeneralOption;
import com.microproject.schedule.SchedulingType;
import com.microproject.undo.DataFactoryUndoController;

class ResourceTextAmbiguityTest {
	private static final long HOUR = 3_600_000L;
	private record Fixture(NormalTask task, Resource alpha, Resource bravo, Resource charlie) { }
	private Fixture fixture(int actualHours) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Ambiguous text", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
		project.setStart(monday);
		project.setStartConstraint(monday);
		var alpha = pool.createScriptedResource();
		alpha.setName("Alpha");
		alpha.setInitials("XX");
		var bravo = pool.createScriptedResource();
		bravo.setName("Bravo");
		bravo.setInitials("XX");
		var charlie = pool.createScriptedResource();
		charlie.setName("Charlie");
		charlie.setInitials("CC");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.getCurrentSchedule().setStart(monday);
		task.setSchedulingType(SchedulingType.Kind.FIXED_DURATION);
		task.setEffortDriven(false);
		task.setDuration(Duration.setAsDays(80L * HOUR));
		task.setWork(80L * HOUR);
		project.recalculate();
		if (actualHours > 0) {
			task.setActualWork(actualHours * HOUR, null);
			project.recalculate();
		}
		undo.clear();
		return new Fixture(task, alpha, bravo, charlie);
	}
	private void tableEdit(NormalTask task, String field, String text) throws Exception {
		var project = task.getProject();
		var model = project.getTaskModel();
		var context = new FieldContext();
		context.setTaskSheetUpdate(true);
		project.runModelCommand(mark -> {
			mark.run();
			model.setFieldValue(Configuration.getFieldFromId(field), model.search(task), this, text, context, NodeModel.NORMAL);
			return true;
		}, Boolean.TRUE::equals, result -> true);
	}
	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void aRetainedDuplicateInitialResolvesToItsExistingAssignment(boolean table) throws Exception {
		var f = fixture(8);
		var task = f.task();
		task.setResourceNames("Bravo[50%]");
		var kept = task.findAssignment(f.bravo());
		assertNotNull(kept);
		long work = kept.getWork(null);
		long stop = kept.getStop();
		var undo = task.getProject().getUndoController();
		undo.clear();
		Runnable retained = () -> {
			assertSame(kept, task.findAssignment(f.bravo()));
			assertSame(kept, f.bravo().findAssignment(task));
			assertEquals(0.5D, kept.getUnits());
			assertEquals(8L * HOUR, kept.getActualWork(null));
			assertEquals(work, kept.getWork(null));
			assertEquals(stop, kept.getStop());
			assertNull(task.findAssignment(f.alpha()));
		};
		if (table) tableEdit(task, "Field.resourceInitials", "XX；CC");
		else task.setResourceInitials("XX;CC");
		retained.run();
		var peer = task.findAssignment(f.charlie());
		assertNotNull(peer);
		undo.undo();
		retained.run();
		assertNull(task.findAssignment(f.charlie()));
		assertFalse(undo.canUndo());
		undo.redo();
		retained.run();
		assertSame(peer, task.findAssignment(f.charlie()));
		assertFalse(undo.canRedo());
	}
	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	void aNewAmbiguousInitialMustRejectBeforeAnyMutation(boolean table) throws Exception {
		var f = fixture(0);
		var task = f.task();
		var pool = task.getProject().getResourcePool();
		var undo = task.getProject().getUndoController();
		var defaultAssignment = task.getAssignments().getFirst();
		var option = GeneralOption.getInstance();
		boolean auto = option.isAutomaticallyAddNewResourcesAndTasks();
		option.setAutomaticallyAddNewResourcesAndTasks(true);
		try {
			if (table) assertThrows(FieldParseException.class,
				() -> tableEdit(task, "Field.resourceInitials", "NEW;XX"));
			else assertThrows(FieldParseException.class, () -> task.setResourceInitials("NEW;XX"));
			assertSame(defaultAssignment, task.getAssignments().getFirst());
			assertEquals(1, task.getAssignments().size());
			assertEquals(3, pool.getResourceList().size());
			assertTrue(f.alpha().getAssignments().isEmpty());
			assertTrue(f.bravo().getAssignments().isEmpty());
			assertFalse(undo.canUndo());
		} finally {
			option.setAutomaticallyAddNewResourcesAndTasks(auto);
		}
	}
	@Test
	void twoRetainedSameInitialsCannotBeReducedToOneByAmbiguousText() throws Exception {
		var f = fixture(0);
		var task = f.task();
		task.setResourceNames("Alpha[25%];Bravo[50%]");
		var a = task.findAssignment(f.alpha());
		var b = task.findAssignment(f.bravo());
		var undo = task.getProject().getUndoController();
		undo.clear();
		assertThrows(FieldParseException.class, () -> tableEdit(task, "Field.resourceInitials", "XX;CC"));
		assertSame(a, task.findAssignment(f.alpha()));
		assertSame(b, task.findAssignment(f.bravo()));
		assertEquals(0.25D, a.getUnits());
		assertEquals(0.5D, b.getUnits());
		assertNull(task.findAssignment(f.charlie()));
		assertFalse(undo.canUndo());
	}
	@Test
	void twoRetainedSameInitialsCanStayWhenAppendingAnUnambiguousPeer() throws Exception {
		var f = fixture(0);
		var task = f.task();
		task.setResourceNames("Alpha[25%];Bravo[50%]");
		var a = task.findAssignment(f.alpha());
		var b = task.findAssignment(f.bravo());
		var undo = task.getProject().getUndoController();
		undo.clear();
		tableEdit(task, "Field.resourceInitials", "XX;XX;CC");
		assertSame(a, task.findAssignment(f.alpha()));
		assertSame(b, task.findAssignment(f.bravo()));
		assertEquals(0.25D, a.getUnits());
		assertEquals(0.5D, b.getUnits());
		assertNotNull(task.findAssignment(f.charlie()));
		undo.undo();
		assertSame(a, task.findAssignment(f.alpha()));
		assertSame(b, task.findAssignment(f.bravo()));
		assertNull(task.findAssignment(f.charlie()));
		assertFalse(undo.canUndo());
	}
	@Test
	void duplicateResourceNamesCannotSwitchTheRetainedIdentity() throws Exception {
		var f = fixture(0);
		var task = f.task();
		task.setResourceNames("Bravo[50%]");
		var b = task.findAssignment(f.bravo());
		f.alpha().setName("Twin");
		f.bravo().setName("Twin");
		task.getProject().getUndoController().clear();
		tableEdit(task, "Field.resourceNames", "Twin[25%];Charlie");
		assertSame(b, task.findAssignment(f.bravo()));
		assertEquals(0.25D, b.getUnits());
		assertNull(task.findAssignment(f.alpha()));
		assertNotNull(task.findAssignment(f.charlie()));
		task.getProject().getUndoController().undo();
		assertSame(b, task.findAssignment(f.bravo()));
		assertEquals(0.5D, b.getUnits());
		assertNull(task.findAssignment(f.charlie()));
	}
	@Test
	void namesAndInitialsUseLiteralCaseSensitiveValuesNotNumericRowIds() throws Exception {
		var f = fixture(0);
		var task = f.task();
		f.alpha().setName("ALPHA");
		f.alpha().setInitials("UP");
		f.bravo().setName("alpha");
		f.bravo().setInitials("up");
		f.charlie().setName(Long.toString(f.alpha().getId()));
		f.charlie().setInitials(Long.toString(f.alpha().getId()));
		task.setResourceNames("alpha");
		assertNotNull(task.findAssignment(f.bravo()));
		assertNull(task.findAssignment(f.alpha()));
		task.setResourceInitials("UP");
		assertNotNull(task.findAssignment(f.alpha()));
		assertNull(task.findAssignment(f.bravo()));
		task.setResourceNames(f.charlie().getName());
		assertNotNull(task.findAssignment(f.charlie()));
		assertNull(task.findAssignment(f.alpha()));
		task.setResourceNames("ALPHA");
		task.setResourceInitials(f.charlie().getInitials());
		assertNotNull(task.findAssignment(f.charlie()));
		assertNull(task.findAssignment(f.alpha()));
	}
	@Test
	void newUnambiguousNameStillCreatesOneWorkResource() throws Exception {
		var f = fixture(0);
		var task = f.task();
		var option = GeneralOption.getInstance();
		boolean auto = option.isAutomaticallyAddNewResourcesAndTasks();
		try {
			option.setAutomaticallyAddNewResourcesAndTasks(true);
			task.setResourceNames("新規 Engineer[50%]");
			var added = task.getAssignments().getFirst();
			var owner = (Resource) added.getRight();
			assertEquals("新規 Engineer", owner.getName());
			assertEquals(4, task.getProject().getResourcePool().getResourceList().size());
		} finally {
			option.setAutomaticallyAddNewResourcesAndTasks(auto);
		}
	}
	@Test
	void unassignedTaskCannotResolveDuplicateName() throws Exception {
		var f = fixture(0);
		f.alpha().setName("Twin");
		f.bravo().setName("Twin");
		assertThrows(FieldParseException.class, () -> f.task().setResourceNames("Twin"));
	}
	@Test
	void identityBasedAssignmentCanStillSelectTheSecondSameNamedResource() throws Exception {
		var f = fixture(0);
		f.alpha().setName("Twin");
		f.bravo().setName("Twin");
		var task = f.task();
		var chosen = task.getProject().getResourcePool().findById(f.bravo().getUniqueId());
		assertSame(f.bravo(), chosen);
		com.microproject.model.assignment.AssignmentService.getInstance().newAssignment(task, chosen, 0.5D, 0L, this);
		assertNotNull(task.findAssignment(f.bravo()));
		assertNull(task.findAssignment(f.alpha()));
		assertEquals(0.5D, task.findAssignment(f.bravo()).getUnits());
	}

	@Test
	void removeAmbiguousNamedPairThenUndoRestoresExactMembership() throws Exception {
		var f=fixture(0);var task=f.task();task.setResourceNames("Alpha[25%];Bravo[50%]");
		var a=task.findAssignment(f.alpha());var b=task.findAssignment(f.bravo());
		f.alpha().setName("Twin");f.bravo().setName("Twin");
		var undo=task.getProject().getUndoController();undo.clear();
		tableEdit(task,"Field.resourceNames","Charlie");
		var c=task.findAssignment(f.charlie());assertNotNull(c);assertNull(task.findAssignment(f.alpha()));assertNull(task.findAssignment(f.bravo()));
		undo.undo();assertSame(a,task.findAssignment(f.alpha()));assertSame(b,task.findAssignment(f.bravo()));assertNull(task.findAssignment(f.charlie()));assertEquals(.25,a.getUnits());assertEquals(.50,b.getUnits());assertFalse(undo.canUndo());
		undo.redo();assertNull(task.findAssignment(f.alpha()));assertNull(task.findAssignment(f.bravo()));assertSame(c,task.findAssignment(f.charlie()));assertFalse(undo.canRedo());
	}
	@Test
	void namesUnitOnlyHistoryCannotReResolveHistoricalDisplayText() throws Exception {
		var f=fixture(0);var task=f.task();task.setResourceNames("Bravo[50%]");
		f.alpha().setName("Twin");f.bravo().setName("Twin");var b=task.findAssignment(f.bravo());
		var undo=task.getProject().getUndoController();undo.clear();
		tableEdit(task,"Field.resourceNames","Twin[25%]");
		assertSame(b,task.findAssignment(f.bravo()));assertEquals(.25,b.getUnits());
		// Rename outside this task's history, leaving only Alpha with the old name.
		f.bravo().setName("New name");
		undo.undo();assertSame(b,task.findAssignment(f.bravo()));assertNull(task.findAssignment(f.alpha()));assertEquals(.5,b.getUnits());assertFalse(undo.canUndo());
		undo.redo();assertSame(b,task.findAssignment(f.bravo()));assertNull(task.findAssignment(f.alpha()));assertEquals(.25,b.getUnits());assertFalse(undo.canRedo());
	}

	@Test
	void extraOccurrenceOfAmbiguousLabelIsRejectedEvenIfAutoAddIsDisabled() throws Exception {
		var f=fixture(0);var task=f.task();task.setResourceNames("Bravo[50%]");var b=task.findAssignment(f.bravo());
		var option=GeneralOption.getInstance();boolean old=option.isAutomaticallyAddNewResourcesAndTasks();
		long actual=b.getActualWork(null),work=b.getWork(null),stop=b.getStop();var undo=task.getProject().getUndoController();undo.clear();task.setDirty(false);task.getProject().setGroupDirty(false);
		try { option.setAutomaticallyAddNewResourcesAndTasks(false);
			assertThrows(FieldParseException.class,()->task.setResourceInitials("XX;XX"));
			assertThrows(FieldParseException.class,()->task.setResourceNames("Bravo[50%];Alpha[50%];Unknown"));
			assertSame(b,task.findAssignment(f.bravo()));assertEquals(.5,b.getUnits());assertEquals(actual,b.getActualWork(null));assertEquals(work,b.getWork(null));assertEquals(stop,b.getStop());assertNull(task.findAssignment(f.alpha()));assertEquals(3,task.getProject().getResourcePool().getResourceList().size());assertFalse(undo.canUndo());assertFalse(task.isDirty());assertFalse(task.getProject().isGroupDirty());
		} finally {option.setAutomaticallyAddNewResourcesAndTasks(old);}
	}
	@Test void ambiguousEditableNamedPairRefusesRatherThanMappingDifferentRates() throws Exception {
		var f=fixture(0);var task=f.task();task.setResourceNames("Alpha[25%];Bravo[50%]");var a=task.findAssignment(f.alpha());var b=task.findAssignment(f.bravo());
		f.alpha().setName("Twin");f.bravo().setName("Twin");var undo=task.getProject().getUndoController();undo.clear();
		assertThrows(FieldParseException.class,()->task.setResourceNames("Twin[75%];Twin[25%]"));
		assertSame(a,task.findAssignment(f.alpha()));assertSame(b,task.findAssignment(f.bravo()));assertEquals(.25,a.getUnits());assertEquals(.5,b.getUnits());assertFalse(undo.canUndo());
	}
	@Test void mixedMaterialAndLaborSameNamePreservesRetainedResource() throws Exception {
		var f=fixture(0);var task=f.task();f.alpha().setResourceTypeKind(com.microproject.model.resource.ResourceType.Kind.MATERIAL);f.alpha().setMaterialLabel("kg");task.setResourceNames("Bravo[50%]");var b=task.findAssignment(f.bravo());f.alpha().setName("Twin");f.bravo().setName("Twin");
		task.setResourceNames("Twin[25%]");assertSame(b,task.findAssignment(f.bravo()));assertNull(task.findAssignment(f.alpha()));assertEquals(.25,b.getUnits());
	}
}
