/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport.scenario;

import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.AbstractButton;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.microproject.field.Field;
import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.GuiRunRecorder;
import com.microproject.ui.testsupport.ProjectStateSnapshot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.SpreadSheetPopupMenu;
import com.microproject.ui.view.views.GanttView;

/**
 * Opens a {@link GuiScenario}'s fixture in a real main window and runs its steps with the Robot.
 * Every step is recorded with {@link GuiRunRecorder#step}, followed by a state snapshot. A step
 * that does not hold, or that leaves a new {@code uncaught} or {@code log-severe} event behind,
 * ends the run with a {@link GuiScenarioFailure}.
 */
public final class GuiScenarioRunner {
	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String RIBBON_TAB_PREFIX = "microProjectRibbonTab-";

	private final GuiScenario scenario;
	private final Path workDirectory;
	private GuiProjectWindow window;
	private Robot robot;
	private long lastClickNanos;
	/** Monkey mode: a step that cannot run in the current state is refused instead of failing the run. */
	private boolean lenient;
	/** Monkey command lists exclude File actions, so their lookup must not open Backstage as a side effect. */
	private boolean searchFileTab = true;
	private List<Map<String, Object>> initialTasks;
	/** The first ribbon height seen in each display state (see {@link #ribbonHeightDifference}). */
	private final Map<String, Integer> ribbonHeights = new LinkedHashMap<>();

	private GuiScenarioRunner(GuiScenario scenario, Path workDirectory) {
		this.scenario = scenario;
		this.workDirectory = workDirectory;
	}

	/** Parses {@code json} and runs it. */
	public static void run(String json) throws Exception {
		run(GuiScenario.parse(json));
	}

	/** Runs {@code scenario}; throws {@link GuiScenarioFailure} at the first step that does not hold. */
	public static void run(GuiScenario scenario) throws Exception {
		Path directory = Files.createTempDirectory("microproject-gui-scenario-");
		try {
			new GuiScenarioRunner(scenario, directory).execute();
		} finally {
			deleteTree(directory);
		}
	}

	private void execute() throws Exception {
		openWindow();
		try {
			List<JsonNode> steps = scenario.steps();
			for (int index = 0; index < steps.size(); index++) runStep(index + 1, steps.get(index));
		} finally {
			window.close();
		}
	}

