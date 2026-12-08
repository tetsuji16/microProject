/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import javax.swing.SwingUtilities;

import com.microproject.model.task.Project;
import com.microproject.view.network.PertManualPositions;
import com.microproject.view.network.PertManualPositions.Position;

/** Refreshes the current PERT charts after one native manual-position edit. */
final class NetworkBoxPlacement {
	private final Set<Network> liveCharts = Collections.newSetFromMap(new WeakHashMap<>());

	static NetworkBoxPlacement of(Project project) {
		return project.getOrCreateTransientDocumentState(NetworkBoxPlacement.class, NetworkBoxPlacement::new);
	}

	synchronized void attach(Network chart) {
		liveCharts.add(chart);
	}

	synchronized void detach(Network chart) {
		liveCharts.remove(chart);
	}

	private synchronized List<Network> liveCharts() {
		return List.copyOf(liveCharts);
	}

	static void apply(Project project, Map<Long, Position> changes) {
		var positions = project.getOrCreateTransientDocumentState(PertManualPositions.class, PertManualPositions::new);
		changes.forEach(positions::putPosition);
		project.setDirty(true);
		NetworkBoxPlacement placement = of(project);
		Runnable repaint = () -> {
			for (Network chart : placement.liveCharts()) {
				if (chart.getCache() != null && chart.getNetworkLayout() != null) chart.relayout();
			}
		};
		if (SwingUtilities.isEventDispatchThread()) repaint.run();
		else SwingUtilities.invokeLater(repaint);
	}
}
