/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.UUID;
import java.util.prefs.Preferences;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.ui.view.views.DockableProjectToolView;

class ViewBarTest {
	private Preferences node;

	@BeforeEach
	void useThrowawayPreferences() {
		node = Preferences.userRoot().node("microproject-test/viewbar-" + UUID.randomUUID());
		ViewBarVisibility.replaceShared(new ViewBarVisibility(node));
	}

	@AfterEach
	void restorePreferences() throws Exception {
		ViewBarVisibility.replaceShared(null);
		node.removeNode();
	}

	private static <T extends Component> T find(Container root, Class<T> type, String name) {
		for (Component child : root.getComponents()) {
			if (type.isInstance(child) && name.equals(child.getName())) return type.cast(child);
			if (child instanceof Container container) {
				T found = find(container, type, name);
				if (found != null) return found;
			}
		}
		return null;
	}

	private static ViewBar bar(HeadlessDocumentFixture fx) {
		return find(fx.frame, ViewBar.class, "viewBar");
	}

	private static JToggleButton button(HeadlessDocumentFixture fx, String viewId) {
		return find(bar(fx), JToggleButton.class, "viewBar." + viewId);
	}

	private static Set<String> lit(HeadlessDocumentFixture fx) {
		Set<String> ids = new java.util.HashSet<>();
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar())
			if (button(fx, entry.viewId()).isSelected()) ids.add(entry.viewId());
		return ids;
	}

	/** These panels need a window owner, which a headless run cannot create. */
	private static void stubWindowedViews(HeadlessDocumentFixture fx) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {
			fx.frame.calendarView = new DockableProjectToolView(fx.project,
				MenuActionConstants.ACTION_CALENDAR_VIEW, new JPanel());
			fx.frame.teamPlannerView = new DockableProjectToolView(fx.project,
				MenuActionConstants.ACTION_DELEGATE_TASKS, new JPanel());
		});
	}

	private static void ribbon(HeadlessDocumentFixture fx, String commandId) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> fx.frame.getMenuManager().getToolBarFactory().getActionForId(commandId)
			.actionPerformed(new ActionEvent(new Object(), ActionEvent.ACTION_PERFORMED, commandId)));
	}

	private static JMenuItem popupItem(JPopupMenu popup, String name) {
		for (Component child : popup.getComponents())
			if (child instanceof JMenuItem item && name.equals(item.getName())) return item;
		return null;
	}

	private static void open(JPopupMenu popup) {
		for (PopupMenuListener listener : popup.getPopupMenuListeners())
			listener.popupMenuWillBecomeVisible(new PopupMenuEvent(popup));
	}

	@Test
	void isHiddenWhenNoChoiceHasBeenSaved() throws Exception {
		assertFalse(ViewBarVisibility.shared().isVisible());
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			assertFalse(bar(fx).isVisible());
		}
	}

	@Test
	void theLastItemOfTheGanttChartDropDownShowsAndHidesItWithAMatchingCheck() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				JPanel ribbon = fx.frame.getMenuManager().createRibbonPanel("StandardRibbon", () -> { });
				assertTrue(modern(ribbon).selectTab("ViewRibbonTask"));
				JCheckBoxMenuItem item = ganttDropDownViewBarItem(ribbon);
				assertNotNull(item, "View Bar must be the last item of the Gantt Chart drop-down");
				assertFalse(item.isSelected());
				item.doClick(0);
				assertTrue(bar(fx).isVisible());
				assertTrue(item.isSelected());
				item.doClick(0);
				assertFalse(bar(fx).isVisible());
				assertFalse(item.isSelected());
			});
		}
	}

	private static com.microproject.ui.ribbon.ModernRibbonPanel modern(Container root) {
		if (root instanceof com.microproject.ui.ribbon.ModernRibbonPanel panel) return panel;
		for (Component child : root.getComponents())
			if (child instanceof Container container) {
				var found = modern(container);
				if (found != null) return found;
			}
		return null;
	}

	private static JCheckBoxMenuItem ganttDropDownViewBarItem(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JComponent component
					&& component.getClientProperty("MicroProject.ribbon.controlMenu") instanceof JPopupMenu popup
					&& popup.getName().endsWith(".RibbonGantt")) {
				Component last = popup.getComponent(popup.getComponentCount() - 1);
				if (last instanceof JCheckBoxMenuItem item && item.getName().endsWith(".RibbonViewBar")) return item;
			}
			if (child instanceof Container container) {
				JCheckBoxMenuItem found = ganttDropDownViewBarItem(container);
				if (found != null) return found;
			}
		}
		return null;
	}

	@Test
	void theContextMenuOfTheBlankColumnHidesItInEveryWindow() throws Exception {
		ViewBarVisibility.shared().setVisible(true);
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First");
				HeadlessDocumentFixture other = new HeadlessDocumentFixture("Second")) {
			HeadlessDocumentFixture.onEdt(() -> {
				JPopupMenu popup = bar(fx).getComponentPopupMenu();
				open(popup);
				JMenuItem toggle = popupItem(popup, "viewBar.popup.toggle");
				assertTrue(toggle.isSelected());
				toggle.doClick(0);
				assertFalse(bar(fx).isVisible());
				assertFalse(bar(other).isVisible());
				assertEquals(Boolean.FALSE, fx.frame.getMenuManager()
					.getActionFromId(MenuActionConstants.ACTION_VIEW_BAR).getValue(javax.swing.Action.SELECTED_KEY));
			});
		}
	}

	@Test
	void theChoiceSurvivesARestart() throws Exception {
		ViewBarVisibility.shared().setVisible(true);
		ViewBarVisibility.replaceShared(new ViewBarVisibility(node));
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			assertTrue(bar(fx).isVisible());
			assertEquals(Boolean.TRUE, fx.frame.getMenuManager()
				.getActionFromId(MenuActionConstants.ACTION_VIEW_BAR).getValue(javax.swing.Action.SELECTED_KEY));
		}
	}

	@Test
	void everyIconAndContextMenuEntryShowsTheViewTheRibbonShows() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			stubWindowedViews(fx);
			assertEquals(List.of("Gantt", "TrackingGantt", "TaskUsageDetail", "Network", "CalendarView", "Resources",
				"ResourceUsageDetail", "Histogram", "DelegateTasks"),
				ViewCatalog.viewBar().stream().map(ViewCatalog.Entry::viewId).toList());
			for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
				var menus = fx.frame.getMenuManager();
				assertSame(menus.getToolBarFactory().getActionForId(entry.ribbonCommandId()), entry.action(menus),
					entry.viewId());
				reset(fx);
				ribbon(fx, entry.ribbonCommandId());
				Set<String> expected = fx.frame.activeViewIds();
				assertTrue(expected.contains(entry.viewId()), entry.viewId());

				reset(fx);
				HeadlessDocumentFixture.onEdt(() -> button(fx, entry.viewId()).doClick(0));
				assertEquals(expected, fx.frame.activeViewIds(), "button " + entry.viewId());
				assertEquals(expected, lit(fx), "highlight after button " + entry.viewId());

				reset(fx);
				HeadlessDocumentFixture.onEdt(() -> {
					JPopupMenu popup = bar(fx).getComponentPopupMenu();
					open(popup);
					popupItem(popup, "viewBar.popup." + entry.viewId()).doClick(0);
				});
				assertEquals(expected, fx.frame.activeViewIds(), "context menu " + entry.viewId());
			}
		}
	}

	private static void reset(HeadlessDocumentFixture fx) throws Exception {
		HeadlessDocumentFixture.onEdt(() -> {
			fx.frame.deactivateBottomView();
			fx.frame.activateGanttView();
		});
	}

	@Test
	void theHighlightFollowsViewsChangedFromTheRibbonAndSplitPanes() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			// The frame queues its first view activation; wait for it on the EDT before reading.
			reset(fx);
			assertEquals(Set.of("Gantt"), lit(fx));
			ribbon(fx, "RibbonResources");
			assertEquals(Set.of("Resources"), lit(fx));
			ribbon(fx, "RibbonHistogram");
			assertEquals(Set.of("Resources", "Histogram"), lit(fx));
			HeadlessDocumentFixture.onEdt(fx.frame::deactivateBottomView);
			assertEquals(Set.of("Resources"), lit(fx));
			ribbon(fx, "RibbonTrackingGantt");
			assertEquals(Set.of("TrackingGantt"), lit(fx));
			ribbon(fx, "RibbonTaskSheet");
			assertEquals(Set.of(), lit(fx));
		}
	}

	@Test
	void theKeyboardMovesBetweenAndShowsViews() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				JToggleButton gantt = button(fx, "Gantt");
				JToggleButton tracking = button(fx, "TrackingGantt");
				JToggleButton last = button(fx, "DelegateTasks");
				for (int[] key : new int[][] { { KeyEvent.VK_UP }, { KeyEvent.VK_DOWN }, { KeyEvent.VK_ENTER } })
					assertNotNull(gantt.getActionMap().get(gantt.getInputMap().get(KeyStroke.getKeyStroke(key[0], 0))));
				assertTrue(gantt.isFocusable());
				assertSame(tracking, bar(fx).neighbor(gantt, 1));
				assertSame(last, bar(fx).neighbor(gantt, -1));
				tracking.getActionMap().get(tracking.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)))
					.actionPerformed(new ActionEvent(tracking, ActionEvent.ACTION_PERFORMED, "enter"));
				assertEquals(Set.of("TrackingGantt"), fx.frame.activeViewIds());
			});
		}
	}

	@Test
	void switchingViewsNeverDisablesAButtonWhichWouldMoveTheKeyboardFocus() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			reset(fx);
			List<String> disabled = new java.util.ArrayList<>();
			HeadlessDocumentFixture.onEdt(() -> {
				for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
					JToggleButton button = button(fx, entry.viewId());
					button.addPropertyChangeListener("enabled", event -> disabled.add(entry.viewId()));
				}
				button(fx, "TaskUsageDetail").doClick(0);
			});
			assertEquals(List.of(), disabled);
		}
	}

	@Test
	void everyButtonHasAnEnglishAndJapaneseName() throws Exception {
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
				JToggleButton button = button(fx, entry.viewId());
				assertEquals(entry.name(), button.getToolTipText());
				assertEquals(entry.name(), button.getAccessibleContext().getAccessibleName());
				assertNotNull(button.getIcon());
				for (Locale locale : List.of(Locale.ROOT, Locale.JAPANESE)) {
					ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.ui.menu.menu", locale,
						ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
					assertFalse(bundle.getString(entry.textKey()).isBlank(), entry.textKey() + " " + locale);
					assertEquals(locale, bundle.getLocale(), entry.textKey());
				}
			}
		}
	}

	@Test
	void aShortWindowKeepsEveryViewReachableByScrolling() throws Exception {
		ViewBarVisibility.shared().setVisible(true);
		try (HeadlessDocumentFixture fx = new HeadlessDocumentFixture("First")) {
			HeadlessDocumentFixture.onEdt(() -> {
				ViewBar bar = bar(fx);
				int full = bar.getPreferredSize().width;
				bar.setSize(full, 100);
				assertTrue(bar.getPreferredSize().width > full, "room for the scroll bar");
			});
		}
	}

	@Test
	void theNineGlyphsAreOneFamilyAndAllDifferent() throws Exception {
		Set<String> drawings = new java.util.HashSet<>();
		for (ViewCatalog.Entry entry : ViewCatalog.viewBar()) {
			java.net.URL url = com.microproject.ui.view.IconManager.getURL(entry.iconId());
			assertTrue(url.getPath().endsWith(".svg"), entry.viewId());
			try (var stream = url.openStream()) {
				String svg = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
				assertTrue(svg.contains("viewBox=\"0 0 32 32\"") && svg.contains("stroke-width=\"2.8\""), entry.viewId());
				assertTrue(drawings.add(svg.replaceAll("\\s", "")), "same picture: " + entry.viewId());
			}
		}
	}

	@Test
	void theActiveViewStandsOutInBothThemes() throws Exception {
		boolean dark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			for (boolean theme : new boolean[] { false, true }) {
				HeadlessDocumentFixture.onEdt(() -> com.microproject.ui.theme.ThemeManager.applyTheme(theme));
				double fill = luminance((java.awt.Color) javax.swing.UIManager.get("MicroProject.accentColor"));
				double surface = luminance(com.microproject.ui.util.FlatUiSupport.panelBackground());
				double contrast = (Math.max(fill, surface) + 0.05) / (Math.min(fill, surface) + 0.05);
				// The glyph takes the surface colour on the accent fill, and the fill sits on the surface.
				assertTrue(contrast >= 3, (theme ? "dark " : "light ") + contrast);
			}
		} finally {
			HeadlessDocumentFixture.onEdt(() -> com.microproject.ui.theme.ThemeManager.applyTheme(dark));
		}
	}

	private static double luminance(java.awt.Color color) {
		float[] rgb = color.getRGBColorComponents(null);
		double[] linear = new double[3];
		for (int i = 0; i < 3; i++)
			linear[i] = rgb[i] <= 0.04045 ? rgb[i] / 12.92 : Math.pow((rgb[i] + 0.055) / 1.055, 2.4);
		return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
	}
}
