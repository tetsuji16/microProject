/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.task.NormalTask;

class TimelineTaskFontTest {
	@Test
	void japaneseTextStaysReadableInAFontWithoutJapaneseGlyphs() {
		String japanese = "設計レビュー";
		Font base = new Font("Dialog", Font.PLAIN, 11);
		Assumptions.assumeTrue(base.canDisplayUpTo(japanese) < 0, "no Japanese font is installed");
		String latin = Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
			.filter(family -> new Font(family, Font.PLAIN, 11).canDisplayUpTo("Design") < 0
				&& new Font(family, Font.PLAIN, 11).canDisplayUpTo(japanese) == 0)
			.findFirst().orElse(null);
		Assumptions.assumeTrue(latin != null, "every installed font has Japanese glyphs");
		for (int variant = 0; variant < 4; variant++) {
			NormalTask task = new NormalTask();
			task.setFontFamily(latin);
			task.setFontSize(20);
			task.setFontBold((variant & 1) != 0);
			task.setFontItalic((variant & 2) != 0);
			Font font = TimelineDialogBox.taskFont(base, task, TimelineItemFormat.NONE.over(task, base));
			assertEquals(latin, font.getFamily());
			assertEquals(20, font.getSize());
			assertEquals(-1, font.canDisplayUpTo(japanese), latin + " variant " + variant);
		}
	}
}
