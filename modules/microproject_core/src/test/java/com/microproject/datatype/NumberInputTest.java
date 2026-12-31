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
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.text.NumberFormat;
import java.text.ParseException;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.field.FieldConverter;
import com.microproject.field.FieldTextParser;

/** Issue #4091: typed numbers, money and rates are read whole, and a misplaced grouping separator is an error. */
class NumberInputTest {
	private final Locale original = Locale.getDefault();

	@AfterEach
	void restore() {
		Locale.setDefault(original);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|1,5", "en-US|1234,5", "en-US|1,2345", "en-US|1,,234", "en-US|1.5,000",
		"en-US|5 junk", "en-US|junk", "en-US|$1,5", "en-US|$5 junk", "ja-JP|1,5", "ja-JP|5 junk", "de-DE|1.5",
		"de-DE|12.34", "de-DE|1.5 \u20ac", "de-DE|5 junk", "de-DE|5 \u20ac junk", "hi-IN|1,5", "hi-IN|1,00,00" })
	void invalidTextIsRefused(String locale, String text) {
		Locale.setDefault(Locale.forLanguageTag(locale));
		assertThrows(ParseException.class,
			() -> FieldTextParser.parseWholeText(Money.getMoneyFormatInstance(), text), "money");
		assertThrows(ParseException.class,
			() -> FieldTextParser.parseWholeText(NumberFormat.getInstance(), text), "number");
		assertThrows(Exception.class, () -> FieldConverter.convert(text, Money.class, null), "stored money");
		assertThrows(ParseException.class, () -> rate(text), "rate");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|1.5|1.5", "en-US|1234.5|1234.5", "en-US|1,234|1234",
		"en-US|1,234,567.25|1234567.25", "en-US|-5|-5", "ja-JP|1,234.5|1234.5", "de-DE|1,5|1.5", "de-DE|1.234|1234",
		"de-DE|1.234,5|1234.5", "hi-IN|1,234.5|1234.5", "hi-IN|1,00,000|100000", "hi-IN|12,34,567.5|1234567.5" })
	void validNumbersKeepTheirValue(String locale, String text, double expected) throws Exception {
		Locale.setDefault(Locale.forLanguageTag(locale));
		assertEquals(expected, number(FieldTextParser.parseWholeText(NumberFormat.getInstance(), text)), 1e-9);
		assertEquals(expected, number(FieldTextParser.parseWholeText(Money.getMoneyFormatInstance(), text)), 1e-9);
		assertEquals(expected, number(FieldConverter.convert(text, Money.class, null)), 1e-9);
		assertEquals(expected, rate(text), 1e-9);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|$5|5", "en-US|$1,234.50|1234.5", "en-US|-$5|-5", "en-US|5 USD|5",
		"ja-JP|\uffe51,234|1234", "ja-JP|500\u5186|500", "ja-JP|\uff11\uff0c\uff12\uff13\uff14|1234",
		"de-DE|5 \u20ac|5", "de-DE|5\u20ac|5", "de-DE|1.234,50\u00a0\u20ac|1234.5", "de-DE|-5 \u20ac|-5" })
	void currencyMarksAreRead(String locale, String text, double expected) throws Exception {
		Locale.setDefault(Locale.forLanguageTag(locale));
		assertEquals(expected, number(FieldTextParser.parseWholeText(Money.getMoneyFormatInstance(), text)), 1e-9);
		assertEquals(expected, number(FieldConverter.convert(text, Money.class, null)), 1e-9);
		assertEquals(expected, rate(text), 1e-9);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|$1,234.50/h|1234.5", "en-US|5/h|5", "en-US|5 / h|5",
		"de-DE|5,5 \u20ac/h|5.5", "ja-JP|1,234/h|1234" })
	void hourlyRatesAreRead(String locale, String text, double expected) throws Exception {
		Locale.setDefault(Locale.forLanguageTag(locale));
		Rate rate = (Rate) RateFormat.getInstance(null, true, false, true).parseObject(text);
		assertEquals(TimeUnit.HOURS, rate.getTimeUnit());
		assertEquals(expected / Duration.timeUnitFactor(TimeUnit.HOURS), rate.getValue(), 1e-12);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "5 junk/h", "5/junk", "5/h junk", "5 h" })
	void rateTextWithOtherWordsIsRefused(String text) {
		Locale.setDefault(Locale.US);
		var format = RateFormat.getInstance(null, true, false, true);
		assertEquals(null, format.parseObject(text, new java.text.ParsePosition(0)));
	}

	@ParameterizedTest
	@CsvSource({ "kg", "m/s", "' kg '", "\uff08\u500b\uff09", "\uff4d\u00b2" })
	void materialUnitsMayFollowTheAmount(String label) throws Exception {
		Locale.setDefault(Locale.US);
		var format = RateFormat.getInstance(label, false, false, false);
		for (String text : new String[] { "5", "5 " + label, "5" + label.toUpperCase(Locale.ROOT) }) {
			Rate rate = (Rate) format.parseObject(text);
			assertEquals(5, rate.getValue(), 1e-9, text);
			assertEquals(TimeUnit.NON_TEMPORAL, rate.getTimeUnit(), text);
		}
		assertEquals(5, ((Rate) format.parseObject(format.format(new Rate(5, TimeUnit.NON_TEMPORAL)))).getValue(), 1e-9);
		assertEquals(TimeUnit.DAYS, ((Rate) format.parseObject("5 " + label + "/d")).getTimeUnit());
		assertThrows(ParseException.class, () -> format.parseObject("5 junk"));
	}

	@org.junit.jupiter.api.Test
	void materialQuantityIsNotReadAsAPercentage() throws Exception {
		Locale.setDefault(Locale.US);
		var field = com.microproject.configuration.Configuration.getFieldFromId("Field.rate");
		var material = new CanSupplyRateUnit() {
			@Override public String getTimeUnitLabel() { return "kg"; }
			@Override public boolean isMaterial() { return true; }
		};
		for (String text : new String[] { "5", "5 kg" })
			assertEquals(5, ((Rate) field.getFormat(material).parseObject(text)).getValue(), 1e-9, text);
		field.validateValue(material, "5 kg", null);
		assertThrows(com.microproject.field.FieldParseException.class, () -> field.validateValue(material, "5 junk", null));
		assertEquals(0.05, ((Rate) field.getFormat().parseObject("5")).getValue(), 1e-9);
	}

	/** Text that a cell shows must be accepted again when the edit is confirmed unchanged. */
	@org.junit.jupiter.api.Test
	void displayedAmountsAreReadBackInEveryLocale() {
		var failures = new java.util.ArrayList<String>();
		for (Locale locale : Locale.getAvailableLocales()) {
			Locale.setDefault(locale);
			for (double value : new double[] { 0, 5, 1234.5, 1234567.5, -1234567.5 }) {
				checkReadBack(failures, NumberFormat.getInstance(), value);
				checkReadBack(failures, NumberFormat.getCurrencyInstance(), value);
			}
		}
		assertEquals(java.util.List.of(), failures);
	}

	private static void checkReadBack(java.util.List<String> failures, NumberFormat format, double value) {
		String text = format.format(value);
		try {
			double expected = format.parse(text).doubleValue();
			if (number(FieldTextParser.parseWholeText(format, text)) != expected)
				failures.add(Locale.getDefault() + " " + text);
		} catch (ParseException e) {
			failures.add(Locale.getDefault() + " " + text + " refused");
		}
	}

	private static double rate(String text) throws ParseException {
		Rate rate = (Rate) RateFormat.getInstance(null, true, false, true).parseObject(text);
		return rate.getValue() * Duration.timeUnitFactor(rate.getTimeUnit());
	}

	private static double number(Object value) {
		return ((Number) value).doubleValue();
	}
}
