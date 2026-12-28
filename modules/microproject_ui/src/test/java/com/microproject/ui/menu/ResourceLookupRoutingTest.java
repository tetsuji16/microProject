/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.menu;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.ListResourceBundle;
import java.util.MissingResourceException;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.microproject.ui.menu.resource.ResourceManager;
import com.microproject.ui.menu.resource.ResourceFormatException;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.ribbon.ModernRibbonPanel;
import com.microproject.ui.ribbon.SwingRibbonFactory;

/** Records only real absent-key getObject calls through actual ribbon routes. */
class ResourceLookupRoutingTest {
	@ParameterizedTest
	@ValueSource(strings = {"en", "ja"})
	void optionalRibbonLookupDoesNotAskBundlesForKnownAbsentKeys(String language) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var misses = new LinkedHashMap<String, Integer>();
			var locale = Locale.forLanguageTag(language);
			var resources = MenuDefinitionSupport.ribbonBundles(locale);
			ResourceBundle[] bundles = java.util.Arrays.stream(resources)
				.map(bundle -> new CountingBundle(bundle, misses)).toArray(ResourceBundle[]::new);
			var buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
			assertEquals("LinkAction", buttons.getActionStringFromId("RibbonLink"));
			assertNull(buttons.getActionStringFromId("LinkAction"));
			var factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles);
			var host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> {});
			var ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
			assertNotNull(ribbon);
			ribbon.selectTab("TaskRibbonTask");
			host.setSize(1400, 220);
			host.doLayout();
			ribbon.doLayout();
			assertTrue(buttons.getButtonsFromId("RibbonLink").size() > 0, "real command was created");
			System.out.println("Expected-absence getObject calls: " + language + " " + misses);
			assertEquals(Map.of(), misses, "normal optional and fallback resource lookups must not ask a known absent key");
		});
	}

	@Test
	void orderedFallbackIncludesBundleParentsAndKeepsBlankDeclarations() {
		var misses = new LinkedHashMap<String, Integer>();
		ResourceBundle baseParent = new ListResourceBundle() {
			@Override protected Object[][] getContents() { return new Object[][] {{"parent", "parent value"}}; }
		};
		ResourceBundle first = new ListResourceBundle() {
			{ setParent(baseParent); }
			@Override protected Object[][] getContents() { return new Object[][] {{"blank", ""}, {"both", "first"}}; }
		};
		ResourceBundle second = new ListResourceBundle() {
			@Override protected Object[][] getContents() { return new Object[][] {
				{"blank", "second"}, {"both", "second"}, {"fallback", "second"}, {"parent", "second"},
				{"yes", "true"}, {"bad", "TRUE"}, {"wrongType", 42}
			}; }
		};
		var resources = new ResourceManager(new CountingBundle(first, misses), new CountingBundle(second, misses));
		assertEquals("parent value", resources.getString("parent"));
		assertEquals("first", resources.getStringOrNull("both"));
		assertEquals("", resources.getStringOrNull("blank"));
		assertEquals("second", resources.getString("fallback"));
		assertNull(resources.getStringOrNull("absent"));
		assertTrue(resources.getBooleanOrDefault("absent", true));
		assertFalse(resources.getBooleanOrDefault("absent", false));
		assertNull(resources.getBooleanOrNull("absent"));
		assertTrue(resources.getBoolean("yes"));
		assertThrows(ResourceFormatException.class, () -> resources.getBooleanOrDefault("bad", false));
		assertThrows(ClassCastException.class, () -> resources.getStringOrNull("wrongType"));
		assertEquals(Map.of(), misses, "only genuinely required misses may throw");
		var failure = assertThrows(MissingResourceException.class, () -> resources.getString("requiredMissing"));
		assertEquals("requiredMissing", failure.getKey());
		assertEquals(1, misses.values().stream().mapToInt(Integer::intValue).sum());
	}

	private static final class CountingBundle extends ResourceBundle {
		private final ResourceBundle delegate;
		private final Map<String, Integer> misses;

		CountingBundle(ResourceBundle delegate, Map<String, Integer> misses) {
			this.delegate = delegate;
			this.misses = misses;
		}

		@Override public boolean containsKey(String key) { return delegate.containsKey(key); }
		@Override public Enumeration<String> getKeys() { return delegate.getKeys(); }

		@Override protected Object handleGetObject(String key) {
			if (delegate.containsKey(key)) return delegate.getObject(key);
			// Only the explicit architecture routes under review, not external JDK or
			// independent module lookup implementations.
			var route = StackWalker.getInstance().walk(frames -> frames
				.filter(frame -> switch (frame.getClassName()) {
					case "com.microproject.ui.menu.resource.ResourceManager" -> frame.getMethodName().equals("getString")
						|| frame.getMethodName().equals("getStringOrNull");
					case "com.microproject.ui.ribbon.ModernRibbonPanel" -> frame.getMethodName().equals("getStringOrNull")
						|| frame.getMethodName().equals("localized");
					case "com.microproject.ui.ribbon.SwingRibbonFactory" -> frame.getMethodName().equals("resolveStringOrNull");
					case "com.microproject.ui.ribbon.RibbonCommandCatalog" -> frame.getMethodName().equals("resolve");
					default -> false;
				}).map(frame -> frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1)
					+ "." + frame.getMethodName()).findFirst());
			route.ifPresent(name -> misses.merge(name, 1, Integer::sum));
			return null;
		}
	}
}
