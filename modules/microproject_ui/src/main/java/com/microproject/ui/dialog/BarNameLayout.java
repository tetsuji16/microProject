/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.FontMetrics;
import java.util.ArrayList;
import java.util.List;

/**
 * Where the name of a task bar goes, shared by the timeline and the Team Planner: inside the bar when all of it fits,
 * otherwise beside the bar. Bars whose names would cover each other go to different lanes (#3145).
 */
final class BarNameLayout {
	/** Free space between a bar and the name beside it, and between that name and the next bar. */
	static final int GAP = 6;
	private static final int MAX_OUTSIDE_WIDTH = 480;

	private BarNameLayout() {
	}

	/** The lines of a name with the left edge and width they need. */
	record Name(List<String> lines, int x, int width, boolean inside) { }

	/** What one bar takes up in its lane: its time, and the pixels of the bar together with its name. */
	record Item(long start, long end, int left, int right, boolean inside) {
		static Item of(long start, long end, int barLeft, int barRight, Name name) {
			if (name == null || name.inside()) return new Item(start, end, barLeft, barRight, true);
			return new Item(start, end, Math.min(barLeft, name.x()), Math.max(barRight, name.x() + name.width()), false);
		}

		private boolean collidesWith(Item other, boolean separateOverlappingTimes) {
			if (inside && other.inside) return separateOverlappingTimes && end > other.start && start < other.end;
			return left - GAP < other.right && right + GAP > other.left;
		}
	}

	/**
	 * Places a name.
	 *
	 * @param padding free space on each side of a name inside the bar
	 * @param fitsInside whether a name may stand in the bar at all
	 * @param minX left limit of the drawing area
	 * @param maxX right limit of the drawing area
	 */
	static Name place(String text, FontMetrics metrics, int barLeft, int barRight, int padding, boolean fitsInside,
		int maxLines, int minX, int maxX) {
		String name = text == null ? "" : text.trim();
		int insideWidth = barRight - barLeft - 2 * padding;
		if (name.isEmpty()) return new Name(List.of(""), barLeft + padding, 0, true);
		if (fitsInside && insideWidth > 0) {
			List<String> lines = TimelineDialogBox.wrap(name, metrics, insideWidth, maxLines);
			if (isComplete(lines, name)) return new Name(lines, barLeft + padding, widthOf(lines, metrics), true);
		}
		int spaceRight = maxX - barRight - GAP;
		int spaceLeft = barLeft - GAP - minX;
		int limit = Math.max(1, Math.min(MAX_OUTSIDE_WIDTH, Math.max(spaceRight, spaceLeft)));
		int full = metrics.stringWidth(name);
		List<String> lines = List.of();
		// The narrowest block of at most maxLines lines that still holds the whole name.
		for (int width = Math.min(limit, Math.max(1, full / maxLines)); ; width = Math.min(limit, width + Math.max(8, width / 8))) {
			lines = TimelineDialogBox.wrap(name, metrics, width, maxLines);
			if (width == limit || isComplete(lines, name)) break;
		}
		int width = widthOf(lines, metrics);
		int x = width <= spaceRight ? barRight + GAP : barLeft - GAP - width;
		return new Name(lines, x, width, false);
	}

	/** Adds the item to the first lane with room for it, a new one if there is none, and returns the lane's index. */
	static int addToLane(List<List<Item>> lanes, Item item, boolean separateOverlappingTimes) {
		int lane = 0;
		while (lane < lanes.size()
			&& lanes.get(lane).stream().anyMatch(other -> item.collidesWith(other, separateOverlappingTimes))) lane++;
		if (lane == lanes.size()) lanes.add(new ArrayList<>());
		lanes.get(lane).add(item);
		return lane;
	}

	private static boolean isComplete(List<String> lines, String name) {
		return String.join("", lines).replaceAll("\\s", "").equals(name.replaceAll("\\s", ""));
	}

	private static int widthOf(List<String> lines, FontMetrics metrics) {
		return lines.stream().mapToInt(metrics::stringWidth).max().orElse(0);
	}
}
