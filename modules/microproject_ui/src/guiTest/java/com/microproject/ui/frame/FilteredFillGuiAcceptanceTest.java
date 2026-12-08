/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Robot;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.swing.AbstractButton;
import javax.swing.JMenu;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.FieldDictionary;
import com.microproject.field.Field;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.transform.filtering.ColumnValueFilter;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiPhysicalRouteAdapter;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

class FilteredFillGuiAcceptanceTest {
	private MainRibbonFrame window;
	private GraphicManager manager;
	private Runnable restoreFilter;
	private final boolean ribbonUi = Environment.isRibbonUI();
	private final boolean newLook = Environment.isNewLook();

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (restoreFilter != null) restoreFilter.run();
			if (manager != null) manager.cleanUp();
			if (window != null) window.dispose();
			Environment.setRibbonUI(ribbonUi);
			Environment.setNewLook(newLook);
		});
	}

	@Test
	void ribbonFillRightWritesAllSelectedFieldsBeforeOneUndoRestoresTheFilteredRows() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Filtered Fill", undo), undo);
		project.initialize(false, false);
		project.setName("Filtered Fill");
		NormalTask chosen = task(project, "Copied", "Visible", "Target note");
		NormalTask neighbor = task(project, "Neighbor", "Visible", "Neighbor note");
		NormalTask hidden = task(project, "Hidden", "Excluded", "Hidden note");
		List<Long> ids = List.of(chosen.getUniqueId(), neighbor.getUniqueId(), hidden.getUniqueId());
		DocumentFrame[] documents = new DocumentFrame[1];
		SpreadSheet[] sheets = new SpreadSheet[1];
		Runnable[] applyFilter = new Runnable[1];
		SwingUtilities.invokeAndWait(() -> {
			Environment.setRibbonUI(true);
			Environment.setNewLook(true);
			window = new MainRibbonFrame("microProject — Filtered Fill", null);
			manager = new GraphicManager(window);
			window.setGraphicManager(manager);
			manager.initView();
			documents[0] = manager.addProjectFrame(project);
			window.setSize(1400, 750);
			window.setLocation(12, 12);
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> documents[0].getActiveSpreadSheet() != null, "task sheet did not open");
		SwingUtilities.invokeAndWait(() -> {
			sheets[0] = documents[0].getActiveSpreadSheet();
			FieldDictionary dictionary = FieldDictionary.getInstance();
			Field filterField = Objects.requireNonNull(dictionary.getFieldFromId("Field.customText1"));
			sheets[0].setFieldArray(new ArrayList<>(List.of(dictionary.getFieldFromId("Field.id"),
				dictionary.getFieldFromId("Field.name"), filterField,
				dictionary.getFieldFromId("Field.customText2"))));
			var transformer = ((NodeCacheTransformer) sheets[0].getCache().getVisibleNodes().getTransformer())
				.getTransformer();
			var previousFilter = transformer.getHiddenFilter();
			restoreFilter = () -> transformer.setHiddenFilter(previousFilter);
			ColumnValueFilter filter = new ColumnValueFilter(filterField);
			filter.setAcceptedValues(List.of("Visible"), false, false);
			applyFilter[0] = () -> transformer.setHiddenFilter(filter);
			applyFilter[0].run();
		});
		SpreadSheet sheet = sheets[0];
		GuiAcceptanceSupport.await(() -> window.isShowing() && row(sheet, chosen) >= 0
				&& row(sheet, neighbor) >= 0 && row(sheet, hidden) < 0, "task sheet did not apply the real column filter");
		SwingUtilities.invokeAndWait(() -> {
			int row = row(sheet, chosen);
			int source = column(sheet, "Field.name");
			int last = column(sheet, "Field.customText2");
			assertEquals(source + 1, column(sheet, "Field.customText1"), "the first copied cell must control the filter");
			assertEquals(source + 2, last, "the second copied cell must follow the filter field");
			sheet.changeSelection(row, source, false, false);
			sheet.changeSelection(row, last, false, true);
			assertEquals(3, sheet.getSelectedColumnCount());
			sheet.requestFocusInWindow();
		});

		Robot robot = new GuiRobot();
		robot.setAutoDelay(40);
		AbstractButton fill = GuiPhysicalRouteAdapter.visibleButton(robot, window.getRibbonPanel(), "RibbonFill");
		AbstractButton arrow = (AbstractButton) fill.getClientProperty("MicroProject.ribbon.controlMenuButton");
		JPopupMenu popup = fill instanceof JMenu menu ? menu.getPopupMenu()
			: (JPopupMenu) fill.getClientProperty("MicroProject.ribbon.controlMenu");
		assertNotNull(popup);
		click(robot, arrow == null ? fill : arrow);
		GuiAcceptanceSupport.await(popup::isShowing, "physical Fill dropdown did not open");
		click(robot, button(popup, "RibbonFillRight"));
		GuiAcceptanceSupport.await(() -> "Copied".equals(chosen.getCustomText(0)) && row(sheet, chosen) < 0,
			"first copied field did not hide the selected task");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("Copied", chosen.getCustomText(1), "later field must reach the same task after the filter hides it");
			assertNeighbors(neighbor, hidden);
			assertEquals(ids, List.of(chosen.getUniqueId(), neighbor.getUniqueId(), hidden.getUniqueId()));
			restoreFilter.run();
		});
		GuiAcceptanceSupport.await(() -> row(sheet, chosen) >= 0 && row(sheet, hidden) >= 0,
			"clearing the filter did not display the selected and previously hidden tasks");
		SwingUtilities.invokeAndWait(() -> {
			int target = row(sheet, chosen);
			assertEquals("Copied", sheet.getValueAt(target, column(sheet, "Field.customText1")));
			assertEquals("Copied", sheet.getValueAt(target, column(sheet, "Field.customText2")));
			applyFilter[0].run();
			sheet.requestFocusInWindow();
		});
		GuiAcceptanceSupport.await(() -> row(sheet, chosen) < 0, "reapplying the filter must hide the selected task again");
		robot.keyPress(KeyEvent.VK_CONTROL);
		robot.keyPress(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_Z);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		GuiAcceptanceSupport.await(() -> row(sheet, chosen) >= 0, "one Undo did not restore the original filter projection");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals("Visible", chosen.getCustomText(0));
			assertEquals("Target note", chosen.getCustomText(1), "one Undo must restore both fill writes");
			assertNeighbors(neighbor, hidden);
		});
	}

	private static void assertNeighbors(NormalTask neighbor, NormalTask hidden) {
		assertEquals(List.of("Neighbor", "Visible", "Neighbor note"),
			List.of(neighbor.getName(), neighbor.getCustomText(0), neighbor.getCustomText(1)));
		assertEquals(List.of("Hidden", "Excluded", "Hidden note"),
			List.of(hidden.getName(), hidden.getCustomText(0), hidden.getCustomText(1)));
	}

	private static NormalTask task(Project project, String name, String filterValue, String note) {
		NormalTask task = project.createScriptedTask();
		task.setName(name);
		task.setCustomText(0, filterValue);
		task.setCustomText(1, note);
		return task;
	}

	private static int row(SpreadSheet sheet, NormalTask task) {
		for (int i = 0; i < sheet.getRowCount(); i++) {
			var node = sheet.getNodeAtViewRow(i);
			if (node != null && node.getImpl() == task) return i;
		}
		return -1;
	}

	private static int column(SpreadSheet sheet, String fieldId) {
		for (int i = 0; i < sheet.getColumnCount(); i++) {
			if (sheet.getColumnModel().getColumn(i).getIdentifier() instanceof Field field && fieldId.equals(field.getId())) return i;
		}
		throw new AssertionError("Missing column " + fieldId);
	}

	private static AbstractButton button(Component root, String command) {
		return UiComponentWalker.flatten(root).stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> button.isShowing() && command.equals(button.getActionCommand())).findFirst()
			.orElseThrow(() -> new AssertionError("Missing visible " + command));
	}

	private static void click(Robot robot, Component component) throws Exception {
		Point[] center = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			center[0] = component.getLocationOnScreen();
			center[0].translate(component.getWidth() / 2, component.getHeight() / 2);
		});
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		robot.waitForIdle();
	}
}
