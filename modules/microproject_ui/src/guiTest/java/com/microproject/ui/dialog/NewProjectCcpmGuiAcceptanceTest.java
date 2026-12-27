/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static com.microproject.ui.testsupport.GuiAcceptanceSupport.await;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.schedule.ccpm.CriticalChainBufferHistory;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.RibbonGuiSupport;
import com.microproject.ui.view.views.CriticalChainGraphPanel;
import com.microproject.ui.view.views.DockableProjectToolView;
import com.microproject.undo.DataFactoryUndoController;

class NewProjectCcpmGuiAcceptanceTest {
	@Test
	void blankFileNewCannotCreateAppliedCcpmPlanAndNetworkKeepsGuidance() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Project other = anchorProject();
		try (GuiProjectWindow app = GuiProjectWindow.open(other)) {
			Opened opened = createNew(app, other);
			Project created = opened.document().getProject();
			assertNotSame(other, created);
			assertEquals("newccpm", created.getName());
			CriticalChainService service = new CriticalChainService();
			assertEquals(0, onEdt(() -> created.getTaskList().size()));
			assertNull(onEdt(() -> service.findSettings(created)));
			assertNull(onEdt(() -> service.findBaseline(created)));

			var undoBefore = onEdt(() -> created.getUndoController().getUndoNames(10));
			long revisionBefore = onEdt(() -> created.getMutationState().revision());
			Component initialNetwork = showNetwork(app.robot(), opened);
			AbstractButton configure = button(initialNetwork, UsabilityStrings.text("ccpm.configure"));
			assertTrue(onEdt(() -> showsText(initialNetwork, UsabilityStrings.text("ccpm.noAppliedPlan"))));
			click(app.robot(), configure);
			await(() -> onEdt(() -> showing(ResourceLevelingDialogBox.class) != null), "Configure did not open CCPM Settings");
			ResourceLevelingDialogBox settings = onEdt(() -> showing(ResourceLevelingDialogBox.class));
			AbstractButton apply = button(settings, UsabilityStrings.text("leveling.apply"));
			boolean offeredApply = onEdt(apply::isEnabled);
			String addTaskGuide = UsabilityStrings.text("ccpm.addTaskBeforeApply");
			await(() -> onEdt(() -> showsText(settings, addTaskGuide)), "settings must direct a new user to the task table");
			click(app.robot(), apply);
			click(app.robot(), button(settings, UsabilityStrings.text("common.close")));
			await(() -> onEdt(() -> !settings.isShowing()), "CCPM Settings did not close");
			var undoAfter = onEdt(() -> created.getUndoController().getUndoNames(10));
			long revisionAfter = onEdt(() -> created.getMutationState().revision());
			Component graphView = onEdt(() -> (Component) opened.document().getActiveTopView());
			var baseline = onEdt(() -> service.findBaseline(created));
			boolean configureStillShowing = onEdt(() -> UiComponentWalker.flatten(graphView).stream()
				.anyMatch(c -> c instanceof AbstractButton b && b.isShowing() && UsabilityStrings.text("ccpm.configure").equals(b.getText())));
			boolean noPlanStillShowing = onEdt(() -> showsText(graphView, UsabilityStrings.text("ccpm.noAppliedPlan")));
			boolean graphExists = onEdt(() -> visible(graphView, CriticalChainGraphPanel.class) != null);
			assertAll(
				() -> assertFalse(offeredApply, "zero entered tasks must not offer Apply"),
				() -> assertNotEquals("ccpm.addTaskBeforeApply", addTaskGuide, "guidance must use a localized label"),
				() -> assertNull(onEdt(() -> service.findSettings(created)), "empty Apply must not publish settings"),
				() -> assertEquals(undoBefore, undoAfter, "empty Apply must not add an Undo step"),
				() -> assertEquals(revisionBefore, revisionAfter, "empty Apply must not mutate the project model"),
				() -> assertNull(baseline, "blank project must not acquire an applied baseline"),
				() -> assertNull(onEdt(() -> service.findBaseline(other)), "unrelated document must remain unchanged"),
				() -> assertNull(onEdt(() -> created.findTransientDocumentState(CriticalChainBufferHistory.class)),
					"refused Apply must not store buffer history"),
				() -> assertTrue(noPlanStillShowing, "network must keep explaining that no plan has been applied"),
				() -> assertTrue(configureStillShowing, "network must keep the Configure path"),
				() -> assertFalse(graphExists, "blank configured-looking graph must not replace guidance"));
		} finally {
			discardTestWindows();
		}
	}

	private static Project anchorProject() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("CCPM test", undo), undo);
		project.initialize(false, false);
		project.setName("Other document");
		ProjectFactory.getInstance().addProject(project, false, false);
		return project;
	}

	private record Opened(DocumentFrame document, MainRibbonFrame window) { }

	private static Opened createNew(GuiProjectWindow app, Project other) throws Exception {
		Robot robot = app.robot();
		Component frame = app.window();
		onEdt(() -> { other.setDirty(false); other.setGroupDirty(false); app.manager().getFrame().toFront(); return null; });
		click(robot, button(frame, tabLabel("FileRibbonTask.title")));
		await(() -> onEdt(() -> named(frame, "officeBackstageNav-new") != null), "File did not show Backstage New");
		click(robot, onEdt(() -> named(frame, "officeBackstageNav-new")));
		await(() -> onEdt(() -> named(frame, "officeBackstageCommand-RibbonNewProject") != null), "New Project command missing");
		click(robot, onEdt(() -> named(frame, "officeBackstageCommand-RibbonNewProject")));
		await(() -> onEdt(() -> showing(ProjectDialog.class) != null), "New Project dialog missing");
		ProjectDialog dialog = onEdt(() -> showing(ProjectDialog.class));
		JTextField name = onEdt(() -> dialog.name);
		click(robot, name);
		selectAll(robot);
		type(robot, "newccpm");
		await(() -> onEdt(() -> "newccpm".equals(name.getText())), "Project dialog did not receive typed name");
		click(robot, button(dialog, Messages.getString("ButtonText.OK")));
		var opened = new AtomicReference<Opened>();
		await(() -> onEdt(() -> {
			DocumentFrame document = GraphicManager.getDocumentFrameInstance();
			if (document == null || document.getProject() == other || !"newccpm".equals(document.getProject().getName())
				|| dialog.isShowing() || document.getTopSpreadSheet() == null) return false;
			if (!(SwingUtilities.getWindowAncestor(document) instanceof MainRibbonFrame window) || !window.isShowing())
				return false;
			opened.set(new Opened(document, window));
			return true;
		}), "New Project did not display its task sheet in its own window");
		Opened target = opened.get();
		// File > New may open a separate native window; use that owner, not the launcher.
		onEdt(() -> {
			target.window().toFront();
			target.window().requestFocus();
			return null;
		});
		await(() -> onEdt(() -> target.window().isFocused() && GraphicManager.getDocumentFrameInstance() == target.document()),
			"new document's own window did not regain focus after its modal");
		return target;
	}

	private static Component showNetwork(Robot robot, Opened target) throws Exception {
		MainRibbonFrame frame = target.window();
		var ribbon = onEdt(() -> visible(frame, ModernRibbonPanel.class));
		click(robot, button(frame.getRibbonPanel(), tabLabel("ViewRibbonTask.title")));
		await(() -> onEdt(() -> "ViewRibbonTask".equals(ribbon.getSelectedTabId())), "View tab was not selected");
		click(robot, RibbonGuiSupport.findVisibleOrExpand(robot, frame, "RibbonCCPMNetwork"));
		await(() -> onEdt(() -> target.document().getActiveTopView() instanceof DockableProjectToolView view
			&& MenuActionConstants.ACTION_CCPM_NETWORK.equals(view.getViewName())), "CCPM Network did not activate in the new document");
		return onEdt(() -> (Component) target.document().getActiveTopView());
	}

	private static String tabLabel(String id) {
		return MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(id);
	}

	/** Whether the words are on screen in full: in a label, or in the text that wraps under the CCPM settings (#3238). */
	private static boolean showsText(Component root, String text) {
		return UiComponentWalker.flatten(root).stream().filter(Component::isShowing).anyMatch(c -> {
			if (c instanceof JLabel label) return text.equals(label.getText());
			return c instanceof JTextArea area && !area.isEditable() && text.equals(area.getText()) && everyLineShows(area);
		});
	}

	private static boolean everyLineShows(JTextArea area) {
		try {
			var first = area.modelToView2D(0);
			var last = area.modelToView2D(area.getDocument().getLength());
			if (first == null || last == null) return false; // not laid out yet
			Rectangle lines = first.getBounds().union(last.getBounds());
			return area.getVisibleRect().contains(new Rectangle(0, lines.y, area.getWidth(), lines.height));
		} catch (BadLocationException impossible) {
			throw new AssertionError(impossible);
		}
	}

	private static Component named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(c -> c.isShowing() && name.equals(c.getName())).findFirst().orElse(null);
	}

	private static <T extends Component> T visible(Component root, Class<T> type) {
		return UiComponentWalker.flatten(root).stream().filter(c -> type.isInstance(c) && c.isShowing())
			.map(type::cast).findFirst().orElse(null);
	}

	private static <T extends Window> T showing(Class<T> type) {
		return Arrays.stream(Window.getWindows()).filter(w -> type.isInstance(w) && w.isShowing())
			.map(type::cast).findFirst().orElse(null);
	}

	private static AbstractButton button(Component root, String text) throws Exception {
		return GuiAcceptanceSupport.findShowingButtonByText(root, text);
	}

	private static void click(Robot robot, Component target) throws Exception {
		assertNotNull(target);
		click(robot, center(screenBounds(target)));
	}

	private static void click(Robot robot, Point target) throws Exception {
		robot.mouseMove(target.x, target.y);
		await(() -> MouseInfo.getPointerInfo().getLocation().equals(target), "Robot pointer did not reach " + target);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
	}

	private static Point center(Rectangle b) { return new Point(b.x + b.width / 2, b.y + b.height / 2); }

	private static void selectAll(Robot robot) {
		robot.keyPress(KeyEvent.VK_CONTROL);
		key(robot, KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
	}

	private static void key(Robot robot, int key) { robot.keyPress(key); robot.keyRelease(key); }

	private static void type(Robot robot, String text) {
		for (char c : text.toCharArray()) key(robot, KeyEvent.getExtendedKeyCodeForChar(c));
	}

	private static void discardTestWindows() {
		onEdt(() -> {
			for (Window window : Window.getWindows())
				if (window instanceof ProjectDialog || window instanceof ResourceLevelingDialogBox) window.dispose();
			return null;
		});
	}
}
