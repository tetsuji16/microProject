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
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.i18n.Messages;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.frame.workspace.FrameHolder;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.document.ObjectEvent;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.Project;
import com.microproject.model.task.SubProj;
import com.microproject.model.resource.ResourcePool;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;

import sun.misc.Unsafe;

class GraphicManagerLinkRouteTest {
	private List<GraphicManager> managersBefore;

	@BeforeEach
	void rememberManagers() {
		managersBefore = GraphicManager.getGraphicManagers();
	}

	/** Every manager registers itself as an open window; close, save and quit in later tests would ask it too. */
	@AfterEach
	void releaseManagers() {
		for (GraphicManager manager : GraphicManager.getGraphicManagers())
			if (!managersBefore.contains(manager)) manager.cleanUp();
	}

	@Test
	void selectedTasksZoomActionExistsButIsDisabledWithoutAnActiveUsageSelection() throws Exception {
		GraphicManager manager = new GraphicManager(new JPanel());
		try {
			javax.swing.Action action = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_ZOOM_SELECTED_TASKS);
			assertNotNull(action, "View ribbon selected-task zoom must resolve to the shared action pipeline");
			action.actionPerformed(new ActionEvent(manager, ActionEvent.ACTION_PERFORMED, "ZoomSelectedTasks"));
			assertFalse(action.isEnabled(), "selected-task zoom must remain disabled without an active Usage view and dated selection");
		} finally {
			manager.cleanUp();
		}
	}

	@Test
	void componentLookupFindsAncestorFrameHolder() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			TestFrameHolder holder = new TestFrameHolder();
			GraphicManager manager = new GraphicManager(holder);
			GraphicManager activeManager = new GraphicManager(new JPanel());
			JPanel child = new JPanel();
			holder.add(child);
			try {
				activeManager.setMeAsLastGraphicManager();
				assertSame(activeManager, GraphicManager.getInstance());
				assertSame(manager, holder.getGraphicManager());
				assertSame(manager, GraphicManager.getInstance(child));
			} finally {
				activeManager.cleanUp();
				manager.cleanUp();
			}
		});
	}

	private static final class TestFrameHolder extends JPanel implements FrameHolder {
		private GraphicManager manager;

		@Override
		public FrameManager getFrameManager() {
			return null;
		}

		@Override
		public GraphicManager getGraphicManager() {
			return manager;
		}

		@Override
		public void setGraphicManager(GraphicManager manager) {
			this.manager = manager;
		}
	}

	@Test
	void cleanUpDelegatesToFrameManagerLifecycleContract() {
		GraphicManager graphicManager = new GraphicManager(new JPanel());
		AtomicInteger cleanUpCalls = new AtomicInteger();
		com.microproject.ui.frame.workspace.FrameManager frameManager =
			(com.microproject.ui.frame.workspace.FrameManager)java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[] { com.microproject.ui.frame.workspace.FrameManager.class },
				(proxy, method, arguments) -> {
					if (method.getName().equals("cleanUp"))
						cleanUpCalls.incrementAndGet();
					return null;
				});
		graphicManager.setFrameManager(frameManager);

		graphicManager.cleanUp();

		assertEquals(1, cleanUpCalls.get(), "GraphicManager must release its frame manager exactly once");
	}

	@Test
	void closedManagerRejectsLateExternalCommandsWithoutRunningThem() {
		com.microproject.job.JobQueue previousQueue = com.microproject.session.SessionFactory.getInstance().getJobQueue();
		class TestGraphicManager extends GraphicManager {
			TestGraphicManager() { super(new JPanel()); }
		}
		TestGraphicManager manager = new TestGraphicManager();
		try {
			javax.swing.Action saveAction = manager.getAction(com.microproject.ui.menu.MenuActionConstants.ACTION_SAVE_PROJECT);
			manager.cleanUp();
			com.microproject.session.SessionFactory.getInstance().setJobQueue(null);
			// Invoke the actual SaveProjectAction callback on the closed manager.
			// This exercises the route as retained by the menu action map, rather
			// than calling executeExternalRibbonCommand through a test-only wrapper.
			saveAction.actionPerformed(new ActionEvent(manager, ActionEvent.ACTION_PERFORMED, "SaveProject"));

			assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.REJECTED,
				manager.getLastRibbonCommandResult().status());
			assertEquals("manager-closed", manager.getLastRibbonCommandResult().reason());
			assertNull(com.microproject.session.SessionFactory.getInstance().getJobQueue(),
				"the actual late Save action must not publish a queue after cleanup");
		} finally {
			com.microproject.session.SessionFactory.getInstance().setJobQueue(previousQueue);
		}
	}

	@Test
	void closedManagerCannotDisturbAnotherActiveManagersQueue() {
		com.microproject.session.SessionFactory factory = com.microproject.session.SessionFactory.getInstance();
		com.microproject.job.JobQueue previousQueue = factory.getJobQueue();
		class TestGraphicManager extends GraphicManager {
			TestGraphicManager() { super(new JPanel()); }
			com.microproject.ribbon.RibbonCommandResult runExternal(String id, Runnable command) {
				return executeExternalRibbonCommand(id, command);
			}
		}
		TestGraphicManager closedManager = new TestGraphicManager();
		TestGraphicManager activeManager = new TestGraphicManager();
		AtomicInteger commandRuns = new AtomicInteger();
		try {
			closedManager.cleanUp();
			com.microproject.job.JobQueue activeQueue = activeManager.getJobQueue();
			activeManager.setMeAsLastGraphicManager();
			assertSame(activeQueue, factory.getJobQueue(), "the active manager must own the shared session queue");

			com.microproject.ribbon.RibbonCommandResult result =
				closedManager.runExternal("saveProject", commandRuns::incrementAndGet);

			assertEquals(com.microproject.ribbon.RibbonCommandResult.Status.REJECTED, result.status());
			assertEquals("manager-closed", result.reason());
			assertEquals(0, commandRuns.get(), "a closed manager's command body must not run");
			assertSame(activeQueue, factory.getJobQueue(), "rejecting a stale command must preserve the live manager queue");
			assertSame(activeQueue, factory.getLocalSession().getJobQueue(),
				"rejecting a stale command must preserve the live local-session queue");
		} finally {
			activeManager.cleanUp();
			factory.setJobQueue(previousQueue);
		}
	}

	@Test
	void frameManagerFindsOpenDocumentByCapturedProjectFileIdentity(
			@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
		var original = java.nio.file.Files.createFile(directory.resolve("shared.mpp"));
		var renamed = java.nio.file.Files.createFile(directory.resolve("other.mpp"));
		Project project = allocateWithoutConstructor(Project.class);
		Field fileName = Project.class.getDeclaredField("fileName");
		fileName.setAccessible(true);
		fileName.set(project, original.toString());
		project.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(original.toString()));
		// A separately maintained display or linked filename must not retarget this frame.
		fileName.set(project, renamed.toString());
		TestDocumentFrame documentFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		documentFrame.setProjectForTest(project);
		com.microproject.ui.frame.workspace.FrameManager frameManager =
			(com.microproject.ui.frame.workspace.FrameManager)java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[] { com.microproject.ui.frame.workspace.FrameManager.class },
				(proxy, method, arguments) -> {
					if (method.getName().equals("getAllFrames"))
						return new ArrayList<>(List.of(documentFrame));
					if (method.isDefault())
						return java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, arguments);
					return null;
				});

		assertEquals(List.of(documentFrame), frameManager.getDocumentFrames());
		assertSame(documentFrame, frameManager.findFrameForProjectFile(directory.resolve("./shared.mpp").toString()));
		assertNull(frameManager.findFrameForProjectFile(renamed.toString()));
		java.nio.file.Files.delete(original);
		assertNull(frameManager.findFrameForProjectFile(original.toString()));
		assertNull(frameManager.findFrameForProjectFile("  "));
	}

	@Test
	void objectEventsAskTheFrameManagerWhetherItsWorkspaceIsActive() throws Exception {
		GraphicManager graphicManager = new GraphicManager(new JPanel());
		AtomicInteger activeChecks = new AtomicInteger();
		com.microproject.ui.frame.workspace.FrameManager frameManager =
			(com.microproject.ui.frame.workspace.FrameManager)java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(),
				new Class<?>[] { com.microproject.ui.frame.workspace.FrameManager.class },
				(proxy, method, arguments) -> {
					if (method.getName().equals("isActive")) {
						activeChecks.incrementAndGet();
						return false;
					}
					return null;
				});
		graphicManager.setFrameManager(frameManager);
		ObjectEvent event = ObjectEvent.getInstance(this, new Object(), ObjectEvent.UPDATE, null);

		HeadlessDocumentFixture.onEdt(() -> graphicManager.objectChanged(event));

		assertEquals(1, activeChecks.get(), "event handling must use the FrameManager lifecycle contract");
	}

	@Test
	void externalLoadFailureDetailPreservesTheImporterReasonOnOneLine() {
		assertEquals(Messages.format("Message.failureDetails", "malformed MPO archive"),
			GraphicManager.externalLoadFailureDetail(new java.io.IOException("malformed\nMPO archive")));
	}

	@Test
	void loadFailureWarningExplainsTheStatusWithoutItsName() {
		for (var status : com.microproject.collaboration.ProjectMergeService.LoadStatus.values()) {
			if (status == com.microproject.collaboration.ProjectMergeService.LoadStatus.SUCCESS) continue;
			String warning = GraphicManager.loadFailureWarning("Message.linkedRefreshFailed", status, null);
			assertEquals(Messages.getString("Message.linkedRefreshFailed") + "\n"
				+ Messages.getString("Message.externalLoadReason." + status.name()), warning);
			assertFalse(warning.contains(status.name()), warning);
		}
	}

	@Test
	void isEditingMasterProjectIsSafeBeforeAnyDocumentIsSelected() {
		GraphicManager graphicManager = new GraphicManager(new JPanel());
		assertFalse(graphicManager.isEditingMasterProject());
	}

	@Test
	void detachedActiveFrameIsReadOnlyDuringDeferredButtonRefresh() throws Exception {
		GraphicManager graphicManager = new GraphicManager(new JPanel());
		TestDocumentFrame detachedFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		detachedFrame.graphicManager = graphicManager;
		detachedFrame.setActive(true);
		graphicManager.setFrameManager((com.microproject.ui.frame.workspace.FrameManager)
			java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[] { com.microproject.ui.frame.workspace.FrameManager.class },
				(proxy, method, arguments) -> method.getName().equals("getActiveFrame") ? detachedFrame : null));

		assertSame(detachedFrame, graphicManager.getCurrentFrame(),
			"GraphicManager must resolve the active document from its frame manager");
		assertFalse(graphicManager.isDocumentWritable(),
			"a frame whose project is detached during cleanup must not be treated as writable");
	}

	@Test
	void findAndGoToActionsAreDisabledWhenTheDocumentFrameIsDetached() {
		GraphicManager graphicManager = new GraphicManager(new JPanel());

		assertFalse(new EditCommandActions(graphicManager).new FindAction().allowed(true));
		assertFalse(new EditCommandActions(graphicManager).new GoToAction().allowed(true));
	}

	@Test
	void masterProjectCommandForcesTheLocalMasterCreationMode() {
		ProjectDialog.Form form = new ProjectDialog.Form();
		form.setLocal(false);

		NewDocumentCommands.configureMasterProjectForm(form);

		assertEquals(true, form.isLocal());
	}

	@Test
	void resourcePoolCreationFormCarriesAnExplicitPoolMarker() {
		ProjectDialog.Form form = new ProjectDialog.Form();

		assertFalse(form.isResourcePoolProject());
		form.setResourcePoolProject(true);

		assertTrue(form.isResourcePoolProject());
	}

	@Test
	void newProjectCreationRegistersItsDocumentFrameBeforePortfolioEventDelivery() throws Exception {
		List<Project> addedProjects = new ArrayList<>();
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override public DocumentFrame addProjectFrame(Project project) {
				addedProjects.add(project);
				return null;
			}
		};
		Project project = allocateWithoutConstructor(Project.class);
		graphicManager.registerNewProjectFrame(project);
		assertEquals(1, addedProjects.size(),
			"New must register a visible document immediately; it cannot rely only on the asynchronous portfolio event");
	}

	@Test
	void linkAndUnlinkActionsUseActionRouteGuardsAfterTaskSelectionValidation() throws Exception {
		List<String> routedActions = new ArrayList<>();
		TestDocumentFrame documentFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		documentFrame.setTaskSelectionCount(2);
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override
			protected boolean beforeActionRoute(String actionId) {
				routedActions.add(actionId);
				return true;
			}

			@Override
			public boolean isDocumentActive() {
				return true;
			}

			@Override
			public DocumentFrame getCurrentFrame() {
				return documentFrame;
			}
		};

		new TaskCommandActions(graphicManager).new LinkAction().actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "link"));
		new TaskCommandActions(graphicManager).new UnlinkAction().actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "unlink"));

		assertEquals(List.of("link", "unlink"), routedActions);
		assertFalse(routedActions.isEmpty());
		assertFalse(documentFrame.linkInvoked);
		assertFalse(documentFrame.unlinkInvoked);
	}

	@Test
	void taskActionsPublishTypedPreconditionOutcomesWhenSelectionIsRejected() throws Exception {
		TestDocumentFrame documentFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		documentFrame.setTaskSelectionCount(1);
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override public boolean isDocumentActive() { return true; }
			@Override public DocumentFrame getCurrentFrame() { return documentFrame; }
		};

		javax.swing.Action link = new TaskCommandActions(graphicManager).new LinkAction();
		link.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "Link"));

		assertEquals(RibbonCommandResult.Status.REJECTED,
			link.getValue(RibbonCommandResult.STATUS_ACTION_PROPERTY));
		assertEquals("selection-too-small",
			link.getValue(RibbonCommandResult.REASON_ACTION_PROPERTY));
		assertFalse(documentFrame.linkInvoked);
	}

	@Test
	void unlinkWithoutSelectionPublishesNoSelectionOutcome() throws Exception {
		TestDocumentFrame documentFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		documentFrame.setTaskSelectionCount(0);
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override public boolean isDocumentActive() { return true; }
			@Override public DocumentFrame getCurrentFrame() { return documentFrame; }
		};

		javax.swing.Action unlink = new TaskCommandActions(graphicManager).new UnlinkAction();
		unlink.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "Unlink"));

		assertEquals(RibbonCommandResult.Status.REJECTED,
			unlink.getValue(RibbonCommandResult.STATUS_ACTION_PROPERTY));
		assertEquals("no-selection", unlink.getValue(RibbonCommandResult.REASON_ACTION_PROPERTY));
		assertFalse(documentFrame.unlinkInvoked);
	}

	@Test
	void subprojectRibbonActionsDelegateOnlyForTheSelectedLinkedReference() throws Exception {
		TestDocumentFrame documentFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		DefaultSubProj reference = allocateWithoutConstructor(DefaultSubProj.class);
		documentFrame.setSelectedImpl(reference);
		List<DefaultSubProj> opened = new ArrayList<>();
		List<DefaultSubProj> removed = new ArrayList<>();
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override public boolean isDocumentWritable() { return true; }
			@Override public DocumentFrame getCurrentFrame() { return documentFrame; }
			@Override public boolean activateSubproject(com.microproject.model.task.SubProj value) {
				opened.add((DefaultSubProj) value);
				return true;
			}
			@Override public boolean removeLinkedSubproject(com.microproject.model.task.SubProj value) {
				removed.add((DefaultSubProj) value);
				return true;
			}
		};

		new LinkedProjectCommandActions(graphicManager).new OpenSubprojectAction().actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "open"));
		new LinkedProjectCommandActions(graphicManager).new RemoveSubprojectAction().actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "remove"));

		assertEquals(List.of(reference), opened);
		assertEquals(List.of(reference), removed);
	}

	@Test
	void activatingAClosedLinkedChildCreatesAndSelectsExactlyOneDocumentFrame() throws Exception {
		Project child = allocateWithoutConstructor(Project.class);
		DefaultSubProj reference = new DefaultSubProj() {
			private static final long serialVersionUID = 1L;
			@Override public Project getSubproject() { return child; }
		};
		TestDocumentFrame childFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		List<Project> addedProjects = new ArrayList<>();
		List<DocumentFrame> selectedFrames = new ArrayList<>();
		GraphicManager graphicManager = new GraphicManager(new JPanel()) {
			@Override public DocumentFrame getFrameForProject(Project project) { return null; }
			@Override public DocumentFrame addProjectFrame(Project project) {
				addedProjects.add(project);
				setCurrentFrame(childFrame); // Registration owns the one accepted activation.
				return childFrame;
			}
			@Override public DocumentFrame getCurrentFrame() { return selectedFrames.isEmpty() ? null : selectedFrames.getLast(); }
			@Override protected void setCurrentFrame(DocumentFrame frame) {
				selectedFrames.add(frame);
			}
		};

		assertTrue(graphicManager.activateSubproject(reference));
		assertEquals(List.of(child), addedProjects);
		assertEquals(List.of(childFrame), selectedFrames);
	}

	@Test
	void openLinkedDocumentAuthorizesOwningMasterPathBeforeAnyIndependentFrameLookup(@TempDir Path directory)
			throws Exception {
		Path linked = Files.writeString(directory.resolve("local-linked.mpo"), "untouched fixture");
		Path owningPath = Files.createDirectory(directory.resolve("owning master")).resolve("master.mpo");
		Project owner = linkedRouteProject("Owner", owningPath);
		Project active = linkedRouteProject("Other window", directory.resolve("active.mpo"));
		Project external = linkedRouteProject("Independent child", linked);
		DefaultSubProj reference = new DefaultSubProj(owner, 0L);
		reference.setSubprojectFile(linked.toString());

		TestDocumentFrame activeFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		TestDocumentFrame existingFrame = allocateWithoutConstructor(TestDocumentFrame.class);
		activeFrame.setProjectForTest(active);
		activeFrame.setSelectedImpl(reference);
		existingFrame.setProjectForTest(external);
		OpenProjectFileIdentity verified = OpenProjectFileIdentity.capture(linked.toString());
		List<OpenProjectFileIdentity> lookups = new ArrayList<>();
		List<DocumentFrame> activated = new ArrayList<>();
		GraphicManager manager = new GraphicManager(new JPanel()) {
			@Override public DocumentFrame getCurrentFrame() { return activated.isEmpty() ? activeFrame : activated.getLast(); }
			@Override protected void setCurrentFrame(DocumentFrame frame) { activated.add(frame); }
		};
		FrameManager frameManager = (FrameManager)java.lang.reflect.Proxy.newProxyInstance(
			getClass().getClassLoader(), new Class<?>[] { FrameManager.class }, (proxy, method, args) -> {
				if (method.getName().equals("findFrameForProjectIdentity")) {
					lookups.add((OpenProjectFileIdentity)args[0]);
					return existingFrame;
				}
				return null;
			});
		manager.setFrameManager(frameManager);
		var consent = new LinkedOpenConsent();
		boolean client = Environment.isClientSide(), batch = Environment.isBatchMode();
		Environment.setClientSide(true);
		Environment.setBatchMode(false);
		Alert.setPresenter(consent);
		try {
			var action = new LinkedProjectCommandActions(manager).new OpenSubprojectAction();
			var click = new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "open");
			action.actionPerformed(click);
			assertEquals(1, consent.prompts, "use the owning master folder, not the active window folder");
			assertTrue(lookups.isEmpty(), "a declined path never reaches a lookup");
			assertTrue(activated.isEmpty());

			reference.setSubprojectFile("//unverified/placeholder/child.mpo");
			action.actionPerformed(click);
			assertEquals(1, consent.prompts, "UNC is rejected, not offered as a confirmation");
			assertEquals(SubProj.LoadStatus.UNAVAILABLE, reference.getLoadStatus());
			assertTrue(lookups.isEmpty(), "a refused UNC spelling never reaches a lookup");
			assertTrue(activated.isEmpty());

			reference.setSubprojectFile(linked.toString());
			consent.response = Alert.YES_OPTION;
			action.actionPerformed(click);
			assertEquals(2, consent.prompts);
			assertEquals(List.of(verified), lookups);
			assertEquals(List.of(existingFrame), activated);
			assertNull(reference.getSubproject(), "Open activates an independent view, not a new attachment");
			assertEquals("untouched fixture", Files.readString(linked));
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(client);
			Environment.setBatchMode(batch);
			manager.cleanUp();
		}
	}

	private static Project linkedRouteProject(String name, Path path) {
		var undo = new DataFactoryUndoController();
		Project p = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		p.setLocal(true);
		p.setName(name);
		p.setFileName(path.toString());
		return p;
	}

	private static final class LinkedOpenConsent implements AlertPresenter {
		private int response = Alert.NO_OPTION;
		private int prompts;
		@Override public int confirmYesNo(Object message) { prompts++; return response; }
		@Override public int confirm(Object message) { return response; }
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warn(Object message, Object parent) { }
		@Override public void error(Object message, Object parent) { }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}

	private static <T> T allocateWithoutConstructor(Class<T> type) throws Exception {
		Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
		unsafeField.setAccessible(true);
		Unsafe unsafe = (Unsafe) unsafeField.get(null);
		Object instance = unsafe.allocateInstance(type);
		assertNotNull(instance);
		return type.cast(instance);
	}

	private static final class TestDocumentFrame extends DocumentFrame {
		private int taskSelectionCount;
		private boolean linkInvoked;
		private boolean unlinkInvoked;
		private Object selectedImpl;

		private void setProjectForTest(Project project) {
			this.project = project;
		}

		private TestDocumentFrame() {
			super(null, null, "test");
			throw new UnsupportedOperationException("allocated reflectively in tests");
		}

		private void setTaskSelectionCount(int taskSelectionCount) {
			this.taskSelectionCount = taskSelectionCount;
		}

		@Override
		protected boolean hasTaskSelection(boolean excludeReadOnly, int minCount, boolean allowMixedSelection) {
			return taskSelectionCount >= minCount;
		}

		@Override
		public void doLinkTasks() {
			linkInvoked = true;
		}

		@Override
		public void doUnlinkTasks() {
			unlinkInvoked = true;
		}

		private void setSelectedImpl(Object selectedImpl) {
			this.selectedImpl = selectedImpl;
		}

		@Override
		Object getSelectedImpl() {
			return selectedImpl;
		}
	}
}
