/*
 * Copyright (c) 2026 microProject
 * Licensed under the MIT License.
 */
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;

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
	private LookAndFeel originalLookAndFeel;

	@BeforeEach
	void captureTheme() {
		originalDark = ThemeManager.isDark();
		originalLookAndFeel = UIManager.getLookAndFeel();
	}

	@AfterEach
	void restoreTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			installTheme(originalDark);
			try {
				UIManager.setLookAndFeel(originalLookAndFeel);
			} catch (UnsupportedLookAndFeelException failure) {
				throw new AssertionError(failure);
			}
		});
	}

	/** Standard and contextual tabs, in the narrowest window up to a full screen. */
	@ParameterizedTest
	@ValueSource(strings = { "en", "ja" })
	void nothingIsCutOrOverlapsOnAnyTabAtAnyWidth(String language) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			installTheme(false);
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

	/** Each state has a look of its own, and the text stays readable on it. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void everyStateIsReadableAndDifferent(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			installTheme(dark);
			Sample command = new Sample();
			FlatUiSupport.styleRibbonSmallButton(command);
			Color surface = FlatUiSupport.ribbonSurfaceColor();
			assertStates(command, surface, List.of(surface, token("CommandHoverBackground"),
				token("CommandPressedBackground"), token("CommandSelectedBackground")));
			assertReadable(FlatUiSupport.ribbonBandTitleForeground(), surface, "group name");
			assertVisible(FlatUiSupport.ribbonAccentColor(), surface, "frame of a selected or focused command");

			Sample tab = new Sample();
			FlatUiSupport.styleRibbonTabButton(tab);
			Color chrome = FlatUiSupport.ribbonChromeBackground();
			// The selected tab has a line instead of a fill.
			assertStates(tab, chrome, List.of(chrome, token("TabHoverColor"), token("TabPressedBackground"), chrome));
			assertVisible(FlatUiSupport.ribbonAccentColor(), chrome, "line of the selected tab and frame of the focused one");
		});
	}

	/** At rest, under the pointer, pressed and selected; then each of them with the keyboard focus. */
	private static void assertStates(Sample button, Color behind, List<Color> fills) {
		List<BufferedImage> looks = new ArrayList<>();
		for (int state = 0; state < fills.size(); state++) {
			button.getModel().setRollover(state == 1 || state == 2);
			button.getModel().setArmed(state == 2);
			button.getModel().setPressed(state == 2);
			button.setSelected(state == 3);
			button.focused = false;
			BufferedImage look = paint(button, behind);
			assertEquals(text(fills.get(state)), text(new Color(look.getRGB(8, 5))), button.getText() + " fill in state " + state);
			assertReadable(button.getForeground(), fills.get(state), "text in state " + state);
			for (BufferedImage other : looks) assertFalse(same(look, other), "state " + state + " looks like another one");
			looks.add(look);
			if (state == 2) continue;
			button.focused = true;
			assertFalse(same(look, paint(button, behind)), "the focus cannot be seen in state " + state);
			button.getModel().setPressed(false);
		}
	}

	private static BufferedImage paint(Sample button, Color behind) {
		button.setSize(120, 30);
		BufferedImage image = new BufferedImage(120, 30, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(behind);
		graphics.fillRect(0, 0, 120, 30);
		button.paint(graphics);
		graphics.dispose();
		return image;
	}

	private static boolean same(BufferedImage first, BufferedImage second) {
		return Arrays.equals(first.getRGB(0, 0, 120, 30, null, 0, 120), second.getRGB(0, 0, 120, 30, null, 0, 120));
	}

	private static Color token(String name) {
		return UIManager.getColor(TOKEN_PREFIX + name);
	}

	/** A button without a window that can be told that it has the focus. */
	private static final class Sample extends JToggleButton {
		private static final long serialVersionUID = 1L;
		private boolean focused;

		Sample() {
			super("Sample");
		}

		@Override
		public boolean isFocusOwner() {
			return focused;
		}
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
		Map<String, String> tests = new HashMap<>();
		for (String sources : List.of("test", "guiTest"))
			try (var files = Files.walk(repositoryRoot().resolve("modules/microproject_ui/src/" + sources + "/java"))) {
				for (Path file : files.filter(path -> path.toString().endsWith("Test.java")).toList())
					tests.put(file.getFileName().toString().replace(".java", ""), Files.readString(file));
			}
		Set<String> missing = new TreeSet<>();
		Matcher name = Pattern.compile("`(\\w+Test)(?:\\.(\\w+))?`").matcher(specification());
		int named = 0;
		while (name.find()) {
			named++;
			String source = tests.get(name.group(1));
			if (source == null || name.group(2) != null && !Pattern.compile("@(Parameterized)?Test\\s[^{}]*(\\{[^{}]*}[^{}]*)?void "
					+ name.group(2) + "\\(").matcher(source).find())
				missing.add(name.group());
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
			if (text != null && !text.isBlank() && component.getWidth() < naturalWidth((JComponent) component))
				problems.add(where + ": \"" + text + "\" is " + component.getWidth() + " wide, needs " + naturalWidth((JComponent) component));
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

	/** The width of the content, not the one that the ribbon has assigned. */
	private static int naturalWidth(JComponent component) {
		Dimension assigned = component.isPreferredSizeSet() ? component.getPreferredSize() : null;
		component.setPreferredSize(null);
		int width = component.getPreferredSize().width;
		component.setPreferredSize(assigned);
		return width;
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
