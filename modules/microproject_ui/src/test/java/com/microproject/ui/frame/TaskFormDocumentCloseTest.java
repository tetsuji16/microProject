/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.job.JobQueue;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.CreateOptions;
import com.microproject.session.SessionFactory;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;

/** Issue #3516: closing a document or quitting asks about input that the Task Form has not confirmed. */
class TaskFormDocumentCloseTest {
	private static final class AskingManager extends GraphicManager {
		boolean discard;
		TaskFormView refused;
		final List<TaskFormView> asked = new ArrayList<>();
		int terminations;
		int informationChoice = 2;
		int informationPrompts;
		AskingManager(JPanel host) { super(host); }
		@Override boolean confirmTaskFormDiscardOnDocumentClose(TaskFormView form) {
			asked.add(form);
			return discard && form != refused;
		}
		@Override int chooseInformationDraft(Component owner) {
			informationPrompts++;
			return informationChoice;
		}
		@Override void finalizeRecoveryForExit() { }
		@Override void terminateProcess() { terminations++; }
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final List<Object> questions = new CopyOnWriteArrayList<>();
		final List<Object> warnings = new CopyOnWriteArrayList<>();
		volatile int answer = Alert.CANCEL_OPTION;
		final Deque<Integer> answers = new ArrayDeque<>();
		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { warnings.add(message); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) {
			questions.add(message);
			return answers.isEmpty() ? answer : answers.removeFirst();
		}
		@Override public boolean okCancel(Object message) { return false; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}

	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private final boolean previousClientSide = Environment.isClientSide();
	private final JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
	private final RecordingAlerts alerts = new RecordingAlerts();
	private Field factoryField;

	/** Quit works on every open document, so the fixture gets a portfolio of its own. */
	@BeforeEach
	void isolatePortfolio() throws Exception {
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Environment.setClientSide(true);
		Alert.setPresenter(alerts);
	}

	@AfterEach
	void restorePortfolio() throws Exception {
		Alert.setPresenter(null);
		Environment.setClientSide(previousClientSide);
		UiDispatch.setDispatcher(null);
		SessionFactory.getInstance().setJobQueue(previousQueue);
		factoryField.set(null, previousFactory);
	}

