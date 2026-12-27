/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;

import javax.swing.AbstractButton;
import javax.swing.JTextField;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Issue #3516: the real Close commands ask before they drop what was typed into the Task Form. */
class TaskFormDocumentCloseGuiAcceptanceTest {
	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private final boolean previousClientSide = Environment.isClientSide();
	private Field factoryField;

	/** Quit works on every open document, so projects left by other tests must stay out of it. */
	@BeforeEach
	void isolatePortfolio() throws Exception {
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
		Environment.setClientSide(true);
	}

	@AfterEach
	void restorePortfolio() throws Exception {
		Environment.setClientSide(previousClientSide);
		factoryField.set(null, previousFactory);
	}

	@Test
	void fileCloseAndQuitKeepTheDraftOnNoAndFileCloseDropsItOnYes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Task form document", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var form = TaskFormFormatGuiAcceptanceTest.openTaskForm(window, project, task, undo);
			var frame = onEdt(window.manager()::getCurrentFrame);
			var field = typeDraft(window, form);

			clickFileClose(window);
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
			assertDraftStillOpen(window, project, frame, form, field, "File > Close");

			// The close button of the only window quits the application.
			WindowAcceptanceAssertions.clickNativeTitleButton(window.robot(), window.window(), "Close");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
			assertDraftStillOpen(window, project, frame, form, field, "the close button of the last window");

			clickFileClose(window);
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getFrameForProject(project) == null),
				"accepting the question must close the document");
			assertEquals("Selected task", onEdt(task::getName), "a discarded draft must not reach the task");
			assertTrue(onEdt(window.window()::isShowing), "File > Close must not close the window");
		}
	}

	@Test
	void theCloseButtonOfOneOfTwoWindowsAsksForItsOwnDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Task form document", undo);
		NormalTask task = firstTask(project);
		Project other = project("Other document", new DataFactoryUndoController());
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var form = TaskFormFormatGuiAcceptanceTest.openTaskForm(window, project, task, undo);
			var manager = window.manager();
			var frame = onEdt(manager::getCurrentFrame);
			var field = typeDraft(window, form);
			DocumentFrame second = onEdt(() -> manager.addProjectFrame(other));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == second
				&& second.getActiveTopView() != null), "the second document did not open");
			window.activate();
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame),
				"the first window did not become active again");

			WindowAcceptanceAssertions.clickNativeTitleButton(window.robot(), window.window(), "Close");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
			assertDraftStillOpen(window, project, frame, form, field, "the close button of one of two windows");
			assertSame(second, onEdt(() -> manager.getFrameForProject(other)));

			WindowAcceptanceAssertions.clickNativeTitleButton(window.robot(), window.window(), "Close");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getFrameForProject(project) == null),
				"accepting the question must close the document");
			assertSame(second, onEdt(() -> manager.getFrameForProject(other)), "the other document must stay open");
			assertEquals("Selected task", onEdt(task::getName), "a discarded draft must not reach the task");
		}
	}

	private static Project project(String name, DataFactoryUndoController undo) {
		var pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName("Selected task");
		project.recalculate();
		ProjectFactory.getInstance().addProject(project, false, false);
		project.markSaved();
		return project;
	}

	private static NormalTask firstTask(Project project) {
		return (NormalTask) project.getTaskOutlineIterator().next();
	}

	private static JTextField typeDraft(GuiProjectWindow window, TaskFormView form) throws Exception {
		var field = (JTextField) onEdt(() -> TaskFormFormatGuiAcceptanceTest.findField(form, "Field.name"));
		assertEquals("Selected task", onEdt(field::getText));
		click(window.robot(), screenBounds(field));
		window.robot().keyPress(KeyEvent.VK_CONTROL);
		window.robot().keyPress(KeyEvent.VK_A);
		window.robot().keyRelease(KeyEvent.VK_A);
		window.robot().keyRelease(KeyEvent.VK_CONTROL);
		window.robot().keyPress(KeyEvent.VK_X);
		window.robot().keyRelease(KeyEvent.VK_X);
		window.robot().waitForIdle();
		assertEquals("x", onEdt(field::getText));
		return field;
	}

	private static void clickFileClose(GuiProjectWindow window) throws Exception {
		AbstractButton file = onEdt(() -> UiComponentWalker.flatten(window.window().getRibbonPanel()).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing() && ("File".equals(button.getText()) || "ファイル".equals(button.getText())))
			.findFirst().orElseThrow());
		click(window.robot(), screenBounds(file));
		GuiAcceptanceSupport.await(() -> onEdt(() -> closeCommand(window) != null), "the File menu did not show Close");
		click(window.robot(), screenBounds(onEdt(() -> closeCommand(window))));
	}

	private static AbstractButton closeCommand(GuiProjectWindow window) {
		return UiComponentWalker.flatten(window.window()).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing() && "officeBackstageNav-close".equals(button.getName()))
			.findFirst().orElse(null);
	}

	private static void assertDraftStillOpen(GuiProjectWindow window, Project project, DocumentFrame frame,
			TaskFormView form, JTextField field, String route) throws Exception {
		assertSame(frame, onEdt(() -> window.manager().getFrameForProject(project)), "No must keep the document: " + route);
		assertTrue(onEdt(window.window()::isShowing), "No must keep the window: " + route);
		GuiAcceptanceSupport.await(() -> onEdt(form::isShowing), "No must keep the form visible: " + route);
		assertSame(form, onEdt(frame::getActiveBottomView), "No must keep the lower pane: " + route);
		assertEquals("x", onEdt(field::getText), "No must keep the draft: " + route);
	}
}
