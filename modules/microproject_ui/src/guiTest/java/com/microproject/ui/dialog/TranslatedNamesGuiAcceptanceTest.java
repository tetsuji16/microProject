/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import javax.swing.JComboBox;
import javax.swing.JToolTip;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.ReportDefinition;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.TeamPlannerService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.NetworkDiagramGuiSupport;
import com.microproject.undo.DataFactoryUndoController;

/** Names shown by the Team Planner and the report view follow the display language (#3113). */
class TranslatedNamesGuiAcceptanceTest {
	@Test
	void teamPlannerKeepsTheSameNameRealResourceRowAndTranslatesTheTooltip() throws Exception {
		Project project = showProject("Design", "Build", "Review");
		var pool = project.getResourcePool();
		pool.newResourceInstance().setName(Messages.getString("Text.Unassigned"));
		var tester = pool.newResourceInstance();
		tester.setName("Tester");
		List<NormalTask> tasks = new ArrayList<>();
		for (var task : project.getTasks()) tasks.add((NormalTask) task);
		for (NormalTask task : tasks.subList(1, 3)) AssignmentService.getInstance().newAssignment(task, tester, 1.0, 0, this, false);
		SwingUtilities.invokeAndWait(() -> {
			dialog = TeamPlannerDialogBox.getInstance(frame, project);
			dialog.setAlwaysOnTop(true);
		});
		SwingUtilities.invokeLater(() -> dialog.setVisible(true));
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "dialog did not open");
		var canvas = showing(dialog, TeamPlannerDialogBox.TeamPlannerCanvas.class).get(0);
		String unassigned = Messages.getString("Text.Unassigned");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(List.of(unassigned, unassigned, "Tester"), canvas.rows().stream().map(TeamPlannerService::displayName).toList());
			Point bar = bar(canvas, "Review");
			String tip = canvas.getToolTipText(moved(canvas, bar));
			assertTrue(tip.contains(UsabilityStrings.text("team.tip.project") + " Dialogs"), tip);
			assertTrue(tip.contains(UsabilityStrings.text("team.tip.overallocated")), tip);
			// The tooltip itself, placed in the window so that the picture contains it.
			JToolTip shown = new JToolTip();
			shown.setTipText(tip);
			shown.setSize(shown.getPreferredSize());
			Point place = SwingUtilities.convertPoint(canvas, bar.x + 60, bar.y + 40, dialog);
			var layers = ((javax.swing.RootPaneContainer) dialog).getLayeredPane();
			Point origin = SwingUtilities.convertPoint(dialog, place, layers);
			shown.setLocation(origin);
			layers.add(shown, javax.swing.JLayeredPane.POPUP_LAYER);
			layers.repaint();
		});
		DialogScreenshotArtifacts.capture(dialog, "names-team-planner");
		SwingUtilities.invokeAndWait(() -> dialog.dispose());
	}

	@Test
	void reportViewShowsTranslatedReportNames() throws Exception {
		showProject("Design");
		SwingUtilities.invokeAndWait(() -> manager.showReportView());
		GuiAcceptanceSupport.await(() -> selector() != null, "the report view did not open");
		JComboBox<?> selector = selector();
		SwingUtilities.invokeAndWait(() -> {
			List<String> names = IntStream.range(0, selector.getItemCount()).mapToObj(selector::getItemAt).map(String::valueOf).toList();
			assertEquals(java.util.stream.Stream.of("ProjectDetails", "ResourceCostBreakdown",
				"ResourceInformation", "TaskInformation", "WhoDoesWhat")
				.map(key -> Messages.getString("Report.name." + key)).toList(), names);
			frame.setAlwaysOnTop(true);
			frame.toFront();
		});
		GuiAcceptanceSupport.await(() -> frame.isActive(), "the window is not active");
		NetworkDiagramGuiSupport.capture(new GuiRobot(), frame, "names-reports");
	}

	private JComboBox<?> selector() {
		for (JComboBox<?> box : showing(frame, JComboBox.class)) if (box.getItemCount() > 0 && box.getItemAt(0) instanceof ReportDefinition) return box;
		return null;
	}

	private static Point bar(TeamPlannerDialogBox.TeamPlannerCanvas canvas, String task) {
		for (int y = 0; y < canvas.getHeight(); y += 4)
			for (int x = 0; x < canvas.getWidth(); x += 4) {
				String tip = canvas.getToolTipText(moved(canvas, new Point(x, y)));
				if (tip != null && tip.contains("<b>" + task + "</b>")) return new Point(x, y);
			}
		throw new AssertionError("no bar for " + task);
	}

	private static MouseEvent moved(Component canvas, Point point) {
		return new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, point.x, point.y, 0, false);
	}

	private MainRibbonFrame frame;
	private Dialog dialog;
	private GraphicManager manager;

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null) dialog.dispose();
			if (frame != null) frame.dispose();
		});
	}

	private Project showProject(String... taskNames) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("dialogs", undo), undo);
		project.initialize(false, false);
		project.setName("Dialogs");
		for (String name : taskNames) project.createScriptedTask().setName(name);
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Dialog acceptance", null);
			manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
		return project;
	}

	private static <T extends Component> List<T> showing(Container root, Class<T> type) {
		List<T> found = new ArrayList<>();
		for (Component child : root.getComponents()) {
			if (type.isInstance(child) && child.isShowing()) found.add(type.cast(child));
			if (child instanceof Container inner) found.addAll(showing(inner, type));
		}
		return found;
	}
}
