/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.Window;
import java.util.LinkedHashSet;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.concurrent.Callable;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import javax.swing.table.TableCellRenderer;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.format.SheetTextFormat;
import com.microproject.model.format.SheetTextStyleCategory;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiJourney;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.spreadsheet.common.CommonSpreadSheetModel;
import com.microproject.undo.DataFactoryUndoController;

/** Physical Task Sheet Text Styles dialog journey for issue #1283. */
class SheetTextStylesGuiAcceptanceTest {
	@Test
	@GuiJourney(GuiJourney.InputMechanism.DIALOG)
	void taskSheetTextStylesMakesOnlyCriticalTaskNamesBold() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("sheet-text-styles-gui", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		pool.addProject(project);
		NormalTask critical = project.createScriptedTask();
		critical.setName("Critical task");
		critical.setDuration(10L * 8L * 60L * 60L * 1000L);
		NormalTask normal = project.createScriptedTask();
		normal.setName("Normal task");
		normal.setDuration(8L * 60L * 60L * 1000L);
		project.recalculate();
		assertTrue(critical.isCritical(), "the long task must be critical before the dialog journey");
		assertFalse(normal.isCritical(), "the short task must be non-critical before the dialog journey");

		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			Robot robot = window.robot();
			MainRibbonFrame frame = window.window();
			ResourceBundle menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
			AbstractButton viewTab = GuiAcceptanceSupport.findShowingButtonByText(frame,
				menu.getString("ViewRibbonTask.title"));
			WindowAcceptanceAssertions.clickComponent(robot, viewTab);
			awaitEdt(viewTab::isSelected, "the View ribbon tab did not become selected");

			AbstractButton taskSheet = RibbonGuiSupport.findVisibleOrExpand(robot, frame, "RibbonTaskSheet");
			RibbonGuiSupport.clickSplitPrimary(robot, taskSheet);
			awaitEdt(() -> "TaskSheet".equals(window.manager().getTopViewId()), "the Task Sheet view did not open");

			AbstractButton formatTab = GuiAcceptanceSupport.findShowingButtonByText(frame,
				menu.getString("TaskSheetFormat.contextualTitle"));
			WindowAcceptanceAssertions.clickComponent(robot, formatTab);
			awaitEdt(formatTab::isSelected, "the Task Sheet Format ribbon tab did not become selected");

			AbstractButton command = RibbonGuiSupport.findVisibleOrExpand(robot, frame, "RibbonTextStyles");
			assertNotNull(command, "Text Styles must be on the contextual Task Sheet Format tab");
			Set<Window> before = onEdt(() -> {
				Set<Window> showing = new LinkedHashSet<>();
				for (Window candidate : Window.getWindows())
					if (candidate.isShowing()) showing.add(candidate);
				return showing;
			});
			WindowAcceptanceAssertions.clickComponent(robot, command);
			awaitEdt(() -> {
				for (Window candidate : Window.getWindows())
					if (candidate instanceof Dialog dialog && dialog.isShowing() && !before.contains(dialog))
						return true;
				return false;
			}, "the physical Text Styles command did not open its dialog");
			Dialog dialog = onEdt(() -> {
				for (Window candidate : Window.getWindows())
					if (candidate instanceof SheetTextStylesDialog opened && opened.isShowing()) return opened;
				return null;
			});
			assertNotNull(dialog, "Text Styles must open the sheet Text Styles dialog");
			assertTrue(dialog instanceof SheetTextStylesDialog, "Text Styles opened the wrong dialog");

			JComboBox<?> categories = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JComboBox.class::isInstance).map(JComboBox.class::cast)
				.filter(combo -> "sheet-text-styles-category".equals(combo.getName()))
				.findFirst().orElse(null));
			assertNotNull(categories, "the dialog must expose its named category combo");
			onEdt(() -> {
				categories.setSelectedItem(SheetTextStyleCategory.CRITICAL_TASKS);
				return null;
			});
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(robot, "critical category selection");
			JCheckBox bold = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JCheckBox.class::isInstance).map(JCheckBox.class::cast)
				.filter(box -> Messages.getString("Field.fontBold").equals(box.getText()))
				.findFirst().orElse(null));
			assertNotNull(bold, "the dialog must expose the Bold checkbox");
			assertFalse(onEdt(bold::isSelected), "a fresh critical category must not start bold");
			WindowAcceptanceAssertions.clickComponent(robot, bold);
			awaitEdt(bold::isSelected, "the physical Bold click did not select Bold");
			JButton ok = onEdt(() -> UiComponentWalker.flatten(dialog).stream()
				.filter(JButton.class::isInstance).map(JButton.class::cast)
				.filter(button -> "sheet-text-styles-ok".equals(button.getName()))
				.findFirst().orElse(null));
			assertNotNull(ok, "the dialog must expose its named OK button");
			WindowAcceptanceAssertions.clickComponent(robot, ok);
			awaitEdt(() -> !dialog.isShowing(), "the Text Styles dialog did not accept Bold");

			SheetTextFormat criticalFormat = project.getSheetTextStyles().get(SheetTextStyleCategory.CRITICAL_TASKS);
			assertNotNull(criticalFormat, "OK must store a critical-task format");
			assertTrue(criticalFormat.bold(), "OK must store the physically selected Bold choice");
			SpreadSheet sheet = onEdt(() -> window.manager().getCurrentFrame().getActiveSpreadSheet());
			assertNotNull(sheet, "the Task Sheet view must expose its spreadsheet");
			assertTrue(renderedNameCell(sheet, critical).getFont().isBold(),
				"the rendered critical task name cell must use the bold category font");
			assertFalse(renderedNameCell(sheet, normal).getFont().isBold(),
				"a non-critical task name cell must keep the plain default font");
		}
	}

	private static void awaitEdt(Callable<Boolean> condition, String message) throws Exception {
		GuiAcceptanceSupport.await(() -> {
			try { return Boolean.TRUE.equals(onEdt(condition)); }
			catch (Exception failure) { throw new AssertionError(failure); }
		}, message);
	}

	private static <T> T onEdt(Callable<T> action) throws Exception {
		Object[] result = new Object[1];
		SwingUtilities.invokeAndWait(() -> {
			try { result[0] = action.call(); }
			catch (Exception failure) { throw new IllegalStateException(failure); }
		});
		@SuppressWarnings("unchecked")
		T value = (T) result[0];
		return value;
	}

	private static Component renderedNameCell(SpreadSheet sheet, NormalTask task) throws Exception {
		Component[] rendered = new Component[1];
		SwingUtilities.invokeAndWait(() -> {
			CommonSpreadSheetModel model = (CommonSpreadSheetModel) sheet.getModel();
			int row = -1;
			for (int index = 0; index < sheet.getRowCount(); index++) {
				if (model.getNode(index) != null && model.getNode(index).getNode().getImpl() == task) {
					row = index;
					break;
				}
			}
			if (row < 0)
				throw new AssertionError("Task is absent from the visible task sheet");
			int viewRow = sheet.convertRowIndexToView(row);
			int viewColumn = nameColumn(sheet);
			if (viewColumn < 0)
				throw new AssertionError("Task-name column is not visible in the task sheet");
			TableCellRenderer renderer = sheet.getCellRenderer(viewRow, viewColumn);
			rendered[0] = renderer.getTableCellRendererComponent(sheet, sheet.getValueAt(viewRow, viewColumn),
				false, false, viewRow, viewColumn);
		});
		return rendered[0];
	}

	private static int nameColumn(SpreadSheet sheet) {
		SpreadSheetModel model = (SpreadSheetModel) sheet.getModel();
		for (int column = 0; column < model.getColumnCount(); column++) {
			Field field = model.getFieldInColumn(column);
			if (field != null && field.isNameField())
				return sheet.convertColumnIndexToView(column);
		}
		throw new AssertionError("Task-name column is absent from the task sheet");
	}
}
