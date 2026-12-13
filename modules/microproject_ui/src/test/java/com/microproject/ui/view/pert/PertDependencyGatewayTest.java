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
package com.microproject.ui.view.pert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.association.InvalidAssociationException;
import com.microproject.collaboration.CollaborationSession;
import com.microproject.configuration.Dictionary;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.DefaultSubprojectHandler;
import com.microproject.model.task.Portfolio;
import com.microproject.model.task.ProjectFactory;
import com.microproject.node.NodeFactory;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.ui.view.graph.GestureState;
import com.microproject.ui.view.graph.Graph;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.ui.view.model.cache.NodeModelCache;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.ui.view.model.cache.ProjectionRowKey;
import com.microproject.ui.view.spreadsheet.command.TaskCommandGateway;
import com.microproject.ui.view.spreadsheet.command.TaskCommandResult;
import com.microproject.ui.view.spreadsheet.command.TaskDependencyIntent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.view.configuration.BarStyles;

class PertDependencyGatewayTest {
	@Test
	void actualPertCommitCreatesOneUndoableFsEdgeAndRejectsInvalidRoutesWithoutMutation() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				exerciseRoute();
			} catch (Exception | AssertionError thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() != null) throw new AssertionError("PERT dependency route failed on the EDT", failure.get());
	}

	private static void exerciseRoute() throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("pert-dependency-gateway", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask before = project.createScriptedTask();
		before.setName("Before");
		NormalTask after = project.createScriptedTask();
		after.setName("After");
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createAntiAssignmentFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "Network", null);
		cache.update();
		var graph = new PertChart(project, "Network");
		try {
			graph.setCache(cache);
			graph.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "pert"));
			var interactor = new CommitEntrypoint(graph);
			GraphicNode source = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(before));
			GraphicNode destination = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(after));
			assertNotNull(source);
			assertNotNull(destination);
			undo.clear();
			long noLinkRevision = project.getMutationState().revision();

			assertTrue(interactor.commit(source, destination));
			Dependency edge = (Dependency) after.getPredecessorList().findLeft(before);
			assertNotNull(edge);
			assertSame(edge, before.getSuccessorList().findRight(after));
			assertEquals(DependencyType.Kind.FS, edge.getDependencyKind());
			assertEquals(0L, edge.getLag());
			assertEquals(noLinkRevision + 1, project.getMutationState().revision());
			undo.undo();
			assertNull(after.getPredecessorList().findLeft(before));
			assertFalse(undo.canUndo(), "one Undo consumes the whole edge edit");
			undo.redo();
			assertSame(edge, after.getPredecessorList().findLeft(before));
			undo.clear();

			long revision = project.getMutationState().revision();
			var dirty = project.captureDirtyState();
			assertRefusalVisibleInsideAlert(interactor, destination, source, List.of(after.getUniqueId(), before.getUniqueId()), null);
			assertFalse(interactor.commit(source, null), "an empty destination is not a link");
			assertFalse(interactor.commit(source, source), "a self-link is rejected before locking");
			assertNull(before.getPredecessorList().findLeft(after));
			assertSame(edge, after.getPredecessorList().findLeft(before));
			assertFalse(undo.canUndo());
			assertEquals(dirty, project.captureDirtyState());
			assertEquals(revision, project.getMutationState().revision());

			assertThrows(InvalidAssociationException.class,
				() -> TaskCommandGateway.createDependency(cache, destination, source, interactor));
			assertEquals(TaskCommandResult.Status.NO_CHANGE,
				TaskCommandGateway.createDependency(cache, source, destination, interactor).status());
			assertTrue(interactor.commit(source, destination), "duplicate is the same handled no-op as Gantt");
			assertSame(edge, after.getPredecessorList().findLeft(before));
			assertNull(before.getPredecessorList().findLeft(after));
			assertEquals(dirty, project.captureDirtyState());
			assertEquals(revision, project.getMutationState().revision(), "rejection and no-op must not invalidate the projection");
			assertFalse(undo.canUndo());
		} finally {
			graph.cleanUp();
			project.dispose();
		}
	}

	private static void assertRefusalVisibleInsideAlert(CommitEntrypoint interactor, GraphicNode from,
			GraphicNode to, List<Long> endpoints, String expectedWarning) throws Exception {
		var presenter = Alert.class.getDeclaredField("presenter");
		presenter.setAccessible(true);
		var previousPresenter = (AlertPresenter) presenter.get(null);
		boolean previousClient = Environment.isClientSide(), previousBatch = Environment.isBatchMode();
		GraphicManager manager = new GraphicManager(new JPanel());
		var atPresentation = new AtomicReference<RibbonCommandResult>();
		var shownWarning = new AtomicReference<String>();
		try {
			Environment.setClientSide(true);
			Environment.setBatchMode(false);
			Alert.setPresenter(new AlertPresenter() {
				@Override public void error(Object message, Object parent) {
					atPresentation.set(manager.getLastRibbonCommandResult());
					shownWarning.set(String.valueOf(message));
				}
				@Override public void warn(Object message, Object parent) { throw new AssertionError(message); }
				@Override public boolean okCancel(Object message) { throw new AssertionError(message); }
				@Override public int confirm(Object message) { throw new AssertionError(message); }
				@Override public int confirmYesNo(Object message) { throw new AssertionError(message); }
				@Override public String renameProject(String name, Set<String> names, boolean saveAs) { throw new AssertionError(name); }
				@Override public void warnWithOnceOption(Object message, String preference, Object parent) { throw new AssertionError(message); }
			});
			assertFalse(interactor.commit(from, to), "a refused link is not a successful PERT commit");
			var result = atPresentation.get();
			assertNotNull(result, "the refusal must be recorded before the modal presenter gets control");
			assertEquals("pert.dependency.create", result.commandId());
			assertEquals(RibbonCommandResult.Status.REJECTED, result.status());
			assertEquals(shownWarning.get(), result.reason());
			if (expectedWarning != null) assertEquals(expectedWarning, shownWarning.get());
			assertEquals(endpoints, result.selectedTaskIds());
			assertTrue(result.affectedTaskIds().isEmpty());
			assertSame(result, manager.getLastRibbonCommandResult());
		} finally {
			Alert.setPresenter(previousPresenter);
			Environment.setClientSide(previousClient);
			Environment.setBatchMode(previousBatch);
			manager.cleanUp();
		}
	}

	@Test
	void rejectedAndDuplicatePertLinksReturnOnlyLeasesAcquiredForThisAttempt(@TempDir Path folder) throws Exception {
		Path document = folder.resolve("pert-collaboration.mpo");
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				exerciseLeaseOutcomes(document);
			} catch (Exception | AssertionError thrown) {
				failure.set(thrown);
			}
		});
		if (failure.get() != null) throw new AssertionError("PERT collaboration route failed on EDT", failure.get());
	}

	private static void exerciseLeaseOutcomes(Path document) throws Exception {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("pert-collaboration", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		NormalTask first = project.createScriptedTask();
		NormalTask second = project.createScriptedTask();
		NormalTask third = project.createScriptedTask();
		NormalTask fourth = project.createScriptedTask();
		NormalTask fifth = project.createScriptedTask();
		var dependencyService = DependencyService.getInstance();
		Dependency existing = dependencyService.newDependency(first, second, DependencyType.Kind.FS, 0L, document);
		dependencyService.newDependency(second, third, DependencyType.Kind.FS, 0L, document);
		try (var output = Files.newOutputStream(document)) {
			assertTrue(new com.microproject.exchange.MpoFileImporter().saveProject(project, output));
		}
		try (var input = Files.newInputStream(document)) {
			var reopened = new com.microproject.exchange.MpoFileImporter().loadProject(input);
			assertEquals(2, reopened.getTaskList().stream().mapToInt(task -> task.getPredecessorList().size()).sum());
		}
		NodeModelCache cache = NodeModelCacheFactory.getInstance().createAntiAssignmentFilteredCache(
			NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel()), "Network", null);
		cache.update();
		var graph = new PertChart(project, "Network");
		var alice = new CollaborationSession(project, document.toString(), "editor Alice");
		var bob = new CollaborationSession(project, document.toString(), "editor Bob");
		project.setCollaborationSession(alice);
		try {
			graph.setCache(cache);
			graph.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "pert"));
			var interactor = new CommitEntrypoint(graph);
			GraphicNode a = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(first));
			GraphicNode b = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(second));
			GraphicNode c = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(third));
			GraphicNode d = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(fourth));
			GraphicNode e = (GraphicNode) cache.getGraphicNode(project.getTaskModel().search(fifth));
			undo.clear();
			long revision = project.getMutationState().revision();
			var dirty = project.captureDirtyState();
			assertTrue(alice.tryAcquireTaskLock(first), "Alice has a lease from an earlier operation");
			assertFalse(interactor.commit(c, a), "the reverse dependency would create a cycle");
			assertEquals(Set.of(first.getUniqueId()), alice.getLocalLocks(), "cycle must release only its newly borrowed lease");
			assertTrue(bob.tryAcquireTaskLock(third), "another editor can use the task from the rejected cycle");
			Path sidecar = Path.of(alice.getSidecarFileName());
			assertEquals(sidecar, Path.of(bob.getSidecarFileName()));
			var lockedSnapshot = SavedFile.read(sidecar);
			assertTrue(interactor.commit(b, c), "an existing edge is a no-op even when its endpoint is held by another editor");
			assertEquals(lockedSnapshot, SavedFile.read(sidecar), "duplicate does not rewrite the existing collaboration sidecar");
			assertEquals(TaskCommandResult.Status.NO_CHANGE,
				TaskCommandGateway.createDependency(cache, b, c, interactor).status(),
				"Gantt must not request an edit lease for the same existing edge");
			assertSame(third.getPredecessorList().findLeft(second),
				TaskCommandGateway.createLocalDependency(project, second, third, DependencyType.Kind.FS, 0L, interactor));
			var projection = cache.getVisibleNodes().getProjectionIndex();
			var rows = List.of(a, b, c).stream().map(node ->
				(ProjectionRowKey.TaskRow)
					projection.keyAt(projection.rowForNode(node))).toList();
			assertEquals(TaskCommandResult.Status.NO_CHANGE,
				TaskCommandGateway.execute(cache, new TaskDependencyIntent(
					TaskDependencyIntent.Operation.LINK, rows,
					projection.topologyRevision(), null), interactor).status(),
				"repeating an entirely connected eligible selection takes no leases");
			assertEquals(lockedSnapshot, SavedFile.read(sidecar));
			var partial = List.of(b, c, d).stream().map(node ->
				(ProjectionRowKey.TaskRow)
					projection.keyAt(projection.rowForNode(node))).toList();
			assertEquals(TaskCommandResult.Status.LOCKED,
				TaskCommandGateway.execute(cache, new TaskDependencyIntent(
					TaskDependencyIntent.Operation.LINK, partial,
					projection.topologyRevision(), null), interactor).status(),
				"one existing edge must not hide a missing edge in a peer-locked selection");
			assertNull(fourth.getPredecessorList().findLeft(third));
			assertEquals(TaskCommandResult.Status.LOCKED,
				TaskCommandGateway.createDependency(cache, d, c, interactor).status(),
				"new edges still honor another editor's lock");
			assertNull(third.getPredecessorList().findLeft(fourth));
			assertTrue(interactor.commit(a, b), "an existing link is handled without a model edit");
			assertSame(existing, second.getPredecessorList().findLeft(first));
			assertEquals(Set.of(first.getUniqueId()), alice.getLocalLocks(), "duplicate must not retain the second lease");
			assertFalse(bob.tryAcquireTaskLock(first), "the pre-existing lease remains owned by Alice");

			assertFalse(interactor.commit(d, c), "a normal remote lease must refuse link creation");
			assertTrue(bob.tryAcquireTaskLock(fourth), "refused batch must release its earlier acquired lease");
			assertNull(first.getPredecessorList().findLeft(third));
			assertNull(third.getPredecessorList().findLeft(fourth));
			assertEquals(revision, project.getMutationState().revision());
			assertEquals(dirty, project.captureDirtyState());
			assertFalse(undo.canUndo());

			assertTrue(interactor.commit(b, e), "valid link commits with the acquired leases");
			assertNotNull(fifth.getPredecessorList().findLeft(second));
			assertEquals(Set.of(first.getUniqueId(), second.getUniqueId(), fifth.getUniqueId()), alice.getLocalLocks());
			assertFalse(bob.tryAcquireTaskLock(second));
			assertFalse(bob.tryAcquireTaskLock(fifth));
			assertEquals(revision + 1, project.getMutationState().revision());
			assertTrue(undo.canUndo());
		} finally {
			project.setCollaborationSession(null);
			alice.stop();
			bob.stop();
			graph.cleanUp();
			project.dispose();
		}
	}

	private record SavedFile(String contents, java.nio.file.attribute.FileTime modified) {
		private static SavedFile read(Path file) throws java.io.IOException {
			return new SavedFile(Base64.getEncoder().encodeToString(Files.readAllBytes(file)), Files.getLastModifiedTime(file));
		}
	}

	@Test
	void actualPertCommitHonorsWritableAndUnavailableLinkedProjectMarkers() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			try {
				exerciseLinkedMarker();
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		});
	}

	private static void exerciseLinkedMarker() throws Exception {
		var factory = ProjectFactory.getInstance();
		// Scope registration to this test so it never closes projects from another fixture.
		var registry = ProjectFactory.class.getDeclaredField("portfolio");
		registry.setAccessible(true);
		var original = registry.get(factory);
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool("pert-master", undo);
		pool.setLocal(true);
		Project master = Project.createProject(pool, undo);
		master.initialize(false, false);
		var childUndo = new DataFactoryUndoController();
		var childPool = ResourcePool.createRourcePool("pert-child", childUndo);
		childPool.setLocal(true);
		Project child = Project.createProject(childPool, childUndo);
		child.initialize(false, false);
		// Linked references use positive persisted document IDs, not the negative
		// temporary allocator values left by loading other projects in this JVM.
		master.setUniqueId(73001L);
		child.setUniqueId(73002L);
		var graph = new PertChart(master, "Network");
		try {
			registry.set(factory, new Portfolio(factory));
			factory.addProject(master, false, false);
			factory.addProject(child, false, false);
			NormalTask normal = master.createScriptedTask();
			NormalTask external = master.createScriptedTask();
			external.setExternal(true);
			var marker = new DefaultSubProj(master, child.getUniqueId());
			marker.setName("Linked child");
			var markerNode = NodeFactory.getInstance().createNode(marker);
			master.connectTask(marker);
			master.addToDefaultOutline(null, markerNode);
			new DefaultSubprojectHandler(master).addSubproject(child, markerNode, true, false);
			var closed = new DefaultSubProj(master, 0L);
			closed.setName("Unopened child");
			var closedNode = NodeFactory.getInstance().createNode(closed);
			master.connectTask(closed);
			master.addToDefaultOutline(null, closedNode);
			assertSame(child, marker.getSubproject());
			assertTrue(marker.isWritable());
			assertFalse(closed.isWritable());
			var cache = NodeModelCacheFactory.getInstance().createAntiAssignmentFilteredCache(
				NodeModelCacheFactory.createTaskNodeModelCache(master, master.getTaskModel()), "Network", null);
			cache.update();
			graph.setCache(cache);
			graph.setBarStyles((BarStyles) Dictionary.get(BarStyles.category, "pert"));
			var interactor = new CommitEntrypoint(graph);
			var source = (GraphicNode) cache.getGraphicNode(master.getTaskModel().search(normal));
			var outside = (GraphicNode) cache.getGraphicNode(master.getTaskModel().search(external));
			var linked = (GraphicNode) cache.getGraphicNode(markerNode);
			var unopened = (GraphicNode) cache.getGraphicNode(closedNode);
			assertNotNull(source);
			assertNotNull(linked);
			assertNotNull(unopened);
			assertNotNull(outside);
			undo.clear();
			long revision = master.getMutationState().revision();
			assertTrue(interactor.commit(source, linked));
			var edge = (Dependency) marker.getPredecessorList().findLeft(normal);
			assertNotNull(edge, "a writable linked-project marker accepts an explicit dependency");
			assertSame(edge, normal.getSuccessorList().findRight(marker));
			assertEquals(DependencyType.Kind.FS, edge.getDependencyKind());
			assertEquals(0L, edge.getLag());
			assertEquals(revision + 1, master.getMutationState().revision());
			undo.undo();
			assertNull(marker.getPredecessorList().findLeft(normal));
			assertFalse(undo.canUndo());
			undo.redo();
			assertSame(edge, marker.getPredecessorList().findLeft(normal));
			undo.clear();
			marker.setSubprojectReadOnly(true);
			revision = master.getMutationState().revision();
			var dirty = master.captureDirtyState();
			String closedWarning = Messages.getString("Message.cantLinkToClosedSubproject");
			assertRefusalVisibleInsideAlert(interactor, source, linked, List.of(normal.getUniqueId(), marker.getUniqueId()), closedWarning);
			assertRefusalVisibleInsideAlert(interactor, unopened, source, List.of(closed.getUniqueId(), normal.getUniqueId()), closedWarning);
			// A visible external row can start a PERT drag. The target picker still excludes it as a destination.
			assertRefusalVisibleInsideAlert(interactor, outside, source, List.of(external.getUniqueId(), normal.getUniqueId()),
				Messages.getString("Message.cantLinkToExternal"));
			assertNull(normal.getPredecessorList().findLeft(external));
			assertSame(edge, marker.getPredecessorList().findLeft(normal));
			assertNull(normal.getPredecessorList().findLeft(closed));
			assertEquals(revision, master.getMutationState().revision());
			assertEquals(dirty, master.captureDirtyState());
			assertFalse(undo.canUndo());
		} finally {
			registry.set(factory, original);
			graph.cleanUp();
			master.dispose();
			child.dispose();
		}
	}

	private static final class CommitEntrypoint extends PertInteractor {
		private final Graph graph;

		private CommitEntrypoint(Graph graph) {
			super(null);
			this.graph = graph;
		}

		// Call the real commit body with a chart, but do not register a second mouse listener.
		@Override protected void init() { }
		@Override public Graph getGraph() { return graph; }

		private boolean commit(GraphicNode from, GraphicNode to) {
			selected = from;
			sourceNode = from;
			destinationNode = to;
			state = GestureState.LINK_CREATION;
			return executeAction(0D, 0D);
		}
	}
}
