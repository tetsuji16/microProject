/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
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
}
