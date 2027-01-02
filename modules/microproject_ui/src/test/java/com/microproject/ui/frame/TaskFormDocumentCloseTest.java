/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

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
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;

/** Closing a document or quitting asks about input that the Task Form (#3516) or the information pane (#3524) holds. */
class TaskFormDocumentCloseTest {
	private static final int PANE_APPLY = 0;
	private static final int PANE_DISCARD = 1;
	private static final int PANE_CANCEL = 2;

	private static final class AskingManager extends GraphicManager {
		boolean discard;
		TaskFormView refused;
		final List<TaskFormView> asked = new ArrayList<>();
		int paneChoice = PANE_CANCEL;
		int paneAsked;
		int terminations;
		/** What the desktop does while the question about a form is open. */
		Consumer<TaskFormView> whileAsking = form -> { };
		AskingManager(JPanel host) { super(host); }
		@Override boolean confirmTaskFormDiscardOnDocumentClose(TaskFormView form) {
			asked.add(form);
			whileAsking.accept(form);
			return discard && form != refused;
		}
		@Override int chooseInformationDraft(Component owner) {
			paneAsked++;
			return paneChoice;
		}
		@Override void finalizeRecoveryForExit() { }
		@Override void terminateProcess() { terminations++; }
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final List<Object> questions = new CopyOnWriteArrayList<>();
		final List<Object> warnings = new CopyOnWriteArrayList<>();
		volatile int answer = Alert.CANCEL_OPTION;
		/** Answers for the next questions; after them {@link #answer} counts again. */
		final Deque<Integer> nextAnswers = new ArrayDeque<>();
		/** What the desktop does while a question is open. */
		volatile Runnable whileAsking = () -> { };
		@Override public void warn(Object message, Object parent) {
			warnings.add(message);
			whileAsking.run();
		}
		@Override public void error(Object message, Object parent) { warnings.add(message); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) {
			questions.add(message);
			whileAsking.run();
			return nextAnswers.isEmpty() ? answer : nextAnswers.removeFirst();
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
				int asked = 0;
				for (var route : refusedClosingRoutes(fx).entrySet()) {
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

	private static Map<String, Runnable> refusedClosingRoutes(HeadlessDocumentFixture fx) {
		Map<String, Runnable> routes = new LinkedHashMap<>();
		routes.put("File > Close", () -> fx.manager.closeProject(fx.project));
		routes.put("window close button", () -> fx.manager.closeDocumentWindow(fx.frame));
		routes.put("quit", () -> assertFalse(
			fx.manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null)));
		return routes;
	}

	/** Issue #3524: "Discard" takes effect only when no later answer keeps the document open. */
	@Test
	void discardingThePaneInputWaitsForTheAnswerAboutTheFormOnEveryClosingRoute() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.paneChoice = PANE_DISCARD;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				int asked = 0;
				for (var route : refusedClosingRoutes(fx).entrySet()) {
					route.getValue().run();
					String message = route.getKey();
					assertEquals(++asked, manager.paneAsked, "one question about the pane for " + message);
					assertEquals(asked, manager.asked.size(), "one question about the form for " + message);
					assertSame(fx.frame, manager.getFrameForProject(fx.project), message);
					assertEquals("Pane draft", pane.getText(), message);
					assertTrue(fx.frame.hasInformationDraft(), message);
					assertEquals("Form draft", nameField(form).getText(), message);
					assertEquals("Before", fx.task(0).getName(), message);
				}
				assertEquals(List.of(), alerts.questions, "a refused close must not go on to the save prompt");
				assertFalse(fx.undo.canUndo());

				manager.discard = true;
				manager.closeProject(fx.project);
				assertEquals(asked + 1, manager.paneAsked);
				assertEquals(asked + 1, manager.asked.size());
			});
			awaitClosed(fx);
			assertEquals("Before", fx.task(0).getName(), "discarded input must not reach the task");
		}
	}

	@Test
	void discardingThePaneInputWaitsForTheAnswerAboutAnotherDocumentWhenQuitting() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var frames = new DocumentFrame[1];
			HeadlessDocumentFixture.onEdt(() -> frames[0] = manager.addProjectFrame(project("Second")));
			HeadlessDocumentFixture.onEdt(() -> {
				var second = frames[0];
				second.activateGanttView();
				second.getTopSpreadSheet().setRowSelectionInterval(0, 0);
				var form = openForm(second);
				nameField(form).setText("Form draft");
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.paneChoice = PANE_DISCARD;
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(1, manager.paneAsked);
				assertEquals(List.of(form), manager.asked);
				assertEquals("Pane draft", pane.getText());
				assertTrue(fx.frame.hasInformationDraft());
				assertEquals("Form draft", nameField(form).getText());

				manager.discard = true;
				manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null);
				assertEquals(2, manager.paneAsked);
				assertEquals(2, manager.asked.size());
			});
			await(() -> manager.terminations == 1, "the accepted quit");
			assertEquals("Before", fx.task(0).getName());
		}
	}

	/**
	 * Issue #3552: a closed question gives the focus back to the window that asked it, and that reaches the
	 * application while the next question is open.
	 */
	@Test
	void aWindowThatComesToTheFrontDuringAQuitQuestionDoesNotAskAboutThePaneAgain() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			var third = openDocumentWithFormDraft(manager, "Third");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				var secondForm = (TaskFormView) second.getActiveBottomView();
				var thirdForm = (TaskFormView) third.getActiveBottomView();
				manager.paneChoice = PANE_DISCARD;
				manager.discard = true;
				manager.refused = thirdForm;
				manager.whileAsking = form -> {
					if (form == thirdForm) manager.activateDocumentWindow(second);
				};
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(1, manager.paneAsked, "one quit asks about the pane once");
				assertEquals(List.of(secondForm, thirdForm), manager.asked);
				assertEquals("Pane draft", pane.getText());
				assertTrue(fx.frame.hasInformationDraft());
				assertEquals("Form draft", nameField(secondForm).getText());
				assertEquals("Form draft", nameField(thirdForm).getText());
				assertSame(fx.frame, manager.getCurrentFrame());

				manager.activateDocumentWindow(third);
				assertEquals(1, manager.paneAsked, "the focus that the refused question gives back is no new request");
				assertEquals("Pane draft", pane.getText());
				assertSame(fx.frame, manager.getCurrentFrame());

				manager.activateDocumentWindow(second);
				assertEquals(2, manager.paneAsked, "choosing another window asks as usual");
				assertSame(second, manager.getCurrentFrame());
				assertFalse(fx.frame.hasInformationDraft());
				assertEquals("Form draft", nameField(secondForm).getText());
			});
			assertEquals(0, manager.terminations);
			assertEquals("Before", fx.task(0).getName());
		}
	}

	@Test
	void aWindowThatComesToTheFrontDuringAnAcceptedQuitDoesNotStopIt() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				openPane(fx.frame).setText("Pane draft");
				manager.paneChoice = PANE_DISCARD;
				manager.discard = true;
				manager.whileAsking = form -> manager.activateDocumentWindow(second);
				manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null);
				manager.activateDocumentWindow(second);
				assertEquals(1, manager.paneAsked);
				assertEquals(1, manager.asked.size());
			});
			await(() -> manager.terminations == 1, "the accepted quit");
			assertEquals("Before", fx.task(0).getName());
		}
	}

	private enum ClosingRoute { WINDOW, REPLACEMENT }

	/** The same for the questions of one document: they say nothing about the pane of the document in front. */
	@ParameterizedTest
	@EnumSource(ClosingRoute.class)
	void aWindowThatComesToTheFrontWhileItsDocumentIsClosingDoesNotAskAboutAnotherPane(ClosingRoute route) throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			alerts.answer = Alert.YES_OPTION;
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				var form = (TaskFormView) second.getActiveBottomView();
				manager.paneChoice = PANE_DISCARD;
				manager.whileAsking = asked -> manager.activateDocumentWindow(second);
				if (route == ClosingRoute.WINDOW) manager.closeDocumentWindow(second);
				else assertFalse(ProjectFactory.getInstance().addProject(project("Second"), false, true));
				manager.activateDocumentWindow(second); // the refused question gives the focus back
				assertEquals(List.of(form), manager.asked);
				assertEquals(0, manager.paneAsked);
				assertEquals("Pane draft", pane.getText());
				assertEquals("Form draft", nameField(form).getText());
				assertSame(fx.frame, manager.getCurrentFrame());
				assertSame(second, manager.getFrameForProject(second.getProject()));
			});
		}
	}

	/** The question about the closing document gives the focus back to its window, also when a save prompt follows. */
	@Test
	void agreeingToCloseADocumentBehindDoesNotAskAboutThePaneOfTheDocumentInFront() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.paneChoice = PANE_DISCARD;
				manager.discard = true;
				second.getProject().setGroupDirty(true);
				alerts.whileAsking = () -> manager.activateDocumentWindow(second);
				manager.closeDocumentWindow(second);
				assertEquals(1, alerts.questions.size(), "the save prompt, which is cancelled");
				assertEquals(0, manager.paneAsked);
				assertEquals("Pane draft", pane.getText());
				assertSame(fx.frame, manager.getCurrentFrame());
				assertSame(second, manager.getFrameForProject(second.getProject()));
			});
		}
	}

	/** Issue #3579: the save prompt gives the focus back as well, after the question about the form already did. */
	@ParameterizedTest
	@ValueSource(ints = { Alert.CANCEL_OPTION, Alert.NO_OPTION })
	void theSavePromptOfADocumentBehindDoesNotAskAboutThePaneOfTheDocumentInFront(int answer) throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.paneChoice = PANE_CANCEL;
				manager.discard = true;
				second.getProject().setGroupDirty(true);
				alerts.whileAsking = () -> manager.activateDocumentWindow(second);
				alerts.answer = answer;
				manager.closeDocumentWindow(second);
				assertEquals(1, alerts.questions.size(), "the save prompt");
				manager.activateDocumentWindow(second);
				assertEquals(0, manager.paneAsked, "the desktop gave the focus back, the user did not choose the window");
				assertEquals("Pane draft", pane.getText());
				assertSame(fx.frame, manager.getCurrentFrame());
				if (answer == Alert.NO_OPTION) return; // the document goes away

				manager.activateDocumentWindow(second);
				assertEquals(1, manager.paneAsked, "the user chooses the window");
				assertEquals("Pane draft", pane.getText());
			});
		}
	}

	/** Issue #3603: a warning after the answer gives the focus back too. */
	@ParameterizedTest
	@ValueSource(strings = { "open.mpo", "table.xlsx" })
	void aWarningAfterTheSavePromptOfADocumentBehindDoesNotAskAboutThePaneOfTheDocumentInFront(String target,
			@TempDir Path directory) throws Exception {
		UiServices.FileChooserProvider previousChooser = UiServices.getFileChooserProvider();
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			String destination = directory.resolve(target).toString();
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
					manager.activateDocumentWindow(second);
					return destination;
				}
				@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
					return List.of();
				}
			});
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setFileName(directory.resolve("open.mpo").toString());
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.discard = true;
				second.getProject().setGroupDirty(true);
				alerts.whileAsking = () -> manager.activateDocumentWindow(second);
				alerts.answer = Alert.YES_OPTION;
				manager.closeDocumentWindow(second);
				assertEquals(1, alerts.questions.size(), "the save prompt");
				assertEquals(1, alerts.warnings.size(), "the refused target");
				manager.activateDocumentWindow(second); // the warning gives the focus back
				assertEquals(0, manager.paneAsked, "the user did not choose the window");
				assertEquals("Pane draft", pane.getText());
				assertSame(second, manager.getFrameForProject(second.getProject()));

				manager.activateDocumentWindow(second);
				assertEquals(1, manager.paneAsked, "the user chooses the window");
			});
		} finally {
			UiServices.setFileChooserProvider(previousChooser);
		}
	}

	/** A native chooser reports the window that it gives the focus back to only while the close still runs. */
	@Test
	void commandsFollowTheWindowThatACancelledSaveChooserGivesTheFocusTo() throws Exception {
		UiServices.FileChooserProvider previousChooser = UiServices.getFileChooserProvider();
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var frames = new DocumentFrame[1];
			HeadlessDocumentFixture.onEdt(() -> frames[0] = manager.addProjectFrame(project("Second")));
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
					manager.activateDocumentWindow(fx.frame);
					return null;
				}
				@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
					return List.of();
				}
			});
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(frames[0]);
				frames[0].getProject().setGroupDirty(true);
				alerts.answer = Alert.YES_OPTION;
				manager.closeDocumentWindow(frames[0]);
				assertEquals(1, alerts.questions.size());
				assertSame(fx.frame, manager.getCurrentFrame());
				assertSame(frames[0], manager.getFrameForProject(frames[0].getProject()));
			});
		} finally {
			UiServices.setFileChooserProvider(previousChooser);
		}
	}

	@Test
	void cancellingTheSavePromptOfAReplacedDocumentBehindDoesNotAskAboutThePaneOfTheDocumentInFront() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var second = openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.discard = true;
				second.getProject().setGroupDirty(true);
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				alerts.whileAsking = () -> manager.activateDocumentWindow(second);
				assertFalse(ProjectFactory.getInstance().addProject(project("Second"), false, true));
				assertEquals(2, alerts.questions.size(), "the replacement and the unsaved changes");
				int asked = manager.paneAsked;
				manager.activateDocumentWindow(second);
				assertEquals(asked, manager.paneAsked, "the save prompt closed, the user did not choose the window");
				assertEquals("Pane draft", pane.getText());
			});
		}
	}

	/** Issue #3573: the row of the form can go away under the question, and the form must not ask a second one over it. */
	@Test
	void theFormDoesNotAskAgainWhenItsRowGoesAwayDuringAClosingQuestion() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				manager.whileAsking = asked -> {
					fx.frame.getTopSpreadSheet().clearSelection();
					fx.frame.refreshTaskFormSelection();
				};
				int asked = 0;
				for (var route : refusedClosingRoutes(fx).entrySet()) {
					route.getValue().run();
					assertEquals(++asked, manager.asked.size(), route.getKey());
					assertEquals("Form draft", nameField(form).getText(), route.getKey());
					assertTrue(form.hasDraft(), route.getKey());
				}
				// Afterwards another selection asks as before; without a desktop the question itself cannot open.
				assertThrows(java.awt.HeadlessException.class, fx.frame::refreshTaskFormSelection);
				assertEquals("Form draft", nameField(form).getText());
			});
		}
	}

	/** The selected row can also go away under the question, so the pane has to settle its draft. */
	@Test
	void thePaneDoesNotSettleItsDraftDuringAQuitQuestion() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.paneChoice = PANE_DISCARD;
				manager.whileAsking = form -> assertFalse(fx.frame.finishInformationEdit());
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(1, manager.paneAsked);
				assertEquals("Pane draft", pane.getText());
			});
		}
	}

	/** A file that finishes loading during the question is registered without taking the place in front. */
	@Test
	void aDocumentThatFinishesLoadingDuringAQuitQuestionDoesNotAskAboutThePaneAgain() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			openDocumentWithFormDraft(manager, "Second");
			HeadlessDocumentFixture.onEdt(() -> {
				manager.setCurrentFrame(fx.frame);
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				manager.paneChoice = PANE_DISCARD;
				Project late = project("Late");
				manager.whileAsking = form -> manager.addProjectFrame(late);
				assertFalse(manager.performExit(ApplicationQuitCoordinator.QuitMode.WINDOW_CLOSE, null));
				assertEquals(1, manager.paneAsked);
				assertEquals("Pane draft", pane.getText());
				assertSame(fx.frame, manager.getCurrentFrame());
				assertNotNull(manager.getFrameForProject(late));
			});
		}
	}

	/** A document of the portfolio in a window of its own; its Task Form holds "Form draft". */
	private static DocumentFrame openDocumentWithFormDraft(AskingManager manager, String name) throws Exception {
		var frame = new DocumentFrame[1];
		HeadlessDocumentFixture.onEdt(() -> {
			Project project = project(name);
			ProjectFactory.getInstance().addProject(project, false, false);
			frame[0] = manager.getFrameForProject(project);
			project.markSaved();
		});
		HeadlessDocumentFixture.onEdt(() -> {
			frame[0].activateGanttView();
			frame[0].getTopSpreadSheet().setRowSelectionInterval(0, 0);
			nameField(openForm(frame[0])).setText("Form draft");
		});
		return frame[0];
	}

	/** A document that another one of its name would replace closes too, so the same questions protect it. */
	@Test
	void discardingThePaneInputWaitsForTheAnswerAboutTheFormWhenAnotherDocumentReplacesIt() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.paneChoice = PANE_DISCARD;
			alerts.answer = Alert.YES_OPTION;
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				var pane = openPane(fx.frame);
				pane.setText("Pane draft");
				assertFalse(ProjectFactory.getInstance().addProject(project("Plan"), false, true));
				assertEquals(1, manager.paneAsked);
				assertEquals(List.of(form), manager.asked);
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Pane draft", pane.getText());
				assertEquals("Form draft", nameField(form).getText());
			});
		}
	}

	/** "Apply" is no part of the close: it writes at once, and Undo takes it back. */
	@Test
	void applyingThePaneInputStaysWhenTheFormKeepsTheDocumentOpen() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			manager.paneChoice = PANE_APPLY;
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Form draft");
				openPane(fx.frame).setText("Pane draft");
				manager.closeProject(fx.project);
				assertEquals(1, manager.asked.size());
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Pane draft", fx.task(0).getName());
				assertFalse(fx.frame.hasInformationDraft());
				assertTrue(fx.undo.canUndo());
			});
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
			HeadlessDocumentFixture.onEdt(() -> {
				assertNull(manager.getCurrentFrame());
				GanttCommandLifetimeTest.assertZoomUnavailable(manager);
				assertNull(manager.getActiveGanttView());
				assertNull(new RibbonDropDownLists(manager).currentValue(GraphicManager.RIBBON_TIMESCALE_ID));
			});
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
	void replacingALinkedChildConfirmsItsOpenTaskSheetCellInTheMaster() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			Project child = project("Linked plan");
			var task = child.getTaskList().getFirst();
			linkWithoutOwnWindow(fx, child);
			fx.select((com.microproject.model.task.NormalTask) task);
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = fx.frame.getTopSpreadSheet();
				int row = sheet.getSelectedRow(), column = -1;
				for (int i = 0; i < sheet.getColumnCount(); i++) if (sheet.isNameFieldColumn(i)) { column=i; break; }
				assertTrue(row >= 0 && column >= 0);
				assertSame(task, sheet.getNodeAtViewRow(row).getImpl());
				assertTrue(sheet.editCellAt(row,column), "actual linked task cell must support input");
				var input = UiComponentWalker.flatten(sheet.getEditorComponent()).stream()
					.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast).findFirst().orElseThrow();
				input.setText("Child typed");
				assertTrue(sheet.isEditing());
				assertSame(child, task.getOwningProject());
				assertNull(manager.getFrameForProject(child), "the linked child has no window");
				Project declined = project("Linked plan");
				alerts.answer = Alert.NO_OPTION;
				assertFalse(factory.addProject(declined, false, true), "No to replacement keeps the input exactly as typed");
				assertEquals(List.of(Messages.getString("Message.projectAlreadyExists")), alerts.questions);
				assertNull(factory.findFromId(declined.getUniqueId()));
				assertSame(child, factory.findFromId(child.getUniqueId()));
				assertTrue(sheet.isEditing());
				assertEquals("Child typed",input.getText());
				assertEquals("Before",task.getName());
				assertFalse(child.needsSaving());
				alerts.questions.clear();
				Project replacement = project("Linked plan");
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				assertFalse(factory.addProject(replacement, false, true),
					"confirm the cell before the save question; Cancel keeps the child");
				assertEquals(2, alerts.questions.size());
				assertEquals(Messages.getString("Message.projectAlreadyExists"), alerts.questions.getFirst());
				assertSame(child, factory.findFromId(child.getUniqueId()));
				assertNull(factory.findFromId(replacement.getUniqueId()));
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertFalse(sheet.isEditing());
				assertEquals("Child typed", task.getName());
				assertTrue(child.needsSaving());
				assertFalse(factory.hasPendingClose(child));
				var bytes = new java.io.ByteArrayOutputStream();
				var mpo = new com.microproject.exchange.MpoFileImporter();
				assertTrue(mpo.saveProject(child, bytes));
				Project reloaded = mpo.loadProject(new java.io.ByteArrayInputStream(bytes.toByteArray()));
				assertEquals("Child typed", reloaded.findByUniqueId(task.getUniqueId()).getName());
				assertSame(child, factory.findFromId(child.getUniqueId()));
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
			});
		}
	}

	@Test
	void aLinkedChildReplacementDoesNotAskAboutOrDropAnUnrelatedMasterDraft() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			Project child = project("Linked plan");
			linkWithoutOwnWindow(fx, child);
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				var form = openForm(fx.frame);
				nameField(form).setText("Master draft");
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				child.setGroupDirty(true); // cancel the actual child save, not a master draft question
				assertFalse(factory.addProject(project("Linked plan"), false, true));
				assertEquals(2, alerts.questions.size());
				assertTrue(manager.asked.isEmpty());
				assertSame(child, factory.findFromId(child.getUniqueId()));
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertTrue(form.hasDraft());
				assertEquals("Master draft", nameField(form).getText());
				assertEquals("Before", fx.task(0).getName());
			});
		}
	}

	@Test
	void linkedChildReplacementKeepsTheMasterCellEditorWhenItBelongsToTheMaster() throws Exception {
		try (var fx = openDocument()) {
			Project child = project("Linked plan");
			linkWithoutOwnWindow(fx,child);
			fx.select(fx.task(0));
			HeadlessDocumentFixture.onEdt(() -> {
				var input = editNameCell(fx.frame);
				input.setText("Master pending");
				child.setGroupDirty(true);
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				assertFalse(ProjectFactory.getInstance().addProject(project("Linked plan"), false, true));
				assertEquals(2,alerts.questions.size());
				assertTrue(fx.frame.getTopSpreadSheet().isEditing());
				assertEquals("Master pending",input.getText());
				assertEquals("Before",fx.task(0).getName());
				assertSame(fx.frame,fx.manager.getFrameForProject(fx.project));
			});
		}
	}

	@Test
	void inputTypedInTheMasterAfterAgreeingToTheLinkedChildReplacementKeepsBothOwners() throws Exception {
		lateLinkedCellEdit(false);
	}

	@Test
	void aCommittedChildCellAfterReplacementConsentCannotBeLostByTheQueuedClose() throws Exception {
		lateLinkedCellEdit(true);
	}

	private void lateLinkedCellEdit(boolean commit) throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			Project child = project("Linked plan");
			var task = (com.microproject.model.task.NormalTask) child.getTaskList().getFirst();
			linkWithoutOwnWindow(fx,child);
			fx.select(task);
			var replacement = project("Linked plan");
			var input = new JTextComponent[1];
			HeadlessDocumentFixture.onEdt(() -> {
				alerts.answer = Alert.YES_OPTION;
				assertTrue(factory.addProject(replacement, false, true));
				var sheet = fx.frame.getTopSpreadSheet();
				int row=sheet.getSelectedRow(), column=-1;
				for (int i=0;i<sheet.getColumnCount();i++) if (sheet.isNameFieldColumn(i)) { column=i; break; }
				assertTrue(row >= 0 && column >= 0);
				assertSame(task,sheet.getNodeAtViewRow(row).getImpl());
				assertTrue(sheet.editCellAt(row,column));
				input[0] = UiComponentWalker.flatten(sheet.getEditorComponent()).stream()
					.filter(JTextComponent.class::isInstance).map(JTextComponent.class::cast).findFirst().orElseThrow();
				input[0].setText("Late child input");
				if (commit) {
					long before = child.getMutationState().revision();
					assertTrue(sheet.getCellEditor().stopCellEditing());
					assertEquals("Late child input", task.getName());
					assertTrue(child.needsSaving());
					assertEquals(before+1, child.getMutationState().revision());
				}
			});
			await(() -> !manager.getJobQueue().hasExecutingJobs(), "the linked child close job");
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the late child input to prevent closing");
			HeadlessDocumentFixture.onEdt(() -> {
				assertSame(child,factory.findFromId(child.getUniqueId()));
				assertSame(replacement,factory.findFromId(replacement.getUniqueId()));
				assertSame(fx.frame,manager.getFrameForProject(fx.project));
				assertNull(manager.getFrameForProject(child));
				assertFalse(factory.hasPendingClose(child));
				assertEquals(!commit,fx.frame.getTopSpreadSheet().isEditing());
				if (commit) {
					assertEquals("Late child input",task.getName());
					assertTrue(child.needsSaving());
				} else {
					assertEquals("Late child input",input[0].getText());
					assertEquals("Before",task.getName());
				}
			});
		}
	}

	@Test
	void confirmingAnUnchangedLinkedTaskCellDoesNotDirtyEitherDocument() throws Exception {
		try (var fx = openDocument()) {
			Project child = project("Linked plan");
			var task = (com.microproject.model.task.NormalTask) child.getTaskList().getFirst();
			linkWithoutOwnWindow(fx,child);
			fx.select(task);
			HeadlessDocumentFixture.onEdt(() -> {
				var sheet = fx.frame.getTopSpreadSheet();
				int row=sheet.getSelectedRow(), column=-1;
				for(int i=0;i<sheet.getColumnCount();i++) if(sheet.isNameFieldColumn(i)){column=i;break;}
				assertTrue(row>=0 && column>=0);
				assertSame(task,sheet.getNodeAtViewRow(row).getImpl());
				long childRevision=child.getMutationState().revision(), masterRevision=fx.project.getMutationState().revision();
				assertTrue(sheet.editCellAt(row,column));
				assertTrue(sheet.getCellEditor().stopCellEditing());
				assertFalse(sheet.isEditing());
				assertEquals("Before",task.getName());
				assertFalse(child.needsSaving());
				assertFalse(fx.project.needsSaving());
				assertEquals(childRevision,child.getMutationState().revision());
				assertEquals(masterRevision,fx.project.getMutationState().revision());
			});
		}
	}

	private static void linkWithoutOwnWindow(HeadlessDocumentFixture fx, Project child) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {
			var factory = ProjectFactory.getInstance();
			var reference = new com.microproject.model.task.DefaultSubProj(fx.project, child.getUniqueId());
			var node = com.microproject.node.NodeFactory.getInstance().createNode(reference);
			fx.project.connectTask(reference);
			fx.project.addToDefaultOutline(null, node);
			var attach = java.util.Arrays.stream(ProjectFactory.class.getDeclaredMethods())
				.filter(method -> method.getName().equals("attachLoadedSubproject")).findFirst().orElseThrow();
			attach.setAccessible(true);
			attach.invoke(factory, fx.project, node, false, child, false, null);
			assertSame(child, reference.getSubproject());
			assertTrue(reference.isSubprojectOpen());
			assertNull(fx.manager.getFrameForProject(child));
			fx.project.markSaved();
			child.markSaved();
		});
		HeadlessDocumentFixture.onEdt(() -> { });
	}

	private enum LateInput { TASK_FORM, INFORMATION_PANE, CELL }

	/** Issue #3528: until the replaced document closes, its window still takes input. That input must not go with it. */
	@ParameterizedTest
	@EnumSource(LateInput.class)
	void inputTypedAfterAgreeingToAReplacementKeepsBothDocuments(LateInput where) throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var factory = ProjectFactory.getInstance();
			alerts.answer = Alert.YES_OPTION;
			var opened = new Project[1];
			var input = new JTextComponent[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				if (where == LateInput.TASK_FORM) input[0] = nameField(openForm(fx.frame));
				if (where == LateInput.INFORMATION_PANE) input[0] = openPane(fx.frame);
				opened[0] = project("Plan");
				assertTrue(factory.addProject(opened[0], false, true));
				if (where == LateInput.CELL) input[0] = editNameCell(fx.frame);
				input[0].setText("Late");
			});
			await(() -> !manager.getJobQueue().hasExecutingJobs(), "the close job");
			await(() -> alerts.warnings.equals(List.of(Messages.getString("Message.closeDocumentChangedWhileWaiting"))),
				"the reason for staying open");
			await(() -> !factory.hasPendingClose(fx.project), "the document to be usable again");
			HeadlessDocumentFixture.onEdt(() -> {
				assertOpen(manager, fx.project, opened[0]);
				assertSame(fx.frame, manager.getFrameForProject(fx.project));
				assertEquals("Late", input[0].getText());
				assertEquals(where != LateInput.CELL, fx.frame.hasDraft());
				assertEquals(where == LateInput.CELL, fx.frame.getTopSpreadSheet().isEditing());
				assertEquals("Before", fx.task(0).getName());
				assertEquals(0, manager.asked.size() + manager.paneAsked, "nothing was typed when the user agreed");

				manager.discard = true;
				manager.paneChoice = PANE_DISCARD;
				if (where == LateInput.CELL) fx.frame.getTopSpreadSheet().getCellEditor().cancelCellEditing();
				manager.closeProject(fx.project);
			});
			awaitClosed(fx);
			HeadlessDocumentFixture.onEdt(() -> assertOpen(manager, opened[0]));
			assertEquals("Before", fx.task(0).getName());
		}
	}

	/** A file can be dropped while a cell is open. Its input is confirmed first, so "Yes" still replaces the document. */
	@Test
	void aCellOpenWhenTheUserAgreesIsConfirmedBeforeTheSavePrompt() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			var opened = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				editNameCell(fx.frame).setText("Typed");
				opened[0] = project("Plan");
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.NO_OPTION));
				assertTrue(ProjectFactory.getInstance().addProject(opened[0], false, true));
				assertEquals("Typed", fx.task(0).getName());
				assertEquals(2, alerts.questions.size(), "the confirmed input is an unsaved change");
			});
			awaitClosed(fx);
			HeadlessDocumentFixture.onEdt(() -> assertOpen(manager, opened[0]));
			assertEquals(List.of(), alerts.warnings);
		}
	}

	/** File > New shows the window of the new project at once, so the project may not wait for the close to succeed. */
	@Test
	void aNewProjectStaysRegisteredWhenLateInputKeepsTheDocumentOfItsName() throws Exception {
		try (var fx = openDocument()) {
			var manager = (AskingManager) fx.manager;
			alerts.answer = Alert.YES_OPTION;
			var created = new Project[1];
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.project.markSaved();
				var name = nameField(openForm(fx.frame));
				var newPlan = new CreateOptions();
				newPlan.setName("Plan");
				created[0] = ProjectFactory.getInstance().createProject(newPlan);
				assertNotNull(created[0]);
				manager.registerNewProjectFrame(created[0]);
				name.setText("Late");
			});
			await(() -> !manager.getJobQueue().hasExecutingJobs(), "the close and the registration");
			HeadlessDocumentFixture.onEdt(() -> {
				assertOpen(manager, fx.project, created[0]);
				assertEquals("Late", nameField((TaskFormView) fx.frame.getActiveBottomView()).getText());
			});
		}
	}

	private static JTextComponent editNameCell(DocumentFrame frame) {
		var sheet = frame.getTopSpreadSheet();
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (!sheet.isNameFieldColumn(column)) continue;
			assertTrue(sheet.editCellAt(0, column));
			return UiComponentWalker.flatten(sheet.getEditorComponent()).stream().filter(JTextComponent.class::isInstance)
				.map(JTextComponent.class::cast).findFirst().orElseThrow();
		}
		throw new AssertionError("The sheet has no name column");
	}

	/** Issue #3525: "Cancel" at the save prompt of the open document calls the whole replacement off. */
	@Test
	void cancellingTheSavePromptOfTheOpenDocumentDoesNotOpenAnotherOneOfItsName() throws Exception {
		try (var fx = openDocument()) {
			var factory = ProjectFactory.getInstance();
			HeadlessDocumentFixture.onEdt(() -> {
				fx.project.setName("Plan");
				fx.task(0).setName("Unsaved");
				fx.project.setGroupDirty(true);
				var newPlan = new CreateOptions();
				newPlan.setName("Plan");
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				assertNull(factory.createProject(newPlan), "a new project of that name must not appear");
				assertEquals(2, alerts.questions.size(), "the replacement and the unsaved changes");

				Project opened = project("Plan");
				alerts.nextAnswers.addAll(List.of(Alert.YES_OPTION, Alert.CANCEL_OPTION));
				assertFalse(factory.addProject(opened, false, true), "an opened file must not appear either");
				assertEquals(4, alerts.questions.size());
			});
			await(() -> !fx.manager.getJobQueue().hasExecutingJobs(), "queued work");
			HeadlessDocumentFixture.onEdt(() -> {
				assertOpen(fx.manager, fx.project);
				assertFalse(factory.hasPendingClose(fx.project));
				assertTrue(fx.project.needsSaving());
				assertEquals("Unsaved", fx.task(0).getName());

				assertTrue(factory.addProject(project("Another plan"), false, true), "other files still open");
			});
			assertEquals(List.of(), alerts.warnings);
		}
	}

	/** The portfolio and the windows hold exactly these documents. Projects compare by name, so this compares identities. */
	private static void assertOpen(GraphicManager manager, Project... expected) {
		Set<Project> projects = Collections.newSetFromMap(new IdentityHashMap<>());
		projects.addAll(List.of(expected));
		Set<Project> registered = Collections.newSetFromMap(new IdentityHashMap<>());
		ProjectFactory.getInstance().getPortfolio().forProjects(registered::add);
		Set<Project> shown = Collections.newSetFromMap(new IdentityHashMap<>());
		manager.getOpenDocumentFrames().forEach(frame -> shown.add(frame.getProject()));
		assertEquals(projects, registered, "registered documents");
		assertEquals(projects, shown, "document windows");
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

	private static JTextField openPane(DocumentFrame frame) {
		frame.toggleInformationPane();
		var name = UiComponentWalker.flatten(frame).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> "informationPane.name".equals(field.getName())).findFirst().orElseThrow();
		assertEquals("Before", name.getText());
		return name;
	}

	private static JTextField nameField(TaskFormView form) {
		return UiComponentWalker.flatten(form).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> "Field.name".equals(field.getName())).findFirst().orElseThrow();
	}
}
