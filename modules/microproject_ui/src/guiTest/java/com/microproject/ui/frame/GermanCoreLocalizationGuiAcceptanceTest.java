/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.border.TitledBorder;

import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.dialog.FindDialog;
import com.microproject.ui.dialog.PageSetupDialog;
import com.microproject.ui.dialog.calendar.ChangeWorkingTimeDialogBox;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.GuiRunRecorder;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.ui.view.spreadsheet.SpreadSheet;
import com.microproject.ui.view.spreadsheet.SpreadSheetModel;
import com.microproject.ui.view.views.ResourceView;
import com.microproject.undo.DataFactoryUndoController;

/** #3737: inspect actual German labels through real project window routes. */
class GermanCoreLocalizationGuiAcceptanceTest {
	@Test
	void germanCoreViewsAndDialogsDisplayTranslatedLabels() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless(), "Desktop required");
		requireGermanLaneStartup();
		Locale previous = Locale.getDefault(), format = Locale.getDefault(Locale.Category.FORMAT),
			display = Locale.getDefault(Locale.Category.DISPLAY);
		try {
			Locale.setDefault(Locale.GERMANY);
			Messages.reset();
			var undo = new DataFactoryUndoController();
			Project project = Project.createProject(ResourcePool.createRourcePool("German core localization", undo), undo);
			project.initialize(false, false);
			project.setNewTasksManual(false);
			project.createScriptedTask().setName("Vorgang A");
			project.recalculate();
			undo.clear();
			try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
				assertEquals(Locale.GERMANY, Locale.getDefault());
				var screen = app.window().getGraphicsConfiguration().getBounds();
				SwingUtilities.invokeAndWait(() -> app.window().setBounds(screen.x, screen.y,
					Math.min(1600, screen.width), Math.min(900, screen.height)));
				app.activate();
				DocumentFrame frame = app.manager().getCurrentFrame();
				verify(frame.statusBar, app.window(), "status", "Neue Vorgänge: Automatisch geplant",
					"Zoom:", "Ausgewählte Vorgänge:", "Bereit");

				SpreadSheet task = SwingUiDispatcher.callAndWait(frame::getActiveSpreadSheet);
				int mode = column(task, "Field.manuallyScheduled");
				assertEquals("Vorgangsmodus", task.getColumnName(mode));
				assertEquals("Automatisch geplant", SwingUiDispatcher.callAndWait(() -> {
					task.scrollRectToVisible(task.getCellRect(0, mode, true));
					return ((JLabel) task.prepareRenderer(task.getCellRenderer(0, mode), 0, mode)).getText();
				}));
				verify(task.getTableHeader(), app.window(), "task-mode", "Vorgangsmodus");
				click(app, cell(task, 0, mode));
				press(app, KeyEvent.VK_CONTROL, KeyEvent.VK_F);
				FindDialog find = awaitWindow(FindDialog.class);
				verify(find, find, "find", "Suchrichtung:", "Nach unten", "Groß-/Kleinschreibung beachten", "Weitersuchen");
				press(app, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> !find.isShowing(), "Find dialog did not close");

				tab(app, "ProjectRibbonTask.title");
				click(app, RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonChangeWorkingTime"));
				ChangeWorkingTimeDialogBox calendar = awaitWindow(ChangeWorkingTimeDialogBox.class);
				verify(calendar, calendar, "working-time", "Kalender", "Arbeitswochen", "Ausnahmen");
				press(app, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> !calendar.isShowing(), "Working Time dialog did not close");

				tab(app, "TaskRibbonTask.title");
				RibbonGuiSupport.clickSplitPrimary(app.robot(), RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonTaskInspector"));
				GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(frame::taskInspectorVisible), "Task Inspector did not open for the selected task");
				verify(frame.getTaskInspectorPanel(), app.window(), "inspector", "Start und Ende des Vorgangs", "Vorgangsmodus");
				RibbonGuiSupport.clickSplitPrimary(app.robot(), RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonTaskInspector"));
				GuiAcceptanceSupport.await(() -> !frame.taskInspectorVisible(), "Task Inspector did not close");

				tab(app, "ViewRibbonTask.title");
				RibbonGuiSupport.clickSplitPrimary(app.robot(), RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), "RibbonResources"));
				GuiAcceptanceSupport.await(() -> frame.getActiveTopView() instanceof ResourceView, "Resource sheet did not open");
				SpreadSheet resources = ((ResourceView) frame.getActiveTopView()).getSpreadSheet();
				int overtime = column(resources, "Field.overtimeRate");
				assertEquals("Überstundensatz", resources.getColumnName(overtime));
				SwingUtilities.invokeAndWait(() -> resources.scrollRectToVisible(resources.getCellRect(0, overtime, true)));
				verify(resources.getTableHeader(), app.window(), "resource-sheet", "Überstundensatz");

				tab(app, "FileRibbonTask.title");
				click(app, namedButton(app, "officeBackstageNav-print"));
				AbstractButton setup = namedButton(app, "officeBackstagePrintPageSetup");
				GuiAcceptanceSupport.await(setup::isEnabled, "Page Setup link not enabled");
				click(app, setup);
				PageSetupDialog page = awaitWindow(PageSetupDialog.class);
				verify(page, page, "page-setup", "Seitenränder", "Ausrichtung", "Papier");
				assertEquals("Seite einrichten", page.getTitle());
				press(app, KeyEvent.VK_ESCAPE);
				GuiAcceptanceSupport.await(() -> !page.isShowing(), "Page Setup did not close");
			}
		} finally {
			Locale.setDefault(previous);
			Locale.setDefault(Locale.Category.FORMAT, format);
			Locale.setDefault(Locale.Category.DISPLAY, display);
			Messages.reset();
		}
	}

	/** The fixed release lane must start in German, not silently switch an English/Japanese worker. */
	static boolean requireGermanLaneStartup() {
		if (!Boolean.getBoolean("microproject.gui.germanLane")) return false;
		String language = System.getProperty("user.language"), country = System.getProperty("user.country");
		Locale current = Locale.getDefault(), display = Locale.getDefault(Locale.Category.DISPLAY),
			format = Locale.getDefault(Locale.Category.FORMAT);
		assertEquals("de", language);
		assertEquals("DE", country);
		assertEquals(Locale.GERMANY, current);
		assertEquals(Locale.GERMANY, display);
		assertEquals(Locale.GERMANY, format);
		System.out.printf("[GUI_REQUIRED_GERMAN_LOCALE] language=%s country=%s default=%s display=%s format=%s%n",
			language, country, current.toLanguageTag(), display.toLanguageTag(), format.toLanguageTag());
		return true;
	}

	private static int column(SpreadSheet sheet, String id) {
		return SwingUiDispatcher.callAndWait(() -> {
			var model = (SpreadSheetModel) sheet.getModel();
			for (int c = 0; c < sheet.getColumnCount(); c++) {
				var field = model.getFieldInViewColumn(c);
				if (field != null && id.equals(field.getId())) return c;
			}
			throw new AssertionError("Default visible sheet is missing " + id);
		});
	}

	private static <T extends Window> T awaitWindow(Class<T> type) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<T>();
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
			result.set(Arrays.stream(Window.getWindows()).filter(type::isInstance).map(type::cast)
				.filter(Window::isShowing).findFirst().orElse(null));
			return result.get() != null;
		}), type.getSimpleName() + " did not become visible");
		return result.get();
	}

	private static void tab(GuiProjectWindow app, String key) throws Exception {
		String caption = ResourceBundle.getBundle("com.microproject.ui.menu.menu", Locale.GERMANY).getString(key);
		var tab = GuiAcceptanceSupport.findShowingButtonByText(app.window(), caption);
		assertNotNull(tab, key);
		click(app, tab);
	}

	private static AbstractButton namedButton(GuiProjectWindow app, String name) throws Exception {
		var result = new java.util.concurrent.atomic.AtomicReference<AbstractButton>();
		GuiAcceptanceSupport.await(() -> SwingUiDispatcher.callAndWait(() -> {
			result.set(UiComponentWalker.flatten(app.window()).stream().filter(AbstractButton.class::isInstance)
				.map(AbstractButton.class::cast).filter(b -> name.equals(b.getName()) && b.isShowing())
				.findFirst().orElse(null));
			return result.get() != null;
		}), "Visible button " + name);
		return result.get();
	}

	private static void verify(Component area, Window window, String identifier, String... expected) throws Exception {
		String text = SwingUiDispatcher.callAndWait(() -> {
			var labels = new ArrayList<String>();
			for (var c : UiComponentWalker.flatten(area)) {
				if (!c.isShowing() || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
				if (c instanceof JLabel l) labels.add(l.getText());
				if (c instanceof AbstractButton b) labels.add(b.getText());
				if (c instanceof JComboBox<?> combo) labels.add(String.valueOf(combo.getSelectedItem()));
				if (c instanceof JTabbedPane tabs)
					for (int i = 0; i < tabs.getTabCount(); i++) labels.add(tabs.getTitleAt(i));
				if (c instanceof javax.swing.JComponent jc && jc.getBorder() instanceof TitledBorder border)
					labels.add(border.getTitle());
				if (c instanceof javax.swing.table.JTableHeader header)
					for (int i = 0; i < header.getColumnModel().getColumnCount(); i++) {
						if (!header.getVisibleRect().intersects(header.getHeaderRect(i))) continue;
						var column = header.getColumnModel().getColumn(i);
						var renderer = column.getHeaderRenderer() == null ? header.getDefaultRenderer() : column.getHeaderRenderer();
						var rendered = renderer.getTableCellRendererComponent(header.getTable(),
							column.getHeaderValue(), false, false, -1, i);
						for (var child : UiComponentWalker.flatten(rendered))
							if (child instanceof JLabel l) labels.add(l.getText());
					}
			}
			return String.join(" | ", labels.stream().filter(java.util.Objects::nonNull).toList());
		});
		for (String value : expected) assertTrue(text.contains(value), identifier + ": missing " + value + " in " + text);
		DialogScreenshotArtifacts.captureScreen(SwingUiDispatcher.callAndWait(window::getBounds), "issue3737-" + identifier);
		GuiRunRecorder.step("german-core-localization", java.util.Map.of("view", identifier, "rendered", text));
	}

	private static Rectangle cell(SpreadSheet sheet, int row, int col) {
		return SwingUiDispatcher.callAndWait(() -> {
			Rectangle r = sheet.getCellRect(row, col, true);
			sheet.scrollRectToVisible(r);
			var p = sheet.getLocationOnScreen();
			r.translate(p.x, p.y);
			return r;
		});
	}

	private static void click(GuiProjectWindow app, AbstractButton button) throws Exception {
		click(app, SwingUiDispatcher.callAndWait(() -> {
			var p = button.getLocationOnScreen();
			return new Rectangle(p.x, p.y, button.getWidth(), button.getHeight());
		}));
	}

	private static void click(GuiProjectWindow app, Rectangle r) {
		app.robot().mouseMove(r.x + r.width / 2, r.y + r.height / 2);
		app.robot().mousePress(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		app.robot().waitForIdle();
	}

	private static void press(GuiProjectWindow app, int... keys) {
		for (int k : keys) app.robot().keyPress(k);
		for (int i = keys.length - 1; i >= 0; i--) app.robot().keyRelease(keys[i]);
		app.robot().waitForIdle();
	}
}
