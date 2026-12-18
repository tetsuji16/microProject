/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.List;
import java.util.Locale;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ribbon.SwingRibbonModel.RibbonBand;
import com.microproject.ribbon.SwingRibbonModel.RibbonTab;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;

class ModernRibbonHeightRefreshTest {
	@Test
	void refreshingTheActiveShorterTabDoesNotMakeTheNextTallerTabMoveTheWorkArea() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var bundles = MenuDefinitionSupport.ribbonBundles(Locale.ROOT);
			var source = new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles));
			var model = new SwingRibbonModel("height-test", List.of(tab("TaskRibbonTask", 52),
				tab("ResourceRibbonTask", 120)), List.of());
			var ribbon = new ModernRibbonPanel(model, source, bundles, () -> { });
			ribbon.build();
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
			assertEquals("TaskRibbonTask", ribbon.getSelectedTabId());
			JPanel workArea = new JPanel();
			JPanel host = new JPanel(new BorderLayout());
			host.add(ribbon, BorderLayout.NORTH);
			host.add(workArea, BorderLayout.CENTER);
			host.setSize(1200, 500);
			host.doLayout();

			assertTrue(ribbon.selectTab("ResourceRibbonTask"));
			host.doLayout();
			int reservedHeight = ribbon.getHeight();
			assertEquals(reservedHeight, workArea.getY());

			assertTrue(ribbon.selectTab("TaskRibbonTask"));
			SwingUtilities.updateComponentTreeUI(host);
			host.doLayout();
			assertEquals(reservedHeight, ribbon.getHeight(), "refresh cannot drop the inactive tab's reserved height");
			assertEquals(reservedHeight, workArea.getY(), "the document must not move during the refresh");

			assertTrue(ribbon.selectTab("ResourceRibbonTask"));
			host.doLayout();
			assertEquals(reservedHeight, ribbon.getHeight(), "the first Resource selection after refresh cannot grow the ribbon");
			assertEquals(reservedHeight, workArea.getY(), "changing the tab cannot move the document");
		});
	}

	@Test
	void anUnconstrainedInactiveTabDoesNotIncreaseTheFirstRealWindowHeight() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var shortTab = tab("TaskRibbonTask", 52);
			var oversizedInactiveTab = tab("ResourceRibbonTask", 2400, 144);
			var normal = buildRibbon(shortTab);
			var measured = buildRibbon(shortTab, oversizedInactiveTab);
			int provisionalHeight = measured.getPreferredSize().height;
			assertTrue(provisionalHeight > normal.getPreferredSize().height,
				"the unconstrained Resource fixture must supply a larger provisional height");
			normal.setSize(1200, 400);
			measured.setSize(1200, 400);
			normal.doLayout();
			measured.doLayout();
			assertEquals(normal.getPreferredSize().height, measured.getPreferredSize().height,
				"an invisible body measured at width zero cannot add height after layout");
			assertTrue(measured.selectTab("ResourceRibbonTask"));
			assertTrue(measured.getPreferredSize().height < provisionalHeight,
				"the collapsed group may reserve its real height, never its unconstrained one");
			assertTrue(measured.selectTab("TaskRibbonTask"));
			normal.setSize(900, 400);
			measured.setSize(900, 400);
			normal.doLayout();
			measured.doLayout();
			assertEquals(normal.getPreferredSize().height, measured.getPreferredSize().height,
				"resizing removes taller reservations from the old viewport");
		});
	}

	private static ModernRibbonPanel buildRibbon(RibbonTab... tabs) {
		var bundles = MenuDefinitionSupport.ribbonBundles(Locale.ROOT);
		var source = new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles));
		var ribbon = new ModernRibbonPanel(new SwingRibbonModel("height-test", List.of(tabs), List.of()), source,
			bundles, () -> { });
		ribbon.build();
		ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
		return ribbon;
	}

	private static RibbonTab tab(String id, int bandHeight) {
		return tab(id, 120, bandHeight);
	}

	private static RibbonTab tab(String id, int bandWidth, int bandHeight) {
		return new RibbonTab(id, id, List.of(new RibbonBand(id + "-band", id, () -> {
			JPanel component = new JPanel();
			component.setPreferredSize(new Dimension(bandWidth, bandHeight));
			return component;
		})));
	}
}
