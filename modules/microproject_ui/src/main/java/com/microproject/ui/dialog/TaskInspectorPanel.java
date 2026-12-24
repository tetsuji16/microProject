/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.text.DateFormatSymbols;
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
import javax.swing.SwingConstants;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.model.task.ScheduleDiagnosticsService;
import com.microproject.model.task.Task;
import com.microproject.i18n.Messages;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Read-only, selection-following schedule facts for the selected task. */
public final class TaskInspectorPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final JPanel content = new JPanel();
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
		title.setText(selected.getName());
		title.setToolTipText(selected.getName());
		section(Messages.getString("TaskInspector.TaskDates"), date(selected.getStart()) + " – " + date(selected.getEnd()));
		section(Messages.getString("TaskInspector.ActualStartAssignments"), format("TaskInspector.ActualStartValue", date(selected.getActualStart())) + assignmentSummary(selected));
		section(Messages.getString("TaskInspector.LevelingDelay"), selected.getLevelingDelay() == 0
			? Messages.getString("TaskInspector.None") : formatDuration(selected, selected.getLevelingDelay()));
		section(Messages.getString("TaskInspector.Constraint"), format("TaskInspector.ConstraintValue",
			constraintName(selected), date(selected.getConstraintDate())));
		section(Messages.getString("TaskInspector.SummaryConstraint"), summaryConstraint(selected));
		section(Messages.getString("TaskInspector.Predecessors"), predecessorPanel(selected));
		section(Messages.getString("TaskInspector.Subtasks"), subtasks(selected));
		section(Messages.getString("TaskInspector.Calendar"), calendar(selected));
		JPanel mode = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
			mode.add(new JLabel(Messages.getString(selected.isManuallyScheduled()
				? "TaskInspector.ManualMode" : "TaskInspector.AutomaticMode")));
		if (selected.isManuallyScheduled()) {
			JButton automatic = new JButton(Messages.getString("TaskInspector.Automatic"));
			automatic.setEnabled(canMakeAutomatic.test(selected));
			automatic.addActionListener(event -> makeAutomatic.accept(selected));
			mode.add(automatic);
		}
		section(Messages.getString("TaskInspector.SchedulingMode"), mode);
		JCheckBox indicators = new JCheckBox(Messages.getString("TaskInspector.ShowIndicators"), !selected.isIgnoreWarnings());
		indicators.setName("taskInspectorShowIndicators");
		indicators.setEnabled(canIgnoreWarnings.test(selected));
		indicators.addActionListener(event -> {
			setIgnoreWarnings.accept(selected, !indicators.isSelected());
			indicators.setSelected(!selected.isIgnoreWarnings());
		});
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
				value.append("\n• ").append(assignment.getResourceName()).append(" — ")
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
			String shown = identity == null ? predecessor.getName() : predecessor.getName() + " (" + identity + ")";
			JButton link = new JButton(format("TaskInspector.PredecessorValue", shown,
				dependency.getDependencyKind(), formatDuration(selected, dependency.getLeadValue())));
			if (identity != null) {
				String full = predecessor.getName() + " (" + identity + ")";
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
			if (parent.getName() == null || parent.getName().isEmpty()) continue;
			if (path.length() > 0) path.insert(0, " › ");
			path.insert(0, parent.getName());
		}
		String wbs = predecessor.getWbs() == null ? "" : predecessor.getWbs();
		String text = format("TaskInspector.PredecessorIdentity", Long.toString(predecessor.getId()), wbs,
			path.length() == 0 ? Messages.getString("TaskInspector.TopLevel") : path.toString());
		String document = null;
		if (predecessor.isExternal()) document = predecessor.getExternalProjectFile();
		else if (predecessor.getOwningProject() != selected.getOwningProject() && predecessor.getOwningProject() != null)
			document = predecessor.getOwningProject().getName();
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
				names.add(task.getName() + " (" + date(task.getStart()) + " – " + date(task.getEnd()) + ")" + matchingBounds);
			}
		}
		return String.join("\n", names);
	}

	private String calendar(Task selected) {
		var calendar = selected.getEffectiveWorkCalendar();
		if (calendar == null) return Messages.getString("TaskInspector.ProjectCalendar");
		String[] days = new DateFormatSymbols().getShortWeekdays();
		StringBuilder details = new StringBuilder(calendar.getName());
		if (calendar instanceof WorkingCalendar workingCalendar) {
			for (int day = 0; day < 7; day++) {
				var workDay = workingCalendar.getDerivedWeekDay(day);
				String hours = workDay == null ? Messages.getString("TaskInspector.Inherit")
					: workDay.getWorkingHours() == null || !workDay.getWorkingHours().hasHours()
						? Messages.getString("TaskInspector.Nonworking") : workDay.getWorkingHours().toString();
				details.append("\n").append(days[day + 1]).append(": ").append(hours);
			}
		}
		return details.toString();
	}

	private static String summaryConstraint(Task selected) {
		for (Task parent = selected.getWbsParentTask(); parent != null; parent = parent.getWbsParentTask()) {
			if (isFixedConstraint(parent))
				return parent.getName() + ": " + constraintName(parent) + " — " + date(parent.getConstraintDate());
		}
		return Messages.getString("TaskInspector.NoneDetected");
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

	private void section(String heading, java.awt.Component body) {
		JPanel block = new JPanel(new BorderLayout(0, 3));
		block.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
		block.add(new JLabel(heading), BorderLayout.NORTH);
		block.add(body, BorderLayout.CENTER);
		content.add(block);
	}
}
