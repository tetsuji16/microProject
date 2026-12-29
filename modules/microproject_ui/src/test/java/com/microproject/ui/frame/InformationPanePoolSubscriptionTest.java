/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JPanel;
import javax.swing.JTextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.document.ObjectEventManager;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.ListenerRegistry;

class InformationPanePoolSubscriptionTest {
	@TempDir Path folder;

	private static final class ChoosingManager extends GraphicManager {
		int choice = 2;
		int prompts;
		ChoosingManager(JPanel host) { super(host); }
		@Override int chooseInformationDraft(Component owner) { prompts++; return choice; }
	}

	@Test void openResourcePaneFollowsCommittedShareAndReleasesExactSubscription() throws Exception {
		try (var f = new HeadlessDocumentFixture("Task")) {
			Project peer = savedPeer(f);
			var old = f.project.getResourcePool();
			var pool = peer.getResourcePool();
			HeadlessDocumentFixture.onEdt(() -> {
				f.manager.setCurrentFrame(f.frame);
				f.frame.activateResourceView();
			});
			drain();
			var listener = new java.util.concurrent.atomic.AtomicReference<Subscriptions>();
			HeadlessDocumentFixture.onEdt(() -> {
				f.frame.getActiveSpreadSheet().changeSelection(0, 1, false, false);
				f.frame.toggleInformationPane();
				assertNotNull(input(f.frame));
				listener.set(subscriptions(f.frame));
				assertOwners(f.project, old, pool, listener.get(), 1, 1, 0);
				share(f.project, peer);
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(pool, f.project.getResourcePool());
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
				f.frame.refreshInformationPane();
				f.frame.refreshInformationPane();
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
				f.frame.toggleInformationPane();
				assertOwners(f.project, old, pool, listener.get(), 0, 0, 0);
				f.frame.toggleInformationPane();
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
			});
			// Save the accepted shared binding and close only this document through the title-bar entry.
			save(f.project);
			f.project.setGroupDirty(false);
			HeadlessDocumentFixture.onEdt(() -> {
				assertFalse(f.project.needsSaving());
				f.manager.closeDocumentWindow(f.frame);
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertNull(f.manager.getFrameForProject(f.project));
				assertNotNull(f.manager.getFrameForProject(peer), "The other pool owner remains open");
				assertOwners(f.project, old, pool, listener.get(), 0, 0, 0);
			});
		}
	}

