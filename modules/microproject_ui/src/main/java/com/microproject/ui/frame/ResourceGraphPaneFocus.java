/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

/** Tracks the active pane for a single document without reacting to other windows or ribbon controls. */
final class ResourceGraphPaneFocus {
	private final Supplier<Component> document;
	private final Supplier<Component> graph;
	private final Runnable contextChanged;
	private final Runnable synchronizeGraph;
	private final AWTEventListener listener = this::onEvent;
	private boolean attached;
	private boolean active;

	ResourceGraphPaneFocus(Supplier<Component> document, Supplier<Component> graph,
			Runnable contextChanged, Runnable synchronizeGraph) {
		this.document = document;
		this.graph = graph;
		this.contextChanged = contextChanged;
		this.synchronizeGraph = synchronizeGraph;
	}

	boolean isActive() {
		return active;
	}

	void reset() {
		active = false;
	}

	void track(boolean enabled) {
		track(enabled, enabled);
	}

	void track(boolean enabled, boolean initiallyActive) {
		detach();
		boolean changed = active != initiallyActive;
		active = initiallyActive;
		if (enabled) {
			Toolkit.getDefaultToolkit().addAWTEventListener(listener,
				AWTEvent.MOUSE_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK);
			attached = true;
		}
		if (changed) contextChanged.run();
	}

	void detach() {
		if (!attached) return;
		Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
		attached = false;
	}

	private void onEvent(AWTEvent event) {
		if (event.getID() != MouseEvent.MOUSE_PRESSED && event.getID() != FocusEvent.FOCUS_GAINED) return;
		if (!(event.getSource() instanceof Component source)) return;
		if (!SwingUtilities.isDescendingFrom(source, document.get())) return;
		Component graphPane = graph.get();
		boolean inGraph = graphPane != null && SwingUtilities.isDescendingFrom(source, graphPane);
		if (inGraph != active) {
			active = inGraph;
			contextChanged.run();
		}
		if (inGraph && synchronizeGraph != null) SwingUtilities.invokeLater(synchronizeGraph);
	}
}
