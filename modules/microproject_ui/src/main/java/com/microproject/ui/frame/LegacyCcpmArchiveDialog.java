// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.frame;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.text.MessageFormat;
import java.time.Duration;
import java.util.Locale;
import java.util.ResourceBundle;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.table.DefaultTableModel;

import com.microproject.exchange.LegacyCcpmAggregatePreview.Snapshot;
import com.microproject.ui.util.PopupDialogSupport;

/** Lists only surviving raw values. No project, Save action, or calculations are installed. */
final class LegacyCcpmArchiveDialog {
	private LegacyCcpmArchiveDialog() { }

	static void show(Component owner, Snapshot snapshot) {
		PopupDialogSupport.showMessageDialog(owner, content(snapshot), text("title"), JOptionPane.WARNING_MESSAGE);
	}

	static JPanel content(Snapshot snapshot) {
		JPanel content = new JPanel(new BorderLayout(0, 8));
		content.setName("legacyCcpmArchivePreview");
		var notice = new JTextArea(text("notice"), 3, 56);
		notice.setEditable(false);
		notice.setLineWrap(true);
		notice.setWrapStyleWord(true);
		notice.setOpaque(false);
		content.add(notice, BorderLayout.NORTH);
		var tabs = new JTabbedPane();
		Object[][] assignments = snapshot.assignments().stream().map(row -> new Object[] {
			row.id(), row.taskId(), row.resourceId(), row.units(),
			"8".equals(row.contourCode()) ? text("unknown") : row.contourCode(),
			duration(row.work()), duration(row.actual()), duration(row.remaining())
		}).toArray(Object[][]::new);
		tabs.addTab(text("assignments"), table("legacyCcpmArchiveAssignments", assignments,
			"id", "taskId", "resourceId", "units", "distribution", "total", "actual", "remaining"));
		Object[][] calendars = snapshot.calendars().stream().map(row -> new Object[] {
			row.id(), row.name(), row.day(), row.from(), row.until()
		}).toArray(Object[][]::new);
		tabs.addTab(text("calendars"), table("legacyCcpmArchiveCalendars", calendars,
			"id", "calendar", "day", "from", "until"));
		tabs.setPreferredSize(new Dimension(710, 270));
		content.add(tabs, BorderLayout.CENTER);
		var project = new JLabel(MessageFormat.format(text("project"), snapshot.projectName(), snapshot.projectCalendarId()));
		project.putClientProperty("html.disable", Boolean.TRUE);
		content.add(project, BorderLayout.SOUTH);
		content.setBorder(BorderFactory.createEmptyBorder(0, 0, 2, 0));
		return content;
	}

	private static JScrollPane table(String name, Object[][] rows, String... keys) {
		var columns = java.util.Arrays.stream(keys).map(LegacyCcpmArchiveDialog::text).toArray(String[]::new);
		var table = new JTable(new DefaultTableModel(rows, columns) {
			@Override public boolean isCellEditable(int row, int column) { return false; }
		});
		table.setName(name);
		table.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);
		table.setFillsViewportHeight(true);
		return new JScrollPane(table);
	}

	private static String duration(Duration value) {
		return value == null ? text("omitted") : String.format(Locale.ROOT, "%d:%02d:%02d",
			value.toHours(), value.toMinutesPart(), value.toSecondsPart());
	}

	private static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings").getString("legacyArchive." + key);
	}
}
