/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.nio.file.Path;
import com.microproject.exchange.LocalFileImporter;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.calendar.WorkDay;
import com.microproject.model.calendar.CalendarService;
import com.microproject.exchange.MpoFileImporter;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.mpxj.ProjectFile;
import org.mpxj.mspdi.MSPDIReader;

class ResourceExportProjectionTest {
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

	private record Fixture(Project project, ResourceImpl outline, ResourceImpl detached) { }

	private Fixture fixture() {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("Pool", undo);
		var project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		opened.open(project);
		// Insertion order is deliberately opposite to the outline-first export order.
		var detached = pool.newResourceInstance();
		var outline = (ResourceImpl) pool.createScriptedResource();
		outline.setName("Same name");
		detached.setName("Same name");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		project.getSchedulingAlgorithm().addObject(task);
		task.setName("Assigned to detached");
		AssignmentService.getInstance().newAssignment(task, detached, 1.0d, 0L, this);
		return new Fixture(project, outline, detached);
	}

	@Test
	void bothXmlWritersPreserveCanonicalResourceOrderAndDetachedAssignmentIdentity() throws Exception {
		var imported = new LocalFileImporter();
		imported.setFileName(Path.of("..", "..", "samples", "Commercial construction project plan2.pod").toAbsolutePath().toString());
		imported.importFile(); // genuine legacy open resets the local ID allocator
		var f = fixture();
		assertTrue(f.outline().getUniqueId() < 0 && f.detached().getUniqueId() < 0);
		assertNotEquals(f.outline().getUniqueId(), f.detached().getUniqueId());
		var pool = f.project().getResourcePool();
		var retained = pool.newResourceInstance();
		pool.setResourceUniqueId(retained, 1L); // persisted positive UID, not a generated row number
		retained.setName("Persisted UID");
		f.outline().setInitials("OO");
		f.detached().setInitials("DD");
		var outlineCalendar = WorkingCalendar.getInstanceBasedOn(CalendarService.getInstance().getStandardInstance());
		outlineCalendar.setName("Outline calendar");
		outlineCalendar.setWeekDay(1, new WorkDay());
		f.outline().setWorkCalendar(outlineCalendar);
		var detachedCalendar = WorkingCalendar.getInstanceBasedOn(CalendarService.getInstance().getStandardInstance());
		detachedCalendar.setName("Detached calendar");
		detachedCalendar.setWeekDay(2, new WorkDay());
		f.detached().setWorkCalendar(detachedCalendar);
		var writer = new MSPDISerializer();
		var sidecarIds = MPXConverter.exportedResourceIdentities(f.project());
		assertEquals(1L, sidecarIds.get(retained.getUniqueId()));
		for (boolean standalone : new boolean[] {true, false}) {
			var bytes = new ByteArrayOutputStream();
			if (standalone) writer.saveProjectOrThrow(f.project(), bytes);
			else writer.saveEmbeddedMpoProjectOrThrow(f.project(), bytes);
			var exported = new MSPDIReader().read(new ByteArrayInputStream(bytes.toByteArray()));
			var outlineId = writer.exportedResource(f.outline()).getUniqueID();
			var detachedId = writer.exportedResource(f.detached()).getUniqueID();
			var retainedId = writer.exportedResource(retained).getUniqueID();
			var unassignedId = writer.exportedResource(ResourceImpl.getUnassignedInstance()).getUniqueID();
			assertNotEquals(outlineId, detachedId);
			assertEquals(1, retainedId);
			assertEquals(List.of(unassignedId, outlineId, detachedId, retainedId),
				exported.getResources().stream().map(org.mpxj.Resource::getUniqueID).toList());
			assertEquals(4L, exported.getResources().stream().map(org.mpxj.Resource::getID).distinct().count());
			assertEquals("Same name", exported.getResourceByUniqueID(detachedId).getName());
			assertEquals("OO", exported.getResourceByUniqueID(outlineId).getInitials());
			assertEquals("DD", exported.getResourceByUniqueID(detachedId).getInitials());
			assertFalse(exported.getResourceByUniqueID(outlineId).getCalendar().isWorkingDay(java.time.DayOfWeek.MONDAY));
			assertTrue(exported.getResourceByUniqueID(detachedId).getCalendar().isWorkingDay(java.time.DayOfWeek.MONDAY));
			assertFalse(exported.getResourceByUniqueID(detachedId).getCalendar().isWorkingDay(java.time.DayOfWeek.TUESDAY));
			assertNotEquals(exported.getResourceByUniqueID(outlineId).getCalendar().getUniqueID(),
				exported.getResourceByUniqueID(detachedId).getCalendar().getUniqueID());
			assertEquals(List.of(detachedId), exported.getResourceAssignments().stream()
				.map(org.mpxj.ResourceAssignment::getResourceUniqueID).toList());
			assertEquals(sidecarIds.get(f.outline().getUniqueId()), outlineId.longValue());
			assertEquals(sidecarIds.get(f.detached().getUniqueId()), detachedId.longValue());
			assertEquals(sidecarIds, MPXConverter.exportedResourceIdentities(f.project()));
		}

		// The real MPO reader must preserve the assigned endpoint on load and resave.
		Project current = f.project();
		for (int pass = 0; pass < 2; pass++) {
			var bytes = new ByteArrayOutputStream();
			var mpo = new MpoFileImporter();
			assertTrue(mpo.saveProject(current, bytes));
			current = opened.open(mpo.loadProject(new ByteArrayInputStream(bytes.toByteArray())));
			var reloaded = current.getResourcePool();
			var outline = reloaded.getResourceList().stream().filter(r -> "OO".equals(r.getInitials())).findFirst().orElseThrow();
			var detached = reloaded.getResourceList().stream().filter(r -> "DD".equals(r.getInitials())).findFirst().orElseThrow();
			assertEquals(sidecarIds.get(f.outline().getUniqueId()).longValue(), outline.getUniqueId());
			assertEquals(sidecarIds.get(f.detached().getUniqueId()).longValue(), detached.getUniqueId());
			long monday = java.time.Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
			long mondayEnd = monday + 9 * 3_600_000L;
			assertEquals(0L, outline.getWorkCalendar().compare(mondayEnd, monday, false));
			assertTrue(detached.getWorkCalendar().compare(mondayEnd, monday, false) > 0L);
			assertTrue(outline.getAssignments().isEmpty());
			assertEquals(1, detached.getAssignments().size());
			var task = current.getTasks().stream().filter(t -> "Assigned to detached".equals(t.getName())).findFirst().orElseThrow();
			assertSame(detached.getAssignments().getFirst(), ((NormalTask) task).findAssignment(detached));
		}
	}

	@Test
	void failedConversionDoesNotPublishResourceRowsFromIncompleteProject() throws Exception {
		var previous = fixture();
		var incomplete = fixture();
		var writer = new MSPDISerializer() {
			@Override protected Map<org.mpxj.Task, Task> saveTasks(Project project, ProjectFile target,
					Map<ResourceImpl, org.mpxj.Resource> resources) throws Exception {
				if (project == incomplete.project()) {
					assertNotNull(resources.get(incomplete.detached()));
					throw new IOException("interrupted after resources");
				}
				return super.saveTasks(project, target, resources);
			}
		};
		writer.serializeProject(previous.project());
		assertNotNull(writer.exportedResource(previous.detached()));
		assertThrows(IOException.class, () -> writer.serializeProject(incomplete.project()));
		assertNull(writer.exportedResource(incomplete.detached()));
		assertNull(writer.exportedResource(previous.detached()));
		writer.serializeProject(previous.project());
		assertNotNull(writer.exportedResource(previous.detached()));
		assertNull(writer.exportedResource(incomplete.detached()));
	}
}
