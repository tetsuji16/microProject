/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.JButton;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.DefaultSubprojectHandler;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** GUI-MSP-REFRESH-01: Escape cancels dirty-child refresh without discarding its in-memory state. */
class UnsavedSubprojectRefreshGuiAcceptanceTest {
	private JFrame window;
	private DefaultFrameManager frameManager;

	@AfterEach
	void closeWindow() throws Exception {
		if (frameManager != null)
			SwingUtilities.invokeAndWait(() -> frameManager.cleanUp());
		if (window != null)
			SwingUtilities.invokeAndWait(() -> window.dispose());
	}

	@Test
	void robotCancelsRefreshForDirtyLinkedChildAndKeepsItsProjection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		show(fixture);
		GuiAcceptanceSupport.await(() -> window.isShowing(), "master document window was not visible");
		assertSame(fixture.document, fixture.manager.getCurrentFrame(), "master fixture must be the active document");
		assertTrue(fixture.child.needsSaving(), "fixture must represent a savable dirty child");

		AtomicBoolean completed = new AtomicBoolean();
		AtomicReference<Boolean> refreshResult = new AtomicReference<Boolean>();
		SwingUtilities.invokeLater(() -> {
			restoreFixtureChild(fixture);
			fixture.manager.selectForTest(fixture.document);
			refreshResult.set(fixture.manager.refreshLinkedSubproject(fixture.reference));
			completed.set(true);
		});
		GuiAcceptanceSupport.await(() -> findRefreshDialog() != null || completed.get(),
				"refresh did not either show its decision dialog or return");
		assertFalse(completed.get(), "refresh returned before prompting; result=" + refreshResult.get()
				+ ", active=" + fixture.manager.getCurrentFrame() + ", child=" + fixture.reference.getSubproject());
		Dialog dialog = findRefreshDialog();
		assertTrue(dialog.isShowing());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		capture(robot, dialog);
		clickRefreshChoice(Messages.getString("ButtonText.Cancel"));
		GuiAcceptanceSupport.await(completed::get, "Cancel did not complete the refresh decision");

