/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.List;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.util.ResourceBundle;

import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.ribbon.RibbonController;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.views.TaskFormView;
import com.microproject.undo.DataFactoryUndoController;

class TaskFormFormatGuiAcceptanceTest {
	@Test
	void physicalLowerFormFocusExposesItsFormatContext() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Task form Format proof", undo), undo);
		project.initialize(false, false);
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("Selected task");
		project.recalculate();
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var form = openTaskForm(window, project, first, undo);
			var history = onEdt(() -> List.copyOf(undo.getEditNames()));
			var frame = onEdt(window.manager()::getCurrentFrame);
			var sheet = onEdt(frame::getTopSpreadSheet);
			var menu = ResourceBundle.getBundle("com.microproject.ui.menu.menu");
			var field = onEdt(() -> UiComponentWalker.flatten(form).stream().filter(JTextField.class::isInstance)
				.map(JTextField.class::cast).filter(f -> "Field.name".equals(f.getName())).findFirst().orElseThrow());
			assertEquals(first.getName(), onEdt(field::getText));
			click(window.robot(), screenBounds(field));
			GuiAcceptanceSupport.await(() -> onEdt(() -> {
				var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
				return focus != null && SwingUtilities.isDescendingFrom(focus, form);
			}), "physical focus did not reach the lower form");
			assertEquals("TaskForm", onEdt(frame::getRibbonContextViewId),
				"the lower form, not the upper Gantt, must own the ribbon context");
			String formTitle = menu.getString("TaskFormFormat.contextualTitle");
			clickTab(window, "TaskFormFormatRibbonTask", formTitle);
			assertEquals("TaskForm", onEdt(frame::getRibbonContextViewId), "ribbon focus must retain the lower-pane context");
			assertTrue(onEdt(command(window, "RibbonTaskForm")::isSelected));
			assertFalse(onEdt(command(window, "RibbonTaskDetailsForm")::isSelected));
			assertNull(onEdt(() -> findField(form, "Field.deadline")), "basic form must not pretend to be the Details form");
			// A view selector is idempotent, not a toggle that closes its pane.
			clickCommand(window, "RibbonTaskForm");
			assertSame(form, onEdt(frame::getActiveBottomView));
			assertTrue(onEdt(command(window, "RibbonTaskForm")::isSelected));

