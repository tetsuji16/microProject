/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.InputEvent;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Window;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.field.Field;
import com.microproject.ui.print.GraphPageable;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetParamsImpl;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.ribbon.RibbonDisplayMode;
import com.microproject.ui.ribbon.RibbonDisplayPreferences;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** Physical Wrap Text ribbon journey and Gantt/table geometry integration (#1287). */
class CellWrapGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;
	private RibbonDisplayMode previousRibbonDisplayMode;

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			for (Window owned : Window.getWindows())
				if (owned instanceof JDialog dialog && dialog.isShowing()) dialog.dispose();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
		});
		Environment.setNewLook(previousNewLook);
		if (previousRibbonDisplayMode != null) RibbonDisplayPreferences.save(previousRibbonDisplayMode);
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void taskSheetWrapTextAndGanttGeometryRoundTrip(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		GuiAcceptanceSupport.await(() -> onEdt(() -> window.isShowing() && manager.getCurrentFrame() != null),
			"the project window did not become visible");
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SpreadSheet sheet = onEdt(doc::getTopSpreadSheet);
		int name = onEdt(() -> nameColumn(sheet));
		SwingUtilities.invokeAndWait(() -> {
			var column = sheet.getColumnModel().getColumn(name);
			column.setPreferredWidth(155);
			column.setWidth(155);
		});
		int base = onEdt(() -> sheet.getRowHeight(0));
		assertFalse(onEdt(() -> sheet.isColumnCellWrap("Field.name")));
		click(robot, onEdt(() -> screenCell(sheet, name)));
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton format = GuiAcceptanceSupport.findShowingButtonByText(window,
			menu.getString("GanttChartFormat.contextualTitle"));
		click(robot, screenBounds(format));
		GuiAcceptanceSupport.await(() -> onEdt(format::isSelected), "Gantt Format did not open");
		clickCommand(robot, "RibbonWrapText");
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) > base), "Wrap Text did not grow the task row");
		assertTrue(renderedTextInkHeight(robot, onEdt(() -> screenCell(sheet, name))) >= 20,
			"physical Name cell must paint multiple text lines, not merely grow vertically");
		assertEquals(onEdt(() -> sheet.getCellRect(1, name, true).y),
			onEdt(() -> doc.getGanttView().getGantt().getRowHeights().yOf(1)));
		var gantt = onEdt(() -> doc.getGanttView().getGantt());
		var taskNode = onEdt(() -> gantt.getCache().getVisibleNodes().getElementAt(1));
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			int x = (int) gantt.getCoord().toX(taskNode.getStart() + (taskNode.getEnd() - taskNode.getStart()) / 2);
			int rowCenter = sheet.getCellRect(1, name, true).y + sheet.getRowHeight(1) / 2;
			double y = ((com.microproject.ui.view.gantt.GanttUI)gantt.getUI()).getBarY(1) + ((com.microproject.ui.view.gantt.GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(taskNode).offset() + ((com.microproject.ui.view.gantt.GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(taskNode).height() / 2;
			var hit = gantt.getUI().getNodeAt(x, y);
			return Math.abs(y - rowCenter) < 12 && gantt.getVisibleRect().contains(x, (int)y)
					&& hit != null && hit.getObject() == taskNode;
		}), "the bar must paint and hit-test at the center of its expanded table row");
		var printBefore = onEdt(() -> printSnapshot(doc));
		assertTrue(printBefore.firstHeight() > base, "offline print must measure the wrapped text");
		assertTrue(printBefore.pages() > 1, "the print fixture must span multiple sheets");
		assertTrue(printBefore.pageTwoTextPixels() > 100, "page 2 must paint populated cells below its repeated header");
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(48, name, true)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getRowHeight(48) > base),
			"wrapping must measure rows reached by scrolling");
		assertEquals(printBefore, onEdt(() -> printSnapshot(doc)),
			"detached print page ranges and rendered table pixels must not depend on the live viewport");
		SwingUtilities.invokeAndWait(() -> sheet.scrollRectToVisible(sheet.getCellRect(0, name, true)));
		captureWrapScreenshot(robot, "cell-wrap");
		click(robot, onEdt(() -> screenCell(sheet, name)));
		pressControlShortcut(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isColumnCellWrap("Field.name")
				&& sheet.getRowHeight(0) == base), "one Undo must remove only the text growth");
		verifyTaskSheetWrapText(robot, project, temp);
	}

	@Test
	void informationPaneFollowsTaskAndCommitsOneUndoableName(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		Environment.setNewLook(true);
		Project project = project();
		var resource = project.getResourcePool().createScriptedResource();
		resource.setName("Resource A");
		project.getResourcePool().createScriptedResource().setName("Resource B");
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(55);
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SpreadSheet sheet = onEdt(doc::getTopSpreadSheet);
		click(robot, onEdt(() -> screenCell(sheet, nameColumn(sheet))));
		NormalTask task = onEdt(() -> (NormalTask) sheet.getNodeAtViewRow(0).getImpl());
		String before = task.getName();
		long revision = project.getMutationState().revision();
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, InformationPane.text("title"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "informationPane.name") != null),
			"the right pane must show the selected task");
		var input = (javax.swing.JTextField) onEdt(() -> named(window, "informationPane.name"));
		assertEquals(before, onEdt(input::getText));
		SwingUtilities.invokeAndWait(() -> {
			var split = (javax.swing.JSplitPane) doc.getMainView().getParent();
			split.setDividerLocation(split.getDividerLocation() - 40);
		});
		assertEquals(revision, project.getMutationState().revision());
		click(robot, screenBounds(input));
		pressControlShortcut(robot, KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_X);
		robot.keyRelease(KeyEvent.VK_X);
		GuiAcceptanceSupport.await(() -> onEdt(doc::hasInformationDraft), "typing must only stage a draft");
		assertEquals(before, task.getName());
		String after = onEdt(input::getText);
		Rectangle second = onEdt(() -> screenCell(sheet, nameColumn(sheet)));
		second.translate(0, onEdt(() -> sheet.getRowHeight(0)));
		click(robot, second);
		GuiAcceptanceSupport.await(() -> onEdt(() -> Arrays.stream(Window.getWindows())
			.anyMatch(w -> w instanceof JDialog dialog && dialog.isShowing()
				&& InformationPane.text("title").equals(dialog.getTitle()))), "selection must ask about the pending name");
		robot.keyPress(KeyEvent.VK_ESCAPE);
		robot.keyRelease(KeyEvent.VK_ESCAPE);
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedRow() == 0 && input.isFocusOwner()),
			"cancel must restore the old task and editor");
		assertEquals(after, onEdt(input::getText));
		assertEquals(before, task.getName());
		click(robot, screenBounds(onEdt(() -> named(window, "informationPane.apply"))));
		GuiAcceptanceSupport.await(() -> after.equals(task.getName()), "apply did not rename the original task");
		click(robot, screenBounds(onEdt(() -> named(window, "informationPane.close"))));
		click(robot, onEdt(() -> screenCell(sheet, nameColumn(sheet))));
		pressControlShortcut(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> before.equals(task.getName()), "one Undo must restore the original name");
		pressControlShortcut(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> after.equals(task.getName()), "Redo must restore the applied name");
		Path file = temp.resolve("information.mpo");
		try (var out = Files.newOutputStream(file)) {
			assertTrue(new MpoFileImporter().saveProject(project, out));
		}
		try (var in = Files.newInputStream(file)) {
			assertEquals(after, new MpoFileImporter().loadProject(in).findByUniqueId(task.getUniqueId()).getName());
		}

		SwingUtilities.invokeAndWait(doc::activateResourceView);
		SpreadSheet resources = onEdt(doc::getTopSpreadSheet);
		click(robot, onEdt(() -> screenCell(resources, nameColumn(resources))));
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, InformationPane.text("title"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> input.isShowing() && "Resource A".equals(input.getText())),
			"reopening the pane must follow the resource selection");
		click(robot, screenBounds(input));
		pressControlShortcut(robot, KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_B);
		robot.keyRelease(KeyEvent.VK_B);
		GuiAcceptanceSupport.await(() -> onEdt(doc::hasInformationDraft), "resource draft missing");
		click(robot, screenBounds(onEdt(() -> named(window, "informationPane.discard"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> "Resource A".equals(input.getText())), "discard left stale text");
		assertEquals("Resource A", resource.getName());
		SwingUtilities.invokeAndWait(() -> resources.setRowSelectionInterval(0, 1));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !input.isShowing()), "multiple rows must clear the pane");
		SwingUtilities.invokeAndWait(() -> {
			project.setReadOnly(true);
			resources.setRowSelectionInterval(1, 1);
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> "Resource B".equals(input.getText()) && !input.isEditable()),
			"read-only selection must show a non-editable name");
		SwingUtilities.invokeAndWait(resources::clearSelection);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !input.isShowing()), "empty selection must clear the pane");
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.RIBBON_CLICK)
	void informationPaneResolvesDraftBeforeSharedGanttPresentationChanges() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		Project project = project();
		showProject(project);
		Robot robot = new GuiRobot();
		robot.setAutoDelay(55);
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SwingUtilities.invokeAndWait(doc::activateGanttView);
		SpreadSheet sheet = onEdt(doc::getTopSpreadSheet);
		click(robot, onEdt(() -> screenCell(sheet, nameColumn(sheet))));
		var node = onEdt(sheet::singleSelectedNode);
		assertNotNull(node);
		NormalTask task = (NormalTask) node.getImpl();
		String before = task.getName();
		long revision = project.getMutationState().revision();
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window, InformationPane.text("title"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window, "informationPane.name") != null), "the right pane must show the selected task");
		var input = (javax.swing.JTextField) onEdt(() -> named(window, "informationPane.name"));
		click(robot, screenBounds(input));
		pressControlShortcut(robot, KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_X);
		robot.keyRelease(KeyEvent.VK_X);
		GuiAcceptanceSupport.await(() -> onEdt(doc::hasInformationDraft), "typing must stage a draft");
		String draft = onEdt(input::getText);
		assertNotEquals(before, draft);
		assertEquals(before, task.getName());
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
		AbstractButton view = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(view));
		GuiAcceptanceSupport.await(() -> onEdt(view::isSelected), "View did not open");

		for (String command : new String[]{"RibbonTrackingGantt", "RibbonTaskSheet"}) {
			clickCommand(robot, command);
			awaitInformationPrompt();
			assertTrue(onEdt(doc::isStandardGanttViewActive), command);
			assertFalse(onEdt(() -> doc.getGanttView().isTracking()), command);
			assertFalse(onEdt(() -> doc.getGanttView().isTaskSheet()), command);
			robot.keyPress(KeyEvent.VK_ESCAPE);
			robot.keyRelease(KeyEvent.VK_ESCAPE);
			GuiAcceptanceSupport.await(() -> onEdt(() -> showingInformationPrompt() == null), "Cancel did not dismiss the prompt");
			assertTrue(onEdt(doc::isStandardGanttViewActive), command);
			assertSame(node, onEdt(sheet::singleSelectedNode), command);
			assertEquals(draft, onEdt(input::getText), command);
			assertEquals(before, task.getName(), command);
			assertEquals(revision, project.getMutationState().revision(), command);
		}
		clickCommand(robot, "RibbonTrackingGantt");
		JDialog prompt = awaitInformationPrompt();
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(prompt, InformationPane.text("apply"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_TRACKING_GANTT.equals(doc.getTopViewId())
			&& doc.getGanttView().isTracking() && !doc.hasInformationDraft()), "Apply must commit then enter Tracking");
		assertEquals(draft, task.getName());
		assertSame(node, onEdt(sheet::singleSelectedNode));
		long appliedRevision = project.getMutationState().revision();
		assertTrue(appliedRevision > revision);
		click(robot, screenBounds(input));
		pressControlShortcut(robot, KeyEvent.VK_A);
		robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> onEdt(doc::hasInformationDraft), "second draft missing");
		clickCommand(robot, "RibbonTaskSheet");
		prompt = awaitInformationPrompt();
		assertTrue(onEdt(() -> doc.getGanttView().isTracking() && !doc.getGanttView().isTaskSheet()));
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(prompt, InformationPane.text("discard"))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_TASK_SHEET.equals(doc.getTopViewId())
			&& doc.getGanttView().isTaskSheet() && !doc.hasInformationDraft()), "Discard must enter Task Sheet without changing name");
		assertEquals(draft, task.getName());
		assertEquals(appliedRevision, project.getMutationState().revision());
		assertSame(node, onEdt(sheet::singleSelectedNode));
	}

	private static JDialog showingInformationPrompt() {
		return Arrays.stream(Window.getWindows()).filter(w -> w instanceof JDialog dialog && dialog.isShowing()
			&& InformationPane.text("title").equals(dialog.getTitle())).map(w -> (JDialog) w).findFirst().orElse(null);
	}

	private static JDialog awaitInformationPrompt() throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> showingInformationPrompt() != null), "view transition must resolve the pending name");
		return onEdt(CellWrapGuiAcceptanceTest::showingInformationPrompt);
	}

	private static Component named(Container parent, String name) {
		for (Component child : parent.getComponents()) {
			if (name.equals(child.getName()) && child.isShowing()) return child;
			if (child instanceof Container container) {
				Component match = named(container, name);
				if (match != null) return match;
			}
		}
		return null;
	}

	private void verifyTaskSheetWrapText(Robot robot, Project project, Path temp) throws Exception {
		ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");

		AbstractButton view = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString("ViewRibbonTask.title"));
		click(robot, screenBounds(view));
		GuiAcceptanceSupport.await(() -> onEdt(view::isSelected), "View did not open");
		clickCommand(robot, "RibbonTaskSheet");
		GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_TASK_SHEET
			.equals(manager.getCurrentFrame().getTopViewId())), "Task Sheet did not open");

		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SpreadSheet sheet = onEdt(doc::getTopSpreadSheet);
		int name = onEdt(() -> nameColumn(sheet));
		SwingUtilities.invokeAndWait(() -> {
			var column = sheet.getColumnModel().getColumn(name);
			column.setPreferredWidth(155);
			column.setWidth(155);
			sheet.scrollRectToVisible(sheet.getCellRect(0, name, true));
		});
		int base = onEdt(() -> sheet.getRowHeight(0));
		int adjacentBase = onEdt(() -> sheet.getRowHeight(1));
		int width = onEdt(() -> sheet.getColumnModel().getColumn(name).getWidth());
		assertFalse(onEdt(() -> sheet.isColumnCellWrap("Field.name")), "Name starts unwrapped");
		click(robot, onEdt(() -> screenCell(sheet, name)));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.getSelectedRow() == 0
			&& sheet.getSelection().getActiveColumn() == name),
			"the real click did not select the Task Sheet Name cell");

		AbstractButton format = GuiAcceptanceSupport.findShowingButtonByText(window,
			menu.getString("TaskSheetFormat.contextualTitle"));
		click(robot, screenBounds(format));
		GuiAcceptanceSupport.await(() -> onEdt(format::isSelected), "Task Sheet Format did not open");
		clickCommand(robot, "RibbonWrapText");
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
			&& sheet.getRowHeight(0) > base && sheet.getRowHeight(1) > adjacentBase),
			"Task Sheet Wrap Text did not grow the Name rows");
		// The ribbon selects the whole column; Redo restores the active cell. Its outline
		// changes renderer insets, so compare exact height on a row that is never active.
		int adjacentWrapped = onEdt(() -> sheet.getRowHeight(1));
		assertTrue(renderedTextInkHeight(robot, onEdt(() -> screenCell(sheet, name))) >= 20,
			"Task Sheet Name must visibly paint multiple lines");

		click(robot, onEdt(() -> screenCell(sheet, name)));
		pressControlShortcut(robot, KeyEvent.VK_Z);
		GuiAcceptanceSupport.await(() -> onEdt(() -> !sheet.isColumnCellWrap("Field.name")
			&& sheet.getRowHeight(0) == base && sheet.getRowHeight(1) == adjacentBase),
			"one Undo must restore the Name flag and both original row heights");
		// Undo rebuilds the live table and updates the enabled document shortcuts on the EDT.
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isFocusOwner() && doc.getUndoController().canRedo()
			&& manager.getMenuManager().getActionFromId(MenuActionConstants.ACTION_REDO).isEnabled()),
			"the Task Sheet must regain focus and advertise Redo before the next physical keypress");
		pressControlShortcut(robot, KeyEvent.VK_Y);
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap("Field.name")
			&& sheet.getColumnModel().getColumn(name).getWidth() == width
			&& sheet.getRowHeight(0) > base && sheet.getRowHeight(1) == adjacentWrapped
			&& !doc.getUndoController().canRedo()),
			"one Redo must restore Name wrapping and the same non-active row geometry");
		assertTrue(renderedTextInkHeight(robot, onEdt(() -> screenCell(sheet, name))) >= 20,
			"the active Name cell must also paint multiple lines after Redo");

		Path mpo = temp.resolve("task-sheet-wrap.mpo");
		try (var output = Files.newOutputStream(mpo)) {
			assertTrue(new MpoFileImporter().saveProject(project, output));
		}
		Project reopened;
		try (var input = Files.newInputStream(mpo)) {
			reopened = new MpoFileImporter().loadProject(input);
		}
		var fields = reopened.getFieldArray();
		var wrappedFields = java.util.stream.IntStream.range(1, fields.size())
			.filter(fields::isCellWrap).mapToObj(i -> fields.get(i).getId()).toList();
		assertEquals(java.util.List.of("Field.name"), wrappedFields, "only Name must remain wrapped in the reopened MPO");

		captureWrapScreenshot(robot, "cell-wrap-task-sheet");
		click(robot, screenBounds(view));
		GuiAcceptanceSupport.await(() -> onEdt(view::isSelected), "View did not reopen");
		clickCommand(robot, "RibbonGantt");
		GuiAcceptanceSupport.await(() -> onEdt(() -> MenuActionConstants.ACTION_GANTT.equals(doc.getTopViewId())
			&& doc.getTopSpreadSheet().isColumnCellWrap("Field.name")),
			"Gantt must reflect Name wrapping set in Task Sheet on their shared layout");
	}

	@Test
	@GuiJourney(GuiJourney.InputMechanism.CONTEXT_MENU)
	void taskUsageHeaderWrapKeepsBothDistributionRowsInTheSameGroup() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "Robot requires a desktop");
		previousNewLook = Environment.isNewLook();
		previousRibbonDisplayMode = RibbonDisplayPreferences.load();
		RibbonDisplayPreferences.save(RibbonDisplayMode.ALWAYS_SHOW);
		Environment.setNewLook(true);
		showProject(project());
		Robot robot = new GuiRobot();
		robot.setAutoDelay(45);
		DocumentFrame doc = onEdt(manager::getCurrentFrame);
		SwingUtilities.invokeAndWait(() -> assertTrue(doc.activateView(MenuActionConstants.ACTION_TASK_USAGE_DETAIL)));
		var usage = onEdt(doc::getTaskUsageDetailView);
		var sheet = onEdt(usage::getSpreadSheet);
		var time = onEdt(usage::getTimeSpreadSheet);
		SwingUtilities.invokeAndWait(() -> {
			var model = (com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel) time.getModel();
			if (model.getRowMultiple() < 2) usage.addDetailFields(java.util.List.of(usage.getAvailableDetailFields().getFirst()));
		});
		int multiple = onEdt(() -> ((com.microproject.ui.view.spreadsheet.time.TimeSpreadSheetModel)
			time.getModel()).getRowMultiple());
		assertTrue(multiple >= 2);
		int nameColumn = onEdt(() -> {
			for (int c=0; c<sheet.getColumnCount(); c++)
				if (sheet.getColumnModel().getColumn(c).getIdentifier() instanceof Field field && field.isNameField())
					return c;
			throw new AssertionError("Missing Usage name column");
		});
		String fieldId = onEdt(() -> ((Field)sheet.getColumnModel().getColumn(nameColumn).getIdentifier()).getId());
		SwingUtilities.invokeAndWait(() -> {
			var column = sheet.getColumnModel().getColumn(nameColumn);
			column.setPreferredWidth(145);
			column.setWidth(145);
			// Task Usage's default table starts with cost fields. Bring Name onscreen.
			sheet.scrollRectToVisible(sheet.getCellRect(0, nameColumn, true));
		});
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			var column = sheet.getTableHeader().getHeaderRect(nameColumn);
			return sheet.getTableHeader().isShowing() && sheet.getTableHeader().getVisibleRect()
					.contains(column.x + column.width / 2, column.height / 2);
		}), "the actual Name column heading must be in the Task Usage viewport");
		Point header = onEdt(() -> {
			var bounds = sheet.getTableHeader().getHeaderRect(nameColumn);
			Point point = sheet.getTableHeader().getLocationOnScreen();
			point.translate(bounds.x + bounds.width / 2, bounds.height / 2);
			return point;
		});
		robot.mouseMove(header.x, header.y);
		robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
		String text = com.microproject.i18n.Messages.getString("SpreadSheetColumnMenu.CellWrap");
		try {
			GuiAcceptanceSupport.await(() -> onEdt(() -> showingPopupCheckBox(text) != null),
				"the Usage name heading did not offer Wrap Text");
		} catch (AssertionError failure) {
			var artifacts = java.nio.file.Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
			java.nio.file.Files.createDirectories(artifacts);
			var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
			javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png", artifacts.resolve("usage-popup-failure.png").toFile());
			throw failure;
		}
		click(robot, screenBounds(onEdt(() -> showingPopupCheckBox(text))));
		GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isColumnCellWrap(fieldId)
				&& time.hasMeasuredRowHeights()), "Task Usage vertical wrapping was not synchronized");

		SwingUtilities.invokeAndWait(() -> {
			assertEquals(time.getRowHeight(), time.getRowHeight(0), "first detail row retains its baseline");
			assertTrue(time.getRowHeight(multiple - 1) > time.getRowHeight(), "last detail row absorbs the extra height");
			assertEquals(sheet.getCellRect(1, nameColumn, true).y, time.getCellRect(multiple, 0, true).y);
			int bottom = time.getCellRect(multiple, 0, true).y - 1;
			assertEquals(multiple - 1, time.rowAtPoint(new Point(1, bottom)), "additional space belongs to the last detail row");
		});
		var artifacts = java.nio.file.Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		java.nio.file.Files.createDirectories(artifacts);
		var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
		javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png",
			artifacts.resolve("cell-wrap-usage-" + Locale.getDefault().toLanguageTag() + ".png").toFile());
	}

	private void captureWrapScreenshot(Robot robot, String prefix) throws Exception {
		var artifacts = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"));
		Files.createDirectories(artifacts);
		var bounds = onEdt(() -> new Rectangle(window.getLocationOnScreen(), window.getSize()));
		javax.imageio.ImageIO.write(robot.createScreenCapture(bounds), "png",
			artifacts.resolve(prefix + "-" + Locale.getDefault().toLanguageTag() + ".png").toFile());
	}

	private static JCheckBoxMenuItem showingPopupCheckBox(String text) {
		for (var element : MenuSelectionManager.defaultManager().getSelectedPath())
			if (element instanceof JPopupMenu popup && popup.isShowing())
				for (var child : popup.getComponents())
					if (child instanceof JCheckBoxMenuItem item && text.equals(item.getText())) return item;
		return null;
	}

	private static int renderedTextInkHeight(Robot robot, Rectangle cell) {
		Rectangle interior = new Rectangle(cell.x + 17, cell.y + 3, cell.width - 21, cell.height - 6);
		BufferedImage image = robot.createScreenCapture(interior);
		int first = -1, last = -1;
		for (int y = 0; y < image.getHeight(); y++) {
			int ink = 0;
			for (int x = 0; x < image.getWidth(); x++) {
				int rgb = image.getRGB(x, y);
				if ((rgb & 0xffffff) < 0x646464) ink++;
			}
			if (ink >= 3) {
				if (first == -1) first = y;
				last = y;
			}
		}
		return first == -1 ? 0 : last - first + 1;
	}

	private static int nameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++)
			if (sheet.getColumnModel().getColumn(column).getIdentifier() instanceof Field field
					&& "Field.name".equals(field.getId())) return column;
		throw new AssertionError("No Name column");
	}

	private static void pressControlShortcut(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(key);
		robot.keyRelease(key);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static Rectangle screenCell(SpreadSheet sheet, int column) {
		Rectangle cell = sheet.getCellRect(0, column, true);
		Point screen = sheet.getLocationOnScreen();
		cell.translate(screen.x, screen.y);
		return cell;
	}

	private record PrintSnapshot(Rectangle bounds, int firstHeight, int pages, int pageTwoStart,
			int pageOneRaster, int pageTwoRaster, long pageTwoTextPixels, int chartRaster) { }

	private static PrintSnapshot printSnapshot(DocumentFrame doc) {
		GraphPageable document = PrintDocumentFactory.getInstance().createDocument(doc, false, true,
			new javax.print.PrintService[0], null);
		var renderer = document.getRenderer();
		var params = (SpreadSheetParamsImpl) renderer.getParams();
		params.setRightPartVisible(false);
		params.setPrintBounds(new Rectangle(0, 0, 680, 430));
		var printCopy = renderer.createSafePrintCopy();
		var copiedParams = (SpreadSheetParamsImpl) printCopy.getParams();
		assertNotSame(params.getRowHeights(), copiedParams.getRowHeights(), "print workers own their height indexes");
		assertNotSame(params.getColumnModel(), copiedParams.getColumnModel(), "print workers own their cell renderers");
		assertTrue(copiedParams.getRowHeights().hasAutomaticHeights());
		int[][] raster = new int[2][];
		for (int page = 0; page < 2; page++) {
			BufferedImage image = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
			var graphics = image.createGraphics();
			try {
				graphics.setColor(java.awt.Color.WHITE);
				graphics.fillRect(0, 0, 680, 430);
				renderer.paint(graphics, page, 0);
			} finally {
				graphics.dispose();
			}
			raster[page] = image.getRGB(20, 90, 480, 120, null, 0, 480);
		}
		BufferedImage secondCopy = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
		var copyGraphics = secondCopy.createGraphics();
		try {
			copyGraphics.setColor(java.awt.Color.WHITE);
			copyGraphics.fillRect(0, 0, 680, 430);
			printCopy.paint(copyGraphics, 1, 0);
		} finally {
			copyGraphics.dispose();
		}
		assertArrayEquals(raster[1], secondCopy.getRGB(20, 90, 480, 120, null, 0, 480),
			"the safe-print worker copy must preserve the deterministic second page");
		long textPixels = Arrays.stream(raster[1]).filter(rgb -> (rgb & 0xFFFFFF) < 0x555555).count();
		Rectangle tableBounds = params.getDrawingBounds();
		int firstHeight = params.getRowHeights().heightOf(0);
		int pageCount = params.getPrintRows();
		int pageTwoStart = params.getRowPageInfo(1).getStart();
		params.setLeftPartVisible(false);
		params.setRightPartVisible(true);
		BufferedImage chart = new BufferedImage(680, 430, BufferedImage.TYPE_INT_RGB);
		var graphics = chart.createGraphics();
		try {
			graphics.setClip(0, 0, chart.getWidth(), chart.getHeight());
			renderer.paint(graphics, 0, 0);
		} finally {
			graphics.dispose();
		}
		var dependencies = params.getCache().getVisibleDependencies().getIterator();
		assertTrue(dependencies.hasNext(), "the detached chart fixture has a link");
		var link = (com.microproject.ui.view.model.cache.GraphicDependency) dependencies.next();
		var path = ((com.microproject.ui.export.svg.GanttSVGRenderer) renderer).copyPaintedLinkPath(link).getPathIterator(null);
		double[] xy = new double[6];
		assertFalse(path.isDone(), "offline painting must route the link");
		path.currentSegment(xy);
		int barOffset = params.getConfiguration().getGanttBarYOffset() + params.getConfiguration().getGanttBarHeight() / 2;
		assertEquals(params.getRowHeights().contentYOf(0) + barOffset, xy[1], 0.1);
		while (!path.isDone()) {
			path.currentSegment(xy);
			path.next();
		}
		assertEquals(params.getRowHeights().contentYOf(1) + barOffset, xy[1], 0.1);
		return new PrintSnapshot(tableBounds, firstHeight, pageCount, pageTwoStart,
			Arrays.hashCode(raster[0]), Arrays.hashCode(raster[1]), textPixels,
			Arrays.hashCode(chart.getRGB(0, 0, 680, 430, null, 0, 680)));
	}

	private void showProject(Project project) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("microProject - wrap text acceptance", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			RibbonController ribbon = findRibbonController(window);
			if (ribbon == null) throw new AssertionError("application ribbon controller was not installed");
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			manager.addProjectFrame(project);
			window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
			window.setSize(1280, 760);
			window.setLocationByPlatform(true);
			window.setAlwaysOnTop(false);
			window.setVisible(true);
			window.toFront();
			window.requestFocus();
		});
	}

	private static Project project() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("cell-wrap", undo), undo);
		project.initialize(false, false);
		NormalTask first = null;
		for (int index = 0; index < 55; index++) {
			NormalTask task = project.createScriptedTask();
			task.setName(Locale.getDefault().getLanguage().equals("ja")
				? "計画を確認し、長いタスク名を指定した列幅で複数行に折り返して表示する作業 " + index
				: "Verify the full task name is wrapped across several lines in a moderately narrow column " + index);
			project.connectTask(task);
			project.getTaskOutlines().addToAll(task, null);
			task.setDuration(com.microproject.options.CalendarOption.getInstance().getMillisPerDay() * 4);
			if (index == 0) first = task;
			if (index == 1) DependencyService.getInstance().newDependency(first, task, DependencyType.SS, 0L, project);
		}
		project.recalculate();
		return project;
	}

	private void clickCommand(Robot robot, String commandId) throws Exception {
		AbstractButton button = RibbonGuiSupport.findVisibleOrExpand(robot, window, commandId);
		click(robot, screenBounds(button));
	}

	private static RibbonController findRibbonController(Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof RibbonController ribbon) return ribbon;
			if (component instanceof Container child) {
				RibbonController found = findRibbonController(child);
				if (found != null) return found;
			}
		}
		return null;
	}
}
