/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;

import com.microproject.ribbon.SwingRibbonModel.RibbonBand;

/** Width policy for the command band row; measurement and Swing rebuilds stay in the panel. */
final class RibbonBandLayoutPolicy {
	private RibbonBandLayoutPolicy() { }

	static int availableWidth(int panelWidth, int surfaceInset, int rowInset) {
		return panelWidth > 0 ? Math.max(0, panelWidth - 2 * surfaceInset - 2 * rowInset) : 0;
	}

	static <B> int requiredWidth(List<B> bands, ToIntFunction<? super B> preferredWidth, int rowInsets, int gap) {
		int result = rowInsets;
		for (int index = 0; index < bands.size(); index++) {
			result += preferredWidth.applyAsInt(bands.get(index));
			if (index > 0) result += gap;
		}
		return result;
	}

	static boolean needsViewport(int availableWidth, int requiredWidth) {
		return availableWidth > 0 && requiredWidth > availableWidth;
	}

	/**
	 * Band indices in the order they collapse: ascending keep rank, then right to left.
	 * The first band is normally kept, but a band that declares a positive keep rank
	 * outlasts it, so the first band collapses just before the ranked bands.
	 */
	static List<Integer> collapseOrder(List<RibbonBand> bands) {
		List<Integer> order = new ArrayList<>(bands.size());
		for (int index = bands.size() - 1; index > 0; index--) order.add(index);
		order.sort(Comparator.comparingInt(index -> bands.get(index).getKeepRank()));
		boolean rankedBandExists = order.stream().anyMatch(index -> bands.get(index).getKeepRank() > 0);
		if (rankedBandExists && !bands.isEmpty() && bands.get(0).getKeepRank() == 0) {
			int firstRanked = 0;
			while (bands.get(order.get(firstRanked)).getKeepRank() == 0) firstRanked++;
			order.add(firstRanked, 0);
		}
		return order;
	}

	/**
	 * The presentation of every group of a tab at the given width. {@code widthOf} measures a group in one
	 * presentation and is asked only for the presentations that the width makes necessary.
	 */
	static List<RibbonDensity> presentations(List<RibbonBand> bands, int availableWidth, int gap,
		ToIntBiFunction<RibbonBand, RibbonDensity> widthOf) {
		return new Compaction(bands, availableWidth, gap, widthOf).run();
	}

	private static final class Compaction {
		private final List<RibbonBand> bands;
		private final int availableWidth;
		private final int gap;
		private final ToIntBiFunction<RibbonBand, RibbonDensity> widthOf;
		private final List<RibbonDensity> presentations;

		private Compaction(List<RibbonBand> bands, int availableWidth, int gap,
			ToIntBiFunction<RibbonBand, RibbonDensity> widthOf) {
			this.bands = bands;
			this.availableWidth = availableWidth;
			this.gap = gap;
			this.widthOf = widthOf;
			this.presentations = new ArrayList<>(Collections.nCopies(bands.size(), RibbonDensity.FULL));
		}

		private List<RibbonDensity> run() {
			if (fits()) return presentations;
			Collections.fill(presentations, RibbonDensity.COMPACT);
			// A measured partial group preserves its primary commands and the overflow
			// for secondary commands. Try that before replacing a whole group with a
			// launcher, in the same auxiliary-before-kept order used for collapse.
			compactMixedPriorityGroups();
			// Office collapses only as many command groups as necessary.  Replacing
			// every group with a proxy wasted the available ribbon width and could leave
			// a single lonely button visible.  Preserve the left-hand groups and replace
			// trailing groups one at a time until the row fits.  A group that declares a
			// keep rank is kept on purpose, so before the first of them collapses, the
			// remaining groups shed their secondary commands; otherwise a wide kept group
			// would push another kept group's primary command off the ribbon.
			boolean secondaryCommandsReduced = false;
			for (int index : collapseOrder(bands)) {
				if (fits()) break;
				if (!secondaryCommandsReduced && bands.get(index).getKeepRank() > 0) {
					secondaryCommandsReduced = true;
					reduceSecondaryCommands();
					if (fits()) break;
				}
				presentations.set(index, RibbonDensity.COLLAPSED);
			}
			reduceSecondaryCommands();
			// At an extremely narrow width no direct group can remain usable.  Collapse
			// the left-most group only as the final fallback; the band viewport keeps
			// the resulting group menus reachable from the visible left edge.
			if (!fits()) presentations.set(0, RibbonDensity.COLLAPSED);
			return presentations;
		}

		private int width() {
			int result = Math.max(0, bands.size() - 1) * gap;
			for (int index = 0; index < bands.size(); index++)
				result += widthOf.applyAsInt(bands.get(index), presentations.get(index));
			return result;
		}

		/** Before the first layout there is no width to fit into, so nothing is compacted. */
		private boolean fits() {
			return availableWidth <= 0 || width() <= availableWidth;
		}

		private void compactMixedPriorityGroups() {
			for (int index : collapseOrder(bands)) {
				if (fits()) break;
				RibbonBand band = bands.get(index);
				if (band.isCustomBand() || band.getButtons().stream().noneMatch(button ->
					!RibbonDensity.PRIORITY_COMPACT.collapses(button.getCollapsePriority()))
					|| band.getButtons().stream().noneMatch(button ->
						RibbonDensity.PRIORITY_COMPACT.collapses(button.getCollapsePriority()))) continue;
				// An overflow control may be wider than the commands it replaces. Never
				// retain a presentation that fails to save space.
				if (widthOf.applyAsInt(band, RibbonDensity.PRIORITY_COMPACT)
					< widthOf.applyAsInt(band, presentations.get(index)))
					presentations.set(index, RibbonDensity.PRIORITY_COMPACT);
			}
		}

		/**
		 * If a remaining primary group is still too wide, reduce that group's secondary
		 * commands, right to left, only until the row fits.  Never apply this to every
		 * group at once: that was the source of the row of icon-and-ellipsis placeholders.
		 */
		private void reduceSecondaryCommands() {
			for (int index = bands.size() - 1; index >= 0 && !fits(); index--) {
				RibbonDensity current = presentations.get(index);
				if (current == RibbonDensity.COLLAPSED || current == RibbonDensity.PRIORITY_COMPACT) continue;
				presentations.set(index, RibbonDensity.PRIORITY_COMPACT);
			}
		}
	}
}
