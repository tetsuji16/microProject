/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class ClosedDocumentRetentionTest {
	@TempDir Path folder;

	private static final class RetiredReference extends WeakReference<Object> {
		final String name;
		RetiredReference(Object referent, String name, ReferenceQueue<Object> queue) {
			super(referent, queue);
			this.name = name;
		}
	}

	/** Keep an ordinary live document and its manager open while three independently-owned documents close. */
	@Test void actualCloseReclaimsProjectAndFrame() throws Exception {
		boolean newLook = Environment.isNewLook(), batch = Environment.isBatchMode(), client = Environment.isClientSide();
		var previousQueue = SessionFactory.getInstance().getJobQueue();
		var poolField = ResourcePool.class.getDeclaredField("globalPool");
		poolField.setAccessible(true);
		Object previousPool = poolField.get(null);
		var managerRef = new AtomicReference<GraphicManager>();
		var factoryRef = new AtomicReference<ProjectFactory>();
		var errors = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
		var previousHandler = Thread.getDefaultUncaughtExceptionHandler();
		Environment.setNewLook(true);
		Environment.setBatchMode(true);
		Environment.setClientSide(true);
		Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
			if (thread.getName().startsWith("AWT-EventQueue")) errors.add(error);
			if (previousHandler != null) previousHandler.uncaughtException(thread, error);
		});
		try {
			HeadlessDocumentFixture.onEdt(() -> {
				JPanel host = new JPanel();
				var manager = new GraphicManager(host);
				managerRef.set(manager);
				var original = manager.getProjectFactory();
				original.getPortfolio().removeObjectListener(manager);
				original.getPortfolio().removeReplacementGuard(manager.documentClose.replacementGuard);
				var factory = ProjectFactory.createInstance();
				factoryRef.set(factory);
				manager.projectFactory = factory;
				factory.getPortfolio().addObjectListener(manager);
				factory.getPortfolio().addReplacementGuard(manager.documentClose.replacementGuard);
				manager.setFrameManager(new DefaultFrameManager(host, new JPanel(), manager));
				SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
				manager.setMeAsLastGraphicManager();
			});
			var manager = managerRef.get();
			var factory = factoryRef.get();
			var survivor = create("survivor");
			HeadlessDocumentFixture.onEdt(() -> assertTrue(factory.addProject(survivor, false, false)));
			drain();
			var queue = new ReferenceQueue<Object>();
			var refs = new ArrayList<RetiredReference>();
			for (int i = 0; i < 3; i++) refs.addAll(openSelectAndClose(manager, factory, "retired-" + i, queue));
			drain();
			assertTrue(errors.isEmpty(), () -> "Deferred EDT errors: " + errors);
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(survivor, manager.getCurrentFrame().getProject());
				assertEquals(1, manager.getOpenDocumentFrames().size());
			});
			long deadline = System.nanoTime() + java.time.Duration.ofSeconds(10).toNanos();
			while (refs.stream().anyMatch(ref -> ref.get() != null) && System.nanoTime() < deadline) {
				System.gc(); // A test observation only; production close must not request GC.
				queue.remove(100);
				drain();
			}
			assertEquals(List.of(), refs.stream().filter(ref -> ref.get() != null).map(ref -> ref.name).toList(),
				"Closed documents must not be retained by the live manager");
			assertTrue(errors.isEmpty(), () -> "Deferred EDT errors: " + errors);
			Reference.reachabilityFence(survivor);
			Reference.reachabilityFence(manager);
		} finally {
			try {
				if (managerRef.get() != null && factoryRef.get() != null) {
					// Also close the survivor if an assertion failed. Do not leave it in the fixture portfolio.
					List<Project> remaining = new ArrayList<>();
					factoryRef.get().getPortfolio().forProjects(remaining::add);
					for (Project project : remaining) {
						project.setGroupDirty(false);
						close(managerRef.get(), factoryRef.get(), project);
					}
				}
			} finally {
				try {
					if (managerRef.get() != null) HeadlessDocumentFixture.onEdt(() -> managerRef.get().cleanUpForWorkspaceRebuild());
					drain();
				} finally {
					Thread.setDefaultUncaughtExceptionHandler(previousHandler);
					SessionFactory.getInstance().setJobQueue(previousQueue);
					poolField.set(null, previousPool);
					Environment.setNewLook(newLook);
					Environment.setBatchMode(batch);
					Environment.setClientSide(client);
				}
			}
		}
	}

	@Test void selectionCategoriesPreserveTaskAssignmentResourceAndEmptyTransitions() throws Exception {
		try (var f = new HeadlessDocumentFixture("Task")) {
			var pool = f.project.getResourcePool();
			var resource = pool.createScriptedResource();
			resource.setName("Engineer");
			var assignment = AssignmentService.getInstance().newAssignment(f.task(0), resource, 1D, 0L, this);
			f.project.recalculate();
			assertEquals(GraphicManager.SelectionKind.TASK_OR_ASSIGNMENT, GraphicManager.SelectionKind.of(f.task(0)));
			assertEquals(GraphicManager.SelectionKind.TASK_OR_ASSIGNMENT, GraphicManager.SelectionKind.of(assignment));
			assertEquals(GraphicManager.SelectionKind.RESOURCE, GraphicManager.SelectionKind.of(resource));
			assertEquals(GraphicManager.SelectionKind.OTHER, GraphicManager.SelectionKind.of(null));
			assertEquals(GraphicManager.SelectionKind.OTHER, GraphicManager.SelectionKind.of("non-model"));

			f.select(f.task(0));
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(GraphicManager.SelectionKind.TASK_OR_ASSIGNMENT, selectionKind(f.manager));
				f.frame.activateResourceView();
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = f.frame.getTopSpreadSheet();
				int row = sheet.taskNodeToViewRow((com.microproject.node.Node) f.project.getResourceModel().search(resource));
				assertTrue(row >= 0);
				sheet.setRowSelectionInterval(row, row);
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertEquals(GraphicManager.SelectionKind.RESOURCE, selectionKind(f.manager));
				f.frame.activateGanttView();
			});
			drain();
			f.select(f.task(0));
			drain();
			HeadlessDocumentFixture.onEdt(() -> assertEquals(GraphicManager.SelectionKind.TASK_OR_ASSIGNMENT, selectionKind(f.manager)));
		}
	}

	private static Object selectionKind(GraphicManager manager) {
		try {
			var field = GraphicManager.class.getDeclaredField("lastSelectionKind");
			field.setAccessible(true);
			return field.get(manager);
		} catch (ReflectiveOperationException error) {
			throw new AssertionError(error);
		}
	}

	private List<RetiredReference> openSelectAndClose(GraphicManager manager, ProjectFactory factory,
			String name, ReferenceQueue<Object> queue) throws Exception {
		var project = create(name);
		HeadlessDocumentFixture.onEdt(() -> assertTrue(factory.addProject(project, false, false)));
		drain();
		var refs = new ArrayList<RetiredReference>();
		refs.add(new RetiredReference(project, name + " project", queue));
		HeadlessDocumentFixture.onEdt(() -> {
			var frame = manager.getFrameForProject(project);
			assertNotNull(frame);
			assertNotNull(frame.getGanttViewIfInitialized());
			refs.add(new RetiredReference(frame, name + " frame", queue));
			frame.getTopSpreadSheet().changeSelection(0, 1, false, false);
			frame.toggleInformationPane();
		});
		drain();
		close(manager, factory, project);
		return refs;
	}

	private Project create(String name) throws Exception {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setLocal(true);
		project.createScriptedTask().setName("Task " + name);
		project.recalculate();
		var file = folder.resolve(name + ".mpo");
		project.setFileName(file.toString());
		var bytes = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, bytes));
		Files.write(file, bytes.toByteArray());
		project.setGroupDirty(false);
		return project;
	}

	private static void close(GraphicManager manager, ProjectFactory factory, Project project) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> manager.closeProject(project));
		long deadline = System.nanoTime() + java.time.Duration.ofSeconds(30).toNanos();
		do {
			drain();
			if (factory.findFromId(project.getUniqueId()) == null && !factory.hasPendingClose(project)) break;
			Thread.sleep(10);
		} while (System.nanoTime() < deadline);
		assertNull(factory.findFromId(project.getUniqueId()));
		assertFalse(factory.hasPendingClose(project));
		HeadlessDocumentFixture.onEdt(() -> assertNull(manager.getFrameForProject(project)));
	}

	private static void drain() throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {});
		HeadlessDocumentFixture.onEdt(() -> {});
	}
}
