/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.ToolTipManager;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.model.task.ScheduleDiagnosticsService;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.ScheduleDateDisplay;
import com.microproject.ui.util.WorkingHoursDisplay;

/** Read-only, selection-following schedule facts for the selected task. */
public final class TaskInspectorPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final JPanel content = new WidthTrackingPanel();
	private final JLabel title = new JLabel(Messages.getString("TaskInspector.SelectTask"), SwingConstants.LEADING);
	private final Consumer<Task> navigate;
	private final Consumer<Task> makeAutomatic;
	private final Predicate<Task> canMakeAutomatic;
	private final BiConsumer<Task, Boolean> setIgnoreWarnings;
	private final Predicate<Task> canIgnoreWarnings;
	private Task task;

	public TaskInspectorPanel(Consumer<Task> navigate, Consumer<Task> makeAutomatic, Predicate<Task> canMakeAutomatic) {
		this(navigate, makeAutomatic, canMakeAutomatic, (selected, ignore) -> { }, selected -> false);
	}

	/** {@code setIgnoreWarnings} applies the per-task Ignore Warnings flag (undoably) when the check box is toggled. */
	public TaskInspectorPanel(Consumer<Task> navigate, Consumer<Task> makeAutomatic, Predicate<Task> canMakeAutomatic,
			BiConsumer<Task, Boolean> setIgnoreWarnings, Predicate<Task> canIgnoreWarnings) {
		this.navigate = navigate;
		this.makeAutomatic = makeAutomatic;
		this.canMakeAutomatic = canMakeAutomatic;
		this.setIgnoreWarnings = setIgnoreWarnings;
		this.canIgnoreWarnings = canIgnoreWarnings;
		setLayout(new BorderLayout(0, 8));
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		add(title, BorderLayout.NORTH);
		add(new JScrollPane(content), BorderLayout.CENTER);
		setPreferredSize(new java.awt.Dimension(300, 400));
		setMinimumSize(new java.awt.Dimension(220, 120));
	}

	public Task getTask() { return task; }
	public String getTitleText() { return title.getText(); }
	public void showFeedback(String message) { title.setText(message); }

	public void showTask(Task selected) {
		task = selected;
		content.removeAll();
		if (selected == null) {
			title.setText(Messages.getString("TaskInspector.SelectTask"));
			content.revalidate();
			content.repaint();
			return;
		}
		title.setText(shownName(selected, selected));
		title.setToolTipText(shownName(selected, selected));
		section(Messages.getString("TaskInspector.TaskDates"), date(selected.getStart()) + " – " + date(selected.getEnd()));
		section(Messages.getString("TaskInspector.ActualStartAssignments"), format("TaskInspector.ActualStartValue", date(selected.getActualStart())) + assignmentSummary(selected));
		section(Messages.getString("TaskInspector.LevelingDelay"), selected.getLevelingDelay() == 0
			? Messages.getString("TaskInspector.None") : formatDuration(selected, selected.getLevelingDelay()));
		section(Messages.getString("TaskInspector.Constraint"), constraintText(selected));
		section(Messages.getString("TaskInspector.SummaryConstraint"), summaryConstraint(selected));
		section(Messages.getString("TaskInspector.Predecessors"), predecessorPanel(selected));
		section(Messages.getString("TaskInspector.Subtasks"), subtasks(selected));
		section(Messages.getString("TaskInspector.Calendar"), calendar(selected));
		JPanel mode = new JPanel();
		mode.setLayout(new BoxLayout(mode, BoxLayout.Y_AXIS));
		mode.add(new JLabel(Messages.getString(selected.isManuallyScheduled()
				? "TaskInspector.ManualMode" : "TaskInspector.AutomaticMode")));
		if (selected.isManuallyScheduled()) {
			JButton automatic = new JButton(Messages.getString("TaskInspector.Automatic"));
			automatic.setEnabled(canMakeAutomatic.test(selected));
			automatic.addActionListener(event -> makeAutomatic.accept(selected));
			mode.add(automatic);
		}
		section(Messages.getString("TaskInspector.SchedulingMode"), mode);
		JCheckBox indicators = new WrappingCheckBox(Messages.getString("TaskInspector.ShowIndicators"), !selected.isIgnoreWarnings());
		indicators.setName("taskInspectorShowIndicators");
		indicators.setEnabled(canIgnoreWarnings.test(selected));
		indicators.addActionListener(event -> {
			setIgnoreWarnings.accept(selected, !indicators.isSelected());
			indicators.setSelected(!selected.isIgnoreWarnings());
		});
		indicators.setBorder(BorderFactory.createEmptyBorder(2, 0, 4, 0));
		indicators.setAlignmentX(Component.LEFT_ALIGNMENT);
		content.add(indicators);
		section(Messages.getString("TaskInspector.Refresh"), Messages.getString("TaskInspector.RefreshGuidance"));
		String diagnostics = new ScheduleDiagnosticsService().diagnose(selected).stream()
			.map(TaskDiagnosticsPanel::describe)
			.collect(java.util.stream.Collectors.joining("\n\n"));
		section(Messages.getString("TaskInformationDialog.Diagnostics"), diagnostics);
		content.revalidate();
		content.repaint();
	}

	private String assignmentSummary(Task selected) {
		if (!(selected instanceof com.microproject.model.task.NormalTask normal) || normal.getAssignments().isEmpty())
			return "\n" + Messages.getString("TaskInspector.Assignments") + ": " + Messages.getString("TaskInspector.None");
		StringBuilder value = new StringBuilder("\n").append(Messages.getString("TaskInspector.Assignments")).append(':');
		for (var association : normal.getAssignments()) {
			if (association instanceof Assignment assignment)
				value.append("\n• ").append(PrivacyDisplayMode.resourceNames(selected.getProject(), assignment.getResourceName())).append(" — ")
					.append(format("TaskInspector.AssignmentActualStart", date(assignment.getActualStart())));
		}
		return value.toString();
	}

	private JPanel predecessorPanel(Task selected) {
		JPanel rows = new JPanel();
		rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
		for (Object value : selected.getPredecessorList()) {
			Dependency dependency = (Dependency) value;
			Task predecessor = (Task) dependency.getPredecessor();
			String identity = isAmbiguous(selected, predecessor) ? identity(selected, predecessor) : null;
			String name = shownName(selected, predecessor);
			String shown = identity == null ? name : name + " (" + identity + ")";
			JButton link = new ShrinkingButton(format("TaskInspector.PredecessorValue", shown,
				dependency.getDependencyKind(), formatDuration(selected, dependency.getLeadValue())));
			if (identity != null) {
				String full = name + " (" + identity + ")";
				link.setToolTipText(full);
				link.getAccessibleContext().setAccessibleName(full);
			}
			link.setHorizontalAlignment(SwingConstants.LEADING);
			link.addActionListener(event -> navigate.accept(predecessor));
			rows.add(link);
		}
		if (rows.getComponentCount() == 0)
			rows.add(new JLabel(Messages.getString("TaskInspector.None")));
		return rows;
	}

	private static String shownName(Task selected, Task task) {
		return PrivacyDisplayMode.taskName(selected.getProject(), task);
	}

	/** True when the predecessor's name alone cannot identify it: it lives in another document or shares its name with another task. */
	private static boolean isAmbiguous(Task selected, Task predecessor) {
		if (predecessor.isExternal() || predecessor.getOwningProject() != selected.getOwningProject()) return true;
		String name = predecessor.getName();
		if (name == null) return false;
		for (Object other : selected.getPredecessorList()) {
			Task candidate = (Task) ((Dependency) other).getPredecessor();
			if (candidate != predecessor && name.equals(candidate.getName())) return true;
		}
		var project = predecessor.getOwningProject();
		if (project != null && project.getTaskList() != null) {
			for (Task candidate : project.getTaskList())
				if (candidate != predecessor && name.equals(candidate.getName())) return true;
		}
		return false;
	}

	/** Task ID, WBS number and the full ancestor path (plus the document for another file). */
	private static String identity(Task selected, Task predecessor) {
		StringBuilder path = new StringBuilder();
		for (Task parent = predecessor.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask()) {
			String parentName = shownName(selected, parent);
			if (parentName == null || parentName.isEmpty()) continue;
			if (path.length() > 0) path.insert(0, " › ");
			path.insert(0, parentName);
		}
		String wbs = predecessor.getWbs() == null ? "" : predecessor.getWbs();
		String text = format("TaskInspector.PredecessorIdentity", Long.toString(predecessor.getId()), wbs,
			path.length() == 0 ? Messages.getString("TaskInspector.TopLevel") : path.toString());
		String document = null;
		if (predecessor.isExternal()) document = predecessor.getExternalProjectFile();
		else if (predecessor.getOwningProject() != selected.getOwningProject() && predecessor.getOwningProject() != null)
			document = PrivacyDisplayMode.isMasked(selected.getProject())
				? PrivacyDisplayMode.projectName(selected.getProject()) : predecessor.getOwningProject().getName();
		if (document != null && !document.isEmpty())
			text += ", " + format("TaskInspector.PredecessorDocument", document);
		return text;
	}

	private String subtasks(Task selected) {
		Collection<com.microproject.node.Node> children = selected.getWbsChildrenNodes();
		if (children == null || children.isEmpty()) return Messages.getString("TaskInspector.None");
		List<String> names = new ArrayList<>();
		for (var child : children) {
			if (child.getImpl() instanceof Task task) {
				String matchingBounds = "";
				if (selected.isWbsParent()) {
					if (task.getStart() == selected.getStart()) matchingBounds += " — " + Messages.getString("TaskInspector.MatchesSummaryStart");
					if (task.getEnd() == selected.getEnd()) matchingBounds += " — " + Messages.getString("TaskInspector.MatchesSummaryFinish");
				}
				names.add(shownName(selected, task) + " (" + date(task.getStart()) + " – " + date(task.getEnd()) + ")" + matchingBounds);
			}
		}
		return String.join("\n", names);
	}

	private String calendar(Task selected) {
		var calendar = selected.getEffectiveWorkCalendar();
		if (calendar == null) return Messages.getString("TaskInspector.ProjectCalendar");
		if (calendar instanceof WorkingCalendar workingCalendar)
			return calendar.getName() + "\n" + WorkingHoursDisplay.week(workingCalendar::getDerivedWeekDay);
		return calendar.getName();
	}

	private static String summaryConstraint(Task selected) {
		for (Task parent = selected.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask()) {
			if (isFixedConstraint(parent))
				return parent.getName() + ": " + constraintText(parent);
		}
		return Messages.getString("TaskInspector.NoneDetected");
	}

	/** The constraint and its date; only the name when the constraint has no date. */
	private static String constraintText(Task task) {
		return task.getConstraintDate() == 0 ? constraintName(task)
			: format("TaskInspector.ConstraintValue", constraintName(task), date(task.getConstraintDate()));
	}

	private static String constraintName(Task task) {
		return Messages.getString("ConstraintType." + task.getConstraintTypeKind());
	}

	private static boolean isFixedConstraint(Task task) {
		return task.getConstraintTypeKind() != com.microproject.schedule.ConstraintType.Kind.ASAP
			&& task.getConstraintTypeKind() != com.microproject.schedule.ConstraintType.Kind.ALAP;
	}

	private static String date(long value) {
		return value == 0 ? "—" : ScheduleDateDisplay.dateTime(value);
	}

	private static String formatDuration(Task task, long encodedMillis) {
		return ((DurationFormat) DurationFormat.getSignedInstance())
			.format(new Duration(encodedMillis), task.getProject().getDurationDefaults());
	}

	private static String format(String key, Object... values) {
		return MessageFormat.format(Messages.getString(key), values);
	}

	private void section(String heading, String text) {
		JTextArea body = new JTextArea(text);
		body.setEditable(false);
		body.setLineWrap(true);
		body.setWrapStyleWord(true);
		body.setOpaque(false);
		section(heading, body);
	}

	private void section(String heading, Component body) {
		JPanel block = new JPanel(new BorderLayout(0, 3)) {
			// The blocks keep their own height; spare height stays below the last one.
			@Override public Dimension getMaximumSize() {
				return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
			}
		};
		block.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		block.add(new JLabel(heading), BorderLayout.NORTH);
		block.add(body, BorderLayout.CENTER);
		block.setAlignmentX(Component.LEFT_ALIGNMENT);
		content.add(block);
	}

	/** Follows the width of the scroll pane, so that the texts wrap instead of running out of sight. */
	private static final class WidthTrackingPanel extends JPanel implements Scrollable {
		private static final long serialVersionUID = 1L;

		@Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction) { return 16; }
		@Override public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction) { return visible.height; }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }
		@Override public boolean getScrollableTracksViewportHeight() {
			return getParent() instanceof javax.swing.JViewport viewport && viewport.getHeight() > getPreferredSize().height;
		}
	}

	/** A button that may get narrower than its text; the tool tip then shows the whole text. */
	private static final class ShrinkingButton extends JButton {
		private static final long serialVersionUID = 1L;

		ShrinkingButton(String text) {
			super(text);
			ToolTipManager.sharedInstance().registerComponent(this);
		}

		@Override public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }

		@Override public String getToolTipText(MouseEvent event) {
			String tip = super.getToolTipText(event);
			return tip == null && getWidth() < getPreferredSize().width ? getText() : tip;
		}
	}

	/** A check box whose text wraps to the width that it gets instead of being cut off. */
	private static final class WrappingCheckBox extends JCheckBox {
		private static final long serialVersionUID = 1L;

		WrappingCheckBox(String text, boolean selected) {
			super("<html>" + text + "</html>", selected);
			getAccessibleContext().setAccessibleName(text);
		}

		@Override public Dimension getPreferredSize() {
			if (!(getClientProperty(BasicHTML.propertyKey) instanceof View view)) return super.getPreferredSize();
			view.setSize(view.getPreferredSpan(View.X_AXIS), 0);
			Dimension size = super.getPreferredSize();
			int available = getParent() == null ? 0 : getParent().getWidth();
			if (available <= 0 || size.width <= available) return size;
			view.setSize(available - (size.width - view.getPreferredSpan(View.X_AXIS)), 0);
			int height = (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS)) + getInsets().top + getInsets().bottom;
			return new Dimension(available, Math.max(size.height, height));
		}

		@Override public Dimension getMinimumSize() { return new Dimension(0, getPreferredSize().height); }
		@Override public Dimension getMaximumSize() { return getPreferredSize(); }
	}
}
