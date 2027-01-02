/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.ribbon;

import static com.microproject.ui.LayoutDiagnostics.describe;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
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

	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void tabSwitchingKeepsTheMeasuredRibbonHeightAtAStableWidth(String language) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var previousLaf = UIManager.getLookAndFeel();
			var oldFonts = new java.util.LinkedHashMap<String, Object>();
			try {
				com.microproject.ui.theme.ThemeManager.applyTheme(false);
				FlatLightLaf.setup();
				String family = System.getProperty("microproject.ribbon.testFontFamily", "Dialog");
				var font = regressionFont(family);
				for (String key : REGRESSION_FONT_KEYS)
					oldFonts.put(key, UIManager.put(key, font));
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.forLanguageTag(language));
				var buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
				var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles);
				JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
				var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				ribbon.setVisibleContextualTabs(MenuDefinitionSupport.ribbonTaskIds());
				var desktop = new JPanel(new java.awt.BorderLayout());
				var document = new JPanel();
				document.setBackground(java.awt.Color.MAGENTA);
				desktop.add(host, java.awt.BorderLayout.NORTH);
				desktop.add(document, java.awt.BorderLayout.CENTER);
				int initialHeight = -1;
				for (int width : new int[] { UIScale.scale(1584), UIScale.scale(960), UIScale.scale(1584) }) {
					assertTrue(ribbon.selectTab("TaskRibbonTask"));
					resize(desktop, width);
					int reservedHeight = ribbon.getPreferredSize().height;
					int documentY = document.getY();
					assertEquals(reservedHeight, documentY);
					if (initialHeight < 0) initialHeight = reservedHeight;
					if (width == UIScale.scale(1584)) assertEquals(initialHeight, reservedHeight);
					for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
						if ("FileRibbonTask".equals(tab)) continue;
						assertTrue(ribbon.selectTab(tab), language + " could not expose " + tab);
						resize(desktop, width);
						assertEquals(reservedHeight, ribbon.getPreferredSize().height,
							() -> language + " selecting " + tab + " must keep measured height" + describe(ribbon));
						assertEquals(documentY, document.getY(), language + " document area moved after " + tab);
						assertEquals(reservedHeight, ribbon.getHeight(), "actual ribbon bounds must match reservation");
						if (width == UIScale.scale(1584) && ("TaskRibbonTask".equals(tab) || "ResourceRibbonTask".equals(tab) || "ReportRibbonTask".equals(tab))) {
							var image = new java.awt.image.BufferedImage(width, desktop.getHeight(), java.awt.image.BufferedImage.TYPE_INT_ARGB);
							var graphics = image.createGraphics();
							try { desktop.printAll(graphics); } finally { graphics.dispose(); }
							assertEquals(java.awt.Color.MAGENTA.getRGB(), image.getRGB(width / 2, documentY + 1),
								"painted document starts at the reserved coordinate");
							String directory = System.getProperty("microproject.ribbon.testScreenshotDir");
							if (directory != null) try {
								javax.imageio.ImageIO.write(image, "png", new java.io.File(directory, language + "-" + tab + ".png"));
							} catch (java.io.IOException error) { throw new AssertionError(error); }
						}
					}
				}
				// Repeated contextual visibility and theme changes are not new dimensions
				// of the same stable reservation. All previously visible bodies must
				// retain exactly one registry ownership after an identical layout pass.
				var stableCommandCounts = registeredCounts(factory);
				for (boolean dark : new boolean[] { true, false }) {
					int beforeHide = document.getY();
					ribbon.setVisibleContextualTabs(java.util.List.of());
					resize(desktop, UIScale.scale(1584));
					assertEquals(beforeHide, document.getY(), "hiding contextual tabs must not shift the document");
					if (dark) com.formdev.flatlaf.FlatDarkLaf.setup();
					else FlatLightLaf.setup();
					oldFonts.keySet().forEach(key -> UIManager.put(key, font));
					SwingUtilities.updateComponentTreeUI(desktop);
					ribbon.setVisibleContextualTabs(MenuDefinitionSupport.ribbonTaskIds());
					assertTrue(ribbon.selectTab("TaskRibbonTask"));
					resize(desktop, UIScale.scale(960));
					resize(desktop, UIScale.scale(1584));
					int themeHeight = document.getY();
					for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
						if ("FileRibbonTask".equals(tab)) continue;
						assertTrue(ribbon.selectTab(tab));
						resize(desktop, UIScale.scale(1584));
						assertEquals(themeHeight, document.getY(), "theme/context switch moved document on " + tab);
					}
					if (!dark) {
						assertEquals(initialHeight, themeHeight, "restoring theme must not accumulate height");
						assertEquals(stableCommandCounts, registeredCounts(factory), "restored geometry must not accumulate command controls");
					}
				}
				// A typography change must invalidate already built inactive tab bodies.
				for (int size : new int[] {18, 13}) {
					var changedFont = new javax.swing.plaf.FontUIResource(font.deriveFont((float) size));
					oldFonts.keySet().forEach(key -> UIManager.put(key, changedFont));
					SwingUtilities.updateComponentTreeUI(desktop);
					assertTrue(ribbon.selectTab("TaskRibbonTask"));
					resize(desktop, UIScale.scale(1584));
					int height = ribbon.getPreferredSize().height;
					if (size == 18) assertTrue(height > initialHeight, "larger font must reserve more height");
					else assertEquals(initialHeight, height, "restoring font must restore initial height");
					for (String tab : java.util.List.of("ResourceRibbonTask", "ReportRibbonTask", "ViewRibbonTask")) {
						assertTrue(ribbon.selectTab(tab));
						resize(desktop, UIScale.scale(1584));
						assertEquals(height, ribbon.getPreferredSize().height, "same font reservation after " + tab);
						assertEquals(height, document.getY());
					}
				}
			} finally {
				oldFonts.forEach(UIManager::put);
				try { UIManager.setLookAndFeel(previousLaf); }
				catch (Exception failure) { throw new AssertionError("restore test look and feel", failure); }
			}
		});
	}

	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void sharedCompactionKeepsAllTabCommandAndKeyTipTargetsAcrossNarrowAndWideWidths(String language) throws Exception {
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
				var tabs = MenuDefinitionSupport.ribbonTaskIds();
				ribbon.setVisibleContextualTabs(tabs);
				int visited = 0;
				for (String tab : tabs) {
					// Backstage is a separate surface and does not use the band row.
					if ("FileRibbonTask".equals(tab)) continue;
					assertTrue(ribbon.selectTab(tab), language + " could not expose " + tab);
					resize(host, UIScale.scale(4000));
					Set<String> commands = reachable(ribbon);
					Map<String, String> keys = keyTipTargets(ribbon, tab);
					assertTrue(!commands.isEmpty(), "empty ribbon " + tab);
					visited++;
					for (int width : new int[] { 1024, 360, 1920 }) {
						resize(host, UIScale.scale(width));
						assertEquals(commands, reachable(ribbon), language + " " + tab + " command width " + width);
						assertEquals(keys, keyTipTargets(ribbon, tab), language + " " + tab + " KeyTip width " + width);
					}
				}
				assertTrue(visited >= 18, "standard and contextual ribbon surfaces must actually be covered");
			} finally {
				try { UIManager.setLookAndFeel(previousLaf); }
				catch (Exception failure) { throw new AssertionError("restore test look and feel", failure); }
			}
		});
	}

	/** Inspect the actual renderer's direct and popup-only target map, not just static metadata.
	 * Contextual tabs without access keys still have command inventory coverage. */
	private static Map<String, String> keyTipTargets(ModernRibbonPanel ribbon, String tab) {
		try {
			var method = ModernRibbonPanel.class.getDeclaredMethod("controlKeyTips", String.class);
			method.setAccessible(true);
			Map<String, String> targets = new TreeMap<>();
			var raw = (Map<?, ?>) method.invoke(ribbon, tab);
			for (var entry : raw.entrySet())
				targets.put((String) entry.getKey(), ((RibbonKeyTipSession.Target) entry.getValue()).id());
			return targets;
		} catch (ReflectiveOperationException failure) {
			throw new AssertionError("read actual ribbon control targets", failure);
		}
	}

	/** Test-only font selection. Explicitly supplied font bytes work on hosted
	 * Windows without relying on whether another process sees an HKCU registration. */
	static final String[] REGRESSION_FONT_KEYS = { "defaultFont", "Label.font", "Button.font",
		"CheckBox.font", "RadioButton.font", "ToggleButton.font", "ComboBox.font", "TextField.font", "Spinner.font" };

	static javax.swing.plaf.FontUIResource regressionFont(String family) {
		var file = System.getProperty("microproject.ribbon.testFontFile");
		java.awt.Font face;
		try {
			if (file == null) face = new java.awt.Font(family, java.awt.Font.PLAIN, 13);
			else {
				face = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new java.io.File(file));
				java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(face);
				face = face.deriveFont(java.awt.Font.PLAIN, 13f);
			}
		} catch (java.awt.FontFormatException | java.io.IOException problem) {
			throw new AssertionError("unable to load the explicit regression font", problem);
		}
		assertEquals(family, face.getFamily(), "the requested regression font must actually be available");
		assertEquals(13f, face.getSize2D(), "the requested regression font must be 13pt");
		System.out.println("ribbon regression font=" + face.getFamily() + " face=" + face.getPSName() + " pt=" + face.getSize2D());
		return new javax.swing.plaf.FontUIResource(face);
	}

	/** Count actual registered objects rather than the deduplicated reachability set. */
	private static Map<String, Integer> registeredCounts(SwingRibbonFactory factory) {
		var result = new TreeMap<String, Integer>();
		for (var tab : factory.createModel(MenuManager.STANDARD_RIBBON).getTabs())
			for (var band : tab.getBands())
				for (var spec : band.getButtons())
					result.put(spec.getId(), factory.getRibbonControlsFromId(spec.getId()).size());
		return result;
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
				if (component instanceof AbstractButton child) {
					if (child.getParent() == popup && child instanceof javax.swing.JToggleButton
							&& !Boolean.TRUE.equals(button.getClientProperty(ModernRibbonPanel.BAND_PROXY_PROPERTY))) {
						assertTrue(child.getMaximumSize().width >= child.getPreferredSize().width,
							() -> child.getText() + " is capped below its measured width in the overflow menu");
					}
					addReachable(commands, child);
				}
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
