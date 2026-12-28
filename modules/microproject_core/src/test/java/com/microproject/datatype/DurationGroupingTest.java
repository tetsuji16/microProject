/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.datatype;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.Format;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldConverter;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;

/** #3851: do not turn a malformed locale grouping into a larger duration. */
class DurationGroupingTest {
	private final Locale previous = Locale.getDefault();
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Messages.reset();
	}

	@Test
	void germanMalformedGroupingIsRejectedInsteadOfMultiplyingDuration() throws Exception {
		switchTo(Locale.GERMANY);
		Format duration = DurationFormat.getInstance();
		for (String malformed : new String[] {"2.5 Tage", "12.34d", "1.23.456d", ".5d", "+2.5d", "-2.5d"}) {
			assertRejected(duration, malformed);
		}
		assertValue(duration, "2,5 Tage", 2.5, TimeUnit.DAYS);
		assertValue(duration, "1234,5d", 1234.5, TimeUnit.DAYS);
		assertValue(duration, "1.234,5d", 1234.5, TimeUnit.DAYS);
		assertValue(duration, "1.234d", 1234, TimeUnit.DAYS);
		assertValue(duration, ",5d", 0.5, TimeUnit.DAYS);
		assertValue(duration, "+1.234,5d", 1234.5, TimeUnit.DAYS);
		assertValue(duration, "-1.234,5d", -1234.5, TimeUnit.DAYS);
		assertValue(duration, "4h", 4, TimeUnit.HOURS);
		assertValue(duration, "12d", 12, TimeUnit.DAYS);
		assertValue(duration, "2 ed", 2, TimeUnit.ELAPSED_DAYS);
		assertValue(duration, "1.000,5 ed", 1000.5, TimeUnit.ELAPSED_DAYS);
		assertValue(duration, "1.234,5%", 12.345, TimeUnit.PERCENT);
		assertValue(DurationFormat.getWorkInstance(), "1.234,5h", 1234.5, TimeUnit.HOURS);
		assertRejected(DurationFormat.getWorkInstance(), "2.5h");
		assertRejected(DurationFormat.getSignedInstance(), "-2.5d");
		assertNull(duration.parseObject("1d 2h", new ParsePosition(0)), "unsupported combined-unit syntax is unchanged");
		FieldParseException invalid = assertThrows(FieldParseException.class,
			() -> FieldConverter.convert("2.5 Tage", Duration.class, null));
		assertTrue(invalid.getMessage().contains(Messages.getString("Message.invalidDuration")), invalid.toString());
	}

	@Test
	void otherLocalesKeepValidGroupedAndUngroupedValues() throws Exception {
		for (Locale locale : new Locale[] {Locale.US, Locale.JAPAN, Locale.FRANCE, Locale.forLanguageTag("ar-EG")}) {
			switchTo(locale);
			Format duration = DurationFormat.getInstance();
			NumberFormat number = NumberFormat.getNumberInstance();
			String grouped = number.format(1234.5);
			number.setGroupingUsed(false);
			String ungrouped = number.format(1234.5);
			String alias = Messages.getString("Units.day.plural").split("\\|", -1)[3];
			assertValue(duration, grouped + alias, 1234.5, TimeUnit.DAYS);
			assertValue(duration, ungrouped + alias, 1234.5, TimeUnit.DAYS);
			assertValue(duration, number.format(2.5) + alias, 2.5, TimeUnit.DAYS);
			assertValue(duration, number.format(-2.5) + alias, -2.5, TimeUnit.DAYS);
		}
		switchTo(Locale.US);
		assertRejected(DurationFormat.getInstance(), "12,34d");
		assertValue(DurationFormat.getInstance(), "1234.5d", 1234.5, TimeUnit.DAYS);
		switchTo(Locale.JAPAN);
		assertRejected(DurationFormat.getInstance(), "12,34日");
		assertValue(DurationFormat.getInstance(), "1234.5日", 1234.5, TimeUnit.DAYS);
	}

	@Test
	void actualNumericLocaleNotDisplayLanguageControlsGroupingAndParsePosition() throws Exception {
		switchTo(Locale.US);
		Locale.setDefault(Locale.Category.FORMAT, Locale.GERMANY);
		assertRejected(DurationFormat.getInstance(), "2.5d");
		assertValue(DurationFormat.getInstance(), "2,5d", 2.5, TimeUnit.DAYS);
		ParsePosition invalid = new ParsePosition(7);
		assertNull(DurationFormat.getInstance().parseObject("prefix +2.5d", invalid));
		assertEquals(7, invalid.getIndex(), "failed nonzero position must not claim a consumed value");
		assertTrue(invalid.getErrorIndex() >= 7);
		ParsePosition valid = new ParsePosition(7);
		String input = "prefix +1.234,5d";
		Duration value = assertInstanceOf(Duration.class, DurationFormat.getInstance().parseObject(input, valid));
		assertEquals(input.length(), valid.getIndex());
		assertEquals(Duration.getInstance(1234.5, TimeUnit.DAYS), value.getEncodedMillis());
	}

	@Test
	void actualTaskDurationFieldRefusesMalformedGroupingWithoutChangingModelOrHistory() throws Exception {
		switchTo(Locale.GERMANY);
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("duration grouping", undo), undo);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		project.recalculate();
		undo.clear();
		long start = task.getStart(), finish = task.getEnd(), millis = task.getDurationMillis();
		long revision = project.getMutationState().revision();
		boolean dirty = project.isGroupDirty();
		var edits = java.util.List.copyOf(undo.getEditNames());
		var field = Configuration.getFieldFromId("Field.duration");
		assertThrows(FieldParseException.class, () -> field.setText(task, "2.5 Tage", new FieldContext()));
		assertEquals(start, task.getStart());
		assertEquals(finish, task.getEnd());
		assertEquals(millis, task.getDurationMillis());
		assertEquals(revision, project.getMutationState().revision());
		assertEquals(dirty, project.isGroupDirty());
		assertEquals(edits, undo.getEditNames());
		field.setText(task, "2,5 Tage", new FieldContext());
		assertEquals(Duration.millis(Duration.getInstance(2.5, TimeUnit.DAYS)), task.getDurationMillis());
	}

	private static void assertValue(Format format, String input, double value, int type) throws Exception {
		ParsePosition position = new ParsePosition(0);
		Duration parsed = assertInstanceOf(Duration.class, format.parseObject(input, position), input);
		assertEquals(input.length(), position.getIndex(), input);
		assertEquals(Duration.getInstance(value, type), parsed.getEncodedMillis(), input);
	}

	private static void assertRejected(Format format, String input) {
		ParsePosition position = new ParsePosition(0);
		assertNull(format.parseObject(input, position), input);
		assertEquals(0, position.getIndex(), input);
		assertTrue(position.getErrorIndex() >= 0, input);
		assertThrows(ParseException.class, () -> format.parseObject(input), input);
	}

	private static void switchTo(Locale locale) {
		Locale.setDefault(locale);
		Messages.reset();
	}
}
