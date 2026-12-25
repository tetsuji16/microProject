/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Calendar options of the document (issue #3217).  MSPDI carries the week start day and the fiscal year
 * start month in its own elements and the working time defaults are stored elsewhere; this entry keeps
 * the rest, and remembers what content.xml held so that a later edit of those elements wins.  No entry
 * means an older file, which opens as before.
 */
final class MpoCalendarOptions {
	static final String ENTRY = "microproject/calendar-options.json";
	private static final String WEEK_START = "WeekStartDay";
	private static final String FISCAL_START = "FYStartDate";

	private static final java.util.Set<String> BODY = java.util.Set.of("Calendars", "Tasks", "Resources", "Assignments");

	private MpoCalendarOptions() {
	}

	static byte[] capture(Project project, byte[] projectXml) throws IOException {
		CalendarOption option = project.getCalendarOption();
		if (option == null) return null;
		ObjectNode root = MpoFileImporter.JSON.createObjectNode();
		root.put("version", 1);
		root.put("showTimeInDates", option.isShowTimeInDates());
		root.put("weekStartsOn", option.getWeekStartsOn());
		root.put("fiscalYearStartsIn", option.getFiscalYearStartsIn());
		root.put("defaultDuration", option.getDefaultDuration());
		root.put("addedCalendarTimeIsNonStop", option.isAddedCalendarTimeIsNonStop());
		var snapshot = snapshot(projectXml);
		for (String name : java.util.List.of(WEEK_START, FISCAL_START)) {
			String written = snapshot.get(name);
			if (written != null) root.put("xml" + name, written);
		}
		return MpoFileImporter.jsonBytes(root);
	}

	/** Changes only this document's copy of the options; the user's defaults stay as they are. */
	static void restore(Project project, byte[] bytes, byte[] projectXml) throws IOException {
		if (bytes == null) return;
		JsonNode root = MpoFileImporter.readTree(bytes);
		if (integer(root, "version", 1, 1) != 1) throw invalid();
		CalendarOption option = project.getCalendarOption() == null ? CalendarOption.getNewInstance()
			: project.getCalendarOption().copy();
		var snapshot = snapshot(projectXml);
		option.setShowTimeInDates(flag(root, "showTimeInDates"));
		option.setAddedCalendarTimeIsNonStop(flag(root, "addedCalendarTimeIsNonStop"));
		JsonNode duration = root.path("defaultDuration");
		if (!duration.isIntegralNumber() || !duration.canConvertToLong()) throw invalid();
		option.setDefaultDuration(duration.longValue());
		int weekStart = integer(root, "weekStartsOn", 1, 7);
		Integer editedWeekStart = edited(root, snapshot, WEEK_START, 0, 6);
		// MSPDI counts the week days from Sunday = 0, java.util.Calendar from Sunday = 1.
		option.setWeekStartsOn(editedWeekStart == null ? weekStart : editedWeekStart.intValue() + 1);
		int fiscalStart = integer(root, "fiscalYearStartsIn", 0, 12);
		Integer editedFiscalStart = edited(root, snapshot, FISCAL_START, 1, 12);
		option.setFiscalYearStartsIn(editedFiscalStart == null ? fiscalStart : editedFiscalStart.intValue());
		project.calendarOption = option;
	}

	/** The element's value when another program changed it after the entry was written, else null. */
	private static Integer edited(JsonNode root, java.util.Map<String, String> snapshot, String name,
			int minimum, int maximum) throws IOException {
		String current = snapshot.get(name);
		JsonNode written = root.get("xml" + name);
		if (current == null || written != null && current.equals(written.asString())) return null;
		try {
			int value = Integer.parseInt(current.trim());
			return value < minimum || value > maximum ? null : Integer.valueOf(value);
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	/**
	 * The two header elements of content.xml.  They precede the calendars, tasks and resources, so reading
	 * stops there and the size of the project does not matter.
	 */
	static java.util.Map<String, String> snapshot(byte[] projectXml) throws IOException {
		XMLInputFactory factory = XMLInputFactory.newFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		var values = new java.util.HashMap<String, String>();
		try {
			XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(projectXml));
			try {
				int depth = 0;
				while (values.size() < 2 && reader.hasNext()) {
					int event = reader.next();
					if (event == XMLStreamConstants.END_ELEMENT) depth--;
					if (event != XMLStreamConstants.START_ELEMENT) continue;
					depth++;
					if (depth != 2) continue;
					String name = reader.getLocalName();
					if (BODY.contains(name)) break;
					if (WEEK_START.equals(name) || FISCAL_START.equals(name)) {
						values.put(name, reader.getElementText());
						depth--;
					}
				}
			} finally {
				reader.close();
			}
		} catch (XMLStreamException exception) {
			throw new IOException("Unable to read the calendar options of content.xml", exception);
		}
		return values;
	}

	private static boolean flag(JsonNode root, String name) throws IOException {
		JsonNode value = root.path(name);
		if (!value.isBoolean()) throw invalid();
		return value.booleanValue();
	}

	private static int integer(JsonNode root, String name, int minimum, int maximum) throws IOException {
		JsonNode value = root.path(name);
		if (!value.isInt() || value.intValue() < minimum || value.intValue() > maximum) throw invalid();
		return value.intValue();
	}

	private static IOException invalid() {
		return new IOException("Invalid MPO calendar options");
	}
}
