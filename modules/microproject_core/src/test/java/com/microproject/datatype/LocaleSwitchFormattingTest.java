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
package com.microproject.datatype;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.ParsePosition;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.field.SelectOption;
import com.microproject.field.StaticSelect;
import com.microproject.i18n.Messages;

/** Issue #3539: unit names and choice labels must follow a display-language change. */
class LocaleSwitchFormattingTest {
	private final Locale previousLocale = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previousLocale);
		Messages.reset();
	}

	@Test
	void durationUnitsAndBothInputSpellingsFollowTheLanguageSwitch() {
		Locale.setDefault(Locale.ENGLISH);
		Messages.reset();
		DurationFormat format = (DurationFormat) DurationFormat.getInstance();
		long threeDays = Duration.getInstance(3.0D, TimeUnit.DAYS);
		String english = format.format(new Duration(threeDays));
		assertTrue(english.contains("d"), english);
		assertFalse(english.contains("日"), english);

		Locale.setDefault(Locale.JAPAN);
		Messages.reset();
		String japanese = format.format(new Duration(threeDays));
		assertTrue(japanese.contains("日"), japanese);
		assertFalse(japanese.contains("d"), japanese);
		assertEquals(threeDays, ((Duration) format.parseObject("3日", new ParsePosition(0))).getEncodedMillis());
		assertEquals(threeDays, ((Duration) format.parseObject("3d", new ParsePosition(0))).getEncodedMillis());

		Locale.setDefault(Locale.ENGLISH);
		Messages.reset();
		String englishAgain = format.format(new Duration(threeDays));
		assertTrue(englishAgain.contains("d"), englishAgain);
		assertFalse(englishAgain.contains("日"), englishAgain);
		assertEquals(threeDays, ((Duration) format.parseObject("3 days", new ParsePosition(0))).getEncodedMillis());
	}

	@Test
	void taskTypeChoiceLabelsFollowTheLanguageSwitchAndKeepTheirValues() throws Exception {
		Locale.setDefault(Locale.ENGLISH);
		Messages.reset();
		StaticSelect select = taskTypeSelect();
		assertEquals(0, select.getValue("Fixed Units"));
		assertEquals(1, select.getValue("Fixed Duration"));
		assertEquals(2, select.getValue("Fixed Work"));

		Locale.setDefault(Locale.JAPAN);
		Messages.reset();
		assertEquals("固定単位数", select.getKeyArrayWithoutNull()[0]);
		assertEquals(0, select.getValue("固定単位数"));
		assertEquals(1, select.getValue("固定期間"));
		assertEquals(2, select.getValue("固定作業時間"));
		assertEquals("固定単位数", select.getKey(0));
	}

	private static StaticSelect taskTypeSelect() {
		String[] keys = { "SchedulingType.FixedUnits", "SchedulingType.FixedDuration", "SchedulingType.FixedWork" };
		StaticSelect select = new StaticSelect();
		for (int i = 0; i < keys.length; i++) {
			SelectOption option = new SelectOption();
			option.setKey(keys[i]);
			option.setValue(Integer.toString(i));
			select.addOption(option);
		}
		return select;
	}
}
