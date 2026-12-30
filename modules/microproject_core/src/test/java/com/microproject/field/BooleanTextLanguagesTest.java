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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.function.UnaryOperator;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Issue #3978: in every selectable language the Yes/No labels are clean, distinct
 * answers that parse back to their own value, and texts that were displayed
 * before a translation was corrected are still accepted.
 */
class BooleanTextLanguagesTest {
	private static final String FLAG = "Field.effortDriven";
	private static final String TASK_MODE = BooleanText.TASK_MODE_FIELD_ID;

	@ParameterizedTest
	@CsvSource({ "en,Yes,No", "ar,نعم,لا", "cs,Ano,Ne", "da,Ja,Nej", "de,Ja,Nein", "el,Ναι,Όχι", "es,Sí,No",
		"fa,بله,خیر", "fi,Kyllä,Ei", "fr,Oui,Non", "gl,Si,Non", "hi,हाँ,नहीं", "it,Sì,No", "ja,はい,いいえ",
		"kh,បាទ/ចាស,ទេ", "km,បាទ/ចាស,ទេ", "ko,예,아니오", "nl,Ja,Nee", "pt,Sim,Não",
		"ru,Да,Нет", "sk,Áno,Nie", "sv,Ja,Nej", "ta,ஆம்,இல்லை", "th,ใช่,ไม่", "tr,Evet,Hayır", "uk,Так,Ні",
		"ur,ہاں,نہیں", "vi,có,Không", "zh,是,否", "zh-CN,是,否", "zh-TW,是,否" })
	void labelsAreDistinctAnswersThatParseToTheirOwnValue(String language, String yes, String no) {
		UnaryOperator<String> messages = messages(language);
		assertEquals(List.of(yes, no), BooleanText.choices(FLAG, messages));
		assertNotEquals(yes.toLowerCase(Locale.ROOT), no.toLowerCase(Locale.ROOT));
		assertEquals(false, yes.contains(no) || no.contains(yes), "neither answer contains the other");
		for (String field : new String[] {FLAG, TASK_MODE})
			for (boolean value : new boolean[] {true, false}) {
				String label = BooleanText.label(field, value, messages);
				assertEquals(label.strip(), label);
				assertEquals(false, label.isEmpty());
				assertEquals(value, BooleanText.parse(field, label, messages), field + " " + label);
			}
	}

	@ParameterizedTest
	@CsvSource({ "ta," + FLAG + ",முடியாது,false", "tr," + FLAG + ",Yok,false", "uk," + FLAG + ",Немає,false",
		"kh," + FLAG + ",បាទ/ចាស ឬទេ,false", "km," + FLAG + ",បាទ/ចាស ឬទេ,false",
		"hi," + FLAG + ",येस,true", "hi," + FLAG + ",नो,false", "es," + FLAG + ",Si,true",
		"it," + FLAG + ",Si,true", "zh," + FLAG + ",Yes,true", "zh-TW," + FLAG + ",No,false",
		"zh-CN," + FLAG + ",没有,false", "el," + TASK_MODE + ",Αυτόματης προγραμματισμός,false",
		"ur," + TASK_MODE + ",منہاً طے شدہ,true" })
	void previouslyDisplayedTextKeepsItsValue(String language, String field, String oldText, boolean value) {
		assertEquals(value, BooleanText.parse(field, oldText, messages(language)));
	}

	@ParameterizedTest
	@CsvSource({ "el,Αυτόματης προγραμματισμός", "ur,منہاً طے شدہ" })
	void oldTaskModeTextIsNotAValueOfOtherFields(String language, String oldText) {
		assertNull(BooleanText.parse(FLAG, oldText, messages(language)));
	}

	private static UnaryOperator<String> messages(String language) {
		Locale locale = "en".equals(language) ? Locale.ROOT
			: "kh".equals(language) ? Locale.of("kh") : Locale.forLanguageTag(language);
		ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.i18n.client", locale,
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
		assertEquals("zh-CN".equals(language) || "zh-TW".equals(language) ? "zh" : locale.getLanguage(),
			bundle.getLocale().getLanguage(), "the bundle for " + language + " must exist");
		return bundle::getString;
	}
}
