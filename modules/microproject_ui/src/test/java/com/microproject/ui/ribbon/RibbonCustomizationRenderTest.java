/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.prefs.Preferences;

import javax.swing.AbstractButton;
import javax.swing.Action;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.ribbon.RibbonCustomization.CustomGroup;
import com.microproject.ui.ribbon.RibbonCustomization.CustomTab;

/** Locks how a saved {@link RibbonCustomization} is rendered by the ribbon. */
class RibbonCustomizationRenderTest {
	private static final String KEY = "ribbonCustomization";
	private final Preferences preferences = Preferences.userNodeForPackage(RibbonDisplayPreferences.class);
	private String previousValue;

	@BeforeEach
	void isolatePreferences() {
		previousValue = preferences.get(KEY, null);
		preferences.remove(KEY);
	}

	@AfterEach
	void restorePreferences() {
		if (previousValue == null) preferences.remove(KEY);
		else preferences.put(KEY, previousValue);
	}

	private static SwingRibbonFactory factory() {
		return MenuManager.getInstance(MenuActionMapSupport.noopActionMap()).getRibbonFactory();
	}

	private static List<String> tabIds(SwingRibbonModel model) {
		return model.getTabs().stream().map(SwingRibbonModel.RibbonTab::getId).toList();
	}

	private static String signature(SwingRibbonModel model) {
		StringBuilder text = new StringBuilder();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			text.append(tab.getId()).append('|').append(tab.getTitle()).append('|').append(tab.isContextual())
				.append('|').append(tab.getAccessKey()).append('\n');
			for (SwingRibbonModel.RibbonBand band : tab.getBands()) {
				text.append("  ").append(band.getId()).append('|').append(band.getTitle()).append('\n');
				for (SwingRibbonModel.RibbonButton button : band.getButtons()) {
					text.append("    ").append(button.getId()).append('|').append(button.getKeyTip()).append('|')
						.append(button.getPriority()).append('\n');
				}
			}
		}
		return text.toString();
	}

	private static RibbonCustomization custom(List<String> order, Set<String> hidden, List<CustomTab> tabs,
		Map<String, List<CustomGroup>> groups) {
		return new RibbonCustomization(order, hidden, tabs, groups);
	}

	@Test
	void noCustomizationLeavesTheDefaultRibbonUnchanged() {
		SwingRibbonModel saved = factory().createModel(MenuManager.STANDARD_RIBBON, null);
		SwingRibbonModel none = factory().createModel(MenuManager.STANDARD_RIBBON, null, RibbonCustomization.none());
		assertEquals(signature(none), signature(saved));
		assertEquals("FileRibbonTask", tabIds(none).get(0));
	}

	@Test
	void customTabsFollowTheDefaultTabsInListOrder() {
		SwingRibbonModel base = factory().createModel(MenuManager.STANDARD_RIBBON, null, RibbonCustomization.none());
		RibbonCustomization customization = custom(List.of(), Set.of(), List.of(
			new CustomTab("first-tab", "First", List.of(new CustomGroup("g1", "Edit", List.of("RibbonFind")))),
			new CustomTab("second-tab", "Second", List.of())), Map.of());
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, customization);
		List<String> expected = new ArrayList<>(tabIds(base));
		expected.addAll(List.of("first-tab", "second-tab"));
		assertEquals(expected, tabIds(model));
		SwingRibbonModel.RibbonTab first = tab(model, "first-tab");
		assertEquals("First", first.getTitle());
		assertEquals("Edit", first.getBands().get(0).getTitle());
		assertEquals("RibbonFind", first.getBands().get(0).getButtons().get(0).getId());
	}

	@Test
	void customGroupOnADefaultTabFollowsItsDefaultGroups() {
		SwingRibbonModel base = factory().createModel(MenuManager.STANDARD_RIBBON, null, RibbonCustomization.none());
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, custom(List.of(), Set.of(),
			List.of(), Map.of("ViewRibbonTask", List.of(new CustomGroup("g-view", "Mine", List.of("RibbonFind"))))));
		SwingRibbonModel.RibbonTab before = tab(base, "ViewRibbonTask");
		SwingRibbonModel.RibbonTab after = tab(model, "ViewRibbonTask");
		assertEquals(before.getBands().size() + 1, after.getBands().size());
		assertEquals("g-view", after.getBands().get(after.getBands().size() - 1).getId());
		assertEquals(tabIds(base), tabIds(model));
	}

	@Test
	void hiddenDefaultTabIsOmittedAndFileStaysFirstEvenWhenOrdered() {
		RibbonCustomization customization = custom(List.of("ViewRibbonTask", "TaskRibbonTask"),
			Set.of("HelpRibbonTask"), List.of(), Map.of());
		SwingRibbonModel base = factory().createModel(MenuManager.STANDARD_RIBBON, null, RibbonCustomization.none());
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, customization);
		List<String> ids = tabIds(model);
		assertEquals("FileRibbonTask", ids.get(0));
		assertFalse(ids.contains("HelpRibbonTask"));
		// Task and View swap their default positions; every other tab keeps its place.
		List<String> expected = new ArrayList<>(tabIds(base));
		expected.remove("HelpRibbonTask");
		int task = expected.indexOf("TaskRibbonTask");
		int view = expected.indexOf("ViewRibbonTask");
		expected.set(task, "ViewRibbonTask");
		expected.set(view, "TaskRibbonTask");
		assertEquals(expected, ids);
	}

	@Test
	void hiddenTabHasNoTabButtonAndFileCannotBeHidden() throws Exception {
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null,
			custom(List.of(), Set.of("HelpRibbonTask", "FileRibbonTask"), List.of(), Map.of()));
		assertFalse(tabIds(model).contains("HelpRibbonTask"));
		assertEquals("FileRibbonTask", tabIds(model).get(0));
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = factory().createPanel(model, null);
			assertNull(find(host, "microProjectRibbonTab-HelpRibbonTask"));
			assertNotNull(find(host, "microProjectRibbonTab-TaskRibbonTask"));
		});
	}

	@Test
	void customTabsGetTheOfficeFallbackKeyTipsInDisplayOrder() {
		RibbonCustomization customization = custom(List.of(), Set.of(), List.of(
			new CustomTab("first-tab", "First", List.of(new CustomGroup("g1", "Edit", List.of("RibbonCut")))),
			new CustomTab("second-tab", "Second", List.of())), Map.of());
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, customization);
		assertEquals("Y1", tab(model, "first-tab").getAccessKey());
		assertEquals("Y2", tab(model, "second-tab").getAccessKey());
		assertEquals(signature(model),
			signature(factory().createModel(MenuManager.STANDARD_RIBBON, null, customization)),
			"the same customization must always produce the same tab KeyTips");
		Set<String> defaultTips = new HashSet<>();
		for (SwingRibbonModel.RibbonTab tab : model.getTabs()) {
			if (tab.getId().equals("first-tab") || tab.getId().equals("second-tab")) continue;
			if (tab.getAccessKey() != null) defaultTips.add(tab.getAccessKey().trim().toUpperCase(Locale.ROOT));
		}
		assertFalse(defaultTips.contains("Y1"), "a custom tab KeyTip must not take a default tab KeyTip");
		assertFalse(defaultTips.contains("Y2"), "a custom tab KeyTip must not take a default tab KeyTip");
	}

	@Test
	void aCustomGroupKeepsTheCanonicalKeyTipOfItsCommand() {
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, custom(List.of(), Set.of(),
			List.of(new CustomTab("first-tab", "First", List.of(new CustomGroup("g1", "Edit", List.of("RibbonCut"))))),
			Map.of()));
		SwingRibbonModel.RibbonButton cut = tab(model, "first-tab").getBands().get(0).getButtons().get(0);
		assertEquals("RibbonCut", cut.getId());
		assertEquals("X", cut.getKeyTip(), "a command added to a custom group keeps its canonical KeyTip");
	}

	@Test
	void customGroupsResolveExactAndPrefixConflictsBeforeAllocatingFallbacks() {
		RibbonCustomization customization = custom(List.of(), Set.of(), List.of(), Map.of("TaskRibbonTask", List.of(
			new CustomGroup("g-conflict", "Conflicts", List.of("RibbonDrawLine", "RibbonColumnSettings", "RibbonCopy")),
			new CustomGroup("g-preferred", "Preferred", List.of("RibbonCriticalTasks", "RibbonGridlines")))));
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null, customization);
		var task = tab(model, "TaskRibbonTask");
		var tips = new java.util.LinkedHashMap<String, String>();
		var placements = new java.util.LinkedHashMap<String, String>();
		for (var band : task.getBands()) {
			for (var button : band.getButtons()) {
				String tip = button.getKeyTip();
				assertNotNull(tip, button.getId());
				for (String used : tips.keySet()) {
					assertFalse(used.startsWith(tip) || tip.startsWith(used),
						"conflicting " + tip + "/" + used + ": " + button.getId() + "/" + tips.get(used));
				}
				tips.put(tip, button.getId());
				placements.put(band.getId() + "/" + button.getId(), tip);
			}
		}
		assertEquals("DL", placements.get("TaskEditingRibbonBand/RibbonDelete"));
		assertEquals("C", placements.get("TaskClipboardRibbonBand/RibbonCopy"));
		assertEquals("GR", placements.get("g-preferred/RibbonGridlines"), "reserve non-conflicting canonical keys first");
		assertEquals(signature(model), signature(factory().createModel(MenuManager.STANDARD_RIBBON, null,
			RibbonCustomization.parse(customization.serialize()))), "save/reload must regenerate the same keys");
		var reversed = custom(List.of(), Set.of(), List.of(), Map.of("TaskRibbonTask", List.of(
			new CustomGroup("g-preferred", "Renamed", List.of("RibbonGridlines", "RibbonCriticalTasks")),
			new CustomGroup("g-conflict", "Renamed", List.of("RibbonCopy", "RibbonColumnSettings", "RibbonDrawLine")))));
		var reordered = tab(factory().createModel(MenuManager.STANDARD_RIBBON, null, reversed), "TaskRibbonTask");
		for (var band : reordered.getBands()) {
			for (var button : band.getButtons()) {
				assertEquals(placements.get(band.getId() + "/" + button.getId()), button.getKeyTip(),
					"reordering or renaming a group must not change its keys");
			}
		}
	}

	@Test
	void customTabReservesLaterCanonicalKeysBeforeFallbackAndKeepsUnassignedCommands() {
		var customization = custom(List.of(), Set.of(), List.of(new CustomTab("my-tab", "Mine", List.of(
			new CustomGroup("g1", "Edit", List.of("RibbonCopy", "RibbonCriticalTasks", "RibbonGridlines", "RibbonNewProject")),
			new CustomGroup("g2", "Edit too", List.of("RibbonCopy"))))), Map.of());
		var tab = tab(model(Map.of("RibbonGridlines.keytip", "Y0"), customization), "my-tab");
		var first = tab.getBands().getFirst().getButtons();
		assertEquals("C", first.get(0).getKeyTip());
		assertEquals("Y0", first.get(2).getKeyTip(), "a later canonical key must not be consumed as fallback");
		assertNull(first.get(3).getKeyTip(), "unassigned standard command remains unassigned");
		assertEquals("Y2", first.get(1).getKeyTip(), "different command has its own deterministic fallback");
		assertEquals("Y1", tab.getBands().get(1).getButtons().getFirst().getKeyTip(),
			"a second placement of the same command has a different key, not a masked duplicate");
		var removed = custom(List.of(), Set.of(), List.of(new CustomTab("my-tab", "Mine", List.of(
			new CustomGroup("g1", "Edit", List.of("RibbonCriticalTasks", "RibbonGridlines", "RibbonNewProject"))))), Map.of());
		var after = tab(model(Map.of("RibbonGridlines.keytip", "Y0"), removed), "my-tab").getBands().getFirst().getButtons();
		assertEquals("C", after.getFirst().getKeyTip(), "removing the conflict restores the canonical key");
		assertEquals("Y0", after.get(1).getKeyTip());
	}

	@Test
	void fallbackKeysComeFromOnePassAndMatchASearchFromTheStart() {
		assertOnePassMatchesRestart(List.of("C", "Y3", "ZA"), 40);
		// More placements than keys: the search must end once, not once for each remaining placement.
		var allButTwoLeads = "ABCDEFGHIJKLMNOPQRSTUVWX0123456789".chars().mapToObj(Character::toString).toList();
		assertOnePassMatchesRestart(allButTwoLeads, 100);
	}

	private static void assertOnePassMatchesRestart(List<String> standardKeys, int placements) {
		var standard = new java.util.ArrayList<SwingRibbonModel.RibbonButton>();
		for (String key : standardKeys) standard.add(keyed("standard-" + key, key));
		var mine = new java.util.ArrayList<SwingRibbonModel.RibbonButton>();
		for (int i = 0; i < placements; i++) mine.add(keyed("custom-%04d".formatted(i), "C"));
		var candidates = RibbonCustomKeyTips.fallbackCandidates();
		var examined = new java.util.ArrayList<String>();
		var resolved = RibbonCustomKeyTips.resolve("one-pass", List.of(new SwingRibbonModel.RibbonBand("standard", "Standard", standard)),
			List.of(new SwingRibbonModel.RibbonBand("mine", "Mine", mine)), new java.util.Iterator<>() {
				@Override public boolean hasNext() { return candidates.hasNext(); }
				@Override public String next() {
					String tip = candidates.next();
					examined.add(tip);
					return tip;
				}
			});

		var all = new java.util.ArrayList<String>();
		RibbonCustomKeyTips.fallbackCandidates().forEachRemaining(all::add);
		assertEquals(36 * 36, Set.copyOf(all).size());
		var used = new java.util.HashSet<>(standardKeys);
		var expected = new java.util.ArrayList<String>();
		for (int i = 0; i < placements; i++) {
			String tip = all.stream().filter(key -> !RibbonCustomKeyTips.conflicts(used, key)).findFirst().orElse(null);
			if (tip != null) used.add(tip);
			expected.add(tip);
		}
		assertEquals(expected, resolved.getFirst().getButtons().stream().map(button -> button.getKeyTip()).toList(),
			"the chosen keys must not change");
		assertEquals(examined.size(), Set.copyOf(examined).size(), "no candidate may be examined twice");
	}

	private static SwingRibbonModel.RibbonButton keyed(String id, String keyTip) {
		return new SwingRibbonModel.RibbonButton(id, SwingRibbonModel.ButtonPriority.MEDIUM)
			.withControl(com.microproject.ribbon.RibbonControlKind.BUTTON, List.of(), keyTip);
	}

	@Test
	void exhaustingEveryLegalPrefixKeepsTheCustomButtonWithoutAnAmbiguousKey() throws Exception {
		var canonical = factory().createModel(MenuManager.STANDARD_RIBBON, null, RibbonCustomization.none());
		var line = tab(canonical, "FormatRibbonTask").getBands().stream().flatMap(band -> band.getButtons().stream())
			.filter(button -> "RibbonDrawLine".equals(button.getId())).findFirst().orElseThrow();
		var allPrefixes = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".chars()
			.mapToObj(code -> new SwingRibbonModel.RibbonButton("occupied-" + (char) code, SwingRibbonModel.ButtonPriority.MEDIUM)
				.withControl(com.microproject.ribbon.RibbonControlKind.BUTTON, List.of(), Character.toString(code))).toList();
		var resolved = RibbonCustomKeyTips.resolve("overflow-tab",
			List.of(new SwingRibbonModel.RibbonBand("occupied", "Occupied", allPrefixes)),
			List.of(new SwingRibbonModel.RibbonBand("mine", "Mine", List.of(line))));
		assertEquals(1, resolved.getFirst().getButtons().size(), "exhaustion must not discard the placement");
		var remaining = resolved.getFirst().getButtons().getFirst();
		assertEquals(line.getId(), remaining.getId());
		assertEquals(line.getActivation(), remaining.getActivation());
		assertNull(remaining.getKeyTip(), "no key can be allocated without stealing a prefix");
		// Render only the retained real custom command, not the artificial occupied namespace.
		SwingUtilities.invokeAndWait(() -> {
			var renderedModel = new SwingRibbonModel("overflow-test", List.of(new SwingRibbonModel.RibbonTab("overflow-tab", "Overflow", resolved)), List.of());
			JPanel host = factory().createPanel(renderedModel, () -> { });
			var control = com.microproject.ui.menu.testsupport.UiComponentWalker.flatten(host).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> line.getId().equals(button.getActionCommand())).findFirst().orElseThrow();
			assertTrue(control.isEnabled());
			var clicks = new java.util.concurrent.atomic.AtomicInteger();
			control.addActionListener(event -> clicks.incrementAndGet());
			control.doClick(0);
			assertEquals(1, clicks.get(), "a no-KeyTip fallback must still be clickable");
		});
	}

	@Test
	void aCustomTabSkipsAFallbackKeyTipAnotherTabAlreadyUses() {
		SwingRibbonModel model = model(Map.of("ViewRibbonTask.accessKey", "Y1"), custom(List.of(), Set.of(),
			List.of(new CustomTab("first-tab", "First", List.of())), Map.of()));
		assertEquals("Y2", tab(model, "first-tab").getAccessKey());
	}

	@Test
	void aFallbackKeyTipThatPrefixesATakenOneIsSkipped() {
		Set<String> used = new HashSet<>(Set.of("Y1", "Y10"));
		assertEquals("Y2", SwingRibbonFactory.nextCustomTabAccessKey(used),
			"Y1 only narrows to the taken tips, so the next custom tab takes Y2");
		assertTrue(used.contains("Y2"), "the assigned KeyTip is reserved for the next tab");
	}

	@Test
	void tenCustomTabsKeepPrefixFreeKeyTips() {
		List<CustomTab> tabs = new ArrayList<>();
		for (int index = 0; index < 10; index++) {
			tabs.add(new CustomTab("tab-" + index, "Tab " + index, List.of()));
		}
		SwingRibbonModel model = factory().createModel(MenuManager.STANDARD_RIBBON, null,
			custom(List.of(), Set.of(), tabs, Map.of()));
		List<String> tips = new ArrayList<>();
		for (int index = 0; index < 10; index++) {
			tips.add(tab(model, "tab-" + index).getAccessKey());
		}
		assertEquals("Y9", tips.get(8));
		assertEquals("Z1", tips.get(9), "a tenth custom tab must not take a KeyTip that prefixes Y1");
		for (String outer : tips) {
			for (String inner : tips) {
				if (outer.equals(inner)) continue;
				assertFalse(inner.startsWith(outer),
					"KeyTip " + inner + " narrows through " + outer + " instead of running it");
			}
		}
	}

	@Test
	void customTabButtonSharesTheActionOfTheDefaultTabButton() throws Exception {
		RibbonCustomization customization = custom(List.of(), Set.of(), List.of(
			new CustomTab("my-tab", "Mine", List.of(new CustomGroup("g1", "Edit", List.of("RibbonFind"))))), Map.of());
		SwingUtilities.invokeAndWait(() -> {
			SwingRibbonFactory factory = factory();
			SwingRibbonModel model = factory.createModel(MenuManager.STANDARD_RIBBON, null, customization);
			JPanel host = factory.createPanel(model, null);
			RibbonController ribbon = (RibbonController) host.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
			assertTrue(ribbon.selectTab("TaskRibbonTask"));
			assertTrue(ribbon.selectTab("my-tab"));
			IdentityHashMap<Action, Boolean> actions = new IdentityHashMap<>();
			int buttons = 0;
			for (Object button : factory.getButtonsFromId("RibbonFind")) {
				if (button instanceof AbstractButton abstractButton && abstractButton.getAction() != null) {
					actions.put(abstractButton.getAction(), true);
					buttons++;
				}
			}
			assertTrue(buttons >= 2, "the command is shown on its default tab and in the custom tab");
			assertEquals(1, actions.size(), "one canonical Action serves every button of the command");
		});
	}

	@Test
	void selectTabKeepsExistingTabAndRejectsMissingOnes() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = factory().createPanel(factory().createModel(MenuManager.STANDARD_RIBBON, null,
				custom(List.of(), Set.of("HelpRibbonTask"), List.of(), Map.of())), null);
			RibbonController ribbon = (RibbonController) host.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
			assertTrue(ribbon.selectTab("ViewRibbonTask"));
			assertEquals("ViewRibbonTask", ribbon.getSelectedTabId());
			assertFalse(ribbon.selectTab("HelpRibbonTask"));
			assertEquals("ViewRibbonTask", ribbon.getSelectedTabId());
			assertFalse(ribbon.selectTab("FileRibbonTask"));
		});
	}

	@Test
	void resizeAfterReleaseDoesNotRegisterTheRetiredRibbonControlsAgain() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			SwingRibbonFactory factory = factory();
			JPanel host = factory.createPanel(factory.createModel(MenuManager.STANDARD_RIBBON, null), null);
			RibbonController ribbon = (RibbonController) host.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
			java.awt.Component panel = (java.awt.Component) ribbon;
			int before = factory.getRibbonControlsFromId("RibbonFind").size();
			ribbon.releaseCommandControls();
			int released = factory.getRibbonControlsFromId("RibbonFind").size();
			panel.setSize(panel.getWidth() + 200, Math.max(panel.getHeight(), 100));
			for (java.awt.event.ComponentListener listener : panel.getComponentListeners()) {
				listener.componentResized(new java.awt.event.ComponentEvent(panel, java.awt.event.ComponentEvent.COMPONENT_RESIZED));
			}
			assertTrue(released <= before);
			assertEquals(released, factory.getRibbonControlsFromId("RibbonFind").size(),
				"a resize after release must not register the controls of the retired ribbon");
		});
	}

	@Test
	void customGroupsKeyedToTheFileTabAreRejectedRatherThanDropped() {
		RibbonCustomization customization = custom(List.of(), Set.of(), List.of(),
			Map.of("FileRibbonTask", List.of(new CustomGroup("g-file", "Mine", List.of("RibbonFind")))));
		assertTrue(customization.defaultTabGroups().isEmpty());
	}

	@Test
	void initialSelectionSkipsAnInvisibleContextualTabThatCustomOrderPlacedFirst() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = factory().createPanel(factory().createModel(MenuManager.STANDARD_RIBBON, null,
				custom(List.of("FormatRibbonTask", "TaskRibbonTask"), Set.of(), List.of(), Map.of())), null);
			RibbonController ribbon = (RibbonController) host.getClientProperty(RibbonController.CONTEXTUAL_TABS_PROPERTY);
			assertNotNull(ribbon.getSelectedTabId());
			assertFalse("FormatRibbonTask".equals(ribbon.getSelectedTabId()));
		});
	}

	/** Builds the standard model with bundle overrides, the same way the key-tip tests inject resources. */
	private static SwingRibbonModel model(Map<String, String> overrides, RibbonCustomization customization) {
		ResourceBundle[] base = MenuDefinitionSupport.ribbonBundles(Locale.ROOT);
		ResourceBundle[] bundles = new ResourceBundle[base.length + 1];
		bundles[0] = new ListResourceBundle() {
			@Override
			protected Object[][] getContents() {
				return overrides.entrySet().stream()
					.map(entry -> new Object[] { entry.getKey(), entry.getValue() })
					.toArray(Object[][]::new);
			}
		};
		System.arraycopy(base, 0, bundles, 1, base.length);
		return new SwingRibbonFactory(new MenuRibbonCommandSource(
			new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles)), bundles)
			.createModel(MenuManager.STANDARD_RIBBON, null, customization);
	}

	private static SwingRibbonModel.RibbonTab tab(SwingRibbonModel model, String id) {
		return model.getTabs().stream().filter(tab -> tab.getId().equals(id)).findFirst().orElseThrow();
	}

	private static Component find(Container root, String name) {
		for (Component child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container container) {
				Component found = find(container, name);
				if (found != null) return found;
			}
		}
		return null;
	}
}
