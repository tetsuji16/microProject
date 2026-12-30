/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.text.NumberFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.prefs.Preferences;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFormattedTextField;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.datatype.Money;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.JobQueue;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.SubProj;
import com.microproject.node.NodeFactory;
import com.microproject.options.CalendarOption;
import com.microproject.options.EditOption;
import com.microproject.preference.ConfigurationFile;
import com.microproject.preference.GlobalPreferences;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.InformationDialog;
import com.microproject.ui.dialog.PreferencesDialogBox;
import com.microproject.ui.dialog.ProjectInformationDialog;
import com.microproject.ui.dialog.ResourceInformationDialog;
import com.microproject.ui.dialog.TaskInformationDialog;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.dialog.util.FieldVerifier;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.StandaloneDesktopTestSupport;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.UiServices;

class MpoLocaleRebuildGuiAcceptanceTest {
	private final Preferences preference = Preferences.userNodeForPackage(ConfigurationFile.class);
	private final String previousPreference = preference.get("locale", null);
	private final GlobalPreferences formats = new GlobalPreferences();
	private final String previousDatePattern = formats.getDatePattern();
	private final String previousDateTimePattern = formats.getDateTimePattern();
	private final String previousCurrencyCode = formats.getCurrencyCode();
	private final Locale previousDefault = Locale.getDefault();
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);
	private final boolean previousNewLook = Environment.isNewLook();
	private final boolean previousClient = Environment.isClientSide();
	private final RibbonDisplayMode previousMode = RibbonDisplayPreferences.load();
	private final JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
	private final UiServices.FileChooserProvider previousChooser = UiServices.getFileChooserProvider();
	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private Field factoryField;
	private ProjectFactory fixtureFactory;
	private final AtomicReference<Path> saveTarget = new AtomicReference<>();
	private final Alerts alerts = new Alerts();
	private MainRibbonFrame window;
	private Locale desktopStartLocale;

	@BeforeEach
	void isolatePortfolio() throws Exception {
		// The actual startup and workspace restore both consume the process-wide
		// factory; do not include any models installed by a separate GUI test.
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		fixtureFactory = ProjectFactory.createInstance();
		factoryField.set(null, fixtureFactory);
	}

	@AfterEach
	void cleanUp() throws Exception {
		LocaleFixtureCollaborationCleanup collaboration = new LocaleFixtureCollaborationCleanup();
		assertAll("locale fixture cleanup",
			() -> SwingUtilities.invokeAndWait(() -> {
				// Workspace rebuild carries the same model/session to the new window.
				// Capture exact fixture-owned sessions before destroying its frames.
				if (fixtureFactory != null) fixtureFactory.getPortfolio().forProjects(collaboration::capture);
				if (window != null) {
					GraphicManager manager = window.getGraphicManager();
					if (manager != null && manager.getProjectFactory() == fixtureFactory)
						manager.getOpenDocumentFrames().forEach(frame -> collaboration.capture(frame.getProject()));
					for (Window open : Window.getWindows()) if (open instanceof PreferencesDialogBox) open.dispose();
					if (manager != null) manager.cleanUp();
					window.dispose();
				}
			}),
			// A frame disposal is not a document close. Stop and join only those
			// sessions before JUnit removes the temporary files, off the EDT.
			collaboration::stopAndAwait,
			this::restoreFixtureState);
	}

	private void restoreFixtureState() throws Exception {
		SessionFactory.getInstance().setJobQueue(previousQueue);
		UiServices.setFileChooserProvider(previousChooser);
		Alert.setPresenter(new SwingAlertPresenter());
		WorkspaceTransferStore.clear();
		if (factoryField != null) factoryField.set(null, previousFactory);
		if (previousPreference == null) preference.remove("locale");
		else preference.put("locale", previousPreference);
		preference.flush();
		Locale.setDefault(previousDefault);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Messages.reset();
		formats.setDatePattern(previousDatePattern);
		formats.setDateTimePattern(previousDateTimePattern);
		formats.setCurrencyCode(previousCurrencyCode);
		formats.applyFormatPreferences();
		Environment.setNewLook(previousNewLook);
		Environment.setClientSide(previousClient);
		RibbonDisplayPreferences.save(previousMode);
	}

	@Test
	void realLocalePreferencesPreserveBothEmbeddedDocumentLifetimes(@TempDir Path folder) throws Exception {
		Fixture a = makeFixture(folder.resolve("alpha"), "Alpha", 890100L);
		Fixture b = makeFixture(folder.resolve("bravo"), "Bravo", 890200L);
		formats.setDatePattern("dd.MM.yyyy");
		formats.setDateTimePattern("EEEE MMMM");
		formats.setCurrencyCode("EUR");
		startDesktop(ConfigurationFile.SYSTEM_DEFAULT_LOCALE);
		LocalePresentation cold = onEdt(MpoLocaleRebuildGuiAcceptanceTest::currentPresentation);
		assertEquals("EUR", cold.currency());
		assertEquals("01.01.1970", cold.shortDate());
		openFiles(a.path(), b.path());
		Project modelA = loaded(a.path());
		Project modelB = loaded(b.path());
		Paths aOpening = checkedAssets(modelA, a);
		Paths bOpening = checkedAssets(modelB, b);
		assertNotEquals(aOpening.child().getParent(), bOpening.child().getParent());
		a.assertOriginalUnchanged();
		b.assertOriginalUnchanged();

		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		if ("ja".equals(desktopStartLocale.getLanguage()))
			changeLanguage(robot, "en", "US", "en_US", a.path(), b.path());
		else
			changeLanguage(robot, "ja", "JP", "ja_JP", a.path(), b.path());
		LocalePresentation switched = onEdt(MpoLocaleRebuildGuiAcceptanceTest::currentPresentation);
		assertNotEquals(cold.languageLabel(), switched.languageLabel());
		assertEquals(cold.shortDate(), switched.shortDate());
		java.text.SimpleDateFormat expectedText = new java.text.SimpleDateFormat("EEEE MMMM",
			Locale.getDefault(Locale.Category.FORMAT));
		expectedText.setTimeZone(TimeZone.getTimeZone("GMT"));
		assertEquals(expectedText.format(new Date(0)), switched.dateTime());
		assertEquals("EEEE MMMM", new GlobalPreferences().getDateTimePattern());
		assertEquals(cold.currency(), switched.currency());
		assertEquals(cold.zone(), switched.zone());
		assertSame(modelA, loaded(a.path()));
		assertSame(modelB, loaded(b.path()));
		Paths aJapanese = assetPaths(modelA);
		Paths bJapanese = assetPaths(modelB);
		boolean alphaChildInJa = Files.isRegularFile(aJapanese.child());
		boolean alphaPoolInJa = Files.isRegularFile(aJapanese.pool());
		boolean bravoChildInJa = Files.isRegularFile(bJapanese.child());
		boolean bravoPoolInJa = Files.isRegularFile(bJapanese.pool());
		if (alphaChildInJa && alphaPoolInJa) checkedAssets(modelA, a);
		if (bravoChildInJa && bravoPoolInJa) checkedAssets(modelB, b);
		a.assertOriginalUnchanged();
		b.assertOriginalUnchanged();

		// Leave the other locale's country selected when choosing the OS default.
		changeLanguage(robot, null, null, ConfigurationFile.SYSTEM_DEFAULT_LOCALE, a.path(), b.path());
		assertEquals(cold, onEdt(MpoLocaleRebuildGuiAcceptanceTest::currentPresentation));
		assertSame(modelA, loaded(a.path()));
		assertSame(modelB, loaded(b.path()));
		Paths aEnglish = assetPaths(modelA);
		Paths bEnglish = assetPaths(modelB);
		boolean alphaChildInEn = Files.isRegularFile(aEnglish.child());
		boolean alphaPoolInEn = Files.isRegularFile(aEnglish.pool());
		if (alphaChildInEn && alphaPoolInEn) checkedAssets(modelA, a);

		String edit = "Alpha task edited after both locale rebuilds";
		long editId = onEdt(() -> modelA.getTaskOutlineIterator().next().getUniqueId());
		Path saved = folder.resolve("saved-as-after-locale.mpo");
		saveTarget.set(saved);
		SwingUtilities.invokeAndWait(() -> {
			var manager = window.getGraphicManager();
			manager.activateDocumentWindow(manager.getFrameForProject(modelA));
			modelA.getTaskOutlineIterator().next().setName(edit);
			modelA.setDirty(true);
			assertTrue(manager.saveLocalProject(true), "actual native Save As command did not submit");
		});
		TestAwait.awaitTrue(() -> onEdt(() -> !window.getGraphicManager().getJobQueue().hasExecutingJobs())
				&& (Files.isRegularFile(saved) || !alerts.errors.isEmpty()),
			Duration.ofSeconds(25), "actual native save job to settle");
		a.assertOriginalUnchanged();
		b.assertOriginalUnchanged();

		if (Files.isRegularFile(saved) && alerts.errors.isEmpty()) {
			close(modelA);
			// Final document close, unlike view replacement, owns only this document's artifacts.
			assertFalse(Files.exists(aEnglish.child()));
			assertFalse(Files.exists(aEnglish.pool()));
			checkedAssets(modelB, b);
			openFiles(saved);
			Project reopened = loaded(saved);
			assertNotSame(modelA, reopened);
			assertEquals(edit, onEdt(() -> reopened.findByUniqueId(editId).getName()));
			assertEquals(modelA.getDocumentId(), reopened.getDocumentId());
			checkedAssets(reopened, a);
			close(reopened);
		}
		assertAll(
			() -> assertTrue(alphaChildInJa, "JA rebuild lost Alpha's embedded child"),
			() -> assertTrue(alphaPoolInJa, "JA rebuild lost Alpha's embedded shared-resource pool"),
			() -> assertTrue(bravoChildInJa, "JA rebuild lost Bravo's independent embedded child"),
			() -> assertTrue(bravoPoolInJa, "JA rebuild lost Bravo's independent embedded shared-resource pool"),
			() -> assertTrue(alphaChildInEn, "EN rebuild did not preserve Alpha's child"),
			() -> assertTrue(alphaPoolInEn, "EN rebuild did not preserve Alpha's pool"),
			() -> assertTrue(Files.isRegularFile(bEnglish.child()), "EN rebuild did not preserve Bravo's child"),
			() -> assertTrue(Files.isRegularFile(bEnglish.pool()), "EN rebuild did not preserve Bravo's pool"),
			() -> assertTrue(Files.isRegularFile(saved) && alerts.errors.isEmpty(),
				() -> "Save As and reopen must work after changing presentation language: " + alerts.errors)
		);
		close(modelB);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void closingOrDiscardingReleasesOnlyItsOwnEmbeddedChildAndSharedPool(boolean discard, @TempDir Path folder)
			throws Exception {
		Fixture a = makeFixture(folder.resolve("alpha"), "Close Alpha", 891100L);
		Fixture b = makeFixture(folder.resolve("bravo"), "Close Bravo", 891200L);
		startDesktop();
		openFiles(a.path(), b.path());
		Project modelA = loaded(a.path());
		Project modelB = loaded(b.path());
		Paths aPaths = checkedAssets(modelA, a);
		Paths bPaths = checkedAssets(modelB, b);
		if (discard) {
			SwingUtilities.invokeAndWait(() -> {
				modelA.getTaskOutlineIterator().next().setName("Discard my edit");
				modelA.setDirty(true);
			});
			alerts.answer = Alert.NO_OPTION;
		}
		close(modelA);
		if (discard) assertEquals(1, alerts.prompts, "the dirty edit must be discarded through the real close prompt");
		assertFalse(Files.exists(aPaths.child()), "normal document close releases A's embedded child");
		assertFalse(Files.exists(aPaths.pool()), "normal document close releases A's embedded shared pool");
		checkedAssets(modelB, b);
		a.assertOriginalUnchanged();
		b.assertOriginalUnchanged();
		if (discard) {
			// Exercise the original terminal cleanup with an open document.
			SwingUtilities.invokeAndWait(() -> {
				window.getGraphicManager().cleanUp();
				window.setGraphicManager(null);
			});
		} else {
			close(modelB);
		}
		assertFalse(Files.exists(bPaths.child()));
		assertFalse(Files.exists(bPaths.pool()));
	}

	@Test
	void sameOpenSessionReceivesLegitimateRefreshAfterRealLocaleRebuild(@TempDir Path directory) throws Exception {
		Path original = directory.resolve("alpha.mpo");
		write(newProject("Origin", 887001L), original);
		startDesktop();
		openFiles(original);
		Project project = loaded(original);
		var session = onEdt(project::getCollaborationSession);
		assertNotNull(session);
		GraphicManager old = onEdt(window::getGraphicManager);
		var firstFrame = onEdt(() -> old.getFrameForProject(project));
		Robot robot = new GuiRobot();
		changeLanguage(robot, "ja", "JP", "ja_JP", original);
		GraphicManager current = onEdt(window::getGraphicManager);
		assertNotSame(old, current);
		assertSame(project, loaded(original));
		assertNotSame(firstFrame, onEdt(() -> current.getFrameForProject(project)));
		assertSame(session, onEdt(project::getCollaborationSession));
		assertEquals(com.microproject.util.OpenProjectFileIdentity.capture(original.toString()), project.getOpenedFileIdentity());
		assertSame(project, onEdt(() -> current.getCurrentFrame().getProject()));

		MpoFileImporter reader = new MpoFileImporter();
		reader.setFileName(original.toString());
		reader.importFile();
		Project update = reader.getProject();
		assertEquals(project.getDocumentId(), update.getDocumentId());
		update.getTaskOutlineIterator().next().setName("Legitimate edit after warm rebuild");
		Path replacement = directory.resolve("updated.mpo");
		write(update, replacement);
		Files.setLastModifiedTime(replacement, FileTime.fromMillis(Files.getLastModifiedTime(original).toMillis() + 5000));
		com.microproject.util.SafeFileReplace.replaceDurably(replacement, original, true);
		try {
			TestAwait.awaitTrue(() -> onEdt(() ->
						"Legitimate edit after warm rebuild".equals(project.getTaskOutlineIterator().next().getName())),
				Duration.ofSeconds(9), "legitimate same-document refresh in the new locale owner");
		} catch (AssertionError absent) {
			System.out.printf("WARM-CONTROL sessionRetained=%s oldFrameManagerStopped=%s activeModelRetained=%s task=%s%n",
				session == project.getCollaborationSession(), old.getFrameManager() == null,
				project == current.getCurrentFrame().getProject(), project.getTaskOutlineIterator().next().getName());
			throw absent;
		}
		assertEquals(List.of(), alerts.errors);
	}

	/** Issue #3532: the documents stay open while the screen is rebuilt, so input that is not confirmed has to stay as well. */
	@Test
	void unconfirmedFormInputSurvivesARealLanguageChange(@TempDir Path folder) throws Exception {
		Path first = folder.resolve("first.mpo");
		Path second = folder.resolve("second.mpo");
		write(newProject("First", 893100L), first);
		write(newProject("Second", 893200L), second);
		startDesktop();
		openFiles(first);
		Project behind = loaded(first);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		JTextField typed = formField(openTaskForm(behind), "Field.name");
		TestAwait.awaitTrue(() -> onEdt(typed::isShowing), Duration.ofSeconds(10), "the Task Form to show");
		click(robot, screenBounds(typed));
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_X);
		robot.keyRelease(KeyEvent.VK_X);
		robot.waitForIdle();
		assertEquals("x", onEdt(typed::getText));

		openFiles(second);
		Project front = loaded(second);
		JTextField duration = formField(openTaskForm(front), "Field.duration");
		long originalDuration = onEdt(() -> firstTask(front).getDuration());
		SwingUtilities.invokeAndWait(() -> {
			duration.setText("3d");
			window.getGraphicManager().getFrameForProject(front).toggleInformationPane();
			paneName(front).setText("Pane draft");
		});
		// Windows can leave the focus with the first window when the second one opens.
		SwingUtilities.invokeAndWait(() -> {
			DocumentFrame frame = window.getGraphicManager().getFrameForProject(front);
			Window host = SwingUtilities.getWindowAncestor(frame);
			host.toFront();
			host.requestFocus();
			window.getGraphicManager().setCurrentFrame(frame);
		});
		awaitFrontDocument(robot, front);

		changeLanguage(robot, "ja", "JP", "ja_JP", first, second);
		awaitFrontDocument(robot, front);
		assertNoQuestion();
		TaskFormView behindForm = onEdt(() -> taskForm(behind));
		TaskFormView frontForm = onEdt(() -> taskForm(front));
		assertAll("typed input after the rebuild",
			() -> assertNotSame(typed, formField(behindForm, "Field.name"), "the screen must have been rebuilt"),
			() -> assertEquals("x", onEdt(() -> formField(behindForm, "Field.name").getText()), "form of the document behind"),
			() -> assertEquals("3d", onEdt(() -> formField(frontForm, "Field.duration").getText()), "form of the front document"),
			() -> assertEquals("Pane draft", onEdt(() -> paneName(front) == null ? null : paneName(front).getText()), "information pane"),
			() -> assertEquals("First task", onEdt(() -> firstTask(behind).getName()), "the rebuild must not confirm the input"));

		SwingUtilities.invokeAndWait(() -> {
			((JButton) TaskFormFormatGuiAcceptanceTest.findField(frontForm, "TaskForm.button.ok")).doClick();
			((JButton) TaskFormFormatGuiAcceptanceTest.findField(behindForm, "TaskForm.button.ok")).doClick();
		});
		assertNotEquals(originalDuration, onEdt(() -> firstTask(front).getDuration()));
		assertEquals("x", onEdt(() -> firstTask(behind).getName()));
		assertEquals("Second task", onEdt(() -> firstTask(front).getName()));
		assertEquals("Pane draft", onEdt(() -> paneName(front).getText()));
		JButton apply = onEdt(() -> (JButton) descendants(window.getGraphicManager().getFrameForProject(front)).stream()
			.filter(c -> "informationPane.apply".equals(c.getName())).findFirst().orElseThrow());
		SwingUtilities.invokeAndWait(apply::doClick);
		assertEquals("Pane draft", onEdt(() -> firstTask(front).getName()));
		assertNoQuestion();
		assertEquals(0, alerts.prompts);
		assertEquals(List.of(), alerts.errors);
	}

	/** Every window is new after the rebuild, and the desktop moves the focus between them. That is not the user leaving. */
	@Test
	void theFrontDocumentStaysInFrontWithItsPaneInputAfterALanguageChange(@TempDir Path folder) throws Exception {
		Path first = folder.resolve("first.mpo");
		Path second = folder.resolve("second.mpo");
		write(newProject("First", 893300L), first);
		write(newProject("Second", 893400L), second);
		startDesktop();
		openFiles(first, second);
		Project front = loaded(first);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		SwingUtilities.invokeAndWait(() -> {
			window.toFront();
			window.requestFocus();
			window.getGraphicManager().setCurrentFrame(window.getGraphicManager().getFrameForProject(front));
		});
		awaitFrontDocument(robot, front);
		SwingUtilities.invokeAndWait(() -> {
			DocumentFrame frame = window.getGraphicManager().getFrameForProject(front);
			frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
			frame.toggleInformationPane();
			paneName(front).setText("Pane draft");
		});

		changeLanguage(robot, "ja", "JP", "ja_JP", first, second);
		awaitFrontDocument(robot, front);
		assertNoQuestion();
		assertEquals("Pane draft", onEdt(() -> paneName(front) == null ? null : paneName(front).getText()));
		assertEquals("First task", onEdt(() -> firstTask(front).getName()));
	}

	@Test
	void aNameBeingTypedIntoACellReachesItsTaskBeforeALanguageChange(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		Project source = newProject("First", 893500L);
		// Without columns of its own, a file opened in another language than the first of the process shows none.
		var columns = new com.microproject.view.configuration.SpreadSheetFieldArray();
		columns.add(com.microproject.configuration.Configuration.getFieldFromId("Field.id"));
		columns.add(com.microproject.configuration.Configuration.getFieldFromId("Field.name"));
		source.setFieldArray(columns);
		write(source, file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		SwingUtilities.invokeAndWait(() -> editNameCell(project, 0, "Typed in the cell"));
		changeLanguage(robot, "ja", "JP", "ja_JP", file);
		assertEquals("Typed in the cell", onEdt(() -> firstTask(project).getName()));
		assertNoQuestion();
		assertEquals(List.of(), alerts.errors);
	}

	/**
	 * Issue #3540: the information dialogs stay open beside the document window, but they belong to the screen that a
	 * language change throws away. Input that is not confirmed is never lost without a question.
	 */
	@ParameterizedTest
	@ValueSource(strings = {"apply", "discard", "cancel", "close"})
	void inputInAnOpenInformationDialogIsAskedAboutBeforeALanguageChange(String answer, @TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 893600L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		typeName(robot, dialog, "First task", "Typed");
		assertEquals("First task", onEdt(() -> firstTask(project).getName()), "the input is not confirmed yet");

		GraphicManager old = onEdt(window::getGraphicManager);
		PreferencesDialogBox preferences = applyLanguage(robot, old, "ja", "JP");
		TestAwait.awaitTrue(() -> onEdt(() -> question(dialog) != null), Duration.ofSeconds(10), "the question about the input");
		JDialog question = onEdt(() -> question(dialog));
		assertEquals(Messages.getString("InformationDialog.RebuildDraft"), onEdt(() -> descendants(question).stream()
			.filter(JOptionPane.class::isInstance).map(pane -> ((JOptionPane) pane).getMessage()).findFirst().orElseThrow()));
		assertSame(old, onEdt(window::getGraphicManager), "nothing may change before the answer");
		assertEquals("en_US", preference.get("locale", "missing"));
		if ("close".equals(answer)) {
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
		} else {
			click(robot, screenBounds(buttonOf(question, InformationPane.text(answer))));
		}

		if ("cancel".equals(answer) || "close".equals(answer)) {
			TestAwait.awaitTrue(() -> onEdt(() -> question(dialog) == null), Duration.ofSeconds(10), "the question to close");
			robot.waitForIdle();
			assertAll("after going back",
				() -> assertSame(old, onEdt(window::getGraphicManager)),
				() -> assertTrue(onEdt(preferences::isShowing), "the settings stay open"),
				() -> assertTrue(onEdt(dialog::isShowing), "the dialog stays open"),
				() -> assertEquals("Typed", onEdt(() -> nameField(dialog, "Typed").getText())),
				() -> assertEquals("First task", onEdt(() -> firstTask(project).getName()), "asking must not commit the input"),
				() -> assertEquals("en_US", preference.get("locale", "missing"), "the language stays"));
			SwingUtilities.invokeAndWait(preferences::dispose);
			click(robot, screenBounds(buttonOf(dialog, Messages.getString("ButtonText.Cancel"))));
			TestAwait.awaitTrue(() -> onEdt(() -> !dialog.isShowing()), Duration.ofSeconds(10), "Cancel to close the dialog");
			assertEquals("First task", onEdt(() -> firstTask(project).getName()), "the question must not confirm the input");
			assertFalse(onEdt(() -> project.getUndoController().canUndo()));
			return;
		}
		awaitRebuild(old);
		awaitOpen(file);
		assertEquals("ja_JP", preference.get("locale", "missing"));
		assertEquals("apply".equals(answer) ? "Typed" : "First task", onEdt(() -> firstTask(project).getName()));
		assertEquals("apply".equals(answer), onEdt(() -> project.getUndoController().canUndo()), "only applied input is an edit");
		assertEquals(List.of(), onEdt(MpoLocaleRebuildGuiAcceptanceTest::informationDialogs), "a dialog of the old language is left");
		assertEquals(List.of(), alerts.errors);

		// The dialog of the new screen edits the task, and it is the only one.
		TaskInformationDialog next = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		assertNotSame(dialog, next);
		assertTrue(onEdt(next::getTitle).startsWith(Messages.getString("TaskInformationDialog.TaskInformation")), next.getTitle());
		typeName(robot, next, onEdt(() -> firstTask(project).getName()), "Again");
		click(robot, screenBounds(buttonOf(next, Messages.getString("ButtonText.OK"))));
		TestAwait.awaitTrue(() -> onEdt(() -> !next.isShowing()), Duration.ofSeconds(10), "OK to close the new dialog");
		assertEquals("Again", onEdt(() -> firstTask(project).getName()));
	}

	/** The colours of Task Information are not fields: they are only read when OK is pressed. */
	@Test
	void aColourChosenInTaskInformationIsInputAsWell(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 893800L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		assertFalse(onEdt(dialog::hasUnconfirmedInput));
		for (int field = 0; field < 4; field++) {
			int index = field;
			var colour = onEdt(() -> descendants(dialog).stream().filter(com.microproject.ui.view.gantt.BarColorField.class::isInstance)
				.map(com.microproject.ui.view.gantt.BarColorField.class::cast).toList().get(index));
			Integer before = onEdt(colour::getRgb);
			SwingUtilities.invokeAndWait(() -> colour.setRgb(0x123456));
			assertTrue(onEdt(dialog::hasUnconfirmedInput), "colour " + index);
			SwingUtilities.invokeAndWait(() -> colour.setRgb(before));
			assertFalse(onEdt(dialog::hasUnconfirmedInput), "colour " + index + " back");
		}
		// A milestone shape is set elsewhere. It is not input here, and OK keeps it.
		SwingUtilities.invokeAndWait(dialog::onOk);
		var gantt = onEdt(() -> window.getGraphicManager().getFrameForProject(project).getGanttView().getGantt());
		var shaped = new com.microproject.view.configuration.GanttBarFormatOverrides.BarFormat(null, null, null, "SQUARE");
		SwingUtilities.invokeAndWait(() -> gantt.applyBarFormat(firstTask(project), shaped));
		TaskInformationDialog again = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		assertFalse(onEdt(again::hasUnconfirmedInput));
		SwingUtilities.invokeAndWait(again::onOk);
		assertEquals(shaped, onEdt(() -> gantt.getBarFormat(firstTask(project))));
	}

	/** Their edits share one history, where the older input cannot be taken back alone, so nothing is decided for the user. */
	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void twoInformationDialogsWithInputStopTheLanguageChange(boolean leaveTheFields, @TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 893900L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		ProjectInformationDialog first = openInformation(ProjectInformationDialog.class,
			() -> window.getGraphicManager().doProjectInformationDialog());
		typeName(robot, first, "First", "Typed project");
		if (leaveTheFields) tab(robot);
		TaskInformationDialog second = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		typeName(robot, second, "First task", "Typed task");
		if (leaveTheFields) tab(robot);
		assertEquals(leaveTheFields, onEdt(() -> project.getUndoController().canUndo()), "leaving a field applies it to the session");

		GraphicManager old = onEdt(window::getGraphicManager);
		PreferencesDialogBox preferences = applyLanguage(robot, old, "ja", "JP");
		String several = Messages.getString("InformationDialog.RebuildSeveralDrafts");
		TestAwait.awaitTrue(() -> alerts.warnings.contains(several), Duration.ofSeconds(10), "the message about both dialogs");
		robot.waitForIdle();
		assertAll("nothing is lost and nothing is applied",
			() -> assertSame(old, onEdt(window::getGraphicManager)),
			() -> assertTrue(onEdt(preferences::isShowing)),
			() -> assertEquals("en_US", preference.get("locale", "missing")),
			() -> assertEquals("Typed project", onEdt(() -> nameField(first, "Typed project").getText())),
			() -> assertEquals("Typed task", onEdt(() -> nameField(second, "Typed task").getText())),
			() -> assertEquals(leaveTheFields ? "Typed project" : "First", onEdt(project::getName)),
			() -> assertEquals(leaveTheFields ? "Typed task" : "First task", onEdt(() -> firstTask(project).getName())),
			() -> assertEquals(leaveTheFields, onEdt(() -> project.getUndoController().canUndo())));
	}

	/** An edit elsewhere lies above the input in the history. The user is told that Discard could not take it back. */
	@Test
	void discardSaysWhenALaterEditKeepsTheInput(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 894100L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		typeName(robot, dialog, "First task", "Typed");
		tab(robot);
		SwingUtilities.invokeAndWait(() -> project.getUndoController().getEditSupport().postEdit(new javax.swing.undo.AbstractUndoableEdit()));
		GraphicManager old = onEdt(window::getGraphicManager);
		String kept = Messages.getString("InformationDialog.RebuildKeptEdits");
		applyLanguage(robot, old, "ja", "JP");
		TestAwait.awaitTrue(() -> onEdt(() -> question(dialog) != null), Duration.ofSeconds(10), "the question about the input");
		click(robot, screenBounds(buttonOf(question(dialog), InformationPane.text("discard"))));
		awaitRebuild(old);
		assertEquals(List.of(kept), alerts.warnings);
		SwingUtilities.invokeAndWait(() -> {
			project.getUndoController().undo();
			project.getUndoController().undo();
		});
		assertEquals("First task", onEdt(() -> firstTask(project).getName()), "Undo takes it back");
	}

	/**
	 * #3595: the three close routes warn when a committed dialog edit is blocked
	 * by a newer independent history entry; otherwise they roll it back.
	 */
	@Test
	void cancelButtonWarnsWhenLaterEditKeepsInput(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("button", true, folder);
	}

	@Test
	void escapeWarnsWhenLaterEditKeepsInput(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("escape", true, folder);
	}

	@Test
	void windowCloseWarnsWhenLaterEditKeepsInput(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("window", true, folder);
	}

	@Test
	void cancelButtonRollsBackWithoutLaterEdit(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("button", false, folder);
	}

	@Test
	void escapeRollsBackWithoutLaterEdit(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("escape", false, folder);
	}

	@Test
	void windowCloseRollsBackWithoutLaterEdit(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("window", false, folder);
	}

	@Test
	void okKeepsEarlierDialogAndLaterEditWithoutWarning(@TempDir Path folder) throws Exception {
		cancellingSaysWhenALaterEditKeepsTheInput("ok", true, folder);
	}

	private void cancellingSaysWhenALaterEditKeepsTheInput(String route, boolean editedElsewhere, Path folder)
			throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 894150L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		assertFalse(onEdt(() -> project.getUndoController().canUndo()));
		assertFalse(onEdt(() -> project.getUndoController().canRedo()));
		boolean accepting = "ok".equals(route);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		typeName(robot, dialog, "First task", "Typed");
		tab(robot);
		assertEquals("Typed", onEdt(() -> firstTask(project).getName()),
			"the dialog name must already be committed, not staged text");
		assertTrue(onEdt(() -> project.getUndoController().canUndo()));
		String originalNotes = onEdt(() -> firstTask(project).getNotes());
		if (editedElsewhere)
			SwingUtilities.invokeAndWait(() -> {
				// A separate command outside the dialog edit scope, like an edit
				// on the task sheet: do not fabricate a dialog-owned history entry.
				var field = com.microproject.configuration.Configuration.getFieldFromId("Field.notes");
				var task = firstTask(project);
				task.setNotes("Elsewhere");
				project.getUndoController().getEditSupport().postEdit(
					new com.microproject.undo.FieldEdit(field, task, "Elsewhere", originalNotes, this, null));
			});
		switch (route) {
			case "ok" -> click(robot, screenBounds(buttonOf(dialog, Messages.getString("ButtonText.OK"))));
			case "button" -> click(robot, screenBounds(buttonOf(dialog, Messages.getString("ButtonText.Cancel"))));
			case "escape" -> {
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
			}
			default -> SwingUtilities.invokeAndWait(
				() -> dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING)));
		}
		TestAwait.awaitTrue(() -> onEdt(() -> !dialog.isShowing()), Duration.ofSeconds(10), route + " to close the dialog");
		robot.waitForIdle();
		assertAll(
			() -> assertEquals(editedElsewhere && !accepting ? List.of(Messages.getString("InformationDialog.RebuildKeptEdits"))
				: List.of(), alerts.warnings),
			() -> assertEquals(editedElsewhere || accepting ? "Typed" : "First task", onEdt(() -> firstTask(project).getName())),
			() -> assertEquals(editedElsewhere ? "Elsewhere" : originalNotes, onEdt(() -> firstTask(project).getNotes())));
		if (editedElsewhere) {
			SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
			assertEquals(originalNotes, onEdt(() -> firstTask(project).getNotes()));
			assertEquals("Typed", onEdt(() -> firstTask(project).getName()));
			SwingUtilities.invokeAndWait(() -> project.getUndoController().undo());
			assertEquals("First task", onEdt(() -> firstTask(project).getName()));
			assertFalse(onEdt(() -> project.getUndoController().canUndo()));
		} else {
			assertFalse(onEdt(() -> project.getUndoController().canUndo()));
			assertFalse(onEdt(() -> project.getUndoController().canRedo()),
				"cancelled input must not be redoable");
		}
	}

	/** Moving through the fields, and input that was cancelled before, are not input. */
	@Test
	void visitingFieldsAndCancelledInputAskNothing(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 894200L), file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		// Shown as 33%, which reads back as another value.
		double third = onEdt(() -> {
			firstTask(project).setDuration(com.microproject.datatype.Duration.getInstance(3, com.microproject.datatype.TimeUnit.DAYS));
			firstTask(project).setPercentComplete(1D / 3);
			return firstTask(project).getPercentComplete();
		});
		assertEquals(1D / 3, third, 1e-6);
		for (int round = 0; round < 2; round++) {
			TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
				() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
			click(robot, screenBounds(onEdt(() -> nameField(dialog, "First task"))));
			for (int field = 0; field < 9; field++) {
				tab(robot);
				String visited = "round " + round + " field " + field + " "
					+ onEdt(() -> String.valueOf(dialog.getMostRecentFocusOwner()).split("\\[")[0]);
				assertFalse(onEdt(dialog::hasUnconfirmedInput), visited);
				assertFalse(onEdt(() -> project.getUndoController().canUndo()), visited);
			}
			typeName(robot, dialog, "First task", "Typed");
			assertTrue(onEdt(dialog::hasUnconfirmedInput));
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			TestAwait.awaitTrue(() -> onEdt(() -> !dialog.isShowing()), Duration.ofSeconds(10), "Escape to close the dialog");
		}
		assertEquals("First task", onEdt(() -> firstTask(project).getName()));
		assertEquals(third, onEdt(() -> firstTask(project).getPercentComplete()));

		// Escape within a formatted number restores its committed display, not a rounded edit.
		TaskInformationDialog cancelled = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		JTextField resetPercent = onEdt(() -> nameField(cancelled, "33%"));
		click(robot, screenBounds(resetPercent));
		TestAwait.awaitTrue(() -> onEdt(resetPercent::isFocusOwner), Duration.ofSeconds(10), "the percent field to take focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_5);
		robot.keyRelease(KeyEvent.VK_5);
		robot.waitForIdle();
		assertEquals("5", onEdt(resetPercent::getText));
		assertTrue(onEdt(cancelled::hasUnconfirmedInput));
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		robot.waitForIdle();
		assertTrue(onEdt(cancelled::isShowing), "Escape must reset the formatted field before closing the dialog");
		assertEquals("33%", onEdt(resetPercent::getText));
		assertFalse(onEdt(cancelled::hasUnconfirmedInput));
		tab(robot);
		assertEquals(third, onEdt(() -> firstTask(project).getPercentComplete()));
		assertFalse(onEdt(() -> project.getUndoController().canUndo()));
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		TestAwait.awaitTrue(() -> onEdt(() -> !cancelled.isShowing()), Duration.ofSeconds(10), "Escape to close the dialog");

		// The same text typed by the user is a value of its own.
		TaskInformationDialog dialog = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		JTextField percent = onEdt(() -> nameField(dialog, "33%"));
		click(robot, screenBounds(percent));
		TestAwait.awaitTrue(() -> onEdt(percent::isFocusOwner), Duration.ofSeconds(10), "the percent field to take the focus");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (int i = 0; i < 2; i++) {
			robot.keyPress(KeyEvent.VK_3);
			robot.keyRelease(KeyEvent.VK_3);
		}
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_5);
		robot.keyRelease(KeyEvent.VK_5);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.waitForIdle();
		assertEquals("33%", onEdt(percent::getText));
		assertTrue(onEdt(dialog::hasUnconfirmedInput));
		tab(robot);
		assertEquals(0.33, onEdt(() -> firstTask(project).getPercentComplete()), 1e-6);
	}

	/** Dates and numbers are held as values by their controls, so typing in them is found by comparing what they show. */
	@Test
	void typingInADateOrANumberOfProjectInformationIsInput(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		write(newProject("First", 894000L), file);
		startDesktop();
		openFiles(file);
		ProjectInformationDialog dialog = openInformation(ProjectInformationDialog.class,
			() -> window.getGraphicManager().doProjectInformationDialog());
		List<JFormattedTextField> fields = onEdt(() -> descendants(dialog).stream().filter(JFormattedTextField.class::isInstance)
			.map(JFormattedTextField.class::cast).filter(field -> field.isEnabled() && field.getInputVerifier() instanceof FieldVerifier).toList());
		assertTrue(fields.size() > 2, "start, current and status date");
		for (JFormattedTextField field : fields) SwingUtilities.invokeAndWait(() -> {
			String before = field.getText();
			field.setText(before.isBlank() ? "7" : before.replaceFirst("[0-9]", before.startsWith("1") ? "2" : "1"));
			assertTrue(((FieldVerifier) field.getInputVerifier()).hasUnappliedText(field), field.getText() + " typed over " + before);
			field.setText(before);
			assertFalse(((FieldVerifier) field.getInputVerifier()).hasUnappliedText(field), before);
		});
	}

	/** A dialog without input closes without a question, whichever of the three it is. */
	@Test
	void informationDialogsWithoutInputCloseOnALanguageChange(@TempDir Path folder) throws Exception {
		Path file = folder.resolve("first.mpo");
		Project source = newProject("First", 893700L);
		source.getResourcePool().createScriptedResource().setName("First resource");
		write(source, file);
		startDesktop();
		openFiles(file);
		Project project = loaded(file);
		Robot robot = new GuiRobot();
		openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(project), false));
		openInformation(ProjectInformationDialog.class, () -> window.getGraphicManager().doProjectInformationDialog());
		// Not through the Resource Sheet, which cannot open once another language was used (#3550).
		openInformation(ResourceInformationDialog.class, () -> window.getGraphicManager().executeInformation(
			InformationSelectionResolver.InformationTarget.resource(project.getResourcePool().getResourceList().getFirst()), false));
		assertEquals(3, onEdt(() -> informationDialogs().size()));
		assertEquals(List.of(), onEdt(() -> informationDialogs().stream().flatMap(dialog -> descendants(dialog).stream())
			.filter(c -> c instanceof javax.swing.JComponent input && input.getInputVerifier() instanceof FieldVerifier verifier
				&& verifier.hasUnappliedText(input)).map(Object::toString).toList()), "an untouched field counts as input");

		changeLanguage(robot, "ja", "JP", "ja_JP", file);
		assertNoQuestion();
		assertEquals(List.of(), onEdt(MpoLocaleRebuildGuiAcceptanceTest::informationDialogs));
		assertFalse(onEdt(() -> project.getUndoController().canUndo()));
		assertEquals(List.of(), alerts.errors);
	}

	private static <T extends InformationDialog> T openInformation(Class<T> type, Runnable open) throws Exception {
		SwingUtilities.invokeAndWait(open);
		TestAwait.awaitTrue(() -> onEdt(() -> informationDialogs().stream().anyMatch(type::isInstance)),
			Duration.ofSeconds(10), type.getSimpleName() + " to open");
		T dialog = onEdt(() -> type.cast(informationDialogs().stream().filter(type::isInstance).findFirst().orElseThrow()));
		awaitInPlace(dialog);
		return dialog;
	}

	/** The window manager can still move a new window to make room for its title bar, and a click then misses its target. */
	private static void awaitInPlace(JDialog dialog) throws Exception {
		java.awt.Point[] last = { null };
		long[] since = { System.nanoTime() };
		TestAwait.awaitTrue(() -> {
			java.awt.Point place = onEdt(() -> dialog.getContentPane().getLocationOnScreen());
			if (!place.equals(last[0])) since[0] = System.nanoTime();
			last[0] = place;
			return System.nanoTime() - since[0] > 300_000_000L;
		}, Duration.ofSeconds(10), dialog.getClass().getSimpleName() + " to stay in its place");
	}

	private static List<InformationDialog> informationDialogs() {
		return java.util.Arrays.stream(Window.getWindows()).filter(InformationDialog.class::isInstance)
			.map(InformationDialog.class::cast).filter(Window::isShowing).toList();
	}

	private static JTextField nameField(Component dialog, String text) {
		return descendants(dialog).stream().filter(JTextField.class::isInstance).map(JTextField.class::cast)
			.filter(field -> field.isShowing() && field.isEditable() && text.equals(field.getText())).findFirst().orElseThrow();
	}

	private static void typeName(Robot robot, Component dialog, String before, String text) throws Exception {
		JTextField field = onEdt(() -> nameField(dialog, before));
		click(robot, screenBounds(field));
		TestAwait.awaitTrue(() -> onEdt(field::isFocusOwner), Duration.ofSeconds(10), "the name field to take the focus");
		SwingUtilities.invokeAndWait(() -> {
			field.selectAll();
			field.replaceSelection(text);
		});
	}

	private static void tab(Robot robot) {
		robot.keyPress(KeyEvent.VK_TAB);
		robot.keyRelease(KeyEvent.VK_TAB);
		robot.waitForIdle();
	}

	/** The question that belongs to {@code dialog}, as long as it shows. */
	private static JDialog question(Window dialog) {
		for (Window owned : dialog.getOwnedWindows())
			if (owned instanceof JDialog question && question.isShowing() && question.isModal()) return question;
		return null;
	}

	private static JButton buttonOf(Component root, String text) {
		return onEdt(() -> descendants(root).stream().filter(JButton.class::isInstance).map(JButton.class::cast)
			.filter(button -> button.isShowing() && text.equals(button.getText())).findFirst().orElseThrow());
	}

	/** The window of {@code project} holds the desktop focus, and nothing moves it for a while. */
	private void awaitFrontDocument(Robot robot, Project project) throws Exception {
		long[] since = { System.nanoTime() };
		try {
			TestAwait.awaitTrue(() -> {
				boolean front = onEdt(() -> {
					var manager = window.getGraphicManager();
					DocumentFrame frame = manager.getCurrentFrame();
					Window host = frame == null ? null : SwingUtilities.getWindowAncestor(frame);
					return questions().isEmpty() && frame != null && frame.getProject() == project && host != null && host.isFocused();
				});
				if (!front) since[0] = System.nanoTime();
				return !questions().isEmpty() || System.nanoTime() - since[0] > 700_000_000L;
			}, Duration.ofSeconds(15), "the front document to settle");
		} catch (AssertionError timedOut) {
			throw new AssertionError(timedOut.getMessage() + onEdt(() -> {
				DocumentFrame frame = window.getGraphicManager().getCurrentFrame();
				return "; current document " + (frame == null ? null : frame.getProject()) + ", focused window "
					+ java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow() + ", showing "
					+ java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing).toList();
			}), timedOut);
		}
		robot.waitForIdle();
	}

	/** Neither form asks through {@link Alert}, so look at what is on the screen. */
	private static void assertNoQuestion() {
		assertEquals(List.of(), questions(), "keeping the input needs no question");
	}

	private static List<String> questions() {
		return onEdt(() -> java.util.Arrays.stream(Window.getWindows())
			.filter(w -> w instanceof javax.swing.JDialog dialog && dialog.isShowing() && dialog.isModal())
			.map(w -> ((javax.swing.JDialog) w).getTitle() + " asked by " + java.util.Arrays.stream(Thread.currentThread().getStackTrace())
				.map(StackTraceElement::toString).filter(call -> call.startsWith("com.microproject")).toList()).toList());
	}

	private int nameColumn(Project project) {
		var sheet = window.getGraphicManager().getFrameForProject(project).getTopSpreadSheet();
		for (int column = 0; sheet != null && column < sheet.getColumnCount(); column++)
			if (sheet.isNameFieldColumn(column)) return column;
		return -1;
	}

	private void editNameCell(Project project, int row, String text) {
		var sheet = window.getGraphicManager().getFrameForProject(project).getTopSpreadSheet();
		int column = nameColumn(project);
		assertTrue(sheet.editCellAt(row, column));
		descendants(sheet.getEditorComponent()).stream().filter(javax.swing.text.JTextComponent.class::isInstance)
			.map(javax.swing.text.JTextComponent.class::cast).findFirst().orElseThrow().setText(text);
	}

	private TaskFormView openTaskForm(Project project) {
		return onEdt(() -> {
			DocumentFrame frame = window.getGraphicManager().getFrameForProject(project);
			frame.getTopSpreadSheet().setRowSelectionInterval(0, 0);
			frame.activateView(MenuActionConstants.ACTION_TASK_FORM);
			return taskForm(project);
		});
	}

	private TaskFormView taskForm(Project project) {
		return assertInstanceOf(TaskFormView.class,
			window.getGraphicManager().getFrameForProject(project).getActiveBottomView());
	}

	private static JTextField formField(TaskFormView form, String id) {
		return (JTextField) TaskFormFormatGuiAcceptanceTest.findField(form, id);
	}

	private JTextField paneName(Project project) {
		return (JTextField) descendants(window.getGraphicManager().getFrameForProject(project)).stream()
			.filter(c -> "informationPane.name".equals(c.getName())).findFirst().orElse(null);
	}

	private static NormalTask firstTask(Project project) {
		return (NormalTask) project.getTaskOutlineIterator().next();
	}

	private record LocalePresentation(Locale locale, Locale format, Locale display, String languageLabel,
			String shortDate, String dateTime, String number, String currency, String zone) {}

	private static LocalePresentation currentPresentation() {
		Date example = new Date(0);
		CalendarOption calendar = CalendarOption.getInstance();
		boolean previousTimeDisplay = calendar.isShowTimeInDates();
		String dateTime;
		try {
			calendar.setShowTimeInDates(true);
			dateTime = EditOption.getInstance().getDateFormat().format(example);
		} finally {
			calendar.setShowTimeInDates(previousTimeDisplay);
		}
		return new LocalePresentation(Locale.getDefault(), Locale.getDefault(Locale.Category.FORMAT),
			Locale.getDefault(Locale.Category.DISPLAY), Messages.getString("Text.Language"),
			EditOption.getInstance().getShortDateFormat().format(example), dateTime, NumberFormat.getInstance().format(1234.5),
			Money.getPreferredCurrencyCode(), TimeZone.getDefault().getID());
	}

	/** Issue #3550: the tables keep their exact columns over a language change in both directions. */
	@Test
	void tablesKeepTheirColumnsFromEnglishWithGanttVisible(@TempDir Path folder) throws Exception {
		assertTablesKeepTheirColumnsOverALanguageChange("en_US", false, folder);
	}

	@Test
	void tablesKeepTheirColumnsFromEnglishWithResourceSheetVisible(@TempDir Path folder) throws Exception {
		assertTablesKeepTheirColumnsOverALanguageChange("en_US", true, folder);
	}

	@Test
	void tablesKeepTheirColumnsFromJapaneseWithGanttVisible(@TempDir Path folder) throws Exception {
		assertTablesKeepTheirColumnsOverALanguageChange("ja_JP", false, folder);
	}

	@Test
	void tablesKeepTheirColumnsFromJapaneseWithResourceSheetVisible(@TempDir Path folder) throws Exception {
		assertTablesKeepTheirColumnsOverALanguageChange("ja_JP", true, folder);
	}

	private void assertTablesKeepTheirColumnsOverALanguageChange(String firstLocale, boolean resourceSheetShown, Path folder) throws Exception {
		Path first = folder.resolve("first.mpo");
		Path second = folder.resolve("second.mpo");
		write(newProject("First", 893500L), first);
		write(newProject("Second", 893600L), second);
		startDesktop(firstLocale);
		openFiles(first);
		var cold = columnIds(first);
		assertTrue(cold.stream().allMatch(columns -> columns.size() > 1), cold::toString);
		if (resourceSheetShown)
			SwingUtilities.invokeAndWait(() -> window.getGraphicManager().findFrameForProjectFile(first.toString())
				.activateView(MenuActionConstants.ACTION_RESOURCES));

		Robot robot = new GuiRobot();
		robot.setAutoDelay(50);
		if ("ja".equals(desktopStartLocale.getLanguage()))
			changeLanguage(robot, "en", "US", "en_US", first);
		else
			changeLanguage(robot, "ja", "JP", "ja_JP", first);
		if (resourceSheetShown) onEdt(() -> {
			var frame = window.getGraphicManager().findFrameForProjectFile(first.toString());
			assertTrue(frame.getActiveTopView() instanceof com.microproject.ui.view.views.ResourceView);
			assertEquals(cold.get(1), displayedColumnIds(frame), "resource sheet restored before any view switch");
			return null;
		});
		assertEquals(cold, columnIds(first), "the file that was open during the change");
		openFiles(second);
		assertEquals(cold, columnIds(second), "a file opened after the change");
		Project secondProject = loaded(second);
		TaskInformationDialog information = openInformation(TaskInformationDialog.class,
			() -> window.getGraphicManager().doInformationDialog(firstTask(secondProject), false));
		String localizedName = com.microproject.ui.util.FlatUiSupport.fieldLabel(Messages.getString("Field.name"));
		assertTrue(onEdt(() -> descendants(information).stream().filter(javax.swing.JLabel.class::isInstance)
			.map(javax.swing.JLabel.class::cast).anyMatch(label -> label.isShowing() && localizedName.equals(label.getText()))),
			"task information must render its current-language name label");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		TestAwait.awaitTrue(() -> onEdt(() -> !information.isShowing()), Duration.ofSeconds(10), "close task information");
		Project prior = onEdt(GraphicManager::getProject);
		assertTrue(onEdt(() -> window.getGraphicManager().doNewProjectNoDialog(null)));
		TestAwait.awaitTrue(() -> onEdt(() -> GraphicManager.getProject() != null && GraphicManager.getProject() != prior
			&& !window.getGraphicManager().getJobQueue().hasExecutingJobs()), Duration.ofSeconds(25), "new document after language change");
		assertEquals(cold, onEdt(() -> columnIds(window.getGraphicManager().getCurrentFrame())), "new document after the change");
		assertEquals(List.of(), alerts.errors);
	}

	private List<List<String>> columnIds(Path file) throws Exception {
		return onEdt(() -> columnIds(window.getGraphicManager().findFrameForProjectFile(file.toString())));
	}

	private static List<List<String>> columnIds(DocumentFrame frame) {
		frame.activateGanttView();
		var tasks = displayedColumnIds(frame);
		frame.activateView(MenuActionConstants.ACTION_RESOURCES);
		var resources = displayedColumnIds(frame);
		frame.activateGanttView();
		return List.of(tasks, resources);
	}

	private static List<String> displayedColumnIds(DocumentFrame frame) {
		var sheet = frame.getTopSpreadSheet();
		var columns = (com.microproject.ui.view.spreadsheet.SpreadSheetColumnModel) sheet.getColumnModel();
		List<String> ids = new ArrayList<>();
		for (int column = 0; column < sheet.getColumnCount(); column++)
			ids.add(columns.getFieldInViewColumn(column).getId());
		return List.copyOf(ids);
	}

	private void startDesktop() throws Exception {
		startDesktop("en_US");
	}

	private void startDesktop(String localeChoice) throws Exception {
		preference.put("locale", localeChoice);
		preference.flush();
		// The production launcher invokes this same step before it builds the frame.
		formats.applyLocalePreferences();
		desktopStartLocale = Locale.getDefault();
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		StandaloneDesktopTestSupport.start(
			() -> window = new MainRibbonFrame("microProject embedded MPO locale proof", null));
		SwingUtilities.invokeAndWait(() -> {
			if (!window.isShowing()) {
				window.setSize(1500, 760);
				window.setVisible(true);
			}
			Alert.setPresenter(alerts);
			UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
				@Override public String chooseFileName(boolean save, String name, Object parent) {
					Path target = saveTarget.get();
					return save && target != null ? target.toString() : null;
				}
			});
		});
		assertEquals(desktopStartLocale, Locale.getDefault());
	}

	private void openFiles(Path... files) throws Exception {
		for (Path file : files) {
			SwingUtilities.invokeAndWait(() -> window.getGraphicManager().openLocalProjectsSequentially(
				new String[] {file.toString()}));
			awaitOpen(file);
		}
	}

	private void awaitOpen(Path... files) throws InterruptedException {
		TestAwait.awaitTrue(() -> onEdt(() -> {
			GraphicManager manager = window.getGraphicManager();
			if (manager == null || manager.getFrameManager() == null || manager.getJobQueue().hasExecutingJobs()) return false;
			for (Path file : files) if (manager.findFrameForProjectFile(file.toString()) == null) return false;
			return true;
		}), Duration.ofSeconds(25), "both standalone MPO document frames to open");
	}

	private Project loaded(Path file) {
		return onEdt(() -> window.getGraphicManager().findFrameForProjectFile(file.toString()).getProject());
	}

	private void close(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> window.getGraphicManager().closeProject(project));
		TestAwait.awaitTrue(() -> onEdt(() -> {
			var manager = window.getGraphicManager();
			return manager.getFrameForProject(project) == null && !manager.getJobQueue().hasExecutingJobs();
		}), Duration.ofSeconds(25), "actual document closure");
	}

	private void changeLanguage(Robot robot, String language, String country, String code, Path... docs) throws Exception {
		GraphicManager old = onEdt(window::getGraphicManager);
		applyLanguage(robot, old, language, country);
		awaitRebuild(old);
		awaitOpen(docs);
		assertEquals(code, preference.get("locale", "missing"));
		assertEquals(language == null ? desktopStartLocale.getLanguage() : language,
			Locale.getDefault().getLanguage());
		assertSame(window, onEdt(() -> window.getGraphicManager().getContainer()));
	}

	/** Opens the language settings, selects a language and presses Apply. */
	private PreferencesDialogBox applyLanguage(Robot robot, GraphicManager old, String language, String country) throws Exception {
		String applyText = UsabilityStrings.text("preferences.apply");
		SwingUtilities.invokeLater(() -> new ApplicationCommandActions(old).new LocaleAction()
			.actionPerformed(new ActionEvent(window, ActionEvent.ACTION_PERFORMED, "RibbonLocale")));
		TestAwait.awaitTrue(() -> onEdt(() -> showingPreferences() != null),
			Duration.ofSeconds(15), "production Language and locale Preferences");
		PreferencesDialogBox dialog = onEdt(MpoLocaleRebuildGuiAcceptanceTest::showingPreferences);
		awaitInPlace(dialog);
		JButton apply = onEdt(() -> {
			select(dialog, language == null ? ConfigurationFile.SYSTEM_DEFAULT_LOCALE : language);
			if (country != null) select(dialog, country);
			return descendants(dialog).stream().filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> button.isShowing() && applyText.equals(button.getText())).findFirst().orElseThrow();
		});
		// Selecting a locale can still revalidate the modal dialog after the first
		// position check. Verify the actual pointer target immediately before the
		// single physical click, rather than clicking stale screen coordinates.
		var applyEvents = new java.util.concurrent.atomic.AtomicInteger();
		java.awt.event.ActionListener observed = event -> applyEvents.incrementAndGet();
		SwingUtilities.invokeAndWait(() -> apply.addActionListener(observed));
		try {
			com.microproject.ui.testsupport.WindowAcceptanceAssertions.clickComponent(robot, apply);
			assertEquals(1, applyEvents.get(), "the single physical Preferences Apply must reach its button");
		} finally {
			SwingUtilities.invokeAndWait(() -> apply.removeActionListener(observed));
		}
		return dialog;
	}

	private void awaitRebuild(GraphicManager old) throws Exception {
		TestAwait.awaitTrue(() -> onEdt(() -> window.getGraphicManager() != old
				&& window.getGraphicManager().getFrameManager() != null
				&& GraphicManager.getLastWorkspace() == null),
			Duration.ofSeconds(25), "actual Preferences Apply to rebuild through StartupFactory");
	}

	private static PreferencesDialogBox showingPreferences() {
		for (Window open : Window.getWindows()) if (open instanceof PreferencesDialogBox dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static void select(Component root, String choice) {
		for (Component component : descendants(root)) {
			if (component instanceof JComboBox<?> combo && combo.isShowing()) {
				for (int i = 0; i < combo.getItemCount(); i++)
					if (choice.equals(String.valueOf(combo.getItemAt(i)))) {
						combo.setSelectedIndex(i);
						return;
					}
			}
		}
		throw new AssertionError("Missing locale option: " + choice);
	}

	private static List<Component> descendants(Component component) {
		var result = new ArrayList<Component>();
		result.add(component);
		if (component instanceof Container container)
			for (Component child : container.getComponents()) result.addAll(descendants(child));
		return result;
	}

	private static Fixture makeFixture(Path folder, String label, long id) throws Exception {
		Files.createDirectories(folder);
		Path childPath = folder.resolve("child.mpo");
		Path poolPath = folder.resolve("shared.mpo");
		Path masterPath = folder.resolve("master-" + id + ".mpo");
		Project child = newProject(label + " child", id + 1);
		Project pool = newProject(label + " pool", id + 2);
		pool.getResourcePool().createScriptedResource().setName(label + " shared resource");
		Project master = newProject(label + " master", id);
		write(child, childPath);
		write(pool, poolPath);
		var reference = new DefaultSubProj(master, child.getUniqueId());
		reference.setName(label + " embedded child reference");
		reference.setReferenceId(java.util.UUID.nameUUIDFromBytes(label.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
		reference.setSubprojectFile(childPath.toString());
		master.connectTask(reference);
		master.addToDefaultOutline(null, NodeFactory.getInstance().createNode(reference));
		master.setSharedResourcePoolFile(poolPath.toString());
		master.setSharedResourcePoolProjectId(pool.getUniqueId());
		write(master, masterPath);
		byte[] childBytes = Files.readAllBytes(childPath);
		byte[] poolBytes = Files.readAllBytes(poolPath);
		// The archive itself, not the author's source directory, must support reopening.
		Files.delete(childPath);
		Files.delete(poolPath);
		Files.setLastModifiedTime(masterPath, FileTime.fromMillis(1_000_000_000_000L));
		return new Fixture(masterPath, Files.readAllBytes(masterPath), Files.getLastModifiedTime(masterPath),
			childBytes, poolBytes, reference.getReferenceId(), pool.getUniqueId());
	}

	private static Project newProject(String name, long id) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(name + " resources", undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setUniqueId(id);
		project.setName(name);
		project.setLocal(true);
		project.setMaster(true);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName(name + " task");
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		return project;
	}

	private static void write(Project project, Path target) throws Exception {
		project.setFileName(target.toString());
		MpoFileImporter writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(target.toString());
		writer.exportFile();
	}

	private static Paths assetPaths(Project project) {
		return onEdt(() -> {
			for (var tasks = project.getTaskOutlineIterator(); tasks.hasNext();)
				if (tasks.next() instanceof SubProj link)
					return new Paths(Path.of(link.getSubprojectFile()), Path.of(project.getSharedResourcePoolFile()),
						link.getReferenceId(), project.getSharedResourcePoolProjectId());
			throw new AssertionError("Fixture has no embedded child in its master");
		});
	}

	private static Paths checkedAssets(Project project, Fixture fixture) throws IOException {
		Paths paths = assetPaths(project);
		assertTrue(Files.isRegularFile(paths.child()), paths.toString());
		assertTrue(Files.isRegularFile(paths.pool()), paths.toString());
		assertArrayEquals(fixture.child(), Files.readAllBytes(paths.child()));
		assertArrayEquals(fixture.pool(), Files.readAllBytes(paths.pool()));
		assertEquals(fixture.referenceId(), paths.referenceId());
		assertEquals(fixture.poolId(), paths.poolId());
		return paths;
	}

	private record Paths(Path child, Path pool, String referenceId, long poolId) {}
	private record Fixture(Path path, byte[] bytes, FileTime modified, byte[] child, byte[] pool, String referenceId, long poolId) {
		void assertOriginalUnchanged() throws IOException {
			assertArrayEquals(bytes, Files.readAllBytes(path));
			assertEquals(modified, Files.getLastModifiedTime(path));
		}
	}

	private static final class Alerts implements AlertPresenter {
		final List<Object> errors = new CopyOnWriteArrayList<>();
		final List<Object> warnings = new CopyOnWriteArrayList<>();
		volatile int answer = Alert.YES_OPTION;
		volatile int prompts;
		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { errors.add(message); }
		@Override public int confirmYesNo(Object message) { return confirm(message); }
		@Override public int confirm(Object message) { prompts++; return answer; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { warn(message, parent); }
	}
}
