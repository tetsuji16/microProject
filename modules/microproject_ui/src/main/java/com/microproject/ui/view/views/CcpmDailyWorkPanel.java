/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.text.MessageFormat;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;

import com.microproject.model.task.Project;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Assignee;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Row;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Reason;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.Snapshot;
import com.microproject.schedule.ccpm.CriticalChainDailyWorkService.State;

/** Read-only, dated recommendations. Closing the dialog leaves the originating sheet alone. */
final class CcpmDailyWorkPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private final Snapshot snapshot;
	private final JComboBox<Owner> filter = new JComboBox<>();
	private final JTabbedPane tabs = new JTabbedPane();
	private record Owner(Long id, String label, boolean unassigned) {
		@Override public String toString() { return label; }
		boolean includes(Row r) {
			return unassigned ? r.assignees().isEmpty() : id == null || r.assignees().stream().anyMatch(a -> a.id() == id);
		}
	}

	static CcpmDailyWorkPanel forDocument(Project viewed, Snapshot source) {
		if (!PrivacyDisplayMode.isMasked(viewed)) return new CcpmDailyWorkPanel(source);
		var visible = source.rows().stream().map(row -> new Row(row.taskId(),
			PrivacyDisplayMode.taskName(viewed, row.taskId(), row.name()),
			row.assignees().stream().map(a -> new Assignee(a.id(), PrivacyDisplayMode.resourceName(viewed, a.id(), a.name()))).toList(),
			row.state(), row.tier(), row.reasons(), row.priority(), row.fixedFinish())).toList();
		return new CcpmDailyWorkPanel(new Snapshot(source.day(), visible));
	}

	private CcpmDailyWorkPanel(Snapshot snapshot) {
		super(new BorderLayout(6, 6));
		this.snapshot = snapshot;
		var header = new JPanel(new FlowLayout(FlowLayout.LEADING));
		var date = new JLabel(MessageFormat.format(text("date"), snapshot.day().format(
			DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))));
		date.setName("ccpm.daily.date");
		header.add(date);
		var label = new JLabel(text("owner"));
		label.setLabelFor(filter);
		header.add(label);
		filter.setName("ccpm.daily.owner");
		filter.addItem(new Owner(null, text("all"), false));
		if (snapshot.rows().stream().anyMatch(row -> row.assignees().isEmpty()))
			filter.addItem(new Owner(null, text("unassigned"), true));
		snapshot.rows().stream().flatMap(r -> r.assignees().stream()).distinct()
			.sorted(Comparator.comparing(Assignee::name).thenComparingLong(Assignee::id))
			.forEach(a -> filter.addItem(new Owner(a.id(), a.name() + " [" + a.id() + "]", false)));
		header.add(filter);
		add(header, BorderLayout.PAGE_START);
		tabs.setName("ccpm.daily.tabs");
		for (String page : List.of("today", "adjust", "done")) {
			var table = new JTable();
			table.setName("ccpm.daily." + page);
			table.setFillsViewportHeight(true);
			table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
			var scroll = new JScrollPane(table);
			scroll.setPreferredSize(new Dimension(700, 265));
			tabs.addTab(text(page), scroll);
		}
		add(tabs, BorderLayout.CENTER);
		filter.addActionListener(e -> refresh());
		refresh();
	}

	private void refresh() {
		var owner = (Owner) filter.getSelectedItem();
		for (int i = 0; i < tabs.getTabCount(); i++) {
			final int index = i;
			var selected = snapshot.rows().stream().filter(r -> owner == null || owner.includes(r))
				.filter(r -> switch (index) {
					case 0 -> r.state() == State.ACTIVE || r.state() == State.READY;
					case 1 -> r.state() == State.ADJUST;
					default -> r.state() == State.DONE;
				}).toList();
			var table = (JTable) ((JScrollPane) tabs.getComponentAt(i)).getViewport().getView();
			table.setModel(new Items(selected, i == 0));
			int[] widths = {65, 180, 150, 115, 425};
			for (int column = 0; column < widths.length; column++)
				table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
		}
	}

	private static final class Items extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private final List<Row> rows;
		private final boolean ranked;
		private static final List<String> COLUMNS = List.of("rank", "task", "owner", "state", "why");

		Items(List<Row> rows, boolean ranked) { this.rows = rows; this.ranked = ranked; }
		@Override public int getRowCount() { return rows.size(); }
		@Override public int getColumnCount() { return COLUMNS.size(); }
		@Override public String getColumnName(int column) { return text(COLUMNS.get(column)); }
		@Override public Object getValueAt(int row, int column) {
			var r = rows.get(row);
			return switch (column) {
				case 0 -> ranked ? Integer.toString(row + 1) : "—";
				case 1 -> r.name() + " [" + r.taskId() + "]";
				case 2 -> r.assignees().isEmpty() ? text("unassigned") : r.assignees().stream()
					.map(a -> a.name() + " [" + a.id() + "]").collect(Collectors.joining(", "));
				case 3 -> r.state() == State.READY && r.reasons().stream().anyMatch(k ->
					k == Reason.UNASSIGNED
					|| k == Reason.UNKNOWN_CAPACITY
					|| k == Reason.FORECAST_LEAD)
					? text("state.provisional") : text("state." + r.state());
				default -> {
					String reasons = r.reasons().stream().map(k -> text("reason." + k))
						.collect(Collectors.joining(" · "));
					yield ranked ? text("tier." + r.tier()) + (reasons.isEmpty() ? "" : " · " + reasons)
						: reasons.isEmpty() ? "—" : reasons;
				}
			};
		}
	}
	private static String text(String key) { return CcpmManagementPanel.label("daily." + key); }
}
