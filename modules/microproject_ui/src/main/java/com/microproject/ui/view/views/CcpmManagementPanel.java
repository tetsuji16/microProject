/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.FlowLayout;
import java.text.MessageFormat;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;

import com.microproject.model.task.Project;
import com.microproject.schedule.ccpm.CriticalChainService;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;

import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.schedule.ccpm.CriticalChainManagementSnapshot;
import com.microproject.ui.view.spreadsheet.CcpmTaskFilterMode;

/** Compact, non-modal controls and status summary for the CCPM task table. */
final class CcpmManagementPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final JLabel summary = new JLabel();
	private final JLabel hint = new JLabel();
	private final JButton today = new JButton();
	private final JButton columns = new JButton();
	private final JButton reset = new JButton();
	private final JButton refresh = new JButton();
	private final JButton plan = new JButton();
	private final JButton network = new JButton();
	private final JButton history = new JButton();
	private final JComboBox<CcpmTaskFilterMode> filter = new JComboBox<>(CcpmTaskFilterMode.values());
	private final Consumer<CcpmTaskFilterMode> filterChanged;
	private final Runnable chooseColumns;
	private final Runnable resetColumns;
	private final Runnable completeToday;
	private final Runnable refreshAnalysis;
	private final Runnable tryPlan;
	private final Runnable showNetwork;
	private final Runnable showHistory;
	private final Runnable dismissHint;

	CcpmManagementPanel(Project project, Consumer<CcpmTaskFilterMode> filterChanged, Runnable chooseColumns,
			Runnable resetColumns, Runnable completeToday, Runnable refreshAnalysis, Runnable tryPlan,
			Runnable showNetwork, Runnable showHistory, Runnable dismissHint) {
		this.filterChanged = filterChanged;
		this.chooseColumns = chooseColumns;
		this.resetColumns = resetColumns;
		this.completeToday = completeToday;
		this.refreshAnalysis = refreshAnalysis;
		this.tryPlan = tryPlan;
		this.showNetwork = showNetwork;
		this.showHistory = showHistory;
		this.dismissHint = dismissHint;
		setLayout(new java.awt.BorderLayout(0, 2));
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 2));
		JPanel guidance = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
		com.microproject.ui.util.LocaleOrientation.follow(this);
		summary.setName("ccpm.management");
		today.setName("ccpm.today");
		refresh.setName("ccpm.refresh");
		plan.setName("ccpm.plan");
		network.setName("ccpm.network");
		history.setName("ccpm.history");
		columns.setName("ccpm.columns");
		reset.setName("ccpm.reset");
		filter.setName("ccpm.filter");
		today.setText(label("today"));
		columns.setText(label("columns"));
		reset.setText(label("reset"));
		refresh.setText(label("refresh"));
		plan.setText(label("plan"));
		network.setText(label("network"));
		history.setText(label("history"));
		hint.setText(label("hint"));
		hint.setName("ccpm.management.hint");
		add(summary, java.awt.BorderLayout.PAGE_START);
		JButton estimate = new JButton(label("estimateAction"));
		estimate.setName("ccpm.estimate");
		estimate.addActionListener(event -> estimate(project));
		actions.add(today);
		JButton dailyWork = new JButton(label("daily.title"));
		dailyWork.setName("ccpm.daily.open");
		dailyWork.addActionListener(e -> {
			var snapshot = com.microproject.schedule.ccpm.CriticalChainDailyWorkService.capture(project);
			javax.swing.JOptionPane.showMessageDialog(this, CcpmDailyWorkPanel.forDocument(project, snapshot),
				label("daily.title"), javax.swing.JOptionPane.PLAIN_MESSAGE);
		});
		dailyWork.setEnabled(project != null);
		actions.add(dailyWork);
		actions.add(estimate);
		actions.add(plan);
		actions.add(history);
		actions.add(refresh);
		actions.add(network);
		actions.add(columns);
		actions.add(reset);
		actions.add(new JLabel(label("filter")));
		actions.add(filter);
		var scroll = new javax.swing.JScrollPane(actions, javax.swing.JScrollPane.VERTICAL_SCROLLBAR_NEVER,
			javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
		scroll.setBorder(null);
		scroll.setMinimumSize(new java.awt.Dimension(0, actions.getPreferredSize().height));
		add(scroll, java.awt.BorderLayout.CENTER);
		guidance.add(hint);
		add(guidance, java.awt.BorderLayout.PAGE_END);
		JButton closeHint = new JButton(UsabilityStrings.text("common.close", "Close"));
		closeHint.setName("ccpm.management.hint.close");
		closeHint.addActionListener(event -> {
			guidance.setVisible(false);
			closeHint.setVisible(false);
			if (dismissHint != null) dismissHint.run();
		});
		guidance.add(closeHint);
		today.addActionListener(event -> { if (completeToday != null) completeToday.run(); });
		refresh.addActionListener(event -> { if (refreshAnalysis != null) refreshAnalysis.run(); });
		plan.addActionListener(event -> { if (tryPlan != null) tryPlan.run(); });
		network.addActionListener(event -> { if (showNetwork != null) showNetwork.run(); });
		history.addActionListener(event -> { if (showHistory != null) showHistory.run(); });
		columns.addActionListener(event -> { if (chooseColumns != null) chooseColumns.run(); });
		reset.addActionListener(event -> { if (resetColumns != null) resetColumns.run(); });
		filter.addActionListener(event -> {
			if (filterChanged != null && filter.getSelectedItem() instanceof CcpmTaskFilterMode mode)
				filterChanged.accept(mode);
		});
		filter.setRenderer((list, value, index, selected, focused) -> {
			JLabel label = new JLabel(filterText(value));
			if (selected) {
				label.setOpaque(true);
				label.setBackground(list.getSelectionBackground());
				label.setForeground(list.getSelectionForeground());
			}
			return label;
		});
		refreshSummary((String) null);
	}

	void refreshSummary(String value) {
		summary.setText(value == null || value.isBlank()
			? label("noPlan")
			: value);
	}

	void setHint(String value) {
		hint.setText(value == null ? "" : value);
		hint.getParent().setVisible(value != null && !value.isBlank());
	}

	void setWritable(boolean writable) {
		today.setEnabled(writable);
		plan.setEnabled(writable);
	}

	void setFilter(CcpmTaskFilterMode mode) {
		if (filter.getSelectedItem() != mode) filter.setSelectedItem(mode == null ? CcpmTaskFilterMode.ALL : mode);
	}

	void refreshSummary(CriticalChainManagementSnapshot snapshot) {
		if (snapshot == null) {
			refreshSummary((String) null);
			return;
		}
		var value = snapshot.summary();
		String generation = value.generationId();
		String state = value.applied() ? format("applied", generation == null ? "—" : generation.substring(0, 8))
			: label("noPlan");
		String buffer = value.bufferPlannedMillis() == null || value.bufferPlannedMillis() <= 0
			? label("noBuffer") : format("buffer", duration(value.bufferRemainingMillis()),
				duration(value.bufferPlannedMillis()), percent(value.bufferConsumptionPercent()));
		String overrun = value.overrunMillis() == null || value.overrunMillis() <= 0 ? ""
			: " · " + format("overrun", duration(value.overrunMillis()));
		String warning = value.warning() == null || value.warning().isBlank() ? "" : "  ⚠ " + value.warning();
		String current = state + " · " + format("completed", value.completedTaskCount()) + " · "
			+ format("progress", percent(value.progressPercent())) + " · " + format("due", dateText(value.baselineFinishMillis()))
			+ " · " + format("forecast", dateText(value.forecastFinishMillis())) + " · " + buffer + overrun;
		refreshSummary(current + " · " + format("reconstructed", percent(value.reconstructedConsumptionRatio())) + warning);
		summary.setToolTipText(summary.getText());
	}

	private void estimate(Project project) {
		if (project == null) return;
		var service = new CriticalChainService();
		var settings = service.findSettings(project);
		var trial = settings == null ? new CriticalChainService.Settings() : settings.copy();
		trial.setEnabled(true);
		try {
			var analysis = service.appliedAnalysis(project, service.prepareProposal(project, null, trial));
			String message = format("trial", analysis.criticalTaskIds().size(), duration(analysis.projectBufferMillis()));
			var snapshot = CriticalChainManagementSnapshot.current(project);
			if (snapshot == null || snapshot.rows().values().stream().noneMatch(row -> row.resourceConflictAssessed()))
				message += " · " + label("unassessed");
			refreshSummary(message);
			summary.setToolTipText(message);
		} catch (IllegalArgumentException | IllegalStateException unavailable) {
			refreshSummary(label("noPlan") + " · " + unavailable.getMessage());
		}
	}

	static String label(String key) {
		return java.util.ResourceBundle.getBundle("com.microproject.ui.view.views.CcpmManagement").getString(key);
	}

	private static String format(String key, Object... args) {
		return MessageFormat.format(label(key), args);
	}

	private static String duration(Long millis) {
		return millis == null ? "—" : UsabilityStrings.ccpmDuration(millis);
	}

	private static String percent(Double value) {
		return value == null || !Double.isFinite(value) ? "—" : Math.round(value * 100D) + "%";
	}

	private static String dateText(Long millis) {
		return millis == null || millis == 0L ? "—" : DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
			.withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(millis));
	}

	private static String filterText(CcpmTaskFilterMode mode) {
		String suffix = mode == null ? "all" : switch (mode) {
			case ALL -> "all";
			case CRITICAL_CHAIN -> "criticalChain";
			case ACTIONABLE -> "actionable";
			case CONFLICTS -> "conflicts";
			case UNFINISHED -> "unfinished";
		};
		return label("filter." + suffix);
	}

	static List<String> initialFieldIds() {
		return com.microproject.schedule.ccpm.CriticalChainManagementFields.DEFAULT_TASK_FIELD_IDS;
	}
}
