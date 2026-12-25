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
package com.microproject.exchange.mpx.converter;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;
import java.util.TreeSet;
import java.math.BigDecimal;

import com.microproject.datatype.DurationDefaults;
import com.microproject.field.CustomFields;
import com.microproject.exchange.serialize.CustomFieldsMapper;

import org.mpxj.FieldContainer;
import org.mpxj.FieldType;

import static com.microproject.exchange.MspdiProjectBoundary.childText;

import com.microproject.exchange.MspdiProjectBoundary;

/** Maps the indexed custom-field types shared by task and resource imports. */
public final class MpxCustomFieldsConverter {
	private MpxCustomFieldsConverter() {
	}

	public static void from(FieldContainer source, CustomFields target,
			CustomFieldsMapper.Maps maps, DurationDefaults defaults) {
		copyNumbers(source, target, maps.costMap, 0);
		copyDates(source, target, maps.dateMap, 0);
		copyDurations(source, target, maps.durationMap, defaults);
		copyDates(source, target, maps.finishMap, 1);
		copyFlags(source, target, maps.flagMap);
		copyNumbers(source, target, maps.numberMap, 1);
		copyDates(source, target, maps.startMap, 2);
		copyTexts(source, target, maps.textMap);
	}

	/**
	 * Fails closed for MSPDI task and resource custom-field values that this model cannot represent.
	 * FieldID is the stable identity; aliases and display names are definition metadata
	 * and are not persisted by the current custom-field model. ValueGUID lookup values
	 * also need a value-list model, which is not implemented yet.
	 * <p>
	 * Assignment custom fields (Assignment Text1 and the other indexed assignment fields) have no
	 * place in the assignment model, so they cannot be read or written. Failing the whole import for
	 * them would keep every other value of a valid Microsoft Project file out of reach (#1900), so
	 * their FieldIDs are returned instead and the caller tells the user that those values were not
	 * imported. Export writes no assignment custom fields, so a round trip cannot fail on them.
	 *
	 * @return the distinct assignment custom FieldIDs (as written in the file) that were not imported
	 */
	public static List<String> validateMspdiValues(org.w3c.dom.Document document, String namespace) {
		CustomFieldsMapper mapper = CustomFieldsMapper.getInstance();
		Map<Integer, ValueType> taskFields = fieldTypes(mapper.taskMaps);
		Map<Integer, ValueType> resourceFields = fieldTypes(mapper.resourceMaps);
		validateElements(document, namespace, "Task", taskFields);
		validateElements(document, namespace, "Resource", resourceFields);
		return unsupportedAssignmentFieldIds(document, namespace);
	}

