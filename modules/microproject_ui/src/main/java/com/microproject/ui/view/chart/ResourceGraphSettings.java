/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view.chart;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.TexturePaint;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.microproject.model.assignment.TimeDistributedConstants;
import com.microproject.ui.dialog.CalendarViewSettings.TextStyle;
import com.microproject.ui.dialog.ViewSettingsState;

/**
 * Display choices of the Resource Graph that the Resource Graph Format tab edits: which value the
 * graph plots, how each of the four bar-style items is drawn, value labels, the availability line,
 * gridlines and the text style. The state is saved with the view workspace as a plain text blob.
 */
public final class ResourceGraphSettings implements ViewSettingsState {
	/** The values the Graph command can plot, in the order of the Microsoft Project gallery. */
	public enum GraphType {
		PEAK_UNITS, WORK, CUMULATIVE_WORK, OVERALLOCATION, PERCENT_ALLOCATION, REMAINING_AVAILABILITY,
		COST, CUMULATIVE_COST, WORK_AVAILABILITY, UNIT_AVAILABILITY;

		/** Resource bundle key of the display name. */
		public String messageKey() {
			return "ResourceGraph.type." + name();
		}

		/** Whether this graph plots the work of the resources, and not only what exceeds the availability. */
		boolean plotsAllocated() {
			return this != OVERALLOCATION;
		}

		boolean plotsOverallocated() {
			return switch (this) {
				case PEAK_UNITS, WORK, CUMULATIVE_WORK, OVERALLOCATION, PERCENT_ALLOCATION -> true;
				default -> false;
			};
		}

		boolean plotsAvailabilityLine() {
			return plotsOverallocated() && this != OVERALLOCATION;
		}
	}

	/** How one bar-style item is drawn (the ShowAs setting of ResourceGraphBarStyles). */
	public enum ShowAs {
		/** Stepped filled bars, one per timescale interval. */
		BAR,
		/** Filled area joining the interval values. */
		AREA,
		/** Thin stepped outline. */
		STEP,
		/** Line joining the interval values. */
		LINE,
		/** Heavy stepped outline. */
		STEP_LINE,
		DO_NOT_SHOW
	}

	/** Fill patterns of a bar style. */
	public enum Pattern {
		SOLID, DOTS, HORIZONTAL, VERTICAL, DIAGONAL_UP, DIAGONAL_DOWN, CROSS_HATCH;

			/** Distance between two diagonal strokes; divides the tile size so the tiles join seamlessly. */
	private static final int HATCH_SPACING = 4;

