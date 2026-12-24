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

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Supplier;

import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.undo.DataFactoryUndoController;

/** #3088, #3089, #3090: the information dialogs are as high as their contents and show the notes in full. */
class InformationDialogLayoutGuiAcceptanceTest {
	/** Usable height of a 1366x768 screen with a 40 px taskbar. */
	private static final int SMALL_SCREEN_USABLE_HEIGHT = 728;

	private final List<String> problems = new ArrayList<>();
	private MainRibbonFrame frame;
	private Dialog dialog;
	private Project project;
	private NormalTask task;
	private Resource resource;

	@BeforeEach
	void openProject() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required.");
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("information-layout", undo);
		project = Project.createProject(pool, undo);
		project.initialize(false, false);
		project.setName("Information layout");
		task = project.createScriptedTask();
		task.setName("Task");
		resource = pool.createScriptedResource();
		resource.setName("Resource");
		SwingUtilities.invokeAndWait(() -> {
			frame = new MainRibbonFrame("Information layout acceptance", null);
			GraphicManager manager = new GraphicManager(frame);
			frame.setGraphicManager(manager);
			manager.initView();
			manager.addProjectFrame(project);
			frame.setSize(1280, 760);
			frame.setVisible(true);
		});
	}

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null)
				dialog.dispose();
			if (frame != null)
				frame.dispose();
		});
	}

	@Test
	void taskInformationIsAsHighAsItsGeneralTab() throws Exception {
		open(() -> TaskInformationDialog.getInstance(frame, task, false));
		atMost("dialog height", dialog.getHeight(), 660);
		JComponent general = select("TaskInformationDialog.General", "task-general");
		atMost("empty height below the General tab", emptyBelow(general), 60);
		int viewport = TaskInformationDialog.preferredViewportHeight(general.getPreferredSize().height,
				SMALL_SCREEN_USABLE_HEIGHT);
		atMost("General tab height on a 1366x768 screen", general.getPreferredSize().height, viewport);
		JComponent textStyle = select("TaskInformationDialog.TextStyle", "task-text-style");
		atMost("Text Style content height", textStyle.getPreferredSize().height, 250);
		checkRowGaps("Text Style", textStyle);
		JComponent advanced = select("TaskInformationDialog.Advanced", "task-advanced");
		atMost("Advanced content height", advanced.getPreferredSize().height, 400);
		checkRowGaps("Advanced", advanced);
		select("TaskInformationDialog.Predecessors", "task-predecessors");
		checkNotes("TaskInformationDialog.Notes", "task-notes");
		assertEquals(List.of(), problems);
	}

	@Test
	void resourceInformationIsAsHighAsItsContents() throws Exception {
		open(() -> ResourceInformationDialog.getInstance(frame, resource));
		atMost("dialog height", dialog.getHeight(), 430);
		JComponent general = select("ResourceInformationDialog.General", "resource-general");
		atMost("empty height below the General tab", emptyBelow(general), 100);
		onEdt(() -> {
			int name = left(all(general, JTextField.class).get(0), general);
			List<JComboBox<?>> combos = combos(general);
			int calendar = left(combos.get(combos.size() - 1), general);
			if (name != calendar)
				problems.add("base calendar starts at " + calendar + ", the name at " + name);
		});
		for (String tab : new String[] { "Costs", "ResourceAvailability", "Tasks" }) {
			JComponent content = select("ResourceInformationDialog." + tab, "resource-" + tab.toLowerCase(java.util.Locale.ROOT));
			onEdt(() -> {
				JScrollPane table = all(content, JScrollPane.class).stream()
						.filter(pane -> pane.isShowing() && pane.getViewport().getView() instanceof JTable).findFirst().orElseThrow();
				int rowHeight = ((JTable) table.getViewport().getView()).getRowHeight();
				if (table.getViewport().getHeight() < 5 * rowHeight)
					problems.add(tab + " shows only " + table.getViewport().getHeight() + " px for rows of " + rowHeight);
			});
		}
		checkNotes("ResourceInformationDialog.Notes", "resource-notes");
		assertEquals(List.of(), problems);
	}

	@Test
	void projectInformationNotesFillTheTab() throws Exception {
		open(() -> ProjectInformationDialog.getInstance(frame, project));
		checkNotes("ProjectInformationDialog.Notes", "project-notes");
		assertEquals(List.of(), problems);
	}

	private void checkNotes(String tab, String capture) throws Exception {
		JComponent content = select(tab, null);
		JTextArea[] notes = new JTextArea[1];
		int[] before = new int[1];
		onEdt(() -> {
			notes[0] = all(content, JTextArea.class).get(0);
			JScrollPane empty = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, notes[0]);
			if (empty.getHeight() < tabs().getSelectedComponent().getHeight() * 3 / 4)
				problems.add(tab + " is " + empty.getHeight() + " px of " + tabs().getSelectedComponent().getHeight());
			notes[0].setText("Long note that has to wrap at the right edge of the field. ".repeat(12) + "\nLine".repeat(60));
			notes[0].setCaretPosition(0);
		});
		DialogScreenshotArtifacts.capture(dialog, capture);
		onEdt(() -> {
			JScrollPane pane = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, notes[0]);
			before[0] = pane.getHeight();
			if (notes[0].getWidth() > pane.getViewport().getWidth() || !pane.getVerticalScrollBar().isShowing())
				problems.add(tab + " does not wrap and scroll");
			dialog.setSize(dialog.getWidth(), dialog.getHeight() + 100);
			dialog.validate();
			int grown = pane.getHeight() - before[0];
			if (grown < 90)
				problems.add(tab + " grew by " + grown + " px");
		});
	}

	/** Rows of a form are separated by at most 12 px, and by 24 px next to a separator. */
	private void checkRowGaps(String name, JComponent form) throws Exception {
		onEdt(() -> {
			TreeMap<Integer, Integer> rows = new TreeMap<>();
			TreeMap<Integer, Boolean> separators = new TreeMap<>();
			for (Component child : form.getComponents()) {
				Rectangle bounds = child.getBounds();
				int middle = bounds.y + bounds.height / 2;
				Integer row = rows.keySet().stream().filter(top -> top <= middle && rows.get(top) >= middle).findFirst().orElse(bounds.y);
				rows.merge(row, bounds.y + bounds.height, Math::max);
				if (child instanceof Container container && !all(container, JSeparator.class).isEmpty())
					separators.put(row, true);
			}
			Integer previous = null;
			for (Integer row : rows.keySet()) {
				if (previous != null) {
					int gap = row - rows.get(previous);
					int limit = separators.containsKey(row) || separators.containsKey(previous) ? 24 : 12;
					if (gap > limit)
						problems.add(name + " leaves " + gap + " px above y=" + row);
				}
				previous = row;
			}
		});
	}

	private void atMost(String what, int actual, int limit) {
		if (actual > limit)
			problems.add(what + " is " + actual + ", limit " + limit);
	}

	private int emptyBelow(JComponent form) throws Exception {
		int[] empty = new int[1];
		onEdt(() -> {
			int bottom = 0;
			for (Component child : form.getComponents())
				bottom = Math.max(bottom, child.getY() + Math.min(child.getHeight(), child.getPreferredSize().height));
			empty[0] = tabs().getSelectedComponent().getHeight() - bottom;
		});
		return empty[0];
	}

	private JComponent select(String titleKey, String capture) throws Exception {
		JComponent[] content = new JComponent[1];
		onEdt(() -> {
			tabs().setSelectedIndex(tabs().indexOfTab(Messages.getString(titleKey)));
			dialog.validate();
			Component selected = tabs().getSelectedComponent();
			content[0] = (JComponent) (selected instanceof JScrollPane pane ? pane.getViewport().getView() : selected);
		});
		if (capture != null)
			DialogScreenshotArtifacts.capture(dialog, capture);
		return content[0];
	}

	private JTabbedPane tabs() {
		return all(dialog, JTabbedPane.class).get(0);
	}

	private void open(Supplier<Dialog> factory) throws Exception {
		onEdt(() -> {
			dialog = factory.get();
			dialog.setAlwaysOnTop(true);
			dialog.pack();
			dialog.setLocationRelativeTo(frame);
		});
		SwingUtilities.invokeLater(() -> dialog.setVisible(true));
		GuiAcceptanceSupport.await(() -> dialog.isShowing() && dialog.isActive(), "dialog did not open");
	}

	private static void onEdt(Runnable action) throws Exception {
		SwingUtilities.invokeAndWait(action);
	}

	private static int left(Component component, Component ancestor) {
		return SwingUtilities.convertPoint(component, 0, 0, ancestor).x;
	}

	private static List<JComboBox<?>> combos(Container parent) {
		List<JComboBox<?>> found = new ArrayList<>();
		all(parent, JComboBox.class).forEach(found::add);
		return found;
	}

	private static <T extends Component> List<T> all(Container parent, Class<T> type) {
		List<T> found = new ArrayList<>();
		for (Component child : parent.getComponents()) {
			if (type.isInstance(child))
				found.add(type.cast(child));
			if (child instanceof Container container)
				found.addAll(all(container, type));
		}
		return found;
	}
}
