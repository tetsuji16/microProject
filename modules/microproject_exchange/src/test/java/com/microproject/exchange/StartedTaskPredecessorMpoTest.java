/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.node.Node;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** #2457: a started task delayed by a new predecessor keeps covering its assignment through Undo, save and reopen. */
class StartedTaskPredecessorMpoTest {
	private static final long HOUR = 3_600_000L;
	private static final long START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void startedTaskWithANewPredecessorKeepsItsDatesThroughUndoSaveAndReopen(@TempDir Path dir) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("started", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask predecessor = (NormalTask) project.createLocalTaskNode(null).getImpl();
		predecessor.setName("Predecessor");
		predecessor.setDuration(4 * 8 * HOUR);
		Node parentNode = project.createLocalTaskNode(null);
		((NormalTask) parentNode.getImpl()).setName("Parent");
		NormalTask child = (NormalTask) project.createLocalTaskNode(parentNode).getImpl();
		child.setName("Child");
		var worker = project.getResourcePool().newResourceInstance();
		worker.setName("Worker");
		AssignmentService.getInstance().newAssignment(child, worker, 1D, 0L, this);
		child.setDuration(8 * HOUR);
		project.recalculate();
		child.setPercentComplete(0.5D);
		project.recalculate();
		List<Long> unlinked = state(project);
		undo.discardAllEdits();

		DependencyService.getInstance().newDependency(predecessor, child, DependencyType.Kind.FS, 0L, this, project);
		project.recalculate();
		List<Long> linked = state(project);
		assertCovered(project);
		undo.undo();
		project.recalculate();
		assertEquals(unlinked, state(project), "Undo of the link puts the started task back");
		undo.redo();
		project.recalculate();
		assertEquals(linked, state(project), "Redo moves the remaining work again");

		Path file = dir.resolve("started.mpo");
		save(project, file);
		Project reopened = opened.open(load(file));
		assertEquals(linked, state(reopened), "as saved");
		reopened.recalculate();
		reopened.recalculate();
		assertEquals(linked, state(reopened), "after two recalculations");
		assertCovered(reopened);
	}

	private static void assertCovered(Project project) {
		NormalTask child = task(project, "Child");
		Assignment assignment = (Assignment) child.getRealAssignments().getFirst();
		assertEquals(assignment.getEnd(), child.getEnd(), "the task finishes with its assignment");
		assertEquals(child.getEnd(), task(project, "Parent").getEnd(), "the summary covers its child");
	}

	private static List<Long> state(Project project) {
		NormalTask child = task(project, "Child");
		NormalTask parent = task(project, "Parent");
		Assignment assignment = (Assignment) child.getRealAssignments().getFirst();
		return List.of(parent.getStart(), parent.getEnd(), child.getStart(), child.getEnd(), child.getActualStart(),
			assignment.getStart(), assignment.getEnd(), assignment.getActualWork(null), assignment.getRemainingWork());
	}

	private static NormalTask task(Project project, String name) {
		for (Task task : project.getTaskList())
			if (name.equals(task.getName()))
				return (NormalTask) task;
		throw new AssertionError(name);
	}

	private static void save(Project project, Path path) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(path.toString());
		writer.exportFile();
		assertNotNull(writer.getCommittedNativeArchive());
	}

	private static Project load(Path path) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		return reader.getProject();
	}
}
