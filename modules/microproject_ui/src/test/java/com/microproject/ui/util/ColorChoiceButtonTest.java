/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

class ColorChoiceButtonTest {
	private static ColorChoiceButton button(boolean allowAutomatic, List<Color> chosen) {
		return new ColorChoiceButton("test", "Caption", "Choose color", null, allowAutomatic, chosen::add);
	}

	@Test
	void automaticIsOfferedOnlyWhenTheItemHasOne() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			List<Color> chosen = new ArrayList<>();
			assertNull(ColorPaletteProbe.find(button(false, chosen).getPalette(), ".automatic"));
			AbstractButton automatic = ColorPaletteProbe.find(button(true, chosen).getPalette(), ".automatic");
			assertNotNull(automatic);
			automatic.doClick(0);
			assertEquals(1, chosen.size());
			assertNull(chosen.get(0));
		});
	}

	@Test
	void captionKeepsTheNormalButtonColorsForBlackAndWhite() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ColorChoiceButton button = button(false, new ArrayList<>());
			JButton plain = new JButton();
			for (Color color : new Color[] { Color.BLACK, Color.WHITE }) {
				button.showColor(color);
				assertEquals(plain.getForeground(), button.getForeground());
				assertEquals(plain.getBackground(), button.getBackground());
				assertEquals("Caption", button.getText());
				assertNotNull(button.getIcon());
			}
		});
	}

	@Test
	void currentColorIsSelectedAndKeysAreBound() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ColorChoiceButton button = button(true, new ArrayList<>());
			JToggleButton red = (JToggleButton) ColorPalette.markCurrent(button.getPalette(), Color.RED);
			assertEquals("#FF0000", red.getActionCommand());
			assertTrue(red.isSelected());
			assertEquals("Choose color", button.getAccessibleContext().getAccessibleName());
			assertNotNull(button.getInputMap().get(KeyStroke.getKeyStroke("ENTER")));
			assertNotNull(button.getInputMap().get(KeyStroke.getKeyStroke("DOWN")));
			assertNotNull(red.getInputMap().get(KeyStroke.getKeyStroke("LEFT")));
			assertTrue(ColorPalette.markCurrent(button.getPalette(), null).getName().endsWith(".automatic"));
			assertTrue(!red.isSelected());
		});
	}
}
