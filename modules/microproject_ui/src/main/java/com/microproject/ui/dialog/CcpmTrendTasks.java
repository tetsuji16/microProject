/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Consumer;

import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;

import com.microproject.model.task.Project;
import com.microproject.model.task.Task;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.ui.view.CcpmNavigationStrings;
import com.microproject.ui.view.TaskNavigationIdentity;

/** Opens the tasks behind a trend point: one directly, several or renamed ones only by choice. */
final class CcpmTrendTasks {
	private final Component parent;
	private final Project project;
	/** Replaced by tests, which cannot answer the modal chooser; null means cancelled. */
	BiFunction<List<TaskNavigationIdentity.Lookup>, List<String>, TaskNavigationIdentity.Lookup> chooser = this::choose;

	CcpmTrendTasks(Component parent, Project project) {
		this.parent = parent;
		this.project = project;
	}

	/** @param frozen task ids with the names the plan froze, in the order they are listed */
	void show(Map<Long,String> frozen, Consumer<Task> reveal, Consumer<String> reason) {
		var choices = new ArrayList<TaskNavigationIdentity.Lookup>();
		var unavailable = new ArrayList<String>();
		frozen.forEach((id, name) -> {
			var found = TaskNavigationIdentity.lookUp(project, id, name);
			if (found.task() != null) choices.add(found);
			else unavailable.add(CcpmNavigationStrings.text("unavailable." + found.availability(), String.valueOf(id),
				PrivacyDisplayMode.taskName(project, id, name)));
		});
		if (choices.isEmpty()) {
			reason.accept(String.join(" ", unavailable));
			return;
		}
		var chosen = choices.size() == 1 && unavailable.isEmpty()
			&& choices.get(0).availability() == TaskNavigationIdentity.Availability.AVAILABLE
			? choices.get(0) : chooser.apply(choices, unavailable);
		if (chosen != null) reveal.accept(chosen.task());
	}

	String describe(TaskNavigationIdentity.Lookup choice) {
		String text = "#" + choice.id() + " " + PrivacyDisplayMode.taskName(project, choice.task());
		return choice.availability() != TaskNavigationIdentity.Availability.RENAMED ? text : text + " \u2014 "
			+ CcpmNavigationStrings.text("choose.renamed", PrivacyDisplayMode.taskName(project, choice.id(), choice.frozenName()));
	}

	private TaskNavigationIdentity.Lookup choose(List<TaskNavigationIdentity.Lookup> choices, List<String> unavailable) {
		var list = new JList<>(choices.stream().map(this::describe).toArray(String[]::new));
		list.setName("ccpm.trend.choose");
		list.getAccessibleContext().setAccessibleName(CcpmNavigationStrings.text("choose.message"));
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setSelectedIndex(0);
		list.setVisibleRowCount(Math.min(8, choices.size()));
		list.addAncestorListener(new AncestorListener() {
			@Override public void ancestorAdded(AncestorEvent event) { list.requestFocusInWindow(); }
			@Override public void ancestorRemoved(AncestorEvent event) { }
			@Override public void ancestorMoved(AncestorEvent event) { }
		});
		var content = new JPanel(new BorderLayout(0, 4));
		content.add(new JLabel(CcpmNavigationStrings.text("choose.message")), BorderLayout.NORTH);
		content.add(new JScrollPane(list), BorderLayout.CENTER);
		if (!unavailable.isEmpty()) {
			var reasons = new JPanel(new GridLayout(0, 1));
			for (String text : unavailable) reasons.add(new JLabel(text));
			content.add(reasons, BorderLayout.SOUTH);
		}
		int answer = PopupDialogSupport.showConfirmDialog(parent, content, CcpmNavigationStrings.text("choose.title"),
			JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
		return answer == JOptionPane.OK_OPTION && list.getSelectedIndex() >= 0 ? choices.get(list.getSelectedIndex()) : null;
	}
}
