/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.dialog.CalendarViewDialogBox;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiServices;

/** Calendar gridlines are remembered in the local workspace, never in the portable archive. */
class CalendarGridlinesWorkspaceGuiAcceptanceTest {
	@Test
	void physicalCalendarFormatAndSaveAsRestoreHiddenGridlinesOnlyForThisWorkspace(@TempDir Path temp)
			throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Project project = newProject();
		Path target = temp.resolve("gridlines.mpo");
		try (GuiProjectWindow app = GuiProjectWindow.open(project)) {
			DocumentFrame original = onEdt(app.manager()::getCurrentFrame);
			onEdt(() -> {
				ChartStyleCommands.applySheetGridVisibility(original.getGanttView(), true);
				ChartStyleCommands.applySheetGridVisibility(original.getTaskUsageDetailView(), false);
				return null;
			});
			CalendarViewDialogBox calendar = showCalendar(app);
			assertTrue(onEdt(calendar::isGridlinesVisible));
			onEdt(() -> {
				calendar.getSettings().setRowHeight(187);
				calendar.settingsChanged();
				return null;
			});
			hideGridlines(app, calendar);
			assertSheetsUnchanged(original);

			// Use the real Ribbon Save As command; inject only the selected destination.
			UiServices.setFileChooserProvider((save, selected, owner) -> save ? target.toString() : null);
			chooseTab(app, "FileRibbonTask.title");
			click(app.robot(), screenBounds(awaitNamed(app, "officeBackstageNav-saveAs")));
			click(app.robot(), screenBounds(awaitNamed(app, "officeBackstageCommand-RibbonSaveProjectAs")));
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(target) && onEdt(() ->
				!project.isDirty() && !app.manager().getJobQueue().hasExecutingJobs()), "native Save As did not finish");

			byte[] archive = Files.readAllBytes(target);
			close(app, project);
			DocumentFrame reopened = open(app, target);
			assertNotSame(project, reopened.getProject(), "reopen must load a fresh document");
			CalendarViewDialogBox restored = showCalendar(app);
			assertFalse(onEdt(restored::isGridlinesVisible), "saved local workspace must restore hidden Calendar gridlines");
			assertEquals(187, onEdt(restored::getRowHeight), "existing Calendar row height must still restore");
			assertSheetsUnchanged(reopened);
			close(app, reopened.getProject());
			assertArrayEquals(archive, Files.readAllBytes(target), "open and close must not rewrite the MPO");

