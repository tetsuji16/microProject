/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.MessageFormat;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableModel;

import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.schedule.ccpm.CriticalChainReplay;
import com.microproject.schedule.ccpm.CriticalChainService;
import com.microproject.schedule.ccpm.CriticalChainTrend;
import com.microproject.schedule.ccpm.CriticalChainTrend.Sample;
import com.microproject.ui.privacy.PrivacyDisplayMode;

/**
 * The recorded-observation chart next to three read-only views of one plan generation: fever chart
 * over fixed critical-chain progress, values by date and changes by completed tasks.
 */
public final class CriticalChainTrendViews extends JPanel {
	private static final long serialVersionUID = 1L;

	private final Project project;
	private final JTabbedPane tabs = new JTabbedPane();
	private final JComboBox<CriticalChainTrend.Generation> generations = new JComboBox<>();
	private final JComboBox<String> period = new JComboBox<>();
	private final JComboBox<String> unit = new JComboBox<>();
	/** Why the whole reconstruction of the chosen generation is incomplete, if it is. */
	private final JLabel incomplete = new JLabel();
	private final List<View> views = new ArrayList<>();
	private Runnable tabListener = () -> { };
	private Consumer<Map<Long,String>> taskActivationListener = ignored -> { };
	private final JButton show = new JButton(CcpmTrendStrings.text("show"));
	private final JLabel showReason = new JLabel();
	private final JPanel showRow = new JPanel(new BorderLayout(6, 0));
	private CriticalChainService.Buffer current;
	private CriticalChainTrend trend;
	/** The data changed since the plan views were built; replaying waits until one of them is shown. */
	private boolean stale;
	private boolean updating;

	/** One chart with the accessible table holding the same facts. */
	private final class View extends JPanel {
		private static final long serialVersionUID = 1L;
		private final CriticalChainTrendChart chart;
		private final DefaultTableModel model;
		private final JTable table;
		private List<Sample> rows = List.of();

