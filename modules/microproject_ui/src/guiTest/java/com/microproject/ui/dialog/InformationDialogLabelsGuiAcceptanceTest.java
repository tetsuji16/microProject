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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Point;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.ui.dialog.calendar.NewBaseCalendarDialog;
import com.microproject.ui.dialog.options.CalendarDialogBox;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.testsupport.DialogScreenshotArtifacts;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.gantt.BarColorField;
import com.microproject.undo.DataFactoryUndoController;

/** Labels, read-only values and diagnostics of the information dialogs (#3099, #3101, #3102, #3103). */
class InformationDialogLabelsGuiAcceptanceTest {
	@Test
	void statisticsAreShownInTheNormalTextColor() throws Exception {
		Project project = showProject("Task");
		open(() -> ProjectInformationDialog.getInstance(frame, project));
		selectTab("ProjectInformationDialog.Statistics");
		DialogScreenshotArtifacts.capture(dialog, "labels-project-statistics");
		SwingUtilities.invokeAndWait(() -> {
			List<JLabel> labels = showing(dialog, JLabel.class).stream().filter(label -> !label.getText().isBlank()).toList();
			assertTrue(labels.size() > 20, "labels: " + labels.size());
			assertEquals(List.of(), labels.stream().filter(label -> !label.isEnabled()).map(JLabel::getText).toList(), "gray values");
			dialog.dispose();
		});
	}

