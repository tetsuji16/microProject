/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Rectangle;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #765: the rows of docs/RIBBON_VISUAL_SPEC_JA.md that every tab has to keep. */
class RibbonVisualContractTest {
	private static final String TOKEN_PREFIX = "MicroProject.ribbon";
	private boolean originalDark;

	@BeforeEach
	void captureTheme() {
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restoreTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> installTheme(originalDark));
	}

	/** Standard and contextual tabs, in the narrowest window up to a full screen. */
	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void nothingIsCutOrOverlapsOnAnyTabAtAnyWidth(String language) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = createRibbon(Locale.of(language));
			ModernRibbonPanel ribbon = (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
			List<String> problems = new ArrayList<>();
			for (int width : new int[] { MainRibbonFrame.MINIMUM_SIZE.width, 1280, 1600, 1920 }) {
				for (String tab : MenuDefinitionSupport.ribbonTaskIds()) {
					if (tab.equals("FileRibbonTask")) continue;
					ribbon.setVisibleContextualTabs(contextual(tab) ? Set.of(tab) : Set.of());
					host.setSize(width, host.getPreferredSize().height);
					ribbon.selectTab(tab);
					for (int pass = 0; pass < 4; pass++) layOut(host);
					collectProblems(host, tab + " at " + width, problems);
				}
			}
			assertEquals("", String.join("\n", problems));
		});
	}

	/** Text stays readable on every state of a button, and each state has a look of its own. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyStateIsReadableAndDifferent(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			installTheme(dark);
			JToggleButton command = new JToggleButton("Command");
			FlatUiSupport.styleRibbonSmallButton(command);
			Color surface = FlatUiSupport.ribbonSurfaceColor();
			List<Color> states = List.of(surface, FlatUiSupport.commandButtonHoverBackground(command),
				FlatUiSupport.commandButtonPressedBackground(command), FlatUiSupport.commandButtonSelectedBackground(command));
			assertEquals(states.size(), Set.copyOf(states).size(), "normal, hover, pressed and selected look the same: " + states);
			for (Color fill : states) assertReadable(FlatUiSupport.labelForeground(), fill, "command text");
			assertReadable(FlatUiSupport.ribbonBandTitleForeground(), surface, "group name");
			for (Color fill : new Color[] { FlatUiSupport.ribbonChromeBackground(), FlatUiSupport.ribbonTabHoverColor() }) {
				assertReadable(FlatUiSupport.tabSelectedForeground(), fill, "selected tab");
				assertReadable(FlatUiSupport.tabUnselectedForeground(), fill, "tab");
			}
			assertVisible(FlatUiSupport.ribbonTabUnderlineColor(), FlatUiSupport.ribbonChromeBackground(), "underline of the selected tab");
			assertVisible(FlatUiSupport.commandButtonSelectedBorderColor(command), surface, "border of a selected command");
			assertVisible(FlatUiSupport.accentColor(), surface, "focus ring");
		});
	}

	private static void assertReadable(Color text, Color fill, String what) {
		assertTrue(ColorLuminance.contrast(text, fill) >= 4.5, what + ": " + ColorLuminance.contrast(text, fill) + " on " + fill);
	}

	private static void assertVisible(Color line, Color fill, String what) {
		assertTrue(ColorLuminance.contrast(line, fill) >= 3.0, what + ": " + ColorLuminance.contrast(line, fill) + " on " + fill);
	}

	/** The token table in the specification lists every ribbon default of the theme with its value. */
	@Test
	void theSpecificationListsTheTokensOfTheTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Map<String, String> actual = new TreeMap<>();
			for (boolean dark : new boolean[] { false, true }) {
				installTheme(dark);
				for (Object key : UIManager.getDefaults().keySet())
					if (key instanceof String name && name.startsWith(TOKEN_PREFIX))
						actual.merge(name.substring(TOKEN_PREFIX.length() - "ribbon".length()), text(UIManager.get(name)), (light, other) -> light + " " + other);
			}
			Map<String, String> documented = new TreeMap<>();
			Matcher row = Pattern.compile("(?m)^\\| `(ribbon\\w+)` \\| `([^`]+)` \\| `([^`]+)` \\|").matcher(specification());
			while (row.find()) documented.put(row.group(1), row.group(2) + " " + row.group(3));
			assertEquals(String.join("\n", rows(actual)), String.join("\n", rows(documented)));
		});
	}

	/** A matrix row without a living test proves nothing. */
	@Test
	void everyTestTheSpecificationNamesExists() throws Exception {
		Set<String> missing = new TreeSet<>();
		Matcher name = Pattern.compile("`(\\w+Test)(?:\\.(\\w+))?`").matcher(specification());
		int named = 0;
		while (name.find()) {
			named++;
			String[] test = { name.group(1), name.group(2) };
			try (var files = Files.walk(repositoryRoot().resolve("modules"))) {
				Path source = files.filter(file -> file.endsWith(test[0] + ".java") && file.toString().contains("src")).findFirst().orElse(null);
				if (source == null || test[1] != null && !Files.readString(source).contains(" " + test[1] + "("))
					missing.add(name.group());
			}
		}
		assertTrue(named > 0);
		assertEquals(Set.of(), missing);
	}

	private static List<String> rows(Map<String, String> tokens) {
		return tokens.entrySet().stream().map(token -> token.getKey() + " " + token.getValue()).toList();
	}

	private static String text(Object value) {
		return value instanceof Color color ? String.format("#%06X", color.getRGB() & 0xFFFFFF) : String.valueOf(value);
	}

	private static String specification() {
		try {
			return Files.readString(repositoryRoot().resolve("docs/RIBBON_VISUAL_SPEC_JA.md"));
		} catch (IOException failure) {
			throw new UncheckedIOException(failure);
		}
	}

	private static Path repositoryRoot() {
		Path directory = Path.of("").toAbsolutePath();
		while (!Files.isDirectory(directory.resolve("docs"))) directory = directory.getParent();
		return directory;
	}

	private static void collectProblems(JPanel host, String where, List<String> problems) {
		int bands = 0;
		for (Component component : UiComponentWalker.flatten(host)) {
			// The arrow of a split button is painted by the button itself.
			if (!visible(component, host) || component.getParent() instanceof AbstractButton) continue;
			if (ModernRibbonPanel.RIBBON_BAND_COMPONENT_NAME.equals(component.getName())) bands++;
			String text = component instanceof AbstractButton button ? button.getText()
				: component instanceof JLabel label ? label.getText() : null;
			if (text != null && !text.isBlank() && component.getWidth() < component.getPreferredSize().width)
				problems.add(where + ": \"" + text + "\" is " + component.getWidth() + " wide, needs " + component.getPreferredSize().width);
			if (component instanceof AbstractButton && component.getHeight() < component.getMinimumSize().height)
				problems.add(where + ": \"" + text + "\" is " + component.getHeight() + " high, needs " + component.getMinimumSize().height);
			if (component instanceof AbstractButton && !new Rectangle(component.getParent().getSize()).contains(component.getBounds()))
				problems.add(where + ": \"" + text + "\" " + component.getBounds() + " leaves its group " + component.getParent().getSize());
			if (component instanceof Container container) {
				Component[] children = container.getComponents();
				for (int first = 0; first < children.length; first++)
					for (int second = first + 1; second < children.length; second++)
						if (children[first].isVisible() && children[second].isVisible()
							&& children[first] instanceof AbstractButton a && children[second] instanceof AbstractButton b
							&& a.getBounds().intersects(b.getBounds()))
							problems.add(where + ": \"" + a.getText() + "\" and \"" + b.getText() + "\" overlap");
			}
		}
		if (bands == 0) problems.add(where + ": no group is shown");
	}

	private static boolean contextual(String tab) {
		var bundle = MenuDefinitionSupport.menuInternalBundle();
		return bundle.containsKey(tab + ".contextual") && Boolean.parseBoolean(bundle.getString(tab + ".contextual"));
	}

	private static boolean visible(Component component, Component root) {
		for (Component current = component; current != null && current != root; current = current.getParent())
			if (!current.isVisible()) return false;
		return true;
	}

	private static void installTheme(boolean dark) {
		ThemeManager.applyTheme(dark);
	}

	private static JPanel createRibbon(Locale locale) {
		var bundles = MenuDefinitionSupport.ribbonBundles(locale);
		ExtToolBarFactory buttons = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(), bundles);
		return new SwingRibbonFactory(new MenuRibbonCommandSource(buttons), bundles)
			.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
	}

	/** Without a window nothing validates on its own. */
	private static void layOut(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested) layOut(nested);
	}
}