			// Same archive bytes at a new path do not come with the original per-user layout.
			Path copied = Files.copy(target, temp.resolve("portable-copy.mpo"));
			DocumentFrame portable = open(app, copied);
			assertTrue(onEdt(showCalendar(app)::isGridlinesVisible), "gridlines must not be transported in the archive");
			close(app, portable.getProject());
			assertArrayEquals(archive, Files.readAllBytes(copied));
		}
	}

	@Test
	void legacyArchiveWithoutLocalGridlinesStateKeepsVisibleDefaultAndArchiveBytes(@TempDir Path temp)
			throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Path root = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		Path source = root.resolve("modules/microproject_exchange/src/test/resources/com/microproject/exchange/legacy/"
			+ "ccpm-sample-english-before-2090.mpo");
		Path archive = Files.copy(source, temp.resolve("legacy.mpo"));
		byte[] original = Files.readAllBytes(archive);
		try (GuiProjectWindow app = GuiProjectWindow.open(newProject())) {
			DocumentFrame old = open(app, archive, true);
			assertTrue(onEdt(showCalendar(app, old)::isGridlinesVisible), "old MPO without local settings defaults to visible");
			close(app, old.getProject());
		}
		assertArrayEquals(original, Files.readAllBytes(archive));
	}

	private static CalendarViewDialogBox showCalendar(GuiProjectWindow app) throws Exception {
		return showCalendar(app, onEdt(app.manager()::getCurrentFrame));
	}

	private static CalendarViewDialogBox showCalendar(GuiProjectWindow app, DocumentFrame owner) throws Exception {
		// MPO masters can open in a secondary frame. Click that document's ribbon, not the fixture's first frame.
		GuiAcceptanceSupport.await(() -> onEdt(() -> SwingUtilities.getWindowAncestor(owner) instanceof MainRibbonFrame),
			"Calendar document has no desktop owner");
		MainRibbonFrame window = onEdt(() -> (MainRibbonFrame) SwingUtilities.getWindowAncestor(owner));
		GraphicManager manager = owner.getGraphicManager();
		chooseTab(app.robot(), window, "ViewRibbonTask.title");
		click(app.robot(), screenBounds(RibbonGuiSupport.findVisibleOrExpand(app.robot(), window, "RibbonCalendarView")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getCurrentFrame() == owner
			&& manager.getActiveCalendarDialog() != null), "Calendar view did not open for the owning document");
		return onEdt(manager::getActiveCalendarDialog);
	}

	private static void hideGridlines(GuiProjectWindow app, CalendarViewDialogBox calendar) throws Exception {
		chooseTab(app, "CalendarFormat.contextualTitle");
		clickCommand(app, "RibbonSheetGridlines");
		GuiAcceptanceSupport.await(() -> onEdt(() -> gridDialog() != null), "Calendar gridlines dialog did not open");
		JDialog dialog = onEdt(CalendarGridlinesWorkspaceGuiAcceptanceTest::gridDialog);
		JCheckBox box = onEdt(() -> checkBox(dialog));
		assertTrue(onEdt(box::isSelected), "Calendar flag should be checked before toggling");
		click(app.robot(), screenBounds(box));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !box.isSelected()), "physical Calendar switch did not uncheck");
		var ok = GuiAcceptanceSupport.findShowingButtonByText(dialog, UIManager.getString("OptionPane.okButtonText"));
		click(app.robot(), screenBounds(ok));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing() && !calendar.isGridlinesVisible()),
			"Calendar gridlines must be hidden after confirming the dialog");
	}

	private static void assertSheetsUnchanged(DocumentFrame frame) throws Exception {
		assertTrue(onEdt(() -> frame.getGanttView().getSpreadSheet().isGridVisible()), "Gantt gridlines are independent");
		assertFalse(onEdt(() -> frame.getTaskUsageDetailView().getSpreadSheet().isGridVisible()),
			"Task Usage gridlines are independent");
	}

	private static void chooseTab(GuiProjectWindow app, String resourceKey) throws Exception {
		chooseTab(app.robot(), app.window(), resourceKey);
	}

	private static void chooseTab(Robot robot, MainRibbonFrame window, String resourceKey) throws Exception {
		var menu = MenuDefinitionSupport.menuBundle(Locale.getDefault());
		var tab = GuiAcceptanceSupport.findShowingButtonByText(window, menu.getString(resourceKey));
		click(robot, screenBounds(tab));
		if (!"FileRibbonTask.title".equals(resourceKey))
			GuiAcceptanceSupport.await(() -> onEdt(tab::isSelected), "ribbon tab not selected: " + resourceKey);
	}

	/** Real pointer input; each caller waits for the resulting UI state, not global AWT idleness. */
	private static void click(Robot robot, Rectangle bounds) throws Exception {
		robot.mouseMove(bounds.x + bounds.width / 2, bounds.y + bounds.height / 2);
		GuiAcceptanceSupport.await(() -> bounds.contains(MouseInfo.getPointerInfo().getLocation()),
			"the physical pointer did not reach the requested Calendar or Backstage control");
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static void clickCommand(GuiProjectWindow app, String id) throws Exception {
		click(app.robot(), screenBounds(RibbonGuiSupport.findVisibleOrExpand(app.robot(), app.window(), id)));
	}

	private static AbstractButton awaitNamed(GuiProjectWindow app, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(app, name) != null), "Backstage command not shown: " + name);
		return onEdt(() -> named(app, name));
	}

	private static AbstractButton named(GuiProjectWindow app, String name) {
		return UiComponentWalker.flatten(app.window()).stream().filter(AbstractButton.class::isInstance)
			.map(AbstractButton.class::cast).filter(b -> b.isShowing() && b.isEnabled() && name.equals(b.getName()))
			.findFirst().orElse(null);
	}

	private static JDialog gridDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof JDialog dialog && dialog.isShowing() && checkBox(dialog) != null)
				return dialog;
		return null;
	}

	private static JCheckBox checkBox(JDialog dialog) {
		return UiComponentWalker.flatten(dialog).stream().filter(JCheckBox.class::isInstance)
			.map(JCheckBox.class::cast).filter(JCheckBox::isShowing).findFirst().orElse(null);
	}

	private static DocumentFrame open(GuiProjectWindow app, Path target) throws Exception {
		return open(app, target, false);
	}

	private static DocumentFrame open(GuiProjectWindow app, Path target, boolean historical) throws Exception {
		GraphicManager manager = app.manager();
		onEdt(() -> { manager.openLocalProjectsSequentially(new String[] { target.toString() }); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> {
			// Only acknowledge this exact historical schedule warning. Other dialogs
			// (including import or save failures) must still fail this journey.
			if (historical) {
				String warning = com.microproject.i18n.Messages.getString("HistoricalFlat.protectedSchedule");
				for (Window window : Window.getWindows()) {
					if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
					for (var part : UiComponentWalker.flatten(dialog)) {
						if (part instanceof javax.swing.JOptionPane pane && warning.equals(pane.getMessage())) {
							dialog.getRootPane().getDefaultButton().doClick();
							return false;
						}
					}
				}
			}
			DocumentFrame frame = manager.findFrameForProjectFile(target.toString());
			return frame != null && frame == manager.getCurrentFrame() && !manager.getJobQueue().hasExecutingJobs();
		}), "native file did not reopen: " + target.getFileName());
		return onEdt(() -> manager.findFrameForProjectFile(target.toString()));
	}

	private static void close(GuiProjectWindow app, Project project) throws Exception {
		GraphicManager manager = app.manager();
		onEdt(() -> { manager.closeProject(project); return null; });
		GuiAcceptanceSupport.await(() -> onEdt(() -> manager.getFrameForProject(project) == null
			&& !manager.getJobQueue().hasExecutingJobs()), "native file did not close");
	}

	private static Project newProject() {
		var undo = new DataFactoryUndoController();
		var project = Project.createProject(ResourcePool.createRourcePool("calendar-workspace", undo), undo);
		project.initialize(false, false);
		project.setName("Calendar workspace");
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}

	@Test
	void protectedScheduleTaskSheetEditAndSaveAs(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "a desktop is required");
		Path root = Path.of(System.getProperty("microproject.project.dir", ".")).toAbsolutePath();
		Path source = root.resolve("modules/microproject_exchange/src/test/resources/com/microproject/exchange/legacy/"
			+ "ccpm-sample-english-before-2090.mpo");
		byte[] original = Files.readAllBytes(source);
		Path archive = Files.copy(source, temp.resolve("legacy-input.mpo"));
		Path copy = temp.resolve("historical-copy.mpo");
		try (GuiProjectWindow app = GuiProjectWindow.open(newProject())) {
			DocumentFrame old = open(app, archive, true);
			var project = old.getProject();
			var task = (com.microproject.model.task.NormalTask) onEdt(() -> project.findByUniqueId(21L));
			var sheet = onEdt(old::getActiveSpreadSheet);
			GuiAcceptanceSupport.await(() -> onEdt(sheet::isShowing), "the historical task sheet did not become visible");
			int row = onEdt(() -> sheet.taskNodeToViewRow(project.getTaskModel().search(task)));
			assertTrue(row >= 0, "task 21 was not shown");
			int name = onEdt(() -> sheet.convertColumnIndexToView(
				((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel()).getModelColumnForField(
					com.microproject.configuration.Configuration.getFieldFromId("Field.name"))));
			int duration = onEdt(() -> sheet.convertColumnIndexToView(
				((com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel()).getModelColumnForField(
					com.microproject.configuration.Configuration.getFieldFromId("Field.duration"))));
			assertTrue(name > 0 && duration > 0, "expected visible Name and Duration columns");
			click(app.robot(), cellOnScreen(sheet, row, duration));
			onEdt(() -> {
				assertFalse(sheet.isCellEditable(row, duration), "recorded duration must be protected");
				assertFalse(sheet.editCellAt(row, duration, null));
				return null;
			});
			app.robot().waitForIdle();
			click(app.robot(), cellOnScreen(sheet, row, name));
			app.robot().waitForIdle();
			GuiAcceptanceSupport.await(() -> onEdt(() -> sheet.isFocusOwner() && sheet.isCellSelected(row, name)),
				"physical selection missed the Name column");
			app.robot().keyPress(java.awt.event.KeyEvent.VK_F2);
			app.robot().keyRelease(java.awt.event.KeyEvent.VK_F2);
			GuiAcceptanceSupport.await(() -> onEdt(sheet::isEditing), "F2 did not open the name editor");
			onEdt(() -> {
				var nameEditor = (com.microproject.ui.view.spreadsheet.renderer.NameCellComponent) sheet.getEditorComponent();
				((javax.swing.text.JTextComponent) nameEditor.getTextComponent()).setText("QA historical task");
				assertTrue(sheet.getCellEditor().stopCellEditing(), "historical name edit was rejected");
				assertEquals("QA historical task", task.getName());
				task.setNotes("QA retained note");
				var added = project.createScriptedTask();
				added.setName("QA new task");
				added.setDuration(7_200_000L);
				project.recalculate();
				return null;
			});
			verifyHistoricalEdit(project);
			MainRibbonFrame window = onEdt(() -> (MainRibbonFrame) SwingUtilities.getWindowAncestor(old));
			UiServices.setFileChooserProvider((save, selected, owner) -> save ? copy.toString() : null);
			chooseTab(app.robot(), window, "FileRibbonTask.title");
			for (String id : java.util.List.of("officeBackstageNav-saveAs", "officeBackstageCommand-RibbonSaveProjectAs")) {
				java.util.function.Supplier<AbstractButton> button = () -> UiComponentWalker.flatten(window).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(b -> b.isShowing() && b.isEnabled() && id.equals(b.getName())).findFirst().orElse(null);
				GuiAcceptanceSupport.await(() -> onEdt(button::get) != null, "Save As command did not appear: " + id);
				click(app.robot(), screenBounds(onEdt(button::get)));
			}
			GuiAcceptanceSupport.await(() -> Files.isRegularFile(copy) && onEdt(() ->
				!project.isDirty() && !old.getGraphicManager().getJobQueue().hasExecutingJobs()), "Save As did not complete");
			byte[] saved = Files.readAllBytes(copy);
			close(app, project);
			GuiAcceptanceSupport.await(() -> onEdt(() -> !ProjectFactory.getInstance().hasPendingClose(project)), "close did not complete");
			DocumentFrame reopened = open(app, copy, true);
			assertNotSame(project, reopened.getProject());
			verifyHistoricalEdit(reopened.getProject());
			close(app, reopened.getProject());
			assertArrayEquals(saved, Files.readAllBytes(copy));
		}
		assertArrayEquals(original, Files.readAllBytes(archive));
		assertArrayEquals(original, Files.readAllBytes(source));
	}

	private static Rectangle cellOnScreen(javax.swing.JTable table, int row, int col) throws Exception {
		return onEdt(() -> {
			Window owner = SwingUtilities.getWindowAncestor(table);
			owner.toFront();
			owner.requestFocus();
			table.requestFocusInWindow();
			table.changeSelection(row, col, false, false);
			var cell = table.getCellRect(row, col, true);
			table.scrollRectToVisible(cell);
			cell = cell.intersection(table.getVisibleRect());
			assertTrue(cell.width > 4 && cell.height > 4, "cell was not sufficiently visible");
			var origin = table.getLocationOnScreen();
			cell.translate(origin.x, origin.y);
			return cell;
		});
	}

	private static void verifyHistoricalEdit(Project project) throws Exception {
		onEdt(() -> {
			var task = (com.microproject.model.task.NormalTask) project.findByUniqueId(21L);
			assertEquals("QA historical task", task.getName());
			assertEquals("QA retained note", task.getNotes());
			assertEquals(24L * 3_600_000L, task.getDurationMillis());
			var row = (com.microproject.model.assignment.Assignment) task.getAssignments().getFirst();
			assertEquals(33L * 3_600_000L, row.getWork(null));
			assertEquals(33L * 3_600_000L, row.getActualWork(null));
			assertEquals(0L, row.getRemainingWork());
			assertTrue(project.getTaskList().stream().anyMatch(t -> "QA new task".equals(t.getName()) && t.getDurationMillis() == 7_200_000L));
			return null;
		});
	}
}
