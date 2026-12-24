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
import java.awt.Rectangle;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** The lines that explain a view keep away from the edge of the window. */
class ViewHintsGuiAcceptanceTest {
	@Test
	void timelineAndCalendarHintsAreIndented() throws Exception {
		Project project = showProject("Task");
		open(() -> new TimelineDialogBox(frame, project));
		DialogScreenshotArtifacts.capture(dialog, "hint-timeline");
		assertIndented("timeline.hint");
		SwingUtilities.invokeAndWait(() -> dialog.dispose());
		open(() -> new CalendarViewDialogBox(frame, project));
		DialogScreenshotArtifacts.capture(dialog, "hint-calendar");
		assertIndented("calendar.hint");
	}

	@Test
	void theMessageOfAnEmptyBufferStatusIsCentred() throws Exception {
		Project project = showProject("Task");
		for (var surface : List.of(CriticalChainStatusDialogBox.Surface.BUFFER_STATUS, CriticalChainStatusDialogBox.Surface.NETWORK)) {
			SwingUtilities.invokeLater(() -> CriticalChainStatusDialogBox.show(frame, project, surface));
			String text = UsabilityStrings.text("ccpm.noAppliedPlan");
			GuiAcceptanceSupport.await(() -> {
				for (Window window : Window.getWindows())
					if (window instanceof Dialog candidate && candidate.isShowing()
						&& showing(candidate, JLabel.class).stream().anyMatch(label -> text.equals(label.getText()))) dialog = candidate;
				return dialog != null && dialog.isShowing();
			}, "the message did not appear");
			DialogScreenshotArtifacts.capture(dialog, "hint-ccpm-" + surface.name().toLowerCase(java.util.Locale.ROOT));
			assertIndented("ccpm.noAppliedPlan");
			SwingUtilities.invokeAndWait(() -> {
				JLabel label = label("ccpm.noAppliedPlan");
				Rectangle written = written(label);
				assertEquals(label.getWidth() / 2.0, written.getCenterX(), 1.0, "the middle of the message");
				dialog.dispose();
				dialog = null;
			});
		}
	}

	private void assertIndented(String key) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JLabel label = label(key);
			int left = SwingUtilities.convertPoint(label, written(label).getLocation(), ((JDialog) dialog).getContentPane()).x;
			assertTrue(left >= 10, key + " starts at " + left);
		});
	}

	private JLabel label(String key) {
		String text = UsabilityStrings.text(key);
		return showing(dialog, JLabel.class).stream().filter(label -> text.equals(label.getText())).findFirst().orElseThrow();
	}

	/** Where the text of the label is painted. */
	private static Rectangle written(JLabel label) {
		Rectangle view = SwingUtilities.calculateInnerArea(label, null);
		Rectangle text = new Rectangle();
		SwingUtilities.layoutCompoundLabel(label, label.getFontMetrics(label.getFont()), label.getText(), null,
			label.getVerticalAlignment(), label.getHorizontalAlignment(), label.getVerticalTextPosition(),
			label.getHorizontalTextPosition(), view, new Rectangle(), text, label.getIconTextGap());
		return text;
	}

	private MainRibbonFrame frame;
	private Dialog dialog;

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
			GraphicManager manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
		return project;
	}

	private void open(Supplier<Dialog> factory) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			dialog = factory.get();
			dialog.setAlwaysOnTop(true);
			dialog.pack();
			dialog.setLocationRelativeTo(frame);
		});
		SwingUtilities.invokeLater(() -> dialog.setVisible(true));
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "dialog did not open");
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