	/** The paint of this pattern in the given colour. */
		public Paint paint(Color color) {
			if (this == SOLID)
				return color;
			int size = 8;
			BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = image.createGraphics();
			try {
				g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 70));
				g.fillRect(0, 0, size, size);
				g.setColor(color);
				switch (this) {
					case DOTS -> {
						g.fillRect(1, 1, 2, 2);
						g.fillRect(5, 5, 2, 2);
					}
					case HORIZONTAL -> g.fillRect(0, 3, size, 2);
					case VERTICAL -> g.fillRect(3, 0, 2, size);
					case DIAGONAL_UP -> {
						for (int i = -size; i < size; i += HATCH_SPACING)
							g.drawLine(i, size, i + size, 0);
					}
					case DIAGONAL_DOWN -> {
						for (int i = -size; i < size; i += HATCH_SPACING)
							g.drawLine(i, 0, i + size, size);
					}
					case CROSS_HATCH -> {
						g.fillRect(0, 3, size, 2);
						g.fillRect(3, 0, 2, size);
					}
					default -> { }
				}
			} finally {
				g.dispose();
			}
			return new TexturePaint(image, new Rectangle(0, 0, size, size));
		}
	}

	/** The four items of ResourceGraphBarStyles: Overallocated/Allocated for the filtered resources and for the resource. */
	public enum Item {
		OVERALLOCATED_FILTERED(ShowAs.STEP_LINE, 0xC00000),
		ALLOCATED_FILTERED(ShowAs.BAR, 0x70AD47),
		OVERALLOCATED_RESOURCE(ShowAs.DO_NOT_SHOW, 0xC00000),
		ALLOCATED_RESOURCE(ShowAs.BAR, 0x5B9BD5);

		private final BarStyle defaultStyle;

		/** The chart field whose theme color this item has until the user chooses another. */
		private Object field() {
			return switch (this) {
				case OVERALLOCATED_FILTERED, OVERALLOCATED_RESOURCE -> TimeDistributedConstants.OVERALLOCATED;
				case ALLOCATED_FILTERED -> TimeDistributedConstants.THIS_PROJECT;
				case ALLOCATED_RESOURCE -> TimeDistributedConstants.SELECTED;
			};
		}

		boolean isOverallocated() {
			return field() == TimeDistributedConstants.OVERALLOCATED;
		}

		Item(ShowAs showAs, int rgb) {
			defaultStyle = new BarStyle(showAs, rgb, Pattern.SOLID);
		}

		public BarStyle defaultStyle() {
			return defaultStyle;
		}

		/** Resource bundle key of the display name. */
		public String messageKey() {
			return "ResourceGraph.item." + name();
		}
	}

	/** Shape, colour and pattern of one item. */
	public record BarStyle(ShowAs showAs, int rgb, Pattern pattern) {
		public BarStyle {
			if (showAs == null)
				showAs = ShowAs.BAR;
			if (pattern == null)
				pattern = Pattern.SOLID;
			rgb &= 0xFFFFFF;
		}
	}

	private GraphType graphType = GraphType.PEAK_UNITS;
	private final Map<Item, BarStyle> styles = new EnumMap<>(Item.class);
	/** Largest text size the Text Styles dialog offers; 0 means the automatic size. */

	private boolean showValues;
	/** Percentage by which bar-style items overlap within a timescale interval. */
	private int percentBarOverlap = 100;
	private boolean showAvailabilityLine = true;
	private boolean horizontalGridlines = true;
	private boolean verticalGridlines;
	private TextStyle textStyle = TextStyle.DEFAULT;

	public GraphType getGraphType() { return graphType; }
	public void setGraphType(GraphType type) { graphType = type == null ? GraphType.PEAK_UNITS : type; }

	/** Whether the item still has its default color, which follows the theme. */
	public boolean isDefaultColor(Item item) {
		return getStyle(item).rgb() == item.defaultStyle().rgb();
	}

	/** Color the item is drawn in: the user's choice, or the theme's color for the default. */
	public Color getDisplayColor(Item item) {
		return isDefaultColor(item) ? ChartHelper.getColorForField(item.field()) : new Color(getStyle(item).rgb());
	}

	/** The item that a legend entry stands for, or null for the availability line. */
	private static Item legendItem(Object entry) {
		if (entry instanceof Item item)
			return item;
		for (Item item : new Item[] { Item.ALLOCATED_FILTERED, Item.ALLOCATED_RESOURCE })
			if (item.field().equals(entry))
				return item;
		return null;
	}

	/** Color of the item that a legend entry stands for. */
	Color getDisplayColor(Object entry) {
		Item item = legendItem(entry);
		return item == null ? ChartHelper.getColorForField(entry) : getDisplayColor(item);
	}

	/** Whether the legend entry stands for something drawn as a line. */
	boolean isLine(Object entry) {
		Item item = legendItem(entry);
		return item == null || ResourceGraphChart.isLineOnly(getStyle(item).showAs());
	}

	/** Whether the legend entry stands for something drawn as a dashed line. */
	boolean isDashed(Object entry) {
		Item item = legendItem(entry);
		return item != null && ResourceGraphChart.isDashed(item, getStyle(item).showAs());
	}

	/** The legend entries of what the graph draws now: those of the given fields, then the overallocations. */
	Object[] legendEntries(Object[] fields) {
		List<Object> entries = new ArrayList<>();
		for (Object field : fields) {
			Item item = legendItem(field);
			if (item == null ? showAvailabilityLine && graphType.plotsAvailabilityLine()
					: graphType.plotsAllocated() && isShown(item))
				entries.add(field);
		}
		for (Item item : Item.values())
			if (item.isOverallocated() && graphType.plotsOverallocated() && isShown(item))
				entries.add(item);
		return entries.toArray();
	}

	private boolean isShown(Item item) {
		return getStyle(item).showAs() != ShowAs.DO_NOT_SHOW;
	}

	public BarStyle getStyle(Item item) {
		BarStyle style = styles.get(item);
		return style == null ? item.defaultStyle() : style;
	}

	public void setStyle(Item item, BarStyle style) {
		if (style == null || style.equals(item.defaultStyle()))
			styles.remove(item);
		else
			styles.put(item, style);
	}

	/** Returns every item to its default bar style. */
	public void resetBarStyles() {
		styles.clear();
	}

	public boolean isShowValues() { return showValues; }
	public void setShowValues(boolean value) { showValues = value; }
	public int getPercentBarOverlap() { return percentBarOverlap; }
	public void setPercentBarOverlap(int value) { percentBarOverlap = Math.max(0, Math.min(100, value)); }
	public boolean isShowAvailabilityLine() { return showAvailabilityLine; }
	public void setShowAvailabilityLine(boolean value) { showAvailabilityLine = value; }
	public boolean isHorizontalGridlines() { return horizontalGridlines; }
	public void setHorizontalGridlines(boolean value) { horizontalGridlines = value; }
	public boolean isVerticalGridlines() { return verticalGridlines; }
	public void setVerticalGridlines(boolean value) { verticalGridlines = value; }
	public boolean isGridlines() { return horizontalGridlines || verticalGridlines; }
	public TextStyle getTextStyle() { return textStyle; }
	public void setTextStyle(TextStyle style) { textStyle = style == null ? TextStyle.DEFAULT : style; }

	@Override
	public String saveSettings() {
		Properties p = new Properties();
		if (graphType != GraphType.PEAK_UNITS) p.setProperty("graph", graphType.name());
		for (Map.Entry<Item, BarStyle> e : styles.entrySet()) {
			BarStyle s = e.getValue();
			p.setProperty("style." + e.getKey().name(), s.showAs().name() + "," + s.rgb() + "," + s.pattern().name());
		}
		if (showValues) p.setProperty("showValues", "true");
		if (percentBarOverlap != 100) p.setProperty("percentBarOverlap", Integer.toString(percentBarOverlap));
		if (!showAvailabilityLine) p.setProperty("availabilityLine", "false");
		if (!horizontalGridlines) p.setProperty("horizontalGridlines", "false");
		if (verticalGridlines) p.setProperty("verticalGridlines", "true");
		if (!TextStyle.DEFAULT.equals(textStyle)) p.setProperty("text", textStyle.serialize());
		return Codec.write(p);
	}

	@Override
	public void restoreSettings(String state) {
		Properties p = Codec.read(state);
		graphType = GraphType.PEAK_UNITS;
		try {
			String type = p.getProperty("graph");
			if (type != null)
				graphType = GraphType.valueOf(type.trim());
		} catch (IllegalArgumentException malformed) {
			// keep the default graph
		}
		styles.clear();
		for (Item item : Item.values()) {
			String value = p.getProperty("style." + item.name());
			if (value == null)
				continue;
			String[] parts = value.split(",");
			try {
				if (parts.length == 3)
					setStyle(item, new BarStyle(ShowAs.valueOf(parts[0].trim()), Integer.parseInt(parts[1].trim()), Pattern.valueOf(parts[2].trim())));
			} catch (IllegalArgumentException malformed) {
				// keep the default style of this item
			}
		}
		showValues = Codec.bool(p, "showValues", false);
		try {
			percentBarOverlap = Math.max(0, Math.min(100, Integer.parseInt(p.getProperty("percentBarOverlap", "100").trim())));
		} catch (RuntimeException malformed) {
			percentBarOverlap = 100;
		}
		showAvailabilityLine = Codec.bool(p, "availabilityLine", true);
		horizontalGridlines = Codec.bool(p, "horizontalGridlines", true);
		verticalGridlines = Codec.bool(p, "verticalGridlines", false);
		textStyle = TextStyle.DEFAULT;
		TextStyle parsed = TextStyle.parse(p.getProperty("text"));
		if (parsed != null) textStyle = parsed;
	}
}