	@Test void taskDraftAndCancelledPaneCloseKeepLiveSubscriptionAcrossShare() throws Exception {
		try (var f = new HeadlessDocumentFixture(ChoosingManager::new, "Task")) {
			Project peer = savedPeer(f);
			var old = f.project.getResourcePool();
			var pool = peer.getResourcePool();
			var gm = (ChoosingManager) f.manager;
			var listener = new java.util.concurrent.atomic.AtomicReference<Subscriptions>();
			HeadlessDocumentFixture.onEdt(() -> gm.setCurrentFrame(f.frame));
			f.select(f.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				f.frame.toggleInformationPane();
				assertEquals("Task", input(f.frame).getText());
				listener.set(subscriptions(f.frame));
				input(f.frame).setText("Draft");
				assertTrue(f.frame.hasInformationDraft());
				share(f.project, peer);
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(pool, f.project.getResourcePool());
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
				assertEquals("Draft", input(f.frame).getText());
				assertEquals("Task", f.task(0).getName());
				assertTrue(f.frame.hasInformationDraft());
				assertEquals(0, gm.prompts, "Binding identity does not change the selected task");
				f.frame.toggleInformationPane();
				assertEquals(1, gm.prompts);
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
				assertTrue(f.frame.hasInformationDraft());
				assertEquals("Draft", input(f.frame).getText());
				gm.choice = InformationPane.DISCARD;
				f.frame.toggleInformationPane();
				assertEquals(2, gm.prompts);
				assertEquals("Task", f.task(0).getName());
				assertFalse(f.frame.hasInformationDraft());
				assertOwners(f.project, old, pool, listener.get(), 0, 0, 0);
			});
		}
	}

	@Test void closingBeforeQueuedRebindDoesNotResurrectSubscription() throws Exception {
		try (var f = new HeadlessDocumentFixture("Task")) {
			Project peer = savedPeer(f);
			var old = f.project.getResourcePool();
			var pool = peer.getResourcePool();
			var listener = new java.util.concurrent.atomic.AtomicReference<Subscriptions>();
			HeadlessDocumentFixture.onEdt(() -> f.manager.setCurrentFrame(f.frame));
			f.select(f.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				f.frame.toggleInformationPane();
				listener.set(subscriptions(f.frame));
				assertOwners(f.project, old, pool, listener.get(), 1, 1, 0);
				share(f.project, peer);
				f.frame.toggleInformationPane();
				assertOwners(f.project, old, pool, listener.get(), 0, 0, 0);
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> assertOwners(f.project, old, pool, listener.get(), 0, 0, 0));
		}
	}

	@Test void rolledBackPoolResolutionDoesNotTransferPaneSubscription() throws Exception {
		try (var f = new HeadlessDocumentFixture("Task")) {
			Project peer = savedPeer(f);
			var old = f.project.getResourcePool();
			var pool = peer.getResourcePool();
			var listener = new java.util.concurrent.atomic.AtomicReference<Subscriptions>();
			HeadlessDocumentFixture.onEdt(() -> f.manager.setCurrentFrame(f.frame));
			f.select(f.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				f.frame.toggleInformationPane();
				listener.set(subscriptions(f.frame));
				assertOwners(f.project, old, pool, listener.get(), 1, 1, 0);
				try (var scope = SharedResourcePoolService.getInstance().beginResolutionTransaction()) {
					share(f.project, peer);
					assertSame(pool, f.project.getResourcePool());
					scope.rollback();
				}
				assertSame(old, f.project.getResourcePool());
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertOwners(f.project, old, pool, listener.get(), 1, 1, 0);
				assertEquals("Task", input(f.frame).getText());
				assertFalse(f.frame.hasInformationDraft());
				try (var scope = SharedResourcePoolService.getInstance().beginResolutionTransaction()) {
					share(f.project, peer);
					scope.commit();
				}
			});
			drain();
			HeadlessDocumentFixture.onEdt(() -> {
				assertOwners(f.project, old, pool, listener.get(), 1, 0, 1);
				assertEquals("Task", input(f.frame).getText());
				assertFalse(f.frame.hasInformationDraft());
			});
		}
	}

	private static void drain() throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {});
		HeadlessDocumentFixture.onEdt(() -> {});
	}

	private Project savedPeer(HeadlessDocumentFixture f) throws Exception {
		var undo = new DataFactoryUndoController();
		var peer = Project.createProject(ResourcePool.createRourcePool("Pool owner", undo), undo);
		peer.initialize(false, false);
		peer.setName("Pool owner");
		var local = f.project.getResourcePool().createScriptedResource();
		local.setName("Local engineer");
		f.project.getResourcePool().setResourceUniqueId(local, 1001);
		var remote = peer.getResourcePool().createScriptedResource();
		remote.setName("Pool engineer");
		peer.getResourcePool().setResourceUniqueId(remote, 2001);
		f.project.setFileName(folder.resolve("sharer.mpo").toString());
		peer.setFileName(folder.resolve("pool.mpo").toString());
		save(f.project); save(peer);
		f.project.setGroupDirty(false); peer.setGroupDirty(false);
		HeadlessDocumentFixture.onEdt(() -> f.manager.addProjectFrame(peer));
		drain();
		return peer;
	}

	private static void share(Project sharer, Project peer) {
		SharedResourcePoolService.getInstance().share(sharer, peer, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
	}

	private static void save(Project project) throws Exception {
		var out = new ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(project, out));
		Files.write(Path.of(project.getFileName()), out.toByteArray());
	}

	private static void assertOwners(Project project, ResourcePool old, ResourcePool current, Subscriptions listener,
			long projectCount, long oldCount, long currentCount) {
		assertAll(
			() -> assertEquals(projectCount, registrations(project.getObjectEventManager(), listener.objectChanges()), "document object changes"),
			() -> assertEquals(projectCount, java.util.Arrays.stream(project.getProjectListeners()).filter(value -> value == listener.ownershipChanges()).count(), "document ownership changes"),
			() -> assertEquals(oldCount, registrations(old.getObjectEventManager(), listener.objectChanges()), "original pool"),
			() -> assertEquals(currentCount, registrations(current.getObjectEventManager(), listener.objectChanges()), "current pool"));
	}

	private record Subscriptions(Object objectChanges, Object ownershipChanges) { }

	private static Subscriptions subscriptions(DocumentFrame frame) {
		var pane = field(frame, "informationPane");
		return new Subscriptions(field(pane, "changes"), field(pane, "ownershipChanges"));
	}

	private static long registrations(ObjectEventManager manager, Object listener) {
		var registry = (ListenerRegistry<?>) field(manager, "listeners");
		return registry.snapshot().stream().filter(value -> value == listener).count();
	}

	private static Object field(Object owner, String name) {
		try {
			var f = owner.getClass().getDeclaredField(name);
			f.setAccessible(true);
			return f.get(owner);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private static JTextField input(Component root) {
		if (root instanceof JTextField field && "informationPane.name".equals(field.getName())) return field;
		if (root instanceof Container parent) for (Component child : parent.getComponents()) {
			var found = input(child);
			if (found != null) return found;
		}
		return null;
	}
}
