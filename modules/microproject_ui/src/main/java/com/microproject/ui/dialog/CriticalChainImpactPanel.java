/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.BorderLayout;
import java.text.MessageFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.microproject.model.task.Task;
import com.microproject.schedule.ccpm.CriticalChainService.Analysis;

/** Current analysis only: a merge start delay is not a contribution to the finish delay. */
final class CriticalChainImpactPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final JComboBox<Entry> tasks = new JComboBox<>();
	private final JLabel summary;
	private JButton network;
	private final JButton jump = new JButton(UsabilityStrings.text("ccpm.impact.jump"));

	void selectTask(Task task) {
		for (int i = 0; i < tasks.getItemCount(); i++)
			if (tasks.getItemAt(i).task() == task) tasks.setSelectedIndex(i);
	}
	void enableNavigation(boolean enabled) {
		tasks.setEnabled(enabled);
		jump.setEnabled(enabled && tasks.getItemCount() > 0);
		if (network != null) network.setEnabled(enabled && tasks.getItemCount() > 0);
	}
	void networkAction(Predicate<Task> open) {
		network = new JButton(UsabilityStrings.text("ccpm.navigation.network"));
		network.setName("ccpm.navigation.network");
		network.addActionListener(event -> {
			if (!(tasks.getSelectedItem() instanceof Entry entry) || !open.test(entry.task()))
				summary.setText(UsabilityStrings.text("ccpm.impact.hidden"));
		});
		add(network, BorderLayout.SOUTH);
		enableNavigation(true);
	}

	private record Entry(Task task, String label) {
		@Override public String toString() { return label; }
	}

	CriticalChainImpactPanel(Analysis analysis, Map<Long, Long> baselineStarts, List<Task> candidates,
			Predicate<Task> reveal) {
		super(new BorderLayout(6, 2));
		String finish = MessageFormat.format(UsabilityStrings.text("ccpm.impact.finish"),
			UsabilityStrings.ccpmDuration(analysis.projectBuffer().consumedMillis()));
		summary = new JLabel(finish);
		summary.setToolTipText(finish);
		add(summary, BorderLayout.NORTH);
		var byId = new HashMap<Long, Task>();
		for (Task task : candidates) byId.put(task.getUniqueId(), task);
		tasks.setPrototypeDisplayValue(new Entry(null, "M".repeat(24)));
		tasks.getAccessibleContext().setAccessibleName(UsabilityStrings.text("ccpm.impact.tasks"));
		for (Long id : analysis.criticalTaskIds()) {
			Task task = byId.get(id);
			if (task == null) continue;
			var buffer = analysis.feedingBuffers().get(id);
			String detail = buffer == null ? UsabilityStrings.text("ccpm.impact.related")
				: baselineStarts.getOrDefault(id, 0L) <= 0L || task.getStart() <= 0L ? UsabilityStrings.text("ccpm.impact.unknown")
				: MessageFormat.format(UsabilityStrings.text("ccpm.impact.merge"),
					UsabilityStrings.ccpmDuration(buffer.consumedMillis()));
			tasks.addItem(new Entry(task, detail + " · #" + id + " " + task.getName()));
		}
		if (tasks.getItemCount() == 0) return;
		tasks.addActionListener(event -> {
			summary.setText(finish);
			tasks.setToolTipText(String.valueOf(tasks.getSelectedItem()));
		});
		tasks.setToolTipText(String.valueOf(tasks.getSelectedItem()));
		jump.addActionListener(event -> {
			if (!(tasks.getSelectedItem() instanceof Entry entry) || !reveal.test(entry.task()))
				summary.setText(UsabilityStrings.text("ccpm.impact.hidden"));
		});
		add(tasks, BorderLayout.CENTER);
		add(jump, BorderLayout.LINE_END);
	}
}
