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
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.ImageObserver;
import java.awt.image.BufferedImage;
import java.awt.image.PixelGrabber;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import javax.accessibility.AccessibleRole;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import com.microproject.ui.view.spreadsheet.renderer.IndicatorsRenderer;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.ui.menu.testsupport.RibbonInventory;
import com.microproject.ui.util.ColorLuminance;

class IconManagerRibbonIconTest {
	private record VectorIconFixture(String key, String rasterName, int primaryRgb, int accentRgb) { }
	private static final List<String> FORMAT_ICON_KEYS = List.of("ribbon.bold", "ribbon.italic", "ribbon.underline");
	private static final List<String> ALIGN_ICON_KEYS = List.of("ribbon.alignLeft", "ribbon.alignCenter", "ribbon.alignRight");

	@Test
	void everyConfiguredImageLoadsFromTheCurrentAssets() {
		var images = ResourceBundle.getBundle("com.microproject.ui.view.images", Locale.ROOT);
		for (String key : images.keySet()) {
			var icon = IconManager.getIcon(key);
			assertNotNull(icon, key);
			assertTrue(icon.getIconWidth() > 0 && icon.getIconHeight() > 0, key);
			boolean spacer = key.equals("spreadsheet.leaf.icon") || key.equals("spreadsheet.emptyleaf.icon");
			assertEquals(!spacer, hasVisiblePixel(paint(icon, icon.getIconWidth(), icon.getIconHeight())), key);
		}
	}

	@Test
	void ganttCursorsRetainCanvasDimensions() {
		for (String key : List.of("gantt.progress.cursor", "gantt.link.cursor", "gantt.split.cursor")) {
			ImageIcon icon = IconManager.getIcon(key);
			assertNotNull(icon, key);
			assertEquals(32, icon.getIconWidth(), key);
			assertEquals(32, icon.getIconHeight(), key);
		}
	}

	@Test
	void legacyMenuAndPrintCommandsUseSizedVectorIcons() {
		for (String key : List.of("menu.open", "menu.save", "menu.find", "menu.insertColumn",
				"menu.assignResources", "menu.link", "menu.changeWorkingTime", "menu.hideColumn", "print.print",
				"print.format", "print.zoomIn", "print.zoomOut", "print.back", "print.forward", "print.PDF",
				"print.up", "print.down", "print.first", "print.last", "print.leftView",
				"print.rightView", "print.leftViewHidden", "print.rightViewHidden", "print.zoomReset",
				"greenCircle", "yellowCircle", "redCircle", "grayCircle", "man",
				"menu24.showAllResources", "menu24.showTeamResources", "menu24.delegateTasks")) {
			assertTrue(IconManager.hasSvgResource(key), () -> key + " must use a vector icon");
			ImageIcon icon = IconManager.getIcon(key);
			assertNotNull(icon, key);
			assertEquals(16, icon.getIconWidth(), key);
			assertEquals(16, icon.getIconHeight(), key);
		}
	}

	@Test
	void legacyDialogControlsUseSizedVectorIcons() {
		for (String key : List.of("calendar.back", "calendar.today", "calendar.forward", "dialog.ok", "dialog.cancel")) {
			assertTrue(IconManager.hasSvgResource(key), () -> key + " must use a vector icon");
			ImageIcon icon = IconManager.getIcon(key);
			assertNotNull(icon, key);
			assertEquals(16, icon.getIconWidth(), key);
			assertEquals(16, icon.getIconHeight(), key);
		}
	}

