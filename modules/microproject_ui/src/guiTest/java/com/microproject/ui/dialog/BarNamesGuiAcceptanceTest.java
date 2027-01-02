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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.testsupport.NetworkDiagramGuiSupport;
import com.microproject.undo.DataFactoryUndoController;

/** Every task name on the timeline and in the Team Planner can be read in full (#3145, #3170). */
class BarNamesGuiAcceptanceTest {
	private static final int YELLOW = 0xFFFF00, WHITE = 0xFFFFFF, RED = 0xC00000, BLUE = 0x0000C0;
	private static final List<String> NAMES = List.of("要件の整理と確認", "基本設計", "Development of the import", "結合テスト");
	private JFrame frame;
	private Project project;
	private final List<NormalTask> tasks = new ArrayList<>();

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("bar-names", undo);
		project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Bar names");
		project.setStartDate(com.microproject.util.DateTime.calendarInstance(2026, java.util.Calendar.JANUARY, 5).getTimeInMillis());
		ResourceImpl resource = pool.newResourceInstance();
		resource.setName("Engineer");
		SwingUtilities.invokeAndWait(() -> {
			frame = new JFrame("Bar names acceptance");
			frame.setSize(1200, 700);
			frame.setVisible(true);
		});
	}

	@AfterEach
	void closeWindow() throws Exception {
		SwingUtilities.invokeAndWait(() -> { if (frame != null) frame.dispose(); });
	}

	@Test
	void consecutiveTasksShowTheirWholeNamesOnTheTimeline() throws Exception {
		for (double days : new double[]{5, 1}) {
			addTasks(days);
			TimelineDialogBox[] dialog = new TimelineDialogBox[1];
			SwingUtilities.invokeAndWait(() -> {
				for (NormalTask task : tasks) task.setDisplayOnTimeline(true);
				dialog[0] = new TimelineDialogBox(frame, project);
				dialog[0].setSize(1180, 480);
				dialog[0].setLocationRelativeTo(frame);
				dialog[0].setVisible(true);
			});
			try {
				GuiAcceptanceSupport.await(() -> dialog[0].isShowing(), "the timeline did not open");
				new GuiRobot().delay(600);
				NetworkDiagramGuiSupport.capture(new GuiRobot(), dialog[0], "timeline-" + (int) days + "-days.png");
				SwingUtilities.invokeAndWait(() -> checkPicture(dialog[0]));
			} finally {
				SwingUtilities.invokeAndWait(dialog[0]::dispose);
			}
			SwingUtilities.invokeAndWait(() -> { for (NormalTask task : tasks) task.setDisplayOnTimeline(false); });
			tasks.clear();
		}
	}

	@Test
	void shortTasksShowTheirWholeNamesInTheTeamPlanner() throws Exception {
		addTasks(1);
		TeamPlannerDialogBox[] dialog = new TeamPlannerDialogBox[1];
		SwingUtilities.invokeAndWait(() -> {
			dialog[0] = TeamPlannerDialogBox.getInstance((Frame) frame, project);
			dialog[0].setSize(1100, 480);
			dialog[0].setLocationRelativeTo(frame);
			dialog[0].setVisible(true);
		});
		try {
			new GuiRobot().delay(600);
			NetworkDiagramGuiSupport.capture(new GuiRobot(), dialog[0], "planner.png");
		} finally {
			SwingUtilities.invokeAndWait(dialog[0]::dispose);
		}
	}

	/** Two pictures that differ only in the color of one name show which pixels of that name are visible. */
	private void checkPicture(TimelineDialogBox dialog) {
		List<Rectangle> names = new ArrayList<>();
		for (NormalTask task : tasks) {
			Rectangle visible = difference(dialog, task, YELLOW, WHITE);
			Rectangle dark = difference(dialog, task, RED, BLUE);
			if (visible.width < dark.width) visible = dark;
			task.setFontColor(null);
			int needed = dialog.getFontMetrics(TimelineDialogBox.taskFont(com.microproject.ui.util.FlatUiSupport.uiFont(), task, dialog.itemLook(task)))
				.stringWidth(task.getName());
			assertTrue(visible.width >= needed - 4, task.getName() + " is " + visible.width + " of " + needed + " pixels wide");
			for (Rectangle other : names) assertFalse(visible.intersects(other), task.getName() + " meets another name");
			names.add(visible);
		}
	}

	private static Rectangle difference(TimelineDialogBox dialog, NormalTask task, int first, int second) {
		task.setFontColor(first);
		BufferedImage one = dialog.renderPicture(TimelineDialogBox.PictureSize.FULL);
		task.setFontColor(second);
		BufferedImage other = dialog.renderPicture(TimelineDialogBox.PictureSize.FULL);
		Rectangle area = null;
		for (int y = 0; y < one.getHeight(); y++)
			for (int x = 0; x < one.getWidth(); x++)
				if (one.getRGB(x, y) != other.getRGB(x, y)) {
					if (area == null) area = new Rectangle(x, y, 1, 1); else area.add(new Rectangle(x, y, 1, 1));
				}
		return area == null ? new Rectangle() : area;
	}

	private void addTasks(double days) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			NormalTask previous = null;
			for (String name : NAMES) {
				NormalTask task = (NormalTask) project.createScriptedTask();
				task.setName(name);
				task.setDuration((long) (days * CalendarOption.getInstance().getMillisPerDay()));
				AssignmentService.getInstance().newAssignment(task, project.getResourcePool().getResourceList().get(0), 1D, 0L, this, false);
				link(previous, task);
				tasks.add(task);
				previous = task;
			}
			project.recalculate();
		});
	}

	private void link(NormalTask previous, NormalTask task) {
		if (previous == null) return;
		try {
			DependencyService.getInstance().newDependency(previous, task, DependencyType.FS, 0L, this);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
