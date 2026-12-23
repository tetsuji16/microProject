/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.ColorLuminance;

/** Task names stay readable on Calendar and Team Planner cards in both themes (#3030). */
class CalendarCardContrastTest {
	@AfterEach
	void restoreTheme() {
		MicroProjectTheme.installLight();
	}

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void themeColouredCardsHaveReadableNames(boolean dark) {
		if (dark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
		assertReadable("automatic", CalendarViewDialogBox.cardFill(null, false, false));
		assertReadable("manual", CalendarViewDialogBox.cardFill(null, false, true));
		assertReadable("inactive", CalendarViewDialogBox.cardFill(null, true, false));
		for (TeamPlannerViewSettings.Category category : TeamPlannerViewSettings.Category.values())
			assertReadable("planner " + category, TeamPlannerDialogBox.TeamPlannerCanvas.defaultFill(category));
	}

	@Test
	void chosenBarColoursStillDecideTheTextByTheirBrightness() {
		assertEquals(new Color(0xFFE699), CalendarViewDialogBox.cardFill(0xFFE699, true, true));
		assertEquals(Color.BLACK, ColorLuminance.textOn(CalendarViewDialogBox.cardFill(0xFFE699, false, false)));
		assertEquals(Color.WHITE, ColorLuminance.textOn(CalendarViewDialogBox.cardFill(0x1F3864, false, false)));
	}

	@Test
	void blackOrWhiteIsReadableOnEveryColour() {
		for (int red = 0; red < 256; red += 15)
			for (int green = 0; green < 256; green += 15)
				for (int blue = 0; blue < 256; blue += 15)
					assertReadable("any", new Color(red, green, blue));
	}

	private static void assertReadable(String name, Color fill) {
		double one = ColorLuminance.relativeLuminance(fill) + 0.05;
		double other = ColorLuminance.relativeLuminance(ColorLuminance.textOn(fill)) + 0.05;
		double contrast = Math.max(one, other) / Math.min(one, other);
		assertTrue(contrast >= 4.5, name + " card " + fill + " has contrast " + contrast);
	}
}
