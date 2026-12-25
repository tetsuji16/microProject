/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;

import javax.swing.JViewport;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.timescale.ScaledScrollPane;
import com.microproject.ui.view.views.UsageDetailView;

/** A usage view opens with the project start in sight and then keeps the user's position (#3236). */
class UsageViewInitialPositionTest {
	@Test
	void taskUsageOpensAtTheProjectStart() throws Exception {
		assertOpensAtStart(true);
	}

	@Test
	void resourceUsageOpensAtTheProjectStart() throws Exception {
		assertOpensAtStart(false);
	}

	private void assertOpensAtStart(boolean taskUsage) throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> { });
			ScaledScrollPane pane = open(fx, taskUsage);
			HeadlessDocumentFixture.onEdt(() -> {
				JViewport viewport = pane.getViewport();
				double start = ((com.microproject.ui.view.timescale.ScaledComponent) viewport.getView()).getCoord().toX(fx.frame.getProject().getStart());
				int left = viewport.getViewPosition().x;
				int width = viewport.getExtentSize().width;
				assertTrue(width > 100, "laid out " + width);
				assertTrue(start >= left && start < left + width / 4.0,
					"start " + start + " in " + left + ".." + (left + width));
			});
		}
	}

	@Test
	void theUsersPositionSurvivesSwitchingViews() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> { });
			ScaledScrollPane pane = open(fx, true);
			int[] moved = new int[1];
			HeadlessDocumentFixture.onEdt(() -> {
				pane.scrollToViewX(pane.getViewport().getViewPosition().x + 300);
				moved[0] = pane.getViewport().getViewPosition().x;
				fx.frame.activateGanttView();
			});
			ScaledScrollPane again = open(fx, true);
			HeadlessDocumentFixture.onEdt(() -> assertEquals(moved[0], again.getViewport().getViewPosition().x));
		}
	}

	private static void run(HeadlessDocumentFixture fx, String commandId) {
		fx.frame.getMenuManager().getToolBarFactory().getActionForId(commandId).actionPerformed(
			new java.awt.event.ActionEvent(new Object(), java.awt.event.ActionEvent.ACTION_PERFORMED, commandId));
	}

	private static ScaledScrollPane open(HeadlessDocumentFixture fx, boolean taskUsage) throws Exception {
		UsageDetailView[] view = new UsageDetailView[1];
		HeadlessDocumentFixture.onEdt(() -> {
			run(fx, taskUsage ? "RibbonTaskUsageDetail" : "RibbonResourceUsageDetail");
			view[0] = taskUsage ? fx.frame.getTaskUsageDetailView() : fx.frame.getResourceUsageDetailView();
		});
		for (int i = 0; i < 3; i++)
			HeadlessDocumentFixture.onEdt(() -> {
				fx.frame.setSize(1400, 800);
				layout(fx.frame);
			});
		ScaledScrollPane[] pane = new ScaledScrollPane[1];
		HeadlessDocumentFixture.onEdt(() -> pane[0] = find(view[0]));
		return pane[0];
	}

	private static ScaledScrollPane find(Container root) {
		if (root instanceof ScaledScrollPane pane) return pane;
		for (Component child : root.getComponents())
			if (child instanceof Container container) {
				ScaledScrollPane found = find(container);
				if (found != null) return found;
			}
		return null;
	}

	private static void layout(Component component) {
		component.doLayout();
		if (component instanceof Container container)
			for (Component child : container.getComponents()) layout(child);
	}
}