	@Test
	void nameKeepsItsPlaceOnEveryTabOfTaskInformation() throws Exception {
		Project project = showProject("Task");
		var task = (NormalTask) project.getTasks().iterator().next();
		open(() -> TaskInformationDialog.getInstance(frame, task, false));
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane tabs = showing(dialog, JTabbedPane.class).get(0);
			Map<String, String> places = new LinkedHashMap<>();
			for (int i = 0; i < tabs.getTabCount(); i++) {
				tabs.setSelectedIndex(i);
				dialog.validate();
				String title = tabs.getTitleAt(i);
				for (JLabel label : showing(dialog, JLabel.class))
					if (label.getText().equals(FlatUiSupport.fieldLabel(Messages.getString("Field.name")))) {
						Component field = label.getParent().getComponent(1);
						Point origin = SwingUtilities.convertPoint(label, 0, 0, tabs);
						Point value = SwingUtilities.convertPoint(field, 0, 0, tabs);
						places.put(title, origin.x + " " + value.x + " " + field.getWidth());
					}
			}
			assertTrue(places.size() >= 5, "tabs with a name: " + places);
			assertEquals(1, new HashSet<>(places.values()).size(), "label left, field left, field width: " + places);
			tabs.setSelectedIndex(0);
		});
		DialogScreenshotArtifacts.capture(dialog, "labels-task-general");
		SwingUtilities.invokeAndWait(() -> {
			JPanel fields = showing(dialog, JPanel.class).stream().filter(panel -> panel.getLayout() instanceof GridBagLayout).findFirst().orElseThrow();
			assertEquals(List.of(), Stream.of(fields.getComponents()).filter(JLabel.class::isInstance).map(JLabel.class::cast)
				.filter(label -> !startsAtTheLeft(((GridBagLayout) fields.getLayout()).getConstraints(label), label))
				.map(JLabel::getText).toList(), "labels that are not aligned to the left");
			List<BarColorField> colors = showing(dialog, BarColorField.class);
			assertEquals(3, colors.size());
			List<JLabel> labels = showing(dialog, JLabel.class);
			int previousEnd = Integer.MIN_VALUE / 2;
			int index = 0;
			for (BarColorField color : colors) {
				JButton swatch = showing(color, JButton.class).get(0);
				JCheckBox automatic = showing(color, JCheckBox.class).get(0);
				int left = SwingUtilities.convertPoint(swatch, 0, 0, dialog).x;
				int right = SwingUtilities.convertPoint(automatic, automatic.getWidth(), 0, dialog).x;
				int gap = SwingUtilities.convertPoint(automatic, 0, 0, dialog).x - left - swatch.getWidth();
				String title = Messages.getString(List.of("Gantt.FormatBar.start", "Gantt.FormatBar.middle", "Gantt.FormatBar.end").get(index++));
				JLabel header = labels.stream().filter(label -> label.getText().equals(title)).findFirst().orElseThrow();
				int textLeft = SwingUtilities.convertPoint(header, 0, 0, dialog).x
					+ (header.getHorizontalAlignment() == JLabel.CENTER ? (header.getWidth() - header.getPreferredSize().width) / 2 : 0);
				assertTrue(gap >= 0 && gap <= 8, title + ": Automatic is " + gap + " px from its swatch");
				assertTrue(left - previousEnd >= 24, title + ": the groups are " + (left - previousEnd) + " px apart");
				assertTrue(Math.abs(textLeft - left) <= 2, title + ": the heading starts at " + textLeft + ", the swatch at " + left);
				previousEnd = right;
			}
			dialog.dispose();
		});
	}

	@Test
	void labelsOfTheFormsEndWithOneColon() throws Exception {
		Project project = showProject("Task");
		check("labels-recurring-task", () -> RecurringTaskDialog.getInstance(frame, project), 8);
		check("labels-new-calendar", () -> NewBaseCalendarDialog.getInstance(frame, project), 1);
		check("labels-calendar-options", () -> CalendarDialogBox.getInstance(frame, CalendarOption.getInstance()), 7);
	}

	private void check(String name, Supplier<Dialog> factory, int count) throws Exception {
		open(factory);
		DialogScreenshotArtifacts.capture(dialog, name);
		SwingUtilities.invokeAndWait(() -> {
			List<String> labels = showing(dialog, JLabel.class).stream().map(JLabel::getText).filter(text -> text != null && !text.isBlank()).toList();
			assertTrue(labels.stream().filter(text -> text.matches(".*[^\\s:\uFF1A]:")).count() >= count, name + ": " + labels);
			assertEquals(List.of(), labels.stream().filter(text -> text.matches(".*[\\s:\uFF1A]:")).toList(), name);
			dialog.dispose();
		});
	}

	@Test
	void diagnosticTextsAreWrappedAndTranslated() throws Exception {
		Project project = showProject("Task");
		var task = (NormalTask) project.getTasks().iterator().next();
		task.setManuallyScheduled(true);
		task.setDeadline(task.getStart() - 10L * 24 * 60 * 60 * 1000);
		open(() -> TaskInformationDialog.getInstance(frame, task, false));
		selectTab("TaskInformationDialog.Diagnostics");
		DialogScreenshotArtifacts.capture(dialog, "labels-diagnostics");
		SwingUtilities.invokeAndWait(() -> {
			JTable table = showing(dialog, JTable.class).get(0);
			assertTrue(table.getRowCount() >= 2, "rows: " + table.getRowCount());
			assertTrue(table.getColumnModel().getColumn(0).getWidth() <= 90, "severity column: " + table.getColumnModel().getColumn(0).getWidth());
			for (int row = 0; row < table.getRowCount(); row++)
				for (int column = 0; column < table.getColumnCount(); column++) {
					Component cell = table.prepareRenderer(table.getCellRenderer(row, column), row, column);
					String text = cell instanceof JTextArea area ? area.getText() : ((JLabel) cell).getText();
					assertFalse(text.matches("INFO|WARNING|ERROR"), text);
					var bounds = table.getCellRect(row, column, true);
					if (cell instanceof JTextArea) assertTrue(bounds.height >= cell.getPreferredSize().height, "cut: " + text);
					else assertTrue(bounds.width >= cell.getPreferredSize().width, "cut: " + text);
				}
			dialog.dispose();
		});
	}

	private void selectTab(String key) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JTabbedPane tabs = showing(dialog, JTabbedPane.class).get(0);
			int index = tabs.indexOfTab(Messages.getString(key));
			assertTrue(index >= 0, key);
			tabs.setSelectedIndex(index);
		});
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

	/** A label that fills its cell has no use for the anchor: its own alignment decides. */
	private static boolean startsAtTheLeft(GridBagConstraints cell, JLabel label) {
		if (cell.fill == GridBagConstraints.HORIZONTAL || cell.fill == GridBagConstraints.BOTH)
			return label.getHorizontalAlignment() == JLabel.LEADING || label.getHorizontalAlignment() == JLabel.LEFT;
		return cell.anchor == GridBagConstraints.WEST;
	}
}
