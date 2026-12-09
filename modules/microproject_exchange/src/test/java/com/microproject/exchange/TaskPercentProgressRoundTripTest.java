/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.List;
import java.util.Set;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.field.FieldContext;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.assignment.timesheet.TimesheetStatus;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.TaskProgressService;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;

class TaskPercentProgressRoundTripTest {
	private static final long HOUR = 3_600_000L;
	@TempDir Path directory;

	@Test
	void taskTableFixedRibbonAndEquivalentGanttBoundaryKeepActualsAndTotalWork() throws Exception {
		for (boolean assigned : new boolean[] {false, true}) {
			for (String route : List.of("table", "ribbon", "gantt")) {
				NormalTask task = fixture(assigned);
				Project project = task.getOwningProject();
				long start = task.getStart();
				long stop = task.getEffectiveWorkCalendar().add(start, 8L * HOUR, true);
				switch (route) {
					case "table" -> {
						var context = new FieldContext();
						context.setTaskSheetUpdate(true);
						Configuration.getFieldFromId("Field.percentComplete").setValue(task, this, "50%", context);
					}
					case "ribbon" -> assertTrue(new TaskProgressService().setPercentComplete(project, List.of(task), 0.5D)
						.change().hasChanged());
					default -> assertTrue(ScheduleService.getInstance().setCompleted(this, task, stop,
						project.getUndoController().getEditSupport()));
				}
				assertActuals(task, start, stop);
				assertActuals(reopen(task, route + "-" + assigned), start, stop);
				Element xml = exportTask(project);
				assertEquals("50", text(xml, "PercentComplete"));
				assertEquals("PT8H0M0S", text(xml, "ActualDuration"));
				assertEquals("2030-03-11T08:00:00", text(xml, "ActualStart"));
				assertEquals("2030-03-11T17:00:00", text(xml, "Stop"));
				assertEquals("PT8H0M0S", text(xml, "ActualWork"));
				assertEquals("PT8H0M0S", text(xml, "RemainingWork"));
			}
		}
	}

	@Test
	void ordinaryNamedArchiveReadAloneDoesNotAuthorActualsButExplicitEqualInputDoes() throws Exception {
		NormalTask original = fixture(true);
		original.setImportedPercentComplete(0.5D);
		NormalTask task = reopen(original, "display-only");
		assertEquals(0.5D, task.getPercentComplete(), 1e-9D);
		assertEquals(0L, task.getActualStart());
		assertEquals(0L, task.getActualWork(null));
		assertTrue(new TaskProgressService().setPercentComplete(task.getOwningProject(), List.of(task), 0.5D)
			.change().hasChanged());
		assertActuals(task, original.getStart(),
			original.getEffectiveWorkCalendar().add(original.getStart(), 8L * HOUR, true));
	}

	@Test
	void protectedIntegratedNamedAndDefaultAssignmentWorkSurvivesNativeIndependently() throws Exception {
		for (boolean named : new boolean[] {false, true}) {
			NormalTask task = fixture(named);
			task.setPercentComplete(0.25D);
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			assignment.setTimesheetStatus(TimesheetStatus.Kind.INTEGRATED);
			var result = new TaskProgressService().setPercentComplete(task.getOwningProject(), List.of(task), 0.5D);
			assertTrue(result.unsupportedSelection());
			assertTrue(result.affectedTaskIds().isEmpty());
			assertEquals(0.25D, task.getPercentComplete(), 1e-9D);
			assertWork(assignment, 4L, 12L);
			assertEquals(TimesheetStatus.Kind.INTEGRATED, assignment.getTimesheetStatusKind());
			NormalTask persisted = reopen(task, "protected-" + named);
			assertWork((Assignment) persisted.getAssignments().getFirst(), 4L, 12L);
			assertEquals(task.getPercentComplete(), persisted.getPercentComplete(), 1e-9D);
		}
	}

	@Test
	void discreteZeroWorkMilestoneProgressDoesNotManufactureWorkOnReopen() throws Exception {
		NormalTask milestone = fixture(false);
		milestone.setDuration(0L);
		milestone.getOwningProject().recalculate();
		assertTrue(milestone.isMilestone());
		assertEquals(0L, Duration.millis(milestone.getWork(null)));
		var service = new TaskProgressService();
		assertTrue(service.setPercentComplete(milestone.getOwningProject(), List.of(milestone), 0.5D)
			.unsupportedSelection());
		assertTrue(service.setPercentComplete(milestone.getOwningProject(), List.of(milestone), 1D).change().hasChanged());
		NormalTask persisted = reopen(milestone, "completed-milestone");
		assertEquals(1D, persisted.getPercentComplete(), 1e-9D);
		assertEquals(0L, Duration.millis(persisted.getWork(null)));
		assertEquals(0L, Duration.millis(persisted.getActualWork(null)));
	}

