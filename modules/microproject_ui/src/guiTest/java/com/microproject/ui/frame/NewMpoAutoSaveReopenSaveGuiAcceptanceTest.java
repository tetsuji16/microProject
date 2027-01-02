/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.i18n.Messages;
import com.microproject.application.AutoRecoveryStore;
import com.microproject.configuration.Configuration;
import com.microproject.configuration.Init;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.job.JobQueue;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.session.SessionFactory;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.util.Alert;
import com.microproject.util.Environment;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiServices;
import com.microproject.view.configuration.CellStyles;

/**
 * Issue #2719: the reporter's steps on a newly created MPO, with the automatic recovery
 * snapshot taken between the lag edit and the final Ctrl+S, must still save normally.
 */
class NewMpoAutoSaveReopenSaveGuiAcceptanceTest {
	private static final long DAY = 8L * 3_600_000L;
	@TempDir Path files;
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private boolean previousClientSide;
	private UiServices.FileChooserProvider previousChooser;
	private JobQueue previousJobQueue;
	private RibbonDisplayMode previousRibbonMode;
	private boolean environmentCaptured;

	@Test
	void autoSaveBetweenLagEditAndCtrlSKeepsTheSaveNormal() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Path mpo = files.resolve("repro.mpo");
		createWindow("microProject — #2719 new MPO autosave acceptance");
		installChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);

		// 1. A new project, not a copy of an earlier MPO: two tasks, then the first Ctrl+S.
		Project created = createLocalProject();
		DocumentFrame frame = awaitFrame(created);
		SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
		editCell(robot, sheet, 0, "Field.name", "Planning");
		editCell(robot, sheet, 0, "Field.duration", "3");
		editCell(robot, sheet, 1, "Field.name", "Implementation");
		editCell(robot, sheet, 1, "Field.duration", "1");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> task(created, "Implementation") != null),
			"the second task was not created from the sheet");
		pressCtrl(robot, KeyEvent.VK_S);
		awaitSaved(created, mpo);
		closeProject(robot, created);

		// 2. Reopen, set predecessor 1, Ctrl+S, close and reopen.
		Project second = openThroughBackstage(robot, mpo);
		sheet = onEdt(() -> manager.getFrameForProject(second).getTopSpreadSheet());
		editCell(robot, sheet, rowOf(sheet, second, "Implementation"), "Field.predecessors", "1");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> dependency(second) != null),
			"predecessor 1 did not link the tasks");
		pressCtrl(robot, KeyEvent.VK_S);
		awaitSaved(second, mpo);
		closeProject(robot, second);

		// 3. Reopen, change the link to 1FS+1d, Ctrl+Z, Ctrl+Y.
		Project third = openThroughBackstage(robot, mpo);
		SpreadSheet thirdSheet = onEdt(() -> manager.getFrameForProject(third).getTopSpreadSheet());
		editCell(robot, thirdSheet, rowOf(thirdSheet, third, "Implementation"), "Field.predecessors", "1FS+1d");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> lag(third) == DAY), "1FS+1d did not set a one-day lag");
		long laggedStart = onEdt(() -> task(third, "Implementation").getStart());
		pressCtrl(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> lag(third) == 0L), "Ctrl+Z did not undo the lag");
		pressCtrl(robot, KeyEvent.VK_Y);
		try {
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> lag(third) == DAY), "Ctrl+Y did not redo the lag");
		} catch (AssertionError notRedone) {
			throw new AssertionError(notRedone.getMessage() + "; " + onEdt(() -> {
				var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
				var undo = third.getUndoController();
				return "lag=" + lag(third) + " canUndo=" + undo.canUndo() + " canRedo=" + undo.canRedo()
					+ " undo=" + undo.getUndoNames(5) + " redo=" + undo.getRedoNames(5) + " active=" + window.isActive()
					+ " focusOwner=" + focus.getFocusOwner()
					+ " status=" + manager.getCurrentFrame().statusBar.historyFeedbackLabel().getText() + " dialog=";
			}) + visibleDialogText(), notRedone);
		}
		assertEquals(laggedStart, (long) onEdt(() -> task(third, "Implementation").getStart()));

		// 4. AutoSave fires while the lag is unsaved: the same call its timer makes.
		autoSaveNow(third);

		// 5. Percent work complete 50 on the first task, then Ctrl+S.
		editCell(robot, thirdSheet, rowOf(thirdSheet, third, "Planning"), "Field.percentWorkComplete", "50");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> task(third, "Planning").getPercentWorkComplete() == 0.5d),
			"50% work complete did not commit");
		pressCtrl(robot, KeyEvent.VK_S);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !third.needsSaving() || conflictCopy(mpo) != null
			|| visibleDialog() != null), "the final Ctrl+S did not finish");
		// Read the outcome before asserting, so a failure says what the original MPO kept.
		Path copy = conflictCopy(mpo);
		String dialog = visibleDialogText();
		Project reloaded;
		try (var in = Files.newInputStream(mpo)) { reloaded = new MpoFileImporter().loadProject(in); }
		double percent = task(reloaded, "Planning").getPercentWorkComplete();
		long reloadedLag = lag(reloaded);
		long successorStart = task(reloaded, "Implementation").getStart();
		String outcome = "original MPO percent=" + percent + ", lag=" + reloadedLag + "ms (want " + DAY
			+ "), successor start " + (successorStart == laggedStart ? "kept" : "not kept")
			+ "; recovery copy=" + (copy == null ? "none" : copy.getFileName()) + "; dialog=" + dialog;
		assertEquals(null, copy, "the normal save wrote a recovery copy instead of the MPO: " + outcome);
		assertEquals(null, dialog, "the normal save showed a dialog: " + outcome);
		assertFalse(onEdt(third::needsSaving), "the project must be saved: " + outcome);
		assertEquals(0.5d, percent, 1e-9, outcome);
		assertEquals(DAY, reloadedLag, outcome);
		assertEquals(laggedStart, successorStart, outcome);
		closeProject(robot, third);
	}

	@Test
	void completedWorkSurvivesUndoReentryAndMpoReopen() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Path mpo = files.resolve("repro.mpo");
		createWindow("microProject #2828");
		installChooser(mpo);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		Project project = createLocalProject();
		DocumentFrame frame = awaitFrame(project);
		SpreadSheet sheet = onEdt(frame::getTopSpreadSheet);
		editCell(robot, sheet, 0, "Field.name", "Implementation");
		editCell(robot, sheet, 0, "Field.duration", "3");
		NormalTask taskUnderTest = onEdt(() -> task(project, "Implementation"));
		long finish = onEdt(taskUnderTest::getEnd);
		onEdt(() -> {
			taskUnderTest.saveCurrentToSnapshot(Integer.valueOf(0));
			return null;
		});
		for (int attempt = 0; attempt < 2; attempt++) {
			editCell(robot, sheet, 0, "Field.percentWorkComplete", "100");
			GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> taskUnderTest.getActualFinish() == finish
				&& taskUnderTest.getPercentWorkComplete() == 1d
				&& com.microproject.ui.util.GanttProgress.ratioForObject(taskUnderTest) == 1d),
				"work completion did not reach the scheduled finish");
			for (boolean visible : new boolean[] { false, true }) {
				onEdt(() -> {
					var view = frame.getGanttView();
					view.setBaselineVisible(visible);
					assertEquals(visible, view.isBaselineVisible());
					assertEquals(finish, taskUnderTest.getBaselineFinishOrZero());
					assertEquals(1d, com.microproject.ui.util.GanttProgress.ratioForObject(taskUnderTest));
					return null;
				});
			}
			if (attempt == 0) {
				pressCtrl(robot, KeyEvent.VK_Z);
				GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> taskUnderTest.getActualFinish() == 0L
					&& taskUnderTest.getPercentWorkComplete() == 0d && taskUnderTest.getPercentComplete() == 0d),
					"Undo did not restore the unstarted task");
			}
		}
		pressCtrl(robot, KeyEvent.VK_S);
		awaitSaved(project, mpo);
		closeProject(robot, project);
		Project reopened = openThroughBackstage(robot, mpo);
		NormalTask saved = onEdt(() -> task(reopened, "Implementation"));
		assertEquals(finish, (long) onEdt(saved::getActualFinish));
		assertEquals(1d, (double) onEdt(saved::getPercentWorkComplete));
		assertEquals(1d, (double) onEdt(() -> com.microproject.ui.util.GanttProgress.ratioForObject(saved)));
		closeProject(robot, reopened);
	}

	private Project createLocalProject() throws Exception {
		return onEdt(() -> {
			var existing = new java.util.ArrayList<String>();
			com.microproject.model.task.ProjectFactory.getInstance().getPortfolio().forProjects(p ->
				existing.add(p.getName() + "#" + p.getUniqueId() + " dirty=" + p.needsSaving()));
			System.out.println("#4259 before createLocalProject portfolio=" + existing);
			var options = new HashMap<String, Object>();
			options.put("updateViewClosure", (java.util.function.Consumer<Object>) form -> {
				((ProjectDialog.Form) form).setName("repro");
				((ProjectDialog.Form) form).setLocal(true);
			});
			assertTrue(manager.doNewProjectNoDialog(options), "the New Project route did not create a project");
			return manager.getCurrentFrame().getProject();
		});
	}

	@AfterEach
	void disposeApplication() throws Exception {
		if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
		if (window != null) SwingUtilities.invokeAndWait(() -> {
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.dispose();
		});
		if (environmentCaptured) {
			Alert.setPresenter(null);
			Environment.setNewLook(previousNewLook);
			Environment.setClientSide(previousClientSide);
			UiServices.setFileChooserProvider(previousChooser);
			SessionFactory.getInstance().setJobQueue(previousJobQueue);
			RibbonDisplayPreferences.save(previousRibbonMode);
			UiDispatch.setDispatcher(null);
		}
	}

	private void createWindow(String title) throws Exception {
		previousNewLook = Environment.isNewLook();
		previousClientSide = Environment.isClientSide();
		previousChooser = UiServices.getFileChooserProvider();
		previousJobQueue = SessionFactory.getInstance().getJobQueue();
		previousRibbonMode = RibbonDisplayPreferences.load();
		environmentCaptured = true;
		Environment.setClientSide(true);
		Environment.setNewLook(true);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		Alert.setPresenter(new SwingAlertPresenter());
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Init.initialize();
		assertNotNull(CellStyles.getInstance());
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame(title, null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
			window.setSize(1400, 760);
			window.setLocationByPlatform(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isShowing), "GUI acceptance window did not show");
	}

	private static void installChooser(Path mpo) {
		UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
			@Override public String chooseFileName(boolean save, String selectedFileName, Object parent) {
				return mpo.toString();
			}
			@Override public List<String> chooseFileNames(boolean save, String selectedFileName, Object parent) {
				return List.of(mpo.toString());
			}
		});
	}

	private DocumentFrame awaitFrame(Project project) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			DocumentFrame frame = manager.getFrameForProject(project);
			return frame != null && frame.getTopSpreadSheet() != null && frame.getTopSpreadSheet().isShowing();
		}), "the project window did not show its task sheet");
		return onEdt(() -> manager.getFrameForProject(project));
	}

	private void awaitSaved(Project project, Path mpo) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !project.needsSaving() || visibleDialog() != null),
			"Ctrl+S did not save the MPO");
		assertEquals(null, visibleDialogText(), "Ctrl+S showed a dialog");
		assertTrue(Files.isRegularFile(mpo));
		assertEquals(mpo.toString(), onEdt(project::getFileName));
	}

	private Project openThroughBackstage(Robot robot, Path mpo) throws Exception {
		clickFileTab(robot);
		clickNamed(robot, "officeBackstageNav-open");
		clickNamed(robot, "officeBackstageCommand-RibbonOpenProject");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> {
			DocumentFrame frame = manager.findFrameForProjectFile(mpo.toString());
			if (frame == null || frame.getProject() == null || frame.getTopSpreadSheet() == null) return false;
			return task(frame.getProject(), "Implementation") != null && frame.getTopSpreadSheet().isShowing();
		}), "File/Open did not show the saved MPO");
		return onEdt(() -> manager.findFrameForProjectFile(mpo.toString()).getProject());
	}

	private void closeProject(Robot robot, Project project) throws Exception {
		clickFileTab(robot);
		clickNamed(robot, "officeBackstageNav-close");
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> manager.getFrameForProject(project) == null
			&& !portfolioContains(project)),
			"File/Close did not remove the saved project from both its window and Portfolio");
		assertFalse(onEdt(() -> portfolioContains(project)), "closed project remained registered");
	}

	private static boolean portfolioContains(Project owner) {
		var found = new java.util.concurrent.atomic.AtomicBoolean();
		com.microproject.model.task.ProjectFactory.getInstance().getPortfolio().forProjects(project -> {
			if (project == owner) found.set(true);
		});
		return found.get();
	}

	/** Runs the recovery snapshot that the AutoSave timer runs, and waits until it is published. */
	private void autoSaveNow(Project project) throws Exception {
		AutoRecoveryManager recovery = (AutoRecoveryManager) field(GraphicManager.class, manager, "autoRecoveryManager");
		AutoRecoveryStore store = (AutoRecoveryStore) field(AutoRecoveryManager.class, recovery, "store");
		boolean wasEnabled = onEdt(recovery::isEnabled);
		int before = store.listRecoverable().size();
		try {
			if (!wasEnabled) SwingUtilities.invokeAndWait(() -> recovery.setEnabled(true));
			else SwingUtilities.invokeAndWait(recovery::saveDirtyProjects);
			GuiAcceptanceSupport.await(() -> {
				try { return store.listRecoverable().size() > before; }
				catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
			}, "the AutoSave recovery snapshot was not published");
		} finally {
			if (!wasEnabled) SwingUtilities.invokeAndWait(() -> recovery.setEnabled(false));
		}
		assertTrue(onEdt(project::needsSaving), "a recovery snapshot must not mark the MPO saved");
	}

	private static Object field(Class<?> type, Object owner, String name) throws Exception {
		var field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field.get(owner);
	}

	/** Selects the cell with the mouse, starts editing with F2, pastes the text and commits with Enter. */
	private void editCell(Robot robot, SpreadSheet sheet, int row, String fieldId, String text) throws Exception {
		int column = onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			return sheet.convertColumnIndexToView(model.getModelColumnForField(Configuration.getFieldFromId(fieldId)));
		});
		assertTrue(column >= 0, fieldId + " is not shown in the task sheet");
		activateWindow(robot);
		Point point = onEdt(() -> {
			Rectangle cell = sheet.getCellRect(row, column, true);
			sheet.scrollRectToVisible(cell);
			Rectangle visible = cell.intersection(sheet.getVisibleRect());
			assertTrue(visible.width > 4 && visible.height > 4, fieldId + " cell is not visible");
			Point origin = sheet.getLocationOnScreen();
			return new Point(origin.x + visible.x + visible.width / 2, origin.y + visible.y + visible.height / 2);
		});
		GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(robot);
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "select " + fieldId);
		assertEquals(row, onEdt(sheet::getSelectedRow), "the click must select row " + row + " for " + fieldId
			+ " (column " + onEdt(sheet::getSelectedColumn) + ", wanted " + column + ")");
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> sheet.isEditing() && editorText(sheet) != null),
			"F2 did not start editing " + fieldId);
		SwingUtilities.invokeAndWait(() -> Toolkit.getDefaultToolkit().getSystemClipboard()
			.setContents(new StringSelection(text), null));
		pressCtrl(robot, KeyEvent.VK_A);
		pressCtrl(robot, KeyEvent.VK_V);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> text.equals(editorText(sheet).getText())),
			"the editor did not receive " + text + " for " + fieldId);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> !sheet.isEditing()), fieldId + " edit did not commit");
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "commit " + fieldId);
		if ("Field.predecessors".equals(fieldId)) closeSeparateLockWarning();
	}

	/**
	 * A committed predecessor edit can still show the false "collaboration lock is busy" warning
	 * tracked separately in #2718. Close only that warning so this test reaches the save that #2719
	 * is about; any other dialog stays open and fails the next save check.
	 */
	private static void closeSeparateLockWarning() throws Exception {
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
		while (System.nanoTime() < deadline) {
			boolean closed = onEdt(() -> {
				JDialog dialog = visibleDialog();
				if (dialog == null) return false;
				StringBuilder text = new StringBuilder();
				collectText(dialog.getContentPane(), text);
				if (!text.toString().contains(Messages.getString("Collaboration.LockBusy"))) return false;
				javax.swing.JButton button = firstButton(dialog.getContentPane());
				assertNotNull(button, "the lock warning has no button");
				button.doClick();
				return true;
			});
			if (closed) {
				GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> visibleDialog() == null), "the lock warning did not close");
				return;
			}
			Thread.sleep(50);
		}
	}

	private static javax.swing.JButton firstButton(Component component) {
		if (component instanceof javax.swing.JButton button) return button;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				javax.swing.JButton found = firstButton(child);
				if (found != null) return found;
			}
		return null;
	}

	private static JTextComponent editorText(SpreadSheet sheet) {
		Component editor = sheet.getEditorComponent();
		if (editor instanceof NameCellComponent name) return name.getTextComponent() instanceof JTextComponent text ? text : null;
		return firstText(editor);
	}

	private static JTextComponent firstText(Component component) {
		if (component instanceof JTextComponent text) return text;
		if (component instanceof Container container)
			for (Component child : container.getComponents()) {
				JTextComponent found = firstText(child);
				if (found != null) return found;
			}
		return null;
	}

	private static int rowOf(SpreadSheet sheet, Project project, String name) throws Exception {
		return onEdt(() -> {
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			for (int row = 0; row < sheet.getRowCount(); row++) {
				var node = model.getNodeForDisplayRow(row);
				if (node != null && node.getImpl() instanceof Task task && name.equals(task.getName())) return row;
			}
			throw new AssertionError(name + " is not shown in " + project.getName());
		});
	}

	private static NormalTask task(Project project, String name) {
		for (Object value : project.getTaskList())
			if (value instanceof NormalTask task && name.equals(task.getName())) return task;
		return null;
	}

	private static Dependency dependency(Project project) {
		NormalTask successor = task(project, "Implementation");
		if (successor == null || successor.getPredecessorList().size() != 1) return null;
		return (Dependency) successor.getPredecessorList().iterator().next();
	}

	private static long lag(Project project) {
		Dependency dependency = dependency(project);
		assertNotNull(dependency, "the tasks are not linked");
		return com.microproject.datatype.Duration.millis(dependency.getLag());
	}

	private static Path conflictCopy(Path mpo) {
		try (var listed = Files.list(mpo.getParent())) {
			return listed.filter(path -> path.getFileName().toString().contains(".conflict-")).findFirst().orElse(null);
		} catch (java.io.IOException failure) {
			throw new java.io.UncheckedIOException(failure);
		}
	}

	private static JDialog visibleDialog() {
		for (Window candidate : Window.getWindows())
			if (candidate instanceof JDialog dialog && dialog.isShowing() && dialog.isModal()) return dialog;
		return null;
	}

	private static String visibleDialogText() throws Exception {
		return onEdt(() -> {
			JDialog dialog = visibleDialog();
			if (dialog == null) return null;
			StringBuilder text = new StringBuilder(String.valueOf(dialog.getTitle()));
			collectText(dialog.getContentPane(), text);
			return text.toString();
		});
	}

	private static void collectText(Component component, StringBuilder text) {
		if (component instanceof javax.swing.JLabel label && label.getText() != null) text.append(" | ").append(label.getText());
		if (component instanceof JTextComponent area && area.getText() != null) text.append(" | ").append(area.getText());
		if (component instanceof javax.swing.JOptionPane pane) text.append(" | ").append(pane.getMessage());
		if (component instanceof Container container)
			for (Component child : container.getComponents()) collectText(child, text);
	}

	private void clickFileTab(Robot robot) throws Exception {
		Component tab = onEdt(() -> findText(window.getRibbonPanel(), "File", "ファイル"));
		assertNotNull(tab, "File tab is missing");
		click(robot, tab);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> named(window, "officeBackstageView") != null),
			"File tab did not open Backstage");
	}

	private void clickNamed(Robot robot, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(() -> named(window, name) instanceof AbstractButton button
			&& button.isShowing() && button.isEnabled()), "Backstage command is not visible and enabled: " + name);
		click(robot, onEdt(() -> named(window, name)));
	}

	private void click(Robot robot, Component component) throws Exception {
		activateWindow(robot);
		Point point = onEdt(() -> {
			Rectangle bounds = component.getBounds();
			Point origin = component.getLocationOnScreen();
			return new Point(origin.x + Math.max(2, bounds.width / 2), origin.y + Math.max(2, bounds.height / 2));
		});
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "physical click " + component.getName());
	}

	private void activateWindow(Robot robot) throws Exception {
		SwingUtilities.invokeAndWait(window::toFront);
		GuiAcceptanceSupport.await(() -> onEdtUnchecked(window::isActive), "application window did not activate");
		robot.waitForIdle();
	}

	private static void pressCtrl(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
	}

	private static Component named(Component root, String name) {
		if (root == null) return null;
		if (name.equals(root.getName())) return root;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = named(child, name);
				if (found != null) return found;
			}
		return null;
	}

	private static Component findText(Component root, String... labels) {
		if (root instanceof AbstractButton button && button.getText() != null
				&& java.util.Arrays.stream(labels).anyMatch(label -> label.equalsIgnoreCase(button.getText().trim()))) return button;
		if (root instanceof Container container)
			for (Component child : container.getComponents()) {
				Component found = findText(child, labels);
				if (found != null) return found;
			}
		return null;
	}

	private static boolean onEdtUnchecked(Callable<Boolean> action) {
		try { return onEdt(action); }
		catch (Exception failure) { throw new IllegalStateException("Could not inspect Swing state on EDT", failure); }
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		FutureTask<T> task = new FutureTask<>(action);
		SwingUtilities.invokeLater(task);
		try {
			return task.get(20, TimeUnit.SECONDS);
		} catch (java.util.concurrent.TimeoutException timeout) {
			// Never send a second event to an EDT which might already be blocked.
			String stacks = Thread.getAllStackTraces().entrySet().stream()
				.filter(entry -> entry.getKey().getName().startsWith("AWT-EventQueue")
					|| java.util.Arrays.stream(entry.getValue()).anyMatch(frame ->
						frame.getClassName().startsWith("com.microproject.job.")
						|| frame.getClassName().contains("AutoRecoveryManager")
						|| frame.getClassName().contains("ProjectFactory")))
				.map(entry -> entry.getKey().getName() + " " + entry.getKey().getState() + ":\n"
					+ java.util.Arrays.stream(entry.getValue()).map(String::valueOf)
						.collect(java.util.stream.Collectors.joining("\n  ")))
				.collect(java.util.stream.Collectors.joining("\n"));
			FutureTask<String> windowState = new FutureTask<>(() -> {
				var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager();
				var windows = java.util.Arrays.stream(Window.getWindows()).filter(Window::isShowing)
					.map(w -> w.getClass().getName() + " active=" + w.isActive()
						+ " bounds=" + w.getBounds()
						+ (w instanceof java.awt.Dialog d ? " modal=" + d.isModal() + " title=" + d.getTitle()
							: w instanceof java.awt.Frame f ? " title=" + f.getTitle() : ""))
					.toList();
				JobQueue queue = SessionFactory.getInstance().getJobQueue();
				return "activeWindow=" + focus.getActiveWindow() + ", focusOwner=" + focus.getFocusOwner()
					+ ", windows=" + windows + ", queue=" + (queue == null ? "none" :
						queue.getName() + " executing=" + queue.hasExecutingJobs());
			});
			Thread diagnostic = new Thread(windowState, "GUI-timeout-snapshot");
			diagnostic.setDaemon(true);
			diagnostic.start();
			String state;
			try {
				state = windowState.get(1, TimeUnit.SECONDS);
			} catch (java.util.concurrent.TimeoutException unavailable) {
				state = "window/job snapshot unavailable within one second";
			} catch (java.util.concurrent.ExecutionException unavailable) {
				state = "window/job snapshot failed: " + unavailable.getCause().getClass().getName();
			}
			throw new AssertionError("EDT operation timed out after 20 seconds; " + state + "\n" + stacks, timeout);
		}
	}
}
