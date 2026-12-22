/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Color;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.util.ColorChoiceButton;
import com.microproject.ui.util.ColorPaletteProbe;

class GanttDrawingColorPaletteTest {
	@Test
	void drawingColorsUseThePaletteWithoutAutomatic() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			Color[] holder = { null };
			ColorChoiceButton button = (ColorChoiceButton) GanttDrawingCommand.colorButton("fill", "Fill", holder);
			ColorPaletteProbe.assertSharedPalette(button);
			assertNull(ColorPaletteProbe.find(button.getPalette(), ".automatic"));
			ColorPaletteProbe.pressEscape(button);
			assertNull(holder[0]);
			ColorPaletteProbe.pick(button, "92D050");
			assertEquals(new Color(0x92D050), holder[0]);
			assertEquals("Fill", button.getText());
		});
	}
}
