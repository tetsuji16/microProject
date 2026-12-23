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
import static org.junit.jupiter.api.Assertions.assertSame;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Format;
import java.util.Locale;

import org.junit.jupiter.api.Test;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;

class FieldTextFormatTest {
	private static StaticSelect choices() {
		StaticSelect select = new StaticSelect();
		select.add("Low", Integer.valueOf(1));
		return select;
	}

	private static Format money() {
		return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.US));
	}

	@Test
	void nullAndHiddenDefaultValuesAreEmpty() {
		assertEquals("", FieldTextFormat.toText(null, money(), null, false, false, "Field.test", Double.class, null, null));
		assertEquals("", FieldTextFormat.toText(Double.valueOf(0), money(), Double.valueOf(0), true, false,
			"Field.test", Double.class, null, null));
		assertEquals("0.00", FieldTextFormat.toText(Double.valueOf(0), money(), Double.valueOf(0), false, false,
			"Field.test", Double.class, null, null));
	}

	@Test
	void amountsUseTheFieldFormat() {
		assertEquals("1,234.50", FieldTextFormat.toText(Double.valueOf(1234.5), money(), null, false, false,
			"Field.test", Double.class, null, null));
	}

	@Test
	void durationsUseTheDurationFormat() {
		Duration duration = new Duration(Duration.getInstance(3.0D, TimeUnit.DAYS));

		assertEquals(DurationFormat.getInstance().format(duration), FieldTextFormat.toText(duration,
			DurationFormat.getInstance(), null, false, false, "Field.test", Duration.class, null, null));
	}

	@Test
	void yesNoValuesUseTheMicrosoftProjectLabels() {
		assertEquals(BooleanText.label("Field.test", Boolean.TRUE),
			FieldTextFormat.toText(Boolean.TRUE, null, null, false, false, "Field.test", Boolean.class, null, null));
		assertEquals(BooleanText.label("Field.test", Boolean.FALSE),
			FieldTextFormat.toText(Boolean.FALSE, null, null, false, false, "Field.test", Boolean.class, null, null));
	}

	@Test
	void choiceLabelsFallBackByTheLimitToChoicesFlag() {
		StaticSelect select = choices();

		assertEquals("Low", FieldTextFormat.convertValueToStringUsingOptions(select, false, Integer.valueOf(1), "none"));
		assertEquals("none", FieldTextFormat.convertValueToStringUsingOptions(select, false, Integer.valueOf(9), "none"));
		assertEquals("9", FieldTextFormat.convertValueToStringUsingOptions(select, true, Integer.valueOf(9), "none"));
		assertEquals("typed", FieldTextFormat.convertValueToStringUsingOptions(select, false, "typed", "none"));
	}

	@Test
	void exportTurnsDurationsIntoDaysAndKeepsOtherValues() {
		Duration duration = new Duration(Duration.getInstance(3.0D, TimeUnit.DAYS));
		Object other = new Object();

		assertEquals(Double.valueOf(duration.getAsDays()), FieldTextFormat.convertValueForExport(duration));
		assertSame(other, FieldTextFormat.convertValueForExport(other));
	}
}
