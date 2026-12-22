/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.gantt;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.util.ColorChoiceButton;
import com.microproject.ui.util.ColorPaletteProbe;

class BarColorFieldPaletteTest {
	@Test
	void pressingTheSwatchDoesNotOpenTheChooserDirectly() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			BarColorField field = new BarColorField(null, 0x123456, null);
			assertDoesNotThrow(() -> field.getSwatchButton().doClick(0));
		});
	}

	@Test
	void swatchUsesThePaletteWithAutomatic() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			BarColorField field = new BarColorField(null, 0x123456, null);
			ColorChoiceButton button = (ColorChoiceButton) field.getSwatchButton();
			ColorPaletteProbe.assertSharedPalette(button);
			assertNotNull(ColorPaletteProbe.find(button.getPalette(), ".automatic"));
			ColorPaletteProbe.pressEscape(button);
			assertEquals(0x123456, field.getRgb());
			ColorPaletteProbe.pick(button, "7030A0");
			assertEquals(0x7030A0, field.getRgb());
			ColorPaletteProbe.find(button.getPalette(), ".automatic").doClick(0);
			assertNull(field.getRgb());
		});
	}
}
