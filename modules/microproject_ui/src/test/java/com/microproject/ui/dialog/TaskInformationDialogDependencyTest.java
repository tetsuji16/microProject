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
package com.microproject.ui.dialog;

import org.junit.jupiter.api.Test;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.OpenProjectFileIdentity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

class TaskInformationDialogDependencyTest {
	@Test
	void createsDefaultFinishToStartPredecessorAndSuccessorLinks() throws Exception {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("test", undoController), undoController);
		NormalTask predecessor = addTask(project);
		NormalTask current = addTask(project);
		NormalTask successor = addTask(project);

		Dependency predecessorLink = TaskInformationDialog.createDependency(current, predecessor, true, this);
		Dependency successorLink = TaskInformationDialog.createDependency(current, successor, false, this);

		assertSame(predecessor, predecessorLink.getPredecessor());
		assertSame(current, predecessorLink.getSuccessor());
		assertSame(current, successorLink.getPredecessor());
		assertSame(successor, successorLink.getSuccessor());
		assertEquals(DependencyType.Kind.FS.code(), predecessorLink.getDependencyType());
		assertEquals(DependencyType.Kind.FS.code(), successorLink.getDependencyType());
		assertEquals(1, current.getPredecessorList().size());
		assertEquals(1, current.getSuccessorList().size());
	}

	@Test
	void offersTasksFromOtherOpenProjectsForCrossProjectLinks() throws Exception {
		Project firstProject = newProject("First");
		Project secondProject = newProject("Second");
		NormalTask current = addTask(firstProject);
		NormalTask localCandidate = addTask(firstProject);
		NormalTask crossProjectCandidate = addTask(secondProject);

		List<com.microproject.model.task.Task> candidates = TaskDependencyChoices.linkableTasks(
				current, true, List.of(firstProject, secondProject));

		assertEquals(2, candidates.size());
		assertTrue(candidates.contains(localCandidate));
		assertTrue(candidates.contains(crossProjectCandidate));
		for (DependencyType.Kind kind : DependencyType.Kind.values()) {
			long lag = kind.code() * 1000L;
			Dependency dependency = TaskInformationDialog.createDependency(current, crossProjectCandidate, true, kind.code(), lag, this);
			assertSame(crossProjectCandidate, dependency.getPredecessor());
			assertSame(current, dependency.getSuccessor());
			assertEquals(kind.code(), dependency.getDependencyType());
			assertEquals(lag, dependency.getLag());
			DependencyService.getInstance().remove(dependency, this, false);
		}
	}

	/** Issue #3571: projects compare by name, but each of them is a document of its own. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = { true, false })
	void offersTheTasksOfBothProjectsWithOneNameAndEachTaskOnce(boolean predecessors) throws Exception {
		Project current = newProject("Plan");
		Project other = newProject("Plan");
		try {
			assertEquals(current, other, "fixture must exercise name equality");
			org.junit.jupiter.api.Assertions.assertNotSame(current, other);
			NormalTask selected = addTask(current);
			NormalTask localCandidate = addTask(current);
			NormalTask otherCandidate = addTask(other);
			localCandidate.setName("Local candidate");
			otherCandidate.setName("Other candidate");

			// The dialog passes the portfolio and the open windows, so a project usually arrives twice.
			List<Project> projects = TaskDependencyChoices.linkableProjects(selected, List.of(current, other, current, other));
			assertEquals(2, projects.size());
			assertSame(current, projects.get(0));
			assertSame(other, projects.get(1));
			List<com.microproject.model.task.Task> candidates = TaskDependencyChoices.linkableTasks(selected, predecessors, projects);
			assertEquals(2, candidates.size());
			assertSame(localCandidate, candidates.get(0));
			assertSame(otherCandidate, candidates.get(1));
			assertEquals("Plan: Local candidate", TaskDependencyChoices.chooserDisplayName(localCandidate));
			assertEquals("Plan: Other candidate", TaskDependencyChoices.chooserDisplayName(otherCandidate));
		} finally {
			other.dispose();
			current.dispose();
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"unsaved", "shared", "subproject", "external"})
	void separateDocumentShapesKeepTheirOriginalLinkPolicy(String shape,
			@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
		Project first = newProject("Before"), second = newProject("After");
		try {
			for (Project project : List.of(first, second)) {
				project.getResourcePool().setLocal(true);
				project.setLocal(true);
				project.initialize(false, false);
				project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(
					java.nio.file.Files.createFile(root.resolve(project.getName() + ".mpo")).toString()));
			}
			var before = first.createScriptedTask();
			var after = second.createScriptedTask();
			assertTrue(TaskCommandGateway.captureCrossDocumentCreations(after, List.of(before), true).containsKey(before));
			switch (shape) {
				case "unsaved" -> first.setOpenedFileIdentity(null);
				case "shared" -> first.setSharedResourcePoolFile("resources.mpo");
				case "subproject" -> first.setOpenedAsSubproject(true);
				case "external" -> before.setExternal(true);
				default -> throw new AssertionError(shape);
			}
			assertTrue(TaskCommandGateway.captureCrossDocumentCreations(after, List.of(before), true).isEmpty());
			if (shape.equals("external")) {
				var denied = org.junit.jupiter.api.Assertions.assertThrows(com.microproject.association.InvalidAssociationException.class,
					() -> TaskInformationDialog.createDependency(after, before, true, this));
				assertEquals(com.microproject.i18n.Messages.getString("Message.cantLinkToExternal"), denied.getMessage());
			} else {
				var edge = TaskInformationDialog.createDependency(after, before, true, this);
				assertSame(edge, before.getSuccessorList().findRight(after));
				assertSame(edge, after.getPredecessorList().findLeft(before));
			}
		} finally {
			second.dispose();
			first.dispose();
		}
	}

	@Test
	void dependencyTypeChoicesExposeAllMicrosoftProjectLinkTypes() {
		TaskInformationDialog.DependencyTypeChoice[] choices = TaskInformationDialog.dependencyTypeChoices();
		assertEquals(4, choices.length);
		assertTrue(choices[0].toString().contains("FS"));
		assertTrue(choices[1].toString().contains("SS"));
		assertTrue(choices[2].toString().contains("FF"));
		assertTrue(choices[3].toString().contains("SF"));
	}

	@Test
	void persistedCrossProjectEndpointDisplayIncludesItsSourceProject() {
		Project first = newProject("First project");
		Project second = newProject("Second project");
		NormalTask current = addTask(first);
		NormalTask external = addTask(second);
		current.setName("Same task name");
		external.setName("Same task name");
		current.setOwningProject(first);
		external.setOwningProject(second);

		assertEquals("Second project: Same task name", TaskDependencyChoices.dependencyDisplayName(current, external));
		assertEquals("Same task name", TaskDependencyChoices.dependencyDisplayName(current, current));
	}

	@Test
	void crossProjectChooserUsesOwningSourceProjectForProjectedTaskLabels() {
		Project master = newProject("Master");
		Project source = newProject("Source plan");
		NormalTask projected = addTask(master);
		projected.setName("Design");
		projected.setOwningProject(source);

		assertEquals("Source plan: Design", TaskDependencyChoices.chooserDisplayName(projected));
	}

	private Project newProject(String name) {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undoController), undoController);
		project.setName(name);
		return project;
	}

	private NormalTask addTask(Project project) {
		NormalTask task = new NormalTask(project);
		project.connectTask(task);
		return task;
	}
}