			// Switch through the common View action with a real, still-uncommitted draft.
			click(window.robot(), screenBounds(field));
			window.robot().keyPress(KeyEvent.VK_CONTROL);
			window.robot().keyPress(KeyEvent.VK_A);
			window.robot().keyRelease(KeyEvent.VK_A);
			window.robot().keyRelease(KeyEvent.VK_CONTROL);
			window.robot().keyPress(KeyEvent.VK_X);
			window.robot().keyRelease(KeyEvent.VK_X);
			window.robot().waitForIdle();
			assertEquals("x", onEdt(field::getText));
			assertEquals("Selected task", onEdt(first::getName), "typing must not commit a form draft");
			clickCommand(window, "RibbonTaskDetailsForm");
			answerDiscard(window, false);
			assertSame(form, onEdt(frame::getActiveBottomView), "No must keep the current form open");
			assertEquals("x", onEdt(field::getText), "No must keep the draft intact");
			assertTrue(onEdt(command(window, "RibbonTaskForm")::isSelected));
			assertFalse(onEdt(command(window, "RibbonTaskDetailsForm")::isSelected));
			clickCommand(window, "RibbonTaskDetailsForm");
			answerDiscard(window, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() instanceof TaskFormView details
				&& details.isShowing() && "TaskDetailsForm".equals(details.getViewName())), "Yes must open the actual Details form");
			var details = onEdt(() -> (TaskFormView) frame.getActiveBottomView());
			assertNotNull(onEdt(() -> findField(details, "Field.deadline")), "Details form must expose a distinct scheduling field");
			assertEquals("Selected task", onEdt(() -> ((JTextField) findField(details, "Field.name")).getText()));
			assertEquals("TaskDetailsForm", onEdt(frame::getRibbonContextViewId));
			assertTrue(onEdt(command(window, "RibbonTaskDetailsForm")::isSelected));
			assertFalse(onEdt(command(window, "RibbonTaskForm")::isSelected));
			clickCommand(window, "RibbonTaskDetailsForm");
			assertSame(details, onEdt(frame::getActiveBottomView));
			clickCommand(window, "RibbonTaskForm");
			assertSame(form, onEdt(frame::getActiveBottomView));
			assertEquals("Selected task", onEdt(field::getText), "discarded draft must not reappear on returning");
			assertEquals(List.of(first.getUniqueId()), onEdt(() -> sheet.getSelectedNodes().stream()
				.map(node -> ((NormalTask) node.getImpl()).getUniqueId()).toList()));

			// The upper sheet regains context through actual mouse focus, without closing the form.
			Rectangle upper = onEdt(() -> {
				int row = sheet.taskNodeToViewRow(project.getTaskModel().search(first));
				Rectangle bounds = sheet.getCellRect(row, 1, true);
				var origin = sheet.getLocationOnScreen();
				bounds.translate(origin.x, origin.y);
				return bounds;
			});
			click(window.robot(), upper);
			GuiAcceptanceSupport.await(() -> onEdt(() -> "Gantt".equals(frame.getRibbonContextViewId())), "upper sheet must restore Gantt context");
			assertSame(form, onEdt(frame::getActiveBottomView));
			click(window.robot(), screenBounds(field));
			GuiAcceptanceSupport.await(() -> onEdt(() -> "TaskForm".equals(frame.getRibbonContextViewId())), "return to form must restore context");
			// Another project must not inherit the first project's logical lower-pane focus.
			var otherUndo = new DataFactoryUndoController();
			Project other = Project.createProject(ResourcePool.createRourcePool("Other form project", otherUndo), otherUndo);
			other.initialize(false, false);
			DocumentFrame second = onEdt(() -> window.manager().addProjectFrame(other));
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getCurrentFrame() == second
				&& second.getActiveTopView() != null), "second project did not activate");
			assertEquals("Gantt", onEdt(second::getRibbonContextViewId));
			assertNull(onEdt(second::getActiveBottomView));
			window.activate();
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().getCurrentFrame() == frame), "physical first-window activation did not restore its document");
			assertSame(form, onEdt(frame::getActiveBottomView));
			click(window.robot(), screenBounds(field));
			GuiAcceptanceSupport.await(() -> onEdt(() -> "TaskForm".equals(frame.getRibbonContextViewId())), "the first form must regain its own context");
			assertEquals("Gantt", onEdt(second::getRibbonContextViewId));
			clickTab(window, "ViewRibbonTask", menu.getString("ViewRibbonTask.title"));
			clickCommand(window, "RibbonDetails");
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == null
				&& "Gantt".equals(frame.getRibbonContextViewId())), "closing the form must retire its context");
			clickCommand(window, "RibbonDetails");
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == form && form.isShowing()), "Details must reopen the retained form");
			assertEquals("Selected task", onEdt(field::getText));
			click(window.robot(), screenBounds(field));
			GuiAcceptanceSupport.await(() -> onEdt(() -> "TaskForm".equals(frame.getRibbonContextViewId())), "reopened form must regain context");
			assertEquals(history, onEdt(() -> List.copyOf(undo.getEditNames())), "view changes must not create Undo edits");
			assertFalse(onEdt(project::isGroupDirty), "view-only switches and a discarded draft must not dirty the project");

		}
	}

	/** Declining the discard prompt keeps the form open, whichever route tried to close it. */
	@Test
	void refusingToDiscardKeepsTheFormOpenOnEveryClosingRoute() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Task form close proof", undo), undo);
		project.initialize(false, false);
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Selected task");
		project.recalculate();
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var form = openTaskForm(window, project, task, undo);
			var frame = onEdt(window.manager()::getCurrentFrame);
			var sheet = onEdt(frame::getTopSpreadSheet);
			String viewTab = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title");
			var field = (JTextField) onEdt(() -> findField(form, "Field.name"));
			assertEquals("Selected task", onEdt(field::getText));
			click(window.robot(), screenBounds(field));
			window.robot().keyPress(KeyEvent.VK_CONTROL);
			window.robot().keyPress(KeyEvent.VK_A);
			window.robot().keyRelease(KeyEvent.VK_A);
			window.robot().keyRelease(KeyEvent.VK_CONTROL);
			window.robot().keyPress(KeyEvent.VK_X);
			window.robot().keyRelease(KeyEvent.VK_X);
			window.robot().waitForIdle();
			assertEquals("x", onEdt(field::getText));
			clickTab(window, "ViewRibbonTask", viewTab);

			clickCommand(window, "RibbonDetails");
			answerDiscard(window, false);
			assertDraftStillOpen(window, frame, form, field, "Details button");

			var divider = onEdt(() -> ((javax.swing.plaf.basic.BasicSplitPaneUI) frame.getMainView().getUI()).getDivider());
			// In a short window (150%) the pane opens below its minimum height, and Swing moves the divider into
			// its allowed range on the first click. Settle it first, so both clicks of the double click hit it.
			click(window.robot(), screenBounds(divider));
			GuiAcceptanceSupport.awaitMultiClickIntervalElapsed(window.robot());
			GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), "divider settled");
			Rectangle line = screenBounds(divider);
			var target = new java.awt.Point(line.x + line.width / 3, line.y + line.height / 2);
			// The first click on anything lying over the divider would only dismiss it.
			var hit = onEdt(() -> {
				var layers = window.window().getLayeredPane();
				var point = new java.awt.Point(target);
				SwingUtilities.convertPointFromScreen(point, layers);
				return SwingUtilities.getDeepestComponentAt(layers, point.x, point.y);
			});
			assertSame(divider, hit, "the divider must be reachable at " + target + " in " + line);
			assertEquals(0, onEdt(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length),
				"no ribbon popup may be open over the divider");
			window.robot().mouseMove(target.x, target.y);
			for (int press = 0; press < 2; press++) {
				window.robot().mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
				window.robot().mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
			}
			answerDiscard(window, false);
			assertDraftStillOpen(window, frame, form, field, "divider double click");

			click(window.robot(), screenBounds(RibbonGuiSupport.openAndFindLowerView(window.robot(), window.window(), "RibbonTaskUsage")));
			answerDiscard(window, false);
			assertDraftStillOpen(window, frame, form, field, "another lower view");

			RibbonGuiSupport.clickSplitPrimary(window.robot(), command(window, "RibbonResources"));
			answerDiscard(window, false);
			assertDraftStillOpen(window, frame, form, field, "an upper view without tasks");
			assertSame(sheet, onEdt(frame::getTopSpreadSheet));

			assertEquals("Selected task", onEdt(task::getName));
			clickCommand(window, "RibbonDetails");
			answerDiscard(window, true);
			GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() == null && !form.isShowing()),
				"accepting the prompt must close the form");
			assertEquals("Selected task", onEdt(task::getName), "a discarded draft must not reach the task");
			assertFalse(onEdt(undo::canUndo));
		}
	}

	/** Selects the task with the mouse, then opens its Task Form from the View tab. */
	private static TaskFormView openTaskForm(GuiProjectWindow window, Project project, NormalTask task,
			DataFactoryUndoController undo) throws Exception {
		onEdt(() -> {
			window.window().setBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
			undo.discardAllEdits();
			project.setDirty(false);
			project.setGroupDirty(false);
			return null;
		});
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), "resized project window");
		var frame = onEdt(window.manager()::getCurrentFrame);
		var sheet = onEdt(frame::getTopSpreadSheet);
		// The first window of a run lays out its ribbon and the sheet in several steps. Click the visible part of
		// the cell once its place has stayed the same for a while; an earlier position can hit an empty row.
		var last = new Rectangle[1];
		var since = new long[1];
		GuiAcceptanceSupport.await(() -> {
			Rectangle now = onEdt(() -> visibleTaskCell(sheet, project, task));
			if (!now.equals(last[0])) {
				last[0] = now;
				since[0] = System.nanoTime();
			}
			return !now.isEmpty() && System.nanoTime() - since[0] > 500_000_000L;
		}, "the task cell did not settle");
		click(window.robot(), last[0]);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), "task cell click");
		String selection = onEdt(() -> "selected " + sheet.getSelectedNodes() + ", clicked " + last[0] + ", cell now "
			+ visibleTaskCell(sheet, project, task));
		assertEquals(List.of(task), onEdt(() -> sheet.getSelectedNodes().stream().map(node -> node.getImpl()).toList()), selection);
		clickTab(window, "ViewRibbonTask", ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("ViewRibbonTask.title"));
		click(window.robot(), screenBounds(RibbonGuiSupport.openAndFindLowerView(window.robot(), window.window(), "RibbonTaskForm")));
		GuiAcceptanceSupport.await(() -> onEdt(() -> frame.getActiveBottomView() instanceof TaskFormView form
			&& form.isShowing() && "TaskForm".equals(form.getViewName())), "Task Form did not open");
		return onEdt(() -> (TaskFormView) frame.getActiveBottomView());
	}

	private static Rectangle visibleTaskCell(com.microproject.ui.view.spreadsheet.SpreadSheet sheet, Project project,
			NormalTask task) {
		int row = sheet.taskNodeToViewRow(project.getTaskModel().search(task));
		Rectangle visible = row < 0 ? new Rectangle() : sheet.getCellRect(row, 1, true).intersection(sheet.getVisibleRect());
		if (visible.isEmpty()) return new Rectangle();
		var origin = sheet.getLocationOnScreen();
		visible.translate(origin.x, origin.y);
		return visible;
	}

	private static void assertDraftStillOpen(GuiProjectWindow window, DocumentFrame frame, TaskFormView form,
			JTextField field, String route) throws Exception {
		assertSame(form, onEdt(frame::getActiveBottomView), "No must keep the lower pane: " + route);
		assertTrue(onEdt(form::isShowing), "No must keep the form visible: " + route);
		assertEquals("x", onEdt(field::getText), "No must keep the draft: " + route);
		assertEquals("Gantt", onEdt(frame::getTopViewId), "No must keep the upper view: " + route);
		// Read the button in place: at narrow widths, looking for it with the mouse opens its collapsed group.
		assertTrue(onEdt(() -> ((AbstractButton) RibbonGuiSupport.findCommand(window.window(), "RibbonDetails")).isSelected()),
			"Details must still show the pane as open: " + route);
	}

	private static java.awt.Component findField(TaskFormView form, String name) {
		return UiComponentWalker.flatten(form).stream().filter(c -> name.equals(c.getName())).findFirst().orElse(null);
	}

	private static AbstractButton command(GuiProjectWindow window, String id) throws Exception {
		return RibbonGuiSupport.findVisibleOrExpand(window.robot(), window.window(), id);
	}

	private static void clickCommand(GuiProjectWindow window, String id) throws Exception {
		click(window.robot(), screenBounds(command(window, id)));
	}

	private static void answerDiscard(GuiProjectWindow window, boolean yes) throws Exception {
		String title = ResourceBundle.getBundle("com.microproject.ui.menu.menu").getString("TaskForm.discardChanges.title");
		GuiAcceptanceSupport.await(() -> onEdt(() -> discardDialog(title) != null), "form switch must prompt for the existing draft");
		JDialog dialog = onEdt(() -> discardDialog(title));
		var answer = GuiAcceptanceSupport.findShowingButtonByText(dialog,
			UIManager.getString(yes ? "OptionPane.yesButtonText" : "OptionPane.noButtonText"));
		click(window.robot(), screenBounds(answer));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !dialog.isShowing()), "draft prompt did not close");
		window.robot().waitForIdle();
	}

	private static JDialog discardDialog(String title) {
		for (Window window : Window.getWindows()) {
			if (window instanceof JDialog dialog && dialog.isShowing() && title.equals(dialog.getTitle())) return dialog;
		}
		return null;
	}

	private static void clickTab(GuiProjectWindow window, String id, String title) throws Exception {
		var host = window.window().getRibbonPanel();
		var ribbon = (RibbonController) host.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
		AbstractButton direct = onEdt(() -> UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(b -> id.equals(b.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY)) && b.isShowing())
			.findFirst().orElse(null));
		if (direct != null) {
			assertEquals(title, onEdt(direct::getText));
			click(window.robot(), screenBounds(direct));
		} else {
			AbstractButton overflow = onEdt(() -> UiComponentWalker.flatten(host).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(b -> Boolean.TRUE.equals(b.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_PROPERTY)) && b.isShowing())
				.findFirst().orElseThrow(() -> new AssertionError("No visible or overflow tab: " + id)));
			click(window.robot(), screenBounds(overflow));
			GuiAcceptanceSupport.await(() -> onEdt(() -> overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY)
				instanceof JPopupMenu popup && popup.isShowing()), "tab overflow did not open");
			JPopupMenu popup = onEdt(() -> (JPopupMenu) overflow.getClientProperty(ModernRibbonPanel.TAB_OVERFLOW_POPUP_PROPERTY));
			var item = GuiAcceptanceSupport.findShowingButtonByText(popup, title);
			assertEquals(id, onEdt(() -> item.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY)));
			click(window.robot(), screenBounds(item));
		}
		GuiAcceptanceSupport.await(() -> onEdt(() -> id.equals(ribbon.getSelectedTabId())), "tab not selected: " + id);
	}
}