		private View(CriticalChainTrendChart.Mode mode, JComponent controls) {
			super(new BorderLayout(0, 2));
			String key = mode.name().toLowerCase(Locale.ROOT);
			chart = new CriticalChainTrendChart(mode, CriticalChainTrendViews.this::describe,
				sample -> time(sample) + "  " + tasks(sample), CriticalChainTrendViews.this::signedDays,
				CriticalChainTrendViews.this::amount);
			model = new DefaultTableModel(columns(), 0) {
				private static final long serialVersionUID = 1L;
				@Override public boolean isCellEditable(int row, int column) { return false; }
			};
			table = new JTable(model);
			table.setName("ccpm.trend." + key + ".table");
			table.getAccessibleContext().setAccessibleName(CcpmTrendStrings.text("view." + key));
			table.getAccessibleContext().setAccessibleDescription(CcpmTrendStrings.text("units"));
			table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
			table.getTableHeader().setReorderingAllowed(false);
			table.getSelectionModel().addListSelectionListener(event -> {
				if (updating || event.getValueIsAdjusting()) return;
				int row = table.getSelectedRow();
				Sample sample = row < 0 ? null : rows.get(table.convertRowIndexToModel(row));
				chart.select(sample);
				updateShow();
			});
			chart.setSelectionListener(sample -> {
				selectRow(sample);
				updateShow();
			});
			// Selecting only reports; moving the task sheet always takes a double click, Enter or the button.
			for (JComponent source : new JComponent[] {table, chart}) {
				source.addMouseListener(new java.awt.event.MouseAdapter() {
					@Override public void mouseClicked(java.awt.event.MouseEvent event) {
						// Empty space keeps the earlier selection, which must not open.
						boolean onSample = source == chart ? chart.hits(event.getX(), event.getY())
							: table.rowAtPoint(event.getPoint()) >= 0;
						if (onSample && event.getClickCount() == 2 && javax.swing.SwingUtilities.isLeftMouseButton(event)) activate();
					}
				});
				source.getInputMap().put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "ccpm.show");
				source.getActionMap().put("ccpm.show", new javax.swing.AbstractAction() {
					private static final long serialVersionUID = 1L;
					@Override public void actionPerformed(java.awt.event.ActionEvent event) { activate(); }
				});
			}
			JPanel head = new JPanel(new BorderLayout());
			JLabel legend = new JLabel(CcpmTrendStrings.text("legend." + key));
			legend.setToolTipText(CcpmTrendStrings.text("legend." + key) + " " + CcpmTrendStrings.text("units"));
			legend.setMinimumSize(new java.awt.Dimension(0, legend.getPreferredSize().height));
			if (controls != null) head.add(controls, BorderLayout.NORTH);
			head.add(legend, BorderLayout.SOUTH);
			add(head, BorderLayout.NORTH);
			// Fever and date charts always fit; only the task bars grow with the plan and scroll.
			JScrollPane values = new JScrollPane(table);
			values.setPreferredSize(new java.awt.Dimension(560, table.getRowHeight() * 5));
			values.setMinimumSize(new java.awt.Dimension(0, table.getRowHeight() * 4));
			JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
				mode == CriticalChainTrendChart.Mode.TASK ? new JScrollPane(chart) : chart, values);
			split.setResizeWeight(0.8D);
			split.setBorder(null);
			add(split, BorderLayout.CENTER);
		}

		private void selectRow(Sample sample) {
			int index = sample == null ? -1 : rows.indexOf(sample);
			updating = true;
			if (index < 0) table.clearSelection();
			else {
				int row = table.convertRowIndexToView(index);
				table.setRowSelectionInterval(row, row);
				table.scrollRectToVisible(table.getCellRect(row, 0, true));
			}
			updating = false;
		}

		private void fill(List<Sample> values) {
			updating = true;
			rows = values;
			model.setRowCount(0);
			for (Sample sample : values) model.addRow(cells(sample));
			updating = false;
		}
	}

	public CriticalChainTrendViews(Project project, JComponent recordedChart) {
		super(new BorderLayout(0, 2));
		this.project = project;
		setName("ccpm.trend");

		period.setName("ccpm.trend.period");
		for (String key : new String[] {"period.day", "period.week", "period.month"}) period.addItem(CcpmTrendStrings.text(key));
		unit.setName("ccpm.trend.unit");
		for (String key : new String[] {"unit.rate", "unit.days"}) unit.addItem(CcpmTrendStrings.text(key));
		period.addActionListener(event -> redraw());
		unit.addActionListener(event -> redraw());
		JPanel dates = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
		dates.add(labelled("period", period));
		dates.add(period);
		dates.add(labelled("unit", unit));
		dates.add(unit);

		tabs.setName("ccpm.trend.tabs");
		tabs.addTab(CcpmTrendStrings.text("view.recorded"), recordedChart);
		for (var mode : CriticalChainTrendChart.Mode.values()) {
			View view = new View(mode, mode == CriticalChainTrendChart.Mode.DATE ? dates : null);
			views.add(view);
			tabs.addTab(CcpmTrendStrings.text("view." + mode.name().toLowerCase(Locale.ROOT)), view);
		}
		for (int index = 0; index < tabs.getTabCount(); index++)
			tabs.setMnemonicAt(index, java.awt.event.KeyEvent.VK_1 + index);

		generations.setName("ccpm.trend.generation");
		generations.setRenderer(new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;
			@Override public java.awt.Component getListCellRendererComponent(JList<?> list, Object value, int index,
					boolean selected, boolean focused) {
				return super.getListCellRendererComponent(list,
					value instanceof CriticalChainTrend.Generation generation ? title(generation) : value,
					index, selected, focused);
			}
		});
		generations.addActionListener(event -> {
			if (!updating) rebuild();
		});
		JPanel choice = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
		choice.add(labelled("generation", generations));
		choice.add(generations);
		incomplete.setName("ccpm.trend.incomplete");
		incomplete.setMinimumSize(new java.awt.Dimension(0, 0));
		incomplete.setVisible(false);
		JPanel top = new JPanel(new BorderLayout());
		top.add(choice, BorderLayout.NORTH);
		top.add(incomplete, BorderLayout.SOUTH);
		add(top, BorderLayout.NORTH);
		add(tabs, BorderLayout.CENTER);
		show.setName("ccpm.trend.show");
		show.setMnemonic(CcpmTrendStrings.mnemonic("show.mnemonic"));
		show.addActionListener(event -> activate());
		showReason.setName("ccpm.trend.show.reason");
		showReason.setMinimumSize(new java.awt.Dimension(0, 0));
		showRow.add(showReason, BorderLayout.CENTER);
		showRow.add(show, BorderLayout.LINE_END);
		add(showRow, BorderLayout.SOUTH);
		showRow.setVisible(false);
		tabs.addChangeListener(event -> {
			if (!showingRecorded() && stale) rebuild();
			updateShow();
			generations.setEnabled(!showingRecorded());
			showIncomplete();
			tabListener.run();
		});
		generations.setEnabled(false);
		com.microproject.ui.util.LocaleOrientation.follow(this);
	}

	private static JLabel labelled(String key, JComponent field) {
		JLabel label = new JLabel(CcpmTrendStrings.text(key));
		label.setDisplayedMnemonic(CcpmTrendStrings.mnemonic(key + ".mnemonic"));
		label.setLabelFor(field);
		field.getAccessibleContext().setAccessibleName(CcpmTrendStrings.text(key));
		return label;
	}

	/** Receives the tasks of an explicitly opened point, bar or row: ids with the names the plan froze. */
	public void setTaskActivationListener(Consumer<Map<Long,String>> listener) {
		taskActivationListener = listener == null ? ignored -> { } : listener;
	}

	private Sample selectedSample() {
		return showingRecorded() ? null : views.get(tabs.getSelectedIndex() - 1).chart.selected();
	}

	private void updateShow() {
		showRow.setVisible(!showingRecorded());
		Sample sample = selectedSample();
		boolean available = sample != null && !sample.taskIds().isEmpty();
		show.setEnabled(available);
		// Observations and the forecast were never tied to tasks.
		String reason = available ? " " : sample == null ? CcpmTrendStrings.text("show.choose")
			: CcpmTrendStrings.text(sample.basis() == CriticalChainTrend.Basis.FORECAST ? "show.forecast" : "show.observed");
		showReason.setText(reason);
		showReason.setToolTipText(reason.isBlank() ? null : reason);
		show.getAccessibleContext().setAccessibleDescription(reason);
	}

	private void activate() {
		Sample sample = selectedSample();
		if (sample == null || sample.taskIds().isEmpty()) return;
		var tasks = new LinkedHashMap<Long,String>();
		for (Long id : sample.taskIds()) tasks.put(id, trend.taskNames().getOrDefault(id, ""));
		taskActivationListener.accept(tasks);
	}

	/** Runs when the user moves between the recorded chart and the plan views. */
	public void setTabListener(Runnable listener) {
		tabListener = listener == null ? () -> { } : listener;
	}

	/** True while the recorded-observation chart, the only one that accepts retraction, is shown. */
	public boolean showingRecorded() { return tabs.getSelectedIndex() == 0; }

	/** Rereads the plan generations; the buffer is null when today's value cannot be measured. */
	public void reload(CriticalChainService.Buffer buffer) {
		current = buffer;
		var selected = (CriticalChainTrend.Generation) generations.getSelectedItem();
		var model = new DefaultComboBoxModel<CriticalChainTrend.Generation>();
		for (var generation : CriticalChainTrend.generations(project)) model.addElement(generation);
		updating = true;
		generations.setModel(model);
		for (int index = 0; selected != null && index < model.getSize(); index++)
			if (model.getElementAt(index).id().equals(selected.id())) generations.setSelectedIndex(index);
		updating = false;
		stale = true;
		if (!showingRecorded()) rebuild();
	}

	public void refreshPrivacyDisplay() {
		redraw();
	}

	private void rebuild() {
		var generation = (CriticalChainTrend.Generation) generations.getSelectedItem();
		// A selection belongs to its generation.
		if (trend != null && (generation == null || !trend.generation().id().equals(generation.id())))
			views.forEach(view -> view.chart.select(null));
		stale = false;
		trend = generation == null ? null : CriticalChainTrend.of(project, generation.id(), current, Instant.now(),
			CalendarOption.getInstance().getMillisPerDay(), ZoneId.systemDefault());
		redraw();
	}

	private void redraw() {
		boolean inDays = unit.getSelectedIndex() == 1;
		var length = CriticalChainTrend.Period.values()[Math.max(0, period.getSelectedIndex())];
		DayOfWeek firstDay = WeekFields.of(Locale.getDefault(Locale.Category.FORMAT)).getFirstDayOfWeek();
		var buckets = trend == null ? List.<CriticalChainTrend.Bucket>of() : trend.buckets(length, firstDay);
		for (View view : views) {
			var mode = CriticalChainTrendChart.Mode.values()[views.indexOf(view)];
			List<Sample> rows = trend == null ? List.of() : switch (mode) {
				case DATE -> trend.samples();
				case TASK -> trend.reconstructed();
				case FEVER -> {
					var result = new ArrayList<>(trend.reconstructed());
					if (trend.forecast() != null) result.add(trend.forecast());
					yield result;
				}
			};
			Sample selected = view.chart.selected();
			view.fill(rows);
			view.chart.show(trend, buckets, inDays);
			Sample kept = selected == null ? null
				: rows.stream().filter(row -> samePoint(row, selected)).findFirst().orElse(null);
			view.selectRow(kept);
			view.chart.select(kept);
		}
		showIncomplete();
		updateShow();
	}

	private void showIncomplete() {
		boolean show = !showingRecorded() && trend != null && trend.missing() != null;
		String text = show ? missingText(trend.missing()) : "";
		// A plan applied by a version that did not keep it has a baseline but no generation to replay.
		if (!showingRecorded() && trend == null && new CriticalChainService().findBaseline(project) != null)
			text = CcpmTrendStrings.text("note.noPlanKept");
		incomplete.setText(text);
		incomplete.setToolTipText(text.isEmpty() ? null : text);
		incomplete.setVisible(!text.isEmpty());
	}

	private static String missingText(CriticalChainReplay.Missing missing) {
		String text = CcpmTrendStrings.text("missing." + missing.reason().name());
		if (missing.taskId() != null) text += " (#" + missing.taskId() + ")";
		return MessageFormat.format(CcpmTrendStrings.text("note.missing"), text);
	}

	/** The same point after a reload; values may have changed, and the forecast is dated anew each time. */
	private static boolean samePoint(Sample first, Sample second) {
		return first.basis() == second.basis() && first.taskIds().equals(second.taskIds())
			&& (first.basis() == CriticalChainTrend.Basis.FORECAST || Objects.equals(first.time(), second.time()));
	}

	private String title(CriticalChainTrend.Generation generation) {
		return MessageFormat.format(CcpmTrendStrings.text(generation.active() ? "generation.active" : "generation.archived"),
			DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneOffset.UTC)
				.format(Instant.ofEpochMilli(generation.startMillis())),
			generation.id().toString().substring(0, 8));
	}

	private static Object[] columns() {
		return new Object[] {CcpmTrendStrings.text("column.time"), CcpmTrendStrings.text("column.tasks"),
			CcpmTrendStrings.text("column.basis"), CcpmTrendStrings.text("column.consumed"),
			CcpmTrendStrings.text("column.remaining"), CcpmTrendStrings.text("column.change"),
			CcpmTrendStrings.text("column.rate"), CcpmTrendStrings.text("column.note")};
	}

	private Object[] cells(Sample sample) {
		return new Object[] {time(sample), tasks(sample),
			CcpmTrendStrings.text("basis." + sample.basis().name().toLowerCase(Locale.ROOT)),
			amount(sample.consumedMillis()), amount(sample.remainingMillis()),
			sample.changeMillis() == null ? "—" : signedDays(sample.changeMillis()),
			sample.ratePercent() == null ? "—" : Math.round(sample.ratePercent()) + "%", note(sample)};
	}

	private String describe(Sample sample) {
		Object[] columns = columns();
		Object[] cells = cells(sample);
		StringBuilder text = new StringBuilder();
		for (int index = 0; index < cells.length; index++) {
			if (cells[index].toString().isEmpty()) continue;
			if (!text.isEmpty()) text.append(" · ");
			text.append(columns[index]).append(": ").append(cells[index]);
		}
		return text.toString();
	}

	private static String time(Sample sample) {
		return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(ZoneOffset.UTC).format(sample.time());
	}

	private String tasks(Sample sample) {
		return sample.taskIds().stream()
			.map(id -> "#" + id + " " + PrivacyDisplayMode.taskName(project, id, trend.taskNames().getOrDefault(id, "")))
			.collect(Collectors.joining(", "));
	}

	private String amount(Long millis) {
		return millis == null ? "—" : MessageFormat.format(CcpmTrendStrings.text("days"), number(millis, "0.##"));
	}

	private String signedDays(Long millis) {
		return MessageFormat.format(CcpmTrendStrings.text("days"), number(millis, millis == 0L ? "0.##" : "+0.##;-0.##"));
	}

	private String number(long millis, String pattern) {
		return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.getDefault(Locale.Category.FORMAT)))
			.format(millis / (double) trend.workingDayMillis());
	}

	private String note(Sample sample) {
		List<String> notes = new ArrayList<>();
		if (sample.overrunMillis() != null && sample.overrunMillis() > 0L)
			notes.add(MessageFormat.format(CcpmTrendStrings.text("note.overrun"), amount(sample.overrunMillis())));
		if (sample.otherBaseline()) notes.add(CcpmTrendStrings.text("note.otherBaseline"));
		if (sample.basis() == CriticalChainTrend.Basis.RETRACTED)
			notes.add(MessageFormat.format(CcpmTrendStrings.text("note.retracted"), sample.retractionReason()));
		else if (sample.missing() != null) notes.add(missingText(sample.missing()));
		return String.join("; ", notes);
	}
}
