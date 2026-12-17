/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;

import javax.swing.UIManager;

import org.junit.jupiter.api.Test;

class MicroProjectThemeTest {
	@Test
	void installLightPublishesSemanticColorsAndSpacing() {
		MicroProjectTheme.installLight();

		assertEquals(MicroProjectTheme.tokens().ribbonChromeBackground(), UIManager.getColor("MicroProject.ribbonChromeBackground"));
		assertEquals(MicroProjectTheme.tokens().ribbonSurfaceBackground(), UIManager.getColor("MicroProject.ribbonSurfaceBackground"));
		assertEquals(MicroProjectTheme.tokens().ribbonChromeBackground(), UIManager.getColor("TitlePane.background"));
		assertEquals(new Color(0x005A57), UIManager.getColor("MicroProject.ribbonAccentColor"));
		assertEquals(new Color(0x005A57), UIManager.getColor("MicroProject.ribbonTabUnderlineColor"));
		assertEquals(MicroProjectTheme.tokens().tableForeground(), UIManager.getColor("TitlePane.foreground"));
		assertEquals(MicroProjectTheme.tokens().headerBackground(), UIManager.getColor("TableHeader.background"));
		assertEquals(MicroProjectTheme.tokens().spreadsheetHeaderSelectedBackground(), UIManager.getColor("MicroProject.spreadsheetHeaderSelectedBackground"));
		assertEquals(MicroProjectTheme.tokens().spreadsheetGridColor(), UIManager.getColor("MicroProject.spreadsheetGridColor"));
		assertEquals(MicroProjectTheme.tokens().tableSelectionBackground(), UIManager.getColor("Table.selectionBackground"));
		assertEquals(MicroProjectTheme.tokens().tableSelectionForeground(), UIManager.getColor("Table.selectionForeground"));
		assertEquals(MicroProjectTheme.tokens().accentColor(), UIManager.getColor("Component.focusColor"));
		assertTrue(((Integer) UIManager.get("MicroProject.dialogButtonHeight")).intValue() >= 30);
		assertEquals(MicroProjectTheme.tokens().ribbonChromeHeight(), ((Integer) UIManager.get("MicroProject.ribbonChromeHeight")).intValue());
		assertEquals(MicroProjectTheme.tokens().ribbonSearchPreferredWidth(), ((Integer) UIManager.get("MicroProject.ribbonSearchPreferredWidth")).intValue());
		assertEquals(MicroProjectTheme.tokens().ribbonLargeButtonHeight(), ((Integer) UIManager.get("MicroProject.ribbonLargeButtonHeight")).intValue());
		assertEquals(48, MicroProjectTheme.tokens().ribbonChromeHeight(), "current Office ribbon title row height");
	}