	private void openWindow() throws Exception {
		Project project;
		try {
			project = GuiScenarioFixtures.build(scenario.fixture(), workDirectory);
		} catch (Exception | AssertionError failure) {
			throw new GuiScenarioFailure(scenario.name(), 0, scenario.fixture().toString(), "the fixture opens",
				String.valueOf(failure), failure);
		}
		initialTasks = ProjectStateSnapshot.tasks(project);
		window = GuiProjectWindow.open(project);
		robot = window.robot();
		GuiRunRecorder.attach(window.manager());
		// The height right after opening is the baseline for the first display state.
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "scenario window opened");
		ribbonHeightDifference();
	}

	// ---- monkey API: one open window, steps run one at a time ----

	/** What a monkey step did: why it was refused (or {@code null}), and the modal dialog it left behind. */
	public record StepResult(String refusal, String dialog, boolean dialogStuck) {
	}

	/**
	 * Opens the fixture of {@code scenario} in a real window for step-by-step use. In lenient mode a
	 * step that cannot run in the current state is refused (see {@link #step}) instead of failing.
	 */
	public static GuiScenarioRunner open(GuiScenario scenario, boolean lenient) throws Exception {
		return open(scenario, lenient, true);
	}

	/** Opens a scenario runner with explicit control over whether command lookup may navigate through File. */
	public static GuiScenarioRunner open(GuiScenario scenario, boolean lenient, boolean searchFileTab) throws Exception {
		Path directory = Files.createTempDirectory("microproject-gui-monkey-");
		GuiScenarioRunner runner = new GuiScenarioRunner(scenario, directory);
		runner.lenient = lenient;
		runner.searchFileTab = searchFileTab;
		try {
			runner.openWindow();
		} catch (Exception | Error failure) {
			deleteTree(directory);
			throw failure;
		}
		return runner;
	}

	/** Closes the window and removes the work directory. */
	public void close() throws Exception {
		try {
			if (window != null) window.close();
		} finally {
			deleteTree(workDirectory);
		}
	}

	/**
	 * Runs one step in lenient mode. A step that does not hold is recorded as refused and does not
	 * throw. A modal dialog that is left open is closed with Escape (at most twice) and recorded.
	 * Uncaught and severe-log events are left to the caller to count.
	 */
	public StepResult step(int number, JsonNode step) throws Exception {
		String kind = GuiScenario.kind(step);
		JsonNode argument = GuiScenario.argument(step);
		long started = System.nanoTime();
		String refusal = null;
		try {
			perform(kind, argument);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "monkey step " + number);
		} catch (Exception | AssertionError error) {
			refusal = String.valueOf(error.getMessage());
		}
		if (refusal != null && onEdt(() -> sheet().isEditing())) {
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
		}
		String shown = onEdt(GuiScenarioExpectations::modalDialogTitle);
		for (int attempt = 0; attempt < 2 && onEdt(GuiScenarioExpectations::modalDialogTitle) != null; attempt++) {
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			robot.waitForIdle();
			for (int wait = 0; wait < 10 && onEdt(GuiScenarioExpectations::modalDialogTitle) != null; wait++) robot.delay(50);
		}
		boolean stuck = onEdt(GuiScenarioExpectations::modalDialogTitle) != null;
		Map<String, Object> attributes = new LinkedHashMap<>();
		attributes.put("scenario", scenario.name());
		attributes.put("index", number);
		attributes.put("kind", kind);
		attributes.put("args", MAPPER.convertValue(argument, Object.class));
		attributes.put("durationMillis", (System.nanoTime() - started) / 1_000_000L);
		if (refusal != null) attributes.put("refused", refusal);
		if (shown != null) attributes.put("dialog", shown);
		if (stuck) attributes.put("dialogStuck", true);
		attributes.put("ribbon", onEdt(this::ribbonObservation));
		GuiRunRecorder.step(kind, attributes);
		return new StepResult(refusal, shown, stuck);
	}

	/** The open project. */
	public Project project() {
		return window.project();
	}

	/** The task states before the first step. */
	public List<Map<String, Object>> initialTasks() {
		return initialTasks;
	}

	/** The title of the modal dialog that is showing, or {@code null}. */
	public String modalDialogTitle() throws Exception {
		return onEdt(GuiScenarioExpectations::modalDialogTitle);
	}

	/** Saves and reloads the project as {@code saveReload} does; the difference, or {@code null}. */
	public String saveReloadDifference() throws Exception {
		return GuiScenarioExpectations.saveAndReloadDifference(window.project(), workDirectory);
	}

	/**
	 * Compares the ribbon's height with the first height seen in the same display state: the display
	 * mode and whether the command bands are shown. Collapsing the ribbon (Ctrl+F1) changes the state,
	 * so it is not a change; anything else that makes the ribbon taller or shorter is. Returns the
	 * change, or {@code null}. The first call in a state records its height.
	 */
	public String ribbonHeightDifference() throws Exception {
		return onEdt(() -> {
			Map<String, Object> observed = ribbonObservation();
			if (observed.isEmpty()) return null;
			String state = (String) observed.get("state");
			int height = (Integer) observed.get("height");
			Integer first = ribbonHeights.putIfAbsent(state, height);
			if (first == null || first == height) return null;
			return "the ribbon is " + height + " px high but was " + first + " px in the same display state (" + state + ")";
		});
	}

	/** The ribbon's display state and height, recorded with every monkey step; empty without a ribbon. Call on the EDT. */
	private Map<String, Object> ribbonObservation() {
		Map<String, Object> observed = new LinkedHashMap<>();
		javax.swing.JPanel panel = window.window().getRibbonPanel();
		if (panel == null) return observed;
		observed.put("state", panel.getClientProperty(com.microproject.ui.ribbon.ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY)
				instanceof com.microproject.ui.ribbon.ModernRibbonPanel ribbon
			? ribbon.getRibbonDisplayMode() + (ribbon.isCommandSurfaceVisible() ? ", bands shown" : ", tabs only")
			: "no ribbon controller");
		observed.put("height", panel.getHeight());
		return observed;
	}

	/** Runs {@code action} on the EDT and returns its result. */
	public <T> T callOnEdt(java.util.concurrent.Callable<T> action) throws Exception {
		return onEdt(action);
	}

	/** Presses {@code keyStrokeText} (for example {@code ctrl Z}) the way the {@code key} step does. */
	public void pressKey(String keyStrokeText) throws Exception {
		key(keyStrokeText);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "key " + keyStrokeText);
	}

	/** How many Ctrl+Z presses the {@code undo-all} check may use. */
	public int undoLimit() {
		return Math.max(10, scenario.steps().size() * 2);
	}

	private void runStep(int number, JsonNode step) throws Exception {
		String kind = GuiScenario.kind(step);
		JsonNode argument = GuiScenario.argument(step);
		GuiRunRecorder.Session recorder = GuiRunRecorder.current();
		int errorsBefore = errorCount(recorder);
		long started = System.nanoTime();
		Throwable failure = null;
		try {
			perform(kind, argument);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "scenario step " + number);
		} catch (StepMismatch mismatch) {
			failure = new GuiScenarioFailure(scenario.name(), number, step.toString(), mismatch.expected, mismatch.actual, null);
		} catch (Exception | AssertionError error) {
			failure = new GuiScenarioFailure(scenario.name(), number, step.toString(), "the " + kind + " step completes",
				String.valueOf(error), error);
		}
		Map<String, Object> attributes = new LinkedHashMap<>();
		attributes.put("scenario", scenario.name());
		attributes.put("index", number);
		attributes.put("kind", kind);
		attributes.put("args", MAPPER.convertValue(argument, Object.class));
		attributes.put("durationMillis", (System.nanoTime() - started) / 1_000_000L);
		if (failure != null) attributes.put("failure", String.valueOf(failure.getMessage()));
		GuiRunRecorder.step(kind, attributes);
		GuiRunRecorder.snapshot("step-" + number + "-" + kind);
		if (failure != null) throw (GuiScenarioFailure) failure;
		int errorsAfter = errorCount(recorder);
		if (errorsAfter > errorsBefore) {
			throw new GuiScenarioFailure(scenario.name(), number, step.toString(),
				errorsBefore + " uncaught or log-severe events", String.valueOf(errorsAfter), null);
		}
	}

	private static int errorCount(GuiRunRecorder.Session recorder) {
		return recorder.count("uncaught") + recorder.count("log-severe");
	}

	private void perform(String kind, JsonNode argument) throws Exception {
		switch (kind) {
			case "select" -> select(argument);
			case "command" -> command(argument.asText());
			case "popup" -> popupCommand(argument.asText());
			case "key" -> key(argument.asText());
			case "edit" -> edit(argument);
			case "tab" -> tab(argument.asText());
			case "scrollGantt" -> scrollGantt(argument.get("date").asText());
			case "dragDivider" -> dragDivider(argument.get("dx").asInt());
			case "dialog" -> dialog(argument);
			case "expect" -> expect(argument);
			case "saveReload" -> saveReload(argument.asText());
			case "snapshot" -> GuiRunRecorder.snapshot(argument.asText());
			case "invariant" -> invariant(argument.asText());
			default -> throw new IllegalArgumentException("unknown step kind: " + kind);
		}
	}

	/** A step whose check did not hold; {@link #runStep} adds the scenario name and step number. */
	private static final class StepMismatch extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private final String expected;
		private final String actual;

		StepMismatch(String expected, String actual) {
			super("expected " + expected + ", actual " + actual);
			this.expected = expected;
			this.actual = actual;
		}
	}

	// ---- steps ----

	private void select(JsonNode argument) throws Exception {
		List<Integer> rows = new ArrayList<>();
		if (argument.has("rows")) {
			for (JsonNode row : argument.get("rows")) rows.add(row.asInt() - 1);
		} else {
			for (JsonNode name : argument.get("tasks")) rows.add(rowOfTask(name.asText()));
		}
		for (int row : rows) requireRow(row);
		for (int index = 0; index < rows.size(); index++) {
			clickCell(rows.get(index), 1, index > 0);
		}
		GuiAcceptanceSupport.await(() -> {
			try {
				List<Integer> selected = onEdt(() -> {
					List<Integer> result = new ArrayList<>();
					for (int row : sheet().getSelectedRows()) result.add(row);
					return result;
				});
				return selected.containsAll(rows) && selected.size() == rows.size();
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "the clicks did not select table rows " + rows);
	}

	private int rowOfTask(String name) throws Exception {
		List<Task> rows = onEdt(() -> GuiScenarioExpectations.tableTasks(window.manager().getCurrentFrame()));
		for (int row = 0; row < rows.size(); row++) {
			if (rows.get(row) != null && name.equals(rows.get(row).getName())) return row;
		}
		throw new AssertionError("no table row shows task \"" + name + "\"");
	}

	private void command(String commandId) throws Exception {
		AbstractButton button = findRibbonButton(commandId);
		if (lenient && !onEdt(button::isEnabled)) throw new Refused("ribbon command " + commandId + " is disabled");
		if (!onEdt(button::isEnabled)) {
			GuiAcceptanceSupport.await(() -> {
				try {
					return onEdt(button::isEnabled);
				} catch (Exception failure) {
					throw new AssertionError(failure);
				}
			}, "ribbon command " + commandId + " is disabled");
		}
		spaceFromLastClick();
		if (onEdt(() -> SwingUtilities.getAncestorOfClass(JPopupMenu.class, button) != null)) {
			WindowAcceptanceAssertions.clickComponent(robot, button);
		} else {
			RibbonGuiSupport.clickSplitPrimary(robot, button);
		}
		lastClickNanos = System.nanoTime();
	}

	/** Opens the selected task row's real context menu and clicks the registered command. */
	private void popupCommand(String actionId) throws Exception {
		int row = onEdt(() -> sheet().getSelectedRow());
		if (row < 0) throw new AssertionError("a task row must be selected before opening its popup");
		Point point = cellPoint(row, 1);
		spaceFromLastClick();
		robot.mouseMove(point.x, point.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		lastClickNanos = System.nanoTime();
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "opening the task row popup");
		JMenuItem item = onEdt(() -> {
			SpreadSheetPopupMenu popup = sheet().getPopup();
			if (popup == null || !popup.isShowing()) return null;
			for (Component component : popup.getComponents())
				if (component instanceof JMenuItem menuItem && ("popup." + actionId).equals(menuItem.getName()))
					return menuItem;
			return null;
		});
		if (item == null || !item.isEnabled()) throw new AssertionError("task row popup command is unavailable: " + actionId);
		WindowAcceptanceAssertions.clickComponent(robot, item);
		lastClickNanos = System.nanoTime();
	}

	/** Finds the button on the selected ribbon tab, or on the first tab that shows it. */
	private AbstractButton findRibbonButton(String commandId) throws Exception {
		try {
			return RibbonGuiSupport.findVisibleOrExpand(robot, window.window(), commandId);
		} catch (AssertionError notOnThisTab) {
			// try the other tabs below
		}
		for (AbstractButton tab : onEdt(this::ribbonTabs)) {
			// Monkey commands exclude File actions, so do not open Backstage while searching for one.
			if (!searchFileTab && (RIBBON_TAB_PREFIX + "FileRibbonTask").equals(tab.getName())) continue;
			WindowAcceptanceAssertions.clickComponent(robot, tab);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon tab switch");
			try {
				return RibbonGuiSupport.findVisibleOrExpand(robot, window.window(), commandId);
			} catch (AssertionError notOnThisTab) {
				// keep looking
			}
		}
		throw new AssertionError("ribbon command " + commandId + " was not found on any ribbon tab");
	}

	/** Clicks the ribbon tab with the given id (for example {@code FileRibbonTask}, which opens Backstage). */
	private void tab(String tabId) throws Exception {
		for (AbstractButton tab : onEdt(this::ribbonTabs)) {
			if ((RIBBON_TAB_PREFIX + tabId).equals(tab.getName())) {
				WindowAcceptanceAssertions.clickComponent(robot, tab);
				GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "ribbon tab " + tabId);
				return;
			}
		}
		throw new AssertionError("ribbon tab " + tabId + " was not found");
	}

	private List<AbstractButton> ribbonTabs() {
		List<AbstractButton> tabs = new ArrayList<>();
		collect(window.window(), tabs);
		return tabs;
	}

	private static void collect(Component component, List<AbstractButton> tabs) {
		if (component instanceof AbstractButton button && button.isShowing() && button.getName() != null
			&& button.getName().startsWith(RIBBON_TAB_PREFIX)) tabs.add(button);
		if (component instanceof java.awt.Container container) {
			for (Component child : container.getComponents()) collect(child, tabs);
		}
	}

	private void key(String keyStrokeText) throws Exception {
		KeyStroke stroke = KeyStroke.getKeyStroke(keyStrokeText);
		if (stroke == null) throw new IllegalArgumentException("not a KeyStroke: " + keyStrokeText);
		dismissPopups();
		focusSheetUnlessDialogShows();
		int modifiers = stroke.getModifiers();
		List<Integer> held = new ArrayList<>();
		if ((modifiers & InputEvent.CTRL_DOWN_MASK) != 0) held.add(KeyEvent.VK_CONTROL);
		if ((modifiers & InputEvent.SHIFT_DOWN_MASK) != 0) held.add(KeyEvent.VK_SHIFT);
		if ((modifiers & InputEvent.ALT_DOWN_MASK) != 0) held.add(KeyEvent.VK_ALT);
		for (int code : held) robot.keyPress(code);
		robot.keyPress(stroke.getKeyCode());
		robot.keyRelease(stroke.getKeyCode());
		for (int index = held.size() - 1; index >= 0; index--) robot.keyRelease(held.get(index));
	}

	/** A ribbon overflow popup can stay open after its command ran; Escape closes it like a user would. */
	private void dismissPopups() throws Exception {
		for (int attempt = 0; attempt < 3; attempt++) {
			boolean open = onEdt(() -> {
				Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				java.awt.Window ancestor = owner == null ? null : SwingUtilities.getWindowAncestor(owner);
				return ancestor != null && ancestor.getClass().getName().startsWith("javax.swing.Popup");
			});
			if (!open) return;
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "closing a ribbon popup");
		}
		// Escape did not close it: hide the stale popup window directly.
		onEdt(() -> {
			Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			java.awt.Window ancestor = owner == null ? null : SwingUtilities.getWindowAncestor(owner);
			if (ancestor != null && ancestor.getClass().getName().startsWith("javax.swing.Popup")) ancestor.setVisible(false);
			return null;
		});
	}

	private void focusSheetUnlessDialogShows() throws Exception {
		if (onEdt(() -> GuiScenarioExpectations.modalDialogTitle() != null)) return;
		onEdt(() -> {
			SpreadSheet sheet = sheet();
			if (!sheet.isFocusOwner()) sheet.requestFocusInWindow();
			return null;
		});
		GuiAcceptanceSupport.await(() -> {
			try {
				return onEdt(() -> sheet().isFocusOwner());
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "the task table did not take the keyboard focus; focus owner is " + onEdtQuietly(() -> {
			Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			return owner == null ? "none" : owner.getClass().getName() + " in " + SwingUtilities.getWindowAncestor(owner);
		}));
	}

	private void edit(JsonNode argument) throws Exception {
		int row = argument.has("row") ? argument.get("row").asInt() - 1 : rowOfTask(argument.get("task").asText());
		if (lenient) requireRow(row);
		int column = viewColumnOf(argument.get("field").asText());
		// A double click on a task cell opens Task Information, so the cell is selected with one click
		// and F2 starts the in-cell editor.
		requireSheetAtCell(row, column);
		clickCell(row, column, false);
		robot.keyPress(KeyEvent.VK_F2);
		robot.keyRelease(KeyEvent.VK_F2);
		try {
			GuiAcceptanceSupport.await(() -> {
				try {
					return onEdt(() -> sheet().isEditing() && sheet().getEditingRow() == row && sheet().getEditingColumn() == column);
				} catch (Exception failure) {
					throw new AssertionError(failure);
				}
			}, "F2 did not start editing the target cell");
		} catch (AssertionError timeout) {
			int[] editing = onEdt(() -> sheet().isEditing()
				? new int[] { sheet().getEditingRow(), sheet().getEditingColumn() } : null);
			if (editing != null) {
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> {
					try {
						return !onEdt(() -> sheet().isEditing());
					} catch (Exception failure) {
						throw new AssertionError(failure);
					}
				}, "Escape did not cancel the edit of the wrong cell");
			}
			String message = "F2 did not start editing the target cell (row " + (row + 1) + ", view column " + column
				+ " for " + argument.get("field").asText() + "); the editor was "
				+ (editing == null ? "not open" : "on row " + (editing[0] + 1) + ", view column " + editing[1] + " and was cancelled");
			if (lenient) throw new Refused(message);
			throw new AssertionError(message);
		}
		pressWithModifier(KeyEvent.VK_CONTROL, KeyEvent.VK_A);
		for (char character : argument.get("text").asText().toCharArray()) type(character);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> {
			try {
				return !onEdt(() -> sheet().isEditing());
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "the cell editor stayed open after Enter, so it did not accept \"" + argument.get("text").asText() + "\"");
	}

	/**
	 * The click of an edit must reach the table: the topmost component at the cell's point has to be the
	 * table or one of its children. Otherwise (for example a Backstage page covers it) the step is refused
	 * in lenient mode and fails in strict mode, naming the covering component.
	 */
	private void requireSheetAtCell(int row, int column) throws Exception {
		String covering = onEdt(() -> {
			SpreadSheet sheet = sheet();
			sheet.scrollRectToVisible(sheet.getCellRect(row, column, true));
			java.awt.Window top = SwingUtilities.getWindowAncestor(sheet);
			Rectangle cell = sheet.getCellRect(row, column, true).intersection(sheet.getVisibleRect());
			if (top == null || cell.isEmpty()) return "no visible part of the cell (row " + (row + 1) + ", view column " + column + ")";
			Point point = SwingUtilities.convertPoint(sheet, cell.x + cell.width / 2, cell.y + cell.height / 2, top);
			Component hit = SwingUtilities.getDeepestComponentAt(top, point.x, point.y);
			if (hit != null && SwingUtilities.isDescendingFrom(hit, sheet)) return null;
			return hit == null ? "no component" : hit.getClass().getName() + " named " + hit.getName();
		});
		if (covering == null) return;
		String message = "the table is covered at row " + (row + 1) + ", view column " + column + " by " + covering;
		if (lenient) throw new Refused(message);
		throw new AssertionError(message);
	}

	/** In lenient mode a row that the table does not show (or that is blank) refuses the step. */
	private void requireRow(int row) throws Exception {
		if (!lenient) return;
		List<Task> rows = onEdt(() -> GuiScenarioExpectations.tableTasks(window.manager().getCurrentFrame()));
		if (row < 0 || row >= rows.size() || rows.get(row) == null) throw new Refused("the table has no task in row " + (row + 1));
	}

	/** A monkey step that cannot run in the current state. */
	private static final class Refused extends RuntimeException {
		private static final long serialVersionUID = 1L;

		Refused(String message) {
			super(message);
		}
	}

	private void pressWithModifier(int modifier, int key) {
		robot.keyPress(modifier);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(modifier);
	}

	private void type(char character) {
		int code = KeyEvent.getExtendedKeyCodeForChar(character);
		if (code == KeyEvent.VK_UNDEFINED) throw new IllegalArgumentException("cannot type the character '" + character + "'");
		boolean shift = Character.isUpperCase(character);
		if (shift) robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(code);
		robot.keyRelease(code);
		if (shift) robot.keyRelease(KeyEvent.VK_SHIFT);
	}

	/** The view column showing {@code fieldId} ({@code Field.duration}; the {@code Field.} prefix is optional). */
	private int viewColumnOf(String fieldId) throws Exception {
		String wanted = fieldId.startsWith("Field.") ? fieldId : "Field." + fieldId;
		return onEdt(() -> {
			SpreadSheet sheet = sheet();
			SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
			for (int modelColumn = 0; modelColumn < model.getColumnCount(); modelColumn++) {
				Field field = model.getFieldInColumn(modelColumn);
				if (field != null && wanted.equals(field.getId())) return sheet.convertColumnIndexToView(modelColumn);
			}
			throw new AssertionError("the task table has no column for " + wanted);
		});
	}

	private void scrollGantt(String date) throws Exception {
		long millis = GuiScenarioFixtures.millis(date);
		onEdt(() -> {
			DocumentFrame frame = window.manager().getCurrentFrame();
			if (!(frame.getActiveTopView() instanceof GanttView view) || view.getGantt() == null) {
				throw new AssertionError("the Gantt chart is not the active view");
			}
			Gantt gantt = view.getGantt();
			if (!gantt.scrollToDate(millis)) throw new AssertionError("the Gantt chart could not scroll to " + date);
			return null;
		});
		awaitSteadyGanttPosition("the Gantt chart kept moving after scrolling to " + date);
	}

	/** Moves the table/Gantt divider by {@code dx} pixels, as a user dragging it would. */
	private void dragDivider(int dx) throws Exception {
		onEdt(() -> {
			DocumentFrame frame = window.manager().getCurrentFrame();
			if (!(frame.getActiveTopView() instanceof GanttView view) || view.getGantt() == null) {
				throw new AssertionError("the Gantt chart is not the active view");
			}
			view.setDividerLocation(view.getDividerLocation() + dx);
			return null;
		});
		awaitSteadyGanttPosition("the Gantt chart kept moving after moving the divider by " + dx);
	}

	private void awaitSteadyGanttPosition(String failure) throws Exception {
		// The chart can lay out again after the change; wait until its left position stops moving.
		int[] previous = {Integer.MIN_VALUE};
		GuiAcceptanceSupport.await(() -> {
			try {
				int now = onEdt(() -> {
					Gantt gantt = ((GanttView) window.manager().getCurrentFrame().getActiveTopView()).getGantt();
					return ((JViewport) gantt.getParent()).getViewPosition().x;
				});
				boolean steady = now == previous[0];
				previous[0] = now;
				if (!steady) robot.delay(100);
				return steady;
			} catch (Exception e) {
				throw new AssertionError(e);
			}
		}, failure);
	}

	private void dialog(JsonNode argument) throws Exception {
		AtomicReference<String> title = new AtomicReference<>();
		GuiAcceptanceSupport.await(() -> {
			try {
				title.set(onEdt(GuiScenarioExpectations::modalDialogTitle));
				return title.get() != null;
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "no modal dialog is showing");
		if (argument.hasNonNull("title") && (title.get() == null || !title.get().contains(argument.get("title").asText()))) {
			throw new StepMismatch("a dialog titled \"" + argument.get("title").asText() + "\"", "\"" + title.get() + "\"");
		}
		String press = argument.path("press").asText("escape");
		int code = switch (press) {
			case "escape" -> KeyEvent.VK_ESCAPE;
			case "enter" -> KeyEvent.VK_ENTER;
			default -> throw new IllegalArgumentException("dialog press must be escape or enter: " + press);
		};
		robot.keyPress(code);
		robot.keyRelease(code);
		GuiAcceptanceSupport.await(() -> {
			try {
				return onEdt(GuiScenarioExpectations::modalDialogTitle) == null;
			} catch (Exception failure) {
				throw new AssertionError(failure);
			}
		}, "the dialog \"" + title.get() + "\" stayed open after " + press);
	}

	private void expect(JsonNode argument) throws Exception {
		List<GuiScenarioExpectations.Mismatch> mismatches = GuiScenarioExpectations.check(window, argument);
		if (mismatches.isEmpty()) return;
		Map<String, Object> expected = new LinkedHashMap<>();
		Map<String, Object> actual = new LinkedHashMap<>();
		for (GuiScenarioExpectations.Mismatch mismatch : mismatches) {
			expected.put(mismatch.path(), mismatch.expected());
			actual.put(mismatch.path(), mismatch.actual());
		}
		throw new StepMismatch(MAPPER.writeValueAsString(expected), MAPPER.writeValueAsString(actual));
	}

	private void invariant(String id) throws Exception {
		String violation = com.microproject.ui.testsupport.monkey.GuiMonkeyInvariants.checkState(this, id);
		if (violation != null) throw new StepMismatch("invariant " + id + " holds", violation);
	}

	private void saveReload(String format) throws Exception {
		if (!"mpo".equals(format)) throw new IllegalArgumentException("saveReload supports only \"mpo\": " + format);
		String difference = GuiScenarioExpectations.saveAndReloadDifference(window.project(), workDirectory);
		if (difference != null) {
			throw new StepMismatch("the reloaded project equals the saved one", difference);
		}
	}

	// ---- table access ----

	/** The table of the current document; call on the EDT. */
	SpreadSheet activeSheet() {
		return sheet();
	}

	private SpreadSheet sheet() {
		return window.manager().getCurrentFrame().getActiveSpreadSheet();
	}

	private void clickCell(int row, int column, boolean withControl) throws Exception {
		onEdt(() -> {
			SpreadSheet sheet = sheet();
			sheet.scrollRectToVisible(sheet.getCellRect(row, column, true));
			return null;
		});
		robot.waitForIdle();
		spaceFromLastClick();
		Point point = cellPoint(row, column);
		robot.mouseMove(point.x, point.y);
		if (withControl) robot.keyPress(KeyEvent.VK_CONTROL);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		if (withControl) robot.keyRelease(KeyEvent.VK_CONTROL);
		lastClickNanos = System.nanoTime();
		robot.waitForIdle();
	}

	private Point cellPoint(int row, int column) throws Exception {
		return onEdt(() -> {
			SpreadSheet sheet = sheet();
			sheet.scrollRectToVisible(sheet.getCellRect(row, column, true));
			Rectangle cell = sheet.getCellRect(row, column, true);
			Point location = sheet.getLocationOnScreen();
			return WindowAcceptanceAssertions.robotPointFor(
				new Rectangle(location.x + cell.x, location.y + cell.y, cell.width, cell.height));
		});
	}

	/** Two clicks closer than the platform's double-click interval would act as a double click. */
	private void spaceFromLastClick() {
		if (lastClickNanos != 0) GuiAcceptanceSupport.awaitMultiClickIntervalSince(robot, lastClickNanos);
	}

	private static String onEdtQuietly(java.util.concurrent.Callable<String> action) {
		try {
			return onEdt(action);
		} catch (Exception failure) {
			return failure.toString();
		}
	}

	private static <T> T onEdt(java.util.concurrent.Callable<T> action) throws Exception {
		AtomicReference<T> result = new AtomicReference<>();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		GuiAcceptanceSupport.runOnEdtWithTimeout(() -> {
			try {
				result.set(action.call());
			} catch (Throwable error) {
				failure.set(error);
			}
		}, "scenario step on the EDT");
		if (failure.get() instanceof Exception exception) throw exception;
		if (failure.get() instanceof Error error) throw error;
		return result.get();
	}

	private static void deleteTree(Path directory) throws IOException {
		try (var paths = Files.walk(directory)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
		}
	}
}