	@Test
	void progressUndoAndRedoKeepLaterActualsFromRealNativeCollaborationRefresh() throws Exception {
		for (boolean named : new boolean[] {false, true}) {
			Project seed = fixture(named).getOwningProject();
			NormalTask independent = (NormalTask) seed.createLocalTaskNode(null).getImpl();
			independent.setName("Independent actuals");
			independent.setDuration(16L * HOUR);
			if (named) {
				var resource = seed.getResourcePool().createScriptedResource();
				resource.setName("Independent labor");
				AssignmentService.getInstance().newAssignment(independent, resource, 1D, 0L, this);
			}
			seed.recalculate();
			ProjectMergeService merge = new ProjectMergeService();
			Path shared = save(seed, "shared-" + named);
			Project local = merge.loadExternalProject(shared.toString());
			Project peer = merge.loadExternalProject(shared.toString());
			NormalTask first = namedTask(local, "Progress subject");
			NormalTask second = namedTask(local, "Independent actuals");
			NormalTask peerSecond = namedTask(peer, "Independent actuals");
			assertEquals(second.getUniqueId(), peerSecond.getUniqueId());
			var localHistory = new TaskProgressService().setPercentComplete(local, List.of(first), 0.5D).change();
			Set<Long> protectedLocalOwner = Set.of(first.getUniqueId());

			peerSecond.setPercentComplete(0.25D);
			var firstRefresh = merge.applyExternalTaskUpdates(local,
				save(peer, "peer-25-" + named).toString(), protectedLocalOwner);
			assertEquals(1, firstRefresh.getUpdatedTaskCount());
			assertEquals(4L * HOUR, second.getActualWork(null));
			long firstPeerStop = second.getStop();
			localHistory.undo();
			assertEquals(0L, first.getActualWork(null));
			assertEquals(0.25D, second.getPercentComplete(), 1e-9D);
			assertEquals(firstPeerStop, second.getStop());
			assertWork((Assignment) second.getAssignments().getFirst(), 4L, 12L);

			peerSecond.setPercentComplete(0.5D);
			var secondRefresh = merge.applyExternalTaskUpdates(local,
				save(peer, "peer-50-" + named).toString(), protectedLocalOwner);
			assertEquals(1, secondRefresh.getUpdatedTaskCount());
			long secondPeerStop = second.getStop();
			localHistory.redo();
			assertEquals(8L * HOUR, first.getActualWork(null));
			assertEquals(secondPeerStop, second.getStop());
			assertWork((Assignment) second.getAssignments().getFirst(), 8L, 8L);
		}
	}

	private static void assertActuals(NormalTask task, long start, long stop) {
		assertEquals(0.5D, task.getPercentComplete(), 1e-9D);
		assertEquals(start, task.getActualStart());
		assertEquals(0L, task.getActualFinish());
		assertEquals(stop, task.getStop());
		assertEquals(8L * HOUR, Duration.millis(task.getActualDuration()));
		assertEquals(8L * HOUR, Duration.millis(task.getRemainingDuration()));
		assertEquals(8L * HOUR, Duration.millis(task.getActualWork(null)));
		assertEquals(16L * HOUR, Duration.millis(task.getWork(null)));
		Assignment assignment = (Assignment) task.getAssignments().getFirst();
		assertEquals(0.5D, assignment.getPercentComplete(), 1e-9D);
		assertEquals(start, assignment.getActualStart());
		assertEquals(stop, assignment.getStop());
		assertWork(assignment, 8L, 8L);
	}

	private static void assertWork(Assignment assignment, long actual, long remaining) {
		assertEquals(actual * HOUR, assignment.getActualWork(null));
		assertEquals(remaining * HOUR, assignment.getRemainingWork());
		assertEquals((actual + remaining) * HOUR, assignment.getWork(null));
	}

	private NormalTask reopen(NormalTask task, String name) throws Exception {
		Path file = save(task.getOwningProject(), name);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		Project project = reader.getProject();
		assertNotSame(task.getOwningProject(), project);
		return namedTask(project, "Progress subject");
	}

	private static NormalTask namedTask(Project project, String name) {
		return (NormalTask) project.getTasks().stream().filter(other -> name.equals(other.getName()))
			.findFirst().orElseThrow();
	}

	private Path save(Project project, String name) throws Exception {
		Path file = directory.resolve(name + ".mpo");
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		return file;
	}

	private static Element exportTask(Project project) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertTrue(new MSPDISerializer().saveProject(project, bytes));
		var factory = DocumentBuilderFactory.newInstance();
		factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
		var tasks = factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes.toByteArray())).getElementsByTagName("Task");
		for (int index = 0; index < tasks.getLength(); index++) {
			var candidate = (Element) tasks.item(index);
			if ("Progress subject".equals(text(candidate, "Name"))) return candidate;
		}
		throw new AssertionError("Task missing from the actual MSPDI XML");
	}

	private static String text(Element node, String tag) {
		var field = node.getElementsByTagName(tag).item(0);
		return field == null ? null : field.getTextContent();
	}

	private static NormalTask fixture(boolean named) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("task-percent-test", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setStartDate(DateTime.calendarInstance(2030, Calendar.MARCH, 11).getTimeInMillis());
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Progress subject");
		task.setDuration(16L * HOUR);
		if (named) {
			var resource = pool.createScriptedResource();
			resource.setName("Named labor");
			AssignmentService.getInstance().newAssignment(task, resource, 1D, 0L, TaskPercentProgressRoundTripTest.class);
		}
		project.recalculate();
		return task;
	}
}
