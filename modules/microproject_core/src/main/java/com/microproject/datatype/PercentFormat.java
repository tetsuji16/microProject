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
import java.text.FieldPosition;
import java.text.Format;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.regex.Pattern;

import com.microproject.util.ClassUtils;

/**
 * Adds ability for percentage formatter to parse non percents
 */
public class PercentFormat extends Format {
	private static final long serialVersionUID = 1189049196188676831L;

	// NumberFormat/DecimalFormat is not thread-safe; always use a fresh instance
	// per call instead of a shared static one (issue #184).
	private static NumberFormat numberFormat() {
		return NumberFormat.getNumberInstance();
	}
	private static NumberFormat percentFormat() {
		return NumberFormat.getPercentInstance();
	}
	public static double NULL_VALUE = -987654.321; // a never used value used as flag to indicate multiple values	
	private static Format percentFormatterInstance = null;
	public static Format getInstance() {
		if (percentFormatterInstance == null)
			percentFormatterInstance =	new PercentFormat();
		return percentFormatterInstance;
	}
	public Object parseObject(String arg0, ParsePosition arg1) {
		return parsePercent(com.microproject.util.FullWidthInput.normalize(arg0), arg1);
	}

	/**
	 * Reads a number, optional space and an optional percent marker from {@code position}, returning the
	 * ratio (a bare number is a percentage). The position advances over exactly what was read, so callers
	 * that need the whole text can refuse anything left over. A number with misplaced grouping separators
	 * ({@code 12,5} where ',' groups thousands) or without a finite value is not read at all.
	 */
	static Double parsePercent(String text, ParsePosition position) {
		int start = position.getIndex();
		// The locale's own affix first: some locales write the marker before the number.
		Number value = percentFormat().parse(text, position);
		if (value == null) {
			position.setIndex(start);
			position.setErrorIndex(-1);
			value = numberFormat().parse(text, position);
			if (value == null)
				return null;
			int marker = position.getIndex();
			while (marker < text.length() && " \u00a0\u202f".indexOf(text.charAt(marker)) >= 0)
				marker++;
			if (marker < text.length() && (text.charAt(marker) == '%'
					|| text.charAt(marker) == DecimalFormatSymbols.getInstance().getPercent()))
				position.setIndex(marker + 1);
			value = Double.valueOf(value.doubleValue() / 100.0D);
		}
		if (!Double.isFinite(value.doubleValue()) || !hasWholeGroups(text.substring(start, position.getIndex()))) {
			position.setIndex(start);
			position.setErrorIndex(start);
			return null;
		}
		return Double.valueOf(value.doubleValue());
	}

	/** NumberFormat drops grouping separators wherever they are, so "12,5" would silently read as 125. */
	private static boolean hasWholeGroups(String read) {
		DecimalFormat format = (DecimalFormat) numberFormat();
		char group = format.getDecimalFormatSymbols().getGroupingSeparator();
		char decimal = format.getDecimalFormatSymbols().getDecimalSeparator();
		int from = 0;
		while (from < read.length() && !isNumberChar(read.charAt(from), group, decimal))
			from++;
		int to = from;
		while (to < read.length() && isNumberChar(read.charAt(to), group, decimal))
			to++;
		// Some locales group with the same space that separates the marker.
		while (to > from && Character.isSpaceChar(read.charAt(to - 1)))
			to--;
		String number = read.substring(from, to);
		if (number.indexOf(group) < 0)
			return true;
		String separator = Pattern.quote(String.valueOf(group));
		return number.matches("\\p{Nd}{1,3}(" + separator + "\\p{Nd}{" + format.getGroupingSize() + "})+("
				+ Pattern.quote(String.valueOf(decimal)) + "\\p{Nd}*)?");
	}

	private static boolean isNumberChar(char c, char group, char decimal) {
		return Character.isDigit(c) || c == group || c == decimal;
	}
	public StringBuffer format(Object arg0, StringBuffer arg1, FieldPosition arg2) {
		if (ClassUtils.isMultipleValue(arg0)) {
			arg1.append(com.microproject.i18n.Symbols.MULTIPLE_VALUES);
			return arg1;
		} else if (ClassUtils.isDefaultValue(arg0)) {
			return arg1; // empty
		}
		Object value;
		if (arg0 instanceof Rate rate)
			value = rate.getValue();
		else
			value = arg0;
		percentFormat().format(value,arg1,arg2);
		return arg1;
	}
	
	public String format(double value) {
		return format(Double.valueOf(value));
	}
	public static boolean isSpecialValue(Double v) {
		return v.equals(ClassUtils.PERCENT_MULTIPLE_VALUES) || v.doubleValue() == NULL_VALUE;
	}

}