	@Test
	void dialogAndPreviewIconsStayLegibleInBothThemes() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			for (boolean dark : List.of(false, true)) {
				installTheme(dark);
				var tokens = com.microproject.ui.theme.MicroProjectTheme.tokens();
				List<Color> surfaces = List.of(tokens.dialogBackground(), tokens.dialogSurfaceBackground(),
					tokens.panelBackground());
				for (String key : List.of("dialog.ok", "dialog.cancel", "man", "print.leftView", "print.leftViewHidden",
						"print.rightView", "print.rightViewHidden", "menu24.showAllResources", "menu24.showTeamResources")) {
					Color ink = dominantOpaqueRgb(paint(IconManager.getIcon(key), 16, 16));
					for (Color surface : surfaces)
						assertTrue(contrastRatio(ink, surface) >= 3.0,
							() -> key + " " + ink + " must be legible on " + surface + " (dark = " + dark + ")");
				}
			}
		} finally {
			installTheme(wasDark);
		}
	}

	@Test
	void informationIconsRenderScaleSpecificDetailAtCommonScaleFactors() throws Exception {
		var taskHeader = IconManager.getIcon("infomation.icon");
		var ribbon = IconManager.getRibbonIcon("ribbon.information", 16, 16);
		JLabel[] header = new JLabel[1];
		SwingUtilities.invokeAndWait(() -> {
			header[0] = IndicatorsRenderer.getCellHeader();
			assertNotNull(header[0].getIcon(), "the Indicators header must keep its visible icon");
			assertEquals(AccessibleRole.ICON, header[0].getAccessibleContext().getAccessibleRole());
		});
		assertNotNull(taskHeader);
		assertNotNull(ribbon);

		for (var icon : List.of(taskHeader, ribbon)) {
			assertEquals(16, icon.getIconWidth());
			assertEquals(16, icon.getIconHeight());
			for (double scale : new double[] {1.0, 1.25, 1.5}) {
				BufferedImage scaled = paintAtScale(icon, scale);
				assertTrue(hasVisiblePixel(scaled),
					() -> "information icon must render at " + scale + "x");
				if (scale > 1.0) {
					assertScaleSpecificRendering(icon, scale,
						"information icon");
				}
			}
		}
	}

	@Test
	void taskRibbonBandIconsPaintScaleSpecificNormalAndStateVariants() throws InterruptedException {
		Color tint = new Color(0x5b, 0x6f, 0x91);
		for (String key : List.of("ribbon.moveTaskUp", "ribbon.markOnTrack", "ribbon.delete")) {
			assertTrue(standardRibbonKeys().contains(key),
				() -> key + " must remain covered by the shared 16/20/32px icon-size matrix");
			var normal = IconManager.getRibbonIcon(key, 32, 32);
			var disabled = IconManager.getRibbonIconDisabled(key, 32, 32);
			var tinted = IconManager.getRibbonIconTinted(key, 32, 32, tint);
			assertNotNull(disabled, key + " disabled state");
			assertNotNull(tinted, key + " tinted state");
			assertNotSame(normal, disabled, "disabled filtering must not mutate the cached normal icon");
			assertNotSame(normal, tinted, "tint filtering must not mutate the cached normal icon");
			assertNotNull(disabled.getImage(), "disabled ImageIcon consumers need a filtered logical raster");
			assertNotNull(tinted.getImage(), "tinted ImageIcon consumers need a filtered logical raster");

			BufferedImage logicalNormal = paint(normal, 32, 32);
			BufferedImage logicalDisabled = paint(disabled, 32, 32);
			BufferedImage logicalTinted = paint(tinted, 32, 32);
			BufferedImage disabledImage = copyImagePixels(disabled.getImage());
			BufferedImage tintedImage = copyImagePixels(tinted.getImage());
			assertTrue(hasVisiblePixel(disabledImage),
				key + " disabled ImageIcon image must retain visible pixels");
			assertTrue(hasVisiblePixel(tintedImage),
				key + " tinted ImageIcon image must retain visible pixels");
			assertEquals(Math.round(maxAlpha(logicalNormal) * 0.38f), maxAlpha(disabledImage),
				key + " disabled getImage must preserve its opacity semantics");
			assertTrue(opaquePixelsMatchRgbWithin(tintedImage, tint, 0),
				key + " tinted getImage must retain the exact requested interior colour");
			for (double scale : new double[] {1.0, 1.25, 1.5}) {
				int scaledSize = (int) Math.ceil(32 * scale);
				BufferedImage normalAtScale = paintAtScale(normal, scale);
				BufferedImage disabledAtScale = paintAtScale(disabled, scale);
				BufferedImage tintedAtScale = paintAtScale(tinted, scale);
				for (BufferedImage image : List.of(normalAtScale, disabledAtScale, tintedAtScale)) {
					assertEquals(scaledSize, image.getWidth(), key + " output width at " + scale + "x");
					assertEquals(scaledSize, image.getHeight(), key + " output height at " + scale + "x");
					assertTrue(hasVisiblePixel(image), key + " state must remain visible at " + scale + "x");
				}
				assertTrue(allVisiblePixelsAreGray(disabledAtScale),
					key + " disabled state must retain its gray appearance at " + scale + "x");
				assertEquals(Math.round(maxAlpha(normalAtScale) * 0.38f), maxAlpha(disabledAtScale),
					key + " disabled state must retain its 38% source opacity at " + scale + "x");
				assertTrue(opaquePixelsMatchRgbWithin(tintedAtScale, tint, 8),
					() -> key + " tinted state must retain its requested color on opaque pixels at " + scale + "x: "
						+ visibleRgbSummary(tintedAtScale));
				assertEquals(maxAlpha(normalAtScale), maxAlpha(tintedAtScale),
					key + " tinting must preserve source opacity at " + scale + "x");
				if (scale > 1.0) {
					assertScaleSpecificRendering(normal, scale, key + " normal");
					assertScaleSpecificRendering(disabled, scale, key + " disabled");
					assertScaleSpecificRendering(tinted, scale, key + " tinted");
				}
			}
		}
	}

	@Test
	void pngOnlyRibbonIconUsesFallbackForNormalDisabledAndTintedStates() {
		String key = "application.icon.small";
		Color tint = new Color(0x5b, 0x6f, 0x91);
		assertEquals("microproject-application-16.png", IconManager.getConfiguredIconName(key));
		assertFalse(IconManager.hasSvgResource(key), "the fallback fixture must remain PNG-only");
		assertFalse(IconManager.hasSizeSpecificRibbonResource(key, 32),
			"the fallback fixture must not gain an optically sized SVG");

		var normal = IconManager.getRibbonIcon(key, 32, 32);
		var disabled = IconManager.getRibbonIconDisabled(key, 32, 32);
		var tinted = IconManager.getRibbonIconTinted(key, 32, 32, tint);
		assertNotNull(normal);
		assertNotNull(disabled);
		assertNotNull(tinted);
		BufferedImage normalImage = paint(normal, 32, 32);
		BufferedImage disabledImage = paint(disabled, 32, 32);
		BufferedImage tintedImage = paint(tinted, 32, 32);
		assertTrue(hasVisiblePixel(normalImage), "PNG fallback should remain visible");
		assertTrue(allVisiblePixelsAreGray(disabledImage), "PNG fallback disabled state should remain grayscale");
		assertEquals(Math.round(maxAlpha(normalImage) * 0.38f), maxAlpha(disabledImage),
			"PNG fallback disabled state should retain its 38% source opacity");
		assertTrue(opaquePixelsMatchRgbWithin(tintedImage, tint, 0),
			"PNG fallback tinted state should retain the exact requested interior color");
		assertEquals(maxAlpha(normalImage), maxAlpha(tintedImage),
			"PNG fallback tinting should preserve source opacity");
	}

	@Test
	void ribbonIconsAreCachedByNameAndSize() {
		var first = IconManager.getRibbonIcon("ribbon.open", 20, 20);
		var repeated = IconManager.getRibbonIcon("ribbon.open", 20, 20);
		var otherSize = IconManager.getRibbonIcon("ribbon.open", 32, 32);

		assertSame(first, repeated, "the same ribbon key and size should reuse its cached icon");
		assertNotSame(first, otherSize, "each optical size needs its own cached icon");
	}

	@Test
	void officeRibbonIconsKeepColourAndUseTranslucentDisabledVariants() {
		var normal = IconManager.getRibbonIcon("ribbon.open", 32, 32);
		var disabled = IconManager.getRibbonIconDisabled("ribbon.open", 32, 32);
		assertNotNull(normal);
		assertNotNull(disabled);
		BufferedImage normalCanvas = paint(normal, 32, 32);
		BufferedImage disabledCanvas = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		var disabledGraphics = disabledCanvas.createGraphics();
		try {
			disabled.paintIcon(null, disabledGraphics, 0, 0);
		} finally {
			disabledGraphics.dispose();
		}
		assertTrue(visibleColorCount(normalCanvas) >= 3, "enabled SVG should retain semantic colours");
		assertTrue(hasHighSaturationPixel(normalCanvas), "enabled SVG should retain a high-contrast source colour");
		assertTrue(maxAlpha(disabledCanvas) <= 100,
			"disabled SVG should use approximately 38% opacity; max alpha=" + maxAlpha(disabledCanvas));
	}

	@Test
	void quickAccessSaveIconPreservesItsInteriorWhenTheChromeAppliesItsSharedTint() {
		assertEquals("document-save-outline.svg", IconManager.getConfiguredIconName("ribbon.saveToolbar"));
		var menu = java.util.ResourceBundle.getBundle("com/microproject/ui/menu/menuInternal");
		assertEquals("ribbon.saveToolbar", menu.getString("RibbonTopBarSaveProject.icon"),
			"the shared title-bar icon tint requires an outline glyph with transparent interior");
		BufferedImage image = paint(IconManager.getRibbonIconTinted("ribbon.saveToolbar", 32, 32,
			new java.awt.Color(0x243247)), 32, 32);
		assertTrue((image.getRGB(17, 20) >>> 24) == 0,
			"the center of the save-label outline must remain transparent after tinting");
		assertTrue(hasVisiblePixel(image), "the tinted quick-access save glyph must remain visible");
	}

	@Test
	void chartAndHistogramIconsUseTheOfficeSeriesPalette() {
		assertEquals("histogram.svg", IconManager.getConfiguredIconName("view.histogram"));
		var icon = IconManager.getIcon("view.histogram");
		assertNotNull(icon);
		assertEquals(16, icon.getIconWidth(), "paired 32x24 PNG fallback keeps the existing 16px logical size");
		assertEquals(16, icon.getIconHeight());
		BufferedImage image = paint(icon, icon.getIconWidth(), icon.getIconHeight());
		assertTrue(containsRgb(image, 0x4472C4), "first histogram bar should use the task blue");
		assertTrue(containsRgb(image, 0xED7D31), "second histogram bar should use the Office orange");
		assertTrue(containsRgb(image, 0x7F7F7F), "third histogram bar should use a neutral baseline gray");

		assertEquals("chart.svg", IconManager.getConfiguredIconName("view.charts"));
		var chartIcon = IconManager.getIcon("view.charts");
		assertNotNull(chartIcon);
		assertEquals(16, chartIcon.getIconWidth(), "paired 32x24 PNG fallback keeps the existing 16px logical size");
		assertEquals(16, chartIcon.getIconHeight());
		BufferedImage chartImage = paint(chartIcon, chartIcon.getIconWidth(), chartIcon.getIconHeight());
		assertEquals(2, accentColorCount(chartImage), "chart view icon should use the Office blue and orange accents");
	}

	@Test
	void nonRibbonSvgIconsRenderScaleSpecificDetailAtCommonScaleFactors() {
		for (String key : List.of("menu.filter", "view.resources")) {
			assertTrue(IconManager.hasSvgResource(key), key + " must keep its existing SVG source");
			var icon = IconManager.getIcon(key);
			assertNotNull(icon, key + " icon");
			assertEquals(16, icon.getIconWidth(), key + " logical width");
			assertEquals(16, icon.getIconHeight(), key + " logical height");
			for (double scale : new double[] {1.25, 1.5}) {
				assertScaleSpecificRendering(icon, scale, key);
			}
		}
	}

	@Test
	void halfSizedViewIconKeepsVectorDetailAndItsEightPixelLogicalSize() {
		var icon = IconManager.getHalfSizedIcon("view.gantt");
		assertNotNull(icon);
		assertEquals(8, icon.getIconWidth());
		assertEquals(8, icon.getIconHeight());
		for (double scale : new double[] {1.25, 1.5}) {
			assertScaleSpecificRendering(icon, scale, "half-sized view.gantt");
		}
	}

	@Test
	void taskTreeExpandersPreserveTheirNinePixelRasterShapeAndScaleAsVectors() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		javax.swing.SwingUtilities.invokeAndWait(com.microproject.ui.theme.MicroProjectTheme::installLight);
		try {
			for (String key : List.of("spreadsheet.collapsed.icon", "spreadsheet.expanded.icon")) {
				assertTrue(IconManager.hasSvgResource(key), key + " must resolve its faithful SVG companion");
				var icon = IconManager.getIcon(key);
				assertNotNull(icon);
				assertEquals(9, icon.getIconWidth(), key + " keeps the source logical width");
				assertEquals(9, icon.getIconHeight(), key + " keeps the source logical height");
				BufferedImage rendered = paint(icon, 9, 9);
				for (int x = 0; x < 9; x++) {
					for (int y = 0; y < 9; y++) {
						boolean frame = x == 0 || y == 0 || x == 8 || y == 8;
						boolean bar = y == 4 && x >= 2 && x <= 6;
						boolean stem = key.equals("spreadsheet.collapsed.icon") && x == 4 && y >= 2 && y <= 6;
						assertEquals(frame || bar || stem ? Color.BLACK.getRGB() : 0, rendered.getRGB(x, y), key);
					}
				}
				for (double scale : new double[] {1.25, 1.5}) {
					assertScaleSpecificRendering(icon, scale, key);
				}
			}
		} finally {
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				if (wasDark) com.microproject.ui.theme.MicroProjectTheme.installDark();
				else com.microproject.ui.theme.MicroProjectTheme.installLight();
			});
		}
	}

	@Test
	void rasterFixtureWorksWhenTheCurrentThemeIsDark() throws Exception {
		boolean previousDark = com.microproject.ui.theme.ThemeManager.isDark();
		javax.swing.SwingUtilities.invokeAndWait(com.microproject.ui.theme.MicroProjectTheme::installDark);
		try {
			taskTreeExpandersPreserveTheirNinePixelRasterShapeAndScaleAsVectors();
			assertTrue(com.microproject.ui.theme.ThemeManager.isDark(), "the raster fixture must leave the dark theme in place");
		} finally {
			javax.swing.SwingUtilities.invokeAndWait(() -> {
				if (previousDark) com.microproject.ui.theme.MicroProjectTheme.installDark();
				else com.microproject.ui.theme.MicroProjectTheme.installLight();
			});
		}
	}

	@Test
	void taskTreeExpandersUseTheTableForegroundOnDarkTablesOnly() {
		Color black = Color.BLACK;
		Color lightInk = new Color(0xE6, 0xE6, 0xE6);
		Color darkTable = new Color(0x1E, 0x1E, 0x1E);

		assertEquals(lightInk, IconManager.treeExpanderInk(black, darkTable, lightInk),
			"black expander ink must follow the table foreground on a dark table (issue #1091)");
		assertEquals(black, IconManager.treeExpanderInk(black, Color.WHITE, new Color(0x20, 0x20, 0x20)),
			"light tables keep the original black ink");
		assertEquals(Color.RED, IconManager.treeExpanderInk(Color.RED, darkTable, lightInk),
			"only the black ink is remapped");
		assertEquals(black, IconManager.treeExpanderInk(black, darkTable, null));
		for (String key : List.of("spreadsheet.collapsed.icon", "spreadsheet.expanded.icon")) {
			assertTrue(IconManager.getIcon(key) instanceof com.formdev.flatlaf.extras.FlatSVGIcon svg
				&& svg.getColorFilter() != null, key + " must carry the theme-aware ink filter");
		}
		var darkCanvas = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
		var filtered = new com.formdev.flatlaf.extras.FlatSVGIcon(IconManager.class.getResource("images/moins.svg"))
			.derive(9, 9);
		filtered.setColorFilter(new com.formdev.flatlaf.extras.FlatSVGIcon.ColorFilter(
			color -> IconManager.treeExpanderInk(color, darkTable, lightInk)));
		var graphics = darkCanvas.createGraphics();
		try {
			filtered.paintIcon(null, graphics, 0, 0);
		} finally {
			graphics.dispose();
		}
		assertEquals(lightInk.getRGB(), darkCanvas.getRGB(4, 4), "the collapse bar is painted in the light ink");
		assertEquals(lightInk.getRGB(), darkCanvas.getRGB(0, 0), "the frame is painted in the light ink");
		assertEquals(0, darkCanvas.getRGB(2, 2) >>> 24, "the interior stays transparent");
	}

	@Test
	void modernTaskIndicatorVectorsKeepSourceMeaningAndRenderAtHiDpi() throws IOException {
		List<VectorIconFixture> fixtures = List.of(
			new VectorIconFixture("indicator.calendar", "indicator-calendar-modern.png", 0x4C7DDA, 0x13B86A),
			new VectorIconFixture("indicator.constraint", "indicator-constraint-modern.png", 0xFFF3D8, 0xA96700),
			new VectorIconFixture("indicator.completed", "indicator-completed-modern.png", 0x13B86A, 0xFFFFFF),
			new VectorIconFixture("indicator.note", "indicator-note-modern.png", 0xF4B740, 0x6B4A00),
			new VectorIconFixture("indicator.parentAssignment", "indicator-assignment-modern.png", 0x5B8DEF, 0x13B86A),
			new VectorIconFixture("indicator.invalidCalendar", "indicator-warning-modern.png", 0xFFE8E8, 0xE5484D),
			new VectorIconFixture("indicator.subproject", "indicator-project-modern.png", 0xEAF2FF, 0x4C7DDA),
			new VectorIconFixture("indicator.delegated", "indicator-delegated-modern.png", 0x5B8DEF, 0x2F5FB8),
			new VectorIconFixture("indicator.delegatedMe", "indicator-delegated-me-modern.png", 0x13B86A, 0xD9F8E9));

		assertVectorFixtures(fixtures, "task-indicators-before-after.png");
		assertEquals("indicator-warning-modern.png", IconManager.getConfiguredIconName("indicator.missedDeadline"));
		assertEquals("indicator-warning-modern.png", IconManager.getConfiguredIconName("indicator.invalidProject"));
	}

	@Test
	void resourceIndicatorsKeepTheirRoleAndRenderAtHiDpi() throws IOException {
		List<VectorIconFixture> fixtures = List.of(
			new VectorIconFixture("indicator.user.external_pm", null, 0xFF8D8D, 0),
			new VectorIconFixture("indicator.user.external_tm", null, 0x777777, 0),
			new VectorIconFixture("indicator.user.pm", null, 0xEE0000, 0),
			new VectorIconFixture("indicator.user.tm", null, 0x000000, 0),
			new VectorIconFixture("indicator.user.admin", null, 0xEE0000, 0),
			new VectorIconFixture("indicator.user.inactive", null, 0x888888, 0xFF8C00),
			new VectorIconFixture("indicator.team", null, 0xC1C1C1, 0xB70C2F));

		for (var fixture : fixtures)
			assertVectorFixture(fixture);
	}

	private static void assertVectorFixtures(List<VectorIconFixture> fixtures, String comparisonName) throws IOException {
		writeIconComparison(fixtures, comparisonName);
		for (VectorIconFixture fixture : fixtures)
			assertVectorFixture(fixture);
	}

	private static void assertVectorFixture(VectorIconFixture fixture) throws IOException {
		Rectangle expectedBounds;
		if (fixture.rasterName() != null) {
			assertEquals(fixture.rasterName(), IconManager.getConfiguredIconName(fixture.key()));
			expectedBounds = visibleBounds(ImageIO.read(IconManager.class.getResource("images/" + fixture.rasterName())));
		} else {
			expectedBounds = switch (fixture.key()) {
				case "indicator.team" -> new Rectangle(0, 0, 16, 16);
				case "indicator.user.admin" -> new Rectangle(0, 1, 16, 15);
				case "indicator.user.inactive" -> new Rectangle(2, 1, 12, 15);
				default -> new Rectangle(3, 1, 10, 15);
			};
		}
		assertTrue(IconManager.hasSvgResource(fixture.key()), fixture.key() + " resolves a vector companion");
		var icon = IconManager.getIcon(fixture.key());
		assertNotNull(icon, fixture.key() + " icon");
		BufferedImage rendered = paint(icon, icon.getIconWidth(), icon.getIconHeight());
		assertEquals(16, icon.getIconWidth(), fixture.key() + " logical width");
		assertEquals(16, icon.getIconHeight(), fixture.key() + " logical height");
		assertVisibleBoundsMatch(expectedBounds, rendered, fixture.key());
		assertTrue(containsRgb(rendered, fixture.primaryRgb()), fixture.key() + " keeps its primary color");
		if (fixture.key().equals("indicator.constraint")) {
			// The thin clock hand is anti-aliased into the warm face at 16px. Require
			// near-brown coverage in the hand area instead of thickening it to satisfy an exact anchor.
			assertTrue(hasRgbCoverageWithin(rendered, fixture.accentRgb(), 32, 6, 4, 12, 12, 1),
				() -> fixture.key() + " keeps a visible hand in the clock face: " + visibleRgbSummary(rendered));
		} else if (fixture.key().equals("indicator.team")) {
			// The centered red gear hub covers only a few pixels at its 16px logical size.
			assertTrue(hasRgbCoverageWithin(rendered, fixture.accentRgb(), 64, 6, 6, 10, 11, 1),
				() -> fixture.key() + " keeps a red hub at the center: " + visibleRgbSummary(rendered));
		} else if (fixture.accentRgb() != 0) {
			assertTrue(containsRgbWithin(rendered, fixture.accentRgb(), 4),
				() -> fixture.key() + " keeps its distinguishing accent: " + visibleRgbSummary(rendered));
		}
		for (double scale : new double[] {1.25, 1.5})
			assertScaleSpecificRendering(icon, scale, fixture.key());
	}

	@Test
	void informationRibbonIconUsesTheSharedFluentMonochromeGlyph() {
		assertEquals("fluent-info.svg", IconManager.getConfiguredIconName("ribbon.information"));
		assertMonochromeGlyph("ribbon.information");
	}

	@Test
	void dependencyGlyphsKeepTheirInkInBothThemes() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			for (boolean dark : List.of(false, true)) {
				installTheme(dark);
				Color surface = com.microproject.ui.theme.MicroProjectTheme.tokens().ribbonSurfaceBackground();
				for (String key : List.of("ribbon.link", "ribbon.unlink", "ribbon.respectLinks")) {
					for (int size : new int[] {16, 20, 32}) {
						BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
						Color ink = dominantOpaqueRgb(image);
						assertTrue(contrastRatio(ink, surface) >= 3.0,
							key + " at " + size + " px must be legible (dark = " + dark + ")");
						assertEquals(!dark, containsRgbWithin(image, 0x005A57, 4),
							key + " must use the new family ink only in the light theme");
					}
				}
			}
		} finally {
			installTheme(wasDark);
		}
	}

	@Test
	void customFieldsRibbonIconUsesTheSharedFluentMonochromeGlyph() {
		assertEquals("fluent-grid-dots.svg", IconManager.getConfiguredIconName("ribbon.customFields"));
		assertMonochromeGlyph("ribbon.customFields");
	}

	/**
	 * The format glyphs deliberately use the brand navy on a light ribbon. A dark ribbon needs
	 * the light ribbon ink instead, and every size variant must follow the same rule (#1221).
	 */
	@Test
	void formatRibbonIconsKeepTheBrandInkOnlyOnLightRibbons() throws Exception {
		assertFamilyInkInBothThemes(FORMAT_ICON_KEYS, new Color(0x1F3B73));
	}

	@Test
	void ccpmRibbonGlyphsUseTheSameLegibleInkInEverySize() throws Exception {
		assertFamilyInkInBothThemes(List.of("ribbon.ccpmSettings", "ribbon.ccpmClear", "ribbon.ccpmBuffer",
			"ribbon.ccpmNetwork", "ribbon.ccpmVisibility"), new Color(0x005A57));
	}

	private static void assertFamilyInkInBothThemes(List<String> keys, Color familyInk) throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			installTheme(false);
			for (String key : keys) {
				for (int size : new int[] {16, 20, 32}) {
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					assertTrue(containsRgbWithin(image, familyInk.getRGB(), 4),
						key + " at " + size + " px must keep the light-theme brand ink");
				}
			}

			installTheme(true);
			Color surface = com.microproject.ui.theme.MicroProjectTheme.tokens().ribbonSurfaceBackground();
			for (String key : keys) {
				for (int size : new int[] {16, 20, 32}) {
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					double contrast = contrastRatio(dominantOpaqueRgb(image), surface);
					assertTrue(contrast >= 3.0, key + " at " + size + " px contrast " + contrast
						+ " against " + surface + " is below 3.0");
					assertFalse(containsRgbWithin(image, familyInk.getRGB(), 8),
						key + " at " + size + " px must not paint the light-theme family ink on a dark ribbon");
				}
			}
		} finally {
			installTheme(wasDark);
		}
	}

	/**
	 * The alignment glyphs deliberately use the brand green on a light ribbon. A dark ribbon
	 * needs the light ribbon ink instead, and every size variant must follow the same rule
	 * (#1243).
	 */
	@Test
	void alignRibbonIconsKeepTheBrandInkOnlyOnLightRibbons() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		Color brandGreen = new Color(0x2F6B53);
		try {
			installTheme(false);
			for (String key : ALIGN_ICON_KEYS) {
				for (int size : new int[] {16, 20, 32}) {
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					assertTrue(containsRgbWithin(image, brandGreen.getRGB(), 4),
						key + " at " + size + " px must keep the light-theme brand ink");
				}
			}

			installTheme(true);
			Color surface = com.microproject.ui.theme.MicroProjectTheme.tokens().ribbonSurfaceBackground();
			for (String key : ALIGN_ICON_KEYS) {
				for (int size : new int[] {16, 20, 32}) {
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					double contrast = contrastRatio(dominantOpaqueRgb(image), surface);
					assertTrue(contrast >= 3.0, key + " at " + size + " px contrast " + contrast
						+ " against " + surface + " is below 3.0");
					assertFalse(containsRgbWithin(image, brandGreen.getRGB(), 8),
						key + " at " + size + " px must not paint the light-theme green on a dark ribbon");
				}
			}
		} finally {
			installTheme(wasDark);
		}
	}

	/**
	 * Every monochrome ribbon asset must keep its declared ink on a light ribbon and reach the
	 * 3:1 glyph contrast on a dark one (#1221). The ink is read from the asset, so a new glyph
	 * is covered without registering it anywhere. The sweep covers the image keys and every
	 * standard ribbon command icon, so a command that reuses an asset outside the ribbon.*
	 * namespace is measured too; multi-colour illustrations keep their colours by design.
	 */
	@Test
	void everyMonochromeRibbonIconKeepsItsInkOnlyOnLightRibbons() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			installTheme(false);
			List<SizedIcon> monochromeIcons = new ArrayList<>();
			for (String key : standardRibbonKeys())
				assertNotNull(IconManager.getRibbonIcon(key, 32, 32),
					key + " is used by a standard ribbon command and must resolve");
			for (String key : sweepKeys()) {
				for (int size : new int[] {16, 20, 32}) {
					Integer ink = assetInk(key, size);
					if (ink == null)
						continue;
					monochromeIcons.add(new SizedIcon(key, size, ink));
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					assertTrue(containsRgbWithin(image, ink, 4),
						key + " at " + size + " px must keep the light-theme ink " + hex(ink));
				}
			}
			assertTrue(monochromeIcons.size() >= 90,
				"the sweep must cover the monochrome ribbon assets, found " + monochromeIcons.size());

			installTheme(true);
			Color surface = com.microproject.ui.theme.MicroProjectTheme.tokens().ribbonSurfaceBackground();
			List<String> failures = new ArrayList<>();
			for (SizedIcon icon : monochromeIcons) {
				BufferedImage image = paint(IconManager.getRibbonIcon(icon.key(), icon.size(), icon.size()),
					icon.size(), icon.size());
				double contrast = contrastRatio(dominantOpaqueRgb(image), surface);
				if (contrast < 3.0)
					failures.add(icon.key() + " at " + icon.size() + " px contrast " + contrast);
				if (contrastRatio(new Color(icon.ink()), surface) < 3.0)
					assertFalse(containsRgbWithin(image, icon.ink(), 8), icon.key() + " at " + icon.size()
						+ " px must not paint " + hex(icon.ink()) + " on a dark ribbon");
			}
			assertTrue(failures.isEmpty(), "dark ribbon glyphs below 3:1: " + failures);
		} finally {
			installTheme(wasDark);
		}
	}

	/** An illustration whose dark lines surround a light fill reads on a dark ribbon as it is. */
	@Test
	void multiColourRibbonIllustrationsKeepTheirPixelsOnADarkRibbon() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		List<String> keys = List.of("ribbon.paste");
		try {
			installTheme(false);
			Map<String, BufferedImage> light = new LinkedHashMap<>();
			for (String key : keys) {
				for (int size : new int[] {16, 32}) {
					BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
					assertTrue(hasVisiblePixel(image), key + " at " + size + " px must render");
					light.put(key + "@" + size, image);
				}
			}

			installTheme(true);
			for (Map.Entry<String, BufferedImage> entry : light.entrySet()) {
				String key = entry.getKey().substring(0, entry.getKey().indexOf('@'));
				int size = Integer.parseInt(entry.getKey().substring(entry.getKey().indexOf('@') + 1));
				BufferedImage dark = paint(IconManager.getRibbonIcon(key, size, size), size, size);
				assertEquals(0, differingPixelCount(entry.getValue(), dark),
					key + " at " + size + " px is a multi-colour illustration and must keep its pixels");
			}
		} finally {
			installTheme(wasDark);
		}
	}

	private record SizedIcon(String key, int size, int ink) { }

	/** The image keys plus every icon key a standard ribbon command uses. */
	private static Set<String> sweepKeys() {
		Set<String> keys = new java.util.TreeSet<>(ribbonIconKeys());
		keys.addAll(standardRibbonKeys());
		return keys;
	}

	/** The ribbon icon keys declared by {@code images.properties}. */
	private static Set<String> ribbonIconKeys() {
		ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.ui.view.images", Locale.getDefault());
		return bundle.keySet().stream().filter(key -> key.startsWith("ribbon.")).collect(
			java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
	}

	/**
	 * The single ink the asset rendered for {@code key} at {@code size} declares, or {@code null}
	 * when that asset is a multi-colour illustration or not an SVG.
	 */
	private static Integer assetInk(String key, int size) throws IOException {
		URL resource = sizeResource(key, size);
		if (resource == null || resource.getPath() == null
				|| !resource.getPath().toLowerCase(Locale.ROOT).endsWith(".svg"))
			return null;
		String svg;
		try (InputStream stream = resource.openStream()) {
			svg = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		}
		Matcher matcher = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b").matcher(svg);
		Integer ink = null;
		while (matcher.find()) {
			String value = matcher.group(1);
			if (value.length() == 3) {
				StringBuilder expanded = new StringBuilder(6);
				for (int index = 0; index < 3; index++)
					expanded.append(value.charAt(index)).append(value.charAt(index));
				value = expanded.toString();
			}
			int colour = Integer.parseInt(value, 16);
			if (ink == null)
				ink = colour;
			else if (ink != colour)
				return null;
		}
		return ink;
	}

	/** The asset {@link IconManager#getRibbonIcon(String, int, int)} renders for the key and size. */
	private static URL sizeResource(String key, int size) {
		String iconName = IconManager.getConfiguredIconName(key);
		if (iconName == null)
			return null;
		if (IconManager.hasSizeSpecificRibbonResource(key, size)) {
			int dot = iconName.lastIndexOf('.');
			String baseName = dot >= 0 ? iconName.substring(0, dot) : iconName;
			return IconManager.resolveIconResourceByName(baseName + "-" + size + ".svg");
		}
		return IconManager.resolveIconResource(key);
	}

	private static String hex(int rgb) {
		return String.format("#%06x", rgb);
	}

	private static void installTheme(boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			if (dark) com.microproject.ui.theme.MicroProjectTheme.installDark();
			else com.microproject.ui.theme.MicroProjectTheme.installLight();
		});
		IconManager.clearCaches();
	}

	private static Color dominantOpaqueRgb(BufferedImage image) {
		java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				// The 64-unit assets render hairline strokes at 16 px, where antialiasing never
				// reaches full alpha (the strongest pixel of an alignment glyph is 159). The
				// surviving colour is still the unblended ink, so keep the well-covered pixels.
				if (((argb >>> 24) & 0xff) < 64) continue;
				counts.merge(argb & 0xffffff, 1, Integer::sum);
			}
		}
		assertFalse(counts.isEmpty(), "a rendered glyph must have opaque ink pixels");
		return new Color(counts.entrySet().stream().max(java.util.Map.Entry.comparingByValue()).orElseThrow().getKey());
	}

	@Test
	void viewRibbonGlyphsRemainLegibleInBothThemes() throws Exception {
		boolean wasDark = com.microproject.ui.theme.ThemeManager.isDark();
		try {
			for (boolean dark : List.of(false, true)) {
				installTheme(dark);
				Color surface = com.microproject.ui.theme.MicroProjectTheme.tokens().ribbonSurfaceBackground();
				for (String key : List.of("view.gantt", "view.trackingGantt", "view.network",
						"view.timeline", "view.taskCalendar")) {
					for (int size : new int[] {16, 20, 32}) {
						if ("view.gantt".equals(key) && size != 20) continue;
						BufferedImage image = paint(IconManager.getRibbonIcon(key, size, size), size, size);
						assertTrue(contrastRatio(dominantOpaqueRgb(image), surface) >= 3.0,
							key + " at " + size + " px must be legible (dark = " + dark + ")");
					}
				}
			}
		} finally {
			installTheme(wasDark);
		}
	}

	private static double contrastRatio(Color first, Color second) {
		double lighter = ColorLuminance.relativeLuminance(first) + 0.05;
		double darker = ColorLuminance.relativeLuminance(second) + 0.05;
		return Math.max(lighter, darker) / Math.min(lighter, darker);
	}

	private static void assertMonochromeGlyph(String key) {
		BufferedImage image = paint(IconManager.getRibbonIcon(key, 32, 32), 32, 32);
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int pixel = image.getRGB(x, y);
				if ((pixel >>> 24) == 0) continue;
				int red = (pixel >>> 16) & 0xff;
				int green = (pixel >>> 8) & 0xff;
				int blue = pixel & 0xff;
				assertTrue(Math.abs(red - green) <= 1 && Math.abs(green - blue) <= 1,
					key + " must remain monochrome and not reintroduce the old green outlined icon frame");
			}
		}
	}

	/**
	 * Microsoft Project documents distinct manual and automatic task modes and
	 * mode indicators, but does not specify the ribbon pictograms' artwork or
	 * colors. The pencil and clock are product icons styled with the app theme.
	 * https://support.microsoft.com/en-us/project/task-mode-task-field
	 */
	@Test
	void manualAndAutomaticTaskModeIconsAreDistinctAndThemeColored() {
		assertEquals("task-mode-manual.svg", IconManager.getConfiguredIconName("ribbon.taskModeManual"));
		assertEquals("task-mode-automatic.svg", IconManager.getConfiguredIconName("ribbon.taskModeAutomatic"));
		for (int size : new int[] {16, 20, 32}) {
			assertTrue(IconManager.hasSizeSpecificRibbonResource("ribbon.taskModeManual", size));
			assertTrue(IconManager.hasSizeSpecificRibbonResource("ribbon.taskModeAutomatic", size));
		}
		BufferedImage manual = paint(IconManager.getRibbonIcon("ribbon.taskModeManual", 32, 32), 32, 32);
		BufferedImage automatic = paint(IconManager.getRibbonIcon("ribbon.taskModeAutomatic", 32, 32), 32, 32);
		assertTrue(containsRgb(manual, 0xED7D31), "manual scheduling should show the pencil accent");
		assertTrue(containsRgb(automatic, 0x70AD47), "automatic scheduling should show the clock accent");
	}
	static Set<String> standardRibbonKeys() {
		Set<String> keys = new LinkedHashSet<>();
		for (var spec : RibbonInventory.standardRibbon().buttons().values()) {
			if (spec.requiresIcon()) {
				keys.add(spec.iconKey());
			}
		}
		return keys;
	}

	@Test
	void helpAndAboutUseTheCurrentApplicationArtwork() {
		var expected = IconManager.getIcon("application.icon");
		assertNotNull(expected);
		int width = expected.getIconWidth();
		int height = expected.getIconHeight();
		assertTrue(width > 0 && height > 0);
		var app = paint(expected, width, height);
		for (String key : java.util.List.of("logo.microProject", "logo.microProject.ribbon")) {
			var logo = IconManager.getIcon(key);
			assertNotNull(logo, key);
			assertEquals(width, logo.getIconWidth(), key);
			assertEquals(height, logo.getIconHeight(), key);
			var actual = paint(logo, width, height);
			org.junit.jupiter.api.Assertions.assertArrayEquals(
				app.getRGB(0, 0, width, height, null, 0, width),
				actual.getRGB(0, 0, width, height, null, 0, width), key);
		}
	}

	static Stream<String> auxiliaryRibbonIconKeys() {
		Set<String> standardKeys = standardRibbonKeys();
		return Stream.of("ribbon.save", "ribbon.open", "ribbon.print", "ribbon.pdf", "ribbon.insertRecurring",
			"application.icon", "application.icon.small", "logo.microProject", "logo.microProject.ribbon")
			.filter(key -> !standardKeys.contains(key));
	}

	static Stream<Arguments> standardRibbonIconCases() {
		return standardRibbonKeys().stream()
			.flatMap(key -> IntStream.of(16, 20, 32).mapToObj(size -> Arguments.of(key, size)));
	}

	@ParameterizedTest
	@MethodSource("auxiliaryRibbonIconKeys")
	void ribbonIconsLoadSynchronouslyAndPaintVisiblePixels(String key) {
		var icon = IconManager.getRibbonIcon(key, 32, 32);
		assertNotNull(icon, () -> key + " did not resolve to a ribbon icon");
		assertEquals(32, icon.getIconWidth());
		assertEquals(32, icon.getIconHeight());
		BufferedImage canvas = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		var g2 = canvas.createGraphics();
		try {
			icon.paintIcon(null, g2, 0, 0);
		} finally {
			g2.dispose();
		}

		assertTrue(hasVisiblePixel(canvas), () -> key + " rendered only transparent pixels");
	}

	@ParameterizedTest
	@MethodSource("standardRibbonIconCases")
	void standardRibbonIconsResolveAtRequestedSizeAndPaintVisiblePixels(String key, int size) {
		assertTrue(IconManager.hasSvgResource(key), () -> key + " must resolve to an SVG ribbon asset");
		assertTrue(IconManager.hasSizeSpecificRibbonResource(key, size),
			() -> key + " is missing its optically sized " + size + "px SVG");
		var icon = IconManager.getRibbonIcon(key, size, size);
		assertNotNull(icon);
		assertEquals(size, icon.getIconWidth());
		assertEquals(size, icon.getIconHeight());
		assertTrue(hasVisiblePixel(paint(icon, size, size)),
			() -> key + " rendered only transparent pixels at " + size + "px");
	}

	@Test
	void standardRibbonIconsUseARestrainedOfficePalette() {
		List<String> overColouredIcons = new ArrayList<>();
		for (String key : standardRibbonKeys()) {
			var icon = IconManager.getRibbonIcon(key, 32, 32);
			if (accentColorCount(paint(icon, 32, 32)) > 2) {
				overColouredIcons.add(key);
			}
		}
		assertTrue(overColouredIcons.isEmpty(), () -> String.join(", ", overColouredIcons) + " should use no more than two accent colours");
	}

	private static boolean hasVisiblePixel(BufferedImage image) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				if (((image.getRGB(x, y) >>> 24) & 0xFF) != 0) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean containsRgb(BufferedImage image, int rgb) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				if ((image.getRGB(x, y) & 0x00FFFFFF) == rgb) return true;
			}
		}
		return false;
	}

	private static boolean containsRgbWithin(BufferedImage image, int rgb, int tolerance) {
		return hasRgbCoverageWithin(image, rgb, tolerance, 0, 0, image.getWidth(), image.getHeight(), 1);
	}

	private static boolean hasRgbCoverageWithin(BufferedImage image, int rgb, int tolerance,
			int minX, int minY, int maxX, int maxY, int minimumPixels) {
		int expectedRed = (rgb >>> 16) & 0xFF;
		int expectedGreen = (rgb >>> 8) & 0xFF;
		int expectedBlue = rgb & 0xFF;
		int matchingPixels = 0;
		for (int y = minY; y < Math.min(maxY, image.getHeight()); y++) {
			for (int x = minX; x < Math.min(maxX, image.getWidth()); x++) {
				int pixel = image.getRGB(x, y);
				if (((pixel >>> 24) & 0xFF) < 128) continue;
				int red = (pixel >>> 16) & 0xFF;
				int green = (pixel >>> 8) & 0xFF;
				int blue = pixel & 0xFF;
				if (Math.abs(red - expectedRed) <= tolerance && Math.abs(green - expectedGreen) <= tolerance
						&& Math.abs(blue - expectedBlue) <= tolerance)
					matchingPixels++;
			}
		}
		return matchingPixels >= minimumPixels;
	}

	private static void assertVisibleBoundsMatch(Rectangle sourceBounds, BufferedImage rendered, String description) {
		Rectangle renderedBounds = visibleBounds(rendered);
		assertTrue(Math.abs(sourceBounds.x - renderedBounds.x) <= 1
				&& Math.abs(sourceBounds.y - renderedBounds.y) <= 1
				&& Math.abs(sourceBounds.x + sourceBounds.width - renderedBounds.x - renderedBounds.width) <= 1
				&& Math.abs(sourceBounds.y + sourceBounds.height - renderedBounds.y - renderedBounds.height) <= 1,
			description + " vector silhouette stays within one logical pixel of the source bounds: source="
				+ sourceBounds + ", vector=" + renderedBounds);
	}

	private static Rectangle visibleBounds(BufferedImage image) {
		int minX = image.getWidth();
		int minY = image.getHeight();
		int maxX = -1;
		int maxY = -1;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				if (((image.getRGB(x, y) >>> 24) & 0xFF) >= 32) {
					minX = Math.min(minX, x);
					minY = Math.min(minY, y);
					maxX = Math.max(maxX, x);
					maxY = Math.max(maxY, y);
				}
			}
		}
		return maxX < 0 ? new Rectangle() : new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1);
	}

	private static void writeIconComparison(List<VectorIconFixture> fixtures, String comparisonName) throws IOException {
		int labelWidth = 186;
		int cellWidth = 60;
		int headerHeight = 28;
		int rowHeight = 60;
		BufferedImage sheet = new BufferedImage(labelWidth + 6 * cellWidth,
			headerHeight + fixtures.size() * rowHeight, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = sheet.createGraphics();
		try {
			graphics.setColor(Color.WHITE);
			graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
			graphics.setColor(Color.BLACK);
			graphics.setFont(new java.awt.Font(java.awt.Font.DIALOG, java.awt.Font.PLAIN, 9));
			double[] scales = {1.0, 1.25, 1.5};
			for (int scaleIndex = 0; scaleIndex < scales.length; scaleIndex++) {
				int x = labelWidth + scaleIndex * 2 * cellWidth;
				String scaleName = (int) Math.round(scales[scaleIndex] * 100) + "%";
				graphics.drawString(scaleName + " raster", x, 18);
				graphics.drawString(scaleName + " vector", x + cellWidth, 18);
			}
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			for (int row = 0; row < fixtures.size(); row++) {
				VectorIconFixture fixture = fixtures.get(row);
				BufferedImage source = ImageIO.read(IconManager.class.getResource("images/" + fixture.rasterName()));
				Icon rasterIcon = new ImageIcon(source);
				Icon vectorIcon = IconManager.getIcon(fixture.key());
				int y = headerHeight + row * rowHeight;
				graphics.setColor(Color.BLACK);
				graphics.drawString(fixture.key(), 4, y + 31);
				for (int scaleIndex = 0; scaleIndex < scales.length; scaleIndex++) {
					BufferedImage raster = paintAtScale(rasterIcon, scales[scaleIndex]);
					BufferedImage vector = paintAtScale(vectorIcon, scales[scaleIndex]);
					drawContactCell(graphics, raster, labelWidth + scaleIndex * 2 * cellWidth, y, cellWidth);
					drawContactCell(graphics, vector, labelWidth + (scaleIndex * 2 + 1) * cellWidth, y, cellWidth);
				}
			}
		} finally {
			graphics.dispose();
		}
		Path output = Path.of("build", "reports", "non-ribbon-hidpi", comparisonName);
		Files.createDirectories(output.getParent());
		assertTrue(ImageIO.write(sheet, "png", output.toFile()), "status icon contact sheet must be written");
	}

	private static void drawContactCell(Graphics2D graphics, BufferedImage rendered, int x, int y, int cellWidth) {
		int previewSize = 2;
		int width = rendered.getWidth() * previewSize;
		int height = rendered.getHeight() * previewSize;
		graphics.drawImage(rendered, x + (cellWidth - width) / 2, y + (60 - height) / 2,
			width, height, null);
	}

	private static BufferedImage paint(javax.swing.Icon icon, int width, int height) {
		BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		var graphics = canvas.createGraphics();
		try {
			icon.paintIcon(null, graphics, 0, 0);
		} finally {
			graphics.dispose();
		}
		return canvas;
	}

	private static BufferedImage copyImagePixels(Image image) throws InterruptedException {
		int width = image.getWidth(null);
		int height = image.getHeight(null);
		assertTrue(width > 0 && height > 0, "ImageIcon image must have a known natural size");
		int[] pixels = new int[width * height];
		PixelGrabber grabber = new PixelGrabber(image, 0, 0, width, height, pixels, 0, width);
		assertTrue(grabber.grabPixels(5_000), "ImageIcon image pixels must be available within five seconds");
		assertEquals(0, grabber.getStatus() & (ImageObserver.ERROR | ImageObserver.ABORT),
			"ImageIcon image pixel extraction must not fail or abort");
		BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		canvas.setRGB(0, 0, width, height, pixels, 0, width);
		return canvas;
	}

	private static BufferedImage paintAtScale(javax.swing.Icon icon, double scale) {
		int width = (int) Math.ceil(icon.getIconWidth() * scale);
		int height = (int) Math.ceil(icon.getIconHeight() * scale);
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		var g2 = image.createGraphics();
		try {
			g2.scale(scale, scale);
			icon.paintIcon(null, g2, 0, 0);
		} finally {
			g2.dispose();
		}
		return image;
	}

	private static int differingPixelCount(BufferedImage first, BufferedImage second) {
		int count = 0;
		for (int y = 0; y < first.getHeight(); y++) {
			for (int x = 0; x < first.getWidth(); x++) {
				if (first.getRGB(x, y) != second.getRGB(x, y))
					count++;
			}
		}
		return count;
	}

	private static void assertScaleSpecificRendering(Icon icon, double scale, String description) {
		int width = icon.getIconWidth();
		int height = icon.getIconHeight();
		BufferedImage logicalRaster = paint(icon, width, height);
		Icon fixedRaster = new ImageIcon(logicalRaster);
		assertThrows(AssertionError.class,
			() -> assertScaleDetailCriterion(fixedRaster, scale, description + " fixed-raster negative control"),
			description + " fixed-raster negative control must be rejected");
		assertScaleDetailCriterion(icon, scale, description);
	}

	private static void assertScaleDetailCriterion(Icon icon, double scale, String description) {
		BufferedImage logicalRaster = paint(icon, icon.getIconWidth(), icon.getIconHeight());
		BufferedImage scaledRender = paintAtScale(icon, scale);
		BufferedImage fixedRasterRender = paintAtScale(new ImageIcon(logicalRaster), scale);
		int outputPixels = scaledRender.getWidth() * scaledRender.getHeight();
		// Observed differences are at least 11%; 1% excludes isolated noise while
		// keeping ample headroom for platform-specific antialiasing.
		int minimumDifference = Math.max(2, (int) Math.ceil(outputPixels * 0.01));
		int differentPixels = differingPixelCount(scaledRender, fixedRasterRender);
		assertTrue(differentPixels >= minimumDifference,
			() -> description + " at " + scale + "x must resolve detail beyond the fixed-raster control: "
				+ differentPixels + "/" + outputPixels + " differing pixels (minimum "
				+ minimumDifference + ", 1% of output pixels)");
	}

	private static int visibleColorCount(BufferedImage image) {
		Set<Integer> colors = new LinkedHashSet<>();
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) > 32) colors.add(argb & 0x00ffffff);
			}
		}
		return colors.size();
	}

	private static int maxAlpha(BufferedImage image) {
		int max = 0;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				max = Math.max(max, (image.getRGB(x, y) >>> 24) & 0xff);
			}
		}
		return max;
	}

	private static boolean allVisiblePixelsAreGray(BufferedImage image) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) == 0) continue;
				int red = (argb >>> 16) & 0xff;
				int green = (argb >>> 8) & 0xff;
				int blue = argb & 0xff;
				if (red != green || green != blue) return false;
			}
		}
		return true;
	}

	private static boolean opaquePixelsMatchRgbWithin(BufferedImage image, Color color, int tolerance) {
		boolean foundOpaquePixel = false;
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) < 0xf0) continue;
				foundOpaquePixel = true;
				int red = (argb >>> 16) & 0xff;
				int green = (argb >>> 8) & 0xff;
				int blue = argb & 0xff;
				if (Math.abs(red - color.getRed()) > tolerance
					|| Math.abs(green - color.getGreen()) > tolerance
					|| Math.abs(blue - color.getBlue()) > tolerance) return false;
			}
		}
		return foundOpaquePixel;
	}

	private static String visibleRgbSummary(BufferedImage image) {
		Set<Integer> colors = new LinkedHashSet<>();
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) > 0)
					colors.add(argb & 0x00ffffff);
			}
		}
		return colors.stream().limit(8).map(color -> String.format("#%06x", color)).toList().toString();
	}

	private static int accentColorCount(BufferedImage image) {
		Set<Integer> hueFamilies = new LinkedHashSet<>();
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) < 0xe0) continue;
				int red = (argb >>> 16) & 0xff;
				int green = (argb >>> 8) & 0xff;
				int blue = argb & 0xff;
				float[] hsb = java.awt.Color.RGBtoHSB(red, green, blue, null);
				if (hsb[1] >= 0.30f && hsb[2] >= 0.25f) {
					// Anti-aliasing creates many RGB values from one source colour. Audit
					// semantic colour families instead of counting those raster shades.
					hueFamilies.add(Math.round(hsb[0] * 12.0f));
				}
			}
		}
		return hueFamilies.size();
	}

	private static boolean hasHighSaturationPixel(BufferedImage image) {
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				if (((argb >>> 24) & 0xff) < 160) continue;
				float[] hsb = java.awt.Color.RGBtoHSB(
					(argb >>> 16) & 0xff,
					(argb >>> 8) & 0xff,
					argb & 0xff,
					null);
				if (hsb[1] >= 0.55f && hsb[2] >= 0.45f) return true;
			}
		}
		return false;
	}
}
