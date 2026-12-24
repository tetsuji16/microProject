/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.font.TextAttribute;
import java.util.Arrays;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.model.task.NormalTask;

class TaskFontStyleTest {
	/** Most Latin fonts have no Japanese glyphs, and a plain {@link Font} then paints boxes. */
	@Test
	void japaneseTextStaysReadableInAFontWithoutJapaneseGlyphs() {
		String japanese = "設計レビュー";
		Assumptions.assumeTrue(new Font("Dialog", Font.PLAIN, 11).canDisplayUpTo(japanese) < 0, "no Japanese font is installed");
		String latin = Arrays.stream(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames())
			.filter(family -> new Font(family, Font.PLAIN, 11).canDisplayUpTo("Design") < 0
				&& new Font(family, Font.PLAIN, 11).canDisplayUpTo(japanese) == 0)
			.findFirst().orElse(null);
		Assumptions.assumeTrue(latin != null, "every installed font has Japanese glyphs");
		Font fallback = new Font("Dialog", Font.PLAIN, 11);
		for (int variant = 0; variant < 16; variant++) {
			NormalTask task = new NormalTask();
			task.setFontFamily(latin);
			task.setFontSize(20);
			task.setFontBold((variant & 1) != 0);
			task.setFontItalic((variant & 2) != 0);
			task.setFontStrikethrough((variant & 4) != 0);
			task.setFontUnderline((variant & 8) != 0);
			Font resolved = TaskFontStyle.resolveFont(task, fallback);
			assertEquals(latin, resolved.getFamily());
			assertEquals(20, resolved.getSize());
			assertEquals(-1, resolved.canDisplayUpTo(japanese), latin + " variant " + variant);
		}
	}

	@Test
	void resolvesAllTaskFontPropertiesWithoutChangingFallbackForPlainTasks() {
		Font fallback = new Font("Dialog", Font.PLAIN, 11);
		NormalTask task = new NormalTask();
		assertEquals(fallback, TaskFontStyle.resolveFont(task, fallback));

		task.setFontFamily("Serif");
		task.setFontSize(16);
		task.setFontBold(true);
		task.setFontItalic(true);
		task.setFontStrikethrough(true);
		task.setFontColor(Integer.valueOf(0x123456));

		Font resolved = TaskFontStyle.resolveFont(task, fallback);
		assertEquals("Serif", resolved.getFamily());
		assertEquals(16, resolved.getSize());
		assertEquals(Font.BOLD | Font.ITALIC, resolved.getStyle());
		assertEquals(TextAttribute.STRIKETHROUGH_ON, resolved.getAttributes().get(TextAttribute.STRIKETHROUGH));
		assertEquals(new Color(0x123456), TaskFontStyle.resolveColor(task, Color.BLACK));
	}

	@Test
	void underlineAndBackgroundFillAreResolvedFromTheTaskAndLeaveOtherTasksUntouched() {
		Font fallback = new Font("Dialog", Font.PLAIN, 11);
		NormalTask task = new NormalTask();
		assertEquals(null, TaskFontStyle.resolveBackground(task, null));
		task.setFontUnderline(true);
		task.setFontBackground(Integer.valueOf(0x00FF00));

		assertEquals(java.awt.font.TextAttribute.UNDERLINE_ON,
			TaskFontStyle.resolveFont(task, fallback).getAttributes().get(TextAttribute.UNDERLINE));
		assertEquals(new Color(0x00FF00), TaskFontStyle.resolveBackground(task, null));
		assertEquals(null, TaskFontStyle.resolveBackground(new NormalTask(), null));
	}

	@Test
	void inactiveTasksAreRenderedDimmedAndStruckThroughWithoutChangingSavedFormatting() {
		Font fallback = new Font("Dialog", Font.PLAIN, 11);
		NormalTask task = new NormalTask();
		task.setInactiveTask(true);

		Font inactive = TaskFontStyle.resolveFont(task, fallback);

		assertEquals(TextAttribute.STRIKETHROUGH_ON,
			inactive.getAttributes().get(TextAttribute.STRIKETHROUGH));
		assertNotEquals(Color.BLACK, TaskFontStyle.resolveColor(task, Color.BLACK));
		assertEquals(false, task.isFontStrikethrough(), "rendering must not mutate the user's font formatting");
	}
}
