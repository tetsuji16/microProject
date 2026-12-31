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

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.regex.Pattern;

import com.microproject.util.FullWidthInput;

/** Reads typed numbers. NumberFormat drops grouping separators wherever they are, so "1,5" would silently be 15. */
public final class NumberText {
	private NumberText() {
	}

	/**
	 * Reads the number at {@code position} and advances over exactly what was read, so callers that need the whole
	 * text can refuse anything left over. Returns null without advancing when there is no finite number or its
	 * grouping separators are misplaced. A currency format also reads an amount without its currency mark.
	 */
	public static Number parse(NumberFormat format, String text, ParsePosition position) {
		String input = FullWidthInput.normalize(text);
		if (!(format instanceof DecimalFormat decimal) || !isCurrency(decimal))
			return parseGrouped(format, input, position);
		// Money is shown without grouping, but may be typed with it.
		DecimalFormat grouped = (DecimalFormat) decimal.clone();
		grouped.setGroupingUsed(true);
		Number value = parseGrouped(grouped, input, position);
		if (value == null) {
			value = parseGrouped(NumberFormat.getNumberInstance(), input, position);
			if (value != null)
				skipCurrencyMark(decimal, input, position);
		}
		return value;
	}

	private static Number parseGrouped(NumberFormat format, String text, ParsePosition position) {
		int start = position.getIndex();
		position.setErrorIndex(-1);
		Number value = format.parse(text, position);
		if (value != null && Double.isFinite(value.doubleValue())
				&& (!(format instanceof DecimalFormat decimal)
					|| hasWholeGroups(decimal, text.substring(start, position.getIndex()))))
			return value;
		position.setIndex(start);
		if (position.getErrorIndex() < 0)
			position.setErrorIndex(start);
		return null;
	}

	/** A mark after the number, with or without a space: some locales require a certain space before it. */
	private static void skipCurrencyMark(DecimalFormat format, String text, ParsePosition position) {
		int mark = position.getIndex();
		while (mark < text.length() && Character.isSpaceChar(text.charAt(mark)))
			mark++;
		String code = format.getCurrency() == null ? "" : format.getCurrency().getCurrencyCode();
		String[] marks = { format.getDecimalFormatSymbols().getCurrencySymbol(), code, "JPY".equals(code) ? "\u5186" : "" };
		for (String candidate : marks)
			if (!candidate.isEmpty() && text.regionMatches(true, mark, candidate, 0, candidate.length())) {
				position.setIndex(mark + candidate.length());
				return;
			}
	}

	/** Whether every grouping separator in the text that {@code format} just read separates a whole group. */
	static boolean hasWholeGroups(DecimalFormat format, String read) {
		DecimalFormatSymbols symbols = format.getDecimalFormatSymbols();
		boolean currency = isCurrency(format);
		char group = currency ? symbols.getMonetaryGroupingSeparator() : symbols.getGroupingSeparator();
		char decimal = currency ? symbols.getMonetaryDecimalSeparator() : symbols.getDecimalSeparator();
		read = withoutPrefix(format, read);
		int from = 0;
		while (from < read.length() && !isNumberChar(read.charAt(from), group, decimal))
			from++;
		int to = from;
		while (to < read.length() && isNumberChar(read.charAt(to), group, decimal))
			to++;
		// Some locales group with the same space that separates the mark after the number.
		while (to > from && Character.isSpaceChar(read.charAt(to - 1)))
			to--;
		String number = read.substring(from, to);
		if (number.indexOf(group) < 0)
			return true;
		String separator = Pattern.quote(String.valueOf(group));
		int size = Math.max(1, format.getGroupingSize());
		// The second form is the Indian one, 12,34,567; it cannot be a misread decimal in any locale.
		return number.matches("(\\p{Nd}{1," + size + "}(" + separator + "\\p{Nd}{" + size + "})+|\\p{Nd}{1,2}(" + separator
			+ "\\p{Nd}{2})+" + separator + "\\p{Nd}{3})(" + Pattern.quote(String.valueOf(decimal)) + "\\p{Nd}*)?");
	}

	/** A currency symbol can hold a separator, as in the Danish "kr.5". */
	private static String withoutPrefix(DecimalFormat format, String read) {
		for (String prefix : new String[] { format.getNegativePrefix(), format.getPositivePrefix() })
			if (!prefix.isEmpty() && read.startsWith(prefix))
				return read.substring(prefix.length());
		return read;
	}

	private static boolean isNumberChar(char c, char group, char decimal) {
		return Character.isDigit(c) || c == group || c == decimal;
	}

	private static boolean isCurrency(DecimalFormat format) {
		return format.toPattern().indexOf('\u00a4') >= 0;
	}
}
