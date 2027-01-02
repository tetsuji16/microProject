/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiJourney.InputMechanism;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractButton;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.renderer.NameCellComponent;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

/** GUI-MSP-WINDOW-07: document-root shortcuts mutate only the active project. */
class TwoDocumentShortcutIsolationGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private boolean previousNewLook;

	@AfterEach
	void closeWindows() throws Exception {
		if (manager != null) SwingUtilities.invokeAndWait(manager::cleanUp);
		for (java.awt.Window candidate : java.awt.Window.getWindows()) {
			if (candidate instanceof MainRibbonFrame frame && frame != window)
				SwingUtilities.invokeAndWait(frame::dispose);
		}
		if (window != null) SwingUtilities.invokeAndWait(window::dispose);
		Environment.setNewLook(previousNewLook);
	}

	@Test
	@GuiJourney(InputMechanism.KEYBOARD_SHORTCUT)
	void physicalCtrlDeleteAndUndoStayWithEachActiveDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Project[] projects = { project("Shortcut Alpha"), project("Shortcut Beta") };
		NormalTask[] tasks = { task(projects[0], "Alpha task"), task(projects[1], "Beta task") };
		DocumentFrame[] documents = new DocumentFrame[2];
		SpreadSheet[] sheets = new SpreadSheet[2];
		int[][] cells = new int[2][2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Two-document shortcut isolation", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			documents[0] = manager.addProjectFrame(projects[0]);
			window.setSize(1000, 650);
			window.setLocation(40, 40);
			window.setVisible(true);
			documents[1] = manager.addProjectFrame(projects[1]);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && documents[0].isShowing()
				&& documents[1].isShowing(), "both project documents did not become visible");
		MainRibbonFrame[] secondary = java.util.Arrays.stream(java.awt.Window.getWindows())
			.filter(candidate -> candidate instanceof MainRibbonFrame && candidate != window && candidate.isShowing())
			.map(MainRibbonFrame.class::cast).toArray(MainRibbonFrame[]::new);
		assertEquals(1, secondary.length, "expected exactly one independent secondary project window");
		SwingUtilities.invokeAndWait(() -> {
			// Keep both physical targets in the same usable screen area. The active
			// document is raised before each real Robot click so the other window
			// cannot cover its task row on narrow desktops.
			secondary[0].setBounds(window.getBounds());
			for (int i = 0; i < 2; i++) {
				sheets[i] = documents[i].getActiveSpreadSheet();
				cells[i][0] = findTaskRow(sheets[i], tasks[i]);
				cells[i][1] = findNameColumn(sheets[i]);
				assertTrue(cells[i][0] >= 0 && cells[i][1] >= 0, "task Name cell must be visible in document " + i);
			}
		});

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		selectAndClear(robot, 1, documents, sheets, cells);
		GuiAcceptanceSupport.await(() -> "".equals(tasks[1].getName()), "active secondary shortcut did not clear Beta");
		assertEquals("Alpha task", tasks[0].getName(), "secondary shortcut changed the inactive primary model");
		assertSame(documents[1], manager.getCurrentFrame(), "secondary window must own the active document");
		assertSelectedTask(sheets[1], cells[1][0], tasks[1]);
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "Beta task".equals(tasks[1].getName()), "secondary Ctrl+Z did not undo Beta clear");
		assertEquals("Alpha task", tasks[0].getName(), "secondary Ctrl+Z changed the inactive primary model");
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(tasks[1].getName()), "secondary Ctrl+Y did not redo Beta clear");

		selectAndClear(robot, 0, documents, sheets, cells);
		GuiAcceptanceSupport.await(() -> "".equals(tasks[0].getName()), "active primary shortcut did not clear Alpha");
		assertEquals("", tasks[1].getName(), "primary shortcut unexpectedly changed the inactive secondary model");
		assertSame(documents[0], manager.getCurrentFrame(), "primary window must own the active document after switching back");
		assertSelectedTask(sheets[0], cells[0][0], tasks[0]);
		assertSelectedTask(sheets[1], cells[1][0], tasks[1]);
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "Alpha task".equals(tasks[0].getName()), "primary Ctrl+Z did not undo Alpha clear");
		assertEquals("", tasks[1].getName(), "primary Ctrl+Z changed the inactive secondary model");
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y); robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(tasks[0].getName()), "primary Ctrl+Y did not redo Alpha clear");
		assertSelectedTask(sheets[0], cells[0][0], tasks[0]);
		assertSelectedTask(sheets[1], cells[1][0], tasks[1]);
		physicalSelectAllCommitsAnActiveEdit(robot, documents[0], sheets[0], cells[0], tasks[0]);
	}

	/** The font menus of a collapsed group belong to the document window in which they were opened. */
	@Test
	void collapsedFontMenuReturnsTheFocusToItsOwnDocument() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		previousNewLook = Environment.isNewLook();
		Environment.setNewLook(true);
		Project[] projects = { project("Font Alpha"), project("Font Beta") };
		NormalTask[] tasks = { task(projects[0], "Alpha task"), task(projects[1], "Beta task") };
		DocumentFrame[] documents = new DocumentFrame[2];
		SpreadSheet[] sheets = new SpreadSheet[2];
		int[][] cells = new int[2][2];
		SwingUtilities.invokeAndWait(() -> {
			window = new MainRibbonFrame("Two-document font menus", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			documents[0] = manager.addProjectFrame(projects[0]);
			window.setSize(MainRibbonFrame.MINIMUM_SIZE);
			window.setLocation(40, 40);
			window.setVisible(true);
			documents[1] = manager.addProjectFrame(projects[1]);
		});
		GuiAcceptanceSupport.await(() -> documents[0].isShowing() && documents[1].isShowing(),
			"both project documents did not become visible");
		SwingUtilities.invokeAndWait(() -> {
			SwingUtilities.getWindowAncestor(documents[1]).setBounds(window.getBounds());
			for (int i = 0; i < 2; i++) {
				sheets[i] = documents[i].getActiveSpreadSheet();
				cells[i][0] = findTaskRow(sheets[i], tasks[i]);
				cells[i][1] = findNameColumn(sheets[i]);
			}
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(45);
		for (int index : new int[] { 1, 0 }) {
			NormalTask task = tasks[index];
			NormalTask other = tasks[1 - index];
			Integer otherSize = other.getFontSize();
			Integer original = task.getFontSize();
			selectTask(robot, index, documents, sheets, cells);
			java.awt.Window owner = SwingUtilities.getWindowAncestor(documents[index]);
			GuiAcceptanceSupport.awaitLaidOut(owner, "the minimum-width ribbon did not lay out");

			openCollapsedFontSizes(robot, owner);
			for (int level = 0; level < 2 && MenuSelectionManager.defaultManager().getSelectedPath().length > 0; level++) {
				robot.keyPress(KeyEvent.VK_ESCAPE); robot.keyRelease(KeyEvent.VK_ESCAPE);
				robot.waitForIdle();
			}
			GuiAcceptanceSupport.await(() -> MenuSelectionManager.defaultManager().getSelectedPath().length == 0,
				"Esc did not close the collapsed font menus");
			assertEquals(original, task.getFontSize(), "a canceled font menu changed the task");
			assertSelectedTask(sheets[index], cells[index][0], task);

			AbstractButton size = openCollapsedFontSizes(robot, owner);
			Point[] target = new Point[1];
			SwingUtilities.invokeAndWait(() -> {
				target[0] = size.getLocationOnScreen();
				target[0].translate(size.getWidth() / 2, size.getHeight() / 2);
			});
			robot.mouseMove(target[0].x, target[0].y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			GuiAcceptanceSupport.await(() -> Integer.valueOf(20).equals(task.getFontSize()), "the font size did not change");
			GuiAcceptanceSupport.await(sheets[index]::isFocusOwner, "the table of document " + index + " did not get the focus back");
			assertSame(documents[index], manager.getCurrentFrame(), "the font menu activated another document");
			assertSelectedTask(sheets[index], cells[index][0], task);

			chord(robot, KeyEvent.VK_Z);
			GuiAcceptanceSupport.await(() -> java.util.Objects.equals(original, task.getFontSize()), "Ctrl+Z did not undo the font size");
			chord(robot, KeyEvent.VK_Y);
			GuiAcceptanceSupport.await(() -> Integer.valueOf(20).equals(task.getFontSize()), "Ctrl+Y did not redo the font size");
			assertEquals(otherSize, other.getFontSize(), "the other document changed");
			assertSelectedTask(sheets[index], cells[index][0], task);
		}
	}

	private static AbstractButton openCollapsedFontSizes(Robot robot, java.awt.Window owner) throws Exception {
		AbstractButton menu = RibbonGuiSupport.findVisibleOrExpand(robot, owner, "RibbonFontSize");
		assertTrue(menu instanceof javax.swing.JMenu, "the fixture must reach the font sizes through the collapsed group");
		Point[] target = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			target[0] = menu.getLocationOnScreen();
			target[0].translate(menu.getWidth() / 2, menu.getHeight() / 2);
		});
		robot.mouseMove(target[0].x, target[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		AbstractButton[] item = new AbstractButton[1];
		GuiAcceptanceSupport.await(() -> {
			for (Component component : ((javax.swing.JMenu) menu).getPopupMenu().getComponents())
				if (component instanceof AbstractButton button && button.isShowing() && "20".equals(button.getText())) item[0] = button;
			return item[0] != null;
		}, "the collapsed font size menu did not open");
		return item[0];
	}

	private void physicalSelectAllCommitsAnActiveEdit(Robot robot, DocumentFrame document, SpreadSheet sheet,
			int[] cell, NormalTask task) throws Exception {
		Rectangle[] bounds = new Rectangle[1];
		java.awt.Window owner = SwingUtilities.getWindowAncestor(document);
		SwingUtilities.invokeAndWait(() -> {
			manager.activateDocumentWindow(document);
			owner.setVisible(true);
			owner.toFront();
			owner.requestFocus();
			bounds[0] = sheet.getCellRect(cell[0], cell[1], true);
		});
		GuiAcceptanceSupport.await(() -> owner.isActive() && manager.getCurrentFrame() == document,
			"the real document must own the active selection route");
		Point origin = sheet.getLocationOnScreen();
		Point target = new Point(origin.x + bounds[0].x + Math.max(2, bounds[0].width / 2),
			origin.y + bounds[0].y + Math.max(2, bounds[0].height / 2));
		robot.mouseMove(target.x, target.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> sheet.getSelectedRow() == cell[0],
			"physical click must select the Name task before editing");
		SwingUtilities.invokeAndWait(() -> {
			sheet.changeSelection(cell[0], cell[1], false, false);
			sheet.requestFocusInWindow();
		});
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_P);
		robot.keyRelease(KeyEvent.VK_P);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		GuiAcceptanceSupport.await(sheet::isEditing, "the first physical Name character must start editing");
		JTextComponent input = activeTextEditor(sheet);
		GuiAcceptanceSupport.await(input::isFocusOwner, "the active Name editor must own physical key focus");
		for (char character : "hysical selection edit".toCharArray()) {
			int keyCode = KeyEvent.getExtendedKeyCodeForChar(character);
			robot.keyPress(keyCode);
			robot.keyRelease(keyCode);
		}
		robot.waitForIdle();
		assertEquals("Physical selection edit", input.getText(), "physical multi-character input must reach the Name editor");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_SHIFT);
		robot.keyPress(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SPACE);
		robot.keyRelease(KeyEvent.VK_SHIFT);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		robot.waitForIdle();
		GuiAcceptanceSupport.await(() -> !sheet.isEditing(),
			"physical Select All must commit the active Name edit in the real document sheet");
		assertEquals("Physical selection edit", task.getName(), "Select All must retain the committed text");
		assertSelectedTask(sheet, cell[0], task);
		SwingUtilities.invokeAndWait(() -> {
			Component renderer = sheet.prepareRenderer(sheet.getCellRenderer(cell[0], cell[1]), cell[0], cell[1]);
			assertEquals("Physical selection edit", ((NameCellComponent) renderer).getText(),
				"committed Name must render after the physical Select All route");
		});
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "".equals(task.getName()),
			"Ctrl+Z must undo the committed Name edit after Select All");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_Y);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> "Physical selection edit".equals(task.getName()),
			"Ctrl+Y must redo the committed Name edit after Select All");
	}

	private static JTextComponent activeTextEditor(SpreadSheet sheet) throws Exception {
		JTextComponent[] editor = new JTextComponent[1];
		SwingUtilities.invokeAndWait(() -> {
			Component component = sheet.getEditorComponent();
			if (component instanceof NameCellComponent nameCell
					&& nameCell.getTextComponent() instanceof JTextComponent text)
				editor[0] = text;
			else if (component instanceof JTextComponent text)
				editor[0] = text;
		});
		return editor[0];
	}

	private void selectAndClear(Robot robot, int index, DocumentFrame[] documents, SpreadSheet[] sheets, int[][] cells) throws Exception {
		selectTask(robot, index, documents, sheets, cells);
		chord(robot, KeyEvent.VK_DELETE);
	}

	private static void chord(Robot robot, int key) {
		robot.keyPress(KeyEvent.VK_CONTROL); robot.keyPress(key);
		robot.keyRelease(key); robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private void selectTask(Robot robot, int index, DocumentFrame[] documents, SpreadSheet[] sheets, int[][] cells) throws Exception {
		Rectangle[] cell = new Rectangle[1];
		SwingUtilities.invokeAndWait(() -> {
			manager.activateDocumentWindow(documents[index]);
			java.awt.Window owner = SwingUtilities.getWindowAncestor(documents[index]);
			owner.setVisible(true);
			owner.toFront();
			owner.requestFocus();
			cell[0] = sheets[index].getCellRect(cells[index][0], cells[index][1], true);
		});
		java.awt.Window owner = SwingUtilities.getWindowAncestor(documents[index]);
		GuiAcceptanceSupport.await(() -> owner.isActive() && manager.getCurrentFrame() == documents[index],
			"requested document window did not become active before its physical task click");
		WindowAcceptanceAssertions.assertWithinUsableWorkArea((javax.swing.JFrame) owner,
			"document window " + documents[index].getTitle());
		Point origin = sheets[index].getLocationOnScreen();
		Point target = new Point(origin.x + cell[0].x + Math.max(2, cell[0].width / 2),
			origin.y + cell[0].y + Math.max(2, cell[0].height / 2));
		Rectangle ownerBounds = new Rectangle(owner.getLocationOnScreen(), owner.getSize());
		assertTrue(ownerBounds.contains(target), "physical task hit point must be inside its document window: point=" + target
			+ ", window=" + ownerBounds + ", document=" + documents[index].getTitle());
		robot.mouseMove(target.x, target.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> manager.getCurrentFrame() == documents[index], "physical task selection did not activate document " + index);
		GuiAcceptanceSupport.await(() -> sheets[index].getSelectedRow() == cells[index][0], "physical click did not select the intended task in document " + index);
		SwingUtilities.invokeAndWait(() -> {
			sheets[index].changeSelection(cells[index][0], cells[index][1], false, false);
			sheets[index].requestFocusInWindow();
		});
	}

	private static void assertSelectedTask(SpreadSheet sheet, int row, NormalTask expected) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(row, sheet.getSelectedRow(), "document must retain its own selected task row");
			assertSame(expected, ((SpreadSheetModel) sheet.getModel()).getNodeForDisplayRow(sheet.getSelectedRow()).getImpl(),
				"selected row must still resolve to its own task");
		});
	}

	private static int findTaskRow(SpreadSheet sheet, NormalTask task) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int row = 0; row < model.getRowCount(); row++)
			if (model.getNodeForDisplayRow(row) != null && model.getNodeForDisplayRow(row).getImpl() == task) return row;
		return -1;
	}

	private static int findNameColumn(SpreadSheet sheet) {
		for (int column = 0; column < sheet.getColumnCount(); column++) if (sheet.isNameFieldColumn(column)) return column;
		return -1;
	}

	private static Project project(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		project.setName(name);
		project.setFileName(name.replace(' ', '-') + ".mpo");
		return project;
	}

	private static NormalTask task(Project project, String name) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		return task;
	}
}
