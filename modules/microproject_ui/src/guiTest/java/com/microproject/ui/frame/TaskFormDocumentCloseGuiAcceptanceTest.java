/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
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
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** The real Close commands ask before they drop what was typed into the Task Form (#3516) or the information pane (#3524). */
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

	/** Issue #3524: "Discard" for the pane, then "No" for the form, keeps both inputs. */
	@Test
	void refusingTheFormQuestionAlsoKeepsThePaneInput() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Pane and form document", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var form = TaskFormFormatGuiAcceptanceTest.openTaskForm(window, project, task, undo);
			var frame = onEdt(window.manager()::getCurrentFrame);
			var field = typeDraft(window, form);
			JTextField pane = openPane(window, frame);
			typeOver(window, pane);

			clickFileClose(window);
			answerPane(window, "discard");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
			assertDraftStillOpen(window, project, frame, form, field, "File > Close");
			assertEquals("x", onEdt(pane::getText), "No must keep the input of the information pane");
			assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "one close asks about the pane once");

			clickFileClose(window);
			answerPane(window, "discard");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getFrameForProject(project) == null),
				"accepting both questions must close the document");
			assertEquals("Selected task", onEdt(task::getName), "discarded input must not reach the task");
		}
	}

	/** The refused question belongs to another window than the one with the pane. */
	@Test
	void refusingToQuitForAnotherDocumentKeepsThePaneInputWithoutAskingAgain() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Pane document", undo);
		NormalTask task = firstTask(project);
		Project other = project("Form document", new DataFactoryUndoController());
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			var manager = window.manager();
			var frame = onEdt(manager::getCurrentFrame);
			DocumentFrame second = onEdt(() -> manager.addProjectFrame(other));
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == second
				&& second.getTopSpreadSheet() != null && second.getTopSpreadSheet().getRowCount() > 0),
				"the second document did not open");
			JTextField field = onEdt(() -> {
				second.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				second.activateView(MenuActionConstants.ACTION_TASK_FORM);
				var name = (JTextField) TaskFormFormatGuiAcceptanceTest.findField(
					(TaskFormView) second.getActiveBottomView(), "Field.name");
				name.setText("Form draft");
				return name;
			});
			window.activate();
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame),
				"the first window did not become active again");
			onEdt(() -> {
				frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				return null;
			});
			JTextField pane = openPane(window, frame);
			typeOver(window, pane);

			javax.swing.SwingUtilities.invokeLater(() ->
				manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
			answerPane(window, "discard");
			TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), "refused quit");
			window.robot().delay(1000); // the desktop can still hand on the focus after the question closed
			assertSame(frame, onEdt(manager::getCurrentFrame), "the refused quit must not switch the document");
			assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "the refused quit must not ask about the pane again");
			assertSame(frame, onEdt(() -> manager.getFrameForProject(project)));
			assertSame(second, onEdt(() -> manager.getFrameForProject(other)));
			assertEquals("x", onEdt(pane::getText), "No in another document must keep the input of the information pane");
			assertEquals("Form draft", onEdt(field::getText));
			assertEquals("Selected task", onEdt(task::getName));
		}
	}

	/** Issue #3552: between the questions of one quit, the desktop passes the focus from window to window. */
	@Test
	void quittingWithThreeDocumentsAsksAboutThePaneOnce() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = project("Pane document", undo);
		NormalTask task = firstTask(project);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			var manager = window.manager();
			var frame = onEdt(manager::getCurrentFrame);
			var forms = new java.util.ArrayList<JTextField>();
			for (String name : new String[] { "Second document", "Third document" }) {
				Project other = project(name, new DataFactoryUndoController());
				DocumentFrame opened = onEdt(() -> manager.addProjectFrame(other));
				GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == opened
					&& opened.getTopSpreadSheet() != null && opened.getTopSpreadSheet().getRowCount() > 0),
					name + " did not open");
				forms.add(onEdt(() -> {
					opened.getTopSpreadSheet().setRowSelectionInterval(0, 0);
					opened.activateView(MenuActionConstants.ACTION_TASK_FORM);
					var field = (JTextField) TaskFormFormatGuiAcceptanceTest.findField(
						(TaskFormView) opened.getActiveBottomView(), "Field.name");
					field.setText(name);
					return field;
				}));
			}
			onEdt(() -> {
				manager.setCurrentFrame(frame);
				window.window().toFront();
				return null;
			});
			window.activate();
			GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == frame),
				"the first window did not become active again");
			onEdt(() -> {
				frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				return null;
			});
			JTextField pane = openPane(window, frame);
			typeOver(window, pane);

			long start = System.nanoTime();
			java.awt.event.AWTEventListener observer = event -> LOG.add(""
				+ (System.nanoTime() - start) / 1_000_000 + " ms " + event.paramString().replaceAll(",.*", "") + " on " + title(event.getSource()));
			java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(observer, java.awt.AWTEvent.WINDOW_FOCUS_EVENT_MASK);
			try {
				javax.swing.SwingUtilities.invokeLater(() ->
					manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				answerPane(window, "discard");
				LOG.add("pane answered");
				TaskFormFormatGuiAcceptanceTest.answerDiscard(window, true);
				LOG.add("second document answered");
				window.robot().delay(1000);
				boolean askedByItself = onEdt(() -> dialog(InformationPane.text("title")) != null);
				LOG.add("pane question back by itself: " + askedByItself);
				Window second = onEdt(() -> javax.swing.SwingUtilities.getWindowAncestor(forms.get(0)));
				javax.swing.SwingUtilities.invokeLater(() -> {
					second.toFront();
					second.requestFocus();
				});
				window.robot().delay(1000);
				assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "a later question must not bring the pane question back");
				TaskFormFormatGuiAcceptanceTest.answerDiscard(window, false);
				LOG.add("third document answered");
				GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), "refused quit");
				window.robot().delay(1000); // the desktop can still hand on the focus after the question closed
			} finally {
				java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(observer);
			}
			assertNull(onEdt(() -> dialog(InformationPane.text("title"))), "the refused quit must not ask about the pane again");
			assertSame(frame, onEdt(manager::getCurrentFrame), "the refused quit must not switch the document");
			assertEquals("x", onEdt(pane::getText), "No must keep the input of the information pane");
			assertEquals("Second document", onEdt(forms.get(0)::getText));
			assertEquals("Third document", onEdt(forms.get(1)::getText));
			assertEquals("Selected task", onEdt(task::getName));
			fail("[OBSERVE-3552] " + String.join(" | ", LOG));
		}
	}

	private static final java.util.List<String> LOG = new java.util.concurrent.CopyOnWriteArrayList<>();

	private static String title(Object window) {
		return window instanceof java.awt.Dialog dialog ? "dialog " + dialog.getTitle()
			: window instanceof java.awt.Frame owner ? "frame " + owner.getTitle() : String.valueOf(window);
	}

	private static JTextField openPane(GuiProjectWindow window, DocumentFrame frame) throws Exception {
		click(window.robot(), screenBounds(onEdt(() -> named(frame, "informationPane.toggle"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(frame, "informationPane.name") instanceof JTextField name
			&& name.isShowing() && "Selected task".equals(name.getText())), "the information pane did not show the task");
		return (JTextField) onEdt(() -> named(frame, "informationPane.name"));
	}

	private static void answerPane(GuiProjectWindow window, String key) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> dialog(InformationPane.text("title")) != null),
			"the close must ask about the information pane");
		JDialog question = onEdt(() -> dialog(InformationPane.text("title")));
		click(window.robot(), screenBounds(GuiAcceptanceSupport.findShowingButtonByText(question, InformationPane.text(key))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !question.isShowing()), "the question about the pane did not close");
	}

	private static JDialog dialog(String title) {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())) return dialog;
		return null;
	}

	private static Component named(DocumentFrame frame, String name) {
		return UiComponentWalker.flatten(frame).stream().filter(c -> name.equals(c.getName())).findFirst().orElse(null);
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
		typeOver(window, field);
		return field;
	}

	private static void typeOver(GuiProjectWindow window, JTextField field) throws Exception {
		click(window.robot(), screenBounds(field));
		window.robot().keyPress(KeyEvent.VK_CONTROL);
		window.robot().keyPress(KeyEvent.VK_A);
		window.robot().keyRelease(KeyEvent.VK_A);
		window.robot().keyRelease(KeyEvent.VK_CONTROL);
		window.robot().keyPress(KeyEvent.VK_X);
		window.robot().keyRelease(KeyEvent.VK_X);
		window.robot().waitForIdle();
		assertEquals("x", onEdt(field::getText));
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
