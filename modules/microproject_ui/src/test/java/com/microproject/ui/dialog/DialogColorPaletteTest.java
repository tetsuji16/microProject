/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Color;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.util.ColorChoiceButton;
import com.microproject.ui.util.ColorPaletteProbe;

class DialogColorPaletteTest {
	@Test
	void gridlinesColorUsesThePaletteWithoutAutomatic() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Color[] selected = { Color.GRAY };
			ColorChoiceButton button = GridlinesDialogBox.colorButton(null, selected);
			ColorPaletteProbe.assertSharedPalette(button);
			assertNull(ColorPaletteProbe.find(button.getPalette(), ".automatic"));
			ColorPaletteProbe.pressEscape(button);
			assertEquals(Color.GRAY, selected[0]);
			ColorPaletteProbe.pick(button, "0070C0");
			assertEquals(new Color(0x0070C0), selected[0]);
		});
	}

	@Test
	void preferencesColorUsesThePaletteWithAutomatic() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var choice = new PreferencesDialogBox.ColorChoice("color", null, "Choose", "Automatic", null);
			ColorChoiceButton button = (ColorChoiceButton) choice.controls().getComponent(0);
			ColorPaletteProbe.assertSharedPalette(button);
			assertNotNull(ColorPaletteProbe.find(button.getPalette(), ".automatic"));
			ColorPaletteProbe.pressEscape(button);
			assertNull(choice.rgb());
			ColorPaletteProbe.pick(button, "000000");
			assertEquals(Color.BLACK.getRGB(), choice.rgb());
			assertEquals("#000000", button.getText());
			ColorPaletteProbe.find(button.getPalette(), ".automatic").doClick(0);
			assertNull(choice.rgb());
			assertEquals("Automatic", button.getText());
		});
	}
}
