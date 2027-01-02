/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.util.Map;
import java.util.stream.Collectors;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.view.CcpmNavigationStrings;
import com.microproject.ui.view.CcpmTaskMarks;
import com.microproject.ui.view.spreadsheet.SpreadSheet;

/**
 * Reason, delay and next actions of the task selected in the management sheet, and the temporary
 * marks of the related rows. Always one line high, so selecting a row never moves the sheet.
 */
final class CcpmSelectionDetails extends JPanel {
	private static final long serialVersionUID = 1L;
	private final transient Project project;
	private final SpreadSheet sheet;
	private final JLabel line = new JLabel();
	private final JButton assign = button("assign");
	private final JButton network = button("network");
	private transient CriticalChainManagementSnapshot snapshot;

	CcpmSelectionDetails(Project project, SpreadSheet sheet, Runnable changeAssignment, Runnable showNetwork) {
		super(new BorderLayout(6, 0));
		this.project = project;
		this.sheet = sheet;
		setName("ccpm.selection");
		setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 8, 0, 4));
		line.setName("ccpm.selection.reason");
		line.setMinimumSize(new java.awt.Dimension(0, 0));
		assign.addActionListener(event -> changeAssignment.run());
		network.addActionListener(event -> showNetwork.run());
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 4, 2));
		actions.add(assign);
		actions.add(network);
		add(line, BorderLayout.CENTER);
		add(actions, BorderLayout.LINE_END);
		com.microproject.ui.util.LocaleOrientation.follow(this);
		sheet.getSelectionModel().addListSelectionListener(event -> {
			if (!event.getValueIsAdjusting()) refresh();
		});
		refresh();
	}

	private static JButton button(String key) {
		JButton button = new JButton(CcpmNavigationStrings.text("details." + key));
		button.setName("ccpm.selection." + key);
		button.setMnemonic(CcpmNavigationStrings.text("details." + key + ".mnemonic").charAt(0));
		return button;
	}

	/** The analysis shown by the sheet; null leaves the management view and clears the marks. */
	void show(CriticalChainManagementSnapshot value) {
		snapshot = value;
		refresh();
	}

	private void refresh() {
		var node = snapshot == null ? null : sheet.singleSelectedNode();
		NormalTask task = node != null && node.getImpl() instanceof NormalTask normal && !normal.isSummary() ? normal : null;
		var row = task == null ? null : snapshot.rows().get(task.getUniqueId());
		String text = CcpmNavigationStrings.text("details.none");
		Map<Long,CcpmTaskMarks.Kind> marks = Map.of();
		if (row != null) {
			Long delay = row.signedPlanDifferenceMillis();
			String reason = row.actionableReason() != null ? row.actionableReason() : task.getCcpmManagementStatus();
			text = CcpmNavigationStrings.text("details.line", reason,
				delay == null ? "—" : (delay > 0L ? "+" : "") + UsabilityStrings.ccpmDuration(delay));
			var chain = snapshot.rows().values().stream().filter(CriticalChainManagementSnapshot.Row::criticalChain)
				.map(CriticalChainManagementSnapshot.Row::taskId).collect(Collectors.toSet());
			marks = CcpmTaskMarks.of(project, task.getUniqueId(), chain, row.competingTaskIds());
		}
		line.setText(text);
		line.setToolTipText(text);
		assign.setEnabled(row != null && !project.isReadOnly());
		network.setEnabled(row != null);
		sheet.putClientProperty("ccpm.marks", marks);
		sheet.repaint();
	}
}
