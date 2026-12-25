/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #1115: the File/Backstage navigation follows the Microsoft Project layout and the accent colour. */
class ModernRibbonBackstageNavigationTest {
	private static final List<String> SCROLLING_DESTINATIONS =
		List.of("home", "new", "open", "info", "save", "saveAs", "print", "export", "close", "account");

	private boolean originalDark;

	@BeforeEach
	void captureTheme() {
		originalDark = FlatUiSupport.isDarkTheme();
	}

	@AfterEach
	void restoreTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (originalDark)
				MicroProjectTheme.installDark();
			else
				MicroProjectTheme.installLight();
		});
	}

	@Test
	void backstagePlacementComesFromTheBundleAndRejectsUnknownPages() {
		java.util.ResourceBundle internal = MenuDefinitionSupport.ribbonBundles(Locale.ROOT)[0];
		List<String> pages = Arrays.stream(internal.getString("FileBackstagePages").split("\\s+")).toList();
		ModernRibbonPanel.BackstageLayout layout = ModernRibbonPanel.BackstageLayout.read(pages,
			internal.getString("FileBackstagePages.pinned"), internal.getString("FileBackstagePages.separatorAfter"));
		assertEquals("options", layout.pinnedPage());
		assertEquals("open", layout.separatorAfterPage());

		assertThrows(IllegalStateException.class,
			() -> ModernRibbonPanel.BackstageLayout.read(pages, "missing", "open"));
		assertThrows(IllegalStateException.class,
			() -> ModernRibbonPanel.BackstageLayout.read(pages, "options", "missing"));
		assertThrows(IllegalStateException.class,
			() -> ModernRibbonPanel.BackstageLayout.read(pages, "options", "options"));
	}

	@Test
	void destinationsFollowTheMicrosoftProjectOrderWithOptionsPinnedBelowTheScrollingList() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent backstage = openBackstage(Locale.ROOT);

			JComponent destinations = named(backstage, "officeBackstageDestinations");
			assertEquals(SCROLLING_DESTINATIONS, navigationIds(destinations));
			assertTrue(((AbstractButton) named(backstage, "officeBackstageNav-home")).isSelected(),
				"the Home destination is selected when Backstage opens");
			assertTrue(SwingUtilities.getAncestorOfClass(JScrollPane.class, destinations) != null,
				"the destinations scroll when the window is short");
			JComponent pinned = named(backstage, "officeBackstagePinned");
			assertEquals(List.of("options"), navigationIds(pinned));
			assertNull(SwingUtilities.getAncestorOfClass(JScrollPane.class, pinned),
				"Options must stay visible while the destinations scroll");
			List<Component> entries = List.of(destinations.getComponents());
			int open = entries.indexOf(named(backstage, "officeBackstageNav-open"));
			assertFalse(entries.get(open + 1) instanceof AbstractButton, "a separator follows Open");
			assertSame(named(backstage, "officeBackstageNav-info"), entries.get(open + 2));
		});
	}

	@Test
	void navigationUsesTheAccentColourWithReadableTextInBothThemes() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent light = openBackstage(Locale.ROOT);
			assertEquals(FlatUiSupport.ribbonAccentColor(), named(light, "officeBackstageNavigation").getBackground(),
				"the light navigation pane is the application accent colour");
			assertNavigationIsReadable(light, MicroProjectThemeTokens.light());

			MicroProjectTheme.installDark();
			assertNavigationIsReadable(openBackstage(Locale.ROOT), MicroProjectThemeTokens.dark());
		});
	}

	@Test
	void backIsAnIconButtonWithALocalizedAccessibleName() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			AbstractButton back = (AbstractButton) named(openBackstage(Locale.ROOT), "officeBackstageBack");
			assertNotNull(back.getIcon(), "Back is drawn as an icon");
			assertTrue(back.getText() == null || back.getText().isEmpty(), "Back has no visible caption");
			assertEquals("Back", back.getAccessibleContext().getAccessibleName());

			JComponent japanese = openBackstage(Locale.JAPANESE);
			assertEquals("戻る",
				((AbstractButton) named(japanese, "officeBackstageBack")).getAccessibleContext().getAccessibleName());
			assertEquals("上書き保存", ((AbstractButton) named(japanese, "officeBackstageNav-save")).getText());
		});
	}

	@Test
	void recentProjectsLocationKeepsBackstageOpenAndFocusesItsList() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			java.util.concurrent.atomic.AtomicInteger hides = new java.util.concurrent.atomic.AtomicInteger();
			JComponent backstage = openBackstage(Locale.ROOT, hides::incrementAndGet);
			((AbstractButton) named(backstage, "officeBackstageNav-open")).doClick(0);
			((AbstractButton) named(backstage, "officeBackstageCommand-RibbonRecentProjects")).doClick(0);
			assertEquals(0, hides.get(),
					"Recent Projects stays on the Open page instead of closing Backstage");
			assertNotNull(named(backstage, "officeBackstagePage-open"));
		});
	}

	@Test
	void upDownAndEnterAreBoundOnEveryNavigationEntry() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent backstage = openBackstage(Locale.ROOT);
			List<AbstractButton> entries = new ArrayList<>();
			entries.add((AbstractButton) named(backstage, "officeBackstageBack"));
			for (Component component : UiComponentWalker.flatten(backstage)) {
				if (component instanceof AbstractButton button && button.getName() != null
					&& button.getName().startsWith("officeBackstageNav-"))
					entries.add(button);
			}
			assertEquals(SCROLLING_DESTINATIONS.size() + 2, entries.size());
			for (AbstractButton entry : entries) {
				for (int key : new int[] { KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_ENTER }) {
					Object binding = entry.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(key, 0));
					assertNotNull(binding, entry.getName() + " key " + key);
					assertNotNull(entry.getActionMap().get(binding), entry.getName() + " action " + binding);
				}
			}
			AbstractButton info = (AbstractButton) named(backstage, "officeBackstageNav-info");
			Object activate = info.getInputMap(JComponent.WHEN_FOCUSED).get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
			info.getActionMap().get(activate).actionPerformed(
				new java.awt.event.ActionEvent(info, java.awt.event.ActionEvent.ACTION_PERFORMED, "enter"));
			assertTrue(info.isSelected(), "Enter opens the focused destination");
			assertNotNull(named(backstage, "officeBackstagePage-info"));
		});
	}

	/** Issue #1723: Backstage page captions come from the Japanese bundle, never raw keys or internal defaults. */
	/** A label resolver that gets a wrong key returns the key itself, which must never reach the user (#3257). */
	@Test
	void noPageShowsAResourceKeyInsteadOfItsText() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			for (Locale locale : List.of(Locale.ROOT, Locale.JAPANESE)) {
				JComponent backstage = openBackstage(locale);
				for (String page : List.of("home", "new", "open", "info", "saveAs", "export", "account")) {
					((AbstractButton) named(backstage, "officeBackstageNav-" + page)).doClick(0);
					for (Component component : UiComponentWalker.flatten(named(backstage, "officeBackstagePage-" + page))) {
						String text = component instanceof JLabel label ? label.getText()
							: component instanceof AbstractButton button ? button.getText() : null;
						if (text != null)
							assertFalse(text.matches("[a-z]+[A-Za-z]*(\\.[A-Za-z]+)*|FileBackstage.*"),
								locale + " " + page + " shows the key " + text);
					}
				}
			}
		});
	}

	@Test
	void openPageShowsItsJapaneseHeadings() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent backstage = openBackstage(Locale.JAPANESE);
			((AbstractButton) named(backstage, "officeBackstageNav-open")).doClick(0);
			List<String> texts = UiComponentWalker.flatten(named(backstage, "officeBackstagePage-open")).stream()
				.filter(JLabel.class::isInstance).map(component -> ((JLabel) component).getText()).toList();
			assertTrue(texts.containsAll(List.of("場所", "最近使ったアイテム")), texts.toString());
		});
	}

	@Test
	void infoAndOptionsPagesShowJapaneseCaptions() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent backstage = openBackstage(Locale.JAPANESE);

			((AbstractButton) named(backstage, "officeBackstageNav-info")).doClick(0);
			String link = ((AbstractButton) named(backstage, "officeBackstageInfoPropertiesLink")).getText();
			assertTrue(link.contains("プロジェクト情報"), link);

			((AbstractButton) named(backstage, "officeBackstageNav-options")).doClick(0);
			assertEquals("オプション",
				((AbstractButton) named(backstage, "officeBackstageCommand-RibbonBackstageOptions")).getText());
		});
	}

	/** Issue #3264: a wide card of the New page keeps its Japanese name on one line. */
	@Test
	void newPageCardsDoNotBreakJapaneseNamesInsideAWord() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JComponent backstage = openBackstage(Locale.JAPANESE);
			((AbstractButton) named(backstage, "officeBackstageNav-new")).doClick(0);
			assertEquals("新規マスタープロジェクト",
				((AbstractButton) named(backstage, "officeBackstageCommand-RibbonNewMasterProject")).getText());
		});
	}

	private static void assertNavigationIsReadable(JComponent backstage, MicroProjectThemeTokens tokens) {
		assertEquals(tokens.backstageNavigationBackground(),
			named(backstage, "officeBackstageNavigation").getBackground());
		AbstractButton selected = null;
		for (Component component : UiComponentWalker.flatten(backstage)) {
			if (component instanceof AbstractButton button && button.getName() != null
				&& button.getName().startsWith("officeBackstageNav-")) {
				assertEquals(tokens.backstageNavigationForeground(), button.getForeground(), button.getName());
				assertTrue(contrast(button.getForeground(), button.getBackground()) >= 4.5, button.getName());
				if (button.isSelected()) selected = button;
			}
		}
		assertNotNull(selected, "the first destination is selected when the Backstage opens");
		assertEquals(tokens.backstageNavigationSelectedBackground(), selected.getBackground());
	}

	private static double contrast(Color first, Color second) {
		double a = ColorLuminance.relativeLuminance(first);
		double b = ColorLuminance.relativeLuminance(second);
		return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
	}

	private static List<String> navigationIds(JComponent container) {
		List<String> ids = new ArrayList<>();
		for (Component component : container.getComponents()) {
			if (component instanceof AbstractButton button && button.getName() != null
				&& button.getName().startsWith("officeBackstageNav-"))
				ids.add(button.getName().substring("officeBackstageNav-".length()));
		}
		return ids;
	}

	private static JComponent named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream()
			.filter(JComponent.class::isInstance).map(JComponent.class::cast)
			.filter(component -> name.equals(component.getName())).findFirst()
			.orElseThrow(() -> new AssertionError("missing component: " + name));
	}

	private static JComponent openBackstage(Locale locale) {
		return openBackstage(locale, () -> { });
	}

	private static JComponent openBackstage(Locale locale, Runnable onHide) {
		SwingRibbonFactory factory = new SwingRibbonFactory(
			new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
				MenuDefinitionSupport.ribbonBundles(locale))),
			MenuDefinitionSupport.ribbonBundles(locale));
		JPanel host = factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
		ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
		List<JComponent> shown = new ArrayList<>();
		ribbon.setBackstageHost(new RibbonBackstageHost() {
			@Override
			public void show(JComponent backstageView, Runnable dismiss) {
				shown.add(backstageView);
			}

			@Override
			public void hide() {
				onHide.run();
			}
		});
		String fileTitle = MenuDefinitionSupport.menuBundle(locale).getString("FileRibbonTask.title");
		UiComponentWalker.flatten(host).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> fileTitle.equals(button.getText()) && button.getName() != null
				&& button.getName().startsWith("microProjectRibbonTab-")).findFirst().orElseThrow().doClick();
		assertEquals(1, shown.size(), "the File tab opens the Backstage");
		return shown.getFirst();
	}
}
