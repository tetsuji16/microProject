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

import java.text.Format;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.function.Supplier;

import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.NumberText;
import com.microproject.datatype.PercentFormat;
import com.microproject.datatype.RateFormat;
import com.microproject.field.Select.InvalidChoiceException;
import com.microproject.i18n.Messages;

/**
 * Interprets text typed or imported for a {@link Field}. Every method takes the field's flags and
 * formats as arguments, so it can be exercised without building a model. The format counterpart is
 * {@link FieldTextFormat}.
 */
public final class FieldTextParser {
	private FieldTextParser() {
	}

	/**
	 * Resolves choice and Yes/No text to its value. Text of any other field is returned unchanged
	 * (the same instance), which tells the caller that a format still has to parse it.
	 */
	public static Object preprocess(Select select, boolean booleanField, String fieldId, String textValue)
			throws FieldParseException {
		return preprocess(select, booleanField, fieldId, textValue, null);
	}

	/** @param target the edited object, which decides what a text means when documents have different choices */
	public static Object preprocess(Select select, boolean booleanField, String fieldId, String textValue, Object target)
			throws FieldParseException {
		Object value;
		if (select != null) {
			if (textValue == null)
				return null;
			if (textValue.trim().length() == 0 && select.isAllowNull()) // special case
				textValue = Select.EMPTY;

			try {
				value = select.getValue(textValue, target);
			} catch (Select.AmbiguousChoiceException e) {
				throw new FieldParseException(Messages.format("Message.ambiguousChoice", textValue));
			} catch (InvalidChoiceException e) {
				throw new FieldParseException(invalidChoiceMessage(textValue));
			}
			if (value == null && (!select.isAllowNull() || textValue != Select.EMPTY))
				throw new FieldParseException(invalidChoiceMessage(textValue));
		} else if (booleanField) {
			// A cleared cell means No, the default of a Yes/No field.
			value = textValue == null || textValue.isBlank() ? Boolean.FALSE : BooleanText.parse(fieldId, textValue);
			if (value == null)
				throw new FieldParseException(invalidChoiceMessage(textValue));
		} else {
			value = textValue;
		}
		return value;
	}

	/** Converts the displayed Yes/No text of a Boolean field to its value; unknown text is an invalid choice. */
	public static Boolean parseYesNo(String fieldId, String text) throws FieldParseException {
		return (Boolean) preprocess(null, true, fieldId, text);
	}

	/** The value of a choice's text, or null when {@code select} is absent or does not know the text. */
	public static Object mapStringToValue(Select select, String textValue) {
		if (select == null)
			return null;
		try {
			return select.getValue(textValue);
		} catch (InvalidChoiceException e) {
			return null;
		}
	}

	public static Double parsePercentText(String text) throws FieldParseException {
		try {
			Object parsed = parseWholeText(PercentFormat.getInstance(), text);
			if (parsed instanceof Number number)
				return Double.valueOf(number.doubleValue());
		} catch (ParseException e) {
			throw new FieldParseException(e);
		}
		throw new FieldParseException(text);
	}

	/** Parses the whole trimmed text; trailing unparsed characters are rejected. */
	public static Object parseWholeText(Format format, String text) throws ParseException {
		String trimmed = text.trim();
		ParsePosition position = new ParsePosition(0);
		Object value = format instanceof NumberFormat number ? NumberText.parse(number, trimmed, position)
			: format.parseObject(trimmed, position);
		if (value == null || position.getIndex() == 0 || position.getIndex() != trimmed.length())
			throw new ParseException("Unparseable value", Math.max(0, position.getErrorIndex() >= 0
				? position.getErrorIndex() : position.getIndex()));
		return value;
	}

	/** Parses with {@code format}; durations and rates use the project's defaults when the context has them. */
	public static Object parseFormattedText(Format format, String text, FieldContext context)
			throws ParseException {
		if (context != null && context.getDurationDefaults() != null
				&& (format instanceof DurationFormat || format instanceof RateFormat)) {
			String trimmed = text.trim();
			ParsePosition position = new ParsePosition(0);
			Object value = format instanceof DurationFormat durationFormat
				? durationFormat.parseObject(trimmed, position, context.getDurationDefaults())
				: ((RateFormat) format).parseObject(trimmed, position, context.getDurationDefaults());
			if (position.getIndex() == 0 || position.getIndex() != trimmed.length())
				throw new ParseException("Unparseable value", Math.max(0, position.getErrorIndex()));
			return value;
		}
		return parseWholeText(format, text);
	}

	/**
	 * Parses free text with the field's format; when that fails and {@code secondaryFormat} is given
	 * (money also reads as a plain number) the second format is tried. A field without a format
	 * converts the text to {@code targetType}.
	 */
	public static Object parseText(String text, Format format, Format secondaryFormat, Class<?> targetType,
			FieldContext context) throws FieldParseException {
		if (format == null)
			return FieldConverter.convert(text, targetType, context);
		try {
			return parseFormattedText(format, text, context);
		} catch (ParseException e) {
			if (secondaryFormat != null) {
				try {
					return parseWholeText(secondaryFormat, text);
				} catch (ParseException e1) {
					// reported below with the first failure
				}
			}
			throw new FieldParseException(e);
		}
	}

	/**
	 * The first parsing pass of {@code Field.setValue} for a field without choices: displayed text to the
	 * field's external value. {@code externalType} is null for a field without an external type.
	 */
	public static Object parseInput(Object value, boolean percentField, Class<?> externalType,
			FieldContext context, Supplier<String> errorMessage) throws FieldParseException {
		if (value instanceof String text && percentField && !text.isBlank())
			try {
				value = parsePercentText(text); // same rules as the edited cell: "50" and "50%" both mean 50%
			} catch (FieldParseException e) {
				throw new FieldParseException(errorMessage.get()); // not the parser's exception text
			}
		if (value instanceof String && externalType != null) // do a first pass, converting say, from string to Duration
			value = FieldConverter.convert(value, externalType, context);
		if (value == null)
			throw new FieldParseException(errorMessage.get());
		return value;
	}

	private static String invalidChoiceMessage(String value) {
		return Messages.format("Format.labelValue", Messages.getString("Message.invalidChoice"), value);
	}
}
