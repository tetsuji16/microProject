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
package com.microproject.ui.ribbon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.microproject.ribbon.RibbonControlKind;
import com.microproject.ribbon.SwingRibbonModel;
import com.microproject.ui.menu.MenuManager;
import com.microproject.ui.menu.MenuRibbonCommandSource;
import java.util.List;
import java.util.ListResourceBundle;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Locale;
import com.microproject.ui.menu.ExtToolBarFactory;
import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;

/** A selected split button is one selected control: its fill and its frame cover the arrow side too (#2985). */
class RibbonSplitButtonSelectedPaintTest {
	private LookAndFeel originalLookAndFeel;

	@BeforeEach
	void rememberLookAndFeel() {
		originalLookAndFeel = UIManager.getLookAndFeel();
	}

	@AfterEach
	void restoreLookAndFeel() throws Exception {
		UIManager.setLookAndFeel(originalLookAndFeel);
		MicroProjectTheme.installLight();
	}

	@ParameterizedTest
	@CsvSource({ "large,false", "medium,false", "small,false", "large,true", "medium,true", "small,true" })
	void selectedFrameAndFillCoverTheWholeButton(String size, boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JToggleButton button = splitToggle(size, dark);
			button.setSelected(true);
			BufferedImage image = paint(button, size + (dark ? "-dark" : "-light"));
			int width = image.getWidth(), height = image.getHeight();
			Color frame = FlatUiSupport.commandButtonSelectedBorderColor(button);
			Color fill = FlatUiSupport.commandButtonSelectedBackground(button);
			assertNotEquals(frame, fill);
			// Away from the rounded corners, every edge is the solid frame line.
			for (int y = 6; y < height - 6; y++) {
				assertColor(frame, image, 0, y, "left edge");
				assertColor(frame, image, width - 1, y, "right edge");
			}
			for (int x = 6; x < width - 6; x++) {
				assertColor(frame, image, x, 0, "top edge");
				assertColor(frame, image, x, height - 1, "bottom edge");
			}
			assertColor(fill, image, 4, 4, "body");
			Rectangle arrow = FlatUiSupport.ribbonSplitArrowBounds(button);
			assertColor(fill, image, arrow.x + arrow.width - 4, arrow.y + arrow.height - 4, "arrow side");
		});
	}

	@ParameterizedTest
	@CsvSource({ "large", "medium", "small" })
	void selectedFrameStaysClosedWhileTheArrowIsUsed(String size) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JToggleButton button = splitToggle(size, false);
			button.setSelected(true);
			var arrowModel = ((JButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY)).getModel();
			arrowModel.setRollover(true);
			assertArrowFrame(button, "hovered");
			arrowModel.setPressed(true);
			assertArrowFrame(button, "pressed");
			arrowModel.setPressed(false);
			arrowModel.setRollover(false);
			button.putClientProperty(FlatUiSupport.POPUP_OPEN_PROPERTY, Boolean.TRUE);
			assertArrowFrame(button, "open");
		});
	}

	@ParameterizedTest
	@CsvSource({ "large,false", "medium,false", "small,false", "large,true", "medium,true", "small,true" })
	void hoveredBodyHasTheSameColorAsAHoveredArrow(String size, boolean dark) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			// Look and feels paint plain buttons and toggle buttons by different rules; Paste is a plain one.
			JButton button = split(new JButton("Paste"), size, dark);
			Color hover = FlatUiSupport.commandButtonHoverBackground(button);
			button.getModel().setRollover(true);
			assertColor(hover, paint(button, null), 4, 4, "body");
			button.getModel().setRollover(false);
			((JButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY)).getModel().setRollover(true);
			Rectangle arrow = FlatUiSupport.ribbonSplitArrowBounds(button);
			assertColor(hover, paint(button, null), arrow.x + arrow.width - 4, arrow.y + arrow.height - 4, "arrow side");
		});
	}

	@ParameterizedTest
	@CsvSource({ "large", "medium", "small" })
	void selectedColorFollowsAThemeSwitch(String size) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JToggleButton button = splitToggle(size, false);
			button.setSelected(true);
			Color light = FlatUiSupport.commandButtonSelectedBackground(button);
			FlatDarkLaf.setup();
			MicroProjectTheme.installDark();
			SwingUtilities.updateComponentTreeUI(button);
			Color dark = FlatUiSupport.commandButtonSelectedBackground(button);
			assertNotEquals(light, dark);
			BufferedImage image = paint(button, null);
			Rectangle arrow = FlatUiSupport.ribbonSplitArrowBounds(button);
			assertColor(dark, image, 4, 4, "body");
			assertColor(dark, image, arrow.x + arrow.width - 4, arrow.y + arrow.height - 4, "arrow side");
		});
	}

	private static void assertArrowFrame(JToggleButton button, String state) {
		BufferedImage image = paint(button, null);
		Color frame = FlatUiSupport.commandButtonSelectedBorderColor(button);
		int width = image.getWidth(), height = image.getHeight();
		assertColor(frame, image, width - 1, height - 8, state + " right edge");
		assertColor(frame, image, width - 9, height - 1, state + " bottom edge");
	}

	@ParameterizedTest
	@CsvSource({ "large", "medium", "small" })
	void hoverLightsOnlyTheSideUnderThePointer(String size) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JToggleButton button = splitToggle(size, false);
			Rectangle arrow = FlatUiSupport.ribbonSplitArrowBounds(button);
			int x = arrow.x + arrow.width - 4, y = arrow.y + arrow.height - 4;
			button.getModel().setRollover(true);
			BufferedImage body = paint(button, null);
			assertColor(FlatUiSupport.ribbonSurfaceColor(), body, x, y, "arrow side while the body is hovered");
			assertColor(FlatUiSupport.commandButtonHoverBackground(button), body, 4, 4, "hovered body");
			button.getModel().setRollover(false);
			((JButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY)).getModel().setRollover(true);
			assertColor(FlatUiSupport.commandButtonHoverBackground(button), paint(button, null), x, y, "hovered arrow side");
		});
	}

	private static JToggleButton splitToggle(String size, boolean dark) {
		return split(new JToggleButton("Task Usage"), size, dark);
	}

	private static <T extends AbstractButton> T split(T button, String size, boolean dark) {
		if (dark) {
			FlatDarkLaf.setup();
			MicroProjectTheme.installDark();
		} else {
			FlatLightLaf.setup();
			MicroProjectTheme.installLight();
		}
		button.updateUI();
		button.setIcon(new ImageIcon(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)));
		new RibbonButtonStyler().styleActionButton(button, size);
		RibbonControlPopups.install(button, specification(RibbonControlKind.SPLIT_BUTTON), commandSource(), key -> null);
		var preferred = button.getPreferredSize();
		button.setSize(Math.max(110, preferred.width), "large".equals(size) ? 62 : Math.max(24, preferred.height));
		((JButton) button.getClientProperty(RibbonControlPopups.ARROW_BUTTON_PROPERTY))
			.setBounds(FlatUiSupport.ribbonSplitArrowBounds(button));
		return button;
	}

	private static BufferedImage paint(AbstractButton button, String name) {
		BufferedImage image = new BufferedImage(button.getWidth(), button.getHeight(), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		try {
			graphics.setColor(FlatUiSupport.ribbonSurfaceColor());
			graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
			button.paint(graphics);
		} finally {
			graphics.dispose();
		}
		if (name != null) {
			try {
				File target = new File("build/reports/ribbon-split-selected/" + name + ".png");
				target.getParentFile().mkdirs();
				ImageIO.write(image, "png", target);
			} catch (java.io.IOException ex) {
				throw new java.io.UncheckedIOException(ex);
			}
		}
		return image;
	}

	private static void assertColor(Color expected, BufferedImage image, int x, int y, String where) {
		assertEquals(String.format("%06x", expected.getRGB() & 0xffffff), String.format("%06x", image.getRGB(x, y) & 0xffffff),
			where + " at " + x + "," + y);
	}

	private static SwingRibbonModel.RibbonButton specification(RibbonControlKind kind) {
		return new SwingRibbonModel.RibbonButton("RibbonPaste", SwingRibbonModel.ButtonPriority.MEDIUM)
			.withControl(kind, List.of("RibbonCopy", "-", "RibbonCut"), "V");
	}

	private static MenuRibbonCommandSource commandSource() {
		return new MenuRibbonCommandSource(new ExtToolBarFactory(MenuActionMapSupport.noopActionMap(),
			MenuDefinitionSupport.ribbonBundles(Locale.ROOT)));
	}
}