	@Test
	void refusalKeepsTheDocumentAndTheDraftOnEveryClosingRoute() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				var name = nameField(form);
				name.setText("Draft");
				Map<String, Runnable> routes = new LinkedHashMap<>();
				routes.put("File > Close", () -> manager.closeProject(fx.project));
				routes.put("window close button", () -> manager.closeDocumentWindow(fx.frame));
				routes.put("quit", () -> assertFalse(
					manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null)));
				int asked = 0;
				for (var route : routes.entrySet()) {
					route.getValue().run();
					String message = route.getKey();
					assertEquals(++asked, manager.asked.size(), "one question for " + message);
					assertFalse(ProjectFactory.getInstance().isProjectClosing(fx.project.getUniqueId()), message);
					assertSame(fx.frame, manager.getFrameForProject(fx.project), message);
					assertSame(form, fx.frame.getActiveBottomView(), message);
					assertEquals("Draft", name.getText(), message);
					assertTrue(form.hasDraft(), message);
					assertEquals("Before", fx.task(0).getName(), message);
				}
				assertEquals(List.of(), alerts.questions, "a refused close must not go on to the save prompt");
				assertFalse(fx.undo.canUndo());
			});
			assertEquals(0, manager.terminations);
		}
	}

	@Test
	void acceptanceClosesTheDocumentWithoutTheDraft() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.discard = true;
			HeadlessDocumentFixture.onEdt(() -> {
				nameField(openForm(fx.frame)).setText("Draft");
				manager.closeProject(fx.project);
			});
			awaitClosed(fx);
			assertEquals(1, manager.asked.size());
			assertEquals("Before", fx.task(0).getName(), "a discarded draft must not reach the task");
			assertEquals(List.of(), alerts.questions, "a draft is not a change of the project");
		}
	}

	@Test
	void acceptanceOnQuitEndsTheApplicationAfterOneQuestion() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.discard = true;
			HeadlessDocumentFixture.onEdt(() -> {
				nameField(openForm(fx.frame)).setText("Draft");
				manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null);
			});
			await(() -> manager.terminations == 1, "the accepted quit");
			assertEquals(1, manager.asked.size());
			assertEquals("Before", fx.task(0).getName());
		}
	}

	/** Quit also closes documents that are not in front, so their drafts count as well. */
	@Test
	void quitAsksAboutADraftInAnotherDocument() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Draft");
				var undo = new DataFactoryUndoController();
				Project other = Project.createProject(ResourcePool.createRourcePool("In front", undo), undo);
				other.initialize(false, false);
				var front = manager.addProjectFrame(other);
				assertSame(front, manager.getCurrentFrame());
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(List.of(form), manager.asked);
				assertEquals("Draft", nameField(form).getText());
			});
			assertEquals(0, manager.terminations);
		}
	}

	@Test
	void aRefusalInOneDocumentKeepsTheDraftsOfAllWhenQuitting() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.discard = true;
			var frames = new DocumentFrame[1];
			HeadlessDocumentFixture.onEdt(() -> {
				nameField(openForm(fx.frame)).setText("First draft");
				frames[0] = manager.addProjectFrame(project("Second"));
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var second = frames[0];
				second.activateGanttView();
				second.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				var form = openForm(second);
				nameField(form).setText("Second draft");
				manager.refused = form;
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				var first = (TaskFormView) fx.frame.getActiveBottomView();
				assertEquals(List.of(first, form), manager.asked);
				assertEquals("First draft", nameField(first).getText());
				assertEquals("Second draft", nameField(form).getText());
			});
			assertEquals(0, manager.terminations);
		}
	}

	/** Opening another file of the same name offers to discard the open version, which closes that document. */
	@Test
	void replacingAnOpenDocumentAsksAboutItsDraft() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			alerts.answer = Alert.YES_OPTION;
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				var form = openForm(fx.frame);
				nameField(form).setText("Draft");
				Project refused = project("Plan");
				assertFalse(factory.addProject(refused, false, true));
				assertEquals(List.of(Messages.getString("Message.projectAlreadyExists")), alerts.questions);
				assertEquals(List.of(form), manager.asked);
				assertNull(factory.findFromId(refused.getUniqueId()), "a refusal must not open the other file");
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Draft", nameField(form).getText());
				var newPlan = new CreateOptions();
				newPlan.setName("Plan");
				assertNull(factory.createProject(newPlan), "a new project of that name must not appear either");
				assertEquals(2, manager.asked.size());
				assertSame(fx.frame, manager.getFrameForProject(fx.project));

				manager.discard = true;
				Project replacement = project("Plan");
				assertTrue(factory.addProject(replacement, false, true));
				assertEquals(3, manager.asked.size());
				assertSame(replacement, factory.findFromId(replacement.getUniqueId()));
			});
			await(() -> manager.getFrameForProject(fx.project) == null, "the replaced document to close");
			assertEquals("Before", fx.task(0).getName());
		}
	}

	@Test
	void quitKeepsBothDraftsWhenAnotherDocumentRefuses() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.informationChoice = 1;
			manager.discard = false;
			var frames = new DocumentFrame[1];
			var forms = new TaskFormView[1];
			HeadlessDocumentFixture.onEdt(() -> {
				var second = manager.addProjectFrame(project("Second"));
				frames[0] = second;
				second.activateGanttView();
				second.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				forms[0] = openForm(second);
				nameField(forms[0]).setText("Second draft");
			});
			HeadlessDocumentFixture.onEdt(() -> {
				var form = forms[0];
				manager.setCurrentFrame(fx.frame);
				fx.frame.toggleInformationPane();
				paneInput(fx.frame).setText("Info draft");
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(1, manager.informationPrompts, "one question for the information pane");
				assertEquals(1, manager.asked.size(), "one question for the Task Form");
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Info draft", paneInput(fx.frame).getText());
				assertTrue(fx.frame.hasInformationDraft());
				assertEquals("Before", fx.task(0).getName());
				assertEquals("Second draft", nameField(form).getText());
			});
			assertEquals(0, manager.terminations);
		}
	}

	@Test
	void closingKeepsBothDraftsWhenTheFormRefusesAfterThePaneDiscard() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.informationChoice = 1;
			manager.discard = false;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				fx.frame.toggleInformationPane();
				var input = paneInput(fx.frame);
				input.setText("Info draft");
				manager.closeProject(fx.project);
				assertEquals(1, manager.informationPrompts);
				assertEquals(1, manager.asked.size());
				assertEquals("Info draft", input.getText());
				assertEquals("Form draft", nameField(form).getText());
				assertTrue(fx.frame.hasInformationDraft());
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Before", fx.task(0).getName());
			});
		}
	}

	@Test
	void discardingEveryDraftClosesWithoutApplyingIt() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.informationChoice = 1;
			manager.discard = true;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				fx.frame.toggleInformationPane();
				paneInput(fx.frame).setText("Info draft");
				manager.closeProject(fx.project);
				assertEquals(1, manager.informationPrompts);
				assertEquals(1, manager.asked.size());
			});
			awaitClosed(fx);
			assertEquals("Before", fx.task(0).getName(), "a discarded draft must not reach the task");
		}
	}

	@Test
	void cancellingTheSavePromptDuringReplacementKeepsTheOpenDocument() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			var added = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.task(0).setName("Changed");
				fx.task(0).setDirty(true);
				fx.project.setGroupDirty(true);
				alerts.answers.add(Alert.YES_OPTION);
				alerts.answers.add(Alert.CANCEL_OPTION);
				var replacement = project("Plan");
				added[0] = replacement;
				assertFalse(factory.addProject(replacement, false, true));
				assertEquals(2, alerts.questions.size());
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertNull(factory.findFromId(replacement.getUniqueId()));
				assertTrue(fx.project.needsSaving());
				assertEquals("Changed", fx.task(0).getName());

				alerts.answers.add(Alert.YES_OPTION);
				alerts.answers.add(Alert.CANCEL_OPTION);
				var newPlan = new CreateOptions();
				newPlan.setName("Plan");
				assertNull(factory.createProject(newPlan), "a new project of that name must not appear");
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Changed", fx.task(0).getName());

				alerts.answers.add(Alert.YES_OPTION);
				alerts.answers.add(Alert.CANCEL_OPTION);
				assertFalse(factory.addProject(project("Plan"), true, true));
				assertSame(fx.frame, manager.getFrameForProject(fx.project));

				var other = project("Other");
				assertTrue(factory.addProject(other, false, true), "another file still opens");
				assertSame(other, factory.findFromId(other.getUniqueId()));
			});
			assertNotNull(added[0]);
		}
	}

	@Test
	void lateTaskFormInputDuringReplacementKeepsTheOpenDocumentAndDropsTheDuplicate() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			var added = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				var form = openForm(fx.frame);
				alerts.answer = Alert.YES_OPTION;
				var replacement = project("Plan");
				added[0] = replacement;
				assertTrue(factory.addProject(replacement, false, true));
				nameField(form).setText("Late");
			});
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the reason for keeping the open document");
			await(() -> factory.findFromId(added[0].getUniqueId()) == null, "the duplicate to leave the portfolio");
			await(() -> {
				var size = new int[1];
				try { HeadlessDocumentFixture.onEdt(() -> size[0] = manager.getOpenDocumentFrames().size()); }
				catch (Exception failure) { throw new AssertionError(failure); }
				return size[0] == 1;
			}, "only the original document window remains");
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Late", nameField((TaskFormView) fx.frame.getActiveBottomView()).getText());
				assertEquals("Before", fx.task(0).getName());
				assertTrue(manager.getOpenDocumentFrames().contains(fx.frame));
			});
		}
	}

	@Test
	void lateInformationPaneInputDuringReplacementKeepsTheOpenDocument() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			var added = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				fx.frame.toggleInformationPane();
				alerts.answer = Alert.YES_OPTION;
				var replacement = project("Plan");
				added[0] = replacement;
				assertTrue(factory.addProject(replacement, false, true));
				paneInput(fx.frame).setText("Late info");
			});
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the reason for keeping the open document");
			await(() -> factory.findFromId(added[0].getUniqueId()) == null, "the duplicate to leave the portfolio");
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Late info", paneInput(fx.frame).getText());
				assertTrue(fx.frame.hasInformationDraft());
				assertEquals("Before", fx.task(0).getName());
			});
		}
	}

	@Test
	void lateCellEditDuringReplacementKeepsTheOpenDocument() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			var added = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				alerts.answer = Alert.YES_OPTION;
				var replacement = project("Plan");
				added[0] = replacement;
				assertTrue(factory.addProject(replacement, false, true));
				SpreadSheet sheet = fx.frame.getTopSpreadSheet();
				int row = sheet.taskNodeToViewRow(fx.project.getTaskModel().search(fx.task(0)));
				int column = -1;
				for (int i = 0; i < sheet.getColumnCount(); i++)
					if (sheet.isNameFieldColumn(i)) { column = i; break; }
				assertTrue(row >= 0 && column >= 0 && sheet.editCellAt(row, column));
				var editor = assertInstanceOf(NameCellComponent.class, sheet.getEditorComponent());
				((JTextComponent) editor.getTextComponent()).setText("Late cell");
			});
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the reason for keeping the open document");
			await(() -> factory.findFromId(added[0].getUniqueId()) == null, "the duplicate to leave the portfolio");
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Before", fx.task(0).getName());
				assertTrue(fx.frame.getTopSpreadSheet().isEditing(), "the cell edit remains active");
			});
		}
	}

	private static Project project(String name) {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		project.createScriptedTask().setName("Before");
		project.recalculate();
		return project;
	}

	@Test
	void cancellingTheSavePromptLeavesTheFormOnTheSelectedTask() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.discard = true;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Draft");
				fx.project.setGroupDirty(true);
				manager.closeProject(fx.project);
				assertEquals(1, manager.asked.size());
				assertEquals(1, alerts.questions.size());
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertSame(form, fx.frame.getActiveBottomView());
				assertFalse(form.hasDraft());
				assertEquals("Before", nameField(form).getText(), "the form must not be left empty");
				assertTrue(nameField(form).isEnabled());
			});
		}
	}

	/** The close job runs after the question, so the form can still take input before the document goes. */
	@Test
	void inputTypedWhileTheDocumentIsClosingStopsTheClose() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				manager.closeProject(fx.project);
				nameField(form).setText("Late");
			});
			await(() -> !ProjectFactory.getInstance().isProjectClosing(fx.project.getUniqueId()), "the close job");
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(fx.frame, manager.getFrameForProject(fx.project), "the late input must keep the document open");
				assertEquals("Late", nameField((TaskFormView) fx.frame.getActiveBottomView()).getText());
			});
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the reason for staying open");
			assertEquals(List.of(), manager.asked);
		}
	}

	@Test
	void aFormWithoutADraftClosesWithoutAQuestion() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			HeadlessDocumentFixture.onEdt(() -> {
				var name = nameField(openForm(fx.frame));
				name.setText("Draft");
				name.setText("Before");
				manager.closeProject(fx.project);
			});
			awaitClosed(fx);
			assertEquals(List.of(), manager.asked);
		}
	}

	/** A saved document that the portfolio knows, with its only task selected. */
	private static HeadlessDocumentFixture openDocument() throws Exception {
		var fx = new HeadlessDocumentFixture(AskingManager::new, "Before");
		try {
			SessionFactory.getInstance().setJobQueue(fx.manager.getJobQueue());
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setLocal(true);
				ProjectFactory.getInstance().addProject(fx.project, false, false);
				assertSame(fx.frame, fx.manager.getFrameForProject(fx.project));
			});
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				fx.undo.discardAllEdits();
				fx.project.markSaved();
				assertFalse(fx.project.needsSaving());
			});
			return fx;
		} catch (Exception | Error failure) {
			fx.close();
			throw failure;
		}
	}

	private static void awaitClosed(HeadlessDocumentFixture fx) throws Exception {
		await(() -> fx.manager.getFrameForProject(fx.project) == null
			&& !ProjectFactory.getInstance().isProjectClosing(fx.project.getUniqueId()), "the document to close");
	}

	private static void await(java.util.function.BooleanSupplier condition, String description) throws Exception {
		TestAwait.awaitTrue(() -> {
			var result = new AtomicBoolean();
			try {
				HeadlessDocumentFixture.onEdt(() -> result.set(condition.getAsBoolean()));
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
			return result.get();
		}, Duration.ofSeconds(20), description);
	}

	private static TaskFormView openForm(DocumentFrame frame) {
		frame.activateView(ACTION_TASK_FORM);
		var form = assertInstanceOf(TaskFormView.class, frame.getActiveBottomView());
		assertEquals("Before", nameField(form).getText());
		assertTrue(nameField(form).isEnabled());
		return form;
	}

	private static JTextField nameField(TaskFormView form) {
		return UiComponentWalker.flatten(form).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> "Field.name".equals(field.getName())).findFirst().orElseThrow();
	}

	private static JTextField paneInput(Component root) {
		if (root instanceof JTextField field && "informationPane.name".equals(field.getName())) return field;
		if (root instanceof Container parent) for (Component child : parent.getComponents()) {
			var found = paneInput(child);
			if (found != null) return found;
		}
		return null;
	}
}
