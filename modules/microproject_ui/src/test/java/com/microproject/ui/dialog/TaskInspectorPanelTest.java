/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.text.DateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.ResourceBundle;

import javax.swing.JLabel;
import javax.swing.JButton;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.i18n.Messages;

class TaskInspectorPanelTest {
	@Test
	void predecessorProjectionFeedbackHasEnglishAndJapaneseResourceValues() {
		ResourceBundle english = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.ROOT);
		ResourceBundle japanese = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE);
		String key = "TaskInspector.PredecessorHidden";

		assertEquals("The predecessor is hidden by the current filter or grouping.", english.getString(key));
		assertEquals("先行タスクは現在のフィルターまたはグループ化で非表示です。", japanese.getString(key));
	}

	/** Issue #3594: the inspector names the task, its predecessors and subtasks as the other views do. */
	@Test
	void privacyDisplayMasksTheSelectedAndPredecessorNames() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-privacy", undo), undo);
		project.initialize(false, false);
		NormalTask first = new NormalTask(project);
		first.setName("Secret design");
		project.connectTask(first);
		NormalTask second = new NormalTask(project);
		second.setName("Secret build");
		project.connectTask(second);
		DependencyService.getInstance().newDependency(first, second, DependencyType.FS, 0L, this);

		assertTrue(com.microproject.ui.privacy.PrivacyDisplayMode.toggle(project));
		try {
			SwingUtilities.invokeAndWait(() -> {
				TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
				panel.showTask(second);
				String rendered = renderedText(panel);
				assertTrue(!rendered.contains("Secret") && !findButtonContaining(panel, "Secret"), rendered);
				assertTrue(findButtonContaining(panel, com.microproject.ui.privacy.PrivacyDisplayMode.taskName(first)), rendered);
			});
		} finally {
			com.microproject.ui.privacy.PrivacyDisplayMode.toggle(project);
		}
	}

	@Test
	void constraintWithoutADateShowsOnlyTheConstraintName() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-undated", undo), undo);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		task.setName("Undated");
		project.connectTask(task);

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			panel.showTask(task);
			String name = Messages.getString("ConstraintType." + task.getConstraintTypeKind());
			String rendered = renderedText(panel);
			assertTrue(rendered.contains(name), rendered);
			assertTrue(!rendered.contains(name + " —"), rendered);
		});
	}

	@Test
	void followsSelectedTaskAndRendersScheduleCategoriesWithoutChangingModel() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector", undo), undo);
		project.initialize(false, false);
		NormalTask first = new NormalTask(project);
		first.setName("First task");
		first.setManuallyScheduled(true);
		project.connectTask(first);
		NormalTask second = new NormalTask(project);
		second.setName("Second task");
		project.connectTask(second);
		long firstStart = first.getStart();
		long firstEnd = first.getEnd();
		long secondStart = second.getStart();
		long secondEnd = second.getEnd();
		boolean dirty = project.needsSaving();
		boolean canUndo = undo.canUndo();

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(task -> { }, task -> { }, task -> false);
			panel.showTask(first);
			assertSame(first, panel.getTask());
			assertTrue(findButton(panel, Messages.getString("TaskInspector.Automatic")) != null);
			assertTrue(!findButton(panel, Messages.getString("TaskInspector.Automatic")).isEnabled(),
				"the mutation route must reflect the command's unavailable state");
			String rendered = renderedText(panel);
			assertTrue(rendered.contains(Messages.getString("TaskInspector.ActualStartAssignments")), rendered);
			assertTrue(rendered.contains(Messages.getString("TaskInspector.LevelingDelay")));
			assertTrue(rendered.contains(Messages.getString("TaskInspector.Constraint")));
			assertTrue(rendered.contains(Messages.getString("TaskInspector.Predecessors")));
			assertTrue(rendered.contains(Messages.getString("TaskInspector.Subtasks")));
			assertTrue(rendered.contains(Messages.getString("TaskInspector.Calendar")));
			panel.showTask(second);
			assertSame(second, panel.getTask());
			assertTrue(renderedText(panel).contains("Second task"));
		});
		assertEquals(firstStart, first.getStart());
		assertEquals(firstEnd, first.getEnd());
		assertEquals(secondStart, second.getStart());
		assertEquals(secondEnd, second.getEnd());
		assertEquals(dirty, project.needsSaving());
		assertEquals(canUndo, undo.canUndo());
	}

	@Test
	void plannedActualAndConstraintDatesUseTheProjectClock() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-dates", undo), undo);
		project.initialize(false, false);
		NormalTask task = project.createScriptedTask();
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		long enteredDay = Instant.parse("2030-03-13T00:00:00Z").toEpochMilli();
		long start = Instant.parse("2030-03-13T08:00:00Z").toEpochMilli();
		long finish = Instant.parse("2030-03-13T17:00:00Z").toEpochMilli();
		long constraint = Instant.parse("2030-03-12T08:00:00Z").toEpochMilli();
		var field = Configuration.getFieldFromId("Field.start");
		FieldContext context = new FieldContext();
		context.setTaskSheetUpdate(true);
		field.setText(task, field.getFormat(task).format(new Date(enteredDay)), context);
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());

		DateFormat reference = com.microproject.util.DateTime.withPlainSpaces(DateFormat.getDateTimeInstance());
		reference.setTimeZone(TimeZone.getTimeZone("UTC"));
		String startText = reference.format(new Date(start));
		String finishText = reference.format(new Date(finish));
		String constraintText = reference.format(new Date(constraint));

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			panel.showTask(task);
			String planned = renderedText(panel);
			assertTrue(planned.contains(startText + " – " + finishText), planned);
			assertTrue(planned.contains(java.text.MessageFormat.format(
				Messages.getString("TaskInspector.ActualStartValue"), "—")), planned);
		});
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		task.setScheduleConstraint(ConstraintType.Kind.SNET, constraint);
		task.setActualStart(start);
		assertEquals(constraint, task.getConstraintDate());
		assertEquals(start, task.getActualStart());
		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			panel.showTask(task);
			String tracking = renderedText(panel);
			assertTrue(tracking.contains(java.text.MessageFormat.format(
				Messages.getString("TaskInspector.ActualStartValue"), startText)), tracking);
			assertTrue(tracking.contains(java.text.MessageFormat.format(Messages.getString("TaskInspector.ConstraintValue"),
				Messages.getString("ConstraintType.SNET"), constraintText)), tracking);
		});
	}

	@Test
	void duplicateNamedPredecessorsAreToldApartByIdAndHierarchyAndLinkTheirOwnTask() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-dup", undo), undo);
		project.initialize(false, false);
		NormalTask phaseA = new NormalTask(project);
		phaseA.setName("Phase A");
		project.connectTask(phaseA);
		NormalTask phaseB = new NormalTask(project);
		phaseB.setName("Phase B");
		project.connectTask(phaseB);
		NormalTask designA = new NormalTask(project);
		designA.setName("Design");
		project.connectTask(designA);
		designA.setWbsParent(phaseA);
		NormalTask designB = new NormalTask(project);
		designB.setName("Design");
		project.connectTask(designB);
		designB.setWbsParent(phaseB);
		designB.setId(1234); // an ID of four digits is shown without a grouping separator
		NormalTask unique = new NormalTask(project);
		unique.setName("Unique predecessor");
		project.connectTask(unique);
		NormalTask successor = new NormalTask(project);
		successor.setName("Build");
		project.connectTask(successor);
		DependencyService.getInstance().newDependency(designA, successor, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(designB, successor, DependencyType.FS, 0L, this);
		DependencyService.getInstance().newDependency(unique, successor, DependencyType.FS, 0L, this);
		long start = successor.getStart();
		boolean dirty = project.needsSaving();
		boolean canUndo = undo.canUndo();
		java.util.List<Object> navigated = new java.util.ArrayList<>();

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(navigated::add, t -> { }, t -> false);
			panel.showTask(successor);
			java.util.List<JButton> links = new java.util.ArrayList<>();
			collectButtons(panel, links);
			JButton a = null;
			JButton b = null;
			for (JButton link : links) {
				String tip = link.getToolTipText();
				if (tip != null && tip.contains("Phase A")) a = link;
				if (tip != null && tip.contains("Phase B")) b = link;
				if (link.getText().contains("Unique predecessor")) assertEquals(null, link.getToolTipText());
			}
			assertTrue(a != null && b != null, "duplicate-name links must carry the hierarchy: " + renderedButtons(links));
			assertTrue(!a.getText().equals(b.getText()), a.getText());
			assertTrue(a.getText().contains("ID " + designA.getId()), a.getText());
			assertTrue(b.getText().contains("ID 1234,") || b.getText().contains("ID 1234、"), b.getText());
			assertEquals(a.getToolTipText(), a.getAccessibleContext().getAccessibleName());
			a.doClick();
			panel.showTask(designA);
			panel.showTask(successor);
			links.clear();
			collectButtons(panel, links);
			for (JButton link : links)
				if (link.getToolTipText() != null && link.getToolTipText().contains("Phase B")) link.doClick();
			assertEquals(java.util.List.of(designA, designB), navigated);
		});
		assertEquals(start, successor.getStart());
		assertEquals(dirty, project.needsSaving());
		assertEquals(canUndo, undo.canUndo());
	}

	@Test
	void duplicateNameIdentityTextHasEnglishAndJapaneseValues() {
		for (String key : new String[] { "TaskInspector.PredecessorIdentity", "TaskInspector.PredecessorDocument", "TaskInspector.TopLevel" }) {
			assertTrue(ResourceBundle.getBundle("com.microproject.i18n.client", Locale.ROOT).containsKey(key), key);
			assertTrue(ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE).containsKey(key), key);
		}
		assertEquals("文書: {0}", ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE)
			.getString("TaskInspector.PredecessorDocument"));
	}

	private static void collectButtons(Container container, java.util.List<JButton> out) {
		for (Component component : container.getComponents()) {
			if (component instanceof JButton button) out.add(button);
			if (component instanceof Container nested) collectButtons(nested, out);
		}
	}

	private static String renderedButtons(java.util.List<JButton> buttons) {
		return buttons.stream().map(b -> b.getText() + "|" + b.getToolTipText()).toList().toString();
	}

	private static boolean findButtonContaining(Container container, String text) {
		for (Component component : container.getComponents()) {
			if (component instanceof JButton button && button.getText().contains(text)) return true;
			if (component instanceof Container nested && findButtonContaining(nested, text)) return true;
		}
		return false;
	}

	private static String renderedText(Container container) {
		StringBuilder text = new StringBuilder();
		for (Component component : container.getComponents()) {
			if (component instanceof JLabel label) text.append(label.getText()).append('\n');
			if (component instanceof JTextArea area) text.append(area.getText()).append('\n');
			if (component instanceof Container nested) text.append(renderedText(nested));
		}
		return text.toString();
	}

	@Test
	void workingHourTextsHaveEnglishAndJapanesePatterns() {
		ResourceBundle english = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.ROOT);
		ResourceBundle japanese = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE);

		assertEquals("{0} – {1}", english.getString("WorkingHours.TimeRange"));
		assertEquals("{0}～{1}", japanese.getString("WorkingHours.TimeRange"));
		assertEquals("{0}、{1}", japanese.getString("WorkingHours.List"));
		assertEquals("{0}～{1}", japanese.getString("WorkingHours.DayRange"));
	}

	@Test
	void indicatorCheckBoxReflectsAndAppliesIgnoreWarnings() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("inspector-ignore", undo), undo);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		task.setName("Checked task");
		project.connectTask(task);
		java.util.List<Object> applied = new java.util.ArrayList<>();

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false,
				(t, ignore) -> { applied.add(t); applied.add(ignore); }, t -> true);
			panel.showTask(task);
			javax.swing.JCheckBox box = findCheckBox(panel);
			assertEquals(Messages.getString("TaskInspector.ShowIndicators"), box.getAccessibleContext().getAccessibleName());
			assertTrue(box.isSelected());
			assertTrue(box.isEnabled());
			box.doClick();
			assertEquals(java.util.List.of(task, Boolean.TRUE), applied);
			task.setIgnoreWarnings(true);
			panel.showTask(task);
			assertTrue(!findCheckBox(panel).isSelected());
			TaskInspectorPanel readOnly = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			readOnly.showTask(task);
			assertTrue(!findCheckBox(readOnly).isEnabled());
		});
	}

	@Test
	void indicatorCheckBoxLabelHasEnglishAndJapaneseValues() {
		assertEquals("Show warning and suggestion indicators for this task",
			ResourceBundle.getBundle("com.microproject.i18n.client", Locale.ROOT).getString("TaskInspector.ShowIndicators"));
		assertEquals("このタスクの警告と提案のインジケーターを表示する",
			ResourceBundle.getBundle("com.microproject.i18n.client", Locale.JAPANESE).getString("TaskInspector.ShowIndicators"));
	}

	@Test
	void calendarSectionShowsReadableHoursGroupedByWeekday() throws Exception {
		NormalTask task = defaultCalendarTask("inspector-calendar");
		DateFormat time = DateFormat.getTimeInstance(DateFormat.SHORT);
		time.setTimeZone(TimeZone.getTimeZone("UTC"));
		String eight = time.format(new Date(Instant.parse("1970-01-01T08:00:00Z").toEpochMilli()));

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			panel.showTask(task);
			// The space before AM/PM depends on the Java locale data; either kind is accepted.
			String rendered = renderedText(panel).replace('\u202f', ' ');
			assertTrue(!rendered.contains("WorkingHours") && !rendered.contains("Range "), rendered);
			assertTrue(rendered.contains(eight.replace('\u202f', ' ')), rendered);
			String[] days = new java.text.DateFormatSymbols().getShortWeekdays();
			String weekdays = java.text.MessageFormat.format(Messages.getString("WorkingHours.DayRange"),
				days[java.util.Calendar.MONDAY], days[java.util.Calendar.FRIDAY]);
			assertTrue(rendered.contains("\n" + java.text.MessageFormat.format(Messages.getString("WorkingHours.DayLine"),
				weekdays, "")), rendered);
			assertTrue(rendered.contains(java.text.MessageFormat.format(Messages.getString("WorkingHours.DayLine"),
				days[java.util.Calendar.SATURDAY], Messages.getString("TaskInspector.Nonworking"))), rendered);
		});
	}

	@Test
	void indicatorCheckBoxIsAlignedAndShowsAllItsTextAtTheMinimumWidth() throws Exception {
		NormalTask task = defaultCalendarTask("inspector-layout");

		SwingUtilities.invokeAndWait(() -> {
			TaskInspectorPanel panel = new TaskInspectorPanel(t -> { }, t -> { }, t -> false);
			panel.showTask(task);
			panel.setSize(panel.getMinimumSize().width, 1600);
			for (int pass = 0; pass < 4; pass++) layoutTree(panel);
			javax.swing.JCheckBox box = findCheckBox(panel);
			Container content = box.getParent();
			int visible = content.getParent().getWidth();
			for (Component row : content.getComponents()) assertEquals(box.getX(), row.getX(), row.toString());
			assertTrue(box.getX() + box.getWidth() <= visible, box.getBounds() + " in " + visible);
			int oneLine = box.getFontMetrics(box.getFont()).stringWidth(Messages.getString("TaskInspector.ShowIndicators"));
			if (oneLine > box.getWidth())
				assertTrue(box.getHeight() >= 2 * box.getFontMetrics(box.getFont()).getHeight(), box.getBounds().toString());
		});
	}

	private static NormalTask defaultCalendarTask(String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
		project.initialize(false, false);
		NormalTask task = new NormalTask(project);
		task.setName(name);
		project.connectTask(task);
		return task;
	}

	private static void layoutTree(Container root) {
		root.invalidate();
		root.doLayout();
		for (Component child : root.getComponents())
			if (child instanceof Container nested) layoutTree(nested);
	}

	private static javax.swing.JCheckBox findCheckBox(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof javax.swing.JCheckBox box) return box;
			if (child instanceof Container container) {
				javax.swing.JCheckBox nested = findCheckBox(container);
				if (nested != null) return nested;
			}
		}
		return null;
	}

	private static JButton findButton(Container container, String text) {
		for (Component component : container.getComponents()) {
			if (component instanceof JButton button && text.equals(button.getText())) return button;
			if (component instanceof Container nested) {
				JButton found = findButton(nested, text);
				if (found != null) return found;
			}
		}
		return null;
	}
}
