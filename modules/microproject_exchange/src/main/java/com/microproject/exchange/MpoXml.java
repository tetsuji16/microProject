/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.XMLStreamWriter;

/**
 * Writes the small MPO container documents (manifest, meta, settings) through the JDK StAX writer, so element and
 * attribute escaping is done by the writer instead of by string concatenation.
 */
final class MpoXml {
	private MpoXml() {
	}

	/** Fills the document element and everything inside it. */
	@FunctionalInterface
	interface Body {
		void write(XMLStreamWriter writer) throws XMLStreamException;
	}

	/** Writes an XML declaration, a newline, the body, and a final newline. */
	static String document(Body body) {
		StringWriter out = new StringWriter();
		try {
			XMLStreamWriter writer = XMLOutputFactory.newFactory().createXMLStreamWriter(out);
			try {
				writer.writeStartDocument("UTF-8", "1.0");
				writer.flush();
				out.write("\n");
				body.write(writer);
				writer.writeEndDocument();
				writer.flush();
			} finally {
				writer.close();
			}
			out.write("\n");
		} catch (XMLStreamException failure) {
			throw new UncheckedIOException(new IOException("Could not write MPO XML", failure));
		}
		return out.toString();
	}

	static void attribute(XMLStreamWriter writer, String name, Object value) throws XMLStreamException {
		writer.writeAttribute(name, String.valueOf(value));
	}

	/** Takes the wanted child values of one record, by element name. */
	@FunctionalInterface
	interface RecordReader {
		void read(Map<String, String> values) throws IOException;
	}

	/** Reads the direct child values of each {@code record} in the project-level {@code list} of content.xml. */
	static void forEachRecord(byte[] projectXml, String list, String record, RecordReader target,
			Predicate<String> wanted) throws IOException {
		XMLInputFactory factory = XMLInputFactory.newFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		try {
			XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(projectXml));
			try {
				// Depth: Project 1, the list 2, its records 3, their values 4; baselines lie deeper.
				int depth = 0;
				boolean inList = false;
				Map<String, String> values = null;
				while (reader.hasNext()) {
					int event = reader.next();
					if (event == XMLStreamConstants.END_ELEMENT) {
						if (depth == 3 && values != null) {
							target.read(values);
							values = null;
						}
						depth--;
						continue;
					}
					if (event != XMLStreamConstants.START_ELEMENT) continue;
					depth++;
					String name = reader.getLocalName();
					if (depth == 2) inList = list.equals(name);
					else if (depth == 3 && inList && record.equals(name)) values = new HashMap<>();
					else if (depth == 4 && values != null && wanted.test(name)) {
						values.put(name, reader.getElementText());
						depth--;
					}
				}
			} finally {
				reader.close();
			}
		} catch (XMLStreamException exception) {
			throw new IOException("Unable to read the " + list + " of content.xml", exception);
		}
	}

	static Long uid(Map<String, String> values) throws IOException {
		try {
			return Long.valueOf(values.getOrDefault("UID", "").trim());
		} catch (NumberFormatException invalid) {
			throw new IOException("Invalid MSPDI identity", invalid);
		}
	}
}
