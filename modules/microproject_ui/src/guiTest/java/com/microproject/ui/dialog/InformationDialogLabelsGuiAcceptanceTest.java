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
import java.awt.ComponentOrientation;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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
			JPanel fields = generalFields();
			assertEquals(List.of(), labelsAwayFromTheirColumnStart(fields), "labels that are not aligned to the left: " + labelPlaces(fields));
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

	/** Left to right the labels start at the left of their column, right to left at the right (#4044). */
	@ParameterizedTest
	@ValueSource(strings = { "ja-JP", "en-US", "de-DE", "ar-SA", "fa-IR" })
	void generalLabelsStartTheirColumnInTheWritingDirection(String language) throws Exception {
		openGeneralTab(language);
		DialogScreenshotArtifacts.capture(dialog, "labels-task-general-diagnostic-" + language);
		SwingUtilities.invokeAndWait(() -> {
			JPanel fields = generalFields();
			var viewport = (javax.swing.JViewport) SwingUtilities.getAncestorOfClass(javax.swing.JViewport.class, fields);
			System.out.println("RTL-DIAG " + language + " dialog=" + dialog.getBounds() + " form=" + fields.getBounds()
				+ " preferred=" + fields.getPreferredSize() + " visible=" + fields.getVisibleRect()
				+ " extent=" + viewport.getExtentSize() + " labels=" + formLabels(fields).size()
				+ " fields=" + fieldControls(fields).size());
			boolean leftToRight = ComponentOrientation.getOrientation(Locale.forLanguageTag(language)).isLeftToRight();
			assertEquals(leftToRight, fields.getComponentOrientation().isLeftToRight(), language);
			assertTrue(formLabels(fields).size() >= 11, "labels: " + labelPlaces(fields));
			assertEquals(List.of(), labelsAwayFromTheirColumnStart(fields), language + ": " + labelPlaces(fields));
			assertEquals(List.of(), formLabels(fields).stream().filter(label -> label.getVisibleRect().width < label.getWidth())
				.map(JLabel::getText).toList(), language + ": labels cut off by the edge of the dialog");
			assertEquals(List.of(), fieldControls(fields).stream().filter(field -> field.getVisibleRect().width < field.getWidth())
				.map(field -> describeField(fields, field)).toList(), language + ": input/value controls cut off by the edge of the dialog");
			assertTrue(com.microproject.ui.shell.WindowBoundsSupport.usableWorkArea(dialog).contains(dialog.getBounds()),
				"packed dialog must fit within the monitor work area: " + dialog.getBounds());
			assertTrue(viewport.getExtentSize().width >= fields.getPreferredSize().width,
				"normal dialog should fit this form on the test monitor, not rely on scrolling: " + fields.getPreferredSize());
		});
		DialogScreenshotArtifacts.capture(dialog, "labels-task-general-" + language);
	}

	/** Both logical ends of a form remain reachable in a narrow real window, including RTL. */
	@ParameterizedTest
	@ValueSource(strings = { "ja-JP", "en-US", "de-DE", "ar-SA", "fa-IR" })
	void narrowGeneralFormFieldsRemainReachable(String language) throws Exception {
		openGeneralTab(language);
		SwingUtilities.invokeAndWait(() -> {
			// Model a constrained desktop (or a monitor change) without changing the monitor itself.
			dialog.setMinimumSize(new java.awt.Dimension(1, 1));
			dialog.setSize(Math.min(540, dialog.getWidth()), dialog.getHeight());
			dialog.validate();
			JPanel fields = generalFields();
			var scrollbars = new ArrayList<javax.swing.JScrollBar>();
			for (Container p = fields.getParent(); p != null && p != dialog; p = p.getParent()) {
				if (p instanceof javax.swing.JScrollPane pane && pane.getHorizontalScrollBar().isShowing())
					scrollbars.add(pane.getHorizontalScrollBar());
			}
			assertFalse(scrollbars.isEmpty(), "narrow form must offer a real horizontal scrollbar");
			assertTrue(scrollbars.size() <= 2, "unexpected nested scroll ownership");
			var expected = fieldControls(fields);
			assertTrue(expected.size() >= 7, "both first/second field columns must be present");
			var reached = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<javax.swing.JComponent, Boolean>());
			var positions = new HashSet<Integer>();
			// Use the actual scrollbar models, not manually moving viewport children.
			// A constrained nested dialog may be scrolled by either its tab or the outer wrapper.
			for (int mask = 0; mask < (1 << scrollbars.size()); mask++) {
				for (int row = 0; row < scrollbars.size(); row++) {
					var bar = scrollbars.get(row);
					assertTrue(bar.getMaximum() - bar.getVisibleAmount() > bar.getMinimum(),
						"visible horizontal scrollbar needs real scroll range");
					bar.setValue((mask & (1 << row)) == 0 ? bar.getMinimum() : bar.getMaximum() - bar.getVisibleAmount());
				}
				dialog.validate();
				positions.add(fields.getLocationOnScreen().x);
				for (var field : expected)
					if (field.getWidth() > 0 && field.getVisibleRect().width == field.getWidth()) reached.add(field);
			}
			assertTrue(positions.size() > 1, "moving horizontal scrollbars must change actual screen position");
			assertEquals(List.of(), expected.stream().filter(field -> !reached.contains(field))
				.map(field -> describeField(fields, field)).toList(),
				language + ": actual value controls that cannot be reached by scrolling");
			assertEquals(List.of(), labelsAwayFromTheirColumnStart(fields), language + ": " + labelPlaces(fields));
			assertTrue(com.microproject.ui.shell.WindowBoundsSupport.usableWorkArea(dialog).contains(dialog.getBounds()),
				"narrow dialog must fit within the monitor work area");
			System.out.println("RTL-NARROW " + language + " dialog=" + dialog.getBounds()
				+ " positions=" + positions + " reachable=" + reached.size() + "/" + expected.size());
		});
		DialogScreenshotArtifacts.capture(dialog, "labels-task-general-narrow-" + language);
	}

	private static List<javax.swing.JComponent> fieldControls(JPanel fields) {
		GridBagLayout layout = (GridBagLayout) fields.getLayout();
		return Stream.of(fields.getComponents()).filter(javax.swing.JComponent.class::isInstance)
			.map(javax.swing.JComponent.class::cast)
			.filter(field -> {
				var constraint = layout.getConstraints(field);
				return (constraint.gridx == 1 || constraint.gridx == 3) && constraint.gridwidth == 1;
			}).toList();
	}

	private static String describeField(JPanel fields, javax.swing.JComponent field) {
		return "column=" + ((GridBagLayout) fields.getLayout()).getConstraints(field).gridx
			+ " " + field.getClass().getSimpleName() + " bounds=" + field.getBounds()
			+ " visible=" + field.getVisibleRect();
	}

	/** The check above looks at the screen: it finds a label at the wrong end, whichever constant put it there. */
	@ParameterizedTest
	@CsvSource({ "en-US,LINE_END", "en-US,EAST", "en-US,CENTER", "ar-SA,LINE_END", "ar-SA,WEST", "ar-SA,CENTER" })
	void aGeneralLabelAtTheWrongEndOfItsColumnIsFound(String language, String anchor) throws Exception {
		openGeneralTab(language);
		int wrongAnchor = GridBagConstraints.class.getField(anchor).getInt(null);
		SwingUtilities.invokeAndWait(() -> {
			JPanel fields = generalFields();
			assertEquals(List.of(), labelsAwayFromTheirColumnStart(fields), "the unchanged form: " + labelPlaces(fields));
			GridBagLayout layout = (GridBagLayout) fields.getLayout();
			for (int column : new int[] { 0, 2 }) {
				// The shortest label of the column has the most room to move in its cell.
				JLabel label = formLabels(fields).stream().filter(candidate -> layout.getConstraints(candidate).gridx == column)
					.min(Comparator.comparingInt(candidate -> candidate.getPreferredSize().width)).orElseThrow();
				GridBagConstraints right = layout.getConstraints(label);
				GridBagConstraints wrong = layout.getConstraints(label);
				wrong.anchor = wrongAnchor;
				layout.setConstraints(label, wrong);
				layOut(fields);
				assertEquals(List.of(label.getText()), labelsAwayFromTheirColumnStart(fields), anchor + ": " + labelPlaces(fields));
				layout.setConstraints(label, right);
				layOut(fields);
			}
		});
	}

	private void openGeneralTab(String language) throws Exception {
		Locale.setDefault(Locale.forLanguageTag(language));
		Messages.reset();
		Project project = showProject("Task");
		var task = (NormalTask) project.getTasks().iterator().next();
		open(() -> TaskInformationDialog.getInstance(frame, task, false));
		SwingUtilities.invokeAndWait(() -> {
			showing(dialog, JTabbedPane.class).get(0).setSelectedIndex(0);
			dialog.validate();
		});
	}

	private static void layOut(JPanel fields) {
		fields.revalidate();
		SwingUtilities.getWindowAncestor(fields).validate();
	}

	private JPanel generalFields() {
		return showing(dialog, JPanel.class).stream().filter(panel -> panel.getLayout() instanceof GridBagLayout).findFirst().orElseThrow();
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
	private final Locale previousLocale = Locale.getDefault();

	@AfterEach
	void closeWindows() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dialog != null) dialog.dispose();
			if (frame != null) frame.dispose();
		});
		Locale.setDefault(previousLocale);
		Messages.reset();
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

	private static List<JLabel> formLabels(JPanel fields) {
		return Stream.of(fields.getComponents()).filter(JLabel.class::isInstance).map(JLabel.class::cast).toList();
	}

	/**
	 * The labels whose painted text does not begin where its column begins. "Begins" is the left end of the text in a
	 * left-to-right form and the right end in a right-to-left form. The widest label of a column fills its cell, so it
	 * shows where the column begins, and that has to be at the form's own edge for the first column and right after the
	 * fields of the first column for the second. Only places on the screen count, not the layout's settings: several
	 * anchors, and the alignment of a label that fills its cell, can lead to the same place.
	 */
	private static List<String> labelsAwayFromTheirColumnStart(JPanel fields) {
		GridBagLayout layout = (GridBagLayout) fields.getLayout();
		int firstFieldsEnd = Stream.of(fields.getComponents())
			.filter(field -> layout.getConstraints(field).gridx == 1 && layout.getConstraints(field).gridwidth == 1)
			.mapToInt(field -> start(fields, field.getBounds()) + field.getWidth()).max().orElseThrow();
		List<String> away = new ArrayList<>();
		for (int column : new int[] { 0, 2 }) {
			List<JLabel> labels = formLabels(fields).stream().filter(label -> layout.getConstraints(label).gridx == column).toList();
			int columnStart = start(fields, textBounds(labels.stream()
				.max(Comparator.comparingInt(label -> label.getPreferredSize().width)).orElseThrow()));
			int before = column == 0 ? 0 : firstFieldsEnd;
			assertTrue(columnStart >= before && columnStart - before <= (column == 0 ? 1 : FIELD_GAP),
				"column " + column + " begins " + (columnStart - before) + " px after what comes before it: " + labelPlaces(fields));
			labels.stream().filter(label -> Math.abs(start(fields, textBounds(label)) - columnStart) > 1)
				.map(JLabel::getText).forEach(away::add);
		}
		return away;
	}

	/** The cell insets of the form between a field and the label after it. */
	private static final int FIELD_GAP = 12;

	/** The distance from the form's leading edge, inside its border, to the leading end of {@code bounds}. */
	private static int start(JPanel fields, Rectangle bounds) {
		return fields.getComponentOrientation().isLeftToRight() ? bounds.x - fields.getInsets().left
			: fields.getWidth() - fields.getInsets().right - bounds.x - bounds.width;
	}

	private static String labelPlaces(JPanel fields) {
		return formLabels(fields).stream().map(label -> label.getText() + " text " + textBounds(label) + " label " + label.getBounds())
			.toList() + " in " + fields.getBounds();
	}

	/** Where the label paints its text, in the coordinates of its parent. */
	private static Rectangle textBounds(JLabel label) {
		Insets insets = label.getInsets();
		Rectangle view = new Rectangle(insets.left, insets.top, label.getWidth() - insets.left - insets.right,
			label.getHeight() - insets.top - insets.bottom);
		Rectangle text = new Rectangle();
		SwingUtilities.layoutCompoundLabel(label, label.getFontMetrics(label.getFont()), label.getText(), label.getIcon(),
			label.getVerticalAlignment(), label.getHorizontalAlignment(), label.getVerticalTextPosition(),
			label.getHorizontalTextPosition(), view, new Rectangle(), text, label.getIconTextGap());
		text.translate(label.getX(), label.getY());
		return text;
	}
}
