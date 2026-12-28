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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.DateFormat;
import java.text.ParsePosition;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.field.Range;
import com.microproject.field.SelectOption;
import com.microproject.field.StaticSelect;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.schedule.ConstraintType;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.DateTime;
import com.microproject.util.SpecialDateFormat;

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
	void germanDurationInputsAcceptBothSpellings() {
		switchTo(Locale.GERMANY);
		DurationFormat format = (DurationFormat) DurationFormat.getInstance();
		for (String input : new String[] {"1 tag", "1 Tag", "1t", "1d"}) {
			assertEquals(Duration.getInstance(1.0D, TimeUnit.DAYS),
				((Duration) format.parseObject(input, new ParsePosition(0))).getEncodedMillis(), input);
		}
		for (String input : new String[] {"2 tage", "2 Tage"}) {
			assertEquals(Duration.getInstance(2.0D, TimeUnit.DAYS),
				((Duration) format.parseObject(input, new ParsePosition(0))).getEncodedMillis(), input);
		}
	}

	@Test
	void durationUnitsFollowASwitchFromJapaneseToEnglish() {
		switchTo(Locale.JAPAN);
		DurationFormat format = (DurationFormat) DurationFormat.getInstance();
		long threeDays = Duration.getInstance(3.0D, TimeUnit.DAYS);
		assertTrue(format.format(new Duration(threeDays)).contains("日"));

		switchTo(Locale.ENGLISH);
		assertTrue(format.format(new Duration(threeDays)).contains("day"));
		assertEquals(threeDays, ((Duration) format.parseObject("3 days", new ParsePosition(0))).getEncodedMillis());
		assertEquals(threeDays, ((Duration) format.parseObject("3d", new ParsePosition(0))).getEncodedMillis());
	}

	/** The choices of the real field, as a table cell and Task Information offer them. */
	@ParameterizedTest
	@CsvSource({"en, ja, Must Start On, 指定日に開始", "ja, en, 指定日に開始, Must Start On"})
	void constraintTypeChoicesFollowTheSwitchAndSetTheTask(String from, String to, String before, String after) throws Exception {
		switchTo(Locale.of(from));
		var field = Configuration.getFieldFromId("Field.constraintType");
		NormalTask task = newTask();
		List<Object> first = Arrays.asList(field.getOptions(task));
		assertTrue(first.contains(before), first.toString());

		switchTo(Locale.of(to));
		List<Object> second = Arrays.asList(field.getOptions(task));
		assertEquals(first.size(), second.size());
		assertTrue(second.contains(after), second.toString());
		assertFalse(second.contains(before), second.toString());
		field.setText(task, after, new FieldContext());
		assertEquals(ConstraintType.MSO, task.getConstraintType());
		assertEquals(after, field.getText(task, new FieldContext()));

		switchTo(Locale.of(from));
		assertEquals(before, field.getText(task, new FieldContext()), "the value stays, only its label changes");
	}

	/** A label from code is data, such as a name: a message with the same key must not replace it. */
	@Test
	void aLabelAddedWithoutAMessageKeyIsNeverTranslated() throws Exception {
		switchTo(Locale.ENGLISH);
		StaticSelect select = new StaticSelect();
		select.put("SchedulingType.FixedUnits", 7);
		switchTo(Locale.JAPAN);
		assertEquals("SchedulingType.FixedUnits", select.getKey(7));
		assertEquals(7, select.getValue("SchedulingType.FixedUnits"));
	}

	@Test
	void openEndedDatesAndRangeErrorsFollowTheLanguageSwitch() {
		Range range = new Range();
		range.setMinimum(2.0D);
		switchTo(Locale.ENGLISH);
		DateFormat dates = SpecialDateFormat.getSpecialInstance();
		assertEquals(Messages.getString("Date.NoEnd"), dates.format(DateTime.getMaxDate()));
		String english = assertThrows(FieldParseException.class, () -> range.validate(1.0D, new Field())).getMessage();

		switchTo(Locale.JAPAN);
		assertEquals("終了なし", dates.format(DateTime.getMaxDate()));
		assertEquals(DateTime.getMaxDate(), dates.parse("終了なし", new ParsePosition(0)));
		String japanese = assertThrows(FieldParseException.class, () -> range.validate(1.0D, new Field())).getMessage();
		assertTrue(english.contains("at least"), english);
		assertTrue(japanese.contains("少なくとも"), japanese);
	}

	private static void switchTo(Locale locale) {
		Locale.setDefault(locale);
		Messages.reset();
	}

	private static NormalTask newTask() {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("locale switch", undo), undo);
		project.initialize(false, false);
		return project.createScriptedTask();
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
