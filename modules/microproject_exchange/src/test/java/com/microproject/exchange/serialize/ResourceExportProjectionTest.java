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
		var f = fixture();
		var writer = new MSPDISerializer();
		for (boolean standalone : new boolean[] {true, false}) {
			var bytes = new ByteArrayOutputStream();
			if (standalone) writer.saveProjectOrThrow(f.project(), bytes);
			else writer.saveEmbeddedMpoProjectOrThrow(f.project(), bytes);
			var exported = new MSPDIReader().read(new ByteArrayInputStream(bytes.toByteArray()));
			var outlineId = writer.exportedResource(f.outline()).getUniqueID();
			var detachedId = writer.exportedResource(f.detached()).getUniqueID();
			var unassignedId = writer.exportedResource(ResourceImpl.getUnassignedInstance()).getUniqueID();
			assertNotEquals(outlineId, detachedId);
			assertEquals(List.of(unassignedId, outlineId, detachedId),
				exported.getResources().stream().map(org.mpxj.Resource::getUniqueID).toList());
			assertEquals("Same name", exported.getResourceByUniqueID(detachedId).getName());
			assertEquals(List.of(detachedId), exported.getResourceAssignments().stream()
				.map(org.mpxj.ResourceAssignment::getResourceUniqueID).toList());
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
