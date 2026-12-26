/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.transaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** #410: the captured state of a document and its way back. */
class ModelMementoTest {
	private static final long DAY = 8L * 60L * 60L * 1000L;

	@Test
	void restoresFieldsLinksAssignmentsRowsAndCountersIntoTheSameObjects() throws Exception {
		Project project = project("restore");
		NormalTask first = task(project, "First");
		NormalTask second = task(project, "Second");
		Dependency link = DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);
		var resource = project.getResourcePool().newResourceInstance();
		Assignment assignment = AssignmentService.getInstance().newAssignment(first, resource, 1.0D, 0L, this);
		project.recalculate();
		int rows = project.getTaskList().size();
		long finish = second.getEnd();

		ModelMemento memento = ModelMemento.capture(List.of(project), 16);
		assertEquals(List.of(), memento.differences());
		first.setName("Renamed");
		first.setDuration(5L * DAY);
		DependencyService.getInstance().remove(link, this, true);
		AssignmentService.getInstance().remove(assignment, this, true);
		task(project, "Third");
		project.recalculate();
		assertFalse(memento.differences().isEmpty());

		memento.restore();
		assertEquals(List.of(), memento.differences());
		assertEquals("First", first.getName());
		assertEquals(finish, second.getEnd());
		assertEquals(rows, project.getTaskList().size());
		assertSame(link, second.getPredecessorList().findLeft(first));
		assertSame(assignment, first.findAssignment(resource));
		project.recalculate();
		assertEquals(finish, second.getEnd(), "the restored document calculates as before");
	}

	@Test
	void doesNotEnterAnotherDocumentThroughAnythingTheyShare() {
		Project project = project("own");
		Project other = project("other");
		task(project, "Own task");
		NormalTask foreign = task(other, "Foreign task");
		other.setWorkCalendar(project.getWorkCalendar());

		ModelMemento memento = ModelMemento.capture(List.of(project), 16);
		assertEquals(List.of(project), memento.captured(Project.class));
		assertFalse(memento.captured(NormalTask.class).contains(foreign));
		foreign.setName("Changed meanwhile");
		memento.restore();
		assertEquals("Changed meanwhile", foreign.getName());
		assertTrue(other.getTaskList().contains(foreign));
	}

	private static Project project(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(DAY);
		return task;
	}
}
