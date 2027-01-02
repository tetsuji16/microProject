/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.views;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.text.MessageFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import javax.swing.AbstractAction;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.ToolTipManager;

import com.microproject.schedule.ccpm.CriticalChainTrend;
import com.microproject.schedule.ccpm.CriticalChainTrend.Basis;
import com.microproject.schedule.ccpm.CriticalChainTrend.Sample;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.ThemeColor;
import com.microproject.ui.util.FlatUiSupport;

/** Read-only drawing of one plan generation: fever chart, steps by date or bars by completion. */
final class CriticalChainTrendChart extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final int LEFT = 64;
	private static final int RIGHT = 60;
	private static final int TOP = 24;
	private static final int BOTTOM = 40;
	private static final int ROW = 28;

	enum Mode { FEVER, DATE, TASK }

	private final Mode mode;
	private final Function<Sample, String> describe;
	private final Function<Sample, String> label;
	private final Function<Long, String> days;
	private final Function<Long, String> amount;
	private Consumer<Sample> listener = ignored -> { };
	private CriticalChainTrend trend;
	private List<CriticalChainTrend.Bucket> buckets = List.of();
	private boolean remainingDays;
	private Sample selected;

	/**
	 * @param describe all facts of a sample, for the tooltip and assistive technology
	 * @param label the short row label of a completion group
	 * @param days a signed number of working days with its unit
	 * @param amount an unsigned number of working days with its unit
	 */
	CriticalChainTrendChart(Mode mode, Function<Sample, String> describe, Function<Sample, String> label,
			Function<Long, String> days, Function<Long, String> amount) {
		this.mode = mode;
		this.describe = describe;
		this.label = label;
		this.days = days;
		this.amount = amount;
		setOpaque(true);
		setBackground(ThemeColor.of(CriticalChainBufferChartPanel::backgroundColor));
		setName("ccpm.trend." + mode.name().toLowerCase(java.util.Locale.ROOT));
		com.microproject.ui.util.LocaleOrientation.keepLeftToRight(this);
		setFocusable(true);
		ToolTipManager.sharedInstance().registerComponent(this);
		for (int key : new int[] {KeyEvent.VK_LEFT, KeyEvent.VK_UP, KeyEvent.VK_RIGHT, KeyEvent.VK_DOWN,
				KeyEvent.VK_HOME, KeyEvent.VK_END}) {
			KeyStroke stroke = KeyStroke.getKeyStroke(key, 0);
			getInputMap(WHEN_FOCUSED).put(stroke, stroke);
			getActionMap().put(stroke, new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) { navigate(key); }
			});
		}
		addFocusListener(new java.awt.event.FocusAdapter() {
			@Override public void focusGained(java.awt.event.FocusEvent event) { repaint(); }
			@Override public void focusLost(java.awt.event.FocusEvent event) { repaint(); }
		});
		addMouseListener(new MouseAdapter() {
			@Override public void mousePressed(MouseEvent event) {
				requestFocusInWindow();
				Sample hit = sampleAt(event.getX(), event.getY());
				if (hit != null) pick(hit);
			}
		});
	}

	void setSelectionListener(Consumer<Sample> value) { listener = value; }

	void show(CriticalChainTrend value, List<CriticalChainTrend.Bucket> dates, boolean inDays) {
		trend = value;
		buckets = dates;
		remainingDays = inDays;
		if (selected != null && !marks(getWidth(), getHeight()).containsKey(selected)) selected = null;
		int rows = mode == Mode.TASK && value != null ? value.reconstructed().size() : 0;
		setPreferredSize(new Dimension(560, mode == Mode.TASK ? TOP + BOTTOM + rows * ROW : 180));
		setMinimumSize(new Dimension(0, 120));
		updateAccessibleText();
		revalidate();
		repaint();
	}

	/** Selects without notifying, to follow a selection made elsewhere. */
	void select(Sample sample) {
		selected = sample;
		updateAccessibleText();
		Point mark = sample == null ? null : marks(getWidth(), getHeight()).get(sample);
		if (mark != null) scrollRectToVisible(new java.awt.Rectangle(0, mark.y - ROW, 1, ROW * 2));
		repaint();
	}

	Sample selected() { return selected; }

	/** Position of a drawn sample in this component, or null when this view does not draw it. */
	Point pointFor(Sample sample) { return marks(getWidth(), getHeight()).get(sample); }

	boolean hits(int x, int y) { return sampleAt(x, y) != null; }

	private void pick(Sample sample) {
		select(sample);
		listener.accept(sample);
	}

	private void navigate(int key) {
		List<Sample> drawn = new ArrayList<>(marks(getWidth(), getHeight()).keySet());
		if (drawn.isEmpty()) return;
		int index = drawn.indexOf(selected);
		int last = drawn.size() - 1;
		int target = switch (key) {
			case KeyEvent.VK_HOME -> 0;
			case KeyEvent.VK_END -> last;
			case KeyEvent.VK_LEFT, KeyEvent.VK_UP -> index < 0 ? last : Math.max(0, index - 1);
			default -> Math.min(last, index + 1);
		};
		pick(drawn.get(target));
	}

	private Sample sampleAt(int x, int y) {
		Sample result = null;
		double best = 14D * 14D;
		for (var mark : marks(getWidth(), getHeight()).entrySet()) {
			if (mode == Mode.TASK) {
				if (Math.abs(mark.getValue().y - y) <= ROW / 2) return mark.getKey();
				continue;
			}
			double distance = mark.getValue().distanceSq(x, y);
			if (distance <= best) {
				best = distance;
				result = mark.getKey();
			}
		}
		return result;
	}

	@Override public String getToolTipText(MouseEvent event) {
		Sample hit = sampleAt(event.getX(), event.getY());
		return hit == null ? null : describe.apply(hit);
	}

	private void updateAccessibleText() {
		String name = CcpmTrendStrings.text("view." + mode.name().toLowerCase(java.util.Locale.ROOT));
		getAccessibleContext().setAccessibleName(name);
		String text = selected == null ? CcpmTrendStrings.text("keys") : describe.apply(selected);
		getAccessibleContext().setAccessibleDescription(text);
	}

	// Geometry shared by painting, hit testing and keyboard navigation.

	private int plotWidth(int width) { return Math.max(1, width - LEFT - RIGHT); }
	private int plotHeight(int height) { return Math.max(1, height - TOP - BOTTOM); }

	private double top() {
		double max = remainingDays && mode == Mode.DATE ? trend.bufferMillis() / (double) trend.workingDayMillis() : 100D;
		if (remainingDays && mode == Mode.DATE) return Math.max(1D, max);
		for (Sample sample : trend.samples())
			if (sample.ratePercent() != null) max = Math.max(max, Math.ceil(sample.ratePercent() / 20D) * 20D);
		return max;
	}

	private double bottom() {
		if (!remainingDays || mode != Mode.DATE) return 0D;
		double min = 0D;
		for (Sample sample : trend.samples()) {
			Double value = value(sample);
			if (value != null) min = Math.min(min, Math.floor(value));
		}
		return min;
	}

	/** The plotted value: remaining working days (negative on overrun) or the consumption rate. */
	Double value(Sample sample) {
		if (!remainingDays || mode != Mode.DATE) return sample.ratePercent();
		if (sample.remainingMillis() == null) return null;
		long overrun = sample.overrunMillis() == null ? 0L : sample.overrunMillis();
		return (sample.remainingMillis() - overrun) / (double) trend.workingDayMillis();
	}

	private int y(double value, int height) {
		double low = bottom();
		return TOP + (int) Math.round((top() - value) / (top() - low) * plotHeight(height));
	}

	private int x(double progress, int width) {
		return LEFT + (int) Math.round(progress / 100D * plotWidth(width));
	}

	private long start() { return midnight(buckets.getFirst().start()); }
	private long end() { return midnight(buckets.getLast().end().plusDays(1)); }
	private static long midnight(LocalDate date) { return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(); }

	private int timeX(long time, int width) {
		return LEFT + (int) Math.round((double) (time - start()) / (end() - start()) * plotWidth(width));
	}

	private Map<Sample, Point> marks(int width, int height) {
		Map<Sample, Point> result = new LinkedHashMap<>();
		if (trend == null) return result;
		switch (mode) {
			case FEVER -> {
				for (Sample sample : trend.samples())
					if (sample.basis() != Basis.OBSERVED && sample.basis() != Basis.RETRACTED
							&& sample.progressPercent() != null && sample.ratePercent() != null)
						result.put(sample, new Point(x(sample.progressPercent(), width), y(sample.ratePercent(), height)));
			}
			case DATE -> {
				if (buckets.isEmpty()) return result;
				for (var bucket : buckets) {
					Sample sample = bucket.value();
					if (sample == null || value(sample) == null) continue;
					int middle = timeX((midnight(bucket.start()) + midnight(bucket.end().plusDays(1))) / 2, width);
					result.putIfAbsent(sample, new Point(middle, y(value(sample), height)));
				}
				if (trend.forecast() != null && value(trend.forecast()) != null)
					result.put(trend.forecast(), new Point(timeX(trend.forecast().time().toEpochMilli(), width),
						y(value(trend.forecast()), height)));
				for (Sample sample : trend.observations()) {
					// A retracted observation has no value left; it is marked on the time axis.
					if (sample.basis() == Basis.OBSERVED && value(sample) == null) continue;
					result.put(sample, new Point(timeX(sample.time().toEpochMilli(), width),
						sample.basis() == Basis.RETRACTED ? y(bottom(), height) : y(value(sample), height)));
				}
			}
			case TASK -> {
				int row = 0;
				for (Sample sample : trend.reconstructed())
					result.put(sample, new Point(width * 2 / 3, TOP + ROW * row++ + ROW / 2));
			}
		}
		return result;
	}

	/** A drawn connection; dashed when it leads to today's forecast. */
	record Segment(Point from, Point to, boolean forecast) { }

	/** The lines between fever points, broken at a missing measurement, or the dash to the dated forecast. */
	List<Segment> lines(int width, int height) {
		List<Segment> result = new ArrayList<>();
		Map<Sample, Point> marks = marks(width, height);
		if (mode == Mode.FEVER && trend != null) {
			Point previous = null;
			for (Sample sample : trend.samples()) {
				if (sample.basis() == Basis.OBSERVED || sample.basis() == Basis.RETRACTED) continue;
				Point point = marks.get(sample);
				if (previous != null && point != null)
					result.add(new Segment(previous, point, sample.basis() == Basis.FORECAST));
				previous = point;
			}
		} else if (mode == Mode.DATE && trend != null && marks.containsKey(trend.forecast())
				&& !trend.reconstructed().isEmpty()) {
			Sample last = trend.reconstructed().getLast();
			// Starts at the real completion time, not at the middle of its period, so it never runs
			// backwards. A forecast dated before the last completion is shown as a mark only.
			if (value(last) != null && !trend.forecast().time().isBefore(last.time()))
				result.add(new Segment(new Point(timeX(last.time().toEpochMilli(), width), y(value(last), height)),
					marks.get(trend.forecast()), true));
		}
		return result;
	}

	/** The overrun written in a completion row, or null without one. */
	String overrunText(Sample sample) {
		return sample.overrunMillis() == null || sample.overrunMillis() <= 0L ? null
			: "! " + MessageFormat.format(CcpmTrendStrings.text("note.overrun"), amount.apply(sample.overrunMillis()));
	}

	@Override protected void paintComponent(Graphics graphics) {
		Graphics2D g = (Graphics2D) graphics.create();
		try {
			g.setColor(getBackground());
			g.fillRect(0, 0, getWidth(), getHeight());
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setFont(FlatUiSupport.uiFont());
			Map<Sample, Point> marks = marks(getWidth(), getHeight());
			if (isFocusOwner()) {
				g.setColor(CriticalChainBufferChartPanel.textColor());
				g.setStroke(new BasicStroke(2F));
				g.drawRect(2, 2, getWidth() - 5, getHeight() - 5);
			}
			if (marks.isEmpty()) {
				g.setColor(CriticalChainBufferChartPanel.textColor());
				g.drawString(CcpmTrendStrings.text("empty"), 12, TOP + 12);
				return;
			}
			switch (mode) {
				case FEVER -> paintFever(g, marks);
				case DATE -> paintDates(g, marks);
				case TASK -> paintTasks(g, marks);
			}
			Point mark = selected == null ? null : marks.get(selected);
			if (mark != null) {
				g.setColor(CriticalChainBufferChartPanel.selectionColor());
				g.setStroke(new BasicStroke(2F));
				if (mode == Mode.TASK) g.drawRect(4, mark.y - ROW / 2 + 1, getWidth() - 9, ROW - 2);
				else g.drawOval(mark.x - 9, mark.y - 9, 18, 18);
			}
		} finally {
			g.dispose();
		}
	}

	private static Color seriesColor() {
		return CriticalChainBufferChartPanel.isDark() ? MicroProjectTheme.tokens().accentColor() : new Color(34, 94, 168);
	}

	private void paintFever(Graphics2D g, Map<Sample, Point> marks) {
		int width = getWidth();
		int height = getHeight();
		var zones = CriticalChainBufferChartPanel.Zone.values();
		double[][] lines = {{0D, 0D}, {CriticalChainBufferChartPanel.GREEN_INTERCEPT, CriticalChainBufferChartPanel.GREEN_SLOPE},
			{CriticalChainBufferChartPanel.AMBER_INTERCEPT, CriticalChainBufferChartPanel.AMBER_SLOPE}, {top(), 0D}};
		String[] names = {"ccpm.bufferChartGreen", "ccpm.bufferChartAmber", "ccpm.bufferChartRed"};
		for (int i = 0; i < zones.length; i++) {
			Path2D zone = new Path2D.Double();
			zone.moveTo(LEFT, y(lines[i][0], height));
			zone.lineTo(x(100D, width), y(lines[i][0] + lines[i][1] * 100D, height));
			zone.lineTo(x(100D, width), y(lines[i + 1][0] + lines[i + 1][1] * 100D, height));
			zone.lineTo(LEFT, y(lines[i + 1][0], height));
			zone.closePath();
			g.setColor(CriticalChainBufferChartPanel.zoneColor(zones[i]));
			g.fill(zone);
			g.setColor(CriticalChainBufferChartPanel.textColor());
			g.setStroke(new BasicStroke(1F));
			g.draw(zone);
			// The zone is named, so its colour is not the only signal.
			String name = com.microproject.ui.dialog.UsabilityStrings.text(names[i]);
			int labelY = (y(lines[i][0] + lines[i][1] * 100D, height) + y(lines[i + 1][0] + lines[i + 1][1] * 100D, height)) / 2;
			// The top zone is only a sliver at the right, so its name sits where it is tall.
			boolean topZone = i == zones.length - 1;
			g.drawString(name, topZone ? LEFT + 8 : x(100D, width) - g.getFontMetrics().stringWidth(name) - 6,
				topZone ? y(top(), height) + g.getFontMetrics().getAscent() + 3 : labelY + 4);
		}
		paintRateAxis(g);
		for (int value = 0; value <= 100; value += 20) {
			g.drawString(value + "%", x(value, width) - 10, TOP + plotHeight(height) + 16);
		}
		g.drawString(CcpmTrendStrings.text("axis.chain"), LEFT, height - 8);
		g.setColor(seriesColor());
		for (Segment line : lines(width, height)) {
			g.setStroke(line.forecast() ? dashed() : new BasicStroke(2F));
			g.drawLine(line.from().x, line.from().y, line.to().x, line.to().y);
		}
		marks.forEach((sample, point) -> paintMark(g, sample, point));
	}

	private void paintDates(Graphics2D g, Map<Sample, Point> marks) {
		int width = getWidth();
		int height = getHeight();
		paintRateAxis(g);
		var format = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT);
		String first = format.format(buckets.getFirst().start());
		String last = format.format(buckets.getLast().end());
		g.drawString(first, LEFT, TOP + plotHeight(height) + 16);
		g.drawString(last, LEFT + plotWidth(width) - g.getFontMetrics().stringWidth(last), TOP + plotHeight(height) + 16);
		g.setColor(seriesColor());
		g.setStroke(new BasicStroke(2F));
		Integer previous = null;
		for (var bucket : buckets) {
			Double value = bucket.value() == null ? null : value(bucket.value());
			if (value == null) {
				previous = null;
				continue;
			}
			int left = timeX(midnight(bucket.start()), width);
			int level = y(value, height);
			if (previous != null) g.drawLine(left, previous, left, level);
			g.drawLine(left, level, timeX(midnight(bucket.end().plusDays(1)), width), level);
			previous = level;
		}
		for (Segment line : lines(width, height)) {
			g.setStroke(dashed());
			g.drawLine(line.from().x, line.from().y, line.to().x, line.to().y);
		}
		marks.forEach((sample, point) -> paintMark(g, sample, point));
	}

	private void paintRateAxis(Graphics2D g) {
		int width = getWidth();
		int height = getHeight();
		boolean inDays = remainingDays && mode == Mode.DATE;
		g.setColor(CriticalChainBufferChartPanel.textColor());
		g.setStroke(new BasicStroke(1F));
		g.drawLine(LEFT, TOP, LEFT, TOP + plotHeight(height));
		g.drawLine(LEFT, y(bottom(), height), LEFT + plotWidth(width), y(bottom(), height));
		double step = Math.max(inDays ? 1D : 20D, Math.ceil((top() - bottom()) / 5D));
		for (double value = bottom(); value <= top(); value += step) {
			String text = inDays ? Long.toString(Math.round(value)) : Math.round(value) + "%";
			g.drawString(text, LEFT - 8 - g.getFontMetrics().stringWidth(text), y(value, height) + 4);
		}
		g.drawString(CcpmTrendStrings.text(inDays ? "axis.remaining" : "axis.rate"), 8, 14);
		// The limit of the buffer: beyond it the plan date is missed.
		double limit = inDays ? 0D : 100D;
		g.setStroke(dashed());
		g.drawLine(LEFT, y(limit, height), LEFT + plotWidth(width), y(limit, height));
		g.drawString(CcpmTrendStrings.text("limit"), LEFT + plotWidth(width) + 4, y(limit, height) + 4);
		g.setStroke(new BasicStroke(1F));
	}

	private static BasicStroke dashed() {
		return new BasicStroke(1.5F, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10F, new float[] {6F, 4F}, 0F);
	}

	/** Each basis has its own shape; overrun adds a warning sign. */
	private void paintMark(Graphics2D g, Sample sample, Point p) {
		g.setStroke(new BasicStroke(1.5F));
		g.setColor(seriesColor());
		switch (sample.basis()) {
			case RECONSTRUCTED -> g.fillOval(p.x - 4, p.y - 4, 9, 9);
			case FORECAST -> {
				Path2D diamond = new Path2D.Double();
				diamond.moveTo(p.x, p.y - 7);
				diamond.lineTo(p.x + 7, p.y);
				diamond.lineTo(p.x, p.y + 7);
				diamond.lineTo(p.x - 7, p.y);
				diamond.closePath();
				g.draw(diamond);
			}
			case OBSERVED -> {
				g.setColor(CriticalChainBufferChartPanel.textColor());
				g.drawRect(p.x - 5, p.y - 5, 10, 10);
				if (sample.otherBaseline()) g.drawString("?", p.x + 8, p.y + 4);
			}
			case RETRACTED -> {
				g.setColor(CriticalChainBufferChartPanel.textColor());
				g.drawLine(p.x - 5, p.y - 5, p.x + 5, p.y + 5);
				g.drawLine(p.x - 5, p.y + 5, p.x + 5, p.y - 5);
			}
		}
		if (sample.overrunMillis() != null && sample.overrunMillis() > 0L) {
			g.setColor(CriticalChainBufferChartPanel.textColor());
			g.drawString("!", p.x - 2, p.y - 9);
		}
	}

	private void paintTasks(Graphics2D g, Map<Sample, Point> marks) {
		int width = getWidth();
		int labelWidth = width * 2 / 5;
		int centre = labelWidth + (width - labelWidth) / 2;
		long widest = trend.bufferMillis();
		for (Sample sample : trend.reconstructed())
			if (sample.changeMillis() != null) widest = Math.max(widest, Math.abs(sample.changeMillis()));
		int span = Math.max(1, (width - labelWidth) / 2 - 56);
		FontMetrics metrics = g.getFontMetrics();
		g.setColor(CriticalChainBufferChartPanel.textColor());
		g.drawString(CcpmTrendStrings.text("recovery"), labelWidth, 16);
		String consumption = CcpmTrendStrings.text("consumption");
		g.drawString(consumption, width - metrics.stringWidth(consumption) - 12, 16);
		g.drawLine(centre, TOP, centre, TOP + ROW * marks.size());
		for (var mark : marks.entrySet()) {
			Sample sample = mark.getKey();
			int middle = mark.getValue().y;
			java.awt.Graphics clipped = g.create(0, middle - ROW / 2, labelWidth - 6, ROW);
			clipped.setColor(CriticalChainBufferChartPanel.textColor());
			clipped.setFont(g.getFont());
			clipped.drawString(label.apply(sample), 8, ROW / 2 + 4);
			clipped.dispose();
			Long change = sample.changeMillis();
			String text = change == null ? "—" : days.apply(change);
			int bar = change == null || widest <= 0L ? 0 : (int) Math.round(span * (Math.abs(change) / (double) widest));
			boolean recovery = change != null && change < 0L;
			int left = recovery ? centre - bar : centre;
			if (bar > 0) {
				g.setColor(seriesColor());
				if (recovery) {
					// Recovery is hatched, consumption solid: direction and sign repeat the difference.
					g.drawRect(left, middle - 8, bar, 16);
					java.awt.Graphics2D hatch = (java.awt.Graphics2D) g.create(left, middle - 8, bar, 16);
					for (int x = -16; x < bar; x += 6) hatch.drawLine(x, 16, x + 16, 0);
					hatch.dispose();
				} else g.fillRect(left, middle - 8, bar, 16);
			}
			g.setColor(CriticalChainBufferChartPanel.textColor());
			g.drawString(text, recovery ? left - metrics.stringWidth(text) - 6 : centre + bar + 6, middle + 4);
			// Written on the side of the axis the bar leaves free.
			String overrun = overrunText(sample);
			if (overrun != null)
				g.drawString(overrun, recovery ? centre + 6 : centre - metrics.stringWidth(overrun) - 6, middle + 4);
		}
	}
}
