/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Locale;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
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
import com.microproject.ui.ribbon.SwingRibbonFactory;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/** Issue #1112: the window chrome takes the colours of a theme installed after it was built. */
class OfficeChromePanelThemeTest {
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
	void chromeColoursFollowAThemeSwitchInBothDirections() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			OfficeChromePanel panel = createPanel();
			Color lightBackground = new Color(panel.getBackground().getRGB(), true); // the value, not the role
			assertEquals(FlatUiSupport.officeTitleBarBackground(), lightBackground);

			MicroProjectTheme.installDark();
			panel.refreshTheme();
			assertNotEquals(lightBackground, FlatUiSupport.officeTitleBarBackground(),
				"the two themes must differ for this test to mean anything");
			assertChromeUsesCurrentTheme(panel);

			MicroProjectTheme.installLight();
			panel.refreshTheme();
			assertEquals(lightBackground, panel.getBackground());
			assertChromeUsesCurrentTheme(panel);
		});
	}

	@Test
	void autoSaveYesUsesAquaWithAReadableThumbAndNoStaysNeutral() throws Exception {
		org.junit.jupiter.api.Assumptions.assumeFalse(FlatUiSupport.isWindowsHighContrast());
		SwingUtilities.invokeAndWait(() -> {
			MicroProjectTheme.installLight();
			OfficeChromePanel panel = createPanel();
			JToggleButton toggle = UiComponentWalker.flatten(panel.getHeaderComponent()).stream()
				.filter(JToggleButton.class::isInstance).map(JToggleButton.class::cast)
				.filter(button -> OfficeChromePanel.AUTO_SAVE_NAME.equals(button.getName()))
				.findFirst().orElseThrow();
			toggle.setSize(toggle.getPreferredSize());
			assertSwitchColors(toggle);
			MicroProjectTheme.installDark();
			panel.refreshTheme();
			assertSwitchColors(toggle);
		});
	}

	private static void assertSwitchColors(JToggleButton toggle) {
		toggle.setSelected(false);
		assertEquals(FlatUiSupport.switchTrackBackground(), switchImage(toggle, 18));
		toggle.setSelected(true);
		Color track = switchImage(toggle, 18);
		Color thumb = switchImage(toggle, 26);
		assertEquals(FlatUiSupport.switchTrackSelectedBackground(), track);
		float[] hsv = Color.RGBtoHSB(track.getRed(), track.getGreen(), track.getBlue(), null);
		assertTrue(hsv[0] * 360 >= 165 && hsv[0] * 360 <= 190 && hsv[1] >= 0.4f,
			"selected track must visibly stay in the Aqua hue range");
		double trackLuminance = ColorLuminance.relativeLuminance(track);
		double thumbLuminance = ColorLuminance.relativeLuminance(thumb);
		assertTrue((Math.max(trackLuminance, thumbLuminance) + 0.05)
			/ (Math.min(trackLuminance, thumbLuminance) + 0.05) >= 3,
			"thumb must be visually distinguishable from the selected track");
	}

	private static Color switchImage(JToggleButton toggle, int x) {
		BufferedImage image = new BufferedImage(toggle.getWidth(), toggle.getHeight(), BufferedImage.TYPE_INT_ARGB);
		var graphics = image.createGraphics();
		try {
			toggle.paint(graphics);
			return new Color(image.getRGB(x, toggle.getHeight() / 2), true);
		} finally {
			graphics.dispose();
		}
	}

	private static void assertChromeUsesCurrentTheme(OfficeChromePanel panel) {
		assertEquals(FlatUiSupport.officeTitleBarBackground(), panel.getBackground());
		assertEquals(FlatUiSupport.officeTitleBarBackground(), panel.getHeaderComponent().getBackground());
		List<JLabel> labels = UiComponentWalker.flatten(panel.getHeaderComponent()).stream()
			.filter(JLabel.class::isInstance).map(JLabel.class::cast)
			.filter(label -> label.getText() != null && !label.getText().isBlank()).toList();
		assertFalse(labels.isEmpty(), "the chrome header has text labels");
		for (Component label : labels)
			assertEquals(FlatUiSupport.officeTitleBarForeground(), label.getForeground(),
				"chrome text: " + ((JLabel) label).getText());
	}

	private static OfficeChromePanel createPanel() {
		MenuManager menuManager = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
		SwingRibbonFactory ribbonFactory = new SwingRibbonFactory(
			new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
				MenuDefinitionSupport.ribbonBundles(Locale.ROOT))),
			MenuDefinitionSupport.ribbonBundles(Locale.ROOT));
		JPanel ribbonPanel = ribbonFactory.createPanel(MenuManager.STANDARD_RIBBON, () -> { });
		return new OfficeChromePanel(menuManager, ribbonPanel, () -> { });
	}
}
