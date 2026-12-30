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

import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

import com.microproject.i18n.Messages;

/**
 * Display text and parsing for Yes/No fields (issue #899).
 *
 * Microsoft Project shows a Yes/No field as the text Yes or No and the Task Mode
 * field as Manually Scheduled or Auto Scheduled; the user picks one from a list.
 * The stored value stays a Boolean. Text input (typing, paste, the list) accepts
 * the field's displayed labels, the localized Yes/No, and true/false, yes/no, y/n
 * and 1/0; anything else is not a Yes/No value. Surrounding spaces of translations
 * and input are ignored, and text shown before a translation was corrected is
 * still accepted (issue #3978).
 */
public final class BooleanText {
	/** Microsoft Project's Task Mode field: Yes means manually scheduled. */
	public static final String TASK_MODE_FIELD_ID = "Field.manuallyScheduled";

	private static final List<String> TRUE_WORDS = List.of("true", "yes", "y", "1");
	private static final List<String> FALSE_WORDS = List.of("false", "no", "n", "0");

	/**
	 * A text that was displayed before a translation was corrected. It is accepted
	 * only while {@code label}, the corrected text of that language, is active.
	 */
	private record EarlierText(String language, Boolean value, String label, String text) {
	}

	private static final List<EarlierText> EARLIER_TEXTS = List.of(
		new EarlierText("el", Boolean.FALSE, "Αυτόματος προγραμματισμός", "Αυτόματης προγραμματισμός"),
		new EarlierText("es", Boolean.TRUE, "Sí", "Si"),
		new EarlierText("hi", Boolean.TRUE, "हाँ", "येस"),
		new EarlierText("hi", Boolean.FALSE, "नहीं", "नो"),
		new EarlierText("it", Boolean.TRUE, "Sì", "Si"),
		new EarlierText("km", Boolean.FALSE, "ទេ", "បាទ/ចាស ឬទេ"),
		new EarlierText("ta", Boolean.FALSE, "இல்லை", "முடியாது"),
		new EarlierText("tr", Boolean.FALSE, "Hayır", "Yok"),
		new EarlierText("uk", Boolean.FALSE, "Ні", "Немає"),
		new EarlierText("ur", Boolean.TRUE, "دستی طور پر طے شدہ", "منہاً طے شدہ"),
		new EarlierText("zh", Boolean.FALSE, "否", "没有"));

	private BooleanText() {
	}

	public static boolean isTaskMode(String fieldId) {
		return TASK_MODE_FIELD_ID.equals(fieldId);
	}

	/** The displayed text of a value; empty for null (a row without a value). */
	public static String label(String fieldId, Boolean value) {
		return label(fieldId, value, Messages::getString);
	}

	/** The list choices in Microsoft Project order: Yes then No, or Manually then Auto Scheduled. */
	public static List<String> choices(String fieldId) {
		return choices(fieldId, Messages::getString);
	}

	/** The Boolean for a text, or null when the text is not a Yes/No value of this field. */
	public static Boolean parse(String fieldId, String text) {
		return parse(fieldId, text, Messages::getString);
	}

	static String label(String fieldId, Boolean value, UnaryOperator<String> messages) {
		if (value == null)
			return "";
		return choices(fieldId, messages).get(value ? 0 : 1);
	}

	static List<String> choices(String fieldId, UnaryOperator<String> messages) {
		if (isTaskMode(fieldId))
			return List.of(strip(messages.apply("TaskMode.manual")), strip(messages.apply("TaskMode.auto")));
		return List.of(strip(messages.apply("Text.Yes")), strip(messages.apply("Text.No")));
	}

	static Boolean parse(String fieldId, String text, UnaryOperator<String> messages) {
		if (text == null)
			return null;
		String trimmed = strip(text);
		List<String> choices = choices(fieldId, messages);
		List<String> yesNo = choices(null, messages);
		if (trimmed.equalsIgnoreCase(choices.get(0)) || trimmed.equalsIgnoreCase(yesNo.get(0)))
			return Boolean.TRUE;
		if (trimmed.equalsIgnoreCase(choices.get(1)) || trimmed.equalsIgnoreCase(yesNo.get(1)))
			return Boolean.FALSE;
		for (EarlierText earlier : EARLIER_TEXTS) {
			int index = earlier.value() ? 0 : 1;
			if ((earlier.label().equals(choices.get(index)) || earlier.label().equals(yesNo.get(index)))
					&& trimmed.equalsIgnoreCase(earlier.text()))
				return earlier.value();
		}
		String word = trimmed.toLowerCase(Locale.ROOT);
		if (TRUE_WORDS.contains(word))
			return Boolean.TRUE;
		if (FALSE_WORDS.contains(word))
			return Boolean.FALSE;
		return null;
	}

	/** Removes surrounding white space, including the non-breaking spaces that String.strip keeps. */
	private static String strip(String text) {
		int start = 0;
		int end = text.length();
		while (start < end && isSpace(text.charAt(start)))
			start++;
		while (end > start && isSpace(text.charAt(end - 1)))
			end--;
		return text.substring(start, end);
	}

	private static boolean isSpace(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c);
	}
}
