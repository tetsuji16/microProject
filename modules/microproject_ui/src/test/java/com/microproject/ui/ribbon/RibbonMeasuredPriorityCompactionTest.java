/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.UIScale;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;

/** Measured task ribbon layout, not a substitute for physical gallery acceptance. */
class RibbonMeasuredPriorityCompactionTest {
	private static final Set<String> GALLERIES = Set.of("RibbonFillColor", "RibbonFontColor");
	private static final Set<String> PRIMARY = Set.of("RibbonLink", "RibbonInsert", "RibbonTaskInformation", "RibbonScrollToTask");

	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void mixedPriorityCompactionKeepsColorGalleriesDirectAtWideWidthAndAllCommandsReachable(String language) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var previousLaf = UIManager.getLookAndFeel();
			try {
				FlatLightLaf.setup();
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.forLanguageTag(language));
				var buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
				var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles);
				JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
				var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				ribbon.selectTab("TaskRibbonTask");
				// Preserve the effective-width contract when FlatLaf's user scale is changed.
				int referenceWidth = UIScale.scale(4000);
				resize(host, referenceWidth);
				Set<String> all = reachable(ribbon);
				assertTrue(all.containsAll(GALLERIES) && all.containsAll(PRIMARY) && all.size() > 40, all.toString());
				Set<String> wide = null;
				for (int width : new int[] { 1920, 1280, 1024, 680, 1920 }) {
					resize(host, UIScale.scale(width));
					Set<String> direct = direct(ribbon);
					assertEquals(all, reachable(ribbon), language + " width " + width + " lost a command");
					if (width == 1920) {
						assertTrue(direct.containsAll(GALLERIES), language + " wide direct color galleries: " + direct);
						assertTrue(direct.containsAll(PRIMARY), language + " wide primary commands: " + direct);
						if (wide == null) wide = direct;
						else assertEquals(wide, direct, "resize back to wide must restore the same direct commands");
					}
					if (width == 1280 || width == 1024) {
						assertTrue(!direct.containsAll(GALLERIES) || direct.containsAll(PRIMARY),
							"auxiliary color galleries must not displace primary task commands: " + direct);
					}
				}
			} finally {
				try { UIManager.setLookAndFeel(previousLaf); }
				catch (Exception failure) { throw new AssertionError("restore test look and feel", failure); }
			}
		});
	}

	private static void resize(JPanel host, int width) {
		host.setSize(width, 400);
		for (int pass = 0; pass < 4; pass++) layout(host);
	}

	private static void layout(Component component) {
		if (component instanceof Container container) {
			container.doLayout();
			for (Component child : container.getComponents()) layout(child);
		}
	}

	private static Set<String> direct(ModernRibbonPanel ribbon) {
		Set<String> commands = new HashSet<>();
		for (Component component : UiComponentWalker.flatten(ribbon)) {
			if (!(component instanceof AbstractButton button) || !visibleIn(button, ribbon)) continue;
			var bounds = SwingUtilities.convertRectangle(button.getParent(), button.getBounds(), ribbon);
			if (bounds.width > 0 && bounds.height > 0 && bounds.x >= 0 && bounds.x + bounds.width <= ribbon.getWidth())
				addCommand(commands, button);
		}
		return commands;
	}

	private static Set<String> reachable(ModernRibbonPanel ribbon) {
		Set<String> commands = new HashSet<>();
		for (Component component : UiComponentWalker.flatten(ribbon)) {
			if (component instanceof AbstractButton button && visibleIn(button, ribbon)) addReachable(commands, button);
		}
		return commands;
	}

	private static void addReachable(Set<String> commands, AbstractButton button) {
		addCommand(commands, button);
		if (button.getClientProperty(ModernRibbonPanel.COLLAPSED_POPUP_PROPERTY) instanceof JPopupMenu popup)
			for (Component component : UiComponentWalker.flatten(popup))
				if (component instanceof AbstractButton child) addReachable(commands, child);
	}

	private static void addCommand(Set<String> commands, AbstractButton button) {
		if (button.getClientProperty(ModernRibbonPanel.TAB_ID_PROPERTY) != null) return;
		String command = button.getActionCommand();
		if (command != null && command.startsWith("Ribbon")) commands.add(command);
	}

	private static boolean visibleIn(Component component, JComponent root) {
		for (Component cursor = component; cursor != root; cursor = cursor.getParent())
			if (cursor == null || !cursor.isVisible()) return false;
		return true;
	}
}
