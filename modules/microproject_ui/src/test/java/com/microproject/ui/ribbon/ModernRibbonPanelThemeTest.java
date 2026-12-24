/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #1113: the ribbon takes the colours of a theme installed after it was built. */
class ModernRibbonPanelThemeTest {
	private boolean originalDark;

	@BeforeEach
	void captureTheme() {
		// The colours other tests observe come from the UI defaults, not from the token holder.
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
	void ribbonTakesTheColoursOfAThemeInstalledAfterItWasBuilt() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JPanel host = createRibbonHost();
			ModernRibbonPanel ribbon = ribbon(host);
			tab(host, "Task").doClick();
			ribbon.setRibbonDisplayMode(RibbonDisplayMode.TABS_ONLY);
			assertFalse(ColorLuminance.isDark(ribbon.getBackground()), "the light ribbon starts light");

			MicroProjectTheme.installDark();
			SwingUtilities.updateComponentTreeUI(host);

			assertEquals(FlatUiSupport.ribbonChromeBackground(), ribbon.getBackground());
			assertTrue(ColorLuminance.isDark(ribbon.getBackground()), "the ribbon background must turn dark");
			for (Component component : UiComponentWalker.flatten(host)) {
				if (component instanceof AbstractButton button && button.getName() != null
					&& button.getName().startsWith("microProjectRibbonTab-")) {
					assertEquals(button.isSelected() ? FlatUiSupport.tabSelectedForeground()
						: FlatUiSupport.tabUnselectedForeground(), button.getForeground(),
						"tab text must use the dark theme's colour: " + button.getName());
					assertEquals(FlatUiSupport.ribbonChromeBackground(), button.getBackground(), button.getName());
				}
			}
			List<JComponent> bodies = named(host, "microProjectRibbonTabBody");
			assertFalse(bodies.isEmpty(), "the active tab keeps a command surface");
			for (JComponent body : bodies) {
				assertEquals(FlatUiSupport.ribbonSurfaceColor(), body.getBackground());
				assertTrue(ColorLuminance.isDark(body.getBackground()), "the command surface must turn dark");
			}
			List<JLabel> headings = new ArrayList<>();
			for (JComponent body : bodies) {
				for (Component component : UiComponentWalker.flatten(body)) {
					if (component instanceof JLabel label && label.getText() != null && !label.getText().isBlank()
						&& FlatUiSupport.ribbonBandTitleFont().equals(label.getFont()))
						headings.add(label);
				}
			}
			assertFalse(headings.isEmpty(), "the tab bodies have group headings");
			for (JLabel heading : headings) {
				assertEquals(FlatUiSupport.ribbonBandTitleForeground(), heading.getForeground(),
					"group heading: " + heading.getText());
			}

			assertTrue(tab(host, "Task").isSelected(), "the selected tab must survive the theme change");
			assertEquals(RibbonDisplayMode.TABS_ONLY, ribbon.getRibbonDisplayMode(),
				"the display mode must survive the theme change");
			assertFalse(ribbon.isCommandSurfaceVisible());
		});
	}

	@Test
	void backstageCommandButtonsUseTheThemeSurfaceAndAreRebuiltOnThemeChange() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			ExtToolBarFactory registry = new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
				MenuDefinitionSupport.ribbonBundles(Locale.ROOT));
			JPanel host = createRibbonHost(registry);
			ModernRibbonPanel ribbon = ribbon(host);
			List<JComponent> shown = new ArrayList<>();
			ribbon.setBackstageHost(new RibbonBackstageHost() {
				@Override
				public void show(JComponent backstageView, Runnable dismiss) {
					shown.add(backstageView);
				}

				@Override
				public void hide() {
				}
			});
			tab(host, "File").doClick();
			assertEquals(1, shown.size(), "the File tab opens the Backstage");

			MicroProjectTheme.installDark();
			SwingUtilities.updateComponentTreeUI(host);

			assertEquals(2, shown.size(), "an open Backstage must be shown again in the new theme");
			JComponent darkView = shown.getLast();
			assertNotSame(shown.getFirst(), darkView);
			assertTrue(ColorLuminance.isDark(darkView.getBackground()), "the Backstage surface must turn dark");
			List<AbstractButton> commands = UiComponentWalker.flatten(darkView).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> button.getName() != null && button.getName().startsWith("officeBackstageCommand-"))
				.toList();
			assertFalse(commands.isEmpty(), "the first Backstage page has command buttons");
			List<AbstractButton> immediateNavigation = UiComponentWalker.flatten(darkView).stream()
				.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
				.filter(button -> button.getName() != null && button.getName().startsWith("officeBackstageNav-")
					&& button.getActionCommand() != null
					&& !registry.getRibbonControlsFromId(button.getActionCommand()).isEmpty())
				.toList();
			assertFalse(immediateNavigation.isEmpty(), "the Backstage has navigation entries that run a command");
			for (AbstractButton navigation : immediateNavigation) {
				assertEquals(List.of(navigation), registry.getRibbonControlsFromId(navigation.getActionCommand()),
					"the discarded Backstage must not stay registered: " + navigation.getName());
			}
			for (AbstractButton command : commands)
				assertEquals(FlatUiSupport.ribbonSurfaceColor(), command.getBackground(), command.getName());
		});
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void largeBackstageButtonsLookTheSameBeforeAndAfterAHover(boolean dark) throws Exception {
		List<LogRecord> records = new ArrayList<>();
		Handler handler = new Handler() {
			@Override public void publish(LogRecord record) { records.add(record); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		Logger flatLaf = Logger.getLogger(com.formdev.flatlaf.FlatLaf.class.getName());
		javax.swing.LookAndFeel original = javax.swing.UIManager.getLookAndFeel();
		flatLaf.addHandler(handler);
		try {
			SwingUtilities.invokeAndWait(() -> {
				// The product's look and feel: another one ignores the button style and hides the problem.
				if (dark) com.formdev.flatlaf.FlatDarkLaf.setup(); else com.formdev.flatlaf.FlatLightLaf.setup();
				if (dark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
				JPanel host = createRibbonHost(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
					MenuDefinitionSupport.ribbonBundles(Locale.ROOT)));
				List<JComponent> shown = new ArrayList<>();
				ribbon(host).setBackstageHost(new RibbonBackstageHost() {
					@Override public void show(JComponent backstageView, Runnable dismiss) { shown.add(backstageView); }
					@Override public void hide() { }
				});
				tab(host, "File").doClick();
				AbstractButton button = UiComponentWalker.flatten(shown.getLast()).stream()
					.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
					.filter(candidate -> candidate.getName() != null && candidate.getName().startsWith("officeBackstageCommand-")
						&& candidate.getPreferredSize().height == 132)
					.findFirst().orElseThrow();
				Color page = shown.getLast().getBackground();
				assertEquals(page, fill(button, page), "at rest");
				button.getModel().setRollover(true);
				assertEquals(FlatUiSupport.commandButtonHoverBackground(button), fill(button, page), "hovered");
				button.getModel().setRollover(false);
				assertEquals(page, fill(button, page), "after the hover");
			});
		} finally {
			flatLaf.removeHandler(handler);
			javax.swing.UIManager.setLookAndFeel(original);
		}
		assertEquals(List.of(), records.stream().map(record -> String.valueOf(record.getThrown())).toList());
	}

	/** The color inside the button's upper left edge, painted over the page. */
	private static Color fill(AbstractButton button, Color page) {
		button.setSize(button.getPreferredSize());
		BufferedImage image = new BufferedImage(button.getWidth(), button.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(page);
		graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
		button.paint(graphics);
		graphics.dispose();
		return new Color(image.getRGB(12, 8));
	}

	@Test
	void menuBarAndToolBarBackgroundsFollowTheTheme() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			JMenuBar menuBar = new JMenuBar();
			JToolBar toolBar = new JToolBar();
			menuBar.setBackground(com.microproject.ui.theme.ThemeColor.of(FlatUiSupport::ribbonChromeBackground));
			toolBar.setBackground(com.microproject.ui.theme.ThemeColor.of(FlatUiSupport::panelBackground));
			assertEquals(FlatUiSupport.ribbonChromeBackground(), menuBar.getBackground());

			MicroProjectTheme.installDark();
			SwingUtilities.updateComponentTreeUI(menuBar);
			SwingUtilities.updateComponentTreeUI(toolBar);

			assertEquals(FlatUiSupport.ribbonChromeBackground(), menuBar.getBackground());
			assertEquals(FlatUiSupport.panelBackground(), toolBar.getBackground());
			assertTrue(ColorLuminance.isDark(menuBar.getBackground()), "the menu bar must turn dark");
			assertTrue(ColorLuminance.isDark(toolBar.getBackground()), "the tool bar must turn dark");
		});
	}

	private static List<JComponent> named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream()
			.filter(JComponent.class::isInstance).map(JComponent.class::cast)
			.filter(component -> name.equals(component.getName())).toList();
	}

	private static AbstractButton tab(JPanel root, String text) {
		return UiComponentWalker.flatten(root).stream()
			.filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
			.filter(button -> text.equals(button.getText()) && button.getName() != null
				&& button.getName().startsWith("microProjectRibbonTab-")).findFirst().orElseThrow();
	}

	private static ModernRibbonPanel ribbon(JPanel host) {
		return (ModernRibbonPanel) host.getClientProperty(ModernRibbonPanel.CONTEXTUAL_TABS_PROPERTY);
	}

	private static JPanel createRibbonHost() {
		return createRibbonHost(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
			MenuDefinitionSupport.ribbonBundles(Locale.ROOT)));
	}

	private static JPanel createRibbonHost(ExtToolBarFactory buttons) {
		SwingRibbonFactory factory = new SwingRibbonFactory(new MenuRibbonCommandSource(buttons),
			MenuDefinitionSupport.ribbonBundles(Locale.ROOT));
		return factory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
	}
}
