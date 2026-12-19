/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.node.Node;
import com.microproject.ui.view.graph.GraphModel;
import com.microproject.ui.view.network.Network;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

class ViewNodeModelCacheLifecycleTest {
	@Test
	void legacyBurstFromPreviousBindingCannotForceDuplicatePublicationInBothViews() throws Exception {
		Project project = createProject();
		NormalTask task = createTask(project, "Rebind");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache table = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "rebound-table", null);
		ViewNodeModelCache gantt = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "rebound-gantt", null);
		AtomicInteger tableEvents = new AtomicInteger();
		AtomicInteger ganttEvents = new AtomicInteger();
		table.addNodeModelListener(event -> tableEvents.incrementAndGet());
		gantt.addNodeModelListener(event -> ganttEvents.incrementAndGet());
		try {
			SwingUtilities.invokeAndWait(() -> {
				// Hold the EDT so both generations share one pending delivery.
				queueSchedule(reference, -1L);
				reference.setModel(project.getTaskModel());
				tableEvents.set(0);
				ganttEvents.set(0);
				reference.getGraphicNode(project.getTaskModel().search(task)).setDirty(true);
				queueSchedule(reference, project.getMutationState().revision());
			});
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(0, tableEvents.get(), "stale legacy request must not republish the table");
			assertEquals(0, ganttEvents.get(), "stale legacy request must not republish the Gantt");
			SwingUtilities.invokeAndWait(() -> queueSchedule(reference, -1L));
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(1, tableEvents.get(), "current legacy request must still refresh the table");
			assertEquals(1, ganttEvents.get(), "current legacy request must still refresh the Gantt");
		} finally {
			table.close();
			gantt.close();
			reference.close();
		}
	}

	private static void queueSchedule(ReferenceNodeModelCache reference, long revision) {
		var event = new com.microproject.schedule.ScheduleEvent(reference,
				com.microproject.schedule.ScheduleEvent.SCHEDULE);
		event.setPublicationRevision(revision);
		var submission = new java.util.concurrent.FutureTask<Void>(() -> reference.scheduleChanged(event), null);
		new Thread(submission).start();
		try {
			submission.get(2, TimeUnit.SECONDS);
		} catch (Exception failure) {
			throw new AssertionError(failure);
		}
	}

	@Test
	void unrelatedFirstFactCannotConsumeTaskRevisionAndReentrantDuplicateCannotReinstall() throws Exception {
		Project project = createProject();
		NormalTask task = createTask(project, "Before");
		AtomicInteger installs = new AtomicInteger();
		ReferenceNodeModelCache reference = new ReferenceNodeModelCache(project.getTaskModel(), project,
				NodeModelCache.TASK_TYPE) {
			@Override
			public void update(boolean reschedule) {
				installs.incrementAndGet();
				super.update(reschedule);
			}
		};
		ViewNodeModelCache table = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "mixed-table", null);
		ViewNodeModelCache gantt = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "mixed-gantt", null);
		try {
			SwingUtilities.invokeAndWait(() -> {
				var events = new com.microproject.document.ObjectEventManager();
				events.addListener(reference);
				events.beginBatch();
				try (var mutation = project.getMutationState().begin()) {
					events.fireUpdateEvent(this, project); // Not a TASK_TYPE fact.
					task.setName("After");
					events.fireUpdateEvent(this, task);
					mutation.commit(true);
				}
				long revision = project.getMutationState().revision();
				var duplicate = new com.microproject.schedule.ScheduleEvent(this,
						com.microproject.schedule.ScheduleEvent.SCHEDULE);
				duplicate.setPublicationRevision(revision);
				AtomicInteger notifications = new AtomicInteger();
				table.addNodeModelListener(event -> {
					assertTrue(SwingUtilities.isEventDispatchThread());
					assertEquals(revision, table.getVisibleNodes().getProjectionIndex().modelRevision());
					assertEquals(revision, gantt.getVisibleNodes().getProjectionIndex().modelRevision());
					if (notifications.incrementAndGet() == 1) reference.scheduleChanged(duplicate);
				});
				installs.set(0);
				events.publishBatch(events.detachBatch(true), revision);
				reference.scheduleChanged(duplicate);
				assertEquals(1, notifications.get());
				assertEquals(1, installs.get());
			});
		} finally {
			table.close();
			gantt.close();
			reference.close();
		}
	}

	@Test
	void allBoundViewsInstallTheSameModelRevisionBeforeCacheListenersRun() throws Exception {
		Project project = createProject();
		NormalTask task = createTask(project, "Revision snapshot");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache first = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "revision-first", null);
		ViewNodeModelCache second = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "revision-second", null);
		AtomicBoolean listenerSawCoherentInstall = new AtomicBoolean();
		first.addNodeModelListener(event -> {
			assertTrue(SwingUtilities.isEventDispatchThread());
			assertEquals(project.getMutationState().revision(), first.getVisibleNodes().getProjectionIndex().modelRevision());
			assertEquals(first.getVisibleNodes().getProjectionIndex().modelRevision(),
					second.getVisibleNodes().getProjectionIndex().modelRevision());
			listenerSawCoherentInstall.set(true);
		});

		SwingUtilities.invokeAndWait(() -> {
			GraphicNode graphicNode = reference.getGraphicNode(project.getTaskModel().search(task));
			graphicNode.setDirty(true);
		});
		Thread publisher = new Thread(() -> project.fireScheduleChanged("background-test",
				com.microproject.schedule.ScheduleEvent.SCHEDULE));
		publisher.start();
		publisher.join();
		SwingUtilities.invokeAndWait(() -> { });

		assertTrue(listenerSawCoherentInstall.get(), "the changed node must notify after both views install");
		first.close();
		second.close();
		reference.close();
	}

	@Test
	void queuedOffEdtRefreshIsDiscardedAfterTheReferenceCacheCloses() throws Exception {
		Project project = createProject();
		AtomicBoolean closed = new AtomicBoolean();
		CountDownLatch callbackReturned = new CountDownLatch(1);
		SwingUtilities.invokeAndWait(() -> {
			ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
					project.getTaskModel());
			assertTrue(reference.nodeCache.getCacheSize() > 0);
			Thread publisher = new Thread(() -> {
				project.fireScheduleChanged("background-test", com.microproject.schedule.ScheduleEvent.SCHEDULE);
				callbackReturned.countDown();
			});
			publisher.start();
			try {
				assertTrue(callbackReturned.await(2, TimeUnit.SECONDS));
			} catch (InterruptedException failure) {
				Thread.currentThread().interrupt();
				throw new AssertionError(failure);
			}
			reference.close();
			closed.set(true);
		});
		SwingUtilities.invokeAndWait(() -> assertTrue(closed.get()));
	}

	@Test
	void olderPublicationDoesNotReinstallOrNotifyAfterANewerRevision() throws Exception {
		Project project = createProject();
		NormalTask task = createTask(project, "Stale revision");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "stale-revision", null);
		AtomicInteger notifications = new AtomicInteger();
		view.addNodeModelListener(event -> notifications.incrementAndGet());
		for (int i = 0; i < 2; i++) {
			try (var mutation = project.getMutationState().begin()) {
				mutation.commit(true);
			}
		}
		SwingUtilities.invokeAndWait(() -> {
			reference.update();
			notifications.set(0);
			GraphicNode node = reference.getGraphicNode(project.getTaskModel().search(task));
			node.setDirty(true);
			com.microproject.schedule.ScheduleEvent stale = new com.microproject.schedule.ScheduleEvent(
				"stale-publication", com.microproject.schedule.ScheduleEvent.SCHEDULE);
			stale.setPublicationRevision(1L);
			reference.scheduleChanged(stale);
			assertEquals(2L, view.getVisibleNodes().getProjectionIndex().modelRevision());
		});
		assertEquals(0, notifications.get(), "an already-installed older revision is dropped without a redundant notify");
		view.close();
		reference.close();
	}

	@Test
	void publicationsCompletingOutOfOrderInstallOnlyTheNewestRevisionOnce() throws Exception {
		for (boolean newestFirst : new boolean[] { true, false }) {
			Project project = createProject();
			NormalTask task = createTask(project, "Out of order " + newestFirst);
			ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
					project.getTaskModel());
			ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
					.createFilteredCache(reference, "out-of-order-" + newestFirst, null);
			AtomicInteger notifications = new AtomicInteger();
			view.addNodeModelListener(event -> notifications.incrementAndGet());
			long older = project.getMutationState().revision();
			try (var mutation = project.getMutationState().begin()) {
				mutation.commit(true);
			}
			long newer = project.getMutationState().revision();
			assertTrue(newer > older);
			SwingUtilities.invokeAndWait(() -> {
				reference.getGraphicNode(project.getTaskModel().search(task)).setDirty(true);
				notifications.set(0);
			});
			// Both publications are produced off the EDT and queued in the given completion order.
			long[] order = newestFirst ? new long[] { newer, older } : new long[] { older, newer };
			for (long revision : order) {
				com.microproject.schedule.ScheduleEvent event = new com.microproject.schedule.ScheduleEvent(
						"out-of-order", com.microproject.schedule.ScheduleEvent.SCHEDULE);
				event.setPublicationRevision(revision);
				Thread publisher = new Thread(() -> reference.scheduleChanged(event));
				publisher.start();
				publisher.join();
			}
			SwingUtilities.invokeAndWait(() -> { });
			assertEquals(newer, view.getVisibleNodes().getProjectionIndex().modelRevision(),
					"only the newest revision may be installed");
			assertEquals(1, notifications.get(), "the superseded publication must not install or notify again");
			view.close();
			reference.close();
		}
	}

	@Test
	void offEdtScheduleBurstForOneRevisionInstallsExactlyOneRefresh() throws Exception {
		Project project = createProject();
		AtomicInteger installs = new AtomicInteger();
		ReferenceNodeModelCache reference = new ReferenceNodeModelCache(project.getTaskModel(), project,
				NodeModelCache.TASK_TYPE) {
			@Override
			public void update(boolean reschedule) {
				installs.incrementAndGet();
				super.update(reschedule);
			}
		};
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "burst-view", null);
		AtomicInteger events = new AtomicInteger();
		SwingUtilities.invokeAndWait(() -> {
			Thread publisher = new Thread(() -> {
				for (int i = 0; i < 8; i++) {
					reference.scheduleChanged(new com.microproject.schedule.ScheduleEvent("burst",
							com.microproject.schedule.ScheduleEvent.SCHEDULE));
					events.incrementAndGet();
				}
			});
			publisher.start();
			try {
				publisher.join(2000);
			} catch (InterruptedException failure) {
				Thread.currentThread().interrupt();
				throw new AssertionError(failure);
			}
			assertFalse(publisher.isAlive(), "the publisher must finish its burst while the EDT is blocked");
		});
		assertEquals(8, events.get());
		SwingUtilities.invokeAndWait(() -> { });

		assertEquals(1, installs.get(), "an off-EDT burst must collapse into one installed refresh");
		assertEquals(project.getMutationState().revision(),
				view.getVisibleNodes().getProjectionIndex().modelRevision());
		view.close();
		reference.close();
	}

	@Test
	void structuralChangesKeepTableAndGanttProjectionsOnTheSameStableRows() throws Exception {
		Project project = createProject();
		NormalTask first = createTask(project, "First");
		NormalTask second = createTask(project, "Second");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache table = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "structure-table", null);
		ViewNodeModelCache gantt = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "structure-gantt", null);
		var model = (com.microproject.node.model.DefaultNodeModel) project.getTaskModel();
		SwingUtilities.invokeAndWait(() -> {
			reference.update();
			assertProjectionsAgree(table, gantt, "First", "Second");
			NormalTask inserted = createTask(project, "Inserted");
			reference.update();
			assertProjectionsAgree(table, gantt, "First", "Second", "Inserted");
			model.indent(java.util.List.of(model.search(second)), 1,
					com.microproject.node.model.NodeModel.SILENT);
			reference.update();
			assertProjectionsAgree(table, gantt, "First", "Second", "Inserted");
			model.remove(model.search(inserted), com.microproject.node.model.NodeModel.SILENT);
			reference.update();
			assertProjectionsAgree(table, gantt, "First", "Second");
		});
		table.close();
		gantt.close();
		reference.close();
	}

	@Test
	void deletionListenersNeverSeeNewTopologyWithAnUncommittedModelRevision() throws Exception {
		Project project = createProject();
		createTask(project, "Retained");
		NormalTask deleted = createTask(project, "Deleted");
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache table = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "delete-revision-table", null);
		ViewNodeModelCache gantt = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "delete-revision-gantt", null);
		Node deletedNode = project.getTaskModel().search(deleted);
		long revisionBeforeDeletion = project.getMutationState().revision();
		AtomicInteger notifications = new AtomicInteger();
		AtomicInteger deletionNotifications = new AtomicInteger();
		AtomicInteger prematureNotifications = new AtomicInteger();
		java.util.List<String> observations = new java.util.ArrayList<>();
		java.util.function.Consumer<ViewNodeModelCache> observe = view -> {
			notifications.incrementAndGet();
			RevisionedProjectionIndex projection = view.getVisibleNodes().getProjectionIndex();
			boolean containsDeletedTask = projection.nodes().stream()
					.anyMatch(node -> node.getNode() == deletedNode);
			observations.add(view.getViewName() + ": model=" + projection.modelRevision() + ", project="
					+ project.getMutationState().revision() + ", containsDeleted=" + containsDeletedTask);
			if (!containsDeletedTask) {
				deletionNotifications.incrementAndGet();
				if (projection.modelRevision() <= revisionBeforeDeletion)
					prematureNotifications.incrementAndGet();
			}
		};
		table.addNodeModelListener(event -> observe.accept(table));
		gantt.addNodeModelListener(event -> observe.accept(gantt));

		SwingUtilities.invokeAndWait(() -> table.deleteNodes(java.util.List.of(deletedNode)));

		assertTrue(notifications.get() > 0, "deletion must publish to bound view listeners");
		assertTrue(deletionNotifications.get() > 0,
				"a listener must observe the deleted task absent from its projection");
		assertTrue(project.getMutationState().revision() > revisionBeforeDeletion,
				"normal deletion must commit a newer model revision");
		assertProjectionsAgree(table, gantt, "Retained");
		assertEquals(project.getMutationState().revision(),
				table.getVisibleNodes().getProjectionIndex().modelRevision());
		assertTrue(table.getVisibleNodes().getProjectionIndex().topologyRevision() > 0);
		assertEquals(0, prematureNotifications.get(), "listener observations: " + observations);
		table.close();
		gantt.close();
		reference.close();
	}

	private static void assertProjectionsAgree(ViewNodeModelCache table, ViewNodeModelCache gantt,
			String... expectedTaskNames) {
		RevisionedProjectionIndex left = table.getVisibleNodes().getProjectionIndex();
		RevisionedProjectionIndex right = gantt.getVisibleNodes().getProjectionIndex();
		java.util.List<String> names = new java.util.ArrayList<>();
		for (GraphicNode node : left.nodes())
			if (node.getNode().getImpl() instanceof NormalTask task && task.getName() != null
					&& Arrays.asList(expectedTaskNames).contains(task.getName()))
				names.add(task.getName());
		assertEquals(Arrays.asList(expectedTaskNames), names);
		assertEquals(left.rowKeys(), right.rowKeys(), "table and Gantt must show the same stable task ids in order");
		assertEquals(left.modelRevision(), right.modelRevision());
		assertEquals(left.topologyRevision(), right.topologyRevision());
	}

	@Test
	void queuedRefreshFromAnOldBindingIsDiscardedAfterRebind() throws Exception {
		Project project = createProject();
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "rebound-view", null);
		AtomicInteger notifications = new AtomicInteger();
		view.addNodeModelListener(event -> notifications.incrementAndGet());
		CountDownLatch callbackReturned = new CountDownLatch(1);
		int[] afterRebind = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			Thread publisher = new Thread(() -> {
				project.fireScheduleChanged("old-binding", com.microproject.schedule.ScheduleEvent.SCHEDULE);
				callbackReturned.countDown();
			});
			publisher.start();
			try {
				assertTrue(callbackReturned.await(2, TimeUnit.SECONDS));
			} catch (InterruptedException failure) {
				Thread.currentThread().interrupt();
				throw new AssertionError(failure);
			}
			reference.setModel(project.getTaskModel());
			afterRebind[0] = notifications.get();
		});
		SwingUtilities.invokeAndWait(() -> { });
		assertEquals(afterRebind[0], notifications.get(), "queued work from the old binding must not run after rebind");
		view.close();
		reference.close();
	}

	@Test
	void closingOneViewIsIdempotentAndLeavesSharedReferenceAndOtherViewLive() {
		Project project = createProject();
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache closedView = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "closed-view", null);
		ViewNodeModelCache liveView = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "live-view", null);
		int initialLiveSize = liveView.getSize();

		closedView.close();
		closedView.close();

		assertEquals(0, closedView.getVisibleNodes().getNodeModelListeners().length);
		assertFalse(reference.nodeCache.getVisibleElements().contains(closedView.getVisibleNodes()));
		assertTrue(reference.nodeCache.getVisibleElements().contains(liveView.getVisibleNodes()));
		assertSame(project.getTaskModel(), reference.getModel());

		NormalTask task = createTask(project, "Live after close");
		reference.update();
		Node taskNode = project.getTaskModel().search(task);

		assertTrue(liveView.getSize() > initialLiveSize,
				"an open view sharing the reference cache must receive later model updates");
		assertTrue(liveView.getGraphicNode(taskNode) != null);
		assertEquals(0, closedView.getSize(), "a closed view must not be repopulated by a late cache event");

		liveView.close();
		reference.close();
	}

	@Test
	void graphCleanupDetachesItsCacheListenerWithoutClosingTheSharedCache() {
		Project project = createProject();
		ReferenceNodeModelCache reference = NodeModelCacheFactory.createTaskNodeModelCache(project,
				project.getTaskModel());
		ViewNodeModelCache view = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createFilteredCache(reference, "graph-view", null);
		Network graph = new Network(project, "graph-lifecycle-test");
		GraphModel graphModel = graph.getModel();
		graph.setCache(view);
		assertTrue(Arrays.asList(view.getNodeModelListeners()).contains(graphModel));
		assertTrue(Arrays.asList(graphModel.getGraphListeners()).contains(graph));

		graph.cleanUp();
		graph.cleanUp();

		assertFalse(Arrays.asList(view.getNodeModelListeners()).contains(graphModel));
		assertFalse(Arrays.asList(graphModel.getGraphListeners()).contains(graph));
		assertSame(project.getTaskModel(), reference.getModel(),
				"graph teardown releases only its listener and does not close the document cache");
		view.close();
		reference.close();
	}

	@Test
	void defaultViewOwnsAndClosesItsReferenceCache() {
		Project project = createProject();
		ViewNodeModelCache ownedView = (ViewNodeModelCache) NodeModelCacheFactory.getInstance()
				.createDefaultCache(project.getTaskModel(), project, NodeModelCache.TASK_TYPE,
						"owned-view", null);
		ReferenceNodeModelCache ownedReference = ownedView.getReference();

		assertTrue(ownedReference.nodeCache.getCacheSize() > 0);
		ownedView.close();
		ownedView.close();
		ownedReference.update();

		assertEquals(0, ownedReference.nodeCache.getCacheSize(),
				"a closed owned reference cache must not rebuild on a late update");
		assertEquals(0, ownedView.getSize());
	}

	private static Project createProject() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("cache-lifecycle", undo), undo);
		project.initialize(false, false);
		return project;
	}

	private static NormalTask createTask(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return task;
	}

}
