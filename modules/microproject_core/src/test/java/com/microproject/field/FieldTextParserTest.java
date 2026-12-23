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
package com.microproject.field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Format;
import java.text.ParseException;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;

class FieldTextParserTest {
	private static final String YES_NO_FIELD = "Field.test";

	private static StaticSelect choices() {
		StaticSelect select = new StaticSelect();
		select.add("Low", Integer.valueOf(1));
		select.add("High", Integer.valueOf(2));
		return select;
	}

	private static Format money() {
		return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
	}

	@Test
	void choiceTextMapsToItsValueAndUnknownTextIsRejected() throws Exception {
		StaticSelect select = choices();

		assertEquals(Integer.valueOf(2), FieldTextParser.preprocess(select, false, YES_NO_FIELD, "High"));
		assertThrows(FieldParseException.class, () -> FieldTextParser.preprocess(select, false, YES_NO_FIELD, "Medium"));
		assertNull(FieldTextParser.preprocess(select, false, YES_NO_FIELD, null));
		assertEquals(Integer.valueOf(1), FieldTextParser.mapStringToValue(select, "Low"));
		assertNull(FieldTextParser.mapStringToValue(select, "Medium"));
		assertNull(FieldTextParser.mapStringToValue(null, "Low"));
	}

	@Test
	void yesNoTextParsesAndBlankMeansNo() throws Exception {
		assertEquals(Boolean.TRUE, FieldTextParser.parseYesNo(YES_NO_FIELD, "yes"));
		assertEquals(Boolean.FALSE, FieldTextParser.parseYesNo(YES_NO_FIELD, "N"));
		assertEquals(Boolean.FALSE, FieldTextParser.parseYesNo(YES_NO_FIELD, "  "));
		assertThrows(FieldParseException.class, () -> FieldTextParser.parseYesNo(YES_NO_FIELD, "maybe"));
	}

	@Test
	void plainTextIsReturnedUnchangedForAFormatToParse() throws Exception {
		String text = "12";
		assertSame(text, FieldTextParser.preprocess(null, false, YES_NO_FIELD, text));
	}

	@Test
	void percentTextAcceptsBareNumbersAndPercentSigns() throws Exception {
		assertEquals(FieldTextParser.parsePercentText("50%"), FieldTextParser.parsePercentText(" 50 "));
		assertEquals(Double.valueOf(0.0), FieldTextParser.parsePercentText("0"));
		assertThrows(FieldParseException.class, () -> FieldTextParser.parsePercentText("abc"));
		assertThrows(FieldParseException.class, () -> FieldTextParser.parsePercentText("50% done"));
	}

	@Test
	void wholeTextRejectsTrailingCharacters() throws Exception {
		Format format = money();

		assertEquals(1234.5, ((Number) FieldTextParser.parseWholeText(format, " 1,234.50 ")).doubleValue());
		assertThrows(ParseException.class, () -> FieldTextParser.parseWholeText(format, "12x"));
		assertThrows(ParseException.class, () -> FieldTextParser.parseWholeText(format, ""));
	}

	@Test
	void secondaryFormatIsTriedWhenTheFirstFails() throws Exception {
		Format strict = new Format() {
			private static final long serialVersionUID = 1L;

			@Override
			public StringBuffer format(Object obj, StringBuffer toAppendTo, java.text.FieldPosition pos) {
				return toAppendTo.append(obj);
			}

			@Override
			public Object parseObject(String source, java.text.ParsePosition pos) {
				return null;
			}
		};

		assertEquals(7.0, ((Number) FieldTextParser.parseText("7", strict, money(), Double.class, null)).doubleValue());
		assertThrows(FieldParseException.class, () -> FieldTextParser.parseText("7", strict, null, Double.class, null));
	}

	@Test
	void amountTextParsesWithTheMoneyFormatAndRejectsBlankOrInvalidText() throws Exception {
		assertEquals(1234.5, ((Number) FieldTextParser.parseText("1,234.50", money(), null, Double.class, null)).doubleValue());
		assertThrows(FieldParseException.class,
			() -> FieldTextParser.parseText("  ", money(), null, Double.class, null));
		assertThrows(FieldParseException.class,
			() -> FieldTextParser.parseText("twelve", money(), null, Double.class, null));
	}

	@Test
	void durationTextParsesWithTheDurationFormat() throws Exception {
		Object parsed = FieldTextParser.parseText("3d", DurationFormat.getInstance(), null, Duration.class, null);

		assertEquals(Duration.getInstance(3.0D, TimeUnit.DAYS), ((Duration) parsed).getEncodedMillis());
		assertThrows(FieldParseException.class,
			() -> FieldTextParser.parseText("soon", DurationFormat.getInstance(), null, Duration.class, null));
	}

	@Test
	void inputPassIsSkippedForNonTextAndRejectsNull() throws Exception {
		Integer number = Integer.valueOf(4);

		assertSame(number, FieldTextParser.parseInput(number, false, null, null, () -> "bad"));
		FieldParseException e = assertThrows(FieldParseException.class,
			() -> FieldTextParser.parseInput(null, false, null, null, () -> "bad"));
		assertEquals("bad", e.getMessage());
		assertEquals(0.5, FieldTextParser.parseInput("50%", true, null, null, () -> "bad"));
	}
}
