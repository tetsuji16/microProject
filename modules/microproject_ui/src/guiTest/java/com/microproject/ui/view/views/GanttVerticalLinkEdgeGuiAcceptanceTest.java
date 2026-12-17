/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static com.microproject.ui.testsupport.GuiAcceptanceSupport.await;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.JTextField;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import com.microproject.field.Field;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.ribbon.RibbonCommandResult;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.view.gantt.Gantt;
import com.microproject.ui.view.gantt.GanttUI;
import com.microproject.ui.view.model.cache.GraphicNode;
import com.microproject.undo.DataFactoryUndoController;

class GanttVerticalLinkEdgeGuiAcceptanceTest {
	@Test
	void slowVerticalDragKeepsTheTimeAxisWhileDeliberateHorizontalEdgeDragStillScrolls() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Gantt input.");
		Project other = anchorProject();
		try (GuiProjectWindow app = GuiProjectWindow.open(other)) {
			Opened opened = createNew(app, other);
			DocumentFrame document = opened.document();
			Project project = document.getProject();
			assertNotSame(other, project);
			Robot robot = app.robot();
			// Type the two real tasks rather than installing a prelinked chart model.
			enterTask(robot, document, 0, "design");
			enterTask(robot, document, 1, "deliver");
			Task first = onEdt(() -> task(project, "design"));
			Task last = onEdt(() -> task(project, "deliver"));
			assertEquals(first.getStart(), last.getStart());
			Gantt gantt = onEdt(() -> ((GanttView) document.getActiveTopView()).getGantt());
			await(() -> onEdt(() -> bar(gantt, first) != null && bar(gantt, last) != null), "task bars did not render");
			putBarNearLeftEdge(gantt, first);
			Point start = onEdt(() -> bar(gantt, first));
			Point end = onEdt(() -> bar(gantt, last));
			assertNotNull(start);
			assertNotNull(end);
			assertEquals(start.x, end.x, "fixture must have vertically aligned task bodies");
			int initialX = onEdt(() -> gantt.getVisibleRect().x);
			int localX = onEdt(() -> start.x - gantt.getLocationOnScreen().x);
			assertTrue(localX - initialX <= 20, "source bar must exercise time-axis edge auto-scroll");
			Point empty = new Point(start.x, end.y + onEdt(gantt::getRowHeight) * 2);
			long firstStart = first.getStart(), lastStart = last.getStart();
			var undo = onEdt(() -> project.getUndoController().getUndoNames(5));

			List<Integer> cancelled = drag(robot, gantt, start, empty, false);
			assertTrue(cancelled.size() >= 4, "Robot must deliver incremental native drag events");
			assertTrue(cancelled.stream().allMatch(x -> x == initialX), "cancelled vertical drag moved the time axis: " + cancelled);
			assertUnchanged(project, first, last, firstStart, lastStart, undo);

			Rectangle viewport = onEdt(gantt::getVisibleRect);
			int platformThreshold = java.awt.dnd.DragSource.getDragThreshold();
			int deliberateStep = Math.max(4, platformThreshold);
			assertTrue(deliberateStep + 1 < 30, "fixture needs a genuine horizontal gesture below the scroll throttle");
			robot.mouseMove(start.x, start.y);
			robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
			try {
				// First issue neutral motion, then cross only the native drag
				// threshold. A previously throttled y event must not eat this.
				robot.mouseMove(start.x + 1, start.y + 2);
				assertEquals(viewport.x, onEdt(() -> gantt.getVisibleRect().x), "near-edge jitter should not scroll");
				robot.mouseMove(start.x - deliberateStep, start.y + 2);
				await(() -> onEdt(() -> gantt.getVisibleRect().x != viewport.x),
					"initial intentional horizontal movement below the scroll throttle must scroll the time edge");
				robot.mouseMove(start.x, empty.y);
			} finally {
				robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			}
			assertUnchanged(project, first, last, firstStart, lastStart, undo);

			// Restore the starting layout after intentionally testing the horizontal edge.
			setViewportX(gantt, initialX);
			Point linkSource = onEdt(() -> bar(gantt, first));
			Point linkTarget = onEdt(() -> bar(gantt, last));
			assertNotNull(linkSource);
			assertNotNull(linkTarget);
			int linkViewportX = onEdt(() -> gantt.getVisibleRect().x);
			List<Integer> linked = drag(robot, gantt, linkSource, linkTarget, true);
			assertTrue(linked.size() >= 4, "slow drag must not collapse into a single jump");
			assertTrue(linked.stream().allMatch(x -> x == linkViewportX), "slow link drag moved the time axis: " + linked);
			await(() -> onEdt(() -> last.getPredecessorList().size() == 1), "slow jittered bar drag did not create one dependency");
			await(() -> onEdt(() -> last.getStart() >= first.getEnd()), "Gantt dependency did not recalculate its successor");
			Dependency dep = onEdt(() -> (Dependency) last.getPredecessorList().iterator().next());
			assertAll(
				() -> assertEquals(first, dep.getPredecessor()),
				() -> assertEquals(DependencyType.FS, dep.getDependencyType()),
				() -> assertEquals(1, onEdt(() -> last.getPredecessorList().size())),
				() -> assertEquals("gantt.dependency.create", document.getGraphicManager().getLastRibbonCommandResult().commandId()),
				() -> assertEquals(RibbonCommandResult.Status.CHANGED, document.getGraphicManager().getLastRibbonCommandResult().status()),
				() -> assertTrue(onEdt(() -> last.getStart() >= first.getEnd())),
				() -> assertEquals(0, onEdt(() -> other.getTaskList().size()), "the original window is untouched"));
		} finally {
			onEdt(() -> {
				for (Window window : Window.getWindows()) if (window instanceof ProjectDialog) window.dispose();
				return null;
			});
		}
	}

	private static void assertUnchanged(Project project, Task first, Task last, long firstStart, long lastStart,
			List<String> undo) {
		assertAll(
			() -> assertTrue(onEdt(() -> last.getPredecessorList().isEmpty()), "cancelled drag created a link"),
			() -> assertEquals(firstStart, onEdt(first::getStart), "cancelled drag moved the first task"),
			() -> assertEquals(lastStart, onEdt(last::getStart), "cancelled drag moved the second task"),
			() -> assertEquals(undo, onEdt(() -> project.getUndoController().getUndoNames(5)), "cancelled drag added Undo"));
	}

	private static void putBarNearLeftEdge(Gantt gantt, Task task) {
		onEdt(() -> {
			var bar = bar(gantt, task);
			if (bar != null) {
				int x = bar.x - gantt.getLocationOnScreen().x;
				if (x - gantt.getVisibleRect().x > 20) setViewportX(gantt, Math.max(0, x - 3));
			}
			return null;
		});
	}

	private static void setViewportX(Gantt gantt, int x) {
		onEdt(() -> {
			JViewport pane = (JViewport) gantt.getParent();
			pane.setViewPosition(new Point(x, pane.getViewPosition().y));
			return null;
		});
	}

	private static List<Integer> drag(Robot robot, Gantt gantt, Point start, Point end, boolean jitter) throws Exception {
		List<Integer> viewPosition = new ArrayList<>();
		MouseAdapter tracker = new MouseAdapter() {
			@Override
			public void mouseDragged(MouseEvent event) {
				viewPosition.add(gantt.getVisibleRect().x);
			}
		};
		onEdt(() -> { gantt.addMouseMotionListener(tracker); return null; });
		robot.mouseMove(start.x, start.y);
		await(() -> MouseInfo.getPointerInfo().getLocation().equals(start), "Robot missed source bar");
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		try {
			for (int step = 1; step <= 10; ++step) {
				int x = end.x + (jitter && step < 10 ? step % 2 : 0);
				int y = start.y + (end.y - start.y) * step / 10;
				robot.mouseMove(x, y);
				// Windows coalesces queued mouse moves while the chart repaints the link preview.
				// Let each step be delivered before the next, as a slow hand drag would be.
				robot.waitForIdle();
			}
			await(() -> MouseInfo.getPointerInfo().getLocation().equals(end), "Robot missed destination row");
		} finally {
			robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
			onEdt(() -> { gantt.removeMouseMotionListener(tracker); return null; });
		}
		return onEdt(() -> List.copyOf(viewPosition));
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
		JTextField name = onEdt(() -> {
			String caption = Messages.getString("ProjectDialog.ProjectName");
			for (Component component : UiComponentWalker.flatten(dialog)) {
				if (!(component instanceof JLabel label) || !label.isShowing() || !caption.equals(label.getText())) continue;
				if (label.getLabelFor() instanceof JTextField field) return field;
				Component[] row = label.getParent().getComponents();
				for (int i = 0; i + 1 < row.length; i++)
					if (row[i] == label && row[i + 1] instanceof JTextField field) return field;
			}
			throw new AssertionError("New Project name field missing: " + caption);
		});
		click(robot, name);
		selectAll(robot);
		type(robot, "newccpm");
		await(() -> onEdt(() -> "newccpm".equals(name.getText())), "Project dialog did not receive typed name");
		click(robot, button(dialog, Messages.getString("ButtonText.OK")));
		var created = new AtomicReference<Opened>();
		await(() -> onEdt(() -> {
			DocumentFrame document = GraphicManager.getDocumentFrameInstance();
			if (document == null || document.getProject() == other || !"newccpm".equals(document.getProject().getName())
					|| dialog.isShowing() || document.getTopSpreadSheet() == null) return false;
			if (!(SwingUtilities.getWindowAncestor(document) instanceof MainRibbonFrame nativeWindow)
					|| !nativeWindow.isShowing()) return false;
			created.set(new Opened(document, nativeWindow));
			return true;
		}), "New Project did not display its own task sheet in its actual native window");
		Opened target = created.get();
		onEdt(() -> {
			app.window().setAlwaysOnTop(false);
			target.window().toFront();
			target.window().requestFocus();
			return null;
		});
		await(() -> onEdt(() -> target.window().isFocused() && GraphicManager.getDocumentFrameInstance() == target.document()),
			"new document did not regain actual native keyboard focus");
		return target;
	}

	private static void enterTask(Robot robot, DocumentFrame document, int row, String name) throws Exception {
		var sheet = onEdt(document::getTopSpreadSheet);
		Project project = document.getProject();
		int column = onEdt(() -> {
			for (int c = 0; c < sheet.getColumnCount(); ++c) {
				if (sheet.getColumnModel().getColumn(c).getIdentifier() instanceof Field field
					&& "Field.name".equals(field.getId())) return c;
			}
			throw new AssertionError("Task name column not found");
		});
		onEdt(() -> {
			sheet.scrollRectToVisible(sheet.getCellRect(row, column, false));
			return null;
		});
		await(() -> onEdt(() -> sheet.isShowing()
			&& sheet.getVisibleRect().intersects(sheet.getCellRect(row, column, false))),
			"task name cell is outside the visible task table");
		Rectangle cell = onEdt(() -> {
			Rectangle bounds = sheet.getCellRect(row, column, false).intersection(sheet.getVisibleRect());
			Point location = sheet.getLocationOnScreen();
			bounds.translate(location.x, location.y);
			return bounds;
		});
		click(robot, center(cell));
		await(() -> onEdt(sheet::isFocusOwner), "task name cell did not receive physical focus: " + row
			+ " at " + cell + " in " + onEdt(() -> SwingUtilities.getWindowAncestor(sheet).getBounds()));
		key(robot, KeyEvent.VK_F2);
		await(() -> onEdt(sheet::isEditing), "physical F2 did not enter the row editor: " + row);
		await(() -> onEdt(() -> {
			Component focused = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
			Component editor = sheet.getEditorComponent();
			return focused == editor || (focused != null && editor != null && SwingUtilities.isDescendingFrom(focused, editor));
		}), "task editor did not take keyboard focus: " + row);
		selectAll(robot);
		type(robot, name);
		key(robot, KeyEvent.VK_ENTER);
		await(() -> onEdt(() -> !sheet.isEditing() && task(project, name) != null), "task row did not commit typed name: " + name);
	}

	private static Task task(Project project, String name) {
		for (Task task : project.getTaskList()) if (name.equals(task.getName())) return task;
		return null;
	}

	private static Point bar(Gantt gantt, Task task) {
		Rectangle view = gantt.getVisibleRect();
		for (int y = view.y; y < view.y + Math.min(view.height, 200); y += 2) {
			int x = (int) Math.round((gantt.getCoord().toX(task.getStart()) + gantt.getCoord().toX(task.getEnd())) / 2d);
			if (!view.contains(x, y)) continue;
			var zone = gantt.getUI().getNodeAt(x, y);
			if (zone != null && zone.getObject() instanceof GraphicNode node &&
					node.getNode().getImpl() == task) {
				int row = gantt.getModel().getCache().getVisibleNodes().getProjectionIndex().rowForNode(node);
				int barY = (int) Math.ceil(((GanttUI) gantt.getUI()).getBarY(row)
					+ ((GanttUI) gantt.getUI()).getGanttRenderer().barShapeFor(node).offset()) + 1;
				var hit = gantt.getUI().getNodeAt(x, barY);
				if (hit == null || hit.getObject() != node ||
						hit.getZoneId() == GanttUI.PROGRESS_BAR_ZONE_ID) continue;
				var p = new Point(x, barY);
				SwingUtilities.convertPointToScreen(p, gantt);
				return p;
			}
		}
		return null;
	}

	private static String tabLabel(String id) {
		return MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString(id);
	}

	private static Component named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(c -> c.isShowing() && name.equals(c.getName())).findFirst().orElse(null);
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

}