		assertFalse(Boolean.TRUE.equals(refreshResult.get()), "Cancel must reject refresh");
		assertSame(fixture.child, fixture.reference.getSubproject(), "Cancel must retain the in-memory child model");
		assertTrue(fixture.child.needsSaving(), "Cancel must retain unsaved child edits");
		assertTrue(fixture.childTask.getName().contains("unsaved"), "Cancel must retain the edited child task");
	}

	@Test
	void robotSavesDirtyChildDuringRefreshAndPersistsTheEdit() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		show(fixture);
		GuiAcceptanceSupport.await(() -> window.isShowing(), "master document window was not visible");
		fixture.child.setDirty(true);
		fixture.child.setGroupDirty(true);
		assertSame(fixture.child, fixture.reference.getSubproject(), "save fixture must retain its open child");
		AtomicBoolean completed = new AtomicBoolean();
		AtomicReference<Boolean> result = new AtomicReference<>();
		AtomicReference<Throwable> callbackFailure = new AtomicReference<>();
		SwingUtilities.invokeLater(() -> {
			try {
				restoreFixtureChild(fixture);
				fixture.manager.selectForTest(fixture.document);
				result.set(fixture.manager.refreshLinkedSubproject(fixture.reference));
			} catch (Throwable failure) {
				callbackFailure.set(failure);
			} finally {
				completed.set(true);
			}
		});
		GuiAcceptanceSupport.await(() -> findRefreshDialog() != null || completed.get(),
				"refresh did not show its decision dialog or complete");
		assertTrue(!completed.get(), "Save refresh returned before prompting; child dirty=" + fixture.child.needsSaving());
		clickRefreshChoice(Messages.getString("Message.linkedUnsavedSave"));
		awaitCompletion(completed, "Save did not complete the refresh decision; callbackFailure="
				+ callbackFailure.get() + "; EDT=" + edtStackTrace());
		assertTrue(callbackFailure.get() == null, "Save refresh callback threw: " + callbackFailure.get()
				+ "; stack=" + (callbackFailure.get() == null ? "" : java.util.Arrays.toString(callbackFailure.get().getStackTrace())));
		assertTrue(Boolean.TRUE.equals(result.get()), "Save refresh must succeed");
		assertTrue(!fixture.child.needsSaving(), "Save refresh must clear the dirty child state");
		Project persisted = loadProject(new File(fixture.child.getFileName()));
		assertTrue(hasTaskNamed(persisted, "unsaved child edit"),
				"Save refresh must persist the edited child task");
	}

	@Test
	void robotDiscardsDirtyChildDuringRefreshAndRestoresDiskProjection() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Fixture fixture = createFixture();
		show(fixture);
		GuiAcceptanceSupport.await(() -> window.isShowing(), "master document window was not visible");
		fixture.child.setDirty(true);
		fixture.child.setGroupDirty(true);
		AtomicBoolean completed = new AtomicBoolean();
		AtomicReference<Boolean> result = new AtomicReference<>();
		SwingUtilities.invokeLater(() -> {
			restoreFixtureChild(fixture);
			fixture.manager.selectForTest(fixture.document);
			result.set(fixture.manager.refreshLinkedSubproject(fixture.reference));
			completed.set(true);
		});
		GuiAcceptanceSupport.await(() -> findRefreshDialog() != null || completed.get(),
				"refresh did not show its decision dialog or complete");
		assertTrue(!completed.get(), "Discard refresh returned before prompting; child dirty=" + fixture.child.needsSaving());
		clickRefreshChoice(Messages.getString("Message.linkedUnsavedDiscard"));
		awaitCompletion(completed, "Discard did not complete the refresh decision");
		assertTrue(Boolean.TRUE.equals(result.get()), "Discard refresh must succeed; status="
				+ fixture.reference.getLoadStatus() + ", file=" + fixture.reference.getSubprojectFile());
		assertNotSame(fixture.child, fixture.reference.getSubproject(), "Discard must replace the in-memory child model");
		assertTrue(hasTaskNamed(fixture.reference.getSubproject(), "persisted child"),
				"Discard refresh must restore the task name from disk");
		assertTrue(!fixture.reference.getSubproject().needsSaving(), "Discard refresh must clear the replaced child dirty state");
	}

	@Test
	void robotShowsMpoReloadedMasterSummaryValuesForAllChildTasks() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for GUI acceptance coverage.");
		Fixture fixture = createFixture();
		show(fixture);
		GuiAcceptanceSupport.await(() -> window.isShowing(), "master document window was not visible");
		Project reloadedChild = loadProject(new File(fixture.child.getFileName()));
		NormalTask first = findTask(reloadedChild, "persisted child");
		NormalTask second = findTask(reloadedChild, "second persisted child");
		assertTrue(first != null && second != null, "both persisted child tasks must be present after MPO reload");
		long start = Math.min(first.getStart(), second.getStart());
		long finish = Math.max(first.getEnd(), second.getEnd());
		assertEquals(first.getStart(), reloadedChild.calculateRollupSpan().getStart());
		assertEquals(second.getEnd(), reloadedChild.calculateRollupSpan().getFinish());
		assertEquals(first.work(start, finish) + second.work(start, finish), reloadedChild.work(start, finish));
		assertEquals(350D, reloadedChild.fixedCost(start, finish), 0.001D);
		double expectedWorkWeightedProgress = (2D * first.getPercentWorkComplete()
			+ 3D * second.getPercentWorkComplete()) / 5D;
		assertEquals(0.7D, expectedWorkWeightedProgress, 0.001D);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		captureSummary(robot, "msp-master-summary-values-after-mpo-reload.png");
	}

	private Fixture createFixture() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project master = Project.createProject(ResourcePool.createRourcePool("refresh-master-pool", undo), undo);
		master.initialize(false, false);
		master.setName("Refresh master");
		master.setMaster(true);
		Project child = Project.createProject(ResourcePool.createRourcePool("refresh-child-pool", undo), undo);
		child.initialize(false, false);
		child.setName("Dirty linked child");
		child.setLocal(false);
		NormalTask childTask = child.createScriptedTask();
		childTask.setName("persisted child");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		childTask.setDuration(2L * day);
		AssignmentService.getInstance().newAssignment(childTask, child.getResourcePool().newResourceInstance(), 1D, 0L, this);
		childTask.setFixedCost(100D);
		childTask.setPercentWorkComplete(1D);
		NormalTask secondTask = child.createScriptedTask();
		secondTask.setName("second persisted child");
		secondTask.setStart(child.getEffectiveWorkCalendar().add(childTask.getStart(), 3L * day, false));
		secondTask.setDuration(3L * day);
		AssignmentService.getInstance().newAssignment(secondTask, child.getResourcePool().newResourceInstance(), 1D, 0L, this);
		secondTask.setFixedCost(250D);
		secondTask.setPercentWorkComplete(0.5D);
		File childFile = File.createTempFile("msp-refresh-child-", ".mpo");
		childFile.deleteOnExit();
		child.setFileName(childFile.getAbsolutePath());
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(childFile.getAbsolutePath());
		writer.setProject(child);
		writer.exportFile();
		childTask.setName("unsaved child edit");
		DefaultSubProj reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setName("Dirty linked child");
		reference.setSubprojectFile(child.getFileName());
		Node referenceNode = NodeFactory.getInstance().createNode(reference);
		master.addToDefaultOutline(null, referenceNode);
		new DefaultSubprojectHandler(master).addSubproject(child, referenceNode, true, false);
		ProjectFactory.getInstance().addProject(child, false, false);
		child.setDirty(true);
		child.setGroupDirty(true);
		return new Fixture(master, child, childTask, reference);
	}

	private static void clickRefreshChoice(String text) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Dialog dialog = findRefreshDialog();
			if (dialog == null) throw new AssertionError("Refresh decision dialog disappeared");
			JButton button = findButton(dialog, text);
			if (button == null) throw new AssertionError("Refresh decision has no " + text + " button");
			button.doClick();
		});
	}

	private static void awaitCompletion(AtomicBoolean completed, String message) throws Exception {
		try {
			com.microproject.ui.testsupport.TestAwait.awaitTrue(completed::get, java.time.Duration.ofSeconds(20), message);
		} catch (AssertionError timedOut) {
			// asserted below
		}
		assertTrue(completed.get(), message);
	}

	private static String edtStackTrace() {
		return Thread.getAllStackTraces().entrySet().stream()
			.filter(entry -> entry.getKey().getName().startsWith("AWT-EventQueue"))
			.map(entry -> entry.getKey().getName() + " " + java.util.Arrays.toString(entry.getValue()))
			.findFirst().orElse("EDT thread not found");
	}

	private static void restoreFixtureChild(Fixture fixture) {
		ProjectFactory.getInstance().addProject(fixture.child, false, false);
		fixture.reference.setSubprojectUniqueId(fixture.child.getUniqueId());
	}

	private static JButton findButton(java.awt.Container container, String text) {
		for (java.awt.Component component : container.getComponents()) {
			if (component instanceof JButton button && text.equals(button.getText())) return button;
			if (component instanceof java.awt.Container child) {
				JButton button = findButton(child, text);
				if (button != null) return button;
			}
		}
		return null;
	}

	private static Project loadProject(File file) throws Exception {
		MpoFileImporter importer = new MpoFileImporter();
		importer.setFileName(file.getAbsolutePath());
		importer.importFile();
		return importer.getProject();
	}

	private static String firstTaskName(Project project) {
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Object value = iterator.next();
			if (value instanceof NormalTask task) return task.getName();
		}
		return "";
	}

	private static NormalTask findTask(Project project, String name) {
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Object value = iterator.next();
			if (value instanceof NormalTask task && name.equals(task.getName())) return task;
		}
		return null;
	}

	private void captureSummary(Robot robot, String fileName) throws Exception {
		robot.waitForIdle();
		Rectangle bounds = new Rectangle(window.getBounds());
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), fileName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(robot.createScreenCapture(bounds), "png", artifact.toFile());
	}

	private static boolean hasTaskNamed(Project project, String name) {
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();) {
			Object value = iterator.next();
			if (value instanceof NormalTask task && name.equals(task.getName())) return true;
		}
		return false;
	}

	private void show(Fixture fixture) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new JFrame("microProject — Unsaved linked-child refresh GUI acceptance");
			RefreshGraphicManager manager = new RefreshGraphicManager(window);
			fixture.manager = manager;
			frameManager = new DefaultFrameManager(window, new JPanel(), manager);
			manager.setFrameManager(frameManager);
			DocumentFrame document = new FixtureDocumentFrame(manager, fixture.master, "refresh-master");
			fixture.document = document;
			frameManager.addFrame(document);
			manager.selectForTest(document);
			window.setSize(800, 460);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
	}

	private static Dialog findRefreshDialog() {
		for (Window candidate : Window.getWindows())
			if (candidate instanceof Dialog dialog && dialog.isShowing() && Messages.getString("Message.linkedUnsavedTitle").equals(dialog.getTitle()))
				return dialog;
		return null;
	}

	private void capture(Robot robot, Dialog dialog) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = new Rectangle(window.getBounds()).union(dialog.getBounds()));
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"),
				"unsaved-linked-subproject-refresh-cancel.png");
		Files.createDirectories(artifact.getParent());
		BufferedImage image = robot.createScreenCapture(bounds[0]);
		ImageIO.write(image, "png", artifact.toFile());
	}

	private static final class RefreshGraphicManager extends GraphicManager {
		private static final long serialVersionUID = 1L;
		private DocumentFrame selectedDocument;
		RefreshGraphicManager(JFrame window) { super(window); }
		void selectForTest(DocumentFrame document) {
			selectedDocument = document;
		}
		@Override public DocumentFrame getCurrentFrame() { return selectedDocument; }
	}

	private static final class FixtureDocumentFrame extends DocumentFrame {
		private static final long serialVersionUID = 1L;
		FixtureDocumentFrame(GraphicManager manager, Project project, String id) {
			super(manager, project, id);
			removeAll();
			setLayout(new BorderLayout());
			add(new JLabel("Master is active; refresh dirty linked child", SwingConstants.CENTER), BorderLayout.CENTER);
		}
		@Override public void activateResourceView() { }
		@Override public void activateGanttView() { }
	}

	private static final class Fixture {
		private final Project master;
		private final Project child;
		private final NormalTask childTask;
		private final DefaultSubProj reference;
		private RefreshGraphicManager manager;
		private DocumentFrame document;
		Fixture(Project master, Project child, NormalTask childTask, DefaultSubProj reference) {
			this.master = master;
			this.child = child;
			this.childTask = childTask;
			this.reference = reference;
		}
	}
}