	@Test
	void sliderUsesTheAquaValueAccentWithoutOverwritingDisabledOrContrastDefaults() {
		String[] activeKeys = { "Slider.trackValueColor", "Slider.thumbColor",
			"Slider.hoverThumbColor", "Slider.pressedThumbColor" };
		Color disabledTrack = UIManager.getColor("Slider.disabledTrackColor");
		Color disabledThumb = UIManager.getColor("Slider.disabledThumbColor");
		try {
			for (boolean dark : new boolean[] { false, true }) {
				if (dark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
				Color expected = UIManager.getColor("MicroProject.switchTrackSelectedBackground");
				MicroProjectTheme.installSliderAccent(dark, expected, false);
				assertEquals(expected, UIManager.getColor(activeKeys[0]));
				assertEquals(expected, UIManager.getColor(activeKeys[1]));
				assertNotEquals(expected, UIManager.getColor(activeKeys[2]));
				assertNotEquals(expected, UIManager.getColor(activeKeys[3]));
				MicroProjectTheme.installSliderAccent(dark, expected, true);
				for (String key : activeKeys)
					assertEquals(UIManager.getLookAndFeelDefaults().getColor(key), UIManager.getColor(key), key);
			}
			assertEquals(disabledTrack, UIManager.getColor("Slider.disabledTrackColor"));
			assertEquals(disabledThumb, UIManager.getColor("Slider.disabledThumbColor"));
		} finally {
			MicroProjectTheme.installLight();
		}
	}

	@Test
	void installDarkPublishesDarkSurfacesAndReadableForegrounds() {
		try {
			MicroProjectTheme.installDark();
			assertEquals(MicroProjectThemeTokens.dark().workspaceBackground(), UIManager.getColor("MicroProject.workspaceBackground"));
			assertEquals(MicroProjectThemeTokens.dark().dialogSurfaceBackground(), UIManager.getColor("MicroProject.dialogSurfaceBackground"));
			assertEquals(MicroProjectThemeTokens.dark().tableForeground(), UIManager.getColor("Table.foreground"));
			assertEquals(MicroProjectThemeTokens.dark().spreadsheetGridColor(), UIManager.getColor("Table.gridColor"));
			assertEquals(new Color(0x263D3D), UIManager.getColor("MicroProject.ribbonTabHoverColor"));
		} finally {
			MicroProjectTheme.installLight();
		}
	}

	@Test
	void lightTokensKeepHeaderAndSelectionPaletteAligned() {
		assertEquals(MicroProjectTheme.tokens().headerBackground(), MicroProjectTheme.tokens().spreadsheetHeaderBackground());
		assertEquals(MicroProjectTheme.tokens().tableGridColor(), MicroProjectTheme.tokens().spreadsheetGridColor());
		assertEquals(MicroProjectTheme.tokens().tableSelectionBackground(), MicroProjectTheme.tokens().spreadsheetRangeSelectionBackground());
	}

	@Test
	void taskTableUsesTheMicrosoftProjectPalette() {
		MicroProjectThemeTokens tokens = MicroProjectThemeTokens.light();

		assertEquals(new Color(0xF2F2F2), tokens.spreadsheetHeaderBackground());
		assertEquals(new Color(0xE6F4F2), tokens.spreadsheetHeaderSelectedBackground());
		assertEquals(new Color(0xD4F4EF), tokens.spreadsheetRangeSelectionBackground());
		assertEquals(new Color(0x005A57), tokens.spreadsheetActiveCellBorder());
		assertEquals(new Color(0xD9D9D9), tokens.spreadsheetGridColor());
	}

	@Test
	void ribbonUsesTheReferenceOfficeSurfaceColor() {
		assertEquals(new Color(0xF3F2F1), MicroProjectThemeTokens.light().ribbonChromeBackground());
		assertEquals(Color.WHITE, MicroProjectThemeTokens.light().ribbonSurfaceBackground());
	}

	@Test
	void darkTokensKeepReadableTextAndLayeredSurfaces() {
		MicroProjectThemeTokens tokens = MicroProjectThemeTokens.dark();

		assertTrue(tokens.tableForeground().getRed() > tokens.tableBackground().getRed());
		assertTrue(tokens.dialogSurfaceBackground().getRed() > tokens.dialogBackground().getRed());
		assertTrue(tokens.borderColor().getRed() > tokens.tableBackground().getRed());
	}
	@Test
	void selectionAndFocusMaintainContrastInBothThemes() {
		for (MicroProjectThemeTokens tokens : new MicroProjectThemeTokens[] {
			MicroProjectThemeTokens.light(), MicroProjectThemeTokens.dark() }) {
			assertContrast(tokens.tableSelectionForeground(), tokens.spreadsheetRangeSelectionBackground(), 4.5);
			assertContrast(tokens.spreadsheetActiveCellBorder(), tokens.spreadsheetBodyBackground(), 3);
			assertContrast(tokens.accentColor(), tokens.ribbonSurfaceBackground(), 3);
		}
	}

	private static void assertContrast(Color foreground, Color background, double minimum) {
		double a = com.microproject.ui.util.ColorLuminance.relativeLuminance(foreground);
		double b = com.microproject.ui.util.ColorLuminance.relativeLuminance(background);
		double contrast = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
		assertTrue(contrast >= minimum, "contrast " + contrast + " on " + background);
	}

	@Test
	void backstageNavigationTokensKeepWhiteTextReadableOnEveryState() {
		for (MicroProjectThemeTokens tokens : new MicroProjectThemeTokens[] {
			MicroProjectThemeTokens.light(), MicroProjectThemeTokens.dark() }) {
			Color text = tokens.backstageNavigationForeground();
			for (Color surface : new Color[] { tokens.backstageNavigationBackground(),
				tokens.backstageNavigationHoverBackground(), tokens.backstageNavigationSelectedBackground() }) {
				double a = com.microproject.ui.util.ColorLuminance.relativeLuminance(text);
				double b = com.microproject.ui.util.ColorLuminance.relativeLuminance(surface);
				double contrast = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
				assertTrue(contrast >= 4.5, "contrast " + contrast + " on " + surface);
			}
		}
	}
}
