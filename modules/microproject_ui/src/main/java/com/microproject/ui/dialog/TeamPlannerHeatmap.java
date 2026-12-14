/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.Color;
import java.awt.Graphics2D;
import java.text.NumberFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourcePeriodUtilization;
import com.microproject.model.resource.ResourcePeriodUtilization.Usage;
import com.microproject.ui.util.ScheduleDateDisplay;

/** Visible, on-demand cells only; invalidated when the document/format is reloaded. */
final class TeamPlannerHeatmap {
	private record Period(ResourcePeriodUtilization row, long start, long end) {}
	private final Map<Resource,ResourcePeriodUtilization> rows = new IdentityHashMap<>();
	private final Map<Period,Usage> cells = new LinkedHashMap<>(64, .75f, true) {
		@Override protected boolean removeEldestEntry(Map.Entry<Period,Usage> e) { return size() > 2048; }
	};
	void clear() { rows.clear(); cells.clear(); }
	Usage cell(Resource resource, long start, long end) {
		var row = rows.computeIfAbsent(resource, ResourcePeriodUtilization::new);
		return cells.computeIfAbsent(new Period(row, start, end), k -> row.period(start, end));
	}
	static String state(Usage u) {
		return UsabilityStrings.text("team.util." + u.state().name().toLowerCase(java.util.Locale.ROOT));
	}
	static String value(Usage u) {
		if (u.state() == ResourcePeriodUtilization.State.UNKNOWN) return "?";
		if (u.capacityMillis() == 0) return u.workMillis() > 0 ? "!" : "–";
		var fmt = NumberFormat.getPercentInstance();
		fmt.setMaximumFractionDigits(1);
		String percent = fmt.format((double)u.workMillis() / u.capacityMillis());
		// A rounded 100% must never hide a slight excess or shortfall.
		if (percent.equals(fmt.format(1D)) && u.workMillis() != u.capacityMillis())
			return (u.workMillis() > u.capacityMillis() ? ">" : "<") + percent;
		return percent;
	}
	static String describe(Resource r, long start, long end, Usage u) {
		return UsabilityStrings.text("team.util.label") + ": " + com.microproject.model.resource.TeamPlannerService.displayName(r) + " · " + ScheduleDateDisplay.dateTime(start) + " – " + ScheduleDateDisplay.dateTime(end)
			+ " · " + value(u) + " · " + state(u);
	}
	static void paint(Graphics2D g, Usage u, int x, int y, int width, int height) {
		Color bg = switch(u.state()) {
			case IDLE -> new Color(0xe4ebef);
			case UNDER -> new Color(0xbce6ca);
			case AT -> new Color(0x82c6e2);
			case OVER, BOOKED_CLOSED -> new Color(0xffbead);
			case CLOSED, UNKNOWN -> new Color(0xe5dfd2);
		};
		g.setColor(bg);
		g.fillRect(x, y, width, height);
		g.setColor(new Color(0x18252a));
		var fm = g.getFontMetrics();
		String value = value(u);
		String full = value + " " + state(u);
		String label = fm.stringWidth(full) + 4 <= width ? full : value;
		if (fm.stringWidth(label) + 2 > width) label = switch (u.state()) {
			case OVER, BOOKED_CLOSED -> "!";
			case AT -> "=";
			case UNDER -> "<";
			case IDLE -> "0";
			case CLOSED -> "–";
			case UNKNOWN -> "?";
		};
		if (fm.stringWidth(label) + 2 <= width)
			g.drawString(label, x + 1, y + (height - fm.getHeight()) / 2 + fm.getAscent());
	}
}
