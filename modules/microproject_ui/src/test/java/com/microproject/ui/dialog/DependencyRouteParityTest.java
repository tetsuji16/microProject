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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import com.microproject.association.InvalidAssociationException;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskDependencyIntent;
import com.microproject.undo.DataFactoryUndoController;

/**
 * Links the same two tasks from the four places a user can add a dependency: a Gantt drag, a
 * Network Diagram drag, the ribbon Link command and the Task Information dialog. Every route must
 * report the same outcome and leave the same model and Undo history for a new link, a duplicate
 * link and a link that would create a cycle. Removing a link from the ribbon and from the
 * dependency dialog that the Gantt chart and the Network Diagram open must also match.
 */
class DependencyRouteParityTest {
	private enum Route { GANTT, NETWORK, RIBBON, TASK_INFORMATION }

	private enum Outcome { CHANGED, NO_CHANGE, REJECTED }

	private record Observation(Outcome outcome, String links, long revisionDelta, boolean undoable) {
		@Override public String toString() {
			return outcome + " links=" + links + " revision+" + revisionDelta + " undo=" + undoable;
		}
	}

	@Test
	void everyRouteGivesTheSameResultForNewDuplicateAndCyclicLinks() throws Exception {
		Map<Route, List<String>> journals = new EnumMap<>(Route.class);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				for (Route route : Route.values())
					journals.put(route, exercise(route));
			} catch (Exception | AssertionError thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() != null) throw new AssertionError("dependency route failed on the EDT", failure.get());
		List<String> expected = List.of(
			"link: CHANGED links=After<-Before FS 0 revision+1 undo=true",
			"undo: links=none",
			"redo: links=After<-Before FS 0",
			"duplicate: NO_CHANGE links=After<-Before FS 0 revision+0 undo=false",
			"reverse: REJECTED links=After<-Before FS 0 revision+0 undo=false");
		for (Route route : Route.values())
			assertEquals(expected, journals.get(route), route.name());
	}

	private enum RemovalRoute { RIBBON_UNLINK, DEPENDENCY_DIALOG }

	@Test
	void ribbonUnlinkAndTheDependencyDialogRemoveTheSameLinkTheSameWay() throws Exception {
		Map<RemovalRoute, List<String>> journals = new EnumMap<>(RemovalRoute.class);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				for (RemovalRoute route : RemovalRoute.values())
					journals.put(route, exerciseRemoval(route));
			} catch (Exception | AssertionError thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() != null) throw new AssertionError("dependency removal failed on the EDT", failure.get());
		List<String> expected = List.of(
			"remove: CHANGED links=none revision+1 undo=true",
			"undo: links=After<-Before SS 0",
			"redo: links=none");
		for (RemovalRoute route : RemovalRoute.values())
			assertEquals(expected, journals.get(route), route.name());
	}

	private static List<String> exerciseRemoval(RemovalRoute route) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("dependency-removal-" + route, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask before = project.createScriptedTask();
		before.setName("Before");
		NormalTask after = project.createScriptedTask();
		after.setName("After");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createAntiAssignmentFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), route.name(), null);
		try {
			cache.update();
			Dependency edge = TaskCommandGateway.createLocalDependency(project, before, after,
				DependencyType.Kind.SS, 0L, route);
			undo.clear();
			boolean undoBefore = undo.canUndo();
			long revision = project.getMutationState().revision();
			Outcome outcome;
			try {
				outcome = switch (route) {
				case RIBBON_UNLINK -> status(TaskCommandGateway.execute(cache, new TaskDependencyIntent(
					TaskDependencyIntent.Operation.UNLINK, List.of(row(project, cache, before), row(project, cache, after)),
					cache.getVisibleNodes().getProjectionIndex().topologyRevision(), null), route));
				case DEPENDENCY_DIALOG -> TaskCommandGateway.applyLocalDependencyProperties(project,
					TaskCommandGateway.DependencyEditTarget.capture(edge), edge.getDependencyKind(), edge.getLag(), true, route)
					? Outcome.CHANGED : Outcome.NO_CHANGE;
				};
			} catch (InvalidAssociationException refused) {
				outcome = Outcome.REJECTED;
			}
			List<String> journal = new ArrayList<>();
			journal.add("remove: " + new Observation(outcome, links(project),
				project.getMutationState().revision() - revision, undo.canUndo() && !undoBefore));
			undo.undo();
			journal.add("undo: links=" + links(project));
			undo.redo();
			journal.add("redo: links=" + links(project));
			return journal;
		} finally {
			project.dispose();
		}
	}

	private static List<String> exercise(Route route) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("dependency-route-" + route, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask before = project.createScriptedTask();
		before.setName("Before");
		NormalTask after = project.createScriptedTask();
		after.setName("After");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createAntiAssignmentFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), route.name(), null);
		try {
			cache.update();
			undo.clear();
			List<String> journal = new ArrayList<>();
			Observation linked = link(route, project, cache, undo, before, after);
			journal.add("link: " + linked);
			undo.undo();
			journal.add("undo: links=" + links(project));
			assertFalse(undo.canUndo(), route + ": one Undo removes the whole link");
			undo.redo();
			journal.add("redo: links=" + links(project));
			undo.clear();
			journal.add("duplicate: " + link(route, project, cache, undo, before, after));
			journal.add("reverse: " + link(route, project, cache, undo, after, before));
			return journal;
		} finally {
			project.dispose();
		}
	}

	private static Observation link(Route route, Project project, NodeModelCache cache,
			DataFactoryUndoController undo, NormalTask from, NormalTask to) throws Exception {
		boolean undoBefore = undo.canUndo();
		long revision = project.getMutationState().revision();
		Outcome outcome;
		try {
			outcome = switch (route) {
			case GANTT -> status(TaskCommandGateway.createDependency(cache, node(project, cache, from),
				node(project, cache, to), route));
			case NETWORK -> status(TaskCommandGateway.createExplicitDependency(cache, node(project, cache, from),
				node(project, cache, to), route, null));
			case RIBBON -> status(TaskCommandGateway.execute(cache, new TaskDependencyIntent(
				TaskDependencyIntent.Operation.LINK, List.of(row(project, cache, from), row(project, cache, to)),
				cache.getVisibleNodes().getProjectionIndex().topologyRevision(), null), route));
			case TASK_INFORMATION -> {
				Dependency created = TaskInformationDialog.createDependency(to, from, true, route);
				assertTrue(created.getPredecessor() == from && created.getSuccessor() == to);
				yield project.getMutationState().revision() == revision ? Outcome.NO_CHANGE : Outcome.CHANGED;
			}
			};
		} catch (InvalidAssociationException refused) {
			outcome = Outcome.REJECTED;
		}
		boolean undoable = undo.canUndo() && !undoBefore;
		return new Observation(outcome, links(project), project.getMutationState().revision() - revision, undoable);
	}

	private static Outcome status(TaskCommandResult result) {
		return switch (result.status()) {
		case CHANGED -> Outcome.CHANGED;
		case NO_CHANGE -> Outcome.NO_CHANGE;
		default -> Outcome.REJECTED;
		};
	}

	private static GraphicNode node(Project project, NodeModelCache cache, Task task) {
		return (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(task));
	}

	private static ProjectionRowKey.TaskRow row(Project project, NodeModelCache cache, Task task) {
		var projection = cache.getVisibleNodes().getProjectionIndex();
		return (ProjectionRowKey.TaskRow) projection.keyAt(projection.rowForNode(node(project, cache, task)));
	}

	private static String links(Project project) {
		List<String> links = new ArrayList<>();
		for (Object element : project.getTasks()) {
			Task task = (Task) element;
			for (Object edge : task.getPredecessorList()) {
				Dependency dependency = (Dependency) edge;
				links.add(task.getName() + "<-" + ((Task) dependency.getPredecessor()).getName() + " "
					+ dependency.getDependencyKind() + " " + dependency.getLag());
			}
		}
		return links.isEmpty() ? "none" : String.join(", ", links);
	}
}
