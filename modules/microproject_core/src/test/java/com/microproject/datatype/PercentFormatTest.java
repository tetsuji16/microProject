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

import java.util.Locale;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.microproject.field.FieldParseException;
import com.microproject.field.FieldTextParser;

/** Issue #4034: number, optional space and optional percent marker read the same in every locale. */
class PercentFormatTest {
	@ParameterizedTest
	@CsvSource({ "de-DE,50,0.5", "de-DE,50%,0.5", "de-DE,50 %,0.5", "de-DE,50\u00a0%,0.5", "de-DE,50\u202f%,0.5",
		"de-DE,0%,0", "de-DE,100%,1", "de-DE,'50,5%',0.505", "de-DE,'1.000 %',10", "de-DE,５０％,0.5",
		"en-US,50,0.5", "en-US,50%,0.5", "en-US,50 %,0.5", "en-US,50\u00a0%,0.5", "en-US,50.5%,0.505",
		"en-US,'1,000%',10", "ja-JP,50,0.5", "ja-JP,50%,0.5", "ja-JP,50 %,0.5", "ja-JP,50.5%,0.505",
		"ja-JP,５０％,0.5",
		"de-DE,'1.000,5%',10.005", "en-US,'1,000.5%',10.005", "en-US,1000%,10", "fr-FR,50 %,0.5" })
	void acceptsCommonSpellings(String locale, String text, double expected) throws Exception {
		in(locale, () -> assertEquals(expected, FieldTextParser.parsePercentText(text), 1e-12, text));
	}

	@ParameterizedTest
	@CsvSource({ "de-DE,50%%", "de-DE,50 % extra", "de-DE,50 junk", "de-DE,%", "de-DE,abc", "en-US,50%%",
		"en-US,50 % extra", "en-US,50 junk", "ja-JP,50%%", "ja-JP,50 junk",
		"en-US,'12,5%'", "ja-JP,'12,5%'", "en-US,'1,00%'", "en-US,',5%'", "en-US,'1,000,%'", "de-DE,12.5%", "de-DE,1.00", "en-US,NaN" })
	void refusesTrailingJunk(String locale, String text) throws Exception {
		in(locale, () -> assertThrows(FieldParseException.class, () -> FieldTextParser.parsePercentText(text), text));
	}

	/** Rate columns such as Max. Units read percentages by the same rule. */
	@ParameterizedTest
	@CsvSource({ "de-DE", "en-US", "ja-JP" })
	void percentRatesRefuseTrailingJunk(String locale) throws Exception {
		in(locale, () -> {
			var format = RateFormat.getInstance(null, false, true, true);
			assertEquals(0.5D, ((Rate) format.parseObject("50 %")).getValue(), 1e-9);
			assertEquals(0.5D, ((Rate) format.parseObject("+50")).getValue(), 1e-9);
			for (String bad : new String[] { "50 junk", "50%%", "50 % extra", "junk" })
				assertThrows(java.text.ParseException.class, () -> format.parseObject(bad), bad);
		});
	}

	@ParameterizedTest
	@CsvSource({ "de-DE,50\u00a0%", "en-US,50%", "ja-JP,50%" })
	void displayedTextIsUnchanged(String locale, String expected) throws Exception {
		in(locale, () -> assertEquals(expected, PercentFormat.getInstance().format(0.5d)));
	}

	private interface Check {
		void run() throws Exception;
	}

	private static void in(String locale, Check check) throws Exception {
		Locale original = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag(locale));
			check.run();
		} finally {
			Locale.setDefault(original);
		}
	}
}
