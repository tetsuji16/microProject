/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.ribbon;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JLabel;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.ui.view.IconManager;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.theme.MicroProjectThemeTokens;
import com.microproject.ui.theme.ThemeManager;
import com.microproject.ui.util.ColorLuminance;
import com.microproject.ui.util.FlatUiSupport;

/**
 * Fixed-ink ribbon icons must stay legible in both themes. The light theme keeps the intended
 * ink of each asset; the dark theme remaps it to the ribbon icon ink (#1218, #1221).
 */
class RibbonIconThemeContrastGuiAcceptanceTest {
	private static final double MINIMUM_CONTRAST = 3.0;
	/** A command, the light-theme ink its asset deliberately uses, and whether a task must be selected. */
	private record CommandIcon(String commandId, int lightInk, boolean needsSelectedTask) { }
	private static final int LIGHT_SURFACE_INK = 0x212121;
	private static final int BRAND_NAVY_INK = 0x1F3B73;
	private static final int ANALYSIS_TEAL_INK = 0x005A57;
	private static final int BRAND_GREEN_INK = 0x2F6B53;
	/** An icon key and the ink its asset deliberately uses on a light ribbon. */
	private record InkIconKey(String iconKey, int lightInk, int antialiasTolerance) {
		InkIconKey(String iconKey, int lightInk) { this(iconKey, lightInk, 0); }
	}
	private static final List<CommandIcon> RIBBON_COMMANDS = List.of(
		new CommandIcon("RibbonTaskInformation", LIGHT_SURFACE_INK, false),
		new CommandIcon("RibbonResourceInformation", LIGHT_SURFACE_INK, false),
		new CommandIcon("RibbonProjectInformation", LIGHT_SURFACE_INK, false),
		new CommandIcon("RibbonCustomFields", LIGHT_SURFACE_INK, false),
		new CommandIcon("RibbonBold", BRAND_NAVY_INK, true),
		new CommandIcon("RibbonItalic", BRAND_NAVY_INK, true),
		new CommandIcon("RibbonUnderline", BRAND_NAVY_INK, true),
		new CommandIcon("RibbonAlignLeft", BRAND_GREEN_INK, false),
		new CommandIcon("RibbonAlignCenter", BRAND_GREEN_INK, false),
		new CommandIcon("RibbonAlignRight", BRAND_GREEN_INK, false));
	private static final List<InkIconKey> SIZED_ICON_KEYS = List.of(
		new InkIconKey("ribbon.bold", BRAND_NAVY_INK),
		new InkIconKey("ribbon.italic", BRAND_NAVY_INK),
		new InkIconKey("ribbon.underline", BRAND_NAVY_INK),
		new InkIconKey("ribbon.alignLeft", BRAND_GREEN_INK),
		new InkIconKey("ribbon.alignCenter", BRAND_GREEN_INK),
		new InkIconKey("ribbon.alignRight", BRAND_GREEN_INK),
		new InkIconKey("ribbon.ccpmSettings", ANALYSIS_TEAL_INK, 2),
		new InkIconKey("ribbon.ccpmClear", ANALYSIS_TEAL_INK, 2),
		new InkIconKey("ribbon.ccpmBuffer", ANALYSIS_TEAL_INK, 2),
		new InkIconKey("ribbon.ccpmNetwork", ANALYSIS_TEAL_INK, 2),
		new InkIconKey("ribbon.ccpmVisibility", ANALYSIS_TEAL_INK, 2));

	private record CommandBinding(String commandId, String iconKey) { }
	private static final List<CommandBinding> INTEGRATED_COMMANDS = List.of(
		new CommandBinding("RibbonLink", "ribbon.link"),
		// RibbonTimeline deliberately uses a native-style checkbox, not the SVG glyph.
		new CommandBinding("RibbonTrackingGantt", "view.trackingGantt"));
	private static final List<String> INTEGRATED_INK_KEYS = List.of(
		"ribbon.link", "ribbon.unlink", "ribbon.respectLinks",
		"view.gantt", "view.trackingGantt", "view.network", "view.timeline", "view.taskCalendar");

