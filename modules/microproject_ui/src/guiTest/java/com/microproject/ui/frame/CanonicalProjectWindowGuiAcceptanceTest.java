/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.util.SwingUiDispatcher.callAndWait;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.Component;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.awt.im.InputContext;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import javax.swing.JTextField;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.FieldDictionary;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.ui.frame.workspace.FrameManager;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.editor.DependencySuggestionSupport;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.options.CalendarOption;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** GUI-MSP-WINDOW-06: canonical aliases focus an existing document instead of opening a duplicate. */
class CanonicalProjectWindowGuiAcceptanceTest {
	private MainRibbonFrame window;
	private FrameManager frameManager;
	private GraphicManager graphicManager;
	private Path file;
	private boolean previousNewLook;
	private Runnable restoreHiddenFilter;

	@AfterEach
	void closeWindow() throws Exception {
		if (restoreHiddenFilter != null) SwingUtilities.invokeAndWait(restoreHiddenFilter);
		if (graphicManager != null) SwingUtilities.invokeAndWait(() -> graphicManager.cleanUp());
		if (window != null) SwingUtilities.invokeAndWait(() -> window.dispose());
		if (file != null) Files.deleteIfExists(file);
		Environment.setNewLook(previousNewLook);
	}

	@Test
	void robotFocusesTheExistingFrameForAnEquivalentCanonicalPath() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		file = Files.createTempFile("canonical-window-", ".mpo");
		Project first = project("Canonical project", file.toRealPath().toString());
		Project alias = project("Duplicate object must not create a frame", file.getParent().resolve(".").resolve(file.getFileName()).toString());
		first.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(first.getFileName()));
		alias.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(alias.getFileName()));
		DocumentFrame[] frames = new DocumentFrame[2];
		GraphicManager[] managers = new GraphicManager[1];
		int[] existingFrameCount = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — Canonical project-window GUI acceptance", null);
			GraphicManager manager = new GraphicManager(window);
			graphicManager = manager;
			managers[0] = manager;
			window.setGraphicManager(manager);
			manager.initView();
			frameManager = manager.getFrameManager();
			existingFrameCount[0] = frameManager.getAllFrames().size();
			frames[0] = manager.addProjectFrame(first);
			frames[1] = manager.addProjectFrame(alias);
			window.setSize(920, 560);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && frames[0].isShowing(), "canonical project frame did not become visible");
		assertSame(frames[0], frames[1], "equivalent project paths created separate document frames: first="
				+ frames[0].getProject().getFileName() + ", alias=" + alias.getFileName());
		assertSame(frames[0], managers[0].getCurrentFrame());
		assertEquals(existingFrameCount[0] + 1, frameManager.getAllFrames().size());
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		capture(robot);
	}

	@Test
	void fullRibbonWindowShowsAnEmptyTaskBetweenTwoTasks() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		file = Files.createTempFile("empty-middle-task-", ".mpo");
		Project project = project("Empty middle task", file.toRealPath().toString());
		// Match issue #451: the empty row is inserted between rows 9 and 10.
		NormalTask[] tasks = new NormalTask[15];
		long[] durationsInDays = {10, 10, 10, 10, 10, 10, 4, 10, 1, 0, 70, 10, 10, 10, 10};
		for (int index = 1; index <= tasks.length; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName(switch (index) {
				case 7 -> "Obtain building permit";
				case 8 -> "Submit preliminary plans";
				case 9 -> "Submit monthly reports";
				case 10 -> "";
				case 11 -> "Long Lead Procurement";
				default -> "Task " + index;
			});
			task.getCurrentSchedule().setStart(project.getStart());
			task.setDuration(durationsInDays[index - 1] * CalendarOption.getInstance().getMillisPerDay());
			tasks[index - 1] = task;
			if (index > 1 && index != 10) {
				int predecessorIndex = index == 11 ? 9 : index - 1;
				DependencyService.getInstance().newDependency(tasks[predecessorIndex - 1], task,
					DependencyType.FS, 0L, project);
			}
		}
		project.recalculate();
		assertTrue(tasks[0] != null && !tasks[0].isManuallyScheduled(), "new tasks default to automatic scheduling");
		assertEquals(4 * CalendarOption.getInstance().getMillisPerDay(), tasks[6].getDuration());
		assertEquals(70 * CalendarOption.getInstance().getMillisPerDay(), tasks[10].getDuration());
		assertEquals(1, tasks[8].getPredecessorList().size());
		assertEquals(0, tasks[9].getPredecessorList().size(), "the inserted empty row must not own a dependency");
		assertEquals(1, tasks[10].getPredecessorList().size());
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — empty middle task GUI acceptance", null);
			graphicManager = new GraphicManager(window);
			window.setGraphicManager(graphicManager);
			graphicManager.initView();
			graphicManager.addProjectFrame(project);
			window.setSize(1120, 700);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && graphicManager.getCurrentFrame() != null,
			"full ribbon project window did not become visible");
		SwingUtilities.invokeAndWait(() -> {
			var frame = graphicManager.getCurrentFrame();
			for (int i = 0; i < 3; i++) frame.doZoomIn();
			if (frame != null && frame.getActiveSpreadSheet() != null) {
				frame.getActiveSpreadSheet().getColumnModel().getColumn(2).setPreferredWidth(95);
				frame.getActiveSpreadSheet().getColumnModel().getColumn(2).setWidth(95);
				int lastColumn = frame.getActiveSpreadSheet().getColumnModel().getColumnCount() - 1;
				frame.getActiveSpreadSheet().getColumnModel().getColumn(lastColumn).setPreferredWidth(75);
				frame.getActiveSpreadSheet().getColumnModel().getColumn(lastColumn).setWidth(75);
			}
		});
		SwingUtilities.invokeAndWait(() -> {
			SpreadSheet sheet = graphicManager.getCurrentFrame().getActiveSpreadSheet();
			assertNotNull(sheet, "the task sheet must be active");
			int nameColumn = findNameColumn(sheet);
			assertTrue(nameColumn >= 0, "the name column must be visible");
			int before = findTaskRow(sheet, tasks[8]);
			int empty = findTaskRow(sheet, tasks[9]);
			int after = findTaskRow(sheet, tasks[10]);
			assertTrue(before >= 0, "the task before the empty row must be listed");
			assertEquals(before + 1, empty, "the empty task must keep its own row between its neighbours");
			assertEquals(empty + 1, after, "the task after the empty row must follow it directly");
			assertEquals("Submit monthly reports", sheet.getValueAt(before, nameColumn));
			assertEquals("", sheet.getValueAt(empty, nameColumn), "the empty task row must render a blank name");
			assertEquals("Long Lead Procurement", sheet.getValueAt(after, nameColumn));
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		robot.delay(700);
		capture(robot, "issue451-matched-dependencies-v2.png");
	}

	@Test
	void robotCtrlDeleteClearsSelectedFieldWithoutDeletingItsTaskAndSupportsUndoRedo() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Project project = project("Ctrl Delete", null);
		NormalTask task = project.createScriptedTask();
		task.setName("Clear with Ctrl Delete");
		List<NormalTask> filtered = new ArrayList<>();
		for (String name : List.of("A", "B", "C", "Hidden")) {
			NormalTask extra = project.createScriptedTask();
			extra.setName(name);
			filtered.add(extra);
		}
		DocumentFrame[] document = new DocumentFrame[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		int[] taskCell = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — Ctrl Delete GUI acceptance", null);
			graphicManager = new GraphicManager(window);
			window.setGraphicManager(graphicManager);
			graphicManager.initView();
			document[0] = graphicManager.addProjectFrame(project);
			window.setSize(920, 560);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && document[0].isShowing(), "project document did not become visible");
		awaitTaskNameCell(document[0], task, sheets, taskCell);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = sheets[0].getCellRect(taskCell[0], taskCell[1], true));
		java.awt.Point point = sheets[0].getLocationOnScreen();
		robot.mouseMove(point.x + bounds[0].x + Math.max(2, bounds[0].width / 2),
			point.y + bounds[0].y + Math.max(2, bounds[0].height / 2));
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		// A task-table click intentionally selects the full task row. Narrow the
		// spreadsheet selection back to the clicked field before exercising the
		// physical global shortcut, matching MSP's "selected field" contract.
		SwingUtilities.invokeAndWait(() -> {
			sheets[0].changeSelection(taskCell[0], taskCell[1], false, false);
			sheets[0].requestFocusInWindow();
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_DELETE);
		robot.keyRelease(KeyEvent.VK_DELETE);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(task.getName()), "physical Ctrl+Delete did not clear the selected Name field");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(task, ((SpreadSheetModel) sheets[0].getModel()).getNodeForDisplayRow(taskCell[0]).getImpl());
			assertEquals("", sheets[0].getValueAt(taskCell[0], taskCell[1]), "rendered cell was not cleared");
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "Clear with Ctrl Delete".equals(task.getName()), "Ctrl+Z did not restore cleared value");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(task.getName()), "Ctrl+Y did not reapply clear");

		// Issue #1898: with a name AutoFilter showing A, B and C, clearing the A and B Name cells hides A
		// after the first write; the second clear must still reach B, never the row that moved up (C).
		NormalTask a = filtered.get(0);
		NormalTask b = filtered.get(1);
		NormalTask c = filtered.get(2);
		NormalTask hidden = filtered.get(3);
		List<Long> ids = filtered.stream().map(NormalTask::getId).toList();
		int[] filteredRows = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			ColumnValueFilter filter = new ColumnValueFilter(
				FieldDictionary.getInstance().getFieldFromId("Field.name"));
			filter.setAcceptedValues(List.of("A", "B", "C"), false, false);
			// The task view's transformer outlives this window; put its filter back in @AfterEach (#2015).
			var viewTransformer = ((NodeCacheTransformer) sheets[0].getCache().getVisibleNodes().getTransformer())
				.getTransformer();
			var previousFilter = viewTransformer.getColumnFilter();
			restoreHiddenFilter = () -> viewTransformer.setColumnFilter(previousFilter);
			viewTransformer.setColumnFilter(filter);
		});
		GuiAcceptanceSupport.await(() -> findTaskRow(sheets[0], hidden) < 0 && findTaskRow(sheets[0], a) >= 0,
			"the name AutoFilter did not hide the Hidden task");
		SwingUtilities.invokeAndWait(() -> {
			filteredRows[0] = findTaskRow(sheets[0], a);
			filteredRows[1] = findTaskRow(sheets[0], b);
			assertEquals(filteredRows[0] + 1, filteredRows[1], "A and B must be adjacent filtered rows");
			assertEquals(filteredRows[1] + 1, findTaskRow(sheets[0], c), "C must follow B in the filtered rows");
			sheets[0].changeSelection(filteredRows[0], taskCell[1], false, false);
			sheets[0].changeSelection(filteredRows[1], taskCell[1], false, true);
			sheets[0].requestFocusInWindow();
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_DELETE);
		robot.keyRelease(KeyEvent.VK_DELETE);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(a.getName()) && "".equals(b.getName()),
			"physical Ctrl+Delete did not clear the selected filtered A and B Name cells");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("C", c.getName(), "an unselected filtered task must keep its name");
			assertEquals("Hidden", hidden.getName(), "a task hidden by the filter must keep its name");
			assertEquals(ids, filtered.stream().map(NormalTask::getId).toList(), "clearing names must not renumber tasks");
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "A".equals(a.getName()) && "B".equals(b.getName()),
			"one Ctrl+Z did not restore both filtered names");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(a.getName()) && "".equals(b.getName()),
			"one Ctrl+Y did not clear the same filtered tasks again");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("C", c.getName(), "Redo must not reach the unselected task");
			assertEquals("Hidden", hidden.getName(), "Redo must not reach the hidden task");
		});
	}

	@Test
	void robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		// Environment-dependent oracle (#991): a desktop with a Japanese IME must really
		// reconvert; without one the request fails and the text must survive unchanged.
		// Other platforms use the JDK input context and need their own oracle.
		Assumptions.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"),
			"These oracles apply to the Windows IMM32 reconversion route.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Project project = project("IME reconversion", null);
		NormalTask task = project.createScriptedTask();
		task.setName(RECONVERSION_TEXT);
		DocumentFrame[] document = new DocumentFrame[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		int[] cell = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — IME reconversion GUI acceptance", null);
			graphicManager = new GraphicManager(window);
			window.setGraphicManager(graphicManager);
			graphicManager.initView();
			document[0] = graphicManager.addProjectFrame(project);
			window.setSize(920, 560);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && document[0].isShowing(), "project document did not become visible");
		awaitTaskNameCell(document[0], task, sheets, cell);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = sheets[0].getCellRect(cell[0], cell[1], true));
		java.awt.Point origin = sheets[0].getLocationOnScreen();
		robot.mouseMove(origin.x + bounds[0].x + Math.max(2, bounds[0].width / 2), origin.y + bounds[0].y + bounds[0].height / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheets[0].isEditing(), "physical F2 did not start cell editing");
		robot.keyPress(KeyEvent.VK_HOME);
		robot.keyRelease(KeyEvent.VK_HOME);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_END);
		robot.keyRelease(KeyEvent.VK_END);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(() -> {
			Component focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			return focus instanceof JTextField field && RECONVERSION_TEXT.equals(field.getSelectedText());
		}, "could not physically select the existing Japanese text in the active spreadsheet editor");
		// An open IME handles Convert itself, so the probe would measure the IME's
		// mode instead of the product route that must open a closed IME on an
		// explicit request (#991). Close it so the physical Convert reaches the
		// editor binding and the oracle is the same on every host.
		java.awt.im.InputContext context = sheets[0].getInputContext();
		boolean wasOpen = context.isCompositionEnabled();
		context.setCompositionEnabled(false);
		KEY_TRACE.clear();
		java.awt.event.AWTEventListener keyTracer = event -> {
			if (event instanceof KeyEvent key)
				KEY_TRACE.add(KeyEvent.getKeyText(key.getKeyCode()) + "/" + key.getID() + (key.isConsumed() ? "/consumed" : ""));
		};
		java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(keyTracer, java.awt.AWTEvent.KEY_EVENT_MASK);
		try {
			// The desktop decides the oracle by the result of the physical request, not by the
			// keyboard layout alone: a host can expose a Japanese layout whose IME declines the
			// reconversion, and the product must then report that and keep the text (#1809).
			robot.keyPress(KeyEvent.VK_CONVERT);
			robot.keyRelease(KeyEvent.VK_CONVERT);
			Path evidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"),
				"ime-reconversion.txt");
			Files.createDirectories(evidence.getParent());
			List<String> candidates = new ArrayList<>();
			if (awaitReconversionStarted(document[0], sheets[0])) {
				assertImeReconversionJourney(robot, task, sheets[0], cell, bounds[0], candidates);
				Files.writeString(evidence, "reconverted: " + String.join(", ", candidates) + System.lineSeparator());
				return;
			}
			String expected = com.microproject.ui.dialog.UsabilityStrings.text("spreadsheet.imeReconversionUnsupported");
			GuiAcceptanceSupport.await(() -> expected.equals(statusMessage(document[0])), "editor-route unsupported IME feedback did not appear in the document status bar");
			assertUnsupportedReconversionKeptText(task, sheets[0], cell, "editor route");

			// Route 2: Convert on a selected, non-editing cell starts editing, selects the
			// committed text and must reach the same reconversion outcome.
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !sheets[0].isEditing(), "physical Escape did not end cell editing");
			SwingUtilities.invokeAndWait(() -> document[0].showStatusMessage(""));
			// The failed request may have opened the IME; route 2 must start from the
			// same closed state so the physical Convert reaches the spreadsheet.
			context.setCompositionEnabled(false);
			robot.keyPress(KeyEvent.VK_CONVERT);
			robot.keyRelease(KeyEvent.VK_CONVERT);
			GuiAcceptanceSupport.await(() -> sheets[0].isEditing(), "physical Convert on a selected cell did not start editing");
			GuiAcceptanceSupport.await(() -> expected.equals(statusMessage(document[0])), "cell-route unsupported IME feedback did not appear in the document status bar");
			assertUnsupportedReconversionKeptText(task, sheets[0], cell, "selected-cell route");
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !sheets[0].isEditing(), "physical Escape did not end cell editing");
			SwingUtilities.invokeAndWait(() -> assertEquals(RECONVERSION_TEXT, task.getName(), "cancelling after unsupported reconversion changed the model"));
			Files.writeString(evidence, "unsupported: both routes kept " + RECONVERSION_TEXT + System.lineSeparator());
		} finally {
			java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(keyTracer);
			context.setCompositionEnabled(wasOpen);
		}
	}

	@Test
	void robotTypesANewJapaneseTaskNameAndSurvivesMpoReload() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		Assumptions.assumeTrue(System.getProperty("os.name", "").startsWith("Windows"),
			"This journey drives the Windows Japanese IME.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		file = Files.createTempFile("ime-new-input-", ".mpo");
		Project project = project("IME new input", file.toRealPath().toString());
		NormalTask task = project.createScriptedTask();
		task.setName("");
		// A in Japanese Hiragana mode produces あ (romaji) or ち (kana keyboard).
		// Either reading identifies precisely this task; the Windows dictionary's candidate order is irrelevant.
		NormalTask source = project.createScriptedTask();
		source.setName("あさ・ちず");
		NormalTask target = project.createScriptedTask();
		target.setName("Follower");
		DocumentFrame[] document = new DocumentFrame[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		int[] cell = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject — IME new input GUI acceptance", null);
			graphicManager = new GraphicManager(window);
			window.setGraphicManager(graphicManager);
			graphicManager.initView();
			document[0] = graphicManager.addProjectFrame(project);
			window.setSize(920, 560);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(true);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && document[0].isShowing(), "project document did not become visible");
		awaitTaskNameCell(document[0], task, sheets, cell);
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(60);
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = sheets[0].getCellRect(cell[0], cell[1], true));
		java.awt.Point origin = sheets[0].getLocationOnScreen();
		robot.mouseMove(origin.x + bounds[0].x + Math.max(2, bounds[0].width / 2), origin.y + bounds[0].y + bounds[0].height / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		pressKey(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> sheets[0].isEditing(), "physical F2 did not start cell editing");
		InputContext context = sheets[0].getInputContext();
		// Windows registers the Japanese input method lazily, so the first selection
		// of a fresh session can report that none is available.  Retry inside the
		// usual wait so a cold runner and a warm desktop use the same oracle (#1826).
		GuiAcceptanceSupport.await(() -> {
			boolean[] selected = new boolean[1];
			try {
				SwingUtilities.invokeAndWait(() -> selected[0] = context.selectInputMethod(Locale.JAPANESE));
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				return false;
			} catch (java.lang.reflect.InvocationTargetException failure) {
				throw new IllegalStateException("selecting Japanese input failed on the EDT", failure.getCause());
			}
			return selected[0];
		}, "the task editor could not select a Japanese input method");
		GuiAcceptanceSupport.await(
			() -> com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isJapaneseImeActive(),
			"the task editor did not activate a Japanese IME after selecting Japanese input");
		boolean wasOpen = context.isCompositionEnabled();
		try {
			context.setCompositionEnabled(true);
			pressKey(robot, KeyEvent.VK_HIRAGANA);
			// VK_HIRAGANA selects the kana layout on this IME, where S+E reads as
			// とい. The committed candidate is asserted to be Japanese rather than
			// a fixed reading, so a romaji-mode IME also passes.
			for (int key : new int[] { KeyEvent.VK_S, KeyEvent.VK_E })
				pressKey(robot, key);
			awaitComposition(true, "physical IME typing did not start a composition");
			pressKey(robot, KeyEvent.VK_SPACE);
			robot.delay(500);
			pressKey(robot, KeyEvent.VK_ENTER);
			awaitComposition(false, "Enter did not commit the new Japanese input");
		} finally {
			context.setCompositionEnabled(wasOpen);
		}
		String[] typed = new String[1];
		SwingUtilities.invokeAndWait(() -> typed[0] = ((JTextField) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()).getText());
		assertTrue(typed[0].chars().anyMatch(CanonicalProjectWindowGuiAcceptanceTest::isJapanese),
			"the committed text is not Japanese: " + typed[0]);
		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheets[0].isEditing(), "Enter did not end cell editing");
		GuiAcceptanceSupport.await(() -> typed[0].equals(task.getName()), "the new Japanese name did not reach the model");
		SwingUtilities.invokeAndWait(() -> assertEquals(typed[0], sheets[0].getValueAt(cell[0], cell[1]), "rendered value differs"));
		capture(robot, "ime-new-input.png");
		Path textEvidence = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), "ime-new-input.txt");
		Files.writeString(textEvidence, typed[0] + System.lineSeparator());
		assertNativeDependencyEntry(robot, sheets[0], source, target);
		assertEquals(typed[0], callAndWait(task::getName), "Undo of the link must not undo the earlier task-name edit");

		Path saved = Files.createTempFile("ime-new-input-reload-", ".mpo");
		try {
			try (OutputStream out = Files.newOutputStream(saved)) {
				new MpoFileImporter().saveProject(project, out);
			}
			Project reloaded;
			try (InputStream in = Files.newInputStream(saved)) {
				reloaded = new MpoFileImporter().loadProject(in);
			}
			long uniqueId = task.getUniqueId();
			String reloadedName = reloaded.getTaskList().stream()
				.filter(candidate -> candidate.getUniqueId() == uniqueId)
				.map(candidate -> candidate.getName())
				.findFirst()
				.orElseThrow(() -> new AssertionError("the reloaded project lost task " + uniqueId));
			assertEquals(typed[0], reloadedName, "MPO reload did not preserve the new Japanese name");
			var savedSource = reloaded.getTaskList().stream().filter(t -> t.getUniqueId() == source.getUniqueId()).findFirst().orElseThrow();
			var savedTarget = reloaded.getTaskList().stream().filter(t -> t.getUniqueId() == target.getUniqueId()).findFirst().orElseThrow();
			assertNotNull(savedSource.getSuccessorList().findRight(savedTarget), "the chosen dependency did not survive MPO reload");
		} finally {
			Files.deleteIfExists(saved);
		}
	}

	/** The three Enter presses belong to different layers: native IME, suggestion, then spreadsheet. */
	private static void assertNativeDependencyEntry(Robot robot, SpreadSheet sheet, NormalTask source, NormalTask target) throws Exception {
		var cell = callAndWait(() -> {
			int row = findTaskRow(sheet, target);
			var model = (SpreadSheetModel) sheet.getModel();
			int col = sheet.convertColumnIndexToView(model.getModelColumnForField(FieldDictionary.getInstance().getFieldFromId("Field.predecessors")));
			assertTrue(row >= 0 && col >= 0, "the target predecessor cell must exist");
			var bounds = sheet.getCellRect(row, col, true);
			sheet.scrollRectToVisible(bounds);
			return bounds;
		});
		var click = callAndWait(() -> {
			var visible = cell.intersection(sheet.getVisibleRect());
			assertFalse(visible.isEmpty(), "the predecessor cell must be visible before clicking");
			var point = sheet.getLocationOnScreen();
			point.translate(visible.x + visible.width / 2, visible.y + visible.height / 2);
			return point;
		});
		robot.mouseMove(click.x, click.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		pressKey(robot, KeyEvent.VK_F2);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> sheet.getEditorComponent() instanceof JTextField f && f.isFocusOwner()
			&& DependencySuggestionSupport.of(f) != null), "F2 must focus the dependency editor");
		var field = callAndWait(() -> (JTextField) sheet.getEditorComponent());
		var suggestions = callAndWait(() -> DependencySuggestionSupport.of(field));
		var context = callAndWait(field::getInputContext);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> context.selectInputMethod(Locale.JAPANESE)), "dependency editor did not select the Japanese IME");
		boolean wasOpen = callAndWait(context::isCompositionEnabled);
		long revision = callAndWait(() -> target.getProject().getMutationState().revision());
		try {
			SwingUtilities.invokeAndWait(() -> context.setCompositionEnabled(true));
			pressKey(robot, KeyEvent.VK_HIRAGANA);
			pressKey(robot, KeyEvent.VK_A);
			awaitComposition(true, "the physical A key must begin native Japanese composition");
			pressKey(robot, KeyEvent.VK_F6); // fix the reading as Hiragana, without using a dictionary candidate
			GuiAcceptanceSupport.await(() -> callAndWait(() -> java.util.Set.of("あ", "ち").contains(field.getText())),
				"the native preedit reading must match the source task");
			assertFalse(callAndWait(suggestions::isPopupVisible), "a matching preedit must not open the app's popup");
			assertEquals(revision, (long) callAndWait(() -> target.getProject().getMutationState().revision()));
			pressKey(robot, KeyEvent.VK_ENTER); // IME commits text, not the dependency
			awaitComposition(false, "first Enter did not finish the native composition");
			GuiAcceptanceSupport.await(() -> callAndWait(() -> field.isFocusOwner() && suggestions.isPopupVisible()),
				"first Enter must leave the committed query in the editor and display suggestions");
			SwingUtilities.invokeAndWait(() -> {
				assertTrue(java.util.Set.of("あ", "ち").contains(field.getText()), "IME Enter must not replace the query with an ID");
				assertEquals(List.of(source.getId()), suggestions.candidates().stream().map(DependencySuggestionSupport.Candidate::id).toList());
				assertEquals(-1, suggestions.selectedIndex());
				assertNull(source.getSuccessorList().findRight(target));
				assertEquals(revision, target.getProject().getMutationState().revision());
			});
			pressKey(robot, KeyEvent.VK_DOWN);
			GuiAcceptanceSupport.await(() -> callAndWait(() -> suggestions.selectedIndex() == 0), "Down must select the app candidate");
			pressKey(robot, KeyEvent.VK_ENTER); // adopt source ID; still not a document edit
			GuiAcceptanceSupport.await(() -> callAndWait(() -> sheet.isEditing() && Long.toString(source.getId()).equals(field.getText())),
				"second Enter must adopt only the source ID");
			assertEquals(revision, (long) callAndWait(() -> target.getProject().getMutationState().revision()));
			pressKey(robot, KeyEvent.VK_ENTER);
			GuiAcceptanceSupport.await(() -> callAndWait(() -> !sheet.isEditing() && source.getSuccessorList().findRight(target) != null),
				"third Enter must commit the dependency");
		} finally {
			SwingUtilities.invokeAndWait(() -> context.setCompositionEnabled(wasOpen));
		}
		pressCtrl(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> source.getSuccessorList().findRight(target) == null), "one Undo must remove the link");
		pressCtrl(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> source.getSuccessorList().findRight(target) != null), "Redo must restore the same link");
	}

	private static boolean isJapanese(int codePoint) {
		Character.UnicodeScript script = Character.UnicodeScript.of(codePoint);
		return script == Character.UnicodeScript.HIRAGANA || script == Character.UnicodeScript.KATAKANA
			|| script == Character.UnicodeScript.HAN;
	}

	private static final String RECONVERSION_TEXT = "東京";
	/** Keys the AWT delivered after the Convert request, so a swallowed key is distinguishable from a lost request. */
	private static final List<String> KEY_TRACE = java.util.Collections.synchronizedList(new ArrayList<>());

	private static void assertImeReconversionJourney(Robot robot, NormalTask task, SpreadSheet sheet, int[] cell, Rectangle bounds,
			List<String> candidates) throws Exception {
		java.awt.im.InputContext context = sheet.getInputContext();
		boolean wasOpen = context.isCompositionEnabled();
		try {
			// A closed IME must open: Convert is an explicit request.
			context.setCompositionEnabled(false);
			// Route 1: the editor's selection, cancelled and then committed.
			pressKey(robot, KeyEvent.VK_CONVERT);
			awaitComposition(true, "editor route: Convert did not start a composition");
			cancelReconversion(robot);
			assertEditorAndModelText(task, sheet, cell, RECONVERSION_TEXT, "editor route cancel");
			pressKey(robot, KeyEvent.VK_HOME);
			robot.keyPress(KeyEvent.VK_SHIFT);
			pressKey(robot, KeyEvent.VK_END);
			robot.keyRelease(KeyEvent.VK_SHIFT);
			pressKey(robot, KeyEvent.VK_CONVERT);
			assertReconversionCommitsWithUndo(robot, task, sheet, cell, "editor route", candidates);

			// Route 2: Convert on a selected, non-editing cell, cancelled and then committed.
			java.awt.Point origin = sheet.getLocationOnScreen();
			robot.mouseMove(origin.x + bounds.x + Math.max(2, bounds.width / 2), origin.y + bounds.y + bounds.height / 2);
			robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			robot.delay(600);
			pressKey(robot, KeyEvent.VK_CONVERT);
			GuiAcceptanceSupport.await(sheet::isEditing, "cell route: Convert did not start editing");
			awaitComposition(true, "cell route: Convert did not start a composition");
			cancelReconversion(robot);
			assertEditorAndModelText(task, sheet, cell, RECONVERSION_TEXT, "cell route cancel");
			pressKey(robot, KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> !sheet.isEditing(), "physical Escape did not end cell editing");
			pressKey(robot, KeyEvent.VK_CONVERT);
			GuiAcceptanceSupport.await(sheet::isEditing, "cell route: second Convert did not start editing");
			assertReconversionCommitsWithUndo(robot, task, sheet, cell, "cell route", candidates);
		} finally {
			context.setCompositionEnabled(wasOpen);
		}
	}

	/** Selects the next candidate, commits it, and proves model, rendered value and Undo/Redo. */
	private static void assertReconversionCommitsWithUndo(Robot robot, NormalTask task, SpreadSheet sheet, int[] cell, String route,
			List<String> candidates) throws Exception {
		awaitComposition(true, route + ": Convert did not start a composition");
		pressKey(robot, KeyEvent.VK_SPACE);
		robot.delay(500);
		pressKey(robot, KeyEvent.VK_ENTER);
		awaitComposition(false, route + ": Enter did not commit the composition");
		String[] committed = new String[1];
		SwingUtilities.invokeAndWait(() -> committed[0] = ((JTextField) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()).getText());
		assertTrue(!committed[0].isEmpty() && !RECONVERSION_TEXT.equals(committed[0]), route + ": the next candidate was not committed: " + committed[0]);
		candidates.add(committed[0]);
		pressKey(robot, KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(), route + ": Enter did not end cell editing");
		GuiAcceptanceSupport.await(() -> committed[0].equals(task.getName()), route + ": the committed candidate did not reach the model");
		SwingUtilities.invokeAndWait(() -> assertEquals(committed[0], sheet.getValueAt(cell[0], cell[1]), route + ": rendered value differs"));
		pressCtrl(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> RECONVERSION_TEXT.equals(task.getName()), route + ": Undo did not restore the text");
		pressCtrl(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> committed[0].equals(task.getName()), route + ": Redo did not reapply the candidate");
		pressCtrl(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> RECONVERSION_TEXT.equals(task.getName()), route + ": second Undo did not restore the text");
	}

	/** The number of Escapes an IME needs depends on its state; one too many would cancel the cell edit. */
	private static void cancelReconversion(Robot robot) throws Exception {
		for (int attempt = 0; attempt < 6 && isEditorComposing(); attempt++) {
			pressKey(robot, KeyEvent.VK_ESCAPE);
			robot.delay(400);
		}
		awaitComposition(false, "Escape did not end the composition");
	}

	/** Waits for the physical Convert to start a composition or to report that the IME declined it. */
	private static boolean awaitReconversionStarted(DocumentFrame document, SpreadSheet sheet) throws Exception {
		String unsupported = com.microproject.ui.dialog.UsabilityStrings.text("spreadsheet.imeReconversionUnsupported");
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(6);
		while (System.nanoTime() < deadline) {
			if (isEditorComposing())
				return true;
			if (unsupported.equals(statusMessage(document)))
				return false;
			Thread.sleep(50);
		}
		throw new AssertionError("Convert neither started a composition nor reported unsupported IME feedback"
			+ "; japaneseIme=" + com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isJapaneseImeActive()
			+ "; compositionEnabled=" + sheet.getInputContext().isCompositionEnabled()
			+ "; editing=" + sheet.isEditing()
			+ "; status='" + statusMessage(document) + "'"
			+ "; keysSeenByAwt=" + KEY_TRACE);
	}

	private static void awaitComposition(boolean active, String failure) throws Exception {
		GuiAcceptanceSupport.await(() -> isEditorComposing() == active, failure);
	}

	private static boolean isEditorComposing() {
		boolean[] composing = new boolean[1];
		try {
			SwingUtilities.invokeAndWait(() -> composing[0] = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextField field
				&& com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isCompositionActive(field));
		} catch (InterruptedException | java.lang.reflect.InvocationTargetException failure) {
			throw new AssertionError(failure);
		}
		return composing[0];
	}

	private static void assertEditorAndModelText(NormalTask task, SpreadSheet sheet, int[] cell, String expected, String route) throws Exception {
		GuiAcceptanceSupport.await(() -> java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof JTextField field
			&& expected.equals(field.getText()), route + ": the editor did not keep the original text");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(expected, task.getName(), route + ": the model changed");
			assertEquals(expected, sheet.getValueAt(cell[0], cell[1]), route + ": the rendered cell changed");
		});
	}

	private static void pressKey(Robot robot, int key) {
		robot.keyPress(key);
		robot.keyRelease(key);
	}

	private static void pressCtrl(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		pressKey(robot, key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void assertUnsupportedReconversionKeptText(NormalTask task, SpreadSheet sheet, int[] cell, String route) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Component focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			assertTrue(focus instanceof JTextField, route + ": editor focus was lost after unsupported reconversion");
			JTextField field = (JTextField) focus;
			assertEquals(RECONVERSION_TEXT, field.getText(), route + ": unsupported reconversion changed the edited text");
			assertEquals(RECONVERSION_TEXT, field.getSelectedText(), route + ": unsupported reconversion lost the selection");
			assertEquals(RECONVERSION_TEXT, task.getName(), route + ": unsupported reconversion changed the committed model value");
			assertEquals(RECONVERSION_TEXT, sheet.getValueAt(cell[0], cell[1]), route + ": unsupported reconversion changed the rendered cell");
		});
	}

	private static String statusMessage(DocumentFrame frame) {
		return frame.statusBar.historyFeedbackLabel().getText();
	}

	/**
	 * Waits for the fixture task row and the Name column of the visible task sheet. The sheet fills
	 * from the task cache after the window shows, so a single look right after "showing" can miss
	 * the row on a slow host; the failure reports what the sheet held.
	 */
	private static void awaitTaskNameCell(DocumentFrame document, NormalTask task, SpreadSheet[] sheets, int[] cell)
			throws Exception {
		boolean[] found = new boolean[1];
		String[] state = new String[1];
		try {
			GuiAcceptanceSupport.await(() -> {
				try {
					SwingUtilities.invokeAndWait(() -> {
						sheets[0] = document.getActiveSpreadSheet();
						if (sheets[0] == null || !sheets[0].isShowing()) {
							state[0] = "sheet=" + sheets[0];
							found[0] = false;
							return;
						}
						cell[0] = findTaskRow(sheets[0], task);
						cell[1] = findNameColumn(sheets[0]);
						state[0] = "rows=" + ((SpreadSheetModel) sheets[0].getModel()).getRowCount()
							+ " columns=" + sheets[0].getColumnCount() + " taskRow=" + cell[0] + " nameColumn=" + cell[1]
							+ " firstRows=" + describeRows((SpreadSheetModel) sheets[0].getModel(), 4, task);
						found[0] = cell[0] >= 0 && cell[1] >= 0;
					});
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
				return found[0];
			}, "fixture task Name cell was not visible");
		} catch (AssertionError timedOut) {
			throw new AssertionError("fixture task Name cell was not visible: " + state[0], timedOut);
		}
	}

	private static String describeRows(SpreadSheetModel model, int limit, NormalTask task) {
		StringBuilder text = new StringBuilder();
		for (int row = 0; row < Math.min(limit, model.getRowCount()); row++) {
			com.microproject.node.Node node = model.getNodeForDisplayRow(row);
			text.append('[').append(row).append(':');
			if (node == null)
				text.append("null");
			else
				text.append(node.isVoid() ? "void " : "").append(node.getImpl() == null ? "no-impl"
					: node.getImpl().getClass().getSimpleName() + "#" + System.identityHashCode(node.getImpl()));
			text.append(']');
		}
		return text.append(" task#").append(System.identityHashCode(task)).toString();
	}

	private static int findTaskRow(SpreadSheet sheet, NormalTask task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < model.getRowCount(); row++) {
			if (model.getNodeForDisplayRow(row) != null && model.getNodeForDisplayRow(row).getImpl() == task)
				return row;
		}
		return -1;
	}

	private static int findNameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++) {
			if (sheet.isNameFieldColumn(column))
				return column;
		}
		return -1;
	}

	private void capture(Robot robot) throws Exception {
		capture(robot, "canonical-project-window-no-duplicate.png");
	}

	private void capture(Robot robot, String fileName) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> bounds[0] = new Rectangle(window.getLocationOnScreen(), window.getSize()));
		BufferedImage image = robot.createScreenCapture(bounds[0]);
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), fileName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(image, "png", artifact.toFile());
		assertTrue(image.getWidth() > 400 && image.getHeight() > 300);
	}

	private static Project project(String name, String fileName) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setFileName(fileName);
		return project;
	}

	@Test
	void physicalEditorTabCommitsAndMovesWithinRowButNotDuringComposition() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Project project = project("Task editor Tab navigation", null);
		NormalTask task = project.createScriptedTask();
		task.setName("Original");
		DocumentFrame[] document = new DocumentFrame[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		int[] cell = new int[2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Task editor Tab navigation", null);
			graphicManager = new GraphicManager(window);
			window.setGraphicManager(graphicManager);
			graphicManager.initView();
			document[0] = graphicManager.addProjectFrame(project);
			window.setSize(1200, 700);
			window.setVisible(true);
			window.toFront();
		});
		awaitTaskNameCell(document[0], task, sheets, cell);
		var sheet = sheets[0];
		var robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		var click = callAndWait(() -> {
			Rectangle r = sheet.getCellRect(cell[0], cell[1], true);
			var point = sheet.getLocationOnScreen();
			point.translate(r.x + r.width / 2, r.y + r.height / 2);
			return point;
		});
		robot.mouseMove(click.x, click.y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		pressKey(robot, KeyEvent.VK_F2);
		awaitTabEditor(sheet, cell[0], cell[1]);
		pressCtrl(robot, KeyEvent.VK_A);
		pressKey(robot, KeyEvent.VK_A);
		pressKey(robot, KeyEvent.VK_TAB);
		awaitTabEditor(sheet, cell[0], cell[1] + 1);
		assertEquals("a", callAndWait(task::getName));
		robot.keyPress(KeyEvent.VK_SHIFT);
		try { pressKey(robot, KeyEvent.VK_TAB); } finally { robot.keyRelease(KeyEvent.VK_SHIFT); }
		awaitTabEditor(sheet, cell[0], cell[1]);
		pressCtrl(robot, KeyEvent.VK_A);
		var text = callAndWait(() -> (JTextField) java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		// Exercise the AWT preedit/commit boundary, not an installed Windows IME.
		postEditorComposition(text, "しけん", 0);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> "しけん".equals(text.getText())
				&& com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isCompositionActive(text)), "composition started");
		pressKey(robot, KeyEvent.VK_TAB);
		robot.waitForIdle();
		assertEquals("a", callAndWait(task::getName));
		assertTrue(callAndWait(text::isFocusOwner));
		postEditorComposition(text, "試験", 2);
		GuiAcceptanceSupport.await(() -> callAndWait(() -> "試験".equals(text.getText())
				&& !com.microproject.ui.view.spreadsheet.editor.ImeTextInputSupport.isCompositionActive(text)), "composition committed");
		pressKey(robot, KeyEvent.VK_TAB);
		awaitTabEditor(sheet, cell[0], cell[1] + 1);
		assertEquals("試験", callAndWait(task::getName));
	}

	private static void awaitTabEditor(SpreadSheet sheet, int row, int column) throws Exception {
		GuiAcceptanceSupport.await(() -> callAndWait(() -> {
			var focus = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			var editor = sheet.getEditorComponent();
			return sheet.isCellEditing(row, column) && sheet.getSelection().getActiveRow() == row
					&& sheet.getSelection().getActiveColumn() == column && focus != null && editor != null
					&& (focus == editor || SwingUtilities.isDescendingFrom(focus, editor));
		}), "expected focused editor at " + row + ":" + column);
	}

	private static void postEditorComposition(java.awt.Component target,String text,int count) {
        var attributed = new java.text.AttributedString(text);
        if (count<text.length()) attributed.addAttribute(java.awt.font.TextAttribute.INPUT_METHOD_HIGHLIGHT,
                java.awt.im.InputMethodHighlight.UNSELECTED_RAW_TEXT_HIGHLIGHT,count,text.length());
        java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new java.awt.event.InputMethodEvent(target,
            java.awt.event.InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, attributed.getIterator(),count,
            count==text.length()?null:java.awt.font.TextHitInfo.leading(text.length()-count),null));
    }
}
