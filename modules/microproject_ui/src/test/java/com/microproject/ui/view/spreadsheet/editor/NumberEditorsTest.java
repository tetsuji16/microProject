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
package com.microproject.ui.view.spreadsheet.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.datatype.Rate;

/** #4091: money, rate and number editors read the whole text; null is refused by the model. */
class NumberEditorsTest {
	private final Locale original = Locale.getDefault();

	@AfterEach
	void restore() {
		Locale.setDefault(original);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|1,5", "ja-JP|1,5", "de-DE|1.5", "en-US|5 junk", "ja-JP|5 junk",
		"de-DE|5 junk", "en-US|junk" })
	void invalidTextHasNoValue(String locale, String text) {
		Locale.setDefault(Locale.forLanguageTag(locale));
		assertNull(money(text));
		assertNull(rate(text));
		var field = Configuration.getFieldFromId("Field.priority");
		var spinner = SpinEditor.getJSpinnerInstance(field, 500, false);
		((javax.swing.JSpinner.DefaultEditor) spinner.getEditor()).getTextField().setText(text);
		assertThrows(java.text.ParseException.class, () -> SpinEditor.parseValue(spinner, field));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "en-US|1,234.5|1234.5", "en-US|$1,234.50|1234.5", "de-DE|1.234,5|1234.5",
		"de-DE|5 \u20ac|5", "ja-JP|1,234|1234" })
	void validTextIsTheAmount(String locale, String text, double expected) {
		Locale.setDefault(Locale.forLanguageTag(locale));
		assertEquals(expected, ((Number) money(text)).doubleValue(), 1e-9);
		Rate rate = (Rate) rate(text);
		assertEquals(expected, rate.getValue() * Duration.timeUnitFactor(rate.getTimeUnit()), 1e-9);
	}

	private static Object money(String text) {
		var editor = new MoneyEditor();
		editor.component.setText(text);
		return editor.getCellEditorValue();
	}

	private static Object rate(String text) {
		var editor = new RateEditor(null, true, false, true);
		editor.component.setText(text);
		return editor.getCellEditorValue();
	}
}
