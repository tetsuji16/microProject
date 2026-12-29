/*
 * MIT License
 *
 * Copyright (c) 2026 microProject
 */
package com.microproject.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.ParsePosition;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.field.FieldConverter;
import com.microproject.field.FieldParseException;
import com.microproject.util.DateTime;
import com.microproject.util.YearlessDateInputParser;

/** #3738: German guidance must cite examples accepted by the actual application parsers. */
class GermanMessageExamplesTest {
	private final Locale previous = Locale.getDefault();
	private final Locale previousFormat = Locale.getDefault(Locale.Category.FORMAT);
	private final Locale previousDisplay = Locale.getDefault(Locale.Category.DISPLAY);

	@BeforeEach
	void germanLocale() {
		Locale.setDefault(Locale.GERMANY);
		Messages.reset();
	}

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
		Locale.setDefault(Locale.Category.FORMAT, previousFormat);
		Locale.setDefault(Locale.Category.DISPLAY, previousDisplay);
		Messages.reset();
	}

	@Test
	void germanInvalidDateGuidanceUsesAcceptedExamplesAndTheBaseRange() throws Exception {
		ResourceBundle german = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.GERMANY);
		String message = german.getString("Message.invalidDate");
		assertTrue(message.startsWith("Ungültiges Datum\n"), message);
		for (String expected : new String[] {"TT.MM.JJ", "01.01.27", "1. Januar 1970", "31. Dezember 2049", "außerhalb"})
			assertTrue(message.contains(expected), message);
		assertFalse(message.contains("15/06/00") || message.contains("1984"), message);
		Date expected = Date.from(LocalDate.of(2027, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC));
		assertEquals(expected, YearlessDateInputParser.parseStrict(DateTime.utcShortDateFormatInstance(), "01.01.27"));
		assertEquals(expected, FieldConverter.convert("01.01.27", Date.class, null));
		assertEquals("01.01.27", DateTime.utcShortDateFormatInstance().format(expected));
		FieldParseException invalid = assertThrows(FieldParseException.class,
			() -> FieldConverter.convert("32.12.26", Date.class, null));
		assertNotNull(invalid.getCause());
		assertEquals(message, invalid.getCause().getMessage(), "the actual invalid-field route must use the German guidance");
	}

	@Test
	void germanInvalidDurationGuidanceUsesWorkingAndElapsedUnits() throws Exception {
		ResourceBundle german = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.GERMANY);
		String message = german.getString("Message.invalidDuration");
		assertTrue(message.startsWith("Ungültige Dauer.\n"), message);
		assertTrue(message.contains("ungültig") && message.contains("für verstrichene Tage"), message);
		assertFalse(message.contains("2 ed ein."), message);
		assertExample(message, "4h", 4, TimeUnit.HOURS);
		assertExample(message, "12d", 12, TimeUnit.DAYS);
		assertExample(message, "2 ed", 2, TimeUnit.ELAPSED_DAYS);
		assertThrows(FieldParseException.class, () -> FieldConverter.convert("2,5 unbekannt", Duration.class, null));
		assertEquals(message, Configuration.getFieldFromId("Field.duration").syntaxErrorForField());
		FieldParseException invalid = assertThrows(FieldParseException.class,
			() -> FieldConverter.convert("unbekannt", Duration.class, null));
		assertNotNull(invalid.getCause());
		assertEquals(message, invalid.getCause().getMessage());
	}

	private static void assertExample(String message, String example, double value, int unit) throws Exception {
		assertTrue(message.contains(example), message);
		ParsePosition position = new ParsePosition(0);
		Duration parsed = assertInstanceOf(Duration.class, DurationFormat.getInstance().parseObject(example, position));
		assertEquals(example.length(), position.getIndex(), "entire example must be parsed");
		assertEquals(Duration.getInstance(value, unit), parsed.getEncodedMillis(), example);
		assertEquals(parsed.getEncodedMillis(), assertInstanceOf(Duration.class,
			FieldConverter.convert(example, Duration.class, null)).getEncodedMillis());
		String display = DurationFormat.getInstance().format(parsed);
		assertEquals(parsed.getEncodedMillis(), assertInstanceOf(Duration.class,
			DurationFormat.getInstance().parseObject(display)).getEncodedMillis(), display);
	}
}
