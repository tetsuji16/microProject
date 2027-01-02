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
import java.awt.Font;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.UIScale;
import com.microproject.ribbon.RibbonCommandSource;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.theme.ThemeManager;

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
			try {
				FlatLightLaf.setup();
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.forLanguageTag(language));
				var buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
				var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles);
				JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
				var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				ribbon.setVisibleContextualTabs(MenuDefinitionSupport.ribbonTaskIds());
				int width = UIScale.scale(1584);
				assertTrue(ribbon.selectTab("TaskRibbonTask"), language + " could not expose TaskRibbonTask");
				resize(host, width);
				int reservedHeight = ribbon.getPreferredSize().height;
				assertTrue(ribbon.selectTab("ViewRibbonTask"), language + " could not expose ViewRibbonTask");
				resize(host, width);
				assertEquals(reservedHeight, ribbon.getPreferredSize().height,
					() -> language + " selecting ViewRibbonTask must keep the measured ribbon height" + describe(ribbon));
				for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
					if ("FileRibbonTask".equals(tab)) continue;
					assertTrue(ribbon.selectTab(tab), language + " could not expose " + tab);
					resize(host, width);
					assertEquals(reservedHeight, ribbon.getPreferredSize().height,
						() -> language + " selecting " + tab + " must keep the measured ribbon height" + describe(ribbon));
				}
			} finally {
				try { UIManager.setLookAndFeel(previousLaf); }
				catch (Exception failure) { throw new AssertionError("restore test look and feel", failure); }
			}
		});
	}

	/**
	 * Issue #4166: with a font whose lines are higher than the standard large button, some tabs are taller than
	 * the first one. The height must already be there before such a tab, or a contextual tab, is shown.
	 */
	@ParameterizedTest
	@CsvSource({ "en, Noto Sans JP, 13", "ja, Noto Sans JP, 13", "en, Dialog, 18", "ja, Dialog, 18", "en, Serif, 20", "ja, Serif, 20" })
	void tabSwitchingKeepsTheRibbonHeightWithATallFontAtEveryWidth(String language, String family, int size) throws Exception {
		boolean wasDark = ThemeManager.isDark();
		ThemeManager.applyTheme(false);
		var keys = List.of("defaultFont", "Label.font", "Button.font", "CheckBox.font", "RadioButton.font",
			"ToggleButton.font", "ComboBox.font", "TextField.font", "Spinner.font");
		try {
			SwingUtilities.invokeAndWait(() -> {
				keys.forEach(key -> UIManager.put(key, new FontUIResource(family, Font.PLAIN, size)));
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.forLanguageTag(language));
				var buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
				var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles);
				var moved = new ArrayList<String>();
				for (int width : new int[] { 680, 1024, 1584, 2560 }) {
					JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
					var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
					ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
					resize(host, UIScale.scale(width));
					int reservedHeight = ribbon.getPreferredSize().height;
					ribbon.setVisibleContextualTabs(MenuDefinitionSupport.ribbonTaskIds());
					for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
						if ("FileRibbonTask".equals(tab)) continue;
						assertTrue(ribbon.selectTab(tab), language + " could not expose " + tab);
						resize(host, UIScale.scale(width));
						if (ribbon.getPreferredSize().height != reservedHeight)
							moved.add(width + " " + tab + ": " + reservedHeight + " -> " + ribbon.getPreferredSize().height);
					}
					// Widening and narrowing again must lead to the height of a ribbon built at that width.
					resize(host, UIScale.scale(width + 700));
					resize(host, UIScale.scale(width));
					if (ribbon.getPreferredSize().height != reservedHeight)
						moved.add(width + " after resizing: " + reservedHeight + " -> " + ribbon.getPreferredSize().height);
				}
				assertEquals(List.of(), moved);
			});
		} finally {
			SwingUtilities.invokeAndWait(() -> keys.forEach(key -> UIManager.put(key, null)));
			ThemeManager.applyTheme(wasDark);
		}
	}

	/** A window is laid out while its document is still opening, so only the tab that is shown may ask for its values. */
	@Test
	void reservingTheHeightOfEveryTabReadsNoDocumentValues() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var previousLaf = UIManager.getLookAndFeel();
			try {
				FlatLightLaf.setup();
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.ENGLISH);
				var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(
					new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles)), bundles);
				JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
				var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				assertTrue(ribbon.selectTab("TaskRibbonTask"));
				Set<String> read = new HashSet<>();
				factory.setDropDownSource(new RibbonDropDownSource() {
					@Override public String currentValue(String commandId) { read.add(commandId); return "value"; }
					@Override public List<String> choices(String commandId) { return List.of("value"); }
					@Override public void select(String commandId, int index) { }
				});
				for (int width : new int[] { 2560, 1584, 1024, 680, 300 }) resize(host, UIScale.scale(width));
				assertTrue(!read.contains("RibbonTimescaleGallery"), "values read for a tab that is not shown: " + read);
				assertTrue(ribbon.selectTab("ViewRibbonTask"));
				resize(host, UIScale.scale(2560));
				assertTrue(read.contains("RibbonTimescaleGallery"), "the tab that is shown has no values: " + read);
			} finally {
				try { UIManager.setLookAndFeel(previousLaf); }
				catch (Exception failure) { throw new AssertionError("restore test look and feel", failure); }
			}
		});
	}

	@Test
	void reservingTheHeightOfEveryTabDoesNotBuildTheCommandsAgain() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var previousLaf = UIManager.getLookAndFeel();
			try {
				FlatLightLaf.setup();
				var bundles = MenuDefinitionSupport.ribbonBundles(Locale.ENGLISH);
				var commands = new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles));
				var created = new AtomicInteger();
				var counted = (RibbonCommandSource) Proxy.newProxyInstance(getClass().getClassLoader(),
					new Class<?>[] { RibbonCommandSource.class }, (proxy, method, arguments) -> {
						if (method.getName().equals("createButton")) created.incrementAndGet();
						try { return method.invoke(commands, arguments); }
						catch (InvocationTargetException failure) { throw failure.getCause(); }
					});
				JPanel host = new SwingRibbonFactory(counted, bundles).createPanel(MenuManager.STANDARD_RIBBON, () -> { });
				var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
				ribbon.setRibbonDisplayMode(RibbonDisplayMode.ALWAYS_SHOW);
				ribbon.setVisibleContextualTabs(MenuDefinitionSupport.ribbonTaskIds());
				int everyCommandOnce = created.getAndSet(0);
				// Wide enough for every tab: the sizes measured while the tabs were created are enough.
				resize(host, UIScale.scale(4000));
				int oneTab = created.getAndSet(0);
				assertTrue(oneTab > 0 && oneTab * 2 < everyCommandOnce, oneTab + " of " + everyCommandOnce);
				resize(host, UIScale.scale(1024));
				resize(host, UIScale.scale(1584));
				created.set(0);
				// Every presentation is measured now, so a further width builds the groups of the selected tab only,
				// each at most once in one presentation.
				resize(host, UIScale.scale(1500));
				assertTrue(created.get() <= 3 * oneTab, created.get() + " for a tab of " + oneTab);
			} finally {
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
