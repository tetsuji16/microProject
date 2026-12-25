/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/** At display scales such as 150% the glyphs are wider than measured, and must still not be cut (#3263). */
class ScaledTextFitTest {
	private static double scale;
	private static final List<String> TEXTS = List.of("Tasks selected: 0", "選択中のタスク数: 0", "1 / 2",
			"電子メール アドレス:", "500", "2026/01/05");
	private static final List<String> FAMILIES = List.of("Segoe UI", "Yu Gothic UI", "Dialog");

	@Test
	void labelsAndFieldsShowAllTheirTextAtTheirOwnWidth() throws Exception {
		try {
			SwingUtilities.invokeAndWait(() -> {
				ThemeManager.applyTheme(false);
				for (double current : new double[] { 1.25, 1.5, 1.75 }) for (String family : FAMILIES) {
					scale = current;
					ScaledText.scaleForTests(current);
					Font font = new Font(family, Font.PLAIN, 12);
					for (String text : TEXTS) {
						String where = current + " " + family + " " + text;
						for (int alignment : new int[] { SwingConstants.LEADING, SwingConstants.TRAILING }) {
							JLabel label = new JLabel(text, alignment);
							label.setFont(font);
							assertWhole(label, label.getPreferredSize(), "label " + alignment + " " + where);
						}
						for (JTextField field : List.of(new JTextField(text), new JFormattedTextField(text))) {
							field.setFont(font);
							field.setBorder(BorderFactory.createEmptyBorder(2, 8, 2, 8));
							assertWhole(field, field.getPreferredSize(), "field " + where);
							field.setHorizontalAlignment(SwingConstants.RIGHT);
							assertWhole(field, field.getPreferredSize(), "right-aligned field " + where);
						}
					}
				}
			});
		} finally {
			ScaledText.scaleForTests(0);
		}
	}

	/** The ink at the given size is as wide as the ink of the same text with room to spare. */
	private static void assertWhole(JComponent component, Dimension size, String where) {
		int whole = inkWidth(component, size.width + 40, size.height);
		assertEquals(whole, inkWidth(component, size.width, size.height), 1, where);
	}

	private static int inkWidth(JComponent component, int width, int height) {
		component.setOpaque(false);
		component.setForeground(Color.BLACK);
		component.setSize(width, height);
		component.doLayout();
		BufferedImage image = new BufferedImage((int) (width * scale), (int) (height * scale), BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.WHITE);
		graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
		graphics.scale(scale, scale);
		component.paint(graphics);
		graphics.dispose();
		int left = image.getWidth();
		int right = -1;
		for (int x = 0; x < image.getWidth(); x++)
			for (int y = 0; y < image.getHeight(); y++)
				if ((image.getRGB(x, y) & 0xff) < 128) {
					left = Math.min(left, x);
					right = Math.max(right, x);
				}
		return right - left;
	}
}
