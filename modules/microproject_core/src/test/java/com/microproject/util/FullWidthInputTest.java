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
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.text.ParsePosition;
import java.util.Date;
import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.PercentFormat;

class FullWidthInputTest {
	@Test
	void convertsFullWidthAsciiRangeOnly() {
		assertEquals("1.5d 10%", FullWidthInput.normalize("１．５ｄ　１０％"));
		assertEquals("2026/11/12", FullWidthInput.normalize("２０２６／１１／１２"));
		assertEquals("-1,000", FullWidthInput.normalize("－１，０００"));
		assertEquals("3日 5時間 週 ｱｲ", FullWidthInput.normalize("3日 5時間 週 ｱｲ"));
		assertEquals("カタカナ", FullWidthInput.normalize("カタカナ"));
		assertEquals("￥", FullWidthInput.normalize("￥"));
	}

	@Test
	void isNullSafeAndReturnsSameInstanceWhenUnchanged() {
		assertNull(FullWidthInput.normalize(null));
		String plain = new String("3d");
		assertSame(plain, FullWidthInput.normalize(plain));
	}

	@Test
	void durationParsesFullWidthLikeHalfWidth() {
		DurationFormat format = (DurationFormat) DurationFormat.getInstance();
		assertEquals(parse(format, "3d"), parse(format, "３ｄ"));
		assertEquals(parse(format, "5h"), parse(format, "５ｈ"));
		assertEquals(parse(format, "1.5d"), parse(format, "１．５ｄ"));
		assertEquals(parse(format, "2w"), parse(format, "２ｗ"));
	}

	@Test
	void percentParsesFullWidth() throws Exception {
		assertEquals(((Number) PercentFormat.getInstance().parseObject("10%")).doubleValue(),
			((Number) PercentFormat.getInstance().parseObject("１０％")).doubleValue());
	}

	@Test
	void specialDateParsesFullWidth() {
		java.text.DateFormat format = SpecialDateFormat.getSpecialInstance();
		// Format with the same instance so the text matches the running locale's date pattern.
		Date expected = new Date(1794474000000L);
		String halfText = format.format(expected);
		Date half = format.parse(halfText, new ParsePosition(0));
		Date full = format.parse(toFullWidth(halfText), new ParsePosition(0));
		assertEquals(expected, half, "the half-width date must parse");
		assertEquals(expected, full);
	}

	private static String toFullWidth(String text) {
		StringBuilder out = new StringBuilder(text.length());
		for (char c : text.toCharArray())
			out.append(c == ' ' ? '\u3000' : c >= '!' && c <= '~' ? (char) (c + 0xFEE0) : c);
		return out.toString();
	}

	private static Object parse(DurationFormat format, String text) {
		Object result = format.parseObject(text, new ParsePosition(0));
		if (result == null)
			throw new AssertionError("not parsed: " + text);
		return result;
	}
}