	@Test
	void integratedDependencyAndViewIconsBindAndStayLegible() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			for (boolean dark : List.of(false, true)) {
				ThemeManager.applyTheme(dark);
				fixture.robot.waitForIdle();
				assertTrue(FlatUiSupport.isDarkTheme() == dark, "the requested theme must be active");
				Color surface = MicroProjectTheme.tokens().ribbonSurfaceBackground();
				for (var binding : INTEGRATED_COMMANDS) {
					AbstractButton button = fixture.showCommand(binding.commandId());
					assertNotNull(button, binding.commandId() + " must be visible in the ribbon");
					assertEquals(binding.iconKey(), fixture.onEdt(
						() -> button.getClientProperty(RibbonButtonStyler.ICON_KEY_PROPERTY)));
					Icon actual = fixture.onEdt(button::getIcon);
					assertNotNull(actual, binding.commandId() + " must have a ribbon icon");
					Icon resolved = IconManager.getRibbonIcon(binding.iconKey(),
						Math.round(actual.getIconWidth() / com.formdev.flatlaf.util.UIScale.getUserScaleFactor()),
						Math.round(actual.getIconHeight() / com.formdev.flatlaf.util.UIScale.getUserScaleFactor()));
					System.out.printf("Ribbon %s dark=%s enabled=%s selected=%s icon=%s %dx%d ink=#%06x expectedSizeInk=%s surface=#%06x%n",
						binding.commandId(), dark, fixture.onEdt(button::isEnabled), fixture.onEdt(button::isSelected),
						actual.getClass().getSimpleName(), actual.getIconWidth(), actual.getIconHeight(),
						dominantInk(actual).getRGB() & 0xffffff,
						resolved == null ? "unresolved" : String.format("#%06x", dominantInk(resolved).getRGB() & 0xffffff),
						surface.getRGB() & 0xffffff);
					assertIntegratedInk(actual, binding.commandId(), dark, surface);
				}
				for (String key : INTEGRATED_INK_KEYS) {
					for (int size : new int[] {16, 20, 32}) {
						if ("view.gantt".equals(key) && size != 20) continue;
						assertIntegratedInk(IconManager.getRibbonIcon(key, size, size),
							key + " at " + size + " px", dark, surface);
					}
				}
				capture(fixture, dark ? "dark-dependency-and-view" : "light-dependency-and-view");
			}
		} finally {
			ThemeManager.applyTheme(originalDark);
		}
	}

	private static void assertIntegratedInk(Icon icon, String label, boolean dark, Color surface) {
		assertNotNull(icon, label + " must resolve");
		Color ink = dominantInk(icon);
		assertTrue(matchesInk(new Color(ANALYSIS_TEAL_INK), ink, 4) != dark,
			String.format("%s must retain family ink #%06x only on the light ribbon (actual=#%06x, dark=%s, %dx%d)",
				label, ANALYSIS_TEAL_INK, ink.getRGB() & 0xffffff, dark, icon.getIconWidth(), icon.getIconHeight()));
		double ratio = contrast(ink, surface);
		assertTrue(ratio >= MINIMUM_CONTRAST,
			label + " contrast " + ratio + " must be at least " + MINIMUM_CONTRAST + " (dark=" + dark + ")");
	}

	@Test
	void fixedInkRibbonIconsStayLegibleInBothThemes() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		boolean originalDark = FlatUiSupport.isDarkTheme();
		try (RibbonCommandGuiFixture fixture = RibbonCommandGuiFixture.open(3)) {
			assertTheme(fixture, false, "light");
			assertTheme(fixture, true, "dark");
		} finally {
			ThemeManager.applyTheme(originalDark);
		}
	}

	private static void assertTheme(RibbonCommandGuiFixture fixture, boolean dark, String theme) throws Exception {
		ThemeManager.applyTheme(dark);
		fixture.robot.waitForIdle();
		MicroProjectThemeTokens tokens = MicroProjectTheme.tokens();
		Color surface = tokens.ribbonSurfaceBackground();
		assertTrue(FlatUiSupport.isDarkTheme() == dark, "the " + theme + " theme must be active");
		capture(fixture, theme);
		// The report describes the font group with a task selected, so the measured icon is the
		// enabled state the user reads rather than the disabled variant.
		fixture.clickRow(0);

		for (CommandIcon command : RIBBON_COMMANDS) {
			String commandId = command.commandId();
			AbstractButton button = fixture.showCommand(commandId);
			assertNotNull(button, theme + " " + commandId + " must be visible in the ribbon");
			if (command.needsSelectedTask())
				assertTrue(fixture.onEdt(button::isEnabled),
					theme + " " + commandId + " must be enabled while a task is selected");
			Icon icon = fixture.onEdt(button::getIcon);
			assertNotNull(icon, theme + " " + commandId + " must have a ribbon icon");
			Color ink = dominantInk(icon);
			if (!dark)
				assertEquals(new Color(command.lightInk()), ink, theme + " " + commandId + " must keep its light ink");
			double contrast = contrast(ink, surface);
			assertTrue(contrast >= MINIMUM_CONTRAST, theme + " " + commandId + " icon contrast " + contrast
				+ " against " + surface + " is below " + MINIMUM_CONTRAST);
		}
		capture(fixture, theme + "-font-group");

				capture(fixture, theme + "-align-group");

		// Each format and alignment asset also ships 16/20/32 px variants; every size must
		// carry the ink the light theme declares.
		for (InkIconKey entry : SIZED_ICON_KEYS) {
			String iconKey = entry.iconKey();
			for (int size : new int[] {16, 20, 32}) {
				Icon sizedIcon = IconManager.getRibbonIcon(iconKey, size, size);
				assertNotNull(sizedIcon, theme + " " + iconKey + " at " + size + " px must resolve");
				Color sizedInk = dominantInk(sizedIcon);
				if (!dark)
					assertTrue(matchesInk(new Color(entry.lightInk()), sizedInk, entry.antialiasTolerance()),
							theme + " " + iconKey + " at " + size + " px must keep its light ink");
				double sizedContrast = contrast(sizedInk, surface);
				assertTrue(sizedContrast >= MINIMUM_CONTRAST, theme + " " + iconKey + " at " + size
					+ " px contrast " + sizedContrast + " against " + surface + " is below " + MINIMUM_CONTRAST);
			}
		}

		// The spreadsheet row menu and the Backstage information card both resolve the same
		// icon resource through IconManager.getRibbonIcon; check those resolutions as well.
		Icon menuIcon = IconManager.getRibbonIcon("ribbon.information", 16, 16);
		assertNotNull(menuIcon, "the information menu icon must resolve");
		double menuContrast = contrast(dominantInk(menuIcon), tokens.tableBackground());
		assertTrue(menuContrast >= MINIMUM_CONTRAST, theme + " row-menu information icon contrast " + menuContrast
			+ " is below " + MINIMUM_CONTRAST);
		Icon cardIcon = IconManager.getRibbonIcon("ribbon.information", 32, 32);
		assertNotNull(cardIcon, "the Backstage information card icon must resolve");
		double cardContrast = contrast(dominantInk(cardIcon), surface);
		assertTrue(cardContrast >= MINIMUM_CONTRAST, theme + " Backstage information card icon contrast " + cardContrast
			+ " is below " + MINIMUM_CONTRAST);
	}

	private static boolean matchesInk(Color expected, Color actual, int tolerance) {
		return Math.abs(expected.getRed() - actual.getRed()) <= tolerance
			&& Math.abs(expected.getGreen() - actual.getGreen()) <= tolerance
			&& Math.abs(expected.getBlue() - actual.getBlue()) <= tolerance;
	}

	@Test
	void measuringIconInkKeepsSwingOnEdt() {
		BufferedImage pixel = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		pixel.setRGB(0, 0, Color.BLUE.getRGB());
		var recorder = com.microproject.ui.testsupport.GuiRunRecorder.current();
		assertNotNull(recorder.directory(), "GUI recorder must be active");
		assertEquals(Color.BLUE, dominantInk(new javax.swing.ImageIcon(pixel)));
		assertEquals(0, recorder.count("edt-violation"));
	}

	private static Color dominantInk(Icon icon) {
		BufferedImage image = onEdt(() -> {
			BufferedImage target = new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D graphics = target.createGraphics();
			try {
				icon.paintIcon(new JLabel(), graphics, 0, 0);
			} finally {
				graphics.dispose();
			}
			return target;
		});
		Map<Integer, Integer> colors = new HashMap<>();
		for (int y = 0; y < image.getHeight(); y++) {
			for (int x = 0; x < image.getWidth(); x++) {
				int argb = image.getRGB(x, y);
				// Alignment glyphs are hairlines at 16 px and antialiasing keeps them below full
				// alpha; the covered pixels still carry the unblended ink.
				if ((argb >>> 24) >= 64) colors.merge(argb & 0xFFFFFF, 1, Integer::sum);
			}
		}
		assertTrue(!colors.isEmpty(), "a ribbon icon must have opaque ink pixels");
		int ink = colors.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
		return new Color(ink);
	}

	private static double contrast(Color ink, Color background) {
		double first = ColorLuminance.relativeLuminance(ink) + 0.05;
		double second = ColorLuminance.relativeLuminance(background) + 0.05;
		return Math.max(first, second) / Math.min(first, second);
	}

	private static void capture(RibbonCommandGuiFixture fixture, String artifactName) throws Exception {
		Rectangle bounds = fixture.onEdt(() -> new Rectangle(fixture.window.getLocationOnScreen(), fixture.window.getSize()));
		Robot robot = fixture.robot;
		BufferedImage image = robot.createScreenCapture(bounds);
		Path output = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts"),
			"ribbon-icon-contrast-" + artifactName + ".png");
		Files.createDirectories(output.getParent());
		ImageIO.write(image, "png", output.toFile());
	}
}
