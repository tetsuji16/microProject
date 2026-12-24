/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.network;

import java.awt.Component;
import java.awt.event.ActionEvent;

import javax.swing.AbstractAction;
import javax.swing.JMenuItem;

import com.microproject.i18n.Messages;
import com.microproject.ui.view.graph.GraphInteractor;
import com.microproject.ui.view.graph.GraphPopupMenu;
import com.microproject.ui.view.model.cache.GraphicNode;

/** Right-click menu of the Network Diagram (not of the WBS/RBS charts). */
final class NetworkPopupMenu extends GraphPopupMenu {
	private static final long serialVersionUID = 1L;

	NetworkPopupMenu(GraphInteractor interactor) {
		super(interactor);
	}

	/** The box under the pointer becomes the focused task; elsewhere the current focus stays. */
	@Override
	public void show(Component invoker, int x, int y) {
		focusBoxAt(x, y);
		invoker.requestFocusInWindow();
		super.show(invoker, x, y);
	}

	void focusBoxAt(int x, int y) {
		var hit = ((NetworkUI) ((Network) interactor.getGraph()).getUI()).getNodeAt(x, y);
		if (hit != null && hit.getObject() instanceof GraphicNode node) ((Network) interactor.getGraph()).focusBox(node);
	}

	@Override
	protected void init() {
		removeAll();
		Network chart = (Network) interactor.getGraph();
		JMenuItem related = add(new AbstractAction(Messages.getString("Network.Popup.layoutRelatedTasks")) {
			private static final long serialVersionUID = 1L;

			@Override
			public void actionPerformed(ActionEvent event) {
				chart.layoutRelatedTasks();
			}
		});
		related.setEnabled(chart.canLayoutRelatedTasks());
	}
}