	private static List<String> unsupportedAssignmentFieldIds(org.w3c.dom.Document document, String namespace) {
		Set<String> fieldIds = new TreeSet<>();
		org.w3c.dom.NodeList elements = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, "Assignment"));
		for (int i = 0; i < elements.getLength(); i++) {
			for (org.w3c.dom.Node child = elements.item(i).getFirstChild(); child != null; child = child.getNextSibling()) {
				if (!(child instanceof org.w3c.dom.Element extended)
						|| !"ExtendedAttribute".equals(extended.getLocalName())) continue;
				String rawFieldId = childText(extended, "FieldID", namespace);
				fieldIds.add(rawFieldId == null || rawFieldId.isBlank() ? "?" : rawFieldId.trim());
			}
		}
		return List.copyOf(fieldIds);
	}

	private enum ValueType { COST, DATE, DURATION, FINISH, FLAG, NUMBER, START, TEXT }

	private static Map<Integer, ValueType> fieldTypes(CustomFieldsMapper.Maps maps) {
		Map<Integer, ValueType> result = new HashMap<>();
		addFieldTypes(result, maps.costMap, ValueType.COST);
		addFieldTypes(result, maps.dateMap, ValueType.DATE);
		addFieldTypes(result, maps.durationMap, ValueType.DURATION);
		addFieldTypes(result, maps.finishMap, ValueType.FINISH);
		addFieldTypes(result, maps.flagMap, ValueType.FLAG);
		addFieldTypes(result, maps.numberMap, ValueType.NUMBER);
		addFieldTypes(result, maps.startMap, ValueType.START);
		addFieldTypes(result, maps.textMap, ValueType.TEXT);
		return result;
	}

	private static void addFieldTypes(Map<Integer, ValueType> types, FieldType[] fields, ValueType type) {
		for (FieldType field : fields)
			if (field != null) types.put(Integer.valueOf(org.mpxj.common.FieldTypeHelper.getFieldID(field)), type);
	}

	private static void validateElements(org.w3c.dom.Document document, String namespace, String elementName,
			Map<Integer, ValueType> supportedFields) {
		org.w3c.dom.NodeList elements = MspdiProjectBoundary.snapshot(document.getElementsByTagNameNS(namespace, elementName));
		for (int i = 0; i < elements.getLength(); i++) {
			org.w3c.dom.Element element = (org.w3c.dom.Element) elements.item(i);
			Map<Integer, String> seen = new HashMap<>();
			for (org.w3c.dom.Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
				if (!(child instanceof org.w3c.dom.Element extended)
						|| !"ExtendedAttribute".equals(extended.getLocalName())) continue;
				String rawFieldId = childText(extended, "FieldID", namespace);
				if (rawFieldId == null)
					throw new IllegalArgumentException("MSPDI " + elementName + " ExtendedAttribute is missing FieldID");
				final int fieldId;
				try { fieldId = Integer.parseInt(rawFieldId.trim()); }
				catch (NumberFormatException invalid) {
					throw new IllegalArgumentException("MSPDI custom FieldID is malformed: " + rawFieldId, invalid);
				}
				ValueType type = supportedFields.get(Integer.valueOf(fieldId));
				if (type == null)
					throw new IllegalArgumentException("Unsupported MSPDI " + elementName
						+ " custom-field FieldID " + fieldId + "; import would lose its value");
				String value = childText(extended, "Value", namespace);
				String valueGuid = childText(extended, "ValueGUID", namespace);
				if (valueGuid != null)
					throw new IllegalArgumentException("MSPDI custom-field ValueGUID lookup values are not supported");
				if (value == null)
					throw new IllegalArgumentException("MSPDI custom FieldID " + fieldId + " is missing Value");
				validateValueType(elementName, rowLabel(element, namespace), fieldId, type, value);
				String previous = seen.putIfAbsent(Integer.valueOf(fieldId), value);
				if (previous != null && !previous.equals(value))
					throw new IllegalArgumentException("MSPDI " + elementName
						+ " has conflicting duplicate values for custom FieldID " + fieldId);
			}
		}
	}

	/** Names the row in a validation message: its UID and, when present, its name. */
	private static String rowLabel(org.w3c.dom.Element element, String namespace) {
		String uid = childText(element, "UID", namespace);
		String name = childText(element, "Name", namespace);
		if (uid == null && name == null) return null;
		return (uid == null ? "" : "UID " + uid.trim()) + (name == null ? "" : (uid == null ? "" : " ") + "\"" + name + "\"");
	}

	private static final java.util.regex.Pattern MSPDI_LOCAL_DATE_TIME =
		java.util.regex.Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");

	private static void validateValueType(String elementName, String row, int fieldId, ValueType type, String value) {
		try {
			switch (type) {
			case COST, NUMBER -> new BigDecimal(value.trim());
			case DATE, FINISH, START -> {
				// Custom dates are floating wall times.  Microsoft Project writes them as
				// yyyy-MM-ddTHH:mm:ss, the only form the MSPDI reader converts; a time
				// zone, a fraction or a date alone would otherwise import as an empty
				// value without notice (issue #2390), and no wall time is guessed for them.
				if (!MSPDI_LOCAL_DATE_TIME.matcher(value.trim()).matches())
					throw new IllegalArgumentException("unsupported date form; expected yyyy-MM-ddTHH:mm:ss"
						+ " without a time zone or fractional seconds");
				java.time.LocalDateTime.parse(value.trim());
			}
			case DURATION -> {
				// MPXJ parses this using the field's DurationFormat metadata; do not
				// impose a second lexical format here.
			}
			case FLAG -> {
				if (!("0".equals(value.trim()) || "1".equals(value.trim())
						|| "true".equals(value.trim()) || "false".equals(value.trim())))
					throw new IllegalArgumentException("invalid XML boolean");
			}
			case TEXT -> { }
			}
		} catch (IllegalArgumentException | java.time.format.DateTimeParseException invalid) {
			throw new IllegalArgumentException("Invalid MSPDI " + type + " value for " + elementName
				+ (row == null ? "" : " " + row) + " custom FieldID " + fieldId + ": " + value
				+ (invalid.getMessage() == null ? "" : " (" + invalid.getMessage() + ")"), invalid);
		}
	}

	private static void copyNumbers(FieldContainer source, CustomFields target, FieldType[] fields, int kind) {
		for (int i = 0; i < fields.length; i++) {
			Number number = (Number) typedValue(source, fields[i], Number.class);
			if (number != null) {
				double value = number.doubleValue();
				if (!Double.isFinite(value))
					throw invalidSourceValue(fields[i], "finite number", number);
				if (kind == 0) target.setCustomCost(i, value);
				else target.setCustomNumber(i, value);
			}
		}
	}

	private static void copyDates(FieldContainer source, CustomFields target, FieldType[] fields, int kind) {
		for (int i = 0; i < fields.length; i++) {
			java.time.LocalDateTime sourceDate = (java.time.LocalDateTime) typedValue(source, fields[i],
				java.time.LocalDateTime.class);
			if (sourceDate != null) {
				// Going through the host zone would normalize custom wall times in a DST gap.
				long modelTime = MpxDates.toModelWallTime(sourceDate);
				switch (kind) {
				case 0 -> target.setCustomDate(i, modelTime);
				case 1 -> target.setCustomFinish(i, modelTime);
				default -> target.setCustomStart(i, modelTime);
				}
			}
		}
	}

	private static void copyDurations(FieldContainer source, CustomFields target, FieldType[] fields,
			DurationDefaults defaults) {
		for (int i = 0; i < fields.length; i++) {
			org.mpxj.Duration duration = (org.mpxj.Duration) typedValue(source, fields[i],
				org.mpxj.Duration.class);
			if (duration != null) {
				if (!Double.isFinite(duration.getDuration()))
					throw invalidSourceValue(fields[i], "finite duration", duration);
				target.setCustomDuration(i, MpxUtils.toProjectDuration(duration, defaults));
			}
		}
	}

	private static void copyFlags(FieldContainer source, CustomFields target, FieldType[] fields) {
		for (int i = 0; i < fields.length; i++) {
			Boolean flag = (Boolean) typedValue(source, fields[i], Boolean.class);
			if (flag != null) target.setCustomFlag(i, flag.booleanValue());
		}
	}

	private static void copyTexts(FieldContainer source, CustomFields target, FieldType[] fields) {
		for (int i = 0; i < fields.length; i++) {
			String text = (String) typedValue(source, fields[i], String.class);
			if (text != null) target.setCustomText(i, text);
		}
	}

	private static Object typedValue(FieldContainer source, FieldType field, Class<?> expectedType) {
		if (field == null) return null;
		Object value = source.get(field);
		if (value != null && !expectedType.isInstance(value))
			throw invalidSourceValue(field, expectedType.getSimpleName(), value);
		return value;
	}

	private static IllegalArgumentException invalidSourceValue(FieldType field, String expected, Object value) {
		return new IllegalArgumentException("Invalid MPXJ custom-field value for " + field + ": expected "
			+ expected + ", got " + value.getClass().getSimpleName());
	}
}
